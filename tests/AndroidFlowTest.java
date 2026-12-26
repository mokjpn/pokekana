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

public final class AndroidFlowTest extends UiFixture {
    @Test public void launchAndReadDemo()throws Exception {
        assertEquals("dev.kanalink.pocket.direct",a.getPackageName());
        assertEquals("表示見本",label("page"));
        assertFalse(v("send").isEnabled());
        assertTrue(label("model").contains("PB-1000"));
        assertNull(a.relay);
        click("demo");
        assertEquals("1 / 3",label("page"));
        capture("demo");
        click("next");assertEquals("2 / 3",label("page"));
        assertTrue(v("screen").getContentDescription().toString().contains("ｶﾞｷﾞｸﾞｹﾞｺﾞ"));
        click("previous");
        assertEquals("1 / 3",label("page"));
        click("model");
        Spinner model=popup().getWindow().getDecorView().findViewWithTag("models");
        model.setSelection(3);idle();ok();
        assertTrue(label("model").contains("OM-53B"));
        assertTrue(a.profile.supportsK2());
        ((EditText)v("draft")).setText("がぱＡＢＣ");click("send");
        assertEquals("ｶﾞﾊﾟABC",v("screen").getContentDescription().toString());
        click("usb");
        assertTrue(shadowOf(popup()).getTitle().toString().contains("USB"));popup().dismiss();idle();
        String[] texts={"2026 mokjpn","HexDump","2013 Mike Wakerly","Apache License"};
        for(int i=0;i<4;i++){
            click("help");ok();
            AlertDialog license=popup();
            assertEquals(4,license.getListView().getCount());
            shadowOf(license).clickOnItem(i);idle();
            assertTrue("license "+i,shadowOf(popup()).getMessage().toString().contains(texts[i]));
            popup().dismiss();idle();
        }
        assertNull(a.relay);
    }
    void mockUsb()throws Exception{
        shadowOf(a.getPackageManager()).setSystemFeature(PackageManager.FEATURE_USB_HOST,true);
        UsbManager usb=(UsbManager)a.getSystemService(Context.USB_SERVICE);
        ShadowUsbManager manager=shadowOf(usb);
        UsbConfiguration config=new UsbConfiguration(1,"test",128,50);
        UsbInterface iface=new UsbInterface(0,0,"test",255,255,255);
        iface.setEndpoints(new UsbEndpoint[]{new UsbEndpoint(0x81,2,64,0),new UsbEndpoint(2,2,64,0)});
        config.setInterfaces(new UsbInterface[]{iface});
        UsbDevice device;
        if(Build.VERSION.SDK_INT<29) {
            device=UsbDevice.class.getConstructor(String.class,int.class,int.class,int.class,int.class,int.class,String.class,String.class,String.class,String.class).newInstance("/dev/bus/usb/001/021",0x0403,0x6001,0,0,0,"demo","fixture","1.0","");
            UsbDevice.class.getMethod("setConfigurations",Parcelable[].class).invoke(device,new Object[]{new Parcelable[]{config}});
        }else device=modern(config);
        manager.addOrUpdateUsbDevice(device,false);
        assertEquals(1,a.usb.enumerate().size());
    }
    UsbDevice modern(UsbConfiguration config){
        IUsbSerialReader reader=new IUsbSerialReader.Stub(){public String getSerial(String pkg){throw new AssertionError("no serial");}};
        return new UsbDevice.Builder("/dev/bus/usb/001/021",0x0403,0x6001,0,0,0,"demo","fixture","1.0",
                new UsbConfiguration[]{config},"",false,false,false,false,false).build(reader);
    }
    @Test public void loginControlsOnlyNoNetwork()throws Exception {
        controller.pause().stop().destroy();boot(registration(true));start();hub.welcomeSeen();
        hub.choices=java.util.Collections.singletonList(new Plan.Model("demo","テストモデル"));
        click("service");
        Spinner count=(Spinner)pop("plan-count");
        Spinner depth=(Spinner)pop("plan-depth");
        CheckBox history=(CheckBox)pop("plan-history"), web=(CheckBox)pop("plan-web");
        assertEquals("1 回",count.getSelectedItem());
        assertFalse(history.isChecked());assertFalse(web.isChecked());
        assertEquals(View.GONE,depth.getVisibility());
        history.performClick();web.performClick();
        count.setSelection(count.getCount()-1);depth.setSelection(depth.getCount()-1);idle();
        assertEquals(View.VISIBLE,depth.getVisibility());assertEquals("100 回",count.getSelectedItem());
        assertTrue(pop("plan-activate").performClick());idle();
        assertEquals(100,a.relay.historyLimit());assertEquals(100,a.relay.remaining());assertTrue(a.relay.web);
        assertTrue(label("mode").contains("100 往復"));assertTrue(label("mode").contains("Web オン"));
        mockUsb();click("usb");String message=((TextView)pop("usb-plan")).getText().toString()+((TextView)pop("usb-scope")).getText();
        assertTrue(message.contains("100 回")&&message.contains("100 往復")&&message.contains("Web"));
        assertFalse(((CheckBox)pop("usb-plan")).isChecked());popup().dismiss();idle();
        assertEquals(0,a.book.size());click("service");assertNull(a.relay);
        click("service");assertFalse(((CheckBox)pop("plan-web")).isChecked());
        assertFalse(((CheckBox)pop("plan-history")).isChecked());popup().dismiss();
    }
    @Test public void vx4OfflineAndProbeDefaults()throws Exception{
        try {a.profileFor(99);fail();}catch(IllegalArgumentException denied){}
        click("model");((Spinner)pop("models")).setSelection(0);idle();ok();
        assertEquals("VX4",a.profile.terminal());assertTrue(a.profile.supportsK2());
        assertEquals(32,a.profile.cols);assertEquals(4,a.profile.rows);
        assertTrue(label("model").contains("VX-4"));
        mockUsb();click("usb");
        assertEquals("2400",((Spinner)pop("baud")).getSelectedItem().toString());
        assertEquals(0,((Spinner)pop("eol")).getSelectedItemPosition());
        assertTrue(((Spinner)pop("delay")).getSelectedItem().toString().contains("K2 100 ms"));
        assertTrue(pop("usb-flow").isEnabled());assertFalse(((CheckBox)pop("usb-flow")).isChecked());
        assertFalse(((TextView)pop("descriptor")).getText().toString().contains("RTS"));
        assertTrue(((CheckBox)pop("usb-demo")).getText().toString().contains("VX4"));
        assertFalse(popup().getButton(OK).isEnabled());
        popup().dismiss();idle();
        click("new");((EditText)pop("name")).setText("星の話");ok();
        Book b=a.book;
        b.submit(b.ticket(true),"ヨゾラデ イチバン アカルイ ホシハ?",true,Book.Mode.RELAY,(w,cb)->cb.finish("コウセイデハ シリウス デス。"));idle();
        assertTrue(v("screen").getContentDescription().toString().startsWith("Q: ﾖｿﾞﾗﾃﾞ"));
        capture("vx4-preview");
        click("model");pop("profile-more").performClick();((EditText)pop("cols")).setText("31");ok();
        assertFalse(a.profile.supportsK2());assertEquals("VX4",a.profile.terminal());
        click("model");pop("profile-more").performClick();((EditText)pop("cols")).setText("32");ok();assertTrue(a.profile.supportsK2());
    }
    @Test public void e500AndVerifiedLinks()throws Exception {
        click("model");((Spinner)pop("models")).setSelection(2);idle();ok();
        assertEquals("E5",a.profile.terminal());assertTrue(a.profile.supportsK2());assertEquals(40,a.profile.cols);
        mockUsb();click("usb");assertEquals("1200",((Spinner)pop("baud")).getSelectedItem().toString());
        assertTrue(((Spinner)pop("delay")).getSelectedItem().toString().contains("300 ms"));
        popup().dismiss();idle();
        Book b=a.book;
        b.submit(b.ticket(true),"キセツ[1]",true,Book.Mode.RELAY,(work,done)->done.finish("ハル デス。[1]\nサクラ ガ サキマシタ。",java.util.Collections.singletonList(new dev.kanalink.pocket.core.Source("https://news.example.org/test"))));idle();
        assertTrue(label("sources").contains("news.example.org"));
        assertEquals("Q: キセツ[1]",label("last-question"));assertTrue(label("sources").startsWith("A: ハル"));assertEquals(View.GONE,v("last-answer").getVisibility());
        android.text.Spanned span=(android.text.Spanned)((TextView)v("sources")).getText();
        android.text.style.ClickableSpan[] anchors=span.getSpans(0,span.length(),android.text.style.ClickableSpan.class);
        assertEquals(2,anchors.length);capture("sources");
        anchors[0].onClick(v("sources"));idle();
        assertTrue(shadowOf(popup()).getMessage().toString().contains("https://news.example.org/test"));
        popup().getButton(DialogInterface.BUTTON_NEGATIVE).performClick();idle();
        assertNull(shadowOf(a).getNextStartedActivity());
        click("demo");assertEquals(View.GONE,v("sources").getVisibility());assertEquals("",label("sources"));
        click("older");assertTrue(label("sources").contains("news.example.org"));click("newer");
        assertEquals(View.GONE,v("sources").getVisibility());
    }
    @Test @Config(sdk=35,shadows={UsbHarness.Manager.class,UsbHarness.Connection.class,CredentialScreen.class})
    public void realListingWithMockBus()throws Exception{
        shadowOf(a.getPackageManager()).setSystemFeature(PackageManager.FEATURE_USB_HOST,true);
        ShadowUsbManager manager=shadowOf((UsbManager)a.getSystemService(Context.USB_SERVICE));
        UsbDevice dev=UsbHarness.device();manager.addOrUpdateUsbDevice(dev,true);
        for(int id:new int[]{0,6,4,9}){
            click("new");((EditText)pop("name")).setText("チェック"+id);ok();
            click("model");((Spinner)pop("models")).setSelection(Profile.position(id));idle();ok();
            String terminal=a.profile.terminal();
            for(String task:id==0?new String[]{"RUN2","DEMO","WEB"}:new String[]{"DEMO","WEB"}){
                UsbHarness.reset();
                if(task.equals("WEB")){
                    a.relay=new DirectClient((net,w)->net.respond("dummy",PlanStream.question("model",w,true,true)),
                        "MODE",100,100,true,m->{throw new AssertionError(m);},System::nanoTime,
                        ()->new PlanNet(u->new PlanTest.Local(u,200,null,SearchTest.verified())));
                    a.render();
                }
                click("usb");
                assertEquals(id!=6,pop("usb-flow").isEnabled());
                assertFalse(((CheckBox)pop("usb-flow")).isChecked());
                if(task.equals("DEMO"))((CheckBox)pop("usb-demo")).setChecked(true);
                ((CheckBox)pop("checked")).setChecked(true);idle();
                if(task.equals("WEB")){
                    assertFalse(popup().getButton(OK).isEnabled());
                    ((CheckBox)pop("usb-plan")).setChecked(true);idle();
                }
                assertTrue(popup().getButton(OK).isEnabled());ok();
                if(a.relay!=null)credential(Activity.RESULT_OK);
                for(int i=0;i<120 && label("usb-status").contains("開いて");i++){Thread.sleep(15);idle();}
                assertTrue(label("usb-status"),a.usb.busy());
                assertEquals(1,UsbHarness.claims.get());
                if(id==0) {
                    assertEquals(1250,UsbHarness.requestedBaud);
                    assertEquals(8,UsbHarness.format);
                    assertTrue(label("usb-status").contains("2400 bps / 8N1"));
                }
                assertEquals(id==6?"[1/768/1, 2/0/1, 2/0/1, 1/256/1, 1/514/1, status]":"[1/768/1, 2/0/1]",UsbHarness.control.toString());
                if(id==6)assertTrue(label("usb-status"),label("usb-status").contains("CTS=1 DSR=0 CD=0"));
                File dir=new File(System.getProperty("test.output"));
                File log=new File(dir,"peer-"+terminal+"-"+task+".log");
                ProcessBuilder builder=new ProcessBuilder("python3","-B","tests/android_peer.py",task);
                builder.environment().put("KANALINK_TERMINAL",terminal);
                java.lang.Process child=builder.redirectError(log).start();
                ScheduledExecutorService guard=Executors.newSingleThreadScheduledExecutor();
                guard.schedule(()->{if(child.isAlive())child.destroyForcibly();},60,TimeUnit.SECONDS);
                try(DataInputStream input=new DataInputStream(child.getInputStream());OutputStream out=child.getOutputStream()){
                    int count=0;
                    for(;;){
                        int h=input.read();if(h<0)break;
                        int n=(h<<8)|input.readUnsignedByte();assertTrue(n>0&&n<=216&&++count<16);
                        byte[] packet=new byte[n];input.readFully(packet);
                        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300));
                        UsbHarness.input(packet);
                        out.write(UsbHarness.reply());out.flush();
                    }
                    assertTrue(child.waitFor(7,TimeUnit.SECONDS));idle();
                    assertEquals(java.nio.file.Files.readString(log.toPath()),0,child.exitValue());
                    assertEquals(task.equals("DEMO")?6:task.equals("RUN2")?1:4,count);
                }finally{
                    if(child.isAlive())child.destroyForcibly();guard.shutdownNow();
                }
                assertTrue(label("usb-status"),label("usb-status").contains("K2 一括"));
                assertTrue(label("usb-status"),label("usb-status").contains("破棄 0"));
                if(task.equals("RUN2")){
                    assertEquals(0,a.book.size());assertNull(a.relay);
                    assertTrue(label("usb-status"),label("usb-status").contains("RX 7 B　受信 1 件　送信 1 件"));
                }
                if(task.equals("WEB")){
                    assertEquals(99,a.relay.remaining());
                    assertEquals(2,a.book.size());assertTrue(label("sources").contains("docs.example.org"));
                    capture("web04-"+terminal);
                }
                click("usb");
                for(int i=0;i<120&&a.usb.busy();i++){Thread.sleep(15);idle();}
                assertFalse(a.usb.busy());
                if(task.equals("WEB"))assertNull(a.relay);
            }
        }
    }

    @Test @Config(sdk=35,shadows={UsbHarness.Manager.class,UsbHarness.Connection.class,CredentialScreen.class})
    public void e5HandshakeAndControls()throws Exception{
        shadowOf(a.getPackageManager()).setSystemFeature(PackageManager.FEATURE_USB_HOST,true);
        ShadowUsbManager manager=shadowOf((UsbManager)a.getSystemService(Context.USB_SERVICE));
        manager.addOrUpdateUsbDevice(UsbHarness.device(),true);
        click("model");((Spinner)pop("models")).setSelection(2);idle();ok();
        for(int attempt=0;attempt<3;attempt++){
            UsbHarness.reset();UsbHarness.statusFails=attempt==1;UsbHarness.rtsFails=attempt==2;
            click("usb");assertFalse(pop("usb-flow").isEnabled());assertTrue(((TextView)pop("descriptor")).getText().toString().contains("DTR"));
            ((CheckBox)pop("checked")).setChecked(true);idle();ok();
            for(int i=0;i<120 && label("usb-status").contains("開いて");i++){Thread.sleep(15);idle();}
            if(attempt==2){
                assertFalse(a.usb.busy());assertTrue(label("usb-status").contains("停止"));
                assertFalse(UsbHarness.control.contains("status"));assertTrue(UsbHarness.out.isEmpty());break;
            }
            assertTrue(a.usb.busy());assertTrue(label("usb-status"),label("usb-status").contains(attempt==0?"CTS=1 DSR=0":"CTS=? DSR=?"));
            UsbHarness.input("K2H");
            for(int i=0;i<120 && !label("usb-status").contains("RX 3 B");i++){Thread.sleep(10);idle();}
            assertTrue(label("usb-status"),label("usb-status").contains("RX 3 B　受信 0 件　送信 0 件"));
            UsbHarness.input("A!\r\n");
            byte[] answer=UsbHarness.reply(); assertEquals(19,answer.length);assertEquals("K2TA",new String(answer,0,4,"US-ASCII"));
            for(int i=0;i<120 && !label("usb-status").contains("送信 1 件");i++){Thread.sleep(10);idle();}
            assertTrue(label("usb-status"),label("usb-status").contains("RX 7 B　受信 1 件　送信 1 件"));
            assertEquals(0,a.book.size());
            click("usb");for(int i=0;i<120&&a.usb.busy();i++){Thread.sleep(15);idle();}
            assertFalse(a.usb.busy());assertTrue(UsbHarness.control.toString(),UsbHarness.control.toString().endsWith("1/512/1]"));
        }
    }
    @Test public void reviewTwoUsbPairsAndReset()throws Exception {
        click("model");((Spinner)pop("models")).setSelection(2);idle();ok();
        final String question="ニジハ ナゼ デキルノ?", answer="アマツブノ ナカデ ヒカリガ マガリ、\nイロゴトニ ワカレル カラ デス。";
        Book b=a.book;
        b.submit(b.ticket(true),"ナツノ イロハ?",true,Book.Mode.RELAY,(w,cb)->cb.finish("アオ デス。"));idle();
        b.submit(b.ticket(true),question,true,Book.Mode.RELAY,(w,cb)->cb.finish(answer));idle();
        assertEquals("Q: "+question,label("last-question"));assertEquals("A: "+answer,label("last-answer"));
        assertTrue(v("screen").getContentDescription().toString().startsWith("Q: ﾆｼﾞﾊ ﾅｾﾞ ﾃﾞｷﾙﾉ?\nA: ｱﾏﾂﾌﾞ"));
        capture("qa-review");
        click("detail");
        assertEquals(question,((TextView)pop("full-question")).getText().toString());
        assertEquals(answer,((TextView)pop("full-answer")).getText().toString());
        popup().dismiss();idle();
        click("older");assertEquals("Q: ナツノ イロハ?",label("last-question"));assertEquals("A: アオ デス。",label("last-answer"));
        click("newer");assertEquals("Q: "+question,label("last-question"));assertEquals("A: "+answer,label("last-answer"));
        click("new");((EditText)pop("name")).setText("シンキ");ok();
        assertFalse(v("detail").isShown());assertEquals("",label("last-answer"));assertFalse(label("last-question").contains(question));
        assertEquals(0,a.book.size());
    }
    @Test public void enterAndReviewManualPair()throws Exception {
        click("manual");ok();
        ((EditText)v("draft")).setText("駅の名前は？");click("send");
        assertEquals("Q: 駅の名前は？",label("last-question"));assertEquals(View.GONE,v("last-answer").getVisibility());
        assertTrue(label("turn-kind").contains("手動回答待ち"));assertEquals("",label("last-answer"));
        ((EditText)v("draft")).setText("ガパ エキ デス。");click("send");
        assertTrue(shadowOf(popup()).getMessage().toString().contains("Q: 駅の名前は？\n\nA: ガパ エキ デス。"));
        ok();assertEquals("A: ガパ エキ デス。",label("last-answer"));
        assertTrue(v("screen").getContentDescription().toString().contains("A: ｶﾞﾊﾟ ｴｷ ﾃﾞｽ｡"));
        click("detail");assertEquals("駅の名前は？",((TextView)pop("full-question")).getText().toString());
        assertEquals("ガパ エキ デス。",((TextView)pop("full-answer")).getText().toString());popup().dismiss();
    }

    void relaunch()throws Exception{controller.pause().stop().destroy();start();}
    @Test public void fourChoicesAndPreferenceMigration()throws Exception{
        click("demo");
        String id=a.book.id,old=a.book.at(0).ticket;
        String[] names={"VX-4","PB-1000","PC-E500","AI-1000＋OM-53B"};
        for(int legacy:new int[]{1,2,3,5,7,8,99,-1}){
            a.prefs.edit().putInt("model",legacy).putInt("machine."+legacy+".cols",13).commit();
            relaunch();
            assertTrue(a.needsModel);assertEquals(32,a.profile.cols);assertEquals(id,a.book.id);
            assertFalse(a.usb.busy());assertTrue(label("model").contains("選び直し"));
            assertTrue(label("model").contains("32×4"));
            a.use(Profile.preset(Profile.CUSTOM));
            assertTrue(a.needsModel);assertEquals(legacy,a.prefs.getInt("model",99));
            click("usb");Spinner menu=(Spinner)pop("models");assertNotNull(menu);
            assertEquals(4,menu.getCount());for(int j=0;j<4;j++)assertEquals(names[j],menu.getItemAtPosition(j));
            popup().dismiss();idle();assertFalse(a.usb.busy());assertTrue(a.needsModel);
        }
        a.prefs.edit().putString("model","stale").commit();relaunch();assertTrue(a.needsModel);
        int[] ids={0,4,6,9};
        for(int i=0;i<4;i++){
            click("model");((Spinner)pop("models")).setSelection(i);idle();ok();
            assertFalse(a.needsModel);assertFalse(a.usb.busy());assertEquals(ids[i],a.profile.model);
            assertEquals(names[i],a.profile.name());assertEquals(ids[i],a.prefs.getInt("model",99));
            relaunch();assertFalse(a.needsModel);assertEquals(ids[i],a.profile.model);
            assertEquals(id,a.book.id);assertEquals(old,a.book.at(0).ticket);assertEquals(1,a.book.size());
            assertEquals(13,a.prefs.getInt("machine.1.cols",0));
        }
    }
    @Test public void showMixedAndRecoverOriginal()throws Exception{
        String raw="東京 ノ 気温 ハ -5℃ デス。🐱";
        a.book.submit(a.book.ticket(true),"キオン ハ?",true,Book.Mode.RELAY,(w,c)->c.finish(raw));idle();
        String screen=v("screen").getContentDescription().toString();
        assertTrue(screen,screen.contains("ﾄｳｷｮｳ ﾉ ｷｵﾝ ﾊ -5ﾄﾞ(ｾｯｼ)"));
        assertTrue(screen,screen.contains("?"));assertTrue(label("turn-kind"),label("turn-kind").contains("表示外 1 字"));
        capture("mixed");
        click("detail");assertEquals(raw,((TextView)pop("full-answer")).getText().toString());
        popup().dismiss();idle();
        a.book.submit(a.book.ticket(true),"ワガシ",true,Book.Mode.RELAY,(w,c)->c.finish("蕨餅"));idle();
        assertTrue(v("screen").getContentDescription().toString().contains("ｽﾏﾎ ﾃﾞ ｶｸﾆﾝ"));
        assertEquals("蕨餅",a.book.at(1).answer);
        a.book.submit(a.book.ticket(true),"ナガイ",true,Book.Mode.RELAY,(w,c)->c.finish(PlanTest.repeat("ガ",2200)));idle();
        assertTrue(label("turn-kind"),label("turn-kind").contains("省略"));
    }

    @Test @Config(sdk=35,shadows={UsbHarness.Manager.class,UsbHarness.Connection.class})
    public void comparison()throws Exception{
        capture("empty");
        click("model");((Spinner)pop("models")).setSelection(Profile.position(Profile.VX4));idle();ok();
        a.book.submit(a.book.ticket(true),"カゼハ ドコカラ",true,Book.Mode.RELAY,(work,cb)->cb.finish("キアツノ タカイトコロカラ ヒクイトコロヘ クウキガ ウゴキマス。"));
        a.book.submit(a.book.ticket(true),"ユウヤケハ ナゼ アカイ",true,Book.Mode.RELAY,(work,cb)->cb.finish("ユウガタハ ヒカリガ クウキノ ナカヲ ナガク トオルノデ、アカイ ヒカリガ トドキマス。"));
        a.relay=new DirectClient((net,w)->"テスト","モデル A",5,4,false,a::planError,System::nanoTime);
        a.render();idle();capture("answer");
        shadowOf(a.getPackageManager()).setSystemFeature(PackageManager.FEATURE_USB_HOST,true);
        ShadowUsbManager manager=shadowOf((UsbManager)a.getSystemService(Context.USB_SERVICE));
        manager.addOrUpdateUsbDevice(UsbHarness.device(),true);
        click("usb");capture("usb-dialog",popup().getWindow());
    }

}
