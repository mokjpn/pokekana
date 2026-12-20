package dev.kanalink.pocket;

import org.json.JSONObject;
import java.util.*;
import static dev.kanalink.pocket.Plan.*;

/** One user and one workspace per app install. Only a verified identity may replace a session. */
final class PlanAccount {
    interface Store {
        String read()throws Exception;
        void write(String text)throws Exception;
    }
    private final Store store;
    private JSONObject session;
    PlanAccount(Store store){this.store=store;}
    synchronized void load()throws Exception{
        if(session!=null)return;
        String data=store.read();
        JSONObject loaded=data==null?new JSONObject():object(data);
        if(loaded.has("client"))require(Plan.client(string(loaded,"client",256)));
        if(loaded.has("refresh")){
            require(loaded.has("client"));
            token(loaded,"access");token(loaded,"refresh");token(loaded,"nonce");token(loaded,"id_token");
            string(loaded,"sub",512);number(loaded,"until");permissions(string(loaded,"scope",2048));
        }
        session=loaded;
    }
    synchronized String client(){return session.optString("client","");}
    synchronized boolean logged(){return session!=null&&session.has("refresh");}
    synchronized String name(){return logged()?session.optString("account","登録済みアカウント"):"";}
    private void save(JSONObject next)throws Exception{
        store.write(next.toString());session=next;
    }
    private void forgetTokens()throws Exception{
        JSONObject signedOut=new JSONObject();
        if(!client().isEmpty()){
            signedOut.put("client",client());
            if(session.has("sub"))signedOut.put("sub",string(session,"sub",512));
        }
        session=signedOut;store.write(signedOut.toString());
    }
    static long now(){return System.currentTimeMillis()/1000;}
    private void verify(PlanNet net,String id,String nonce,JSONObject got,boolean refresh)throws Exception{
        require(session!=null&&Plan.client(id)&&(client().isEmpty()||client().equals(id)));
        require("Bearer".equalsIgnoreCase(string(got,"token_type",20)));
        String scopes=refresh&&!got.has("scope")?string(session,"scope",2048):string(got,"scope",2048);
        permissions(scopes);
        String access=token(got,"access_token"),rotating=token(got,"refresh_token");
        long remaining=number(got,"expires_in");require(remaining>0&&remaining<=86400);
        long expires=now()+remaining;
        String sub=session.optString("sub",""),label=session.optString("account","登録済みアカウント");
        String identityToken;
        if(refresh&&!got.has("id_token")){
            identityToken=token(session,"id_token");
        }else{
            identityToken=token(got,"id_token");
            JSONObject verified=identity(identityToken,net.keys(),id,refresh?null:nonce,sub,now());
            if(refresh&&verified.has("nonce"))require(nonce.equals(verified.opt("nonce")));
            sub=string(verified,"sub",512);
            String email=verified.optString("email","");
            if(email.length()<=128&&email.matches("[^@\\p{Cc}\\p{Cf}\\s]+@[^@\\p{Cc}\\p{Cf}\\s]+")){
                label=email.substring(0,1)+"…"+email.substring(email.indexOf('@'));
            }
        }
        require(!sub.isEmpty()&&!net.stopped());
        JSONObject next=new JSONObject().put("client",id).put("sub",sub).put("account",label)
            .put("access",access).put("until",expires).put("refresh",rotating)
            .put("scope",scopes).put("nonce",nonce).put("id_token",identityToken);
        save(next);
    }
    synchronized void authorize(PlanNet net,Attempt attempt,Grant grant)throws Exception{
        if(grant.denied)throw new Fault("ログインは取り消されたか、許可されませんでした。従来の設定を保持しました。");
        require(attempt.authorized.equals(client())&&!net.stopped());
        try {
            JSONObject got=net.token(grant.form,false);
            verify(net,grant.id,attempt.nonce,got,false);
        }catch(Fault failed){
            // Keep a server-issued registration only for a same-attempt, expired grant.
            if(client().isEmpty()&&Plan.client(grant.id)&&failed.expiredCode)
                save(new JSONObject().put("client",grant.id));
            throw failed;
        }
    }
    synchronized String bearer(PlanNet net)throws Exception{
        if(!logged())throw new Fault("ChatGPT でログインしてください。");
        if(number(session,"until")<=now()+100){
            try{
                String request=form("grant_type","refresh_token","client_id",client(),
                        "refresh_token",token(session,"refresh"),"resource",RESOURCE);
                JSONObject response=net.token(request,true);
                verify(net,client(),token(session,"nonce"),response,true);
            }catch(Fault e){
                if(e.invalidRefresh)forgetTokens();
                throw e;
            }
        }
        permissions(string(session,"scope",2048));
        return token(session,"access");
    }
    synchronized boolean logout(PlanNet net)throws Exception{
        if(!logged())return true;
        boolean confirmed=false;
        String request=form("token",token(session,"refresh"),"token_type_hint","refresh_token","client_id",client());
        try{
            for(int i=0;i<2;i++){
                try{net.revoke(request);confirmed=true;break;}
                catch(Fault f){if(!f.getMessage().contains("HTTP 5"))break;}
                catch(Exception ignored){}
                if(net.stopped())break;
                if(i==0)Thread.sleep(900);
            }
        }finally{forgetTokens();}
        return confirmed;
    }
}
