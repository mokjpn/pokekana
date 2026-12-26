package dev.kanalink.pocket;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.os.PowerManager;
import android.os.SystemClock;
import dev.kanalink.pocket.core.Book;
import dev.kanalink.pocket.core.Profile;
import dev.kanalink.pocket.usb.UsbLink;

/** Single-use, in-memory approval for the selected USB connection. Never saved or restored. */
final class UsbApproval {
    static final int REQUEST=4157;
    private static final long WINDOW_MS=60000L;
    private final MainActivity activity;
    private Pending pending;
    private boolean confirmed;
    private static final class Pending {
        final DirectClient session;
        final UsbLink.Item item;
        final Book book;
        final Profile profile;
        final long started=SystemClock.elapsedRealtime();
        final Runnable connect;
        Pending(MainActivity activity,UsbLink.Item item,Runnable connect){
            session=activity.relay;this.item=item;book=activity.book;profile=activity.profile;this.connect=connect;
        }
    }
    UsbApproval(MainActivity activity){this.activity=activity;}
    boolean waiting(){return pending!=null;}
    void cancel(){pending=null;confirmed=false;}
    private KeyguardManager keyguard(){return (KeyguardManager)activity.getSystemService(Context.KEYGUARD_SERVICE);}
    boolean unlocked(boolean secure){
        try{
            KeyguardManager k=keyguard();
            PowerManager power=(PowerManager)activity.getSystemService(Context.POWER_SERVICE);
            return power!=null&&power.isInteractive()&&k!=null&&!k.isDeviceLocked()&&!k.isKeyguardLocked()
                    &&(!secure||k.isDeviceSecure());
        }catch(RuntimeException e){return false;}
    }
    @SuppressWarnings("deprecation") // API 26+, system credential screen, no credentials returned to this app.
    void request(UsbLink.Item item,Runnable connect){
        if(waiting()||activity.relay==null||!activity.mayArm(item))return;
        if(!unlocked(true)){
            activity.notice("USB から AI を使うには Android の画面ロックが必要です。AI オフのテストも使えます。");
            return;
        }
        try{
            Intent challenge=keyguard().createConfirmDeviceCredentialIntent("ポケかな 接続",
                    "この USB 接続だけ、ご本人の質問を ChatGPT プランで送信します。");
            if(challenge!=null){
                pending=new Pending(activity,item,connect);confirmed=false;
                activity.startActivityForResult(challenge,REQUEST);
                return;
            }
        }catch(RuntimeException unavailable){ /* Never fall back to an unverified connection. */ }
        cancel();activity.notice("Android の本人確認を開始できません。USB 送信は許可していません。");
    }
    void result(int result){
        if(!waiting())return;
        if(result!=Activity.RESULT_OK){deny();return;}
        confirmed=true;resume();
    }
    void resume(){
        if(!waiting()||!activity.inFront())return;
        Pending p=pending;
        long age=SystemClock.elapsedRealtime()-p.started;
        if(!confirmed||age<0||age>=WINDOW_MS||p.session!=activity.relay||p.book!=activity.book
                ||p.profile!=activity.profile||!unlocked(true)||!activity.mayArm(p.item)){
            deny();return;
        }
        cancel();p.connect.run();
    }
    private void deny(){
        cancel();activity.leaveSession();activity.notice("本人確認の取消・時間切れ、または接続条件の変更により AI を停止しました。");
    }
}
