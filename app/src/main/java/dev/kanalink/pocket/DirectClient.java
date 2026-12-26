package dev.kanalink.pocket;

import dev.kanalink.pocket.core.Book;
import java.util.Collections;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.concurrent.atomic.AtomicBoolean;

/** Explicitly armed session. A canceled or ambiguous generation never retries. */
final class DirectClient implements Book.Relay {
    interface Generator {String run(PlanNet net,Book.Work work)throws Exception;}
    private final Generator generator;
    private final Consumer<String> report;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private static final long IDLE=TimeUnit.MINUTES.toNanos(15);
    private final LongSupplier clock;
    private final Supplier<PlanNet> network;
    private long lastUse;
    final String label;
    final int history;
    final boolean web;
    private int count;
    private volatile boolean closed;
    private volatile String receipt="";
    String receipt(){return receipt;}
    // A session has at most 100 answers. Never infer a search mode for older stored turns.
    private final java.util.Set<String> plainTurns=ConcurrentHashMap.newKeySet();
    boolean noSearch(String bookId,String ticket){return plainTurns.contains(bookId+ticket);}
    private PlanNet active;
    private Runnable abort;

    DirectClient(PlanAccount account,Plan.Model model,int budget,int history,boolean web,Consumer<String> report) {
        this((net,work)->net.respond(account.bearer(net),PlanStream.question(model.slug,work,history>0,web)),
                model.label,budget,history,web,report,System::nanoTime);
    }
    DirectClient(Generator g,String name,int budget,boolean h,Consumer<String> listener) {
        this(g,name,budget,h?4:0,false,listener,System::nanoTime);
    }
    DirectClient(Generator g,String name,int budget,int h,boolean web,Consumer<String> listener,LongSupplier clock) {
        this(g,name,budget,h,web,listener,clock,PlanNet::new);
    }
    DirectClient(Generator g,String name,int budget,int h,boolean web,Consumer<String> listener,LongSupplier clock,Supplier<PlanNet> network) {
        if(budget!=1&&budget!=5&&budget!=10&&budget!=30&&budget!=50&&budget!=100)throw new IllegalArgumentException("limit");
        if(h!=0&&h!=4&&h!=10&&h!=25&&h!=50&&h!=100)throw new IllegalArgumentException("history");
        count=budget;label=name;history=h;this.web=web;generator=g;report=listener;
        this.clock=clock;this.network=network;lastUse=clock.getAsLong();
    }
    @Override public int historyLimit(){return history;}
    String disclosure() {
        return "この質問"+(history>0?"と、同じ会話・入力元の直近 "+history+" 往復までの AI 履歴":"だけ")
            +"を OpenAI に送ります。"+(web?"Web 検索オン（必要なときだけ）。検索語が検索提供元にも渡ることがあります。":"")
            +"ChatGPT プランの利用枠またはクレジットを使います。";
    }
    @Override public long holdMillis(){return 3800;}
    synchronized int remaining(){return closed||clock.getAsLong()-lastUse>=IDLE?0:count;}
    @Override public synchronized boolean available(){return remaining()>0&&active==null;}
    @Override public synchronized void start(Book.Work work,Book.Completion done){
        if(!available())throw new IllegalStateException();
        count--;lastUse=clock.getAsLong();
        receipt="";
        PlanNet job=network.get();active=job;
        AtomicBoolean delivered=new AtomicBoolean();
        Book.Completion once=answer->{
            if(delivered.compareAndSet(false,true)){
                synchronized(DirectClient.this){active=null;abort=null;}
                done.finish(answer,answer==null?Collections.emptyList():job.sources());
            }
        };
        abort=()->{job.stop();once.finish(null);};
        worker.execute(()->{
            String text=null;
            try{
                if(!job.stopped())text=generator.run(job,work);
                if(job.stopped()||text==null)throw new Plan.Fault("AI 回答を確認できませんでした。");
                if(web&&job.sources().isEmpty()&&!job.confirmedPlain()){
                    text=null;throw new Plan.Fault("検索結果の出典を確認できません。自動再送はありません。");
                }
                if(!job.stopped()&&web&&job.confirmedPlain()){
                    plainTurns.add(work.id);
                    receipt="検索なし ・ 通常回答";
                }else if(!job.stopped()&&text!=null)receipt=web?"Web 検索済み ・ 出典 "+job.sources().size()+" 件":
                        job.withoutResponseType()?"回答を確認（種類指定なし）":"回答を確認";
            }
            catch(Exception e){
                text=null;
                synchronized(DirectClient.this){count=0;}
                if(!delivered.get()&&!closed){
                    String why=job.stopped()?"時間内に完了を確認できませんでした。":Plan.message(e);
                    report.accept("［"+job.where()+"］"+why);
                }
            }finally{once.finish(job.stopped()?null:text);}
        });
    }
    void close(){
        Runnable cancel;
        synchronized(this){if(closed)return;closed=true;cancel=abort;}
        if(cancel!=null)new Thread(cancel,"cancel-answer").start();
        worker.shutdownNow();
    }
}
