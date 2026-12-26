package dev.kanalink.pocket.core;

import java.io.*;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** A conversation is a private transactional snapshot. No remote or USB supplied filenames. */
public final class Book {
    public static final int LIMIT=128, MAX_BYTES=1_800_000, PHONE_LIMIT=512, ANSWER_LIMIT=2048;
    private static final int MAGIC=0x4B4C0101, WITH_LINKS=0x4B4C0102;
    private static final SecureRandom RANDOM=new SecureRandom();
    public static final String DEMO =
            "ポケコン カラ コンニチハ!\n" +
            "ココ ハ デモ ノ カイワ デス。\n" +
            "ヨミヤスイ ナガサ ニ、\n" +
            "スマホ ガ ブン ヲ ワケマス。\n" +
            "ガギグゲゴ ト パピプペポ ハ\n" +
            "テン モ 1 モジ デ カゾエマス。\n" +
            "ギョウ ノ サイゴ ニ キタラ\n" +
            "マトメテ ツギ ノ ギョウ ヘ。\n" +
            "マエ ノ ページ ニ モドッテ\n" +
            "モウ イチド ヨメマス。\n" +
            "ツギ ハ エコー デ スキナ\n" +
            "コトバ ヲ オクッテ ミテネ。";

    public enum Mode { ECHO, DEMO, RELAY, MANUAL }
    public enum State { PENDING, DONE, FAILED, CANCELLED }
    public interface Save { void write(byte[] data) throws IOException; }
    public interface Completion {
        void finish(String answer);
        default void finish(String answer,List<Source> sources) { finish(answer); }
    }
    public interface Relay {
        default boolean available() { return true; }
        default long holdMillis() {return 0;}
        default int historyLimit() { return 4; }
        void start(Work work, Completion callback);
    }
    public interface Observer { void changed(); }

    public static final class Turn {
        public final String ticket, question, answer;
        public final boolean usb;
        public final Mode mode;
        public final State state;
        public final long time;
        public final List<Source> sources;
        private Turn(String ticket,String question,String answer,boolean usb,Mode mode,State state,long time) {
            this(ticket,question,answer,usb,mode,state,time,Collections.emptyList());
        }
        private Turn(String ticket,String question,String answer,boolean usb,Mode mode,State state,long time,List<Source> links) {
            this.ticket=ticket; this.question=question; this.answer=answer; this.usb=usb; this.mode=mode; this.state=state; this.time=time;
            if (!links.isEmpty() && (mode!=Mode.RELAY || state!=State.DONE)) throw new IllegalArgumentException("sources");
            sources=Source.checked(links,answer);
        }
        public String display() {
            if (state==State.PENDING&&mode==Mode.MANUAL) return usb?"スマホ デ ヘンジ ヲ イレテネ。\nホゾン シタラ 5 デ カクニン。":
                    "シツモン ヲ コピー シテネ。\nヘンジ ヲ ココ ニ ハリツケテネ。";
            if (state==State.PENDING) return "ヘンジ ヲ マッテ イマス...";
            if (state==State.CANCELLED) return "トリケシマシタ。";
            if (state==State.FAILED) return (mode==Mode.RELAY?"AI ノ コタエ ミカクニン":"ジュシン ミカクニン")+"\nジドウ サイソウ ナシ";
            return answer;
        }
    }

    /** Only earlier successful relay turns of this conversation are used as context. */
    public static final class Work {
        public final String id, question;
        public final List<Turn> history;
        Work(String sessionId, Turn request, List<Turn> turns,int historyLimit) {
            id=sessionId+request.ticket;
            question=request.question;
            ArrayList<Turn> h=new ArrayList<>();
            for(int i=turns.size()-1; i>=0 && h.size()<Math.min(100,historyLimit); i--) {
                Turn t=turns.get(i);
                if (t.mode==Mode.RELAY && t.state==State.DONE && t.usb==request.usb) h.add(0,t);
            }
            history=Collections.unmodifiableList(h);
        }
    }

    public static final class Problem extends Exception {
        public final String code;
        public Problem(String code,String reason) { super(reason); this.code=code; }
    }
    public final String id, name;
    private final Save save;
    private final Observer observer;
    private List<Turn> turns=new ArrayList<>();
    private String nextLocal, nextUsb;
    private boolean storageError;

    private static String random(int count) {
        byte[] v=new byte[count];
        RANDOM.nextBytes(v);
        return Wire.hex(v);
    }
    private String fresh() {
        String s;
        do { s=random(6); } while(s.equals(Wire.ZERO)||s.equals(nextUsb)||s.equals(nextLocal)||find(s)!=null);
        return s;
    }
    public static String newId() { return random(16); }
    private Book(String id,String name,Save save,Observer observer) {
        if (!id.matches("[A-F0-9]{32}") || name.trim().isEmpty() || name.length()>40 ||
                name.matches("(?s).*[\\p{Cc}\\p{Cf}].*")) throw new IllegalArgumentException("会話名は空白以外の40字以内です");
        this.id=id; this.name=name; this.save=save; this.observer=observer;
    }
    public static Book create(String id,String name,Save save,Observer observer) throws IOException {
        Book b=new Book(id,name.trim(),save,observer);
        b.nextLocal=b.fresh(); b.nextUsb=b.fresh();
        b.commit(b.turns,b.nextLocal,b.nextUsb);
        return b;
    }

    private void commit(List<Turn> list,String local,String usb) throws IOException {
        ByteArrayOutputStream buffer=new ByteArrayOutputStream();
        try(DataOutputStream out=new DataOutputStream(buffer)) {
            boolean links=false;
            for(Turn t:list) if(!t.sources.isEmpty()) {links=true;break;}
            out.writeInt(links?WITH_LINKS:MAGIC); out.writeUTF(id); out.writeUTF(name);
            out.writeUTF(local); out.writeUTF(usb); out.writeInt(list.size());
            for(Turn t:list) {
                out.writeUTF(t.ticket); out.writeBoolean(t.usb);
                out.writeUTF(t.mode.name()); out.writeUTF(t.state.name()); out.writeLong(t.time);
                out.writeUTF(t.question); out.writeUTF(t.answer);
                if (links) {
                    out.writeByte(t.sources.size());
                    for(Source s:t.sources)out.writeUTF(s.url);
                }
            }
        }
        if (buffer.size()>MAX_BYTES) throw new IOException("snapshot size");
        save.write(buffer.toByteArray());
        turns=list; nextLocal=local; nextUsb=usb;
    }

    /** A process death during a paid request is treated as ambiguous. Never dispatch it again. */
    public static Book restore(String expected,byte[] data,Save save,Observer observer) throws IOException {
        if(data.length>MAX_BYTES) throw new IOException("size");
        try(DataInputStream in=new DataInputStream(new ByteArrayInputStream(data))) {
            int version=in.readInt();
            if ((version!=MAGIC && version!=WITH_LINKS) || !in.readUTF().equals(expected)) throw new IOException("header");
            Book b=new Book(expected,in.readUTF(),save,observer);
            b.nextLocal=in.readUTF(); b.nextUsb=in.readUTF();
            int count=in.readInt();
            Set<String> ids=new HashSet<>();
            for(String s:new String[]{Wire.ZERO,b.nextLocal,b.nextUsb})
                if (!Wire.validId(s)||!ids.add(s)) throw new IOException("ticket");
            if(count<0||count>LIMIT) throw new IOException("turns");
            for(int i=0; i<count; i++) {
                String ticket=in.readUTF();
                boolean usb=in.readBoolean();
                Mode mode=Mode.valueOf(in.readUTF());
                State state=State.valueOf(in.readUTF());
                long time=in.readLong();
                String question=in.readUTF(),answer=in.readUTF();
                if(!Wire.validId(ticket)||!ids.add(ticket)||question.isEmpty()||question.length()>PHONE_LIMIT||
                        answer.length()>ANSWER_LIMIT || (state==State.DONE)==answer.isEmpty())
                    throw new IOException("record");
                if(state==State.PENDING&&mode!=Mode.MANUAL)state=State.FAILED;
                if(state==State.PENDING&&i!=count-1)throw new IOException("pending");
                int links=version==WITH_LINKS?in.readUnsignedByte():0;
                if(links>Source.MAX_COUNT)throw new IOException("sources");
                List<Source> sources=new ArrayList<>();
                for(int j=0;j<links;j++)sources.add(new Source(in.readUTF()));
                b.turns.add(new Turn(ticket,question,answer,usb,mode,state,time,sources));
            }
            if (in.read()!=-1) throw new IOException("tail");
            return b;
        } catch(IllegalArgumentException invalid) { throw new IOException("record",invalid); }
    }

    public synchronized int size() { return turns.size(); }
    public synchronized boolean fault() { return storageError; }
    public synchronized Turn at(int i) { return turns.get(i); }
    public synchronized String ticket(boolean usb) { return usb?nextUsb:nextLocal; }
    public synchronized Turn find(String id) {
        for(Turn t:turns) if(t.ticket.equals(id)) return t;
        return null;
    }
    public synchronized boolean waiting() {
        return !turns.isEmpty() && turns.get(turns.size()-1).state==State.PENDING;
    }
    public synchronized Turn pendingManual() {
        if(!waiting())return null;
        Turn last=turns.get(turns.size()-1);
        return last.mode==Mode.MANUAL?last:null;
    }
    public static String manualAnswer(String raw) {
        if(raw==null || raw.length()>ANSWER_LIMIT)
            throw new IllegalArgumentException("回答は 2048 文字以内です");
        if(raw.matches("(?s).*[\\x00-\\x08\\x0b\\x0c\\x0e-\\x1f\\x7f-\\x9f\\p{Cf}].*"))
            throw new IllegalArgumentException("回答に制御文字を含めることはできません");
        String normal=Kana.full(raw).trim();
        if(normal.isEmpty()||normal.length()>ANSWER_LIMIT)
            throw new IllegalArgumentException("回答は 1～2048 文字です");
        if(Kana.layout(new Profile(8,8,1,false,""),normal).replacements>0)
            throw new IllegalArgumentException("漢字・絵文字などをカタカナか英数に直してください");
        return normal;
    }
    /** A user-confirmed response, or an explicit cancellation. Never dispatches a network request. */
    public synchronized Turn resolveManual(String ticket,String raw) throws Problem {
        Turn t=pendingManual();
        if(t==null || !t.ticket.equals(ticket))throw new Problem("02","別の質問です。もう一度確認してください");
        String answer=raw==null?"":manualAnswer(raw);
        Turn result=new Turn(ticket,t.question,answer,t.usb,t.mode,raw==null?State.CANCELLED:State.DONE,t.time);
        List<Turn> list=new ArrayList<>(turns);
        list.set(list.size()-1,result);
        try {commit(list,nextLocal,nextUsb);}
        catch(IOException e){throw new Problem("07","保存できません。端末の空き容量を確認してください");}
        observer.changed();
        return result;
    }
    public synchronized Turn adjacent(boolean usb, String from, int direction) {
        int i=from.equals(Wire.ZERO) ? turns.size() : turns.indexOf(find(from));
        if(i<0 || (i<turns.size()&&turns.get(i).usb!=usb) || (direction!=1 && direction!=-1)) return null;
        for(i+=direction; i>=0 && i<turns.size(); i+=direction)
            if(turns.get(i).usb==usb&&(turns.get(i).state==State.DONE||turns.get(i).state==State.PENDING)) return turns.get(i);
        return null;
    }

    public synchronized Turn submit(String ticket, String question, boolean usb, Mode mode, Relay relay) throws Problem {
        Turn existing=find(ticket);
        if(existing!=null) {
            if(existing.usb!=usb || !existing.question.equals(question)) throw new Problem("03","異なる本文での再送");
            return existing;
        }
        if(!ticket(usb).equals(ticket)) throw new Problem("02","古い受付番号です");
        if (storageError) throw new Problem("07","端末の保存先を確認してください");
        if (waiting()) throw new Problem("06","前の回答を待っています");
        if (turns.size()>=LIMIT) throw new Problem("08","会話が満杯です。新しい会話を作ってください");
        if (question==null || question.trim().isEmpty() || question.length()>PHONE_LIMIT ||
                question.matches("(?s).*[\\x00-\\x08\\x0b\\x0c\\x0e-\\x1f\\x7f-\\x9f\\p{Cf}].*"))
            throw new Problem("01","本文は制御文字を除く 1～512 文字です");
        if (mode==Mode.RELAY && (relay==null||!relay.available())) throw new Problem("09","プラン送信の許可がありません");
        boolean remote=mode==Mode.RELAY;
        boolean pending=remote||mode==Mode.MANUAL;
        String output;
        try {
            output=pending?"":mode==Mode.DEMO?DEMO:Kana.full(question);
            if (output.length()>ANSWER_LIMIT) throw new IllegalArgumentException("too long");
            if (!pending) Kana.layout(new Profile(8,8,1,false,""),output);
        } catch (IllegalArgumentException e) { throw new Problem("01","表示範囲を超えました"); }
        Turn t=new Turn(ticket,question,output,usb,mode,pending?State.PENDING:State.DONE,System.currentTimeMillis());
        List<Turn> updated=new ArrayList<>(turns);
        updated.add(t);
        try { commit(updated,usb?nextLocal:fresh(),usb?fresh():nextUsb); }
        catch(IOException e) { throw new Problem("07","保存できません。送信を中止しました"); }
        observer.changed();
        if(remote) {
            try { relay.start(new Work(id,t,updated,relay.historyLimit()),new Completion(){
                @Override public void finish(String answer){complete(t,answer,Collections.emptyList());}
                @Override public void finish(String answer,List<Source> sources){complete(t,answer,sources);}
            }); }
            catch(RuntimeException error) { complete(t,null,Collections.emptyList()); }
        }
        return find(ticket);
    }

    public static String checkedAnswer(String raw) {
        String answer="";
        if (raw!=null && raw.length()<=ANSWER_LIMIT && !raw.trim().isEmpty()) {
            try {
                String normalized=Kana.full(raw);
                Kana.Pages test=Kana.layout(new Profile(8,8,1,false,""),normalized);
                int kana=0, latin=0;
                for(int j=0;j<normalized.length();j++){
                    char c=normalized.charAt(j);
                    if(c>='ァ'&&c<='ヶ')kana++;
                    if(c>='A'&&c<='Z')latin++;
                }
                if(normalized.length()<=ANSWER_LIMIT&&test.replacements==0&&kana>0&&
                        latin<=Math.max(12,kana)&&normalized.matches("[ァ-ヶー。、・「」\\n\\x20-\\x5F]+"))answer=normalized;
            } catch(IllegalArgumentException invalid) { /* fail closed */ }
        }
        return answer;
    }

    /** Bound the first USB read below PB2's own timeout. Object.wait releases the lock. */
    synchronized Turn awaitReply(Turn t,long millis){
        long until=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(Math.min(4200,Math.max(0,millis)));
        while(t.state==State.PENDING){
            long left=until-System.nanoTime();
            if(left<=0)break;
            try { wait(1+left/1000000L); } catch(InterruptedException stop){Thread.currentThread().interrupt();break;}
            Turn current=find(t.ticket);if(current==null)break;t=current;
        }
        return t;
    }

    private synchronized void complete(Turn t,String raw,List<Source> links) {
        int i=turns.indexOf(t);
        if(i<0 || t.state!=State.PENDING) return;
        String answer=checkedAnswer(raw);
        List<Turn> updated=new ArrayList<>(turns);
        Turn result=null;
        if(!answer.isEmpty())try {
            result=new Turn(t.ticket,t.question,answer,t.usb,t.mode,State.DONE,t.time,links);
        }catch(IllegalArgumentException invalid){ /* Never detach a web result from its sources. */ }
        updated.set(i,result==null?new Turn(t.ticket,t.question,"",t.usb,t.mode,State.FAILED,t.time):result);
        try { commit(updated,nextLocal,nextUsb); }
        catch(IOException e) {
            // Reservation is already durable. A restart sees FAILED; never pay for a retry.
            turns=updated; storageError=true;
        }
        notifyAll();
        observer.changed();
    }
}
