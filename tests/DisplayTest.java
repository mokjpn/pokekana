package dev.kanalink.pocket;

import dev.kanalink.pocket.core.*;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONArray;
import org.json.JSONObject;

import static dev.kanalink.pocket.PlanTest.*;

/** Synthetic model responses only. The same completed answer goes to history and to a narrow display. */
public final class DisplayTest {
    private static final int[] IDS={Profile.VX4,Profile.PB1000,Profile.E500,Profile.OM53B};
    private static final String RAW="東京 ノ 気温 ハ -5℃ デス。🙂\nｶﾞﾊﾟ,OK";
    private static void expect(boolean condition,String name) {
        if(!condition)throw new AssertionError(name);
    }
    private static void frames(Profile profile,Kana.Pages pages) {
        for(int page=1;page<=pages.count;page++)for(int n=1;n<=profile.rows;n++){
            byte[] row=pages.row(page,n);
            String text=profile.decode(row);
            expect(row.length<=profile.cols-(n==4?1:0),"reserved corner");
            expect(profile.model!=Profile.E500||text.indexOf(',')<0,"E5 separator");
            expect(!text.startsWith("ﾞ")&&!text.startsWith("ﾟ"),"split kana");
            for(byte b:row){
                int c=b&255;
                expect(c>=32&&c<=126||c>=161&&c<=223,"wire glyph");
            }
        }
    }
    private static void checkGuide(Profile profile,Book.Work w,boolean web)throws Exception{
        JSONObject request=PlanStream.question("fixture",w,false,web);
        String guide=request.getString("instructions");
        expect(w.display.model==profile.model,"wrong model");
        expect(guide.contains("1行"+profile.cols+"桁、1画面"+profile.rows+"行"),"geometry");
        for(String s:new String[]{"60字","180字","A-Z","0-9","!?+-*/=().:%<>","数字","符号","単位","絵文字","直し","カタカナ","ガやパ","2桁"})
            expect(guide.contains(s),"missing instruction "+s);
        expect(!guide.contains("なるべく")&&!guide.contains("32～40"),"ambiguous");
        expect(guide.contains("半角コンマ")== (profile.model==Profile.E500),"model exception");
        expect(guide.contains("標準の引用")==web && request.has("tools")==web,"web clause");
        expect(!request.getBoolean("store")&&request.getBoolean("stream")&&!request.has("max_output_tokens"),"response flags");
        expect(!request.toString().contains(w.id)&&!guide.contains(profile.name()),"private configuration");
        String alphabet=guide.substring(guide.indexOf("アイウ"),guide.indexOf("（ガやパ"));
        Kana.Pages declared=Kana.layout(profile,alphabet);
        expect(declared.replacements==0,"prompt alphabet");frames(profile,declared);
        expect(request.getJSONArray("input").length()==1,"extra input");
    }
    private static void origin(Profile profile,boolean usb,boolean web)throws Exception{
        byte[][] disk={null};
        Book b=Book.create(Book.newId(),"テスト",v->disk[0]=v,()->{});
        AtomicInteger posts=new AtomicInteger();
        DirectClient client=new DirectClient((net,w)->{
            checkGuide(profile,w,web);
            return net.respond("fixture",PlanStream.question("fixture",w,true,web));
        },"test",1,4,web,why->{throw new AssertionError(why);},System::nanoTime,
           ()->new PlanNet(u->{posts.incrementAndGet();return new Local(u,200,null,complete(RAW));}));
        try{
            String ticket=b.ticket(usb);
            Protocol host=new Protocol(profile,b,usb,Book.Mode.RELAY,client,null);
            Wire.Frame ask=new Wire.Frame('Q',ticket,0,0,"B6DECADF");
            if(usb)expect("WA".indexOf(host.exchange(ask).op)>=0,"request");
            else b.submit(ticket,"がぱ",false,Book.Mode.RELAY,client,profile);
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(4);
            synchronized(b){while(b.waiting()&&System.nanoTime()<deadline)b.wait(80);}
            Book.Turn t=b.find(ticket);
            expect(t.state==Book.State.DONE&&t.answer.equals(RAW),"mixed original");
            expect(t.question.equals(usb?"ガパ":"がぱ"),"unaltered question");
            if(usb)expect(host.exchange(ask).op=='A',"duplicate USB");
            else expect(b.submit(ticket,t.question,false,Book.Mode.RELAY,client,profile)==t,"duplicate phone");
            expect(posts.get()==1&&client.remaining()==0&&b.size()==1,"no retry");
            expect(client.noSearch(b.id,ticket)==web,"optional search");
            Kana.Pages pages=Kana.turn(profile,t);frames(profile,pages);
            expect(pages.count==1&&pages.replacements==1&&pages.adapted&&!pages.onPhone,"single missing emoji");
            String[] expected={"Q: ｶﾞﾊﾟ","A: ﾄｳｷｮｳ ﾉ ｷｵﾝ ﾊ -5ﾄﾞ(ｾｯｼ) ﾃﾞｽ｡?","ｶﾞﾊﾟ"+(profile.model==Profile.E500?"､":",")+"OK",""};
            String[] actual=host.preview(ticket,1);
            if(profile.cols==40)expect(Arrays.equals(expected,actual),Arrays.toString(actual));
            else expect(String.join("",expected).equals(String.join("",actual)),Arrays.toString(actual));
            Book restored=Book.restore(b.id,disk[0],v->{},()->{});
            expect(restored.at(0).answer.equals(RAW),"restore");
            restored.submit(restored.ticket(usb),"ツギ",usb,Book.Mode.RELAY,(work,cb)->{
                try{
                    String previous=PlanStream.question("fixture",work,true,false).getJSONArray("input").getJSONObject(1).getString("content");
                    expect(RAW.equals(previous),"do not train the next answer on substitutions");
                }catch(Exception e){throw new AssertionError(e);}
                cb.finish("A");
            },profile);
        }finally{client.close();}
    }
    private static void limits()throws Exception{
        String body=repeat("カ",Book.ANSWER_LIMIT-PocketText.SHORTENED.length()-1);
        for(String tail:new String[]{"😀","ｶﾞ","ﾊﾟ","は\u309a","カ\u3099","-567.12%","[1]","👩‍🔧"}){
            String source=body+tail+repeat("チ",200);
            String result=Book.checkedAnswer(source);
            expect(result.equals(body+PocketText.SHORTENED),"partial glyph or number "+tail);
            expect(Book.checkedAnswer(result).equals(result),"stable clipping");
        }
        String longText=repeat("ガ",PocketText.MAX_INPUT);
        String full=PlanStream.read(bytes(complete(longText)));
        expect(full.length()==Book.ANSWER_LIMIT&&full.endsWith(PocketText.SHORTENED),"long final");
        expect(PlanStream.read(bytes(delta(longText)+complete(null))).equals(full),"long streamed");
        reject(()->PlanStream.read(bytes(complete(longText+"パ"))));
        reject(()->PlanStream.read(bytes(delta(longText))));
        reject(()->PlanStream.read(bytes(complete("ニセ ノ シュッテン［１］"))));
        reject(()->PlanStream.read(bytes(complete("コタエ https://example.org/"))));
        reject(()->PlanStream.read(bytes(complete(repeat("カ",3000)+"\u0000"))));
        for(String bad:new String[]{"","\n\t","　","…","[1]","🔋","カ\u0000","カ\u202eナ","A\u200dB","シ\u001b","ア\uDC00"})
            expect(Book.checkedAnswer(bad).isEmpty(),"unsafe input");
        for(String good:new String[]{"ガパ。","0","42","ABC","a","カ"+repeat("A",13),"カ{B}","電圧","2**3**4","こたえは👩‍🔧です"})
            expect(!Book.checkedAnswer(good).isEmpty(),"displayable "+good);
        expect(Book.checkedAnswer("2**3**4").equals("2**3**4"),"math");
        for(int id:IDS){
            Profile p=Profile.preset(id);
            Book b=Book.create(Book.newId(),"テスト",v->{},()->{});
            String[] raw={"ガパ！","日本語と漢字","東京の天気は晴れ","天気は曇り","1mW≠1MW","5mV→12V","2×3÷6=1","100円","1Mbps","2²","A🥝ガパ","蕨餅","山田 ヲ ヨブ","a",longText,repeat("\uFDFA",2048)};
            String[] before={"ｶﾞﾊﾟ!","ﾆﾎﾝｺﾞﾄｶﾝｼﾞ","ﾄｳｷｮｳﾉﾃﾝｷﾊﾊﾚ","ﾃﾝｷﾊｸﾓﾘ","1ﾐﾘﾜｯﾄ!=1ﾒｶﾞﾜｯﾄ","5ﾐﾘﾎﾞﾙﾄ->12V","2*3/6=1","100ｴﾝ","1ﾒｶﾞﾋﾞｯﾄ/ﾋﾞｮｳ","2^2","A?ｶﾞﾊﾟ","(ｽﾏﾎ ﾃﾞ ｶｸﾆﾝ)","?? ｦ ﾖﾌﾞ","A","ｶﾞｶﾞ","(ｽﾏﾎ ﾃﾞ ｶｸﾆﾝ)"};
            for(int j=0;j<raw.length;j++){
                String datum=raw[j];
                Book.Turn turn=b.submit(b.ticket(true),"Q",true,Book.Mode.RELAY,(w,c)->c.finish(datum),p);
                expect(turn.state==Book.State.DONE,"state "+j);
                Kana.Pages pages=Kana.turn(p,turn);
                frames(p,pages);
                expect(pages.text(1,2).startsWith("A: "+before[j]),j+": "+pages.text(1,2));
                expect(pages.onPhone==(j==11||j==15),"phone notice "+j);
            }
        }
    }
    static void cited()throws Exception{
        String link=SearchTest.URL;
        String raw="東京ノ 気温 ハ 3℃。";
        String ok=SearchTest.completeWeb("completed",raw,new JSONArray().put(SearchTest.citation(link,0,raw.length())));
        PlanSearch search=new PlanSearch();
        expect(PlanStream.read(bytes(ok),search).equals(raw+"[1]")&&search.sources().size()==1,"mixed citation");
        String longAnswer=raw+repeat("カ",3200);
        String two=SearchTest.completeWeb("completed",longAnswer,new JSONArray()
            .put(SearchTest.citation(link,0,raw.length())).put(SearchTest.citation(link+"/2",3000,3001)));
        search=new PlanSearch();
        expect(PlanStream.read(bytes(two),search).equals(raw+"[1]"+PocketText.SHORTENED)&&search.sources().size()==1,"cited prefix");
        for(String hidden:new String[]{"［１］","【1】","[1️]","https://example.org","WWW.example.org","\u0001"}){
            reject(()->SearchTest.parse(SearchTest.completeWeb("completed",longAnswer+hidden,
                    new JSONArray().put(SearchTest.citation(link,0,raw.length())))));
        }
        reject(()->SearchTest.parse(SearchTest.completeWeb("completed",longAnswer,new JSONArray().put(SearchTest.citation(link,3000,3001)))));
        reject(()->SearchTest.parse(SearchTest.completeWeb("completed",raw,new JSONArray())));
        reject(()->SearchTest.parse(SearchTest.completeWeb("completed",SearchTest.LABEL,new JSONArray()
                .put(SearchTest.citation(link,0,SearchTest.LABEL.length())))));
    }
    public static void main(String[] args)throws Exception{
        String[] labels={"VX-4","PB-1000","PC-E500","AI-1000＋OM-53B"};
        expect(Arrays.equals(Profile.choices(),labels),"picker");
        for(int i=0;i<IDS.length;i++)expect(Profile.position(IDS[i])==i&&Profile.atPosition(i)==IDS[i],"stored ID");
        for(int bad:new int[]{-1,1,2,3,5,7,8,10,9999})expect(Profile.position(bad)==-1,"hidden");
        reject(()->Profile.atPosition(-1));reject(()->Profile.atPosition(4));
        limits();cited();
        for(int id:IDS)for(boolean usb:new boolean[]{true,false})for(boolean web:new boolean[]{true,false})
            origin(Profile.preset(id),usb,web);
        System.out.println("PASS 4 picker IDs, 16 paths, instructions, glyphs, unresolved names, units, bounds, citations, restore, no retry");
    }
}
