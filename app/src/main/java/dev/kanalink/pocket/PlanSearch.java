package dev.kanalink.pocket;

import dev.kanalink.pocket.core.Source;
import dev.kanalink.pocket.core.PocketText;
import java.text.Normalizer;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.*;
import static dev.kanalink.pocket.Plan.*;

/** Parse only hosted search completion plus annotated final assistant text.
 * Never execute tool calls or interpret links from generated text as commands. */
final class PlanSearch {
    private static final int MAX_TEXT=PocketText.MAX_INPUT, MAX_PARTS=32, MAX_MARKS=32;
    private static final class Mark {
        final int start,end;
        final Source source;
        Mark(JSONObject a)throws Exception{
            long first=number(a,"start_index"), last=number(a,"end_index");
            require(first>=0&&first<=last&&last<=MAX_TEXT);
            start=(int)first;end=(int)last;
            source=new Source(string(a,"url",2048));
        }
    }
    private static final class Part {
        StringBuilder text=new StringBuilder();
        final List<Mark> marks=new ArrayList<>();
        void cite(JSONObject a)throws Exception{
            if(!"url_citation".equals(a.opt("type")))return;
            require(marks.size()<MAX_MARKS);
            marks.add(new Mark(a));
        }
        void whole(JSONObject part)throws Exception{
            if("refusal".equals(part.opt("type")))throw new Fault("この質問には回答できませんでした。");
            if(!"output_text".equals(part.opt("type")))return;
            String full=string(part,"text",MAX_TEXT);
            JSONArray annotations=part.optJSONArray("annotations");
            // The same content can arrive in delta, part.done, item.done and completed.
            require(annotations!=null||part.isNull("annotations"));
            // An annotation may arrive before the first complete text. Never move it to changed text.
            if((text.length()!=0&&!full.contentEquals(text)) || (annotations!=null&&annotations.length()>0))marks.clear();
            text=new StringBuilder(full);
            if(annotations!=null)for(int i=0;i<annotations.length();i++)cite(annotations.getJSONObject(i));
        }
    }
    private final SortedMap<Integer,Part> parts=new TreeMap<>();
    private final Set<Integer> omit=new HashSet<>();
    // Tool availability is not tool use. Track each call, even if its final item is omitted.
    private final Set<Integer> calls=new HashSet<>(), completed=new HashSet<>();
    private final Map<Integer,String> itemIds=new HashMap<>();
    private boolean sawCitation, plain;
    boolean confirmedPlain(){return plain;}
    private void identify(int i,JSONObject event,String key)throws Exception{
        if(event.isNull(key))return;
        String id=string(event,key,256);
        String previous=itemIds.put(i,id);
        require(previous==null||previous.equals(id));
    }
    private void call(int i,boolean done)throws Fault{
        require(calls.size()<MAX_PARTS||calls.contains(i));
        calls.add(i);
        if(done)completed.add(i);
    }
    private List<Source> links=Collections.emptyList();
    List<Source> sources(){return links;}

    private static int index(JSONObject e,String key)throws Exception{
        long n=e.has(key)?number(e,key):0;require(n>=0&&n<4096);return (int)n;
    }
    private Part part(int output,int content)throws Exception{
        int k=output*4096+content;
        Part p=parts.get(k);
        if(p==null){require(parts.size()<MAX_PARTS);p=new Part();parts.put(k,p);}
        return p;
    }
    private void item(int i,JSONObject value,boolean done)throws Exception{
        identify(i,value,"id");
        if("web_search_call".equals(value.opt("type"))){
            boolean ok="completed".equals(value.opt("status"));
            if(done&&!ok)throw new Fault("Web 検索を完了できませんでした。自動再送はありません。");
            call(i,done);
        }
        if(!"message".equals(value.opt("type")) || !"assistant".equals(value.opt("role")) ||
                "commentary".equals(value.opt("phase"))){omit.add(i);return;}
        if(!done)return;
        if(value.has("status"))require("completed".equals(value.opt("status")));
        JSONArray content=value.getJSONArray("content");
        require(content.length()<=MAX_PARTS);
        for(int j=0;j<content.length();j++){
            Part p=part(i,j);
            p.whole(content.getJSONObject(j));
            if(!p.marks.isEmpty())sawCitation=true;
        }
    }
    void event(String type,JSONObject e)throws Exception{
        switch(type){
            case "response.web_search_call.in_progress":case "response.web_search_call.searching":
            case "response.web_search_call.completed":
                int tool=index(e,"output_index");
                identify(tool,e,"item_id");
                call(tool,type.endsWith(".completed"));break;
            case "response.output_item.added":case "response.output_item.done":
                item(index(e,"output_index"),e.getJSONObject("item"),type.endsWith(".done"));break;
            case "response.output_text.delta":case "response.output_text.done":
            case "response.output_text.annotation.added":case "response.content_part.done":
                int i=index(e,"output_index");
                identify(i,e,"item_id");
                if(type.equals("response.output_text.annotation.added") &&
                        "url_citation".equals(e.getJSONObject("annotation").opt("type")))sawCitation=true;
                if(omit.contains(i))break;
                Part p=part(i,index(e,"content_index"));
                if(type.endsWith(".delta")){
                    Object d=e.opt("delta");require(d instanceof String);
                    p.text.append((String)d);require(p.text.length()<=MAX_TEXT);
                }else if(type.endsWith(".added"))p.cite(e.getJSONObject("annotation"));
                else if(type.equals("response.content_part.done"))p.whole(e.getJSONObject("part"));
                else{
                    String full=string(e,"text",MAX_TEXT);
                    if(p.text.length()!=0&&!full.contentEquals(p.text))p.marks.clear();
                    p.text=new StringBuilder(full);
                }
                if(!p.marks.isEmpty())sawCitation=true;
                break;
            default:
                if(type.startsWith("response.web_search_call."))
                    throw new Fault("Web 検索の状態を確認できません。自動再送はありません。");
                break;
        }
    }
    // Markers are assigned locally. Unannotated Markdown/URLs never become active links.
    private static String render(Part part,List<Source> refs)throws Exception{
        String raw=part.text.toString();
        part.marks.sort(Comparator.comparingInt(m->m.start));
        StringBuilder out=new StringBuilder();
        int pos=0,prior=-1;
        for(Mark mark:part.marks){
            require(mark.end<=raw.length());
            if(mark.start>=pos) {
                out.append(raw,pos,mark.start);
                String label=raw.substring(mark.start,mark.end);
                // Some providers mark the cited prose instead of a Markdown link.
                if(!label.contains("](")&&!label.contains("https://")&&!label.contains("\uE200")&&
                        !label.trim().matches("\\[\\d+\\]|【[^】]*】"))out.append(label);
                prior=mark.start;pos=mark.end;
            }else require(mark.start==prior&&mark.end==pos);
            int n=0;
            while(n<refs.size()&&!refs.get(n).url.equals(mark.source.url))n++;
            if(n==refs.size()){require(n<Source.MAX_COUNT);refs.add(mark.source);}
            // Use private delimiters until generated text has been checked for forged markers.
            out.append('\u0001').append(n+1).append('\u0002');
        }
        out.append(raw.substring(pos));
        String text=out.toString();
        require(raw.indexOf('\u0001')<0&&raw.indexOf('\u0002')<0);
        return text;
    }
    // No model-authored [n] or bare link may stand in for an authenticated annotation.
    static void checkUnmarked(String visible)throws Fault {
        String audit=Normalizer.normalize(visible,Normalizer.Form.NFKC).replace("**","").replace("\uFE0F","")
                .replace('【','[').replace('】',']');
        if(audit.matches("(?is).*(https?:|www\\.|\\[\\d+\\]).*"))throw new Fault("本文中の出典を確認できません。");
    }
    String finish(JSONObject response)throws Exception{
        Set<Integer> finalItems=new HashSet<>();
        if(response!=null){
            if(!response.isNull("error"))throw error(0,response,false);
            if(response.has("status"))require("completed".equals(response.opt("status")));
            JSONArray output=response.optJSONArray("output");
            if(output==null)require(response.isNull("output"));
            else for(int i=0;i<output.length();i++){
                JSONObject value=output.getJSONObject(i);
                item(i,value,true);
                if("message".equals(value.opt("type"))&&!omit.contains(i))finalItems.add(i);
            }
        }
        if(!completed.containsAll(calls)|| (calls.isEmpty()&&sawCitation))
            throw new Fault("Web 検索の完了を確認できません。自動再送はありません。");
        List<Source> refs=new ArrayList<>();
        StringBuilder text=new StringBuilder();
        for(Map.Entry<Integer,Part> entry:parts.entrySet()){
            int i=entry.getKey()/4096;
            if(omit.contains(i)||(!finalItems.isEmpty()&&!finalItems.contains(i)))continue;
            text.append(render(entry.getValue(),refs));require(text.length()<=MAX_TEXT);
        }
        if(text.length()==0)throw new Fault("完了通知に表示できる回答本文がありません。自動再送はありません。");
        if(!calls.isEmpty()&&refs.isEmpty())
            throw new Fault(sawCitation?"検索済みですが引用と最終回答を照合できません。自動再送はありません。":
                "検索済みですが回答の引用元が 0 件です。出典未確認のため本文を表示しません。自動再送はありません。");
        // Check all parts, including any tail too long to store. Generate display numbers only
        // after annotations and source URLs are validated. Do not transliterate through a link.
        String visible=text.toString();
        checkUnmarked(visible);
        String full=visible.replace('\u0001','[').replace('\u0002',']');
        Source.checked(refs,full);
        String answer=PlanStream.readable(full);
        if(!refs.isEmpty()&&answer.endsWith(PocketText.SHORTENED)){
            // Only retain a complete, already cited prefix. Never transplant a reference
            // from discarded text to an uncited sentence.
            int end=0,kept=0;
            for(int i=1;i<=refs.size();i++){
                int at=answer.lastIndexOf("["+i+"]");
                if(at<0)break;
                end=Math.max(end,at+3);kept=i;
            }
            if(kept==0)throw new Fault("長文の表示範囲に引用元がありません。自動再送はありません。");
            answer=PlanStream.readable(answer.substring(0,end)+PocketText.SHORTENED);
            refs=refs.subList(0,kept);
        }
        links=Source.checked(refs,answer);
        plain=calls.isEmpty()&&links.isEmpty();
        return answer;
    }
}
