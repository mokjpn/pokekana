package dev.kanalink.pocket;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.IOException;
import java.util.*;
import static dev.kanalink.pocket.Plan.*;

/** Only a validated identity can select a different workspace. Slots are never recycled.
 * Credentials and the selected slot share one authenticated atomic file. */
final class PlanAccount {
    static final int MAX_RECORDS=8;
    interface Store {
        String read()throws Exception;
        void write(String text)throws Exception;
    }
    /** Immutable, secret-free view for the main thread, including during a refresh. */
    static final class View {
        final int slot;
        final long generation;
        final boolean registered,logged,allowed,expired;
        final List<String> labels;
        final List<Boolean> sessions;
        View(List<JSONObject> rows,int slot,long generation){
            this.slot=slot;this.generation=generation;
            JSONObject active=rows.get(slot);
            registered=active.has("client");logged=active.has("id_token");
            allowed=logged&&active.has("access")&&permitted(active.optString("scope",""));
            expired=active.optBoolean("expired",false);
            List<String> names=new ArrayList<>();List<Boolean> signed=new ArrayList<>();
            for(int i=0;i<rows.size();i++){
                JSONObject item=rows.get(i);
                names.add("登録 "+(i+1)+" ・ "+item.optString("account",item.has("sub")?"ログアウト中":"未接続"));
                signed.add(item.has("id_token"));
            }
            labels=Collections.unmodifiableList(names);sessions=Collections.unmodifiableList(signed);
        }
        String label(){return labels.get(slot);}
    }
    private final Store store;
    private List<JSONObject> records;
    private volatile View snapshot;
    PlanAccount(Store store){this.store=store;}
    View view(){return snapshot;}
    private JSONObject active(){return records.get(snapshot.slot);}
    synchronized void load()throws Exception{
        if(records!=null)return;
        String data=store.read();
        JSONObject root=data==null?new JSONObject():object(data);
        List<JSONObject> rows=new ArrayList<>();int slot=0;
        if(root.has("format")||root.has("records")||root.has("selected")){
            require(number(root,"format")==2);
            JSONArray array=root.getJSONArray("records");
            long selected=number(root,"selected");
            require(array.length()>0&&array.length()<=MAX_RECORDS&&selected>=0&&selected<array.length());
            slot=(int)selected;
            for(int i=0;i<array.length();i++)rows.add(array.getJSONObject(i));
        }else rows.add(root); // rc4 and older: slot 0 keeps shelf.db and prefs.
        Set<String> seen=new HashSet<>();
        for(JSONObject row:rows){
            if(row.length()==0){require(rows.size()==1);continue;}
            String id=string(row,"client",256);
            require(Plan.client(id)&&seen.add(id));
            if(row.has("sub"))string(row,"sub",512);
            if(row.has("id_token")){
                require(row.has("sub"));token(row,"nonce");token(row,"id_token");
                require(row.opt("scope") instanceof String&&row.getString("scope").length()<=2048);
                if(row.has("refresh"))token(row,"refresh");
                if(row.has("access")){
                    token(row,"access");token(row,"refresh");number(row,"until");permissions(row.getString("scope"));
                }else require(!permitted(row.getString("scope")));
            }else require(!row.has("access")&&!row.has("refresh")&&!row.has("nonce"));
        }
        records=rows;snapshot=new View(rows,slot,1);
    }
    synchronized String client(){return active().optString("client","");}
    boolean logged(){return snapshot!=null&&snapshot.logged;}
    synchronized String name(){return logged()?active().optString("account","登録済みアカウント"):"";}
    private JSONObject candidate(int slot)throws Exception{
        require(records!=null&&slot>=0&&slot<=records.size()&&slot<MAX_RECORDS);
        if(slot==records.size()){require(snapshot.registered);return new JSONObject();}
        return records.get(slot);
    }
    synchronized String clientAt(int slot)throws Exception{return candidate(slot).optString("client","");}
    synchronized String hintAt(int slot)throws Exception{return candidate(slot).optString("id_token","");}
    private void replace(int slot,JSONObject row,boolean select,boolean rotate)throws Exception{
        List<JSONObject> rows=new ArrayList<>(records);
        if(slot==rows.size())rows.add(row);else rows.set(slot,row);
        int selected=select?slot:snapshot.slot;
        String data=new JSONObject().put("format",2).put("selected",selected)
            .put("records",new JSONArray(rows)).toString();
        store.write(data);
        records=rows;snapshot=new View(rows,selected,snapshot.generation+(rotate?0:1));
    }
    private void forgetTokens(int slot,boolean expired)throws Exception{
        JSONObject old=records.get(slot);
        JSONObject signedOut=new JSONObject().put("client",string(old,"client",256));
        if(old.has("sub"))signedOut.put("sub",string(old,"sub",512));
        if(expired)signedOut.put("expired",true);
        try{replace(slot,signedOut,false,false);}
        catch(Exception e){
            // Never continue using revoked credentials, even if the device is full.
            records.set(slot,signedOut);snapshot=new View(records,snapshot.slot,snapshot.generation+1);
            throw new Fault("端末の認証記録の消去を確認できません。ChatGPT の設定で連携を解除してください。",Action.LOGIN);
        }
    }
    static long now(){return System.currentTimeMillis()/1000;}
    private void verify(PlanNet net,int slot,String id,String nonce,JSONObject got,boolean refresh)throws Exception{
        JSONObject old=candidate(slot);
        require(Plan.client(id)&&(!old.has("client")||old.getString("client").equals(id)));
        require(!got.has("scope")||got.opt("scope") instanceof String&&got.getString("scope").length()<=2048);
        String scopes=refresh&&!got.has("scope")?old.getString("scope"):got.optString("scope","");
        boolean granted=permitted(scopes);
        String sub=old.optString("sub",""),label=old.optString("account","登録済みアカウント");
        String identityToken;
        if(refresh&&!got.has("id_token")){
            identityToken=token(old,"id_token");
        }else{
            identityToken=token(got,"id_token");
            JSONObject verified=identity(identityToken,net.keys(),id,refresh?null:nonce,sub,now());
            if(refresh&&verified.has("nonce"))require(nonce.equals(verified.opt("nonce")));
            sub=string(verified,"sub",512);
            String email=verified.optString("email","");
            if(email.length()<=128&&email.matches("[^@\\p{Cc}\\p{Cf}\\s]+@[^@\\p{Cc}\\p{Cf}\\s]+")){
                label=email.substring(0,email.offsetByCodePoints(0,1))+"…"+email.substring(email.indexOf('@'));
            }
        }
        require(!sub.isEmpty());
        JSONObject next=new JSONObject().put("client",id).put("sub",sub).put("account",label)
            .put("scope",scopes).put("nonce",nonce).put("id_token",identityToken);
        // Identity-only sign-in never supplies a usable bearer. Keep a renewable
        // token, when issued, solely so the selected session can be revoked.
        if(granted||got.has("refresh_token"))next.put("refresh",token(got,"refresh_token"));
        if(granted){
            require("Bearer".equalsIgnoreCase(string(got,"token_type",20)));
            long remaining=number(got,"expires_in");require(remaining>0&&remaining<=86400);
            next.put("access",token(got,"access_token")).put("until",now()+remaining);
        }
        require(!net.stopped());
        replace(slot,next,true,refresh&&granted);
    }
    synchronized void authorize(PlanNet net,Attempt attempt,Grant grant)throws Exception{
        authorize(net,attempt,grant,snapshot.slot);
    }
    synchronized void authorize(PlanNet net,Attempt attempt,Grant grant,int slot)throws Exception{
        if(grant.denied)throw new Fault("ログインまたは利用許可を取り消しました。元の登録を保持しました。");
        require(attempt.authorized.equals(clientAt(slot))&&!net.stopped()&&Plan.client(grant.id));
        require(attempt.authorized.isEmpty()||attempt.authorized.equals(grant.id));
        for(int i=0;i<records.size();i++)if(i!=slot&&grant.id.equals(clientAt(i)))
            throw new Fault("この登録は保存済みです。登録 "+(i+1)+" を選んでください。");
        JSONObject got;
        try{got=net.token(grant.form,false);}
        catch(Fault failed){
            // Retain an issued ID after an expired code, never select an unverified extra slot.
            if(attempt.authorized.isEmpty()&&failed.expiredCode&&!net.stopped())
                replace(slot,new JSONObject().put("client",grant.id),false,false);
            throw failed;
        }
        verify(net,slot,grant.id,attempt.nonce,got,false);
    }
    synchronized String bearer(PlanNet net)throws Exception{return bearer(net,snapshot.generation);}
    synchronized String bearer(PlanNet net,long generation)throws Exception{
        if(!logged()||generation!=snapshot.generation)throw new Fault("選択中の登録でログインしてください。",Action.LOGIN);
        if(!snapshot.allowed)throw new Fault(NO_PERMISSION,Action.CONSENT);
        if(number(active(),"until")<=now()+100){
            try{
                String request=form("grant_type","refresh_token","client_id",client(),
                        "refresh_token",token(active(),"refresh"),"resource",RESOURCE);
                JSONObject response=net.token(request,true);
                verify(net,snapshot.slot,client(),token(active(),"nonce"),response,true);
            }catch(Fault e){
                if(e.invalidRefresh)forgetTokens(snapshot.slot,true);
                throw e;
            }
        }
        permissions(active().getString("scope"));
        return token(active(),"access");
    }
    synchronized boolean logout(PlanNet net)throws Exception{return logout(net,snapshot.slot);}
    synchronized boolean logout(PlanNet net,int slot)throws Exception{
        JSONObject item=candidate(slot);
        if(!item.has("id_token"))return true;
        boolean confirmed=false;
        try{
            if(!item.has("refresh"))return true;
            String request=form("token",token(item,"refresh"),"token_type_hint","refresh_token","client_id",clientAt(slot));
            for(int i=0;i<2&&!net.stopped();i++){
                try{net.revoke(request);confirmed=true;break;}
                catch(Fault f){if(net.httpStatus()<500||net.httpStatus()>599)break;}
                catch(IOException transientFailure){}
                if(i==0&&!net.stopped())Thread.sleep(900);
            }
        }finally{forgetTokens(slot,false);}
        return confirmed;
    }
}
