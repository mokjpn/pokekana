package dev.kanalink.pocket;

import org.json.JSONObject;
import dev.kanalink.pocket.core.Source;
import javax.net.ssl.HttpsURLConnection;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import static dev.kanalink.pocket.Plan.*;

/** A single foreground job. Fixed public HTTPS destinations only. No redirects or automatic retries. */
class PlanNet {
    static final int REQUEST_BYTES=65536;
    private PlanSearch search;
    boolean confirmedPlain(){return search!=null&&search.confirmedPlain();}
    List<Source> sources(){return search==null?Collections.emptyList():search.sources();}
    interface Connection { HttpsURLConnection open(URL u) throws Exception; }
    private final Connection supplier;
    private static final ScheduledExecutorService timeouts=Executors.newSingleThreadScheduledExecutor(task->{Thread t=new Thread(task,"http-timeout"); t.setDaemon(true);return t;});
    private final AtomicReference<HttpsURLConnection> active=new AtomicReference<>();
    private volatile boolean stopped;
    private String stage="認証";
    private boolean missingType;
    // where() is UI only. Never include a URL, request ID, server message or body there.
    // Reset on every request, including when a token refresh precedes inference.
    private int lastStatus;
    private String requestId="";
    private BooleanSupplier permit=()->true;
    void permitWhile(BooleanSupplier check){permit=check;}
    int httpStatus(){return lastStatus;}
    // Memory only. No request bodies, free-text messages, tokens or URLs.
    static final class Diagnostic {
        final int status;
        final String requestId,shape,code,param;
        Diagnostic(int status,String requestId,Fault f){
            this.status=status;
            this.requestId=requestId;
            this.shape=f==null?"":f.shape;this.code=f==null?"":f.code;this.param=f==null?"":f.param;
        }
    }
    Diagnostic diagnostic(Exception e){return new Diagnostic(lastStatus,requestId,e instanceof Fault?(Fault)e:null);}
    String where(){return stage+(lastStatus>=100&&lastStatus<=599?" / HTTP "+lastStatus:"");}
    boolean withoutResponseType(){return missingType;}
    // The public Sign in with ChatGPT client can receive SSE with no Content-Type.
    // Raw header only. URLConnection.getContentType() may synthesize one.
    static void checkType(String target,String type)throws Fault{
        String mime=type==null?"":type.split(";",2)[0].trim().toLowerCase(Locale.ROOT);
        if(RESPONSES.equals(target)){
            if(type!=null&&!type.trim().isEmpty()&&!"text/event-stream".equals(mime))
                throw new Fault("回答の通信形式が異なります。本文は採用していません。");
        }else if(!"application/json".equals(mime)&&!(JWKS.equals(target)&&"application/jwk-set+json".equals(mime)))
            throw new Fault("認証またはモデルのデータ形式が異なります。");
    }
    PlanNet(){this(u->(HttpsURLConnection)u.openConnection());}
    PlanNet(Connection supplier){this.supplier=supplier;}

    static String read(InputStream in,int max)throws Exception{
        ByteArrayOutputStream b=new ByteArrayOutputStream();
        byte[] data=new byte[4096];
        for(int n;(n=in.read(data))!=-1;){
            require(n>0&&b.size()+n<=max);
            b.write(data,0,n);
        }
        return decode(b.toByteArray());
    }
    void stop(){
        stopped=true;
        HttpsURLConnection c=active.getAndSet(null);
        if(c!=null)new Thread(c::disconnect,"stop-openai").start();
    }
    boolean stopped(){return stopped||!permit.getAsBoolean();}
    JSONObject keys()throws Exception{return object(request(JWKS,null,null,false));}
    JSONObject token(String form,boolean refresh)throws Exception{return object(request(TOKEN,null,form,refresh));}
    List<Model> catalog(String bearer)throws Exception{return models(object(request(MODELS,bearer,null,false)));}
    void revoke(String form)throws Exception{request(REVOKE,null,form,false);}
    String respond(String access,JSONObject body)throws Exception{
        search=body.has("tools")?new PlanSearch():null;
        return request(RESPONSES,access,body.toString(),false);
    }

    private String request(String target,String bearer,String data,boolean refresh)throws Exception{
        lastStatus=0;requestId="";
        boolean inference=RESPONSES.equals(target);
        stage=inference?"回答への接続":TOKEN.equals(target)?"認証の更新":JWKS.equals(target)?"署名の確認":MODELS.equals(target)?"モデル一覧":"登録の解除";
        require(!stopped()&&Arrays.asList(MODELS,RESPONSES,TOKEN,REVOKE,JWKS).contains(target));
        require((inference||MODELS.equals(target))==(bearer!=null));
        if(bearer!=null)require(bearer.matches("[!-~]{1,32768}"));
        HttpsURLConnection c=supplier.open(new URL(target));
        require(active.compareAndSet(null,c));
        boolean web=inference&&search!=null;
        ScheduledFuture<?> deadline=timeouts.schedule(this::stop,web?180:inference?65:18,TimeUnit.SECONDS);
        try{
            if(stopped())throw new SocketTimeoutException();
            c.setInstanceFollowRedirects(false);c.setUseCaches(false);
            c.setConnectTimeout(8000);c.setReadTimeout(web?120000:inference?43000:14000);
            c.setRequestProperty("Accept",inference?"text/event-stream":"application/json");
            c.setRequestProperty("Accept-Encoding","identity");
            c.setRequestProperty("User-Agent","KanaLink-Pocket/0.4.3-rc5 Android");
            c.setRequestProperty("Cache-Control","no-store");
            if(bearer!=null)c.setRequestProperty("Authorization","Bearer "+bearer);
            if(data!=null){
                byte[] bytes=data.getBytes(StandardCharsets.UTF_8);require(bytes.length<=REQUEST_BYTES);
                c.setRequestMethod("POST");c.setDoOutput(true);
                c.setRequestProperty("Content-Type",inference?"application/json; charset=utf-8":"application/x-www-form-urlencoded");
                c.setFixedLengthStreamingMode(bytes.length);
                if(stopped())throw new SocketTimeoutException();
                try(OutputStream out=c.getOutputStream()){
                    if(stopped())throw new SocketTimeoutException();
                    out.write(bytes);
                }
            }else c.setRequestMethod("GET");
            if(stopped())throw new SocketTimeoutException();
            int status=c.getResponseCode();
            lastStatus=status;
            String trace=c.getHeaderField("x-request-id");
            if(trace!=null&&trace.matches("[A-Za-z0-9_-]{1,128}"))requestId=trace;
            if(status<100||status>599)throw new Fault("通信相手の応答番号を確認できませんでした。");
            if(status!=200){
                JSONObject body=new JSONObject();
                String format="empty";
                try(InputStream in=c.getErrorStream()){
                    if(in!=null){
                        format="unreadable";
                        String raw=read(in,32768).trim();
                        format=raw.isEmpty()?"empty":"unrecognized";
                        if(!raw.isEmpty()){body=object(raw);format=null;}
                    }
                }
                catch(Exception ignored){}
                Fault failure=inference?generationError(status,body):error(status,body,refresh);
                if(format!=null)failure.shape=format;
                if(web&&status==400&&failure.action==Action.NONE&&failure.code.isEmpty()){
                    Fault unsupported=new Fault("Web 検索・推論の指定を利用できませんでした。対応モデルとプランを確認してください。自動再送はしません。");
                    unsupported.shape=failure.shape;throw unsupported;
                }
                throw failure;
            }
            if(REVOKE.equals(target))return "";
            if(inference)stage="回答の形式";
            String type=c.getHeaderField("Content-Type");
            checkType(target,type);
            if(inference){
                missingType=type==null||type.trim().isEmpty();
                stage=missingType?"回答の受信・種類指定なし":"回答の受信";
            }
            try(InputStream in=c.getInputStream()){
                String result=inference?PlanStream.read(in,search):read(in,MODELS.equals(target)?2097152:131072);
                if(stopped())throw new SocketTimeoutException();
                return result;
            }
        } finally {deadline.cancel(false);active.compareAndSet(c,null);c.disconnect();}
    }
}
