package dev.kanalink.pocket;

import dev.kanalink.pocket.core.Source;
import dev.kanalink.pocket.core.Kana;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.*;
import static dev.kanalink.pocket.Plan.*;

/** Parse only hosted search completion plus annotated final assistant text.
 * Never execute tool calls or interpret links from generated text as commands. */
final class PlanSearch {
    private static final int MAX_TEXT=16384, MAX_PARTS=32, MAX_MARKS=32;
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
            if(!full.contentEquals(text) || (annotations!=null&&annotations.length()>0))marks.clear();
            text=new StringBuilder(full);
            if(annotations!=null)for(int i=0;i<annotations.length();i++)cite(annotations.getJSONObject(i));
        }
    }
    private final SortedMap<Integer,Part> parts=new TreeMap<>();
    private final Set<Integer> omit=new HashSet<>();
    private boolean searched;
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
        if("web_search_call".equals(value.opt("type")) && done && "completed".equals(value.opt("status")))searched=true;
        if(!"message".equals(value.opt("type")) || !"assistant".equals(value.opt("role")) ||
                "commentary".equals(value.opt("phase"))){omit.add(i);return;}
        if(!done)return;
        if(value.has("status"))require("completed".equals(value.opt("status")));
        JSONArray content=value.getJSONArray("content");
        require(content.length()<=MAX_PARTS);
        for(int j=0;j<content.length();j++)part(i,j).whole(content.getJSONObject(j));
    }
    void event(String type,JSONObject e)throws Exception{
        switch(type){
            case "response.web_search_call.completed":searched=true;break;
            case "response.output_item.added":case "response.output_item.done":
                item(index(e,"output_index"),e.getJSONObject("item"),type.endsWith(".done"));break;
            case "response.output_text.delta":case "response.output_text.done":
            case "response.output_text.annotation.added":case "response.content_part.done":
                int i=index(e,"output_index");
                if(omit.contains(i))break;
                Part p=part(i,index(e,"content_index"));
                if(type.endsWith(".delta")){
                    Object d=e.opt("delta");require(d instanceof String);
                    p.text.append((String)d);require(p.text.length()<=MAX_TEXT);
                }else if(type.endsWith(".added"))p.cite(e.getJSONObject("annotation"));
                else if(type.equals("response.content_part.done"))p.whole(e.getJSONObject("part"));
                else{
                    String full=string(e,"text",MAX_TEXT);
                    if(!full.contentEquals(p.text))p.marks.clear();
                    p.text=new StringBuilder(full);
                }
                break;
            default:break;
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
        if(!searched)throw new Fault("Web 検索の完了を確認できません。検索なしの回答や自動再送は行いません。");
        List<Source> refs=new ArrayList<>();
        StringBuilder text=new StringBuilder();
        for(Map.Entry<Integer,Part> entry:parts.entrySet()){
            int i=entry.getKey()/4096;
            if(omit.contains(i)||(!finalItems.isEmpty()&&!finalItems.contains(i)))continue;
            text.append(render(entry.getValue(),refs));require(text.length()<=MAX_TEXT);
        }
        if(refs.isEmpty())throw new Fault("Web 検索の引用元を確認できません。自動再送はありません。");
        // Check once after joining parts and width normalization, before inserting real markers.
        String visible=Kana.full(text.toString()).replace("**","").replace('【','[').replace('】',']');
        if(visible.matches("(?is).*(https?:|www\\.|\\[\\d+\\]).*"))throw new Fault("本文中の出典を確認できません。");
        String answer=PlanStream.readable(visible.replace('\u0001','[').replace('\u0002',']'));
        links=Source.checked(refs,answer);
        return answer;
    }
}
