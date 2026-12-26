package dev.kanalink.pocket.core;

import java.util.*;
import java.nio.charset.StandardCharsets;
import java.io.IOException;
import static dev.kanalink.pocket.core.Wire.*;

/** Synthetic K2 control/data, abnormal line boundaries, storage and physical-port semantics. */
public final class FastTest {
    static int assertions;
    static void expect(boolean b) {
        if(!b)throw new AssertionError("K2 assertion "+assertions);
        assertions++;
    }
    static String repeat(String s,int n) {
        StringBuilder x=new StringBuilder();
        while(n-->0)x.append(s);
        return x.toString();
    }
    static byte[] bytes(String s) { return s.getBytes(StandardCharsets.ISO_8859_1); }
    static String text(byte[] b) { return new String(b,StandardCharsets.ISO_8859_1); }
    static String question(String id,String body) {return "K2QB"+id+dec(body.length())+body+body+"!";}
    static Packet parse(String line) {
        Reader parser=new Reader();
        for(byte q:bytes(line))expect(parser.read(q&255,0,true)==null);
        return parser.read(13,0,true);
    }
    static String exchange(Protocol p,String line) {
        Packet f=parse(line);
        expect(f!=null);
        return text(p.reply(f,End.CRLF));
    }
    static Book book() throws Exception {return Book.create(Book.newId(),"test",b->{},()->{});}
    static Protocol usb(Book b) {return new Protocol(Profile.preset(4),b,true,Book.Mode.ECHO,null,null);}
    static void parser() throws Exception {
        String id="ABCD9012EF34";
        String raw="!\","+text(unhex("A1B6DECADFDF"))+"  ";
        String q=question(id,raw);
        Packet f=parse("\""+q+"\"");
        expect(f.fast() && f.tag=='B' && f.frame.body.equals(hex(bytes(raw))));
        expect(parse(question(id,repeat("A",96)))!=null);
        expect(parse(question(id,repeat("A",97)))==null);
        // Losing any single byte from a question must not result in an accepted question.
        for(int i=0;i<q.length();i++)expect(parse(q.substring(0,i)+q.substring(i+1))==null);
        for(int i=19;i<q.length()-1;i++)expect(parse(q.substring(0,i)+"Z"+q.substring(i+1))==null);
        for(String bad:new String[]{"","!","K2","K2HA","K2H1!","K2HAB!","K2RA!","K2LA!!","K2TB"+id+"!",
                "K2GA"+ZERO+"001!","K2GA"+id+"000!","K2GA"+id+"002X!","K2GA"+id+"+12!",
                "K2SA"+id.toLowerCase(Locale.ROOT)+"!","K2FZ"+id+"A!","K2EZ04!","K2QZ"+id+"001Xy!",
                "K2QZ"+id+"001XX",question(id,""),question(ZERO,"ABC"),"\"K2HA!","K2HA!\"",
                question(id,"ABC").replace("003","002"),repeat("K",500)})expect(parse(bad)==null);
        for(int x=0;x<256;x++) {
            boolean good=(x>=32 && x<=126) || (x>=161 && x<=223);
            expect((parse(question(id,Character.toString((char)x)))!=null)==good);
        }
        Reader parser=new Reader();
        for(byte b:bytes("K2HA"))parser.read(b,0,true);
        parser.tick(IDLE_MS);
        for(byte b:bytes("!K2HA!\r\n"))expect(parser.read(b,IDLE_MS,true)==null);
        expect(parser.timeouts==1 && parser.received==0);
        for(int i=0;i<7;i++)parser.read('A',5000+i*2000,true);
        expect(parser.timeouts==2);
        parser.read(13,18000,true);
        for(byte b:bytes("K2LA!\n"))parser.read(b,18000,true);
        expect(parser.received==1);
        Random random=new Random(620);
        for(int i=0;i<500000;i++){
            Packet pkt=parser.read(random.nextInt(256),18001L+i,true);
            if(pkt!=null) {
                expect(pkt.fast() && "LGHQSBF".indexOf(pkt.frame.op)>=0);
            }
        }
        parser.read(13,520000,true);
        long count=parser.received;
        for(byte b:bytes("K2HA!\r\n"+new Frame('H',ZERO).line()+"\r\n"))parser.read(b,520001,true);
        expect(parser.received-count==2);
        System.out.println("OK  K2 alphabet, 500000 random bytes, all single Q deletions, corruption, timeouts, K1 resync");
    }
    static void conversations() throws Exception {
        final byte[][] snapshot=new byte[1][];
        Book b=Book.create(Book.newId(),"test",data->snapshot[0]=data,()->{});
        String id=b.ticket(true);
        String body=text(unhex("B6DECADF"));
        String ask=question(id,body);
        for(Profile p:new Profile[]{Profile.preset(1),new Profile(6,32,4,false,""),new Profile(4,31,4,false,""),
                new Profile(4,32,4,true,""),new Profile(4,32,3,false,"")}) {
            expect(exchange(new Protocol(p,b,true,Book.Mode.ECHO,null,null),ask).equals("K2EB11!\r\n"));
        }
        expect(exchange(new Protocol(Profile.preset(4),b,false,Book.Mode.ECHO,null,null),ask).equals("K2EB11!\r\n"));
        expect(b.size()==0);
        Protocol p=usb(b);
        expect(exchange(p,"K2HA!").equals("K2TA"+id+"!\r\n"));
        String first=exchange(p,ask);
        expect(first.equals("K2PB"+id+"001001004"+body+"!\r\n"));
        expect(b.size()==1 && b.at(0).question.equals("ガパ"));
        expect(exchange(p,ask).equals(first));
        expect(exchange(p,question(id,"ABC")).equals("K2EB03!\r\n"));
        Book reopened=Book.restore(b.id,snapshot[0],data->snapshot[0]=data,()->{});
        p=usb(reopened);
        expect(exchange(p,ask).equals(first) && reopened.size()==1);
        expect(exchange(p,"K2GB"+id+"001!").equals(first));
        expect(exchange(p,"K2GB"+id+"002!").equals("K2EB05!\r\n"));
        String local=reopened.ticket(false);
        reopened.submit(local,"NO USB",false,Book.Mode.ECHO,null);
        expect(exchange(p,"K2GB"+local+"001!").equals("K2EB04!\r\n"));
        expect(exchange(p,"K2BB"+local+"!").equals("K2EB04!\r\n"));
        expect(exchange(p,"K2LB!").equals(first));
        String next=reopened.ticket(true);
        String second=exchange(p,question(next,"ABC123"));
        expect(exchange(p,"K2BB"+next+"!").equals(first));
        expect(exchange(p,"K2FB"+id+"!").equals(second));
        expect(exchange(p,"K2FB"+next+"!").equals(second));
        expect(exchange(p,"K2BB"+id+"!").equals(first));
        expect(exchange(p,"K2FB"+local+"!").equals("K2EB04!\r\n"));
        expect(exchange(p,"K2FB"+reopened.ticket(true)+"!").equals("K2EB04!\r\n"));
        expect(reopened.size()==3 && p.handle(new Frame('F',next)).body.equals("04"));
        expect(p.handle(new Frame('G',id,1,1,"")).body.equals("B6DECADF"));
        Book remote=book();
        final int[] calls={0};
        final Book.Completion[] callback={null};
        Protocol relay=new Protocol(Profile.preset(4),remote,true,Book.Mode.RELAY,
                (w,c)->{calls[0]++;callback[0]=c;},null);
        String rid=remote.ticket(true),rq=question(rid,"Q");
        String pending="K2WB"+rid+"!\r\n";
        expect(exchange(relay,rq).equals(pending)&&exchange(relay,rq).equals(pending));
        expect(exchange(relay,"K2SB"+rid+"!").equals(pending));
        callback[0].finish("ガパ");
        String displayed="Q: Q"+repeat(" ",28)+"A: "+body;
        expect(exchange(relay,rq).equals("K2PB"+rid+"001001039"+displayed+"!\r\n"));
        expect(exchange(relay,"K2SB"+rid+"!").equals(exchange(relay,"K2LB!")));
        expect(calls[0]==1 && remote.size()==1);
        String failed=remote.ticket(true);
        String poll="K2SC"+failed+"!";
        expect(exchange(relay,question(failed,"TEST")).equals("K2WB"+failed+"!\r\n"));
        expect(exchange(relay,poll).equals("K2WC"+failed+"!\r\n"));
        callback[0].finish(null);
        expect(exchange(relay,poll).equals("K2EC10!\r\n"));
        expect(exchange(relay,"K2SC"+remote.ticket(true)+"!").equals("K2EC04!\r\n"));
        expect(exchange(usb(book()),poll).equals("K2EC04!\r\n"));
        expect(exchange(relay,"K2LB!").startsWith("K2PB"+rid));
        expect(calls[0]==2 && remote.size()==2);
        System.out.println("PASS K2 same-ticket S -> W/E10, unknown and other session -> E04, LAST skips failures");
        System.out.println("OK  K2 exact PB profile, history isolation, restore, manual/relay tickets, K1 interoperability");
    }
    static void om53b() throws Exception {
        // Earlier settings (including the original AI-1000/LISP preset) retain their keys.
        String[] old={"VX-4","Z-1GR","FX-890P","Z-1","PB-1000","AI-1000","PC-E500","PC-E200","カスタム"};
        for(int i=0;i<old.length;i++){
            Profile p=Profile.preset(i);
            expect(old[i].equals(p.name()) && p.supportsK2()==(i==0||i==4||i==6));
        }
        Profile p=Profile.preset(Profile.OM53B);
        expect(p.supportsK2() && p.name().equals("AI-1000＋OM-53B") && p.terminal().equals("AI2"));
        expect(p.decode(unhex("B6DECADF")).equals("ｶﾞﾊﾟ"));
        Book b=book();
        String id=b.ticket(true), ask=question(id,text(unhex("B6DECADF")));
        String map="";
        for(int i=161;i<=223;i++)map+=Integer.toHexString(i);
        for(Profile wrong:new Profile[]{Profile.preset(5),new Profile(9,31,4,false,""),
                     new Profile(0,31,4,false,""),new Profile(0,32,3,false,""),
                     new Profile(0,32,4,true,""),new Profile(0,32,4,false,map),
                     new Profile(9,32,3,false,""),new Profile(9,32,4,true,""),new Profile(9,32,4,false,map)})
            expect(exchange(new Protocol(wrong,b,true,Book.Mode.ECHO,null,null),ask).equals("K2EB11!\r\n"));
        expect(b.size()==0);
        Protocol ai=new Protocol(p,b,true,Book.Mode.ECHO,null,null);
        String answer=exchange(ai,ask);
        expect(answer.equals("K2PB"+id+"001001004"+text(unhex("B6DECADF"))+"!\r\n"));
        expect(answer.equals(exchange(ai,ask)) && b.size()==1);
        expect(answer.equals(exchange(usb(b),"K2LB!")));
        expect(exchange(new Protocol(p,b,false,Book.Mode.ECHO,null,null),ask).equals("K2EB11!\r\n"));
        System.out.println("PASS OM-53B separate opt-in profile, old indices, replay and USB book compatibility");
    }
    static void screen(Profile p) throws Exception {
        int limit=p.cols*4-1;
        for(int row=1;row<=4;row++){
            int width=p.cols-(row==4?1:0);
            String lead=repeat("R\n",row-1);
            String s=lead+repeat("A",width-1)+"ガパ";
            Kana.Pages pages=Kana.layout(p,s);
            expect(pages.text(1,row).length()==width-1);
            expect(pages.text(row==4?2:1,row%4+1).equals("ｶﾞﾊﾟ"));
            expect(Kana.layout(p,lead+repeat("A",width-2)+"パ").text(1,row).endsWith("ﾊﾟ"));
            expect(Kana.layout(p,lead+repeat("A",width-2)+"[1]").text(row==4?2:1,row%4+1).equals("[1]"));
        }
        String id="0123456789AB";
        Kana.Pages longText=Kana.layout(p,repeat("A",limit)+"B");
        expect(longText.count==2);
        expect(text(Fast.screen('C',id,1,longText,End.CRLF)).equals("K2PC"+id+"001002"+dec(limit)+repeat("A",limit)+"!\r\n"));
        expect(text(Fast.screen('C',id,2,longText,End.CR)).equals("K2PC"+id+"002002001B!\r"));
        expect(text(Fast.screen('C',id,1,Kana.layout(p,"\n\n\n"),End.CRLF)).equals("K2PC"+id+"001001000!\r\n"));
        expect(text(Fast.screen('C',id,1,Kana.layout(p,"A\n\nB !  "),End.CRLF)).endsWith("A"+repeat(" ",p.cols*2-1)+"B !  !\r\n"));
        Random r=new Random(8743);
        for(int n=0;n<300;n++) {
            StringBuilder input=new StringBuilder();
            String alphabet="がぎぱゅコアイウエオ0012,.!\"  \n";
            for(int i=r.nextInt(512);i>=0;i--)input.append(alphabet.charAt(r.nextInt(alphabet.length())));
            Kana.Pages pages=Kana.layout(p,input.toString());
            for(int page=1;page<=pages.count;page++) {
                String s=text(Fast.screen('F',id,page,pages,End.CRLF));
                expect(s.length()<=limit+28 && s.endsWith("!\r\n"));
                String payload=s.substring(25,s.length()-3);
                if(p.model==Profile.E500)expect(!payload.contains(","));
                expect(s.substring(22,25).equals(dec(payload.length())));
                payload+=repeat(" ",limit+1-payload.length());
                for(int row=0;row<4;row++) {
                    String rowText=text(pages.row(page,row+1));
                    expect(payload.substring(p.cols*row,p.cols*(row+1)).equals(rowText+repeat(" ",p.cols-rowText.length())));
                }
            }
        }
        System.out.println("OK  "+p.terminal()+" "+p.cols+"x4 packed pages, empty rows, raw marks and lower-right guard");
    }
    static class Port implements Pump.Port,Pump.Clock {
        String data;
        int reads;
        long now;
        List<Integer> waits=new ArrayList<>();
        List<String> writes=new ArrayList<>();
        boolean closed;
        Port(String data){this.data=data;}
        public long now(){return now;}
        public void waitMillis(int n){waits.add(n);now+=n;}
        public int read(byte[] dst,int timeout) {
            expect(timeout>0);
            if(data.isEmpty())return -1;
            int n=Math.min(data.length(),1+reads++%13);
            System.arraycopy(bytes(data.substring(0,n)),0,dst,0,n);
            data=data.substring(n);return n;
        }
        public void write(byte[] msg,int timeout) throws IOException {expect(timeout>0);writes.add(text(msg));}
        public void close(){closed=true;}
    }
    static void pump() throws Exception {
        // RUN 2 exchanges only a ticket, leaving the conversation empty.
        Profile vx=Profile.preset(Profile.VX4);
        expect(vx.name().equals("VX-4") && vx.terminal().equals("VX4") && vx.supportsK2());
        Book clean=book();
        String tid=clean.ticket(true);
        Protocol link=new Protocol(vx,clean,true,Book.Mode.ECHO,null,null);
        Port probe=new Port("K2HA!\r\n");
        List<String> samples=new ArrayList<>();
        new Pump(link,probe,(raw,r,t,x,y)->samples.add(raw+"/"+r+"/"+t),End.CRLF,Pump.AUTO).run(probe);
        expect(probe.closed && samples.get(samples.size()-1).equals("7/1/1"));
        expect(clean.size()==0 && tid.equals(clean.ticket(true)));
        expect(probe.writes.equals(Collections.singletonList("K2TA"+tid+"!\r\n")));
        expect(probe.waits.equals(Collections.singletonList(100)));
        System.out.println("OK  VX4 RUN 2 CRLF 7 bytes, H/T only, no stored question");
        // The direct-mode preflight in docs/E500.md never creates a turn.
        Book test=book();
        String ticket=test.ticket(true);
        Port serial=new Port("K2HA!\r\n");
        Profile sharp=Profile.preset(Profile.E500);
        Protocol e5=new Protocol(sharp,test,true,Book.Mode.ECHO,null,null);
        List<String> counts=new ArrayList<>();
        new Pump(e5,serial,(rawRx,r,t,x,y)->counts.add(rawRx+"/"+r+"/"+t+"/"+x+"/"+y),End.CRLF,300).run(serial);
        // Split reads include CR in the third chunk and LF alone in the last one.
        expect(counts.get(0).equals("1/0/0/0/0"));
        expect(counts.contains("6/1/0/0/0") && counts.contains("6/1/1/0/0"));
        expect(counts.get(counts.size()-1).equals("7/1/1/0/0"));
        Port incomplete=new Port("K2H");
        counts.clear();
        new Pump(e5,incomplete,(rawRx,r,t,x,y)->counts.add(rawRx+"/"+r+"/"+t),End.CRLF,300).run(incomplete);
        expect(counts.get(counts.size()-1).equals("3/0/0") && incomplete.writes.isEmpty());
        Port broken=new Port("K2HA!\r\n"){
            @Override public void write(byte[] msg,int timeout)throws IOException {throw new IOException("disconnected");}
        };
        counts.clear();
        try {
            new Pump(e5,broken,(rawRx,r,t,x,y)->counts.add(rawRx+"/"+r+"/"+t),End.CRLF,300).run(broken);
            throw new AssertionError("write must fail");
        }catch(IOException expected){expect(broken.closed && counts.get(counts.size()-1).equals("6/1/0"));}
        System.out.println("OK  E5 raw RX, parsed requests and completed writes stay distinct");
        expect(serial.writes.equals(Collections.singletonList("K2TA"+ticket+"!\r\n")));
        expect(serial.waits.equals(Collections.singletonList(300)));
        expect(test.size()==0 && test.ticket(true).equals(ticket));
        System.out.println("OK  E5 K2HA! preflight, no stored question");
        Book b=book();
        String q=question(b.ticket(true),text(unhex("B6DECADF")));
        String legacy=new Frame('H',ZERO).line();
        Port port=new Port(legacy+"\nK2HA!\r\n"+q.replace("004","003")+"\r\n"+q+"\r\n"+q+"\r\n");
        long[] stats=new long[4];
        new Pump(usb(b),port,(rawRx,r,t,bad,time)->{
            stats[0]=r;stats[1]=t;stats[2]=bad;stats[3]=time;
        },End.CRLF,Pump.AUTO).run(port);
        expect(Arrays.equals(stats,new long[]{4,4,1,0}) && b.size()==1 && port.closed);
        expect(port.waits.equals(Arrays.asList(700,100,100,100)));
        expect(port.writes.get(0).startsWith("K1T") && port.writes.get(2).equals(port.writes.get(3)));
        Port bad=new Port(repeat("K2HA!\n",13));
        try {
            new Pump(usb(b),bad,(rawRx,r,t,x,y)->{},End.CRLF,0).run(bad);
            throw new AssertionError();
        } catch(IOException expected) {expect(bad.closed && bad.writes.size()==12);}
        System.out.println("OK  K1 / K2 mixed driver, delays, replay, rate bound and port close");
    }
    static void compare() throws Exception {
        Book b=book();
        String id=b.ticket(true);
        b.submit(id,"TEST",true,Book.Mode.DEMO,null);
        Protocol p=usb(b);
        for(int page=1;page<=3;page++) {
            int prior=0;
            for(int i=1;i<=4;i++){
                Frame get=new Frame('G',id,page,i,"");
                prior+=get.bytes(End.CRLF).length+p.handle(get).bytes(End.CRLF).length;
            }
            String request="K2GA"+id+dec(page)+"!";
            int fast=request.length()+2+exchange(p,request).length();
            expect(fast<prior);
            if(page==2)expect(fast==164 && prior==354);
            System.out.printf(Locale.ROOT,"DEMO %d   K1: %d bytes / 4 RTT   K2: %d bytes / 1 RTT   K2 line time @2400: %.3f s%n",
                    page,prior,fast,fast/240.0);
        }
    }
    public static void main(String[] args) throws Exception {
        parser();conversations();om53b();screen(Profile.preset(4));screen(Profile.preset(Profile.OM53B));
        screen(Profile.preset(Profile.E500));screen(Profile.preset(Profile.VX4));pump();compare();
        System.out.println("PASS K2 "+assertions+" checks");
    }
}
