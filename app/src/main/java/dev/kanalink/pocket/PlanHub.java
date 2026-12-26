package dev.kanalink.pocket;

import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import dev.kanalink.pocket.core.Source;
import android.os.*;
import java.util.*;
import java.util.concurrent.*;
import static dev.kanalink.pocket.Plan.*;

/** Application-scoped only so that the browser may cover or recreate the activity. */
final class PlanHub {
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final SharedPreferences prefs;
    final java.util.function.Supplier<PlanNet> network;
    final PlanAccount account;
    private volatile PlanCallback callback;
    private volatile PlanNet job;
    private MainActivity visible;
    private boolean requested;
    boolean busy,ready;
    String status="";
    Action action=Action.NONE;
    PlanNet.Diagnostic diagnostic;
    List<Model> choices=Collections.emptyList();
    private Task task;

    PlanHub(Context c) {
        this(c.getSharedPreferences("plan-device",Context.MODE_PRIVATE),new PlanVault(c),PlanNet::new);
    }
    PlanHub(SharedPreferences prefs,PlanAccount.Store vault,java.util.function.Supplier<PlanNet> network){
        this.prefs=prefs;account=new PlanAccount(vault);this.network=network;
    }
    void attach(MainActivity a){
        if(visible!=null&&visible!=a)visible.leaveSession();
        visible=a;
        if(busy&&task!=Task.LOCAL)requested=true;
        if(!ready&&!busy&&status.isEmpty())start(Task.LOCAL);
        else update();
    }
    void detach(MainActivity a){if(visible==a)visible=null;}
    void update(){
        if(visible==null)return;
        if(ready)visible.selectShelf(account.view().slot);
        else if(!busy)visible.storageFailure();
        present();
    }
    private String welcomeKey(){
        int slot=account.view().slot;
        return slot==0?"welcomed":"welcomed."+slot;
    }
    boolean welcome(){
        return ready&&account.view().allowed&&!prefs.getBoolean(welcomeKey(),false);
    }
    void present(){
        if(!requested||visible==null||!visible.planAvailable())return;
        requested=false;visible.showPlan();
    }
    void welcomeSeen(){prefs.edit().putBoolean(welcomeKey(),true).apply();}
    void open(){
        if(!ready&&!busy){start(Task.LOCAL);return;}
        requested=true;present();
    }
    String host()throws Exception{
        String id=prefs.getString("host","");
        if(id.isEmpty()){
            id="urn:uuid:"+UUID.randomUUID().toString();
            require(prefs.edit().putString("host",id).commit());
        }
        return id;
    }
    enum Task {LOCAL,LOGIN,CONSENT,MODELS,LOGOUT}
    boolean signingOut(){return busy&&task==Task.LOGOUT;}
    void cancel(){
        if(signingOut())return;
        PlanNet running=job;
        if(running!=null)running.stop();
        PlanCallback pending=callback;
        if(pending!=null)pending.close();
    }
    void start(Task next){start(next,ready?account.view().slot:0);}
    void start(Task next,int slot){
        if(busy||visible==null||!visible.consentGiven())return;
        if(next!=Task.LOCAL&&(!ready||!visible.planAvailable()))return;
        task=next;
        final boolean login=next==Task.LOGIN||next==Task.CONSENT;
        busy=true;action=Action.NONE;diagnostic=null;
        status=login?"ブラウザーで手続きを終えてから、ここへ戻ってください。":
                next==Task.LOGOUT?"ログアウトしています…":next==Task.MODELS?"モデル一覧を確認中です…":"接続設定を確認中です…";
        PlanNet net=network.get();job=net;choices=Collections.emptyList();
        requested=next!=Task.LOCAL;present();visible.render();
        worker.execute(()->{
            String result="",stage="端末での読込";
            List<Model> models=Collections.emptyList();
            boolean loaded=false;
            Action reason=Action.NONE;
            PlanNet.Diagnostic failure=null;
            try{
                account.load();loaded=true;
                if(net.stopped())throw new InterruptedException();
                if(login){
                    stage="ブラウザーからの戻り";
                    String client=account.clientAt(slot);
                    try(PlanCallback listener=new PlanCallback(host(),client,300,account.hintAt(slot),next==Task.CONSENT)){
                        callback=listener;
                        String url=listener.attempt.url();
                        main.post(()->{
                            if(job!=net||net.stopped()||visible==null||!visible.consentGiven()||!visible.openBrowser(url)){
                                net.stop();listener.close();
                            }
                        });
                        Grant grant=listener.await();
                        stage="ログインの確認";
                        if(!net.stopped())account.authorize(net,listener.attempt,grant,slot);
                    }finally{callback=null;}
                }
                if(next==Task.LOGOUT){
                    stage="ログアウト";
                    result=account.logout(net,slot)?"ログアウトしました。":"端末の認証情報を消去しました。サーバー側の解除を確認できません。ChatGPT の設定から接続を確認してください。";
                }else if((next==Task.MODELS||login)&&!net.stopped()){
                    stage="認証の更新";
                    require(account.view().slot==slot);
                    String bearer=account.bearer(net);
                    stage="モデル一覧";
                    models=net.catalog(bearer);
                }
            }catch(Exception e){
                reason=e instanceof Fault?((Fault)e).action:Action.NONE;
                failure=net.diagnostic(e);
                result="［"+stage+"］"+(net.stopped()?"中断しました。通信状態を確認してください。":message(e));
            }finally{
                boolean known=loaded;
                String answer=result;
                Action outcome=reason;
                PlanNet.Diagnostic info=failure;
                List<Model> shown=models;
                main.post(()->{
                    job=null;busy=false;ready=known;status=answer;action=outcome;diagnostic=info;
                    choices=net.stopped()?Collections.emptyList():shown;
                    requested=next!=Task.LOCAL;
                    update();
                });
            }
        });
    }
    void report(DirectClient session,String message){
        choices=Collections.emptyList();status=message;action=session.action();diagnostic=session.diagnostic();
    }
    static boolean browser(MainActivity activity,String address){
        if(!address.startsWith(AUTH+"?")&&!USAGE.equals(address))return false;
        return launch(activity,address);
    }
    static boolean source(MainActivity activity,Source source){
        return launch(activity,source.url);
    }
    private static boolean launch(MainActivity activity,String address){
        try{
            Intent open=new Intent(Intent.ACTION_VIEW,Uri.parse(address)).addCategory(Intent.CATEGORY_BROWSABLE);
            PackageManager pm=activity.getPackageManager();
            // Keep the authorization URL (including a possible ID hint) out of diagnostics and non-browser handlers.
            Intent browser=new Intent(Intent.ACTION_VIEW,Uri.parse("https://example.org/")).addCategory(Intent.CATEGORY_BROWSABLE);
            android.content.pm.ResolveInfo info=pm.resolveActivity(browser,PackageManager.MATCH_DEFAULT_ONLY);
            ArrayList<String> candidates=new ArrayList<>();
            if(info!=null&&info.activityInfo!=null&&!"android".equals(info.activityInfo.packageName))
                candidates.add(info.activityInfo.packageName);
            candidates.add("com.android.chrome");candidates.add("com.sec.android.app.sbrowser");
            for(String pkg:candidates){
                if(pm.resolveService(new Intent("android.support.customtabs.action.CustomTabsService").setPackage(pkg),0)!=null){
                    Bundle tab=new Bundle();tab.putBinder("android.support.customtabs.extra.SESSION",null);
                    open.putExtras(tab);open.setPackage(pkg);break;
                }
            }
            if(open.getPackage()==null&&!USAGE.equals(address)){
                activity.toast("カスタムタブに対応するブラウザーが必要です。");return false;
            }
            activity.startActivity(open);return true;
        }catch(RuntimeException unavailable){
            activity.toast("システムのブラウザーを開けませんでした。");return false;
        }
    }
}
