package dev.kanalink.pocket;

import dev.kanalink.pocket.core.*;
import java.io.*;
import java.net.*;
import java.security.*;
import java.security.interfaces.RSAPublicKey;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;
import static dev.kanalink.pocket.Plan.*;

/** Only synthetic credentials. HTTP tests supply an in-memory HttpsURLConnection and no DNS. */
public final class PlanTest {
    static final String CLIENT="oaiapp_example",HOST="urn:uuid:"+UUID.randomUUID();
    static int count;
    interface Checked {void run()throws Exception;}
    static void check(boolean value){count++;if(!value)throw new AssertionError("check "+count);}
    static void reject(Checked test)throws Exception{
        try {test.run();}catch(Exception e){count++;return;}
        throw new AssertionError("expected rejection at "+count);
    }
    static String repeat(String s,int n){StringBuilder b=new StringBuilder();while(n-->0)b.append(s);return b.toString();}
    static byte[] utf(String s){return s.getBytes(StandardCharsets.UTF_8);}
    static InputStream bytes(String s){return new ByteArrayInputStream(utf(s));}
    static String data(JSONObject obj){return "data: "+obj.toString()+"\r\n\r\n";}
    static String delta(String s)throws Exception{return data(new JSONObject().put("type","response.output_text.delta").put("delta",s));}
    static String complete(String s)throws Exception{
        JSONObject response=new JSONObject().put("status","completed").put("error",JSONObject.NULL);
        if(s!=null){
            JSONObject content=new JSONObject().put("type","output_text").put("text",s);
            JSONObject item=new JSONObject().put("role","assistant").put("type","message").put("content",new JSONArray().put(content));
            response.put("output",new JSONArray().put(new JSONObject().put("type","reasoning")).put(item));
        }
        return data(new JSONObject().put("type","response.completed").put("response",response));
    }
    static String target(Attempt a){return CALLBACK+"?state="+a.state+"&code=fake%2Bcode%2F1&client_id="+CLIENT;}
    static void attempt()throws Exception{
        Attempt a=new Attempt(HOST,"",1455), b=new Attempt(HOST,CLIENT,1581);
        check(!a.state.equals(b.state)&&!a.nonce.equals(b.nonce)&&!a.verifier.equals(b.verifier));
        String url=a.url();
        check(url.startsWith(AUTH+"?client_id="+NEW+"&")&&url.contains("agent_name_hint="));
        check(url.contains("ext_agent_host_id=urn%3Auuid%3A")&&url.contains("state="+a.state)&&url.contains("nonce="+a.nonce));
        check(url.contains("code_challenge="+b64(MessageDigest.getInstance("SHA-256").digest(utf(a.verifier))))&&url.contains("code_challenge_method=S256"));
        check(!url.contains(a.verifier)&&!url.contains("client_secret")&&!url.contains("access_token"));
        check(a.callback.equals("http://127.0.0.1:1455/auth/callback"));
        check(!b.url().contains("agent_name_hint")&&b.url().contains("client_id="+CLIENT));
        Grant granted=a.accept(target(a));
        check(!granted.denied&&granted.id.equals(CLIENT)&&granted.form.contains("code_verifier="+a.verifier));
        check(granted.form.contains("code=fake%2Bcode%2F1")&&granted.form.contains("resource=https%3A%2F%2Fapi.openai.com%2Fv1"));
        check(granted.form.contains("redirect_uri=http%3A%2F%2F127.0.0.1%3A1455%2Fauth%2Fcallback"));
        check(a.accept(CALLBACK+"?state="+a.state+"&error=access_denied").denied);
        check(b.accept(CALLBACK+"?state="+b.state+"&code=test").id.equals(CLIENT));
        for(String bad:new String[]{target(b),target(a)+"&state="+a.state,target(a)+"&%73tate="+a.state,
                target(a)+"&code=extras",target(a)+"#suffix",target(a).replace(CLIENT,NEW),target(a).replace("code=","nocode="),
                target(a).replace(CALLBACK,"/callback"),target(a).replace("client_id=","x="),target(a)+"&x=%zz",
                target(a)+"&data="+repeat("A",8200),CALLBACK+"?error=access_denied"})reject(()->a.accept(bad));
        reject(()->b.accept(target(b).replace(CLIENT,"other_client")));
        reject(()->new Attempt(HOST,NEW,1555));
        reject(()->new Attempt(HOST,"",21));
        permissions(SCOPE);
        reject(()->permissions("openid profile email resource.invoke"));
        reject(()->permissions("resource.invoke chatgpt.tokens.use.directX"));
        check(error(403,new JSONObject().put("error",new JSONObject().put("code","chatpass_v2_scope_not_authorized")),false).getMessage().contains("許可"));
        check(error(429,new JSONObject().put("error",new JSONObject().put("code","subscription_sharing_usage_limit_exceeded")),false).getMessage().contains("上限"));
        check(error(400,new JSONObject().put("error","invalid_grant"),true).invalidRefresh);
        check(!message(new IOException("CONFIDENTIAL")).contains("CONFIDENTIAL"));
        System.out.println("PASS authorization, PKCE, state, consent, errors");
    }

    static KeyPair mockKey;
    static JSONObject jwks;
    static String sign(JSONObject claims)throws Exception{
        String header=b64(utf("{\"alg\":\"RS256\",\"kid\":\"mock-key\"}"));
        String body=header+"."+b64(utf(claims.toString()));
        Signature signature=Signature.getInstance("SHA256withRSA");
        signature.initSign(mockKey.getPrivate());signature.update(utf(body));
        return body+"."+b64(signature.sign());
    }
    static JSONObject claims(Attempt a)throws Exception{
        return new JSONObject().put("sub","demo-user").put("email","test@example.invalid").put("iat",PlanAccount.now())
            .put("exp",PlanAccount.now()+3600).put("nonce",a.nonce).put("aud",CLIENT).put("iss",ISSUER);
    }
    static void signatures()throws Exception{
        KeyPairGenerator pair=KeyPairGenerator.getInstance("RSA");pair.initialize(2048);mockKey=pair.generateKeyPair();
        RSAPublicKey key=(RSAPublicKey)mockKey.getPublic();
        JSONObject rsa=new JSONObject().put("kty","RSA").put("kid","mock-key").put("alg","RS256").put("use","sig")
            .put("n",b64(key.getModulus().toByteArray())).put("e",b64(key.getPublicExponent().toByteArray()));
        jwks=new JSONObject().put("keys",new JSONArray().put(rsa));
        Attempt a=new Attempt(HOST,"",1456);
        String valid=sign(claims(a));
        long now=PlanAccount.now();
        check(identity(valid,jwks,CLIENT,a.nonce,"",now).getString("sub").equals("demo-user"));
        check(identity(valid,jwks,CLIENT,a.nonce,"demo-user",now)!=null);
        String invalid=valid.substring(0,valid.lastIndexOf('.')+1)+b64(new byte[256]);
        reject(()->identity(invalid,jwks,CLIENT,a.nonce,"",now));
        reject(()->identity(valid,jwks,CLIENT,"wrong","",now));
        reject(()->identity(valid,jwks,CLIENT,a.nonce,"other",now));
        reject(()->identity(valid,jwks,"another",a.nonce,"",now));
        reject(()->identity(valid,jwks,CLIENT,a.nonce,"",now+4000));
        reject(()->identity(valid,new JSONObject().put("keys",new JSONArray().put(rsa).put(rsa)),CLIENT,a.nonce,"",now));
        for(JSONObject bad:new JSONObject[]{claims(a).put("iss","https://example.invalid"),claims(a).put("iat",now+150),
                claims(a).put("nbf",now+500),claims(a).put("aud",new JSONArray().put(CLIENT).put("other")),
                claims(a).put("azp","other"),claims(a).put("nonce",JSONObject.NULL),claims(a).put("sub","")})
            reject(()->identity(sign(bad),jwks,CLIENT,a.nonce,"",now));
        System.out.println("PASS standard OIDC verification with synthetic ID tokens");
    }
    static class Memory implements PlanAccount.Store{
        String data;boolean fail;
        public String read(){return data;}
        public void write(String text)throws IOException {if(fail)throw new IOException();data=text;}
    }
    static class MockNet extends PlanNet{
        MockNet(){super(u->{throw new AssertionError("network disabled");});}
        JSONObject issued;String lastForm;int exchanges,revocations;
        Fault fail;
        @Override JSONObject token(String form,boolean refresh)throws Exception{
            exchanges++;lastForm=form;
            if(fail!=null)throw fail;
            return issued;
        }
        @Override JSONObject keys(){return jwks;}
        @Override void revoke(String form)throws Exception{revocations++;lastForm=form;if(fail!=null)throw fail;}
    }
    static JSONObject issued(Attempt a)throws Exception{
        return new JSONObject().put("token_type","Bearer").put("scope",SCOPE).put("id_token",sign(claims(a)))
            .put("access_token","fake-access").put("refresh_token","fake-refresh").put("expires_in",3600);
    }
    static void account()throws Exception{
        Memory memory=new Memory();
        PlanAccount account=new PlanAccount(memory);account.load();
        check(!account.logged()&&account.client().isEmpty());
        MockNet net=new MockNet();
        Attempt a=new Attempt(HOST,"",1456);
        reject(()->account.authorize(net,a,a.accept(CALLBACK+"?state="+a.state+"&error=access_denied")));
        check(net.exchanges==0&&memory.data==null);
        net.issued=issued(a).put("scope","openid profile email");
        Memory locked=new Memory();PlanAccount limited=new PlanAccount(locked);limited.load();
        limited.authorize(net,a,a.accept(target(a)));
        check(limited.logged()&&!limited.view().allowed&&!locked.data.contains("fake-access"));
        reject(()->limited.bearer(net));check(net.exchanges==1);
        String hint=limited.hintAt(0);
        Attempt retry=new Attempt(HOST,limited.client(),1460,hint,true);
        check(retry.url().contains("prompt=consent")&&!retry.url().contains("agent_name_hint")
                &&retry.url().contains("id_token_hint="+hint)&&!retry.url().contains("fake-access")
                &&!retry.url().contains("fake-refresh")&&!retry.url().contains("force_reconsent"));
        check(!new Attempt(HOST,limited.client(),1460,hint,false).url().contains("prompt="));
        reject(()->new Attempt(HOST,"",1460,hint,true));
        check(!account.logged());
        net.issued=issued(a);memory.fail=true;
        reject(()->account.authorize(net,a,a.accept(target(a))));
        check(!account.logged());memory.fail=false;
        account.authorize(net,a,a.accept(target(a)));
        check(account.logged()&&account.client().equals(CLIENT)&&account.name().equals("t…@example.invalid"));
        check(account.bearer(net).equals("fake-access")&&net.exchanges==3);
        net.issued=issued(retry);
        limited.authorize(net,retry,retry.accept(target(retry)));check(limited.view().allowed);
        registrations(account,memory);
        Attempt b=new Attempt(HOST,CLIENT,1555);
        net.issued=issued(b).put("id_token",sign(claims(b).put("sub","different-account")));
        String before=memory.data;
        reject(()->account.authorize(net,b,b.accept(target(b))));
        check(account.logged()&&before.equals(memory.data));
        net.issued=issued(b).put("expires_in",33);
        account.authorize(net,b,b.accept(target(b)));
        PlanAccount restarted=new PlanAccount(memory);restarted.load();
        check(restarted.logged());
        net.issued=new JSONObject().put("token_type","Bearer").put("access_token","renewal")
            .put("refresh_token","rotated").put("expires_in",3600);
        check(restarted.bearer(net).equals("renewal")&&net.lastForm.contains("grant_type=refresh_token"));
        check(net.lastForm.contains("refresh_token=fake-refresh")&&!net.lastForm.contains("scope="));
        check(!memory.data.contains("fake-refresh")&&!memory.data.contains("fake-access"));
        check(restarted.logout(net)&&net.revocations==1&&net.lastForm.contains("token=rotated"));
        check(restarted.client().equals(CLIENT)&&!restarted.logged()&&memory.data.contains("demo-user")&&!memory.data.contains("rotated"));
        reject(()->restarted.bearer(net));
        net.issued=issued(b).put("expires_in",10);restarted.authorize(net,b,b.accept(target(b)));
        net.fail=error(400,new JSONObject().put("error","invalid_grant"),true);
        reject(()->restarted.bearer(net));check(!restarted.logged());
        net.fail=null;net.issued=issued(b);restarted.authorize(net,b,b.accept(target(b)));
        net.fail=error(403,new JSONObject(),false);
        check(!restarted.logout(net)&&!restarted.logged()&&!memory.data.contains("access"));
        Memory exp=new Memory();PlanAccount expired=new PlanAccount(exp);expired.load();
        net.fail=error(400,new JSONObject().put("error","invalid_grant"),false);
        reject(()->expired.authorize(net,a,a.accept(target(a))));check(!expired.logged()&&expired.client().equals(CLIENT));
        Memory broken=new Memory();broken.data="{\"refresh\":\"invalid\"}";
        PlanAccount invalid=new PlanAccount(broken);reject(invalid::load);reject(invalid::load);
        System.out.println("PASS account binding, persistence, expiry, refresh rotation, sign-out");
    }
    static void registrations(PlanAccount original,Memory multi)throws Exception{
        Memory data=new Memory();
        data.data=object(multi.data).getJSONArray("records").getJSONObject(0).toString(); // Legacy file
        String existing=data.data;
        PlanAccount local=new PlanAccount(data);local.load();
        check(local.client().equals(original.client())&&local.view().slot==0&&local.view().allowed&&data.data.equals(existing));
        long old=local.view().generation;
        String second="oaiapp_another";
        MockNet net=new MockNet();
        Attempt add=new Attempt(HOST,local.clientAt(1),1463,local.hintAt(1),false);
        check(add.authorized.isEmpty()&&!add.url().contains("id_token_hint"));
        reject(()->local.authorize(net,add,add.accept(target(add)),1));
        check(net.exchanges==0&&data.data.equals(existing));
        Grant grant=add.accept(target(add).replace(CLIENT,second));
        net.issued=issued(add); // Wrong audience
        reject(()->local.authorize(net,add,grant,1));
        check(local.view().slot==0&&data.data.equals(existing));
        net.issued=issued(add).put("id_token",sign(claims(add).put("aud",second)))
            .put("access_token","other-access").put("refresh_token","other-refresh");
        data.fail=true;reject(()->local.authorize(net,add,grant,1));data.fail=false;
        check(local.view().slot==0&&data.data.equals(existing));
        local.authorize(net,add,grant,1);
        check(local.client().equals(second)&&local.view().labels.size()==2&&local.view().slot==1);
        check(!local.view().labels.get(0).equals(local.view().labels.get(1))&&local.name().equals(original.name()));
        reject(()->local.bearer(net,old));
        check(local.bearer(net).equals("other-access"));
        PlanAccount again=new PlanAccount(data);again.load();
        check(again.view().slot==1&&again.bearer(net).equals("other-access"));
        Attempt back=new Attempt(HOST,again.clientAt(0),1464,again.hintAt(0),false);
        check(back.url().contains("client_id="+CLIENT)&&!back.url().contains("agent_name_hint")
                &&!back.url().contains("prompt=")&&!back.url().contains(again.hintAt(1)));
        net.issued=issued(back).put("id_token",sign(claims(back).put("sub","wrong")));
        reject(()->again.authorize(net,back,back.accept(target(back)),0));
        check(again.view().slot==1&&again.bearer(net).equals("other-access"));
        net.issued=issued(back);
        again.authorize(net,back,back.accept(target(back)),0);
        check(again.view().slot==0&&again.bearer(net).equals("fake-access"));
        check(again.logout(net,1)&&!data.data.contains("other-access")&&!data.data.contains("other-refresh")
                &&again.hintAt(1).isEmpty()&&again.clientAt(1).equals(second)&&again.view().allowed);
        reject(()->again.clientAt(3));reject(()->again.clientAt(-1));
        for(String scopes:new String[]{"","openid profile","resource.invoke","chatgpt.tokens.use.direct",null}){
            Memory empty=new Memory();PlanAccount noPlan=new PlanAccount(empty);noPlan.load();
            Attempt a=new Attempt(HOST,"",1465);
            net.issued=new JSONObject().put("id_token",sign(claims(a))).put("scope",scopes);
            noPlan.authorize(net,a,a.accept(target(a)));
            check(noPlan.logged()&&!noPlan.view().allowed);
            int calls=net.exchanges;reject(()->noPlan.bearer(net));check(net.exchanges==calls);
            check(noPlan.logout(net)&&!noPlan.logged()&&noPlan.hintAt(0).isEmpty());
        }
        for(String code:new String[]{"invalid_grant","invalid_refresh_token","token_expired","refresh_token_expired",
                "refresh_token_invalidated","refresh_token_reused","subscription_sharing_usage_unavailable","invalid_client"}){
            Memory test=new Memory();test.data=object(existing).put("until",1).toString();
            PlanAccount expiry=new PlanAccount(test);expiry.load();
            net.fail=error(code.endsWith("unavailable")?503:400,new JSONObject().put("error",code),true);
            reject(()->expiry.bearer(net));
            boolean retained=code.endsWith("unavailable")||code.equals("invalid_client");
            check(expiry.logged()==retained&&expiry.view().expired!=retained&&expiry.client().equals(CLIENT));
            check(test.data.contains("fake-refresh")==retained&&test.data.contains("id_token")==retained);
        }
        check(generationError(429,object("{\"error\":{\"code\":\"subscription_sharing_usage_limit_exceeded\"}}")).action==Action.USAGE);
        check(generationError(429,object("{\"error\":{\"code\":\"rate_limit_exceeded\"}}")).action==Action.NONE);
        check(generationError(403,object("{\"code\":\"subscription_sharing_user_not_eligible\"}")).action==Action.RESTRICTED);
        check(generationError(403,object("{\"code\":\"chatpass_v2_scope_not_authorized\"}")).action==Action.CONSENT);
        check(generationError(401,new JSONObject()).action==Action.LOGIN);
        System.out.println("PASS legacy migration, account isolation, sign-in without grant, re-consent, paused usage and terminal errors");
    }
static String modelsJson="{\"models\":[{\"visibility\":\"hide\"},{\"visibility\":\"list\",\"slug\":\"example-B\",\"display_name\":\"Model B\"},"+
        "{\"visibility\":\"list\",\"slug\":\"example-A\",\"display_name\":\"Model A\"},{\"visibility\":\"list\",\"slug\":\"example-B\",\"display_name\":\"B\"}]}";
    static void streams()throws Exception{
        List<Model> options=models(object(modelsJson));
        check(options.size()==2&&options.get(0).slug.equals("example-B")&&options.get(1).label.equals("Model A"));
        reject(()->models(object("{\"data\":[{\"id\":\"example\"}]}")));
        reject(()->models(object("{\"models\":[]}")));
        reject(()->models(object(modelsJson.replace("example-A","foo/bar"))));
        reject(()->object(repeat("{\"x\":",70)+"0"+repeat("}",70)));
        reject(()->object("{}[]"));
        String raw="\ufeff: ping\r\nevent: response.output_text.delta\r\n"+delta("ｶﾞ")+delta("ぱ。")+complete(null);
        check(PlanStream.read(bytes(raw)).equals("ガパ。"));
        check(PlanStream.read(bytes(raw.replace("\r\n","\n"))).equals("ガパ。"));
        check(PlanStream.read(bytes(raw.replace("\r\n","\r"))).equals("ガパ。"));
        check(PlanStream.read(bytes(delta("フルイ")+complete("**アオイ**　ひかり。"))).equals("アオイ ヒカリ。"));
        check(PlanStream.read(bytes(complete("ガパ。")+"data: [DONE]\n\n")).equals("ガパ。"));
        for(String bad:new String[]{"",delta("ダメ"),delta("ガパ")+"data: [DONE]\n\n",complete("カ\u0007ナ"),
                    complete("ガ\u202eパ"),complete("ガ\u0000パ"),complete("   "),complete("🙂"),complete(""),
                    complete(null),complete("カ").replace("status\":\"completed","status\":\"incomplete"),
                    complete("カ").replace("assistant","user"),complete("カ").replace("output_text","refusal"),
                    complete("カ").replace("message","function_call"),delta(repeat("ア",PocketText.MAX_INPUT+1))+complete(null),
                    repeat("a",PlanStream.MAX_LINE+1)+"\n"+complete("ガ"),repeat(":\n",PlanStream.MAX_BYTES/2)+complete("ガ"),
                    repeat("data: {\"type\":\"ping\"}\n\n",PlanStream.MAX_EVENTS)+complete("ガ")})
            reject(()->PlanStream.read(bytes(bad)));
        for(String type:new String[]{"error","response.failed","response.cancelled","response.incomplete","response.refusal.delta"})
            reject(()->PlanStream.read(bytes(delta("ダメ")+data(new JSONObject().put("type",type))+complete(null))));
        reject(()->PlanStream.read(new ByteArrayInputStream(new byte[]{(byte)0xff,10})));
        reject(()->PlanNet.read(bytes("1234"),3));check(PlanNet.read(bytes("1234"),4).equals("1234"));
        System.out.println("PASS model catalog, bounded SSE, refusal, incomplete, kana, malformed data");
    }
    static final class Local extends HttpsURLConnection{
        final String body,mime;
        final int status;
        boolean closed;
        String trace;
        Runnable onOutput=()->{};
        final ByteArrayOutputStream sent=new ByteArrayOutputStream();
        Local(URL url,int status,String mime,String body){super(url);this.body=body;this.mime=mime;this.status=status;}
        public void connect(){}
        public void disconnect(){closed=true;}
        public boolean usingProxy(){return false;}
        public String getCipherSuite(){return "";}
        public java.security.cert.Certificate[] getLocalCertificates(){return null;}
        public java.security.cert.Certificate[] getServerCertificates(){return null;}
        public OutputStream getOutputStream(){onOutput.run();return sent;}
        public int getResponseCode(){return status;}
        public String getContentType(){return mime==null?"application/octet-stream":mime;}
        @Override public String getHeaderField(String key){
            if("x-request-id".equalsIgnoreCase(key))return trace;
            return "Content-Type".equalsIgnoreCase(key)?mime:null;
        }
        public InputStream getInputStream(){return bytes(body);}
        public InputStream getErrorStream(){return bytes(body);}
    }
    static void admission()throws Exception{
        AtomicInteger opened=new AtomicInteger();
        AtomicBoolean permitted=new AtomicBoolean(false);
        Local h=new Local(new URL(RESPONSES),200,"text/event-stream",complete("テスト"));
        PlanNet guard=new PlanNet(u->{opened.incrementAndGet();return h;});
        guard.permitWhile(permitted::get);
        reject(()->guard.respond("test",new JSONObject()));
        check(opened.get()==0);
        permitted.set(true);h.onOutput=()->permitted.set(false);
        reject(()->guard.respond("test",new JSONObject()));
        check(opened.get()==1&&h.closed&&h.sent.size()==0);
        String limit="subscription_sharing_usage_limit_exceeded";
        for(String shape:new String[]{"detail","empty","empty.object","unrecognized","error.object","code"}){
            String body=shape.equals("detail")?"{\"detail\":\""+limit+"\"}":
                    shape.equals("empty")?"":shape.equals("empty.object")?"{}":
                    shape.equals("unrecognized")?"PRIVATE":
                    shape.equals("code")?"{\"code\":\"subscription_sharing_invalid_user\"}":
                    "{\"error\":{\"code\":\"subscription_sharing_unsupported_capability\",\"param\":\"tools[0].type\",\"message\":\"PRIVATE\"}}";
            int status=shape.equals("error.object")?400:shape.equals("code")?401:403;
            Local response=new Local(new URL(RESPONSES),status,"application/json",body);
            response.trace=status==403?"req_synthetic":"PRIVATE ID!";
            PlanNet job=new PlanNet(u->response);
            try{job.respond("test",new JSONObject());throw new AssertionError();}
            catch(Fault f){
                PlanNet.Diagnostic d=job.diagnostic(f);
                check(shape.equals(d.shape)&&status==d.status);
                check(d.requestId.equals(status==403?"req_synthetic":""));
                check(!job.where().contains("synthetic")&&!message(f).contains("PRIVATE")&&!message(f).contains("req_"));
                if(status==403)check(d.code.isEmpty()&&f.action==Action.RESTRICTED);
                else if(status==401)check(f.action==Action.CHECK_ACCOUNT&&!f.invalidRefresh);
                else check(d.param.equals("tools")&&message(f).contains("Web 検索"));
            }
        }
        check(generationError(403,object("{\"error\":{\"param\":\"private-name\",\"message\":\"PRIVATE\"}}")).param.isEmpty());
        check(generationError(429,object("{\"error\":{\"code\":null,\"type\":\"rate_limit_exceeded\"}}")).action==Action.NONE);
        // An error in a 200 stream is not an HTTP 429. Preserve both pieces of evidence.
        String err=data(new JSONObject().put("type","error").put("code",limit).put("message","PRIVATE"));
        PlanNet net=new PlanNet(u->new Local(u,200,"text/event-stream",err));
        try{net.respond("test",new JSONObject());throw new AssertionError();}
        catch(Fault f){
            check(net.diagnostic(f).status==200&&net.diagnostic(f).code.equals(limit));
            check(f.action==Action.USAGE&&!message(f).contains("PRIVATE"));
        }
        System.out.println("PASS body guard, safe admission metadata, 403 / 401 / limit in SSE");
    }
    static void requests()throws Exception{
        List<Local> log=new ArrayList<>();
        PlanNet net=new PlanNet(u->{
            String url=u.toString();
            check(url.startsWith("https://")&&!url.contains("?")&&u.getPort()==-1);
            boolean ai=url.equals(RESPONSES);
            Local res=new Local(u,200,ai?"text/event-stream;charset=UTF-8":"application/json",ai?complete("コタエ"):url.equals(MODELS)?modelsJson:"{}");
            log.add(res);return res;
        });
        net.token("grant_type=authorization_code",false);net.keys();
        check(net.catalog("dummy").size()==2);
        check(net.respond("dummy",new JSONObject().put("store",false)).equals("コタエ"));
        net.revoke("token=dummy");
        check(log.size()==5);
        int index=0;
        for(String target:new String[]{TOKEN,JWKS,MODELS,RESPONSES,REVOKE}){
            Local r=log.get(index++);
            check(r.getURL().toString().equals(target)&&r.closed&&!r.getUseCaches()&&!r.getInstanceFollowRedirects());
            check(r.getRequestMethod().equals(target.equals(MODELS)||target.equals(JWKS)?"GET":"POST"));
            check(r.getConnectTimeout()>0&&r.getReadTimeout()>0);
            String auth=r.getRequestProperty("Authorization");
            if(target.equals(MODELS)||target.equals(RESPONSES))check("Bearer dummy".equals(auth));else check(auth==null);
        }
        check(log.get(0).sent.toString("UTF-8").equals("grant_type=authorization_code"));
        check(log.get(3).getRequestProperty("Content-Type").startsWith("application/json")&&log.get(3).getRequestProperty("Accept").equals("text/event-stream"));
        reject(()->net.catalog("bad\r\ninput"));net.stop();reject(()->net.catalog("dummy"));check(log.size()==5);
        for(int status:new int[]{200,301,302,307,308,400,401,403,429,500,503}){
            AtomicInteger tries=new AtomicInteger();
            PlanNet bad=new PlanNet(u->{tries.incrementAndGet();return new Local(u,status,"text/html","PRIVATE");});
            try {bad.respond("dummy",new JSONObject());throw new AssertionError();}
            catch(Exception e){check(!message(e).contains("PRIVATE"));}
            check(tries.get()==1);
        }
        System.out.println("PASS official endpoints, no redirects, no automatic POST retry, no diagnostic leaks");
    }
    static void missingHeaders()throws Exception{
        String compact=data(new JSONObject().put("type","response.completed"));
        String empty=data(new JSONObject().put("type","response.completed")
            .put("response",new JSONObject().put("status","completed").put("output",new JSONArray())));
        String onlyDelta=delta("アオイ ")+delta("ヒカリ。");
        for(String mime:new String[]{null,"","   ","text/event-stream","TEXT/EVENT-STREAM; charset=utf-8"})
            for(String end:new String[]{compact,empty,complete(null),complete("アオイ ヒカリ。")}){
                PlanNet n=new PlanNet(u->new Local(u,200,mime,onlyDelta+end));
                check(n.respond("fake",new JSONObject()).equals("アオイ ヒカリ。"));
                check(n.withoutResponseType()==(mime==null||mime.trim().isEmpty()));
            }
        for(String mime:new String[]{"text/plain","application/json","text/html","application/octet-stream",";charset=utf-8"}){
            PlanNet n=new PlanNet(u->new Local(u,200,mime,onlyDelta+compact));
            reject(()->n.respond("fake",new JSONObject()));
        }
        for(String mime:new String[]{null," ","text/html","text/event-stream"}){
            PlanNet n=new PlanNet(u->new Local(u,200,mime,modelsJson));
            reject(()->n.catalog("fake"));reject(()->n.token("x",false));reject(n::keys);
        }
        for(String body:new String[]{"<html>","{}",onlyDelta,compact,empty,onlyDelta+"data: [DONE]\n\n",
            onlyDelta+data(new JSONObject().put("type","response.completed").put("response",new JSONObject().put("status","incomplete").put("output",new JSONArray()))),
            onlyDelta+data(new JSONObject().put("type","response.completed").put("response","fake")),
            onlyDelta+data(new JSONObject().put("type","response.failed"))+compact,
            onlyDelta+data(new JSONObject().put("type","response.completed").put("error","invalid")),
            onlyDelta+data(new JSONObject().put("type","response.completed").put("status","failed")),
            onlyDelta+complete("カ").replace("output_text","refusal")}){
            PlanNet n=new PlanNet(u->new Local(u,200,null,body));
            reject(()->n.respond("fake",new JSONObject()));
        }
        System.out.println("PASS missing raw HTTP type, compact completion, output [], explicit wrong MIME, interrupted SSE");
    }
    static Book.Work work;
    static final Book.Relay capture=new Book.Relay(){
        public boolean available(){return true;}
        public void start(Book.Work item,Book.Completion done){work=item;done.finish("ガパ。");}
    };
    static void context()throws Exception{
        Book book=Book.create(Book.newId(),"TEST",b->{},()->{});
        for(int i=0;i<6;i++)book.submit(book.ticket(true),"PB"+i,true,Book.Mode.RELAY,capture);
        book.submit(book.ticket(false),"PRIVATE",false,Book.Mode.RELAY,capture);
        book.submit(book.ticket(true),"LOCAL",true,Book.Mode.ECHO,null);
        book.submit(book.ticket(true),"MANUAL",true,Book.Mode.MANUAL,null);
        book.resolveManual(book.pendingManual().ticket,"テスト");
        book.submit(book.ticket(true),"ソラ",true,Book.Mode.RELAY,capture);
        JSONObject q=PlanStream.question("demo",work,false);
        check(q.length()==5&&q.getBoolean("stream")&&!q.getBoolean("store"));
        check(q.getJSONArray("input").length()==1&&q.getJSONArray("input").getJSONObject(0).getString("content").equals("ソラ"));
        check(!q.toString().contains(work.id)&&!q.has("previous_response_id")&&!q.has("tools"));
        q=PlanStream.question("demo",work,true);
        JSONArray input=q.getJSONArray("input");check(input.length()==9);
        for(int i=0;i<4;i++){
            check(input.getJSONObject(i*2).getString("content").equals("PB"+(i+2)));
            check(input.getJSONObject(i*2+1).getString("role").equals("assistant"));
        }
        check(!q.toString().contains("PRIVATE")&&!q.toString().contains("LOCAL")&&!q.toString().contains("MANUAL"));
        reject(()->PlanStream.question("https://example.invalid",work,true));
        Book fresh=Book.create(Book.newId(),"TEST",b->{},()->{});
        fresh.submit(fresh.ticket(true),"PB",true,Book.Mode.RELAY,capture);
        check(PlanStream.question("demo",work,true).getJSONArray("input").length()==1);
        System.out.println("PASS opt-in context limited to four successful AI turns for one origin in one conversation");
    }
    static void lifecycle()throws Exception{
        CountDownLatch begun=new CountDownLatch(1),release=new CountDownLatch(1),finished=new CountDownLatch(1);
        AtomicInteger calls=new AtomicInteger(),errors=new AtomicInteger();
        Book book=Book.create(Book.newId(),"TEST",b->{},()->{});
        DirectClient one=new DirectClient((net,w)->{calls.incrementAndGet();begun.countDown();release.await();return "コタエ";},"TEST",1,false,x->errors.incrementAndGet());
        try{
            String id=book.ticket(true);
            book.submit(id,"テスト",true,Book.Mode.RELAY,one);check(begun.await(1,TimeUnit.SECONDS));
            for(int i=0;i<30;i++)check(book.submit(id,"テスト",true,Book.Mode.RELAY,one).state==Book.State.PENDING);
            check(!one.available()&&one.remaining()==0&&calls.get()==1&&book.size()==1);
            release.countDown();
            synchronized(book){if(book.waiting())book.wait(2000);}
            check(book.find(id).answer.equals("コタエ")&&errors.get()==0);
            reject(()->book.submit(book.ticket(true),"イチ",true,Book.Mode.RELAY,one));
            check(book.submit(id,"テスト",true,Book.Mode.RELAY,one).state==Book.State.DONE&&calls.get()==1);
        }finally{release.countDown();one.close();}
        DirectClient fail=new DirectClient((net,w)->{throw new SocketTimeoutException("PRIVATE");},"TEST",5,false,x->{
            if(x.contains("PRIVATE"))throw new AssertionError();errors.incrementAndGet();
        });
        try{
            fail.start(work,s->{if(s==null)finished.countDown();});
            check(finished.await(2,TimeUnit.SECONDS)&&errors.get()==1&&!fail.available());
        }finally{fail.close();}
        CountDownLatch entered=new CountDownLatch(1),ended=new CountDownLatch(1);
        AtomicInteger completed=new AtomicInteger();
        DirectClient cancel=new DirectClient((net,w)->{entered.countDown();new CountDownLatch(1).await();return "オソイ";},"TEST",5,false,x->{});
        cancel.start(work,s->{if(s==null)completed.incrementAndGet();ended.countDown();});
        check(entered.await(1,TimeUnit.SECONDS));cancel.close();
        check(ended.await(2,TimeUnit.SECONDS)&&completed.get()==1&&!cancel.available());
        reject(()->new DirectClient((n,w)->"テスト","TEST",2,false,x->{}));
        System.out.println("PASS single-use budget, duplicate tickets, timeout and cancellation");
    }
    // The same generation code serves phone and K2. Exercise both with synthetic
    // events. Distinct failure messages must never contain server-provided text.
    static void generationCase(boolean usb,int status,String body,String hint,boolean success)throws Exception{
        AtomicInteger attempts=new AtomicInteger(),notices=new AtomicInteger();
        AtomicReference<String> reason=new AtomicReference<>("");
        Book book=Book.create(Book.newId(),"隔離",data->{},()->{});
        for(int i=0;i<4;i++)for(boolean origin:new boolean[]{false,true})
            book.submit(book.ticket(origin),"カナ"+i,origin,Book.Mode.RELAY,(w,c)->c.finish("コタエ"));
        DirectClient client=new DirectClient((net,w)->{
            check(w.history.size()==4);
            for(Book.Turn t:w.history)check(t.usb==usb);
            JSONObject payload=PlanStream.question("fixture",w,true,false);
            check(!payload.has("tools")&&payload.getJSONArray("input").length()==9);
            return net.respond("test",payload);
        },"fixture",5,4,false,m->{reason.set(m);notices.incrementAndGet();},System::nanoTime,
            ()->new PlanNet(u->{attempts.incrementAndGet();return new Local(u,status,null,body);}));
        try{
            String id=book.ticket(usb);
            Book.Turn t=book.submit(id,"カナテスト",usb,Book.Mode.RELAY,client);
            long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
            synchronized(book){
                while(book.waiting()&&System.nanoTime()<until)book.wait(100);
                t=book.find(id);
            }
            check(t.state==(success?Book.State.DONE:Book.State.FAILED));
            check(t.answer.equals(success?"ガパ":""));
            check(notices.get()==(success?0:1)&&client.remaining()==(success?4:0));
            String msg=reason.get();
            check(!msg.contains("PRIVATE")&&!msg.contains(id)&&!msg.contains("カナテスト"));
            if(!success)check(msg.contains("HTTP "+status)&&msg.contains(hint));
            check(book.submit(id,"カナテスト",usb,Book.Mode.RELAY,client)==t);
            check(attempts.get()==1&&book.size()==9);
        }finally{client.close();}
    }
    static void diagnostics()throws Exception{
        for(boolean usb:new boolean[]{true,false}){
            generationCase(usb,200,complete("ガパ"),"",true);
            generationCase(usb,200,delta("トチュウ"),"回答の完了",false);
            generationCase(usb,200,complete("🙂"),"表示可能な本文",false);
            generationCase(usb,200,data(new JSONObject().put("type","response.incomplete")),"未完了",false);
            generationCase(usb,200,data(new JSONObject().put("type","response.failed")),"回答失敗",false);
            generationCase(usb,200,data(new JSONObject().put("type","response.cancelled")),"中止",false);
            generationCase(usb,200,"data: {PRIVATE\n\n","形式",false);
            generationCase(usb,401,"PRIVATE","認証",false);
            generationCase(usb,403,"PRIVATE","許可",false);
            generationCase(usb,404,"{\"error\":{\"code\":\"model_not_found\"}}","モデル",false);
            generationCase(usb,429,"{\"error\":{\"code\":\"rate_limit_exceeded\"}}","短時間",false);
            generationCase(usb,429,"{\"error\":{\"type\":\"insufficient_quota\"}}","不足",false);
            generationCase(usb,429,"{\"error\":{\"type\":\"PRIVATE\"}}","特定",false);
            generationCase(usb,503,"PRIVATE","サービス側",false);
        }
        check(error(503,new JSONObject(),false).getMessage().contains("HTTP 5"));
        check(!error(400,object("{\"error\":{\"type\":\"invalid_grant\"}}"),true).invalidRefresh);
        check(generationError(0,object("{\"code\":\"model_not_found\"}")).getMessage().contains("モデル"));
        check(generationError(429,object("{\"error\":{\"code\":\"subscription_sharing_usage_limit_exceeded\"}}")).getMessage().contains("上限"));
        check(message(new UnknownHostException("PRIVATE")).contains("DNS"));
        check(!message(new SocketException("PRIVATE")).contains("PRIVATE"));
        // A previous HTTP status from a successful refresh is not an inference status.
        PlanNet n=new PlanNet(u->{
            if(u.toString().equals(TOKEN))return new Local(u,200,"application/json","{}");
            throw new UnknownHostException("PRIVATE");
        });
        n.token("dummy",true);check(n.where().contains("HTTP 200"));
        reject(()->n.respond("dummy",new JSONObject()));
        check(!n.where().contains("HTTP")&&n.where().contains("回答への接続"));
        System.out.println("PASS phone and USB: 14 cases each, isolated context, no retry, safe diagnostics");
    }
    public static void main(String[] args)throws Exception{
        attempt();signatures();account();streams();requests();admission();missingHeaders();context();lifecycle();diagnostics();
        System.out.println("PASS "+count+" direct checks, synthetic data, no network");
    }
}
