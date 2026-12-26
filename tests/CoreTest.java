package dev.kanalink.pocket.core;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import static dev.kanalink.pocket.core.Wire.*;
import static dev.kanalink.pocket.core.Book.*;
import dev.kanalink.pocket.core.Wire.Reader;

public class CoreTest {
    static int checks;
    static void yes(boolean b){ checks++; if(!b) throw new AssertionError("check "+checks); }
    static void eq(Object a,Object b){checks++;if(!Objects.equals(a,b)) throw new AssertionError("check "+checks+": "+a+" != "+b);}
    interface Step {void tryIt() throws Exception;}
    static void bad(Step s){ try{s.tryIt();throw new AssertionError("expected failure");}catch(Exception expected){checks++;} }
    static String repeat(String s,int n){StringBuilder b=new StringBuilder();while(n-->0)b.append(s);return b.toString();}
    static class Store implements Save {
        byte[] bytes; boolean fail;
        @Override public void write(byte[] data)throws IOException{if(fail) throw new IOException(); bytes=data;}
    }
    static class Stub implements Relay {
        List<Work> requests=Collections.synchronizedList(new ArrayList<Work>());
        Completion last;
        @Override public void start(Work w, Completion c){requests.add(w);last=c;}
    }
    static Book fresh(Store store)throws IOException {return Book.create(Book.newId(),"テスト",store,()->{});}
    static final Profile P=Profile.preset(0);
    static void typography() {
        eq(Kana.full("ｶﾞぱう゛ ウ\u3099 ｱｲ ABCａ１２ ひらがな\r\nん\r！"),"ガパヴ ヴ アイ ABCA12 ヒラガナ\nン\n!");
        eq(Kana.full("ｺﾝﾆﾁﾊ｡"),"コンニチハ。");
        Profile small=new Profile(8,8,2,false,"");
        Kana.Pages lines=Kana.layout(small,"1234567が\nぱぴぷぺぽ\r\nＡＢＣ");
        eq(lines.count,3);eq(lines.text(1,1),"1234567");eq(lines.text(1,2),"ｶﾞ");
        eq(lines.text(2,1),"ﾊﾟﾋﾟﾌﾟﾍﾟ");eq(lines.text(2,2),"ﾎﾟ");eq(lines.text(3,1),"ABC");
        eq(lines.text(3,2),"");eq(lines.replacements,0);
        eq(hex(Kana.layout(P,"あがぱー。").row(1,1)),"B1B6DECADFB0A1");
        // At the last cell of the last row, the pair must move to page 2 intact.
        String[][] marks={{"が","ｶﾞ"},{"ｶﾞ","ｶﾞ"},{"カ\u3099","ｶﾞ"},{"ぱ","ﾊﾟ"},{"ﾊﾟ","ﾊﾟ"},{"ハ\u309a","ﾊﾟ"}};
        for(int w=8;w<=40;w++)for(int h=1;h<=8;h++){
            Profile edge=new Profile(8,w,h,false,"");
            String before=repeat("1\r\n",h-1);
            for(String[] mark:marks){
                Kana.Pages next=Kana.layout(edge,before+repeat("A",w-1)+mark[0]+"Ｂ");
                eq(next.count,2);eq(next.text(1,h),repeat("A",w-1));
                eq(next.text(2,1),mark[1]+"B");eq(next.replacements,0);
                Kana.Pages fits=Kana.layout(edge,before+repeat("A",w-2)+mark[0]);
                eq(fits.count,1);eq(fits.text(1,h),repeat("A",w-2)+mark[1]);
            }
        }
        System.out.println("OK  264 layouts · 6 voiced-kana forms at and across page boundaries");
        eq(Kana.layout(P,"漢😀\u001b").replacements,3);
        eq(Kana.layout(P,"漢😀\u001b").text(1,1),"???");
        eq(Kana.layout(small,"12345678\n        ").count,1);
        eq(Kana.layout(small,"12345678\n\n").count,2);
        eq(Kana.layout(small,"\nあ\nい").text(2,1),"ｲ");
        eq(Kana.layout(small,"").count,1);
        bad(()->lines.row(0,1));bad(()->lines.row(4,1));bad(()->lines.row(1,3));
        bad(()->Kana.layout(P,repeat("A",4097)));
        bad(()->Kana.layout(new Profile(8,8,1,false,""),repeat("\n",1000)));
        bad(()->new Profile(1,41,4,false,""));bad(()->new Profile(2,7,4,false,""));
        bad(()->new Profile(0,24,0,false,""));bad(()->new Profile(0,24,9,false,""));
        bad(()->new Profile(0,32,4,false,"01"));bad(()->new Profile(0,32,4,false,repeat("AB",63)));
        StringBuilder alt=new StringBuilder();
        for(int i=0;i<63;i++)alt.append(Integer.toHexString(0xdf-i));
        Profile custom=new Profile(8,24,2,false,alt.toString());
        eq(hex(Kana.layout(custom,"。ガ").row(1,1)),"DFCAA2");
        eq(custom.decode(unhex("DF")),"｡");
        yes(P.chart().contains("ｱ  B1 (177)"));
        yes(P.chart().contains("ﾟ  DF (223)"));
        yes(custom.chart().contains("｡  DF (223)"));
        eq(small.sample()[1],"ｱｲｳｴｵ");
        Profile roman=new Profile(8,40,4,true,"");
        eq(Kana.layout(roman,"カッパ ト シャシン、キャット。").text(1,1),"KAPPA TO SHASHIN,KYATTO.");
        bad(()->roman.decode(unhex("B1")));bad(()->P.decode(unhex("00")));
        for(int i=0;i<256;i++){
            final int v=i;
            if(i>=32&&i<=126 || i>=161&&i<=223) eq(P.encode(P.decode(new byte[]{(byte)i}).charAt(0)),i);
            else bad(()->P.decode(new byte[]{(byte)v}));
        }
        Random rng=new Random(34);
        String pool="ヤユヨガギグパピプペポヴアイウエオット。デモ ABCD123";
        for(int test=0;test<900;test++){
            Profile p=new Profile(rng.nextInt(9),8+rng.nextInt(33),1+rng.nextInt(8),false,"");
            StringBuilder s=new StringBuilder();
            for(int i=rng.nextInt(320);i>0;i--)s.append(pool.charAt(rng.nextInt(pool.length())));
            StringBuilder reconstructed=new StringBuilder();
            Kana.Pages pg=Kana.layout(p,s.toString());
            for(int page=1;page<=pg.count;page++)for(int row=1;row<=p.rows;row++){
                String l=pg.text(page,row);
                yes(l.length()<=p.cols && !l.startsWith("ﾞ")&&!l.startsWith("ﾟ"));
                reconstructed.append(l);
            }
            eq(Kana.full(reconstructed.toString()),s.toString());
        }
        System.out.println("OK  kana, code pages, wrapping, 900 random screen round trips");
    }
    static List<Frame> feed(Reader r, String s, long now){
        ArrayList<Frame> a=new ArrayList<>();
        for(char c:s.toCharArray()){Frame f=r.take(c,now);if(f!=null)a.add(f);}
        return a;
    }
    static void parser(){
        Frame h=new Frame('H',ZERO);
        String l=h.line();
        System.out.println("K1 hello "+l);
        for(End end:End.values())eq(loop(h,end).line(),l);
        Reader r=new Reader();
        eq(feed(r,l+"\r\n\""+l+"\"\n"+l+"\r",42).size(),3);
        eq(r.invalid,0L);
        for(int i=0;i<l.length();i++){
            String altered=l.substring(0,i)+(l.charAt(i)=='0'?'1':'0')+l.substring(i+1);
            bad(()->Frame.parse(altered));
        }
        Frame max=new Frame('Q',"0123456789AB",0,0,repeat("B1",96));
        eq(max.line().length(),MAX_FRAME);
        eq(feed(r,"\""+max.line()+"\"\n",200).size(),1);
        bad(()->new Frame('Q',ZERO,0,0,repeat("F",193)));
        bad(()->new Frame('Q',ZERO,0,9,""));
        bad(()->unhex("ABC"));bad(()->unhex("FFzz"));
        eq(feed(r,repeat("A",50000)+l+"\r"+l+"\n",250).size(),1);
        eq(feed(r,"\u001b"+l+"\n\u00ff"+l+"\n\n",280).size(),0);
        eq(r.invalid,3L);
        feed(r,l.substring(0,8),450);r.tick(2950);
        eq(feed(r,l.substring(8)+"\r"+l+"\n",3000).size(),1);eq(r.timeouts,1L);
        Reader slow=new Reader();for(int i=0;i<l.length();i++)slow.take(l.charAt(i),i*650L);
        eq(slow.timeouts,1L);eq(slow.take(13,15000),null);
        Random random=new Random(296);
        for (int i=0;i<400000;i++)eq(r.take(random.nextInt(256),4000+i/100),null);
        eq(feed(r,"\n"+l+"\r",9000).size(),1);
        long before=r.invalid;
        for(int n=0;n<1500;n++){
            byte[] buf=new byte[random.nextInt(97)]; random.nextBytes(buf);
            Frame q=new Frame('Q',"FEED1234ABCD",0,0,hex(buf));
            eq(loop(q,End.CRLF).body,hex(buf));
        }
        eq(r.invalid,before);
        System.out.println("OK  bounded parser, CR/LF/CRLF, timeout & resync, 400000 fuzz bytes");
    }

    static void protocol() throws Exception {
        Store memory=new Store();
        Book b=fresh(memory);
        Protocol p=new Protocol(P,b,true,Mode.ECHO,null,null);
        Frame h=p.exchange(new Frame('H',ZERO));eq(h.op,'T');eq(h.body,"324K");
        Frame q=new Frame('Q',h.ticket,0,0,"B1B6DECADFB0A1");
        Frame a=p.exchange(q);eq(a.op,'A');eq(a.page,1);
        eq(p.preview(a.ticket,1)[0],"ｱｶﾞﾊﾟｰ｡");eq(b.size(),1);
        eq(p.exchange(q).line(),a.line());eq(b.size(),1);
        eq(p.exchange(new Frame('Q',h.ticket,0,0,"B6")).body,"03");
        eq(p.exchange(new Frame('Q',"DEAD00000001",0,0,"B6")).body,"02");
        eq(p.handle(new Frame('R',h.ticket)),null);
    }

    static void replay()throws Exception{
        Store s=new Store();Book b=fresh(s);
        Protocol p=new Protocol(P,b,true,Mode.DEMO,null,null);
        Frame h=p.exchange(new Frame('H',ZERO));
        for(String body:new String[]{"","0","GG","00","0A","1B","FF","A0","20","DE"})
            eq(p.exchange(new Frame('Q',h.ticket,0,0,body)).body,"01");
        eq(b.size(),0);eq(p.handle(new Frame('R',h.ticket)),null);
        eq(p.exchange(new Frame('K',h.ticket)).op,'E');
        eq(p.exchange(new Frame('G',h.ticket,1,1,"")).body,"04");
        Frame q=new Frame('Q',h.ticket,0,0,"4142");
        Frame a=p.exchange(q); eq(a.page,3);
        eq(p.exchange(new Frame('S',h.ticket)).line(),a.line());
        eq(p.exchange(new Frame('G',h.ticket,4,1,"")).body,"05");
        eq(p.exchange(new Frame('G',h.ticket,1,5,"")).body,"05");
        eq(p.exchange(new Frame('G',h.ticket,1,0,"")).body,"05");
        eq(p.exchange(new Frame('B',h.ticket)).body,"04");
        eq(p.exchange(new Frame('L',ZERO)).ticket,h.ticket);
        for(int i=0;i<Profile.MODELS.length;i++) {
            Profile profile=Profile.preset(i);
            Protocol target=new Protocol(profile,b,true,Mode.ECHO,null,null);
            int count=target.exchange(new Frame('L',ZERO)).page;
            for(int n=count;n>=1;n--) {
                String[] lines=target.preview(h.ticket,n);
                eq(lines.length,4);
                for(String l:lines)yes(l.length()<=profile.cols);
            }
        }
        Turn phone=b.submit(b.ticket(false),"違う由来",false,Mode.ECHO,null);
        eq(p.exchange(new Frame('S',phone.ticket)).body,"04");
        eq(p.exchange(new Frame('G',phone.ticket,1,1,"")).body,"04");
        eq(p.exchange(new Frame('L',ZERO)).ticket,h.ticket);
        Frame next=p.demoQuestion();
        eq(p.exchange(new Frame('B',next.ticket)).ticket,h.ticket);
        eq(p.exchange(new Frame('F',h.ticket)).ticket,next.ticket);
        Book copy=Book.restore(b.id,s.bytes,s,()->{});
        Protocol reconnected=new Protocol(P,copy,true,Mode.RELAY,null,null);
        eq(reconnected.exchange(q).line(),a.line());eq(copy.size(),3);
        bad(()->Book.restore(Book.newId(),s.bytes,s,()->{}));
        bad(()->Book.restore(b.id,Arrays.copyOf(s.bytes,s.bytes.length-1),s,()->{}));
        bad(()->Book.restore(b.id,new byte[MAX_BYTES+1],s,()->{}));
        eq(new Protocol(P,fresh(new Store()),true,Mode.ECHO,null,null).exchange(q).body,"02");
        System.out.println("OK  per-session isolation, read older/newer turns, all presets including OM-53B and custom, replay after restart");
    }
    static void api()throws Exception{
        Store s=new Store(); Book b=fresh(s);Stub relay=new Stub();
        Frame q=new Frame('Q',b.ticket(true),0,0,"B1");
        Protocol p=new Protocol(P,b,true,Mode.RELAY,relay,null);
        s.fail=true;eq(p.exchange(q).body,"07");eq(relay.requests.size(),0);eq(b.size(),0);
        s.fail=false;
        ExecutorService pool=Executors.newFixedThreadPool(8);
        ArrayList<Future<Frame>> results=new ArrayList<>();
        for(int i=0;i<60;i++) results.add(pool.submit(()->new Protocol(P,b,true,Mode.RELAY,relay,null).exchange(q)));
        for(Future<Frame> r:results)eq(r.get().op,'W');
        pool.shutdown();
        eq(relay.requests.size(),1);eq(b.size(),1);
        Book recovered=Book.restore(b.id,s.bytes,s,()->{});
        eq(new Protocol(P,recovered,true,Mode.RELAY,relay,null).exchange(q).body,"10");eq(relay.requests.size(),1);
        eq(p.demoQuestion().body,"06");eq(p.exchange(new Frame('S',q.ticket)).op,'W');
        relay.last.finish("がぱ");relay.last.finish("フタツメ");eq(b.at(0).answer,"ガパ");
        eq(p.exchange(q).op,'A');eq(relay.requests.size(),1);
        b.submit(b.ticket(false),"デモ",false,Mode.DEMO,null);
        p.demoQuestion();eq(relay.requests.get(1).history.size(),1);relay.last.finish("カナ\u0000");
        eq(b.at(2).state,State.FAILED);
        eq(b.at(2).display(),"AI ノ コタエ ミカクニン\nジドウ サイソウ ナシ");
        eq(b.at(2).answer,"");
        eq(p.exchange(new Frame('L',ZERO)).ticket,q.ticket);
        eq(p.exchange(new Frame('S',b.at(2).ticket)).body,"10");
        for(String invalid:new String[]{null,"","   ","ガ\u0007",repeat("カ",PocketText.MAX_INPUT+1),"カ\u202eナ","カ\uD834","カ\uDD1E","[1]","🙂"}) {
            p.demoQuestion();relay.last.finish(invalid);eq(b.at(b.size()-1).state,State.FAILED);
        }
        for(int i=0;i<6;i++) {p.demoQuestion();relay.last.finish("ヘンジ");}
        eq(relay.requests.get(relay.requests.size()-1).history.size(),4);
        Frame w=p.demoQuestion();s.fail=true;relay.last.finish("ヘンジ");yes(b.fault());
        eq(p.exchange(new Frame('S',w.ticket)).op,'A');eq(p.demoQuestion().body,"07");
        Book full=fresh(new Store());
        for(int i=0;i<LIMIT;i++) full.submit(full.ticket(false),"A",false,Mode.ECHO,null);
        bad(()->full.submit(full.ticket(false),"A",false,Mode.ECHO,null));
        System.out.println("OK  durable reservation, 60 concurrent duplicate submissions, context & failures");
    }
    static void pump() throws Exception {
        Book b=fresh(new Store()); Protocol p=new Protocol(P,b,true,Mode.ECHO,null,null);
        String hello=new Frame('H',ZERO).line();
        String id=b.ticket(true);
        String q=new Frame('Q',id,0,0,"B6DE").line();
        class Clock implements Pump.Clock {
            long now;
            public long now(){return now;}
            public void waitMillis(int t){now+=t;}
        }
        class Port implements Pump.Port {
            String input=hello+"\r\n"+q+"\n"+q+"\n"+new Frame('G',id,1,1,"").line()+"\r";
            List<String> output=new ArrayList<>();
            boolean closed;
            public int read(byte[] dst,int timeout) {
                eq(timeout,150);
                if(input.isEmpty())return -1;
                int n=Math.min(input.length(),7);
                byte[] a=input.substring(0,n).getBytes(StandardCharsets.US_ASCII);
                input=input.substring(n);System.arraycopy(a,0,dst,0,n);return n;
            }
            public void write(byte[] bytes,int timeout)throws IOException {
                eq(timeout,5500);
                String s=new String(bytes,StandardCharsets.US_ASCII);yes(s.endsWith("\r"));
                output.add(s.trim());
            }
            public void close(){closed=true;}
        }
        Clock time=new Clock();
        Port port=new Port();
        Pump pump=new Pump(p,time,(rawRx,r,t,x,y)->{},End.CR,500);
        pump.run(port);
        eq(port.output.size(),4);yes(port.closed);eq(time.now,2000L);
        eq(Frame.parse(port.output.get(3)).body,"B6DE");eq(b.size(),1);
        Port lost=new Port(){public void write(byte[] bytes,int timeout)throws IOException{throw new IOException("timeout");}};
        bad(()->pump.run(lost));yes(lost.closed);
        Port flood=new Port();flood.input=repeat(hello+"\n",40);
        bad(()->new Pump(p,time,(rawRx,r,t,x,y)->{},End.CR,0).run(flood));yes(flood.closed);
        Pump stopped=new Pump(p,time,(rawRx,r,t,x,y)->{},End.CRLF,0); stopped.stop();
        Port offline=new Port();stopped.run(offline);yes(offline.closed);yes(offline.output.isEmpty());
        System.out.println("OK  fragmented USB mock, bounded waits, disconnect, flood limit and close");
    }

    static void manual()throws Exception{
        Store s=new Store();Book before=fresh(s);Stub relay=new Stub();
        Protocol input=new Protocol(P,before,true,Mode.MANUAL,relay,null);
        Frame q=new Frame('Q',before.ticket(true),0,0,"B1B6DECADFB0A1");
        eq(input.exchange(q).op,'W');eq(input.exchange(q).op,'W');eq(before.size(),1);
        eq(input.exchange(new Frame('L',ZERO)).ticket,q.ticket);
        eq(before.pendingManual().question,"アガパー。");eq(relay.requests.size(),0);
        Book b=Book.restore(before.id,s.bytes,s,()->{});
        Protocol p=new Protocol(P,b,true,Mode.MANUAL,relay,null);
        eq(p.exchange(new Frame('S',q.ticket)).op,'W');
        eq(p.exchange(new Frame('G',q.ticket,1,1,"")).op,'W');
        eq(p.exchange(q).op,'W');eq(b.size(),1);
        for(String invalid:new String[]{"","漢字","\u001bカ","ア\u200f",repeat("A",2049)}){
            bad(()->b.resolveManual(q.ticket,invalid));yes(b.waiting());
        }
        bad(()->b.resolveManual(ZERO,"テスト"));
        s.fail=true;bad(()->b.resolveManual(q.ticket,"がぱ"));s.fail=false;yes(b.waiting());
        eq(b.resolveManual(q.ticket,"がぱ ＡＢＣ\r\nカ").answer,"ガパ ABC\nカ");eq(b.pendingManual(),null);
        eq(p.exchange(q).op,'A');eq(p.exchange(new Frame('S',q.ticket)).op,'A');
        eq(p.preview(q.ticket,1)[0],"Q: ｱｶﾞﾊﾟｰ｡");eq(p.preview(q.ticket,1)[1],"A: ｶﾞﾊﾟ ABC");
        eq(p.preview(q.ticket,1)[2],"ｶ");
        bad(()->b.resolveManual(q.ticket,"ベツ"));
        String id=p.demoQuestion().ticket;
        eq(b.resolveManual(id,null).state,State.CANCELLED);
        eq(p.exchange(new Frame('S',id)).body,"10");
        eq(p.exchange(new Frame('L',ZERO)).ticket,q.ticket);
        eq(relay.requests.size(),0);
        b.submit(b.ticket(false),"質問",false,Mode.RELAY,relay);
        eq(relay.requests.get(0).history.size(),0);
        relay.last.finish("カイワ");
        System.out.println("OK  manual handoff, recovery, rejection, save, cancel, no dispatch or API history");
    }

    static void review()throws Exception {
        Store store=new Store();Book writing=fresh(store);
        Stub relay=new Stub();
        String q="ガパ ABC",a="ハイ。\n\nコタエ[1]";
        String id=writing.submit(writing.ticket(true),q,true,Mode.RELAY,relay).ticket;
        relay.last.finish(a);
        String local=writing.submit(writing.ticket(false),"PRIVATE",false,Mode.ECHO,null).ticket;
        Book b=Book.restore(writing.id,store.bytes,x->{throw new AssertionError("read changed history");},()->{});
        for(int model:new int[]{Profile.PB1000,Profile.OM53B,Profile.E500,Profile.VX4}) {
            Profile p=Profile.preset(model);
            for(Mode current:Mode.values()) {
                Protocol view=new Protocol(p,b,true,current,null,null);
                Frame last=view.exchange(new Frame('L',ZERO));
                eq(last.ticket,id);eq(last.page,1);
                String[] rows=view.preview(id,1);
                eq(Arrays.asList(rows),Arrays.asList("Q: ｶﾞﾊﾟ ABC","A: ﾊｲ｡","","ｺﾀｴ[1]"));
                eq(view.exchange(new Frame('G',local,1,1,"")).body,"04");
                eq(view.exchange(new Frame('S',id)).ticket,id);
            }
            int w=p.cols;
            for(String group:new String[]{"ｶﾞ","ﾊﾟ","[1]"}) {
                String lead=repeat("X",w-4);
                Kana.Pages edge=Kana.dialogue(p,lead+group+"\r\nZ",repeat("Y",w-5)+group+"\r\nオワリ");
                yes(!edge.questionOmitted);eq(edge.count,2);eq(edge.text(1,1),"Q: "+lead);eq(edge.text(1,2),group);
                eq(edge.text(1,3),"Z");eq(edge.text(1,4),"A: "+repeat("Y",w-5));
                eq(edge.text(2,1),group);eq(edge.text(2,2),"ｵﾜﾘ");
                eq(edge.row(1,4).length,w-2);
            }
            for(String blank:new String[]{null,""," \t ","　","\u00a0"})eq(Kana.dialogue(p,blank,a).text(1,1),"ﾊｲ｡");
            eq(Kana.dialogue(p,repeat("\uFDFA",512),a).text(1,1),"ﾊｲ｡");
        }
        Profile oneLine=new Profile(8,8,1,false,"");
        Kana.Pages old=Kana.dialogue(oneLine,"X","ア"+repeat("\n",998));
        yes(old.questionOmitted);eq(old.count,999);eq(old.text(1,1),"ｱ");
        eq(b.size(),2);eq(b.find(id).question,q);eq(b.find(id).answer,a);eq(relay.requests.size(),1);
        System.out.println("OK  Q/A display, old USB turns, CRLF, page edges, unchanged data and source isolation");
    }

    public static void main(String[] args)throws Exception {
        typography();parser();protocol();replay();api();manual();review();pump();
        System.out.println("PASS "+checks+" checks");
    }
}
