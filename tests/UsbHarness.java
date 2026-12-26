package dev.kanalink.pocket;

import android.app.PendingIntent;
import android.hardware.usb.*;
import org.robolectric.annotation.*;
import org.robolectric.shadows.*;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import dev.kanalink.pocket.core.Wire;

/** A test-only USB bus below the real serial driver. No physical endpoints are opened. */
public final class UsbHarness {
    static final BlockingQueue<byte[]> in=new ArrayBlockingQueue<>(96),out=new ArrayBlockingQueue<>(96);
    static final AtomicInteger claims=new AtomicInteger(),closed=new AtomicInteger();
    static volatile PendingIntent request;
    static volatile int requestedBaud,format;
    static volatile boolean malformed;
    static volatile boolean statusFails, rtsFails;
    static final java.util.List<String> control=new java.util.concurrent.CopyOnWriteArrayList<>();
    static void reset() {
        in.clear();out.clear();control.clear();statusFails=rtsFails=false;claims.set(0);closed.set(0);
        request=null;requestedBaud=format=-1;malformed=false;
    }
    static UsbDevice device(){
        UsbConfiguration config=new UsbConfiguration(1,"test",128,50);
        UsbInterface iface=new UsbInterface(0,0,"test",255,255,255);
        iface.setEndpoints(new UsbEndpoint[]{new UsbEndpoint(0x81,2,64,0),new UsbEndpoint(2,2,64,0)});
        config.setInterfaces(new UsbInterface[]{iface});
        IUsbSerialReader reader=new IUsbSerialReader.Stub(){
            public String getSerial(String pkg){throw new AssertionError("no serial number");}
        };
        return new UsbDevice.Builder("/dev/bus/usb/001/021",0x0403,0x6001,0,0,0,"demo","fixture","1.0",
                new UsbConfiguration[]{config},"",false,false,false,false,false).build(reader);
    }
    @Implements(UsbManager.class)
    public static class Manager extends ShadowUsbManager {
        @Implementation protected void requestPermission(UsbDevice d,PendingIntent callback) {
            request=callback;
        }
    }
    @Implements(UsbDeviceConnection.class)
    public static class Connection extends ShadowUsbDeviceConnection {
        @Implementation @Override protected boolean claimInterface(UsbInterface i,boolean force) {
            claims.incrementAndGet();return true;
        }
        @Implementation @Override protected boolean releaseInterface(UsbInterface i){return true;}
        @Implementation protected byte[] getRawDescriptors() {
            if(malformed)return new byte[3];
            byte[] descriptor=new byte[18];
            descriptor[0]=18;descriptor[1]=1;descriptor[7]=8;descriptor[8]=3;descriptor[9]=4;
            descriptor[10]=1;descriptor[11]=0x60;descriptor[13]=6;
            return descriptor;
        }
        @Implementation @Override protected int controlTransfer(int type,int request,int value,
                int index,byte[] data,int length,int timeout) {
            if(type==64 && (request==1 || request==2))control.add(request+"/"+value+"/"+index);
            if(type==64 && request==1 && value==514 && rtsFails)return -1;
            if(type==192 && request==5) {
                control.add("status");
                if(statusFails)return -1;
                data[0]=0x10;data[1]=0x60;
            }
            if(type==64&&request==3)requestedBaud=value;
            if(type==64&&request==4)format=value;
            return length;
        }
        @Implementation protected void close(){closed.incrementAndGet();}
        @Implementation @Override protected int bulkTransfer(UsbEndpoint ep,byte[] buffer,int size,int timeout) {
            return bulkTransfer(ep,buffer,0,size,timeout);
        }
        @Implementation @Override protected int bulkTransfer(UsbEndpoint ep,byte[] buffer,int start,int size,int timeout) {
            if(timeout<1)throw new AssertionError("unbounded wait");
            if(ep.getDirection()==UsbConstants.USB_DIR_OUT) {
                out.add(Arrays.copyOfRange(buffer,start,start+size));return size;
            }
            try {
                byte[] b=in.poll(Math.min(20,timeout),TimeUnit.MILLISECONDS);
                if(b==null)return -1;
                if(b.length>size)throw new AssertionError("buffer");
                System.arraycopy(b,0,buffer,start,b.length);
                return b.length;
            } catch(InterruptedException ex){Thread.currentThread().interrupt();return -1;}
        }
    }
    static void input(String text){
        input(text.getBytes(StandardCharsets.US_ASCII));
    }
    static void input(byte[] line){
        for(int i=0;i<line.length;i+=23){
            int size=Math.min(23,line.length-i);
            byte[] packet=new byte[size+2];
            packet[0]=1; packet[1]=0x60; // each FTDI USB IN packet starts with two status bytes
            System.arraycopy(line,i,packet,2,size);
            in.add(packet);
        }
    }
    static Wire.Frame roundTrip(Wire.Frame request)throws Exception{
        input(request.line()+"\r\n");
        String data=new String(reply(),StandardCharsets.US_ASCII);
        return Wire.Frame.parse(data.substring(0,data.length()-2));
    }
    static byte[] reply()throws Exception{
        ByteArrayOutputStream result=new ByteArrayOutputStream();
        final long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(8);
        while(result.size()<=187){
            byte[] packet=out.poll(Math.max(1,end-System.nanoTime()),TimeUnit.NANOSECONDS);
            if(packet==null)throw new AssertionError("no reply from the FTDI fixture");
            result.write(packet);
            String data=result.toString("US-ASCII");
            if(data.endsWith("\r\n") && result.size()<=187)return result.toByteArray();
        }
        throw new AssertionError("oversized reply");
    }
    private UsbHarness(){}
}
