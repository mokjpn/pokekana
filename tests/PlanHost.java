package dev.kanalink.pocket;

import dev.kanalink.pocket.core.*;
import java.io.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.json.*;
import static dev.kanalink.pocket.PlanTest.*;

/** Pipes exercise the production PB2, AI2, E5 and VX4 protocol and completion path. Only the TLS connection is a fixture. */
public final class PlanHost {
    static final class Console implements Pump.Port,Pump.Clock {
        long now;
        final CountDownLatch waiting=new CountDownLatch(1);
        public int read(byte[] dst,int timeout)throws IOException{
            now+=210;return System.in.read(dst,0,13);
        }
        public void write(byte[] bytes,int timeout){
            if(bytes[2]=='W')waiting.countDown();
            System.out.write(bytes,0,bytes.length);System.out.flush();
        }
        public void close(){}
        public long now(){return now;}
        public void waitMillis(int ms){now+=ms;}
    }
    /** A conversation saved while PB2 was connected. Change the machine and the USB session. */
    private static Book restored() throws Exception {
        byte[][] image={null};
        Book saved=Book.create(Book.newId(),"FOG",b->image[0]=b,()->{});
        Book.Relay fixture=(work,answer)->answer.finish("ポプラ");
        saved.submit(saved.ticket(true),"キノ ナマエヲ キメテ",true,Book.Mode.RELAY,fixture);
        saved.submit(saved.ticket(false),"PRIVATE",false,Book.Mode.RELAY,fixture);
        return Book.restore(saved.id,image[0],b->image[0]=b,()->{});
    }
    private static void switchTerminal(boolean history,int model)throws Exception{
        Book book=restored();
        Console port=new Console();
        AtomicInteger sent=new AtomicInteger();
        DirectClient relay=new DirectClient((net,w)->{
            check(sent.incrementAndGet()==1);
            JSONObject q=PlanStream.question("MODEL",w,history);
            JSONArray input=q.getJSONArray("input");
            check(!q.toString().contains("PRIVATE"));
            check(input.length()==(history?3:1));
            check(input.getJSONObject(input.length()-1).getString("content").equals("サッキノ キハ"));
            if(history){
                check(input.getJSONObject(0).getString("content").equals("キノ ナマエヲ キメテ"));
                check(input.getJSONObject(1).getString("content").equals("ポプラ"));
                check(input.getJSONObject(1).getString("role").equals("assistant"));
            }
            return history?"キハ ポプラ":"ドノ キ デスカ";
        },"Test",1,history,m->{throw new AssertionError(m);});
        try {
            Protocol p=new Protocol(Profile.preset(model),book,true,Book.Mode.RELAY,relay,null);
            new Pump(p,port,(rawRx,a,b,c,d)->{},Wire.End.CRLF,Pump.AUTO).run(port);
            check(book.size()==3 && sent.get()==1 && relay.remaining()==0);
            System.err.println("turns="+sent.get());
        }finally{relay.close();}
    }
    public static void main(String[]args)throws Exception{
        String mode=args[0];
        // Prepare the local HTTPS stub before timing the K2 request. Loading a JVM's
        // trust store for the first time is unrelated to the E5 400 ms polling window.
        new Local(new java.net.URL(Plan.RESPONSES),200,null,"");
        PlanStream.read(bytes(complete("テスト")));
        if(mode.equals("REOPEN_ON") || mode.equals("REOPEN_OFF")){
            int model=Boolean.getBoolean("terminal.vx4")?Profile.VX4:
                Boolean.getBoolean("terminal.e5")?Profile.E500:Boolean.getBoolean("terminal.ai2")?Profile.OM53B:Profile.PB1000;
            switchTerminal(mode.equals("REOPEN_ON"),model);
            return;
        }
        Book book=Book.create(Book.newId(),"PB2",data->{},()->{});
        Console port=new Console();
        AtomicInteger calls=new AtomicInteger(),reports=new AtomicInteger();
        boolean web=mode.startsWith("WEB");
        boolean multi=mode.equals("HISTORY");
        boolean edge=mode.equals("EDGE_GA")||mode.equals("EDGE_PA");
        DirectClient relay=new DirectClient((net,w)->{
            int number=calls.incrementAndGet();
            JSONObject body=PlanStream.question("MODEL",w,multi,web);
            check(w.display.cols==(Boolean.getBoolean("terminal.e5")?40:32));
            check(body.getString("instructions").contains("1行"+w.display.cols+"桁、1画面4行"));
            int n=multi&&number==2?3:1;
            check(body.getJSONArray("input").length()==n);
            JSONArray turns=body.getJSONArray("input");
            String expected=mode.equals("WEB_PLAIN")?"コンニチハ":(mode.equals("MAX_QA")||mode.equals("FULL"))?repeat("ガパ",24):edge?repeat("ガパ",Boolean.getBoolean("terminal.e5")?20:16):
                    number==1?"ハルノ ハナハ":"ガパ";
            check(turns.getJSONObject(n-1).getString("content").equals(expected));
            if(n==3){
                check(turns.getJSONObject(0).getString("content").equals("ハルノ ハナハ"));
                check(turns.getJSONObject(1).getString("content").equals("ハルノ ハナハ サクラ デス。"));
            }
            if(edge)return repeat("ア",Boolean.getBoolean("terminal.e5")?35:27)+(mode.equals("EDGE_GA")?"ガパ":"パガ");
            if(mode.equals("FULL"))return repeat("ガピグペボ",410).substring(0,Book.ANSWER_LIMIT);
            if(mode.equals("MAX_QA"))return "ガパ。\r\nカンマ,アリ。\rオワリ";
            check(!body.getBoolean("store")&&body.getBoolean("stream"));
            if(web){check("auto".equals(body.getString("tool_choice")));return net.respond("dummy",body);}
            if(mode.equals("SLOW")||mode.equals("SLOW_MIX"))check(port.waiting.await(6,TimeUnit.SECONDS));
            String text=number==2?"ガパ。":"ハルノ ハナハ サクラ デス。";
            if(mode.equals("SLOW_MIX"))text="東京ハ -5℃。😺\r\nABC,ガパ";
            if(mode.equals("PAGES"))text=repeat("ア",Boolean.getBoolean("terminal.e5")?159:127)+"ガパ。";
            String response=delta("ハルノ")+(mode.equals("INCOMPLETE")?"":complete(text));
            boolean compact=mode.equals("NO_HEADER");
            String stream=compact?delta(text)+data(new JSONObject().put("type","response.completed")
                .put("response",new JSONObject().put("status","completed").put("output",new JSONArray()))):response;
            PlanNet demo=new PlanNet(url->{
                check(Plan.RESPONSES.equals(url.toString()));
                return new Local(url,200,compact?null:"text/event-stream",stream);
            });
            return demo.respond("dummy",body);
        },"Offline",multi?5:1,multi?4:0,web,message->reports.incrementAndGet(),System::nanoTime,
             ()->new PlanNet(url->new Local(url,200,null,mode.equals("WEB_PLAIN")?complete("コンニチハ。"):
                    mode.equals("WEB_MISSING")?SearchTest.completeWeb("completed","コタエ",new JSONArray()):SearchTest.verified())));
        try {
            int model=Boolean.getBoolean("terminal.vx4")?Profile.VX4:
                Boolean.getBoolean("terminal.e5")?Profile.E500:Boolean.getBoolean("terminal.ai2")?Profile.OM53B:Profile.PB1000;
            Protocol protocol=new Protocol(Profile.preset(model),book,true,Book.Mode.RELAY,relay,null);
            new Pump(protocol,port,(rawRx,a,b,c,d)->{},Wire.End.CRLF,model==Profile.E500?300:Pump.AUTO).run(port);
            check(book.size()==(multi?2:1)&&!book.waiting());
            check(calls.get()==book.size());
            if(mode.equals("WEB"))check(book.at(0).sources.size()==1 && relay.receipt().contains("Web"));
            if(mode.equals("WEB_PLAIN"))check(book.at(0).sources.isEmpty()&&relay.receipt().contains("検索なし"));
            if(mode.equals("WEB_MISSING"))check(book.at(0).state==Book.State.FAILED&&book.at(0).answer.isEmpty());
            check(reports.get()==(mode.equals("INCOMPLETE")||mode.equals("WEB_MISSING")?1:0));
            System.err.println("turns="+book.size());
        }finally{relay.close();}
    }
}
