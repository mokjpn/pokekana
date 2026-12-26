package dev.kanalink.pocket;

import android.app.*;
import android.view.View;
import android.widget.*;
import dev.kanalink.pocket.core.Book;
import static dev.kanalink.pocket.Kit.*;
import static dev.kanalink.pocket.PlanHub.Task;

/** Local acceptance, sign-in, plan permission and USB arming are distinct decisions. */
final class PlanPanel {
    private final MainActivity a;
    private final PlanHub hub;
    private final Kit k;
    private AlertDialog dialog;
    PlanPanel(MainActivity a,PlanHub h){this.a=a;hub=h;k=a.kit;}
    void close(){if(dialog!=null)dialog.dismiss();dialog=null;}
    private Button primary(String tag,String label,Runnable action){
        Button b=k.button(tag,label,GREEN,WHITE,action);
        b.setFilterTouchesWhenObscured(true);return b;
    }
    private Button login(String tag,int slot){
        Button b=k.button(tag,"Continue with ChatGPT",0xff000000,WHITE,()->hub.start(Task.LOGIN,slot));
        b.setFilterTouchesWhenObscured(true);return b;
    }
    void show(){
        close();
        if(!hub.busy&&hub.welcome()){
            dialog=new AlertDialog.Builder(a).setTitle("ChatGPT プランで接続しました")
                .setMessage("質問にはプランの利用枠やクレジットを使います。利用状況と上限は ChatGPT の設定で管理できます。まだ質問は送っていません。")
                .setCancelable(false).setPositiveButton("確認しました",(d,w)->{hub.welcomeSeen();show();}).show();
            return;
        }
        LinearLayout col=k.column();
        AlertDialog.Builder builder=new AlertDialog.Builder(a).setTitle("AI 接続")
                .setView(k.scroll(col)).setNegativeButton("閉じる",null);
        if(!hub.status.isEmpty()){
            if(hub.action==Plan.Action.NONE)k.block(col,k.text(hub.status,14,hub.busy?SECONDARY:DANGER,true),4);
            else {
                k.block(col,k.text(hub.action.summary,14,DANGER,true),4);
                k.fold(col,"plan-explain","理由を確認",k.note(hub.status));
            }
        }
        if(hub.busy){
            if(!hub.signingOut())builder.setPositiveButton("中断",(d,w)->hub.cancel());
        }else{
            PlanAccount.View v=hub.account.view();
            if(v.registered)k.block(col,k.text(v.label(),14,INK,true),4);
            boolean limited=hub.action.usage();
            if(limited)k.block(col,primary("plan-usage","ChatGPT の利用状況を管理 ↗",()->a.openBrowser(Plan.USAGE)),8);
            if(!v.logged){
                if(v.expired&&hub.status.isEmpty())k.block(col,k.text("ログインが失効しました。再度ログインしてください。",14,DANGER,true),5);
                k.block(col,k.text("ご自身の ChatGPT プランを使用します。対象プランの利用枠やクレジットが必要です。ポケかなは無料です。",15,INK,false),8);
                k.block(col,login("continue-chatgpt",v.slot),10);
                k.block(col,k.note("ブラウザーで許可したら、この画面に戻ります。ChatGPT の過去の会話は読みません。"),7);
            }else if(!v.allowed||hub.action==Plan.Action.CONSENT){
                k.block(col,k.text(v.allowed?"この要求にはプラン利用の許可が必要です。":Plan.NO_PERMISSION,14,INK,false),9);
                k.block(col,primary("plan-consent","プランの利用を許可する",()->hub.start(Task.CONSENT)),10);
            }else if(hub.action==Plan.Action.LOGIN){
                k.block(col,login("continue-chatgpt",v.slot),10);
            }else if(hub.choices.isEmpty()){
                k.block(col,k.note("OpenAI に利用できるモデルを問い合わせます。質問は送りません。"),9);
                k.block(col,k.button("list-models","モデル一覧を取得",limited?PAPER:GREEN,limited?GREEN:WHITE,
                        ()->hub.start(Task.MODELS)),10);
            }else options(col);
            if(v.registered)accounts(col,v,limited);
            else k.block(col,k.secondary("plan-notice","データの扱い",()->PrivacyNotice.show(a)),7);
        }
        dialog=builder.show();
    }
    private void options(LinearLayout col){
        String preferred=a.prefs.getString("plan-model","");
        int chosen=0;
        for(int i=0;i<hub.choices.size();i++)if(hub.choices.get(i).slug.equals(preferred))chosen=i;
        k.block(col,k.note("モデル"),8);
        Spinner model=k.spinner("plan-model",hub.choices.toArray(),chosen);k.block(col,model,0);
        LinearLayout row=k.row();
        k.cell(row,k.text("送信上限",14,INK,true),1,0);
        Spinner limit=k.spinner("plan-count",new String[]{"1 回","5 回","10 回","30 回","50 回","100 回"},0);
        k.cell(row,limit,1,5);k.block(col,row,0);
        int left=Book.LIMIT-a.book.size();
        if(left<100)k.block(col,k.note("この会話に保存できるのはあと "+left+" 件です。"),1);
        CheckBox history=check("plan-history","同じ会話・入力元の AI 履歴も送る");
        k.block(col,history,1);
        Spinner depth=k.spinner("plan-depth",new String[]{"直近 4 往復まで","直近 10 往復まで","直近 25 往復まで","直近 50 往復まで","直近 100 往復まで"},0);
        k.block(col,depth,0);depth.setVisibility(View.GONE);
        TextView historyNote=k.note("USB の履歴は機種間で共通です。長いときは古い往復から省きます。利用量が増えます。");
        k.block(col,historyNote,1);historyNote.setVisibility(View.GONE);
        history.setOnCheckedChangeListener((v,on)->{
            depth.setVisibility(on?View.VISIBLE:View.GONE);historyNote.setVisibility(on?View.VISIBLE:View.GONE);
        });
        CheckBox web=check("plan-web","必要なときに Web 検索");
        k.block(col,web,0);
        TextView webNote=k.note("検索語が検索提供元に渡る場合があります。出典はスマホで確認できます。追加の時間や利用枠がかかる場合があります。");
        k.block(col,webNote,1);webNote.setVisibility(View.GONE);
        web.setOnCheckedChangeListener((v,on)->webNote.setVisibility(on?View.VISIBLE:View.GONE));
        k.block(col,k.text("質問を OpenAI に送り、ChatGPT プランの利用枠やクレジットを使います。15 分間質問がないと停止します。",14,INK,false),6);
        Button enable=primary("plan-activate","自動対話を有効にする",()->{
            Plan.Model m=(Plan.Model)model.getSelectedItem();
            int budget=new int[]{1,5,10,30,50,100}[limit.getSelectedItemPosition()];
            int turns=history.isChecked()?new int[]{4,10,25,50,100}[depth.getSelectedItemPosition()]:0;
            a.enablePlan(m,budget,turns,web.isChecked());
        });
        enable.setEnabled(left>0);k.block(col,enable,10);
    }
    private CheckBox check(String tag,String label){
        CheckBox b=new CheckBox(a);b.setTag(tag);b.setTextSize(14);b.setText(label);
        b.setFilterTouchesWhenObscured(true);return b;
    }
    private void accounts(LinearLayout col,PlanAccount.View v,boolean limited){
        if(!limited)k.block(col,k.button("plan-usage","利用状況を管理 ↗",PAPER,GREEN,()->a.openBrowser(Plan.USAGE)),5);
        LinearLayout manage=k.column();
        k.block(manage,k.note("本人専用です。別のワークスペースの会話は登録ごとに分かれます。切替時はブラウザーで本人確認します。"),4);
        for(int i=0;i<v.labels.size();i++){
            final int slot=i;
            boolean active=slot==v.slot;
            k.block(manage,k.text((active?"選択中　":"")+v.labels.get(i),14,INK,true),8);
            if(!active||v.logged&&hub.action!=Plan.Action.LOGIN)
                k.block(manage,k.secondary(active?"reauth":"switch-"+slot,active?"再認証":"この登録に切替",()->hub.start(Task.LOGIN,slot)),3);
            if(v.sessions.get(i))k.block(manage,k.button(active?"logout":"logout-"+slot,"ログアウト",PAPER,DANGER,()->logout(v,slot)),2);
        }
        if(v.labels.size()<PlanAccount.MAX_RECORDS){
            k.block(manage,k.note("新しいアカウントやワークスペースの初回だけ追加します。登録済みなら上から選んでください。"),8);
            k.block(manage,k.secondary("plan-add","別の登録を追加",()->hub.start(Task.LOGIN,v.labels.size())),4);
        }else k.block(manage,k.note("登録は "+PlanAccount.MAX_RECORDS+" 件までです。"),4);
        k.block(manage,k.secondary("plan-notice","データの扱い",()->PrivacyNotice.show(a)),5);
        k.fold(col,"plan-accounts","アカウント・ログアウト",manage);
    }
    private void logout(PlanAccount.View v,int slot){
        close();
        dialog=new AlertDialog.Builder(a).setTitle("ログアウトしますか")
            .setMessage(v.labels.get(slot)+"\nこの登録の認証情報を消去します。会話と再ログイン用の登録は残ります。")
            .setNegativeButton("取消",(d,w)->show()).setPositiveButton("ログアウト",(d,w)->hub.start(Task.LOGOUT,slot)).show();
    }
}
