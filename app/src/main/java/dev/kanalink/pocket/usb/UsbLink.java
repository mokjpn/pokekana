package dev.kanalink.pocket.usb;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.*;
import android.content.pm.PackageManager;
import android.hardware.usb.*;
import android.os.*;
import com.hoho.android.usbserial.driver.*;
import dev.kanalink.pocket.core.*;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;

/** Enumeration reads Android metadata only. Neither discovery nor permission opens the port. */
public final class UsbLink {
    public interface Ui {
        void status(String text);
        void permission(boolean granted);
        void invalidated();
    }
    public static final class Item {
        public final UsbDevice device;
        public final int port;
        public final String driver;
        public final String label;
        private final boolean ftdi;
        public boolean fixedRts(int model) {return model==Profile.E500 && ftdi;}
        Item(UsbDevice device,int port,String driver,boolean ftdi) {
            this.ftdi=ftdi;
            this.device=device;this.port=port;this.driver=driver;
            label=String.format(Locale.ROOT,"%04X:%04X  %s  #%d%s",device.getVendorId(),device.getProductId(),
                    driver,device.getDeviceId(),port<0?"":" / "+(port+1));
        }
        @Override public String toString(){return label;}
        public String details() {
            StringBuilder text=new StringBuilder();
            text.append("VID:PID ").append(String.format(Locale.ROOT,"%04X:%04X",device.getVendorId(),device.getProductId()));
            text.append("　候補 ").append(driver);
            int count=device.getInterfaceCount();
            for(int i=0;i<Math.min(6,count);i++) {
                UsbInterface iface=device.getInterface(i);
                int in=0,out=0;
                for(int j=0;j<iface.getEndpointCount();j++) {
                    if(iface.getEndpoint(j).getDirection()==UsbConstants.USB_DIR_IN)in++;else out++;
                }
                text.append(String.format(Locale.ROOT,"\nIF %d  class %02X  IN %d / OUT %d",iface.getId(),
                        iface.getInterfaceClass(),in,out));
            }
            if(count>6) text.append("\n…");
            return text.toString();
        }
        boolean same(UsbDevice other) {
            return other!=null && device.getDeviceName().equals(other.getDeviceName())
                    && device.getDeviceId()==other.getDeviceId() && device.getVendorId()==other.getVendorId()
                    && device.getProductId()==other.getProductId() && device.getInterfaceCount()==other.getInterfaceCount();
        }
    }
    private final Activity host;
    private final UsbManager manager;
    private final Ui ui;
    private final String permissionAction;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final UsbSerialProber prober=UsbSerialProber.getDefaultProber();
    private Item requested;
    private volatile Item active;
    private PendingIntent result;
    private volatile Pump pump;
    private int runId, requestId;
    private volatile boolean stopping,disposed,transport;

    private final BroadcastReceiver receiver=new BroadcastReceiver() {
        @Override public void onReceive(Context c,Intent intent) {
            if(disposed)return;
            if(permissionAction.equals(intent.getAction())&&requested!=null) {
                // Immutable PendingIntent, no reliance on fill-in extras.
                Item previous=requested;
                clearRequest();
                ui.permission(permitted(previous));
            } else if(Intent.ACTION_SCREEN_OFF.equals(intent.getAction())){
                ui.invalidated();
            } else if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(intent.getAction())) {
                ui.invalidated();
                if(active!=null && !present(active)) disconnect();
                if(requested!=null && !present(requested)) { clearRequest();ui.permission(false); }
            }
        }
    };
    private final Runnable requestTimeout=this::expireRequest;
    private void expireRequest(){clearRequest(); ui.permission(false);}
    public UsbLink(Activity host,Ui ui) {
        this.host=host;this.ui=ui;
        manager=(UsbManager)host.getSystemService(Context.USB_SERVICE);
        permissionAction=host.getPackageName()+".PERMISSION."+UUID.randomUUID();
        IntentFilter filter=new IntentFilter(permissionAction);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        if(Build.VERSION.SDK_INT>=33)host.registerReceiver(receiver,filter,Context.RECEIVER_NOT_EXPORTED);
        else host.registerReceiver(receiver,filter);
    }

    public boolean hasHost(){
        return manager!=null && host.getPackageManager().hasSystemFeature(PackageManager.FEATURE_USB_HOST);
    }
    public boolean busy(){return active!=null;}
    public boolean carrying(Item port){
        return port!=null&&transport&&!disposed&&!stopping&&active==port&&permitted(port);
    }
    public boolean stopping(){return stopping;}
    private boolean present(Item item) {
        try { return manager!=null && item.same(manager.getDeviceList().get(item.device.getDeviceName())); }
        catch(RuntimeException failure){return false;}
    }
    public boolean permitted(Item item) {
        try {return present(item)&&manager.hasPermission(item.device);}
        catch(RuntimeException denied){return false;}
    }
    private UsbSerialDriver supported(UsbDevice d) {
        try {
            UsbSerialDriver driver=prober.probeDevice(d);
            if(driver instanceof FtdiSerialDriver || driver instanceof CdcAcmSerialDriver ||
                    driver instanceof Ch34xSerialDriver || driver instanceof Cp21xxSerialDriver ||
                    driver instanceof ProlificSerialDriver)return driver;
        } catch(RuntimeException malformed) { /* visible but cannot open */ }
        return null;
    }
    public List<Item> enumerate() {
        List<Item> items=new ArrayList<>();
        if(!hasHost())return items;
        try {
            for(UsbDevice d:manager.getDeviceList().values()){
                UsbSerialDriver driver=supported(d);
                if(driver==null||driver.getPorts().isEmpty())items.add(new Item(d,-1,"未対応",false));
                else for(int i=0;i<driver.getPorts().size();i++)
                    items.add(new Item(d,i,driver.getClass().getSimpleName().replace("SerialDriver",""),driver instanceof FtdiSerialDriver));
            }
        } catch(RuntimeException bad) {ui.status("USB の列挙に失敗しました");}
        Collections.sort(items,(a,b)->a.label.compareTo(b.label));
        return items;
    }
    private void clearRequest() {
        main.removeCallbacks(requestTimeout);
        if(result!=null)result.cancel();
        requested=null;result=null;
    }
    public void request(Item item) {
        clearRequest();
        if(!present(item)||item.port<0) {ui.permission(false);return;}
        if(permitted(item)) {ui.permission(true);return;}
        requested=item;
        try {
            Intent intent=new Intent(permissionAction).setPackage(host.getPackageName());
            result=PendingIntent.getBroadcast(host,++requestId,intent,PendingIntent.FLAG_ONE_SHOT|PendingIntent.FLAG_IMMUTABLE);
            main.postDelayed(requestTimeout,60000);
            manager.requestPermission(item.device,result);
        } catch(RuntimeException denied) {clearRequest();ui.permission(false);}
    }

    private static final Pump.Clock CLOCK=new Pump.Clock() {
        public long now(){return SystemClock.elapsedRealtime();}
        public void waitMillis(int ms)throws InterruptedException{Thread.sleep(ms);}
    };
    private static class SerialPort implements Pump.Port {
        private final UsbSerialPort port;
        private final boolean fixed;
        SerialPort(UsbSerialPort p,boolean fixed){port=p;this.fixed=fixed;}
        public int read(byte[] dst,int timeout) throws IOException {return port.read(dst,timeout);}
        public void write(byte[] src,int timeout) throws IOException {port.write(src,timeout);}
        public void close() throws IOException {
            if(!port.isOpen())return;
            try {if(fixed)port.setRTS(false);}
            finally {port.close();}
        }
    }
    // One status transaction on open only. FTDI inputs do not measure the E500 CS pin.
    private static String inputs(UsbSerialPort port) {
        try {
            Set<UsbSerialPort.ControlLine> lines=port.getControlLines();
            return "CTS="+(lines.contains(UsbSerialPort.ControlLine.CTS)?1:0)+
                    " DSR="+(lines.contains(UsbSerialPort.ControlLine.DSR)?1:0)+
                    " CD="+(lines.contains(UsbSerialPort.ControlLine.CD)?1:0);
        } catch(IOException|UnsupportedOperationException unavailable) {
            return "CTS=? DSR=? CD=?";
        }
    }
    private final class Monitor implements Pump.Event {
        final int id;
        String settings="", last="";
        Monitor(int id){this.id=id;}
        public void stats(long raw,long rx,long tx,long bad,long timeout) {
            Pump current=pump;
            String protocol=rx==0?"":current!=null&&current.lastFast()?"K2 一括　":"K1　";
            last=protocol+"RX "+raw+" B　受信 "+rx+" 件　送信 "+tx+" 件　破棄 "+bad+"　時間切れ "+timeout;
            post(id,settings+(raw==0?"　要求待ち":"")+"\n"+last);
        }
    }
    public void start(Item item,int model,int baud,boolean rtsCts,Wire.End end,int waitMs,Protocol protocol) {
        if(disposed || busy() || !permitted(item) || item.port<0) {ui.status("USB の選択と許可を確認してください");return;}
        if(!Arrays.asList(300,600,1200,2400,4800,9600).contains(baud))throw new IllegalArgumentException("baud");
        final int id=++runId;
        active=item; stopping=false;
        ui.status("USB を開いています");
        final boolean fixed=item.fixedRts(model);
        final Monitor monitor=new Monitor(id);
        final Pump worker=new Pump(protocol,CLOCK,monitor,end,waitMs);
        pump=worker;
        io.execute(()->{
            String exit="USB を切断しました";
            UsbDeviceConnection handle=null;
            UsbSerialPort port=null;
            try {
                if(worker.stopped())return;
                if(!permitted(item))throw new IOException("permission");
                UsbSerialDriver driver=supported(item.device);
                if(driver==null||item.ftdi!=(driver instanceof FtdiSerialDriver)||item.port>=driver.getPorts().size())throw new IOException("driver");
                port=driver.getPorts().get(item.port);
                if(worker.stopped())return;
                handle=manager.openDevice(item.device);
                if(handle==null)throw new IOException("open");
                if(worker.stopped())return;
                port.open(handle);
                if(worker.stopped())return;
                port.setParameters(baud,8,UsbSerialPort.STOPBITS_1,UsbSerialPort.PARITY_NONE);
                if(worker.stopped())return;
                monitor.settings=baud+" bps / 8N1";
                if(fixed) {
                    // The 15-pin E500 adapter needs asserted RTS without gating TX on CTS.
                    port.setFlowControl(UsbSerialPort.FlowControl.NONE);
                    port.setDTR(false);
                    if(worker.stopped())return;
                    port.setRTS(true);
                    monitor.settings+="　RTS 固定 ON / DTR OFF\n接続時 "+inputs(port);
                } else if(rtsCts) {
                    if(!port.getSupportedFlowControl().contains(UsbSerialPort.FlowControl.RTS_CTS))
                        throw new UnsupportedOperationException("RTS/CTS");
                    port.setFlowControl(UsbSerialPort.FlowControl.RTS_CTS);
                }
                monitor.stats(0,0,0,0,0);
                transport=true;
                worker.run(new SerialPort(port,fixed));
            } catch(InterruptedException stopped){ Thread.currentThread().interrupt(); }
            catch(UnsupportedOperationException mode){exit="この USB 機器は指定設定に未対応です";}
            catch(IOException|RuntimeException error){
                exit="USB 通信を停止しました。許可・配線・設定を確認してください";
                if(!monitor.last.isEmpty())exit+="\n"+monitor.settings+"\n"+monitor.last;
            }
            finally {
                transport=false;
                try { if(port!=null&&port.isOpen())port.close(); } catch(Exception ignored) {}
                try { if(handle!=null)handle.close(); } catch(RuntimeException ignored) {}
                final String message=exit;
                main.post(()->{
                    if(disposed||id!=runId)return;
                    String status=stopping?"USB を切断しました":message;
                    active=null; pump=null; stopping=false;ui.status(status);
                });
            }
        });
    }
    private void post(int id,String message) {
        main.post(()->{if(!disposed && !stopping && id==runId && active!=null)ui.status(message);});
    }
    public void disconnect(){
        if(pump!=null) {
            stopping=true;pump.stop();ui.status("USB を切断中…");
        }
    }
    public void dispose(){
        disposed=true;clearRequest();disconnect();
        host.unregisterReceiver(receiver);
        io.shutdownNow();
    }
}
