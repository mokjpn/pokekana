package dev.kanalink.pocket;

import dev.kanalink.pocket.core.Book;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.concurrent.atomic.AtomicBoolean;

/** Explicitly armed session. A canceled or ambiguous generation never retries. */
final class DirectClient implements Book.Relay {
    interface Generator {String run(PlanNet net,Book.Work work)throws Exception;}
    private final Generator generator;
    private final Consumer<String> report;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final long expires=System.nanoTime()+TimeUnit.MINUTES.toNanos(15);
    final String label;
    final boolean history;
    private int count;
    private volatile boolean closed;
    private volatile String receipt="";
    String receipt(){return receipt;}
    private PlanNet active;
    private Runnable abort;

    DirectClient(PlanAccount account,Plan.Model model,int budget,boolean history,Consumer<String> report) {
        this((net,work)->net.respond(account.bearer(net),PlanStream.question(model.slug,work,history)),
                model.label,budget,history,report);
    }
    DirectClient(Generator g,String name,int budget,boolean h,Consumer<String> listener) {
        if(budget!=1&&budget!=5&&budget!=10)throw new IllegalArgumentException("limit");
        count=budget;label=name;history=h;generator=g;report=listener;
    }
    String disclosure() {
        return "この質問"+(history?"と、同じ会話・入力元の直近 4 往復までの AI 履歴":"だけ")
            +"を OpenAI に送ります。ChatGPT プランの利用枠またはクレジットを使います。";
    }
    @Override public long holdMillis(){return 3800;}
    synchronized int remaining(){return closed||System.nanoTime()>=expires?0:count;}
    @Override public synchronized boolean available(){return remaining()>0&&active==null;}
    @Override public synchronized void start(Book.Work work,Book.Completion done){
        if(!available())throw new IllegalStateException();
        count--;
        receipt="";
        PlanNet job=new PlanNet();active=job;
        AtomicBoolean delivered=new AtomicBoolean();
        Book.Completion once=answer->{
            if(delivered.compareAndSet(false,true)){
                synchronized(DirectClient.this){active=null;abort=null;}
                done.finish(answer);
            }
        };
        abort=()->{job.stop();once.finish(null);};
        worker.execute(()->{
            String text=null;
            try{
                if(!job.stopped())text=generator.run(job,work);
                if(!job.stopped()&&text!=null)receipt=job.withoutResponseType()?"回答を確認（種類指定なし）":"回答を確認";
            }
            catch(Exception e){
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
