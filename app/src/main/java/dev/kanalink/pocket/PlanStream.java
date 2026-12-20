package dev.kanalink.pocket;

import dev.kanalink.pocket.core.Book;
import dev.kanalink.pocket.core.Kana;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.List;
import static dev.kanalink.pocket.Plan.*;

/** Only user-visible text. No tool execution, free-form URL, conversation IDs or remote storage. */
final class PlanStream {
    static final String GUIDE="カタカナ入力の日本語の質問に答えてください。ポケットコンピュータの画面は32桁4行です。"
        +"質問への答えから始め、読みやすく文節を空白で区切り、なるべく全角カタカナで合計60字程度、長くても180字にしてください。"
        +"漢字、ひらがな、絵文字、Markdown、飾り、見出しやURLは禁止。使えるのはカタカナ、。、・ー、空白、改行、半角英大文字と数字、および!?+-*/=().,です。"
        +"数値のみの場合も短いカタカナの説明を添えてください。例「イチジカン ハ ロクジュップン デス。」";
    static JSONObject question(String model,Book.Work work,boolean history)throws Exception{
        require(model.matches("[A-Za-z0-9._:-]{1,128}"));
        JSONArray input=new JSONArray();
        if(history)for(Book.Turn t:work.history){
            input.put(new JSONObject().put("role","user").put("content",t.question));
            input.put(new JSONObject().put("role","assistant").put("content",t.answer));
        }
        input.put(new JSONObject().put("role","user").put("content",work.question));
        return new JSONObject().put("model",model).put("instructions",GUIDE).put("input",input)
                .put("store",false).put("stream",true);
    }
    static String readable(String text)throws Exception {
        if(text.length()>Book.ANSWER_LIMIT||text.matches("(?s).*[\\x00-\\x08\\x0b\\x0c\\x0e-\\x1f\\x7f-\\x9f\\p{Cf}].*"))
            throw new Fault("回答の長さか文字種が表示範囲を超えました。再送はしていません。");
        String n=Kana.full(text).replace("**","").replace('『','「').replace('』','」')
            .replace('…','.').replace('【','[').replace('】',']').trim();
        try {
            String formatted=Book.checkedAnswer(n);
            if(!formatted.isEmpty())return formatted;
        }catch(IllegalArgumentException e){ /* display a fixed safe diagnostic below */ }
        throw new Fault("カナで表示できない回答でした。必要なら質問に「カナデ」と加えてください。自動再送はしません。");
    }

    static final int MAX_LINE=131072, MAX_BYTES=1048576, MAX_EVENTS=4096;
    private final StringBuilder partial=new StringBuilder();
    private final StringBuilder data=new StringBuilder();
    private int count;
    private static String finalText(JSONObject response)throws Exception{
        if(response.has("status")&&!"completed".equals(response.opt("status")))
            throw new Fault("回答を完了できませんでした。自動再送はありません。");
        if(!response.isNull("error"))throw error(0,response,false);
        JSONArray output=response.optJSONArray("output");
        if(output==null){require(response.isNull("output"));return "";}
        StringBuilder text=new StringBuilder();
        for(int i=0;i<output.length();i++){
            JSONObject item=output.getJSONObject(i);
            if(!"message".equals(item.opt("type"))||!"assistant".equals(item.opt("role")))continue;
            if(item.has("status"))require("completed".equals(item.opt("status")));
            JSONArray content=item.getJSONArray("content");
            for(int j=0;j<content.length();j++) {
                JSONObject x=content.getJSONObject(j);
                if("refusal".equals(x.opt("type")))throw new Fault("この質問には回答できませんでした。");
                if("output_text".equals(x.opt("type")))text.append(string(x,"text",Book.ANSWER_LIMIT));
                require(text.length()<=Book.ANSWER_LIMIT);
            }
        }
        return text.toString();
    }
    private String accept(String line)throws Exception{
        if(line.startsWith("data:")) {
            int start=line.startsWith("data: ")?6:5;
            require(data.length()+line.length()<=MAX_LINE);
            if(data.length()!=0)data.append('\n');
            data.append(line.substring(start));return null;
        }
        if(!line.isEmpty()||data.length()==0)return null;
        require(++count<=MAX_EVENTS);
        String raw=data.toString();data.setLength(0);
        if(raw.equals("[DONE]"))throw new Fault("完了前に受信が終わりました。自動再送はありません。");
        JSONObject event;
        String type;
        try {event=object(raw);type=string(event,"type",100);}
        catch(Exception malformed){throw new Fault("回答のイベント形式を読めませんでした。");}
        switch(type){
            case "response.output_text.delta":
                Object delta=event.opt("delta");require(delta instanceof String);
                partial.append((String)delta);require(partial.length()<=Book.ANSWER_LIMIT);break;
            case "error":throw error(0,event,false);
            case "response.failed":case "response.incomplete":case "response.cancelled":
                JSONObject failed=event.optJSONObject("response");
                throw error(0,failed==null?event:failed,false);
            case "response.refusal.delta":case "response.refusal.done":
                throw new Fault("この質問には回答できませんでした。");
            case "response.completed":
                // A completed signal may omit output or carry an empty array. Text comes
                // from output_text.delta on the public plan route. Never commit on EOF.
                if(!event.isNull("error"))throw error(0,event,false);
                if(event.has("status"))require("completed".equals(event.opt("status")));
                JSONObject response=event.optJSONObject("response");
                if(response==null&&event.has("response"))throw new Fault("回答の完了通知を読めません。");
                String finalText=response==null?"":finalText(response);
                if(!finalText.isEmpty())return readable(finalText);
                if(partial.length()==0)throw new Fault("完了通知に表示できる本文がありません。");
                return readable(partial.toString());
            default: break;
        }
        return null;
    }
    static String read(InputStream stream)throws Exception{
        PlanStream parser=new PlanStream();
        BufferedInputStream in=new BufferedInputStream(stream);
        ByteArrayOutputStream line=new ByteArrayOutputStream();
        boolean cr=false,start=true;
        for(int i=0;i<MAX_BYTES;i++){
            int b=in.read();
            if(b<0)break;
            if(b==10&&cr){cr=false;continue;}
            cr=b==13;
            if(b==10||cr) {
                String s=decode(line.toByteArray());line.reset();
                if(start&&s.startsWith("\uFEFF"))s=s.substring(1);start=false;
                String answer;
                try {answer=parser.accept(s);}
                catch(Fault fault){
                    if(!INVALID.equals(fault.getMessage()))throw fault;
                    throw new Fault("回答イベントの構造または長さが想定外です。");
                }catch(Exception malformed){throw new Fault("回答イベントの一部を読めませんでした。");}
                if(answer!=null)return answer;
            }else{
                require(line.size()<MAX_LINE);line.write(b);
            }
        }
        throw new Fault("回答の完了を確認できません。自動再送はしません。");
    }
}
