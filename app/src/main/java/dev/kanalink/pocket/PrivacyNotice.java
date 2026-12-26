package dev.kanalink.pocket;

import android.app.AlertDialog;
import android.content.*;
import android.widget.*;
import android.view.Gravity;
import java.io.*;
import java.nio.charset.StandardCharsets;
import static dev.kanalink.pocket.Kit.*;

/** Versioned, local-only gate. No remote HTML, external links or analytics. */
final class PrivacyNotice {
    private static final int VERSION=1;
    private static SharedPreferences state(Context context){
        return context.getSharedPreferences("local-notice",Context.MODE_PRIVATE);
    }
    static boolean accepted(Context context){
        try{return state(context).getInt("accepted",0)==VERSION;}
        catch(ClassCastException e){return false;}
    }
    static boolean set(Context context,boolean accept){
        boolean saved=state(context).edit().putInt("accepted",accept?VERSION:0).commit();
        if(!saved&&accept)state(context).edit().remove("accepted").apply();
        return saved;
    }
    private static String read(MainActivity a){
        StringBuilder out=new StringBuilder();
        try(BufferedReader in=new BufferedReader(new InputStreamReader(a.getAssets().open("PRIVACY.md"),StandardCharsets.UTF_8))){
            String line;
            while((line=in.readLine())!=null){
                if(line.startsWith("| ---"))continue;
                line=line.replaceFirst("^#+ ","").replace("**","").replace("`","");
                if(line.startsWith("| "))line=line.substring(2,line.length()-1).trim().replace(" | ","\n")+"\n";
                out.append(line).append('\n');
            }
            return out.toString().trim();
        }catch(IOException e){return "";}
    }
    static void first(MainActivity a){
        Kit k=a.kit;
        LinearLayout body=k.column();
        k.block(body,k.text("ポケかな 接続",17,GREEN,true),22);
        k.block(body,k.text("データの扱い",24,INK,true),12);
        k.block(body,k.text("会話はこの端末に保存します。共有された文章は同意後に確認でき、追加や送信はご自身で選べます。",16,INK,false),16);
        k.block(body,k.text("USB 接続先から、選んだ会話のポケコンの質問と回答を読めます。通信は暗号化されません。ご本人だけで使ってください。",15,INK,false),14);
        k.block(body,k.text("AI は任意です。利用時は認証情報や質問、選んだ履歴を OpenAI に送り、ChatGPT プランの利用枠やクレジットを使います。Web 検索時には検索語が検索提供元に渡る場合があります。",15,INK,false),14);
        k.block(body,k.note("子どもの個人情報や秘密は送らないでください。開発者には送信しません。同意は［使い方］から取り消せます。"),12);
        String notice=read(a);
        if(!notice.isEmpty()){
            k.fold(body,"privacy-more","詳しく読む",k.text(notice,14,INK,false));
            Button accept=k.button("privacy-accept","同意して始める",GREEN,WHITE,a::acceptNotice);
            accept.setFilterTouchesWhenObscured(true);k.block(body,accept,12);
        }else k.block(body,k.text("同梱の通知を読み込めませんでした。",15,DANGER,true),10);
        k.block(body,k.button("privacy-decline","同意せず終了",PAPER,GREEN,a::declineNotice),6);
        ScrollView sc=k.scroll(body);sc.setTag("privacy");sc.setBackgroundColor(PAPER);
        ((FrameLayout.LayoutParams)body.getLayoutParams()).gravity=Gravity.CENTER_HORIZONTAL;
        body.getLayoutParams().width=Math.min(k.dp(550),a.getResources().getDisplayMetrics().widthPixels);
        a.page(sc);
    }
    static void show(MainActivity a){
        Kit k=a.kit;
        LinearLayout body=k.column();
        k.block(body,k.text(read(a),14,INK,false),0);
        k.block(body,k.text("同意を取り消すと接続を停止して終了します。会話と登録は残ります。認証情報も消すには、先に各登録でログアウトしてください。",14,DANGER,true),10);
        Button withdraw=k.secondary("privacy-withdraw","同意を取り消して終了",a::withdrawNotice);
        withdraw.setEnabled(a.canWithdraw());k.block(body,withdraw,8);
        if(!withdraw.isEnabled())k.block(body,k.note("処理が終わってから操作してください。"),4);
        new AlertDialog.Builder(a).setTitle("データの扱い").setView(k.scroll(body)).setNegativeButton("閉じる",null).show();
    }
    private PrivacyNotice(){}
}
