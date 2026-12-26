package dev.kanalink.pocket;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;
import java.io.*;
import java.net.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.RSAPublicKeySpec;
import java.math.BigInteger;
import java.util.*;

/** OpenAI public local-client flow. Never use application cookies or an API key. */
final class Plan {
    static final String ISSUER="https://auth.openai.com";
    static final String AUTH=ISSUER+"/api/accounts/authorize", TOKEN=ISSUER+"/api/accounts/oauth/token";
    static final String JWKS=ISSUER+"/.well-known/jwks.json", REVOKE=ISSUER+"/api/accounts/oauth/revoke";
    static final String RESOURCE="https://api.openai.com/v1", MODELS=RESOURCE+"/models", RESPONSES=RESOURCE+"/responses";
    static final String USAGE="https://chatgpt.com/settings/usage";
    static final String NEW="dynamic_agent_client", SCOPE="openid profile email offline_access resource.invoke chatgpt.tokens.use.direct";
    static final String CALLBACK="/auth/callback";
    static final SecureRandom RANDOM=new SecureRandom();
    static final class Fault extends IOException {
        final boolean invalidRefresh,expiredCode;
        Fault(String message) { this(message,false); }
        Fault(String message,boolean invalidRefresh){this(message,invalidRefresh,false);}
        Fault(String message,boolean invalidRefresh,boolean expiredCode){super(message);this.invalidRefresh=invalidRefresh;this.expiredCode=expiredCode;}
    }
    static final String INVALID="公式応答の形式または本人確認を検証できませんでした。";
    static void require(boolean ok) throws Fault {
        if(!ok)throw new Fault(INVALID);
    }
    static String message(Exception e) {
        if(e instanceof Fault)return e.getMessage();
        if(e instanceof SocketTimeoutException)return "時間切れです。通信状況を確認してください。";
        if(e instanceof UnknownHostException)return "通信先の名前を解決できませんでした。回線と DNS を確認してください。";
        if(e instanceof ConnectException||e instanceof NoRouteToHostException)return "通信先へ接続できませんでした。回線を確認してください。";
        if(e instanceof java.nio.charset.CharacterCodingException)return "受信データの文字コードを読み取れませんでした。";
        if(e instanceof org.json.JSONException)return "受信データの形式を読み取れませんでした。";
        if(e instanceof EOFException||e instanceof SocketException)return "通信が途中で切れました。完了を確認できません。";
        if(e instanceof javax.net.ssl.SSLException)return "安全な通信を確認できません。端末の日時と回線を確認してください。";
        if(e instanceof java.security.GeneralSecurityException)return "端末の保護機能または署名を確認できませんでした。";
        return "接続またはデータの確認に失敗しました。ネットワークと時刻を確認してください。";
    }
    static Fault error(int status,JSONObject body,boolean refreshing) {
        return error(status,body,refreshing,false);
    }
    static Fault generationError(int status,JSONObject body){
        return error(status,body,false,true);
    }
    private static Fault error(int status,JSONObject body,boolean refreshing,boolean inference) {
        JSONObject nested=body.optJSONObject("error");
        String code=nested==null?body.optString("error",""):nested.optString("code","");
        if(code.isEmpty()||(inference&&code.equals("null")))code=body.optString("code","");
        // Only inference interprets error.type. Token handling must still require error.code.
        if(inference){
            if(nested!=null&&(code.isEmpty()||code.equals("null")))code=nested.optString("type","");
            switch(code){
                case "model_not_found":return new Fault("選んだモデルが見つからないか、利用できません。モデル一覧を確認してください。");
                case "context_length_exceeded":return new Fault("質問と履歴がモデルの入力上限を超えました。履歴の設定を確認してください。");
                case "insufficient_quota":return new Fault("利用可能な枠が不足しています。利用状況を確認してください。");
                case "rate_limit_exceeded":return new Fault("短時間の利用制限です。時間をおいてください。");
                case "server_error":return new Fault("サービス側で処理に失敗しました。自動再送はありません。");
            }
        }
        if(refreshing && Arrays.asList("invalid_grant","invalid_refresh_token","token_expired","refresh_token_expired",
                "refresh_token_invalidated","refresh_token_reused").contains(code))
            return new Fault("ログインの更新期限が切れました。もう一度ログインしてください。",true);
        switch(code) {
            case "subscription_sharing_user_not_eligible":return new Fault("このプランまたはワークスペースでは利用できません。");
            case "subscription_sharing_route_not_supported":return new Fault("この通信先はプランの対象外です。送信を停止しました。");
            case "invalid_client":return new Fault("アプリの登録を確認できませんでした。");
            case "access_denied": return new Fault("ログインが取り消されたか、アクセスが許可されませんでした。");
            case "subscription_sharing_usage_limit_exceeded":return new Fault("プランまたはアプリの上限です。ChatGPT の利用状況を確認してください。");
            case "subscription_sharing_usage_unavailable":case "subscription_sharing_user_unavailable":
                return new Fault("プランの利用状況を確認できません。時間をおいてください。");
            case "subscription_sharing_unsupported_capability":return new Fault("このモデルや機能はプランで利用できません。別のモデルを選択してください。");
            case "chatpass_v2_scope_not_authorized":case "chatpass_v2_invalid_authorization_context":
                return new Fault("このアカウントでプラン利用が許可されていません。");
            case "invalid_grant":return new Fault("ログインの有効時間を過ぎました。再度ログインしてください。",false,true);
            case "subscription_sharing_invalid_user":case "invalid_token":return new Fault("利用者を確認できません。接続設定から再認証してください。");
            default:
                if(inference){
                    if(status==429)return new Fault("利用制限の種類を特定できません。ChatGPT の利用状況を確認してください。");
                    if(status==401)return new Fault("認証が受け付けられませんでした。ログイン状態を確認してください。");
                    if(status==403)return new Fault("この操作が許可されませんでした。プランとモデルの利用許可を確認してください。");
                    if(status>=500&&status<=599)return new Fault("サービス側でエラーが発生しました。自動再送はありません。");
                    return new Fault("回答が完了しませんでした。自動再送はありません。");
                }
                if(status==429)return new Fault("利用制限中です。ChatGPT の利用状況を確認してください。");
                if(status==401||status==403)return new Fault("ログインまたはプランの利用許可を確認してください。");
                return new Fault(status==0?"回答が完了しませんでした。自動再送はありません。":
                        "公式サービスに接続できませんでした（HTTP "+status+"）。自動再送はありません。");
        }
    }
    static String decode(byte[] b) throws IOException {
        return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(b)).toString();
    }
    static JSONObject object(String s) throws Exception {
        // Android's parser is recursive. Bound depth before calling it.
        int depth=0;boolean in=false,escaped=false;
        for(int i=0;i<s.length();i++) {
            char c=s.charAt(i);
            if(in){if(escaped)escaped=false;else if(c=='\\')escaped=true;else if(c=='"')in=false;continue;}
            if(c=='"')in=true;
            else if(c=='['||c=='{')require(++depth<=48);
            else if(c==']'||c=='}')require(--depth>=0);
            else if(c=='/'||c=='\''||c=='#')require(false);
        }
        require(depth==0&&!in);
        JSONTokener t=new JSONTokener(s);
        Object o=t.nextValue();
        require(o instanceof JSONObject&&t.nextClean()==0);
        return (JSONObject)o;
    }
    static String string(JSONObject o,String name,int max)throws Exception{
        Object v=o.opt(name);
        require(v instanceof String&&!((String)v).isEmpty()&&((String)v).length()<=max);
        return (String)v;
    }
    static String token(JSONObject o,String name)throws Exception{
        String v=string(o,name,32768);
        require(v.matches("[!-~]+")); return v;
    }
    static long number(JSONObject o,String k)throws Exception{
        Object n=o.opt(k);require(n instanceof Long||n instanceof Integer);
        return ((Number)n).longValue();
    }
    static String b64(byte[] b){return Base64.getUrlEncoder().withoutPadding().encodeToString(b);}
    static byte[] un64(String s)throws Exception{
        require(s.matches("[a-zA-Z0-9_-]+"));return Base64.getUrlDecoder().decode(s);
    }
    static String random(){byte[] bytes=new byte[32];RANDOM.nextBytes(bytes);return b64(bytes);}
    static String form(String... args)throws Exception{
        StringBuilder b=new StringBuilder();
        for(int i=0;i<args.length;i+=2){
            if(b.length()>0)b.append('&');
            b.append(args[i]).append('=').append(URLEncoder.encode(args[i+1],"UTF-8"));
        }
        return b.toString();
    }
    static boolean client(String id) {return id!=null&&id.matches("[A-Za-z0-9._~-]{3,256}")&&!NEW.equals(id);}
    static final class Attempt {
        final String state=random(), nonce=random(),verifier=random(),callback,authorized,host;
        Attempt(String host,String authorized,int port) throws Exception {
            require(host.matches("urn:uuid:[a-f0-9-]{36}")&&port>=1024&&port<65536);
            require(authorized.isEmpty()||client(authorized));
            this.host=host;this.authorized=authorized;this.callback="http://127.0.0.1:"+port+CALLBACK;
        }
        String url()throws Exception{
            String challenge=b64(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
            return AUTH+"?"+form("client_id",authorized.isEmpty()?NEW:authorized,"ext_agent_host_id",host,
                "response_type","code","scope",SCOPE,"resource",RESOURCE,"redirect_uri",callback,
                "state",state,"nonce",nonce,"code_challenge_method","S256","code_challenge",challenge)
                +(authorized.isEmpty()?"&"+form("agent_name_hint","ポケかな 接続"): "");
        }
        Grant accept(String target)throws Exception {
            require(target.startsWith(CALLBACK+"?")&&target.length()<=8192&&target.indexOf('#')<0);
            Map<String,String> fields=new HashMap<>();
            for(String arg:target.substring(CALLBACK.length()+1).split("&",-1)){
                int eq=arg.indexOf('=');
                require(eq>0&&fields.size()<20);
                String key=URLDecoder.decode(arg.substring(0,eq),"UTF-8");
                require(!fields.containsKey(key));
                fields.put(key,URLDecoder.decode(arg.substring(eq+1),"UTF-8"));
            }
            String value=fields.get("state");
            require(value!=null&&MessageDigest.isEqual(state.getBytes(StandardCharsets.UTF_8),value.getBytes(StandardCharsets.UTF_8)));
            if(fields.containsKey("error"))return new Grant("","",true);
            String id=fields.containsKey("client_id")?fields.get("client_id"):authorized;
            require(client(id)&&(authorized.isEmpty()||authorized.equals(id)));
            String code=fields.get("code");require(code!=null&&code.matches("[!-~]{1,4096}"));
            return new Grant(id,form("grant_type","authorization_code","client_id",id,"code",code,
                    "code_verifier",verifier,"redirect_uri",callback,"resource",RESOURCE),false);
        }
    }
    static final class Grant {
        final String id,form;
        final boolean denied;
        Grant(String id,String form,boolean denied){this.id=id;this.form=form;this.denied=denied;}
    }

    /** Verify only the documented ID-token algorithm against the provider's TLS-delivered keys. */
    static JSONObject identity(String jwt,JSONObject jwks,String id,String expectedNonce,String subject,long now) throws Exception {
        String[] parts=jwt.split("\\.",-1);require(parts.length==3);
        JSONObject header=object(decode(un64(parts[0])));
        require("RS256".equals(header.opt("alg"))&&!header.has("crit")&&!header.has("jku")&&!header.has("jwk")&&!header.has("x5u"));
        String kid=string(header,"kid",256);
        JSONArray keys=jwks.getJSONArray("keys");require(keys.length()<=100);
        JSONObject key=null;
        for(int i=0;i<keys.length();i++){
            JSONObject candidate=keys.getJSONObject(i);
            if(kid.equals(candidate.opt("kid"))){require(key==null);key=candidate;}
        }
        require(key!=null&&"RSA".equals(key.opt("kty"))&&"sig".equals(key.optString("use","sig"))
                &&"RS256".equals(key.optString("alg","RS256")));
        BigInteger modulus=new BigInteger(1,un64(string(key,"n",1536)));
        BigInteger exponent=new BigInteger(1,un64(string(key,"e",12)));
        require(modulus.bitLength()>=2048&&modulus.bitLength()<=8192&&exponent.bitLength()<=32);
        Signature sig=Signature.getInstance("SHA256withRSA");
        sig.initVerify(KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(modulus,exponent)));
        sig.update((parts[0]+"."+parts[1]).getBytes(StandardCharsets.US_ASCII));
        require(sig.verify(un64(parts[2])));
        JSONObject claims=object(decode(un64(parts[1])));
        Object aud=claims.opt("aud");
        boolean found=id.equals(aud);
        if(aud instanceof JSONArray) {
            JSONArray a=(JSONArray)aud;
            for(int i=0;i<a.length();i++)if(id.equals(a.opt(i)))found=true;
            if(a.length()>1)require(id.equals(claims.opt("azp")));
        }
        require(client(id)&&found&&(!claims.has("azp")||id.equals(claims.opt("azp"))));
        require(ISSUER.equals(claims.opt("iss"))&&number(claims,"exp")>now&&number(claims,"iat")<=now+90);
        if(claims.has("nbf"))require(number(claims,"nbf")<=now+90);
        if(expectedNonce!=null)require(expectedNonce.equals(claims.opt("nonce")));
        String sub=string(claims,"sub",512);require(subject.isEmpty()||subject.equals(sub));
        return claims;
    }
    static void permissions(String scopes)throws Fault{
        Set<String> values=new HashSet<>(Arrays.asList(scopes.split(" +")));
        if(!values.contains("chatgpt.tokens.use.direct")||!values.contains("resource.invoke"))
            throw new Fault("ChatGPT プランの利用許可がありません。対象プランと承認内容を確認してください。");
    }
    static final class Model {
        final String slug,label;
        Model(String slug,String label){this.slug=slug;this.label=label;}
        @Override public String toString(){return label;}
    }
    static List<Model> models(JSONObject list)throws Exception{
        JSONArray models=list.optJSONArray("models");
        if(models==null)throw new Fault("プラン用のモデル一覧を確認できません。プランの許可をご確認ください。");
        List<Model> out=new ArrayList<>();Set<String> ids=new HashSet<>();
        for(int i=0;i<models.length();i++){
            JSONObject v=models.getJSONObject(i);
            if(!"list".equals(v.opt("visibility")))continue;
            String slug=string(v,"slug",128), name=string(v,"display_name",120);
            require(slug.matches("[A-Za-z0-9._:-]+")&&!name.matches("(?s).*[\\p{Cc}\\p{Cf}].*"));
            if(ids.add(slug))out.add(new Model(slug,name));
        }
        if(out.isEmpty())throw new Fault("選べるモデルがありません。プランとワークスペースを確認してください。");
        return Collections.unmodifiableList(out);
    }
    private Plan(){}
}
