package dev.kanalink.pocket;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import static dev.kanalink.pocket.Plan.*;

/** Only one short-lived 127.0.0.1 listener for the system browser redirect. */
final class PlanCallback implements Closeable {
    private final ServerSocket listener;
    private final InetAddress loopback;
    private final long deadline;
    private volatile Socket reading;
    final Attempt attempt;
    PlanCallback(String host,String client,int seconds)throws Exception{
        this(host,client,seconds,"",false);
    }
    PlanCallback(String host,String client,int seconds,String hint,boolean consent)throws Exception{
        loopback=InetAddress.getByAddress(new byte[]{127,0,0,1});
        listener=new ServerSocket(0,4,loopback);
        try {
            attempt=new Attempt(host,client,listener.getLocalPort(),hint,consent);
            deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(seconds);
        }catch(Exception e){listener.close();throw e;}
    }
    @Override public void close(){
        try{listener.close();}catch(IOException ignored){}
        Socket s=reading;
        if(s!=null)try{s.close();}catch(IOException ignored){}
    }
    private static String line(InputStream in,int limit) throws Exception{
        StringBuilder s=new StringBuilder();
        for(int i=0;i<=limit;i++){
            int c=in.read();
            if(c==13){require(in.read()==10);return s.toString();}
            require(c>=32&&c<127);s.append((char)c);
        }
        throw new IOException();
    }
    private Grant request(Socket socket) throws Exception{
        require(loopback.equals(socket.getInetAddress()));
        // Also bound total header time when a local peer trickles one byte at a time.
        long until=Math.min(deadline,System.nanoTime()+TimeUnit.SECONDS.toNanos(4));
        InputStream in=new BufferedInputStream(socket.getInputStream(),2048){
            @Override public synchronized int read() throws IOException{
                if(System.nanoTime()>=until)throw new SocketTimeoutException();
                return super.read();
            }
        };
        String[] first=line(in,8250).split(" ",-1);
        require(first.length==3&&"GET".equals(first[0])&&"HTTP/1.1".equals(first[2]));
        boolean found=false;
        int total=0;
        for(int n=0;n<96;n++){
            String h=line(in,6144);
            total+=h.length();require(total<=24576);
            if(h.isEmpty()){
                require(found);
                return attempt.accept(first[1]);
            }
            int colon=h.indexOf(':');require(colon>0);
            String k=h.substring(0,colon).toLowerCase(Locale.ROOT);
            String v=h.substring(colon+1).trim();
            if("host".equals(k)){
                require(!found&&v.equals("127.0.0.1:"+listener.getLocalPort()));found=true;
            }
            require(!"transfer-encoding".equals(k)&&(!"content-length".equals(k)||"0".equals(v)));
        }
        throw new IOException();
    }
    private static void page(Socket s,Grant grant){
        String msg=grant==null?"このリクエストは受け付けられません。":grant.denied?
            "ログインは完了しませんでした。":"認証結果を受け取りました。";
        String body="<!doctype html><html lang=ja><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'>"
                +"<title>ポケかな 接続</title><body><h2>ポケかな 接続</h2><p>"+msg+"</p>"
                +"<p>このタブを閉じてアプリに戻り、結果を確認してください。</p></body></html>";
        byte[] bytes=body.getBytes(StandardCharsets.UTF_8);
        String head="HTTP/1.1 "+(grant==null?"400 Bad Request":"200 OK")+"\r\nConnection: close\r\n"
                +"Cache-Control: no-store\r\nContent-Type: text/html; charset=utf-8\r\nReferrer-Policy: no-referrer\r\n"
                +"Content-Security-Policy: default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'\r\n"
                +"X-Content-Type-Options: nosniff\r\nContent-Length: "+bytes.length+"\r\n\r\n";
        try{OutputStream out=s.getOutputStream();out.write(head.getBytes(StandardCharsets.US_ASCII));out.write(bytes);out.flush();}
        catch(IOException ignored){}
    }
    Grant await() throws Exception{
        try {
            for(int n=0;n<64;n++) {
                long left=TimeUnit.NANOSECONDS.toMillis(deadline-System.nanoTime());
                if(left<=0)break;
                listener.setSoTimeout((int)Math.min(left,300000));
                try(Socket s=listener.accept()) {
                    reading=s;
                    if(listener.isClosed())throw new SocketException();
                    s.setSoTimeout((int)Math.max(1,Math.min(2200,left)));
                    Grant g;
                    try { g=request(s); } catch(Exception invalid) {page(s,null);continue;}
                    require(System.nanoTime()<deadline);
                    page(s,g);return g;
                }finally{reading=null;}
            }
            throw new SocketTimeoutException();
        } finally {close();}
    }
}
