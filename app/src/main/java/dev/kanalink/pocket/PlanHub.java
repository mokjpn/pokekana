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
    final PlanAccount account;
    private volatile PlanCallback callback;
    private volatile PlanNet job;
    private MainActivity visible;
    private boolean requested;
    boolean busy,ready,logged;
    String status="",name="";
    List<Model> choices=Collections.emptyList();

    PlanHub(Context c) {
        prefs=c.getSharedPreferences("plan-device",Context.MODE_PRIVATE);
        account=new PlanAccount(new PlanVault(c));
    }
    void attach(MainActivity a){visible=a;present();}
    void detach(MainActivity a){if(visible==a)visible=null;}
    void present(){
        if(!requested||visible==null||!visible.planAvailable())return;
        requested=false;
        if(!busy&&logged&&!choices.isEmpty()&&!prefs.getBoolean("welcomed",false)){
            visible.showPlanWelcome();
        }else visible.showPlan();
    }
    void welcomeSeen(){prefs.edit().putBoolean("welcomed",true).apply();}
    void open(){
        if(!ready&&!busy){start(Task.LOCAL);return;}
        requested=true;present();
    }
    private String host()throws Exception{
        String id=prefs.getString("host","");
        if(id.isEmpty()){
            id="urn:uuid:"+UUID.randomUUID().toString();
            require(prefs.edit().putString("host",id).commit());
        }
        return id;
    }
    enum Task {LOCAL,LOGIN,MODELS,LOGOUT}
    void cancel(){
        PlanNet running=job;
        if(running!=null)running.stop();
        PlanCallback pending=callback;
        if(pending!=null)pending.close();
    }
    void start(Task task){
        if(busy)return;
        busy=true;status=task==Task.LOGIN?"ブラウザーでログインしてください。終了後はこのアプリへ戻ります。":
                task==Task.LOGOUT?"ログアウトしています…":task==Task.MODELS?"モデル一覧を確認中です…":"接続設定を確認中です…";
        PlanNet net=new PlanNet();job=net;
        requested=true;present();
        worker.execute(()->{
            String result="",stage="端末での読込";
            List<Model> models=Collections.emptyList();
            boolean loaded=false,hasAccount=false;
            String user="";
            try{
                account.load();loaded=true;
                if(net.stopped()&&task!=Task.LOGOUT)throw new InterruptedException();
                if(task==Task.LOGIN){
                    stage="ブラウザーからの戻り";
                    try(PlanCallback listener=new PlanCallback(host(),account.client(),300)){
                        callback=listener;
                        String url=listener.attempt.url();
                        main.post(()->{
                            if(job!=net||net.stopped()||visible==null||!visible.openBrowser(url)){
                                net.stop();listener.close();
                            }
                        });
                        Grant grant=listener.await();
                        stage="ログインの確認";
                        if(!net.stopped())account.authorize(net,listener.attempt,grant);
                    }finally{callback=null;}
                }
                if(task==Task.LOGOUT){
                    stage="ログアウト";
                    result=account.logout(net)?"ログアウトしました。":"端末の認証情報を消去しました。サーバー側の解除を確認できません。ChatGPT の設定から接続を確認してください。";
                } else if((task==Task.MODELS||task==Task.LOGIN)&&!net.stopped()){
                    stage="認証の更新";
                    String bearer=account.bearer(net);
                    stage="モデル一覧";
                    models=net.catalog(bearer);
                }
            }catch(Exception e){
                result="［"+stage+"］"+(net.stopped()?"中断しました。ブラウザー、ネットワークと接続状態を確認してください。":message(e));
            }finally{
                if(loaded){hasAccount=account.logged();user=account.name();}
                boolean known=loaded,active=hasAccount;
                String answer=result,login=user;
                List<Model> shown=models;
                main.post(()->{
                    job=null;busy=false;ready=known;logged=active;name=login;choices=shown;status=answer;
                    requested=true;present();
                });
            }
        });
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
            // Prefer the default system browser. No WebView and no token, ID-token hint or email in the URL.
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
