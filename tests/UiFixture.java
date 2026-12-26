package dev.kanalink.pocket;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.hardware.usb.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import dev.kanalink.pocket.core.Book;
import dev.kanalink.pocket.core.Profile;
import dev.kanalink.pocket.core.Wire;

import java.io.*;
import java.util.concurrent.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={26,35,36},qualifiers="ja-rJP-w412dp-h710dp-xhdpi",application=KanaApp.class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public abstract class UiFixture {
    MainActivity a;
    ActivityController<MainActivity> controller;
    static final int OK=DialogInterface.BUTTON_POSITIVE;
    void idle() throws Exception {
        for(int i=0;i<3;i++){
            a.shelf.worker.submit(()->{}).get(15,TimeUnit.SECONDS);
            shadowOf(Looper.getMainLooper()).idle();
        }
    }
    @Implements(KeyguardManager.class)
    public static class CredentialScreen extends ShadowKeyguardManager {
        @Implementation protected Intent createConfirmDeviceCredentialIntent(CharSequence title,CharSequence detail){
            return new Intent("test.only.CREDENTIAL");
        }
    }
    final PlanTest.Memory records=new PlanTest.Memory();
    PlanHub hub;
    java.util.function.Supplier<PlanNet> response=()->new PlanNet(url->{throw new AssertionError("Unexpected network");});
    void boot(String data)throws Exception{
        KanaApp app=(KanaApp)RuntimeEnvironment.getApplication();
        records.data=data;
        hub=new PlanHub(app.getSharedPreferences("plan-device",0),records,()->response.get());
        org.robolectric.util.ReflectionHelpers.setField(app,"plan",hub);
    }
    String registration(boolean permission)throws Exception{
        org.json.JSONObject o=new org.json.JSONObject().put("client","oaiapp_sample").put("sub","test-sub")
            .put("account","見本").put("id_token","test.fixture.only").put("scope",permission?Plan.SCOPE:"openid")
            .put("nonce","fake").put("refresh","test-refresh").put("until",PlanAccount.now()+3600);
        if(permission)o.put("access","test-access");
        return o.toString();
    }
    void settle()throws Exception{
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(14);
        while((a.shelf==null||hub.busy||a.book==null)&&System.nanoTime()<end){
            shadowOf(Looper.getMainLooper()).idle();Thread.sleep(5);
        }
        assertNotNull(a.shelf);idle();assertNotNull(a.book);
    }
    void launch(Intent i)throws Exception{
        controller=Robolectric.buildActivity(MainActivity.class,i).setup();
        a=controller.get();
        if(!PrivacyNotice.accepted(a)){
            assertNull(a.shelf);assertNull(a.usb);assertNull(a.book);
            assertTrue(v("privacy-accept").performClick());
        }
        settle();
        shadowOf((KeyguardManager)a.getSystemService(Context.KEYGUARD_SERVICE)).setIsDeviceSecure(true);
    }
    void credential(int answer)throws Exception{
        assertFalse(a.usb.busy());
        ShadowActivity.IntentForResult req=shadowOf(a).getNextStartedActivityForResult();
        assertNotNull(label("notice"),req);assertEquals("test.only.CREDENTIAL",req.intent.getAction());
        assertEquals(req.intent,shadowOf(a).getNextStartedActivity());
        assertEquals(UsbApproval.REQUEST,req.requestCode);
        controller.pause().stop().restart().start();
        a.onActivityResult(req.requestCode,answer,null);
        controller.resume().visible();idle();
    }
    @Before public void start()throws Exception{
        if(hub==null)boot(null);
        launch(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER));
    }
    @After public void finish() {
        if(controller!=null)controller.pause().stop().destroy();
        if(a==null)return;
        java.util.Map<Integer,Shelf> opened=org.robolectric.util.ReflectionHelpers.getField(a.getApplication(),"shelves");
        for(Shelf shelf:opened.values()){shelf.worker.shutdownNow();shelf.close();}
        opened.clear();
    }
    View v(String tag){View x=a.getWindow().getDecorView().findViewWithTag(tag);assertNotNull(tag,x);return x;}
    String label(String tag){return ((TextView)v(tag)).getText().toString();}
    void click(String tag)throws Exception{View x=v(tag);assertTrue(tag,x.isEnabled());assertTrue(tag,x.performClick());idle();}
    AlertDialog popup(){AlertDialog d=ShadowAlertDialog.getLatestAlertDialog();assertNotNull(d);assertTrue(d.isShowing());return d;}
    void ok() throws Exception{popup().getButton(OK).performClick();idle();}
    void capture(String name)throws Exception{capture(name,a.getWindow());}
    void capture(String name,Window window)throws Exception{
        if(Build.VERSION.SDK_INT!=35)return;
        View root=window.getDecorView();
        int w=a.getResources().getDisplayMetrics().widthPixels,h=a.getResources().getDisplayMetrics().heightPixels;
        root.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
        root.layout(0,0,w,h);
        Bitmap image=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(image));
        try(FileOutputStream out=new FileOutputStream(new File(System.getProperty("test.output"),name+".png"))){
            image.compress(Bitmap.CompressFormat.PNG,100,out);
        }
        image.recycle();
    }

    View pop(String key){return popup().getWindow().getDecorView().findViewWithTag(key);}
}
