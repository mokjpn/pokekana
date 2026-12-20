package dev.kanalink.pocket;

import dev.kanalink.pocket.core.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.json.*;
import static dev.kanalink.pocket.PlanTest.*;

/** No credentials, network, search providers or device. Only synthetic SSE and conversations. */
public final class SearchTest {
    static final String URL="https://docs.example.org/facts?a=1&b=2", LABEL="[source]("+URL+")", RESULT="コタエ。";
    static JSONObject type(String value)throws Exception{return new JSONObject().put("type",value);}
    static JSONObject citation(String url,int begin,int end)throws Exception{
        return type("url_citation").put("url",url).put("title","unused").put("start_index",begin).put("end_index",end);
    }
    static String completeWeb(String status,String text,JSONArray notes)throws Exception{
        JSONObject msg=type("message").put("role","assistant").put("content",new JSONArray().put(
                type("output_text").put("text",text).put("annotations",notes)));
        JSONArray out=new JSONArray().put(type("web_search_call").put("status",status)).put(msg);
        return data(type("response.completed").put("response",new JSONObject().put("status","completed").put("output",out)));
    }
    static String verified()throws Exception{
        return completeWeb("completed",RESULT+LABEL,new JSONArray().put(citation(URL,RESULT.length(),RESULT.length()+LABEL.length())));
    }
    static String parse(String stream)throws Exception{return PlanStream.read(bytes(stream),new PlanSearch());}
    static void streams()throws Exception{
        PlanSearch p=new PlanSearch();
        check(PlanStream.read(bytes(verified()),p).equals("コタエ。[1]"));
        check(p.sources().size()==1&&p.sources().get(0).host.equals("docs.example.org"));
        check(new Source("https://example.org/空").url.equals("https://example.org/%E7%A9%BA"));
        reject(()->new Source("https://example.org/\u202Eabc"));
        String ack=data(type("response.web_search_call.completed").put("output_index",0));
        String small=ack+data(type("response.output_item.added").put("output_index",1).put("item",
                type("message").put("role","assistant").put("phase","commentary")))+
                data(type("response.output_text.delta").put("output_index",1).put("delta","コレハ トチュウ"))+
                data(type("response.output_text.delta").put("output_index",2).put("delta",RESULT))+
                data(type("response.output_text.annotation.added").put("output_index",2).put("annotation",citation(URL,0,4)))+
                data(type("response.output_text.done").put("output_index",2).put("text",RESULT));
        check(parse(small+complete(null)).equals(RESULT+"[1]"));
        check(parse(small+data(type("response.completed"))).equals(RESULT+"[1]"));
        String link="https://news.example.org/item";
        String rich=completeWeb("completed",RESULT+"リユウ。",new JSONArray()
                .put(citation(link,4,8)).put(citation(URL,0,4)).put(citation(URL,4,8)));
        check(parse(rich).equals("コタエ。[1]リユウ。[2][1]"));
        String item=data(type("response.output_item.done").put("output_index",2).put("item",
                type("message").put("phase","final_answer").put("role","assistant").put("content",
                new JSONArray().put(type("output_text").put("text",RESULT)
                        .put("annotations",new JSONArray().put(citation(URL,4,4)))))));
        check(parse(ack+item+complete(null)).equals(RESULT+"[1]"));
        reject(()->parse(ack+item)); // neither EOF nor a tool event commits a reply
        reject(()->parse(item+complete(null)));
        reject(()->parse(ack+complete("コタエ")));
        reject(()->parse(completeWeb("failed",RESULT,new JSONArray().put(citation(URL,0,4)))));
        reject(()->parse(completeWeb("completed",RESULT,new JSONArray().put(citation(URL,0,5)))));
        reject(()->parse(completeWeb("completed",RESULT,new JSONArray().put(citation(URL,-1,2)))));
        reject(()->parse(completeWeb("completed",RESULT+"[9]",new JSONArray().put(citation(URL,0,4)))));
        reject(()->parse(completeWeb("completed",RESULT+"［１］",new JSONArray().put(citation(URL,0,4)))));
        reject(()->parse(completeWeb("completed",RESULT+"【1】",new JSONArray().put(citation(URL,0,4)))));
        reject(()->parse(completeWeb("completed",RESULT+"https://bad.example/",new JSONArray().put(citation(URL,0,4)))));
        reject(()->parse(ack+data(type("response.refusal.done"))+verified()));
        reject(()->parse(ack+data(type("response.incomplete"))+verified()));
        for(String unsafe:new String[]{"javascript:alert(1)","file:///tmp/test","intent://bad","http://example.org/x",
                "https://127.0.0.1/","https://test@example.invalid/","https://[::1]/","https://example.org:123/",
                "https://x.local/","https://example.org/%0d%0A","https://bad.example/\\x","https://example.org/"+repeat("x",2100)})
            reject(()->parse(completeWeb("completed",RESULT,new JSONArray().put(citation(unsafe,0,4)))));
        JSONArray notes=new JSONArray();
        for(int i=0;i<9;i++)notes.put(citation(URL+i,0,4));
        reject(()->parse(completeWeb("completed",RESULT,notes)));
        System.out.println("PASS required search + annotations, complete/compact SSE, refusal, unsafe links, spoofed labels");
    }
    static Book.Turn waitUntilDone(Book book,String ticket)throws Exception{
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        synchronized(book){
            while(book.waiting()&&System.nanoTime()<end)book.wait(50);
        }
        check(!book.waiting());
        return book.find(ticket);
    }
    static void stored()throws Exception{
        byte[][] storage={null};
        Book.Save save=b->storage[0]=b;
        Book before=Book.create(Book.newId(),"TEST",save,()->{});
        before.submit(before.ticket(false),"OFFLINE",false,Book.Mode.ECHO,null);
        check(storage[0][3]==1);
        Book book=Book.restore(before.id,storage[0],save,()->{});
        AtomicInteger sent=new AtomicInteger();
        DirectClient d=new DirectClient((job,w)->job.respond("fake",PlanStream.question("demo",w,false,true)),
              "TEST",1,0,true,msg->{throw new AssertionError(msg);},System::nanoTime,
              ()->new PlanNet(url->{
                  check(Plan.RESPONSES.equals(url.toString()));sent.incrementAndGet();
                  return new Local(url,200,null,verified());
              }));
        try {
            String ticket=book.ticket(true);
            book.submit(ticket,"ナニ",true,Book.Mode.RELAY,d);
            Book.Turn t=waitUntilDone(book,ticket);
            check(t.answer.equals("コタエ。[1]")&&t.sources.size()==1);
            check(book.submit(ticket,"ナニ",true,Book.Mode.RELAY,d)==t);
            check(d.remaining()==0&&sent.get()==1&&storage[0][3]==2&&d.disclosure().contains("Web"));
            Book reopened=Book.restore(book.id,storage[0],save,()->{});
            check(reopened.at(0).sources.isEmpty()&&reopened.at(1).sources.get(0).url.equals(URL));
            reject(()->reopened.at(1).sources.clear());
            byte[] broken=storage[0].clone();broken[broken.length-URL.length()]='!';
            reject(()->Book.restore(book.id,broken,save,()->{}));
            reopened.submit(reopened.ticket(true),"ツギ",true,Book.Mode.RELAY,capture);
            JSONObject q=PlanStream.question("demo",work,true,false);
            check(!q.has("tools")&&!q.has("tool_choice")&&!q.has("reasoning"));
            check(!q.toString().contains("[1]")&&!q.toString().contains("example.org"));
            check(q.getJSONArray("input").getJSONObject(1).getString("content").equals(RESULT));
            JSONObject w=PlanStream.question("demo",work,true,true);
            check(w.getJSONArray("tools").length()==1&&w.getJSONArray("tools").getJSONObject(0).getString("type").equals("web_search"));
            check(w.getString("tool_choice").equals("required")&&w.getJSONObject("reasoning").getString("effort").equals("medium"));
            check(!w.getBoolean("store")&&w.getBoolean("stream")&&!w.has("background")&&!w.has("previous_response_id"));
        } finally {d.close();}
        System.out.println("PASS local citation storage, old snapshot upgrade, no source leakage to next request");
    }
    static void sustained()throws Exception{
        AtomicLong clock=new AtomicLong();
        AtomicInteger calls=new AtomicInteger();
        long minute=TimeUnit.MINUTES.toNanos(1);
        Book book=Book.create(Book.newId(),"TEST",x->{},()->{});
        DirectClient many=new DirectClient((n,w)->{
            int i=calls.getAndIncrement();
            check(i==w.history.size());
            JSONObject body=PlanStream.question("demo",w,true,false);
            check(body.getJSONArray("input").length()==2*i+1);
            return "テスト";
        },"TEST",100,100,false,x->{throw new AssertionError(x);},clock::get);
        try {
            book.submit(book.ticket(false),"NOT_FOR_USB",false,Book.Mode.RELAY,capture);
            for(int i=0;i<100;i++) {
                clock.addAndGet(14*minute);
                check(many.remaining()==100-i&&many.available());
                String id=book.ticket(true);
                book.submit(id,"トイ"+i,true,Book.Mode.RELAY,many);
                check(waitUntilDone(book,id).state==Book.State.DONE);
                check(book.submit(id,"トイ"+i,true,Book.Mode.RELAY,many).state==Book.State.DONE);
                check(calls.get()==i+1);
            }
            check(!many.available()&&calls.get()==100&&many.remaining()==0);
            reject(()->book.submit(book.ticket(true),"101",true,Book.Mode.RELAY,many));
            check(book.size()==101);
        } finally {many.close();}
        DirectClient expires=new DirectClient((n,w)->"ツギ","TEST",100,100,false,x->{},clock::get);
        try{
            String id=book.ticket(true);clock.addAndGet(14*minute);
            book.submit(id,"ツギ",true,Book.Mode.RELAY,expires);
            waitUntilDone(book,id);
            clock.addAndGet(14*minute);
            book.submit(id,"ツギ",true,Book.Mode.RELAY,expires); // replay must not extend the timer
            check(expires.available()&&expires.remaining()==99);
            clock.addAndGet(minute);check(!expires.available()&&expires.remaining()==0);
        }finally{expires.close();}
        reject(()->new DirectClient((n,w)->"テスト","X",101,false,x->{}));
        reject(()->new DirectClient((n,w)->"テスト","X",1,101,false,x->{},clock::get));
        Book b=Book.create(Book.newId(),"TEST",x->{},()->{});
        Book.Relay wide=new Book.Relay(){
            public int historyLimit(){return 100;}
            public void start(Book.Work w,Book.Completion callback){work=w;callback.finish(repeat("ア",1999));}
        };
        for(int i=0;i<102;i++)b.submit(b.ticket(true),"トイ"+i,true,Book.Mode.RELAY,wide);
        check(work.history.size()==100&&work.history.get(0).question.equals("トイ1"));
        JSONObject body=PlanStream.question("demo",work,true,true);
        JSONArray input=body.getJSONArray("input");int used=(input.length()-1)/2;
        check(used>1&&used<100&&input.length()%2==1&&utf(body.toString()).length<=65536);
        check(input.getJSONObject(0).getString("content").equals("トイ"+(101-used)));
        check(input.getJSONObject(input.length()-1).getString("content").equals("トイ101"));
        check(PlanStream.question("demo",work,false,true).getJSONArray("input").length()==1);
        System.out.println("PASS 100 unique prompts, 101st blocked, duplicate and 15-minute idle limit, recent full-pair byte cap");
    }
    public static void main(String[]args)throws Exception{
        streams();stored();sustained();System.out.println("PASS "+count+" web and session checks, offline");
    }
}
