package dev.kanalink.pocket;

import android.app.*;
import android.view.View;
import dev.kanalink.pocket.core.Book;
import android.content.*;
import android.widget.*;
import static dev.kanalink.pocket.Kit.*;

/** Authentication and permission to generate an answer are intentionally separate actions. */
final class PlanPanel {
    private final MainActivity a;
    private final PlanHub hub;
    private AlertDialog dialog;
    PlanPanel(MainActivity a,PlanHub h){this.a=a;hub=h;}
    void close(){if(dialog!=null)dialog.dismiss();dialog=null;}
    void welcome(){
        close();
        dialog=new AlertDialog.Builder(a).setTitle("ChatGPT プランで接続しました")
            .setMessage("対象の質問には ChatGPT プランの利用枠またはクレジットを使います。利用状況と上限は ChatGPT の設定で確認できます。\n\nこの時点では質問は送信されません。")
            .setCancelable(false).setPositiveButton("確認しました",(d,w)->{hub.welcomeSeen();show();}).show();
    }
    void show(){
        close();
        Kit k=a.kit;LinearLayout col=k.column();
        if(!hub.status.isEmpty())k.block(col,k.text(hub.status,14,hub.busy?SECONDARY:DANGER,true),4);
        AlertDialog.Builder builder=new AlertDialog.Builder(a).setTitle("ChatGPT で接続")
            .setView(k.scroll(col)).setNegativeButton("閉じる",null);
        if(hub.busy){
            k.block(col,k.note("ブラウザーから戻った後はここで結果を確認できます。ログインを取りやめた場合は中断してください。"),10);
            builder.setPositiveButton("中断",(d,w)->hub.cancel());
        }else if(!hub.ready){
            k.block(col,k.note("端末の鍵保管機能を確認し、接続設定を開き直してください。"),12);
        }else if(!hub.logged){
            k.block(col,k.text("端末から直接、質問を送る",17,INK,true),6);
            k.block(col,k.text("公式のブラウザー画面でログインし、ChatGPT プランの利用を許可します。対象プランの利用枠やクレジットが必要です。",14,INK,false),9);
            k.block(col,k.note("ポケかな専用の会話です。ChatGPT の履歴は読みません。API キー入力や外部の中継はありません。"),8);
            k.block(col,k.button("continue-chatgpt","Continue with ChatGPT",0xff000000,WHITE,()->hub.start(PlanHub.Task.LOGIN)),18);
            k.block(col,k.note("「認証結果を受け取りました」と出たらタブを閉じて戻ります。1 台につき 1 アカウントで使用し、認証情報は端末内で保護します。"),9);
        }else{
            k.block(col,k.text("ChatGPT  ·  "+hub.name,15,INK,true),4);
            if(hub.choices.isEmpty()){
                k.block(col,k.note("利用できるモデルを公式サービスに問い合わせます。この操作では質問を送りません。"),9);
                k.block(col,k.button("list-models","モデル一覧を取得",GREEN,WHITE,()->hub.start(PlanHub.Task.MODELS)),10);
            }else{
                k.block(col,k.text("モデル",13,SECONDARY,true),10);
                String preferred=a.prefs.getString("plan-model","");
                int chosen=0;
                for(int i=0;i<hub.choices.size();i++)if(hub.choices.get(i).slug.equals(preferred))chosen=i;
                Spinner model=k.spinner("plan-model",hub.choices.toArray(),chosen);
                k.block(col,model,2);
                k.block(col,k.text("送信上限  /  質問せずに 15 分で受付終了",13,SECONDARY,true),10);
                Spinner limit=k.spinner("plan-count",new String[]{"1 回","5 回","10 回","30 回","50 回","100 回"},0);k.block(col,limit,2);
                k.block(col,k.note("会話の保存枠は残り "+(Book.LIMIT-a.book.size())+" 件です。上限に達したら新しい会話を作ってください。"),3);
                CheckBox history=new CheckBox(a);history.setTag("plan-history");history.setTextSize(14);
                history.setText("同じ会話・入力元の AI 履歴も送る");
                k.block(col,history,6);
                Spinner depth=k.spinner("plan-depth",new String[]{"直近 4 往復まで","直近 10 往復まで","直近 25 往復まで","直近 50 往復まで","直近 100 往復まで"},0);
                k.block(col,depth,2);depth.setVisibility(View.GONE);
                history.setOnCheckedChangeListener((v,on)->depth.setVisibility(on?View.VISIBLE:View.GONE));
                k.block(col,k.note("オフならこの質問だけです。USB での履歴は機種間で共通です。長いときは古い往復から省きます。多く送るほど利用量が増えます。"),3);
                CheckBox web=new CheckBox(a);web.setTag("plan-web");web.setTextSize(14);
                web.setText("必要なときに Web 検索して考える");k.block(col,web,6);
                k.block(col,k.note("あいさつなどは「検索なし」で回答できます。検索語が検索提供元に渡る場合があります。検索した回答は引用元を確認し、出典をスマホに表示します。検索や推論には時間と追加の利用枠がかかる場合があります。"),3);
                k.block(col,k.text("質問を OpenAI に送信し、ChatGPT プランの利用枠またはクレジットを使います。USB 入力には接続時に別途確認があります。",14,DANGER,false),7);
                k.block(col,k.note("アプリを離れるか会話を切り替えると自動対話はオフになります。"),6);
                k.block(col,k.button("plan-activate","自動対話を有効にする",GREEN,WHITE,()->{
                    Plan.Model m=(Plan.Model)model.getSelectedItem();
                    if(!a.planAvailable()||hub.busy||!hub.logged||m==null||!hub.choices.contains(m))return;
                    int budget=new int[]{1,5,10,30,50,100}[limit.getSelectedItemPosition()];
                    int turns=history.isChecked()?new int[]{4,10,25,50,100}[depth.getSelectedItemPosition()]:0;
                    a.prefs.edit().putString("plan-model",m.slug).apply();
                    a.relay=new DirectClient(hub.account,m,budget,turns,web.isChecked(),a::planError);
                    a.notice(null);close();a.render();
                }),12);
            }
            k.block(col,k.secondary("plan-usage","利用状況を管理  ↗",()->a.openBrowser(Plan.USAGE)),10);
            LinearLayout controls=k.row();
            k.cell(controls,k.button("reauth","再認証",PAPER,GREEN,()->hub.start(PlanHub.Task.LOGIN)),1,0);
            k.cell(controls,k.button("logout","ログアウト",PAPER,DANGER,()->{
                close();dialog=new AlertDialog.Builder(a).setTitle("ログアウトしますか")
                    .setMessage("この端末の認証情報を消去します。ポケかな内の会話と再ログイン用の登録は残ります。")
                    .setNegativeButton("取消",null).setPositiveButton("ログアウト",(d,w)->hub.start(PlanHub.Task.LOGOUT)).show();
            }),1,5);
            k.block(col,controls,8);
        }
        dialog=builder.show();
    }
}
