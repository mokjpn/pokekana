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

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONObject;

@Config(sdk=35,shadows={UsbHarness.Manager.class,UsbHarness.Connection.class,UiFixture.CredentialScreen.class})
public final class ConsentTest extends UiFixture {
    private final AtomicInteger requests=new AtomicInteger();
    private void reopen(String data)throws Exception{
        controller.pause().stop().destroy();boot(data);start();
    }
    private void freshShare()throws Exception{
        controller.pause().stop().destroy();
        assertTrue(PrivacyNotice.set(a,false));boot(registration(true));
        Intent share=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,"共有テスト");
        controller=Robolectric.buildActivity(MainActivity.class,share).setup();
        a=controller.get();shadowOf(Looper.getMainLooper()).idle();
        assertTrue(v("privacy").isShown());assertNull(hub.account.view());
        assertNull(a.book);assertNull(a.shelf);assertNull(a.usb);assertNull(a.relay);
    }
    @Test public void declineBeforeReading()throws Exception{
        freshShare();capture("privacy");
        v("privacy-more").performClick();assertNull(hub.account.view());
        v("privacy-decline").performClick();
        assertFalse(PrivacyNotice.accepted(a));assertNull(hub.account.view());
        assertFalse(a.getIntent().hasExtra(Intent.EXTRA_TEXT));assertFalse(hub.busy);
    }
    @Test public void acceptShareWithdrawAndRestore()throws Exception{
        click("demo");String bookId=a.book.id;
        freshShare();
        v("privacy-accept").performClick();settle();
        assertTrue(shadowOf(popup()).getMessage().toString().contains("共有テスト"));
        assertEquals(0,((EditText)v("draft")).length());ok();
        assertEquals("共有テスト",((EditText)v("draft")).getText().toString());
        assertEquals(bookId,a.book.id);assertEquals(1,a.book.size());
        click("help");popup().getButton(DialogInterface.BUTTON_NEUTRAL).performClick();idle();
        pop("privacy-withdraw").performClick();idle();
        assertFalse(PrivacyNotice.accepted(a));assertNull(a.relay);
        assertEquals(1,a.book.size());assertTrue(records.data.contains("test-refresh"));
    }
    @Test public void workspaceIsolationAndLegacyReturn()throws Exception{
        click("demo");String bookId=a.book.id;
        ((EditText)v("draft")).setText("ローカル");
        a.prefs.edit().putInt("model",Profile.E500).commit();
        JSONObject first=new JSONObject(registration(true));
        JSONObject other=new JSONObject(registration(true)).put("client","oaiapp_workspace_b");
        JSONObject vault=new JSONObject().put("format",2).put("selected",1)
                .put("records",new org.json.JSONArray().put(first).put(other));
        reopen(vault.toString());
        assertNotEquals(bookId,a.book.id);assertEquals(0,a.book.size());
        assertEquals(0,((EditText)v("draft")).length());assertEquals(Profile.PB1000,a.profile.model);
        assertEquals(1,hub.account.view().slot);
        String host=hub.host();hub.welcomeSeen();
        click("service");pop("plan-accounts").performClick();idle();
        assertTrue(pop("switch-0").isShown());assertNotNull(pop("logout-0"));assertNotNull(pop("plan-add"));
        popup().dismiss();idle();
        reopen(vault.put("selected",0).toString());
        assertEquals(host,hub.host());assertEquals(bookId,a.book.id);assertEquals(1,a.book.size());
        assertEquals(Profile.E500,a.profile.model);assertEquals(0,hub.account.view().slot);
    }
    @Test public void missingGrantNoModelNoGeneration()throws Exception{
        reopen(registration(false));click("service");
        assertTrue(label("mode"),label("mode").contains("未許可"));
        assertNotNull(pop("plan-consent"));assertNull(pop("plan-activate"));assertNull(pop("list-models"));
        assertNull(a.relay);assertNull(shadowOf(a).getNextStartedActivity());
        assertEquals(0,a.book.size());assertTrue(hub.account.logged());capture("no-grant",popup().getWindow());
    }
    @Test public void welcomeIndependentOfCatalogAndNoRepeatedConsent()throws Exception{
        reopen(registration(true));
        hub.status="モデル一覧を取得できませんでした。";
        assertTrue(hub.choices.isEmpty());click("service");
        assertTrue(shadowOf(popup()).getTitle().toString().contains("プラン"));
        ok();assertNotNull(pop("list-models"));assertNull(pop("plan-activate"));popup().dismiss();idle();
        click("service");assertNotNull(pop("list-models"));
        assertNull(shadowOf(a).getNextStartedActivity());assertEquals(0,a.book.size());
    }
    private void activate()throws Exception{
        hub.welcomeSeen();
        hub.choices=java.util.Collections.singletonList(new Plan.Model("fixture","テストモデル"));
        click("service");
        ((Spinner)pop("plan-count")).setSelection(1);idle();
        assertTrue(pop("plan-activate").performClick());idle();
        assertNotNull(a.relay);assertEquals(5,a.relay.remaining());
    }
    private void network(int code,String body){
        response=()->new PlanNet(url->{
            assertEquals(Plan.RESPONSES,url.toString());requests.incrementAndGet();
            if(code==200)return new PlanTest.Local(url,200,"text/event-stream",PlanTest.complete(body));
            return new PlanTest.Local(url,code,"application/json",
                    "{\"error\":{\"code\":\""+body+"\",\"message\":\"PRIVATE-DIAG\"}}");
        });
    }
    private void phone(int status,String code,Plan.Action expected)throws Exception{
        reopen(registration(true));network(status,code);activate();
        ((EditText)v("draft")).setText("テスト");click("send");
        assertEquals(0,requests.get());ok();
        long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        while((a.book.size()==0||a.book.waiting())&&System.nanoTime()<until){Thread.sleep(10);idle();}
        idle();assertEquals(1,requests.get());assertEquals(0,a.relay.remaining());
        assertEquals(expected,a.relay.action());assertTrue(label("mode"),label("mode").contains(expected.summary));
        assertEquals(status,hub.diagnostic.status);assertEquals("error.object",hub.diagnostic.shape);
        assertEquals(code,hub.diagnostic.code);assertFalse(label("notice").contains("PRIVATE-DIAG"));
        assertFalse(label("notice").contains("Free"));assertTrue(v("ai-detail").isShown());
        assertFalse(v("notice").isShown());click("ai-detail");assertTrue(v("notice").isShown());
        assertFalse(hub.busy);assertNull(shadowOf(a).getNextStartedActivity());
        assertFalse(v("usb").isEnabled());
        ((EditText)v("draft")).setText("ツギ");assertFalse(v("send").isEnabled());assertEquals(1,requests.get());
    }
    @Test public void eligibilityDoesNotTriggerLoginLoop()throws Exception{
        phone(403,"subscription_sharing_user_not_eligible",Plan.Action.RESTRICTED);
        assertFalse(v("usage-limit").isShown());
        assertTrue(label("notice").contains("ワークスペース"));assertTrue(hub.account.logged());
    }
    @Test public void permissionFailureRequiresExplicitConsent()throws Exception{
        phone(403,"chatpass_v2_scope_not_authorized",Plan.Action.CONSENT);
        click("service");click("service");assertNotNull(pop("plan-consent"));
        assertNull(pop("list-models"));assertNull(pop("plan-activate"));assertEquals(1,requests.get());
    }
    @Test public void usageLimitAndOnlyExplicitNavigation()throws Exception{
        phone(429,"subscription_sharing_usage_limit_exceeded",Plan.Action.USAGE);
        click("ai-detail");capture("usage-limit");assertTrue(v("usage-limit").isShown());
        assertTrue(hub.account.logged());click("usage-limit");assertNull(a.relay);
        assertEquals(Plan.USAGE,shadowOf(a).getNextStartedActivity().getDataString());
        assertEquals(1,requests.get());
    }
    @Test public void catalogOnlyUsesVisibleModels()throws Exception{
        reopen(registration(true));hub.welcomeSeen();
        response=()->new PlanNet(url->{
            assertEquals(Plan.MODELS,url.toString());requests.incrementAndGet();
            return new PlanTest.Local(url,200,"application/json",PlanTest.modelsJson);
        });
        click("service");pop("list-models").performClick();settle();
        Spinner model=(Spinner)pop("plan-model");
        assertEquals(2,model.getCount());assertEquals("Model B",model.getSelectedItem().toString());
        assertEquals(1,requests.get());assertNull(a.relay);capture("models",popup().getWindow());
    }
    private void stageUsb()throws Exception{
        activate();UsbHarness.reset();
        shadowOf(a.getPackageManager()).setSystemFeature(PackageManager.FEATURE_USB_HOST,true);
        shadowOf((UsbManager)a.getSystemService(Context.USB_SERVICE)).addOrUpdateUsbDevice(UsbHarness.device(),true);
        click("usb");
        assertFalse(pop("baud").isShown());assertTrue(pop("usb-settings").isShown());
        assertFalse(((CheckBox)pop("usb-plan")).isChecked());assertFalse(popup().getButton(OK).isEnabled());
        ((CheckBox)pop("checked")).setChecked(true);idle();assertFalse(popup().getButton(OK).isEnabled());
        ((CheckBox)pop("usb-plan")).setChecked(true);idle();assertTrue(popup().getButton(OK).isEnabled());
        ok();assertFalse(a.usb.busy());assertEquals(0,UsbHarness.claims.get());assertEquals(0,requests.get());
    }
    private void readyUsb()throws Exception{
        reopen(registration(true));stageUsb();credential(Activity.RESULT_OK);
        for(int i=0;i<150&&!label("usb-status").contains("8N1");i++){Thread.sleep(10);idle();}
        assertTrue(a.usb.busy());assertEquals(1,UsbHarness.claims.get());assertNotNull(a.relay);
    }
    private void stopped()throws Exception{
        for(int i=0;i<150&&a.usb.busy();i++){Thread.sleep(10);idle();}
        assertNull(a.relay);assertFalse(a.usb.busy());
    }
    @Test public void requireSystemCredentialOnceOrStop()throws Exception{
        reopen(registration(true));
        ShadowKeyguardManager km=shadowOf((KeyguardManager)a.getSystemService(Context.KEYGUARD_SERVICE));
        km.setIsDeviceSecure(false);stageUsb();
        assertTrue(label("notice"),label("notice").contains("画面ロック"));assertNull(shadowOf(a).getNextStartedActivity());
        click("service");km.setIsDeviceSecure(true);
        stageUsb();credential(Activity.RESULT_CANCELED);stopped();
        a.onActivityResult(UsbApproval.REQUEST,Activity.RESULT_OK,null);idle();stopped();
        assertEquals(0,requests.get());assertEquals(0,UsbHarness.claims.get());
    }
    @Test public void unplugWhileConfirmingInvalidatesCallback()throws Exception{
        reopen(registration(true));stageUsb();
        a.sendBroadcast(new Intent(UsbManager.ACTION_USB_DEVICE_DETACHED));idle();
        credential(Activity.RESULT_OK);stopped();
        assertEquals(0,requests.get());assertEquals(0,UsbHarness.claims.get());
    }
    @Test public void delayedResultFailsClosed()throws Exception{
        reopen(registration(true));stageUsb();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(61));
        credential(Activity.RESULT_OK);stopped();assertEquals(0,UsbHarness.claims.get());
    }
    @Test public void stopOnScreenOffAndPause()throws Exception{
        readyUsb();a.sendBroadcast(new Intent(Intent.ACTION_SCREEN_OFF));idle();stopped();
        assertEquals(0,requests.get());
        stageUsb();credential(Activity.RESULT_OK);assertTrue(a.usb.busy());
        controller.pause();idle();stopped();controller.resume();idle();stopped();
    }
    @Test public void stopOnInactivity()throws Exception{
        readyUsb();
        // Near the expiry boundary a redraw must not extend the USB grant.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(899));a.render();
        assertNotNull(a.relay);shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));idle();
        stopped();assertEquals(0,requests.get());
    }
    private String usbQuestion()throws Exception{
        String id=a.book.ticket(true);
        String half="K2QB"+id+"003ABCABC!\r\n";
        UsbHarness.input(half);
        String text=new String(UsbHarness.reply(),StandardCharsets.US_ASCII);idle();
        return text;
    }
    @Test public void multipleQuestionsRequireOnlyOneCredential()throws Exception{
        readyUsb();network(200,"ガパ");
        // The DirectClient receives the network supplier bound at activation.
        for(int i=0;i<2;i++){
            assertTrue(usbQuestion().startsWith("K2PB"));
            assertEquals(i+1,requests.get());assertEquals(i+1,a.book.size());
            assertNull(shadowOf(a).getNextStartedActivity());
        }
        assertTrue(v("usb-diagnostics").isShown());assertFalse(v("usb-status").isShown());
        click("usb-diagnostics");assertTrue(v("usb-status").isShown());
        click("usb");stopped();assertEquals(2,requests.get());assertEquals(1,UsbHarness.claims.get());
    }
    @Test public void limitDuringUsbStopsNewQuestionsAndLinksToUsage()throws Exception{
        readyUsb();network(429,"subscription_sharing_usage_limit_exceeded");
        assertTrue(usbQuestion().startsWith("K2EB10"));
        assertTrue(v("usage-limit").isShown());assertEquals(1,requests.get());
        assertTrue(usbQuestion().startsWith("K2EB09"));assertEquals(1,requests.get());
        click("usage-limit");stopped();
        assertEquals(Plan.USAGE,shadowOf(a).getNextStartedActivity().getDataString());
    }
}
