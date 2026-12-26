package dev.kanalink.pocket;

import android.app.*;
import android.content.DialogInterface;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.os.PersistableBundle;
import android.text.*;
import android.view.*;
import android.widget.*;
import dev.kanalink.pocket.core.*;
import dev.kanalink.pocket.usb.UsbLink;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static dev.kanalink.pocket.Kit.*;

final class Panels {
    private final MainActivity a;
    private final Kit k;
    private AlertDialog usbDialog;
    private Runnable repaint;
    Panels(MainActivity a) {this.a=a;this.k=a.kit;}

    private LinearLayout form() { return k.column(); }
    private AlertDialog.Builder dialog(String title,LinearLayout content) {
        return new AlertDialog.Builder(a).setTitle(title).setView(k.scroll(content)).setNegativeButton("取消",null);
    }
    private void label(LinearLayout target,String message) {k.block(target,k.text(message,13,INK,true),10);}
    private void info(String title,String message){
        new AlertDialog.Builder(a).setTitle(title).setMessage(message).setPositiveButton("閉じる",null).show();
    }
    private AdapterView.OnItemSelectedListener listen(Runnable action) {
        return new AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> p,View v,int i,long id){action.run();}
            public void onNothingSelected(AdapterView<?> p){}
        };
    }
    void background() {
        if(usbDialog!=null)usbDialog.dismiss();
    }

    void sessions() {
        a.work(a.shelf::list,items->{
            String[] names=new String[items.size()];int active=0;
            for(int i=0;i<items.size();i++){
                names[i]=items.get(i).name;
                if(items.get(i).id.equals(a.book.id))active=i;
            }
            new AlertDialog.Builder(a).setTitle("端末内の会話")
                    .setSingleChoiceItems(names,active,(d,i)->{
                        d.dismiss();String id=items.get(i).id;
                        if(!a.book.id.equals(id))a.work(()->a.shelf.open(id),a::activate);
                    }).setNegativeButton("閉じる",null).setPositiveButton("＋ 新規",(d,w)->create())
                    .setNeutralButton("現在の会話を削除",(d,w)->delete()).show();
        });
    }
    void create() {
        LinearLayout content=form();
        EditText title=k.edit("name","会話の名前",40);title.setSingleLine();
        k.block(content,title,0);k.block(content,k.note("この端末のアプリ専用の会話です。"),6);
        AlertDialog d=dialog("新しい会話",content).setPositiveButton("作成",null).show();
        d.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(v->{
            String name=title.getText().toString().trim();
            if(name.isEmpty()){title.setError("会話名を入力してください");return;}
            d.dismiss();a.work(()->a.shelf.create(name),a::activate);
        });
    }
    private void delete() {
        Book b=a.book;
        new AlertDialog.Builder(a).setTitle("「"+b.name+"」を削除しますか")
                .setMessage("端末内の "+b.size()+" 件の返答と下書きを削除します。この操作は取り消せません。")
                .setNegativeButton("取消",null).setPositiveButton("削除",(d,w)->a.work(()->a.shelf.delete(b),next->{
                    a.afterDelete(b,next);
                })).show();
    }
    void detail(int i) {
        if(i<0||a.book==null||i>=a.book.size())return;
        Book.Turn t=a.book.at(i);
        LinearLayout content=form();
        if(Kana.hasQuestion(t.question)){
            label(content,"Q:  質問");
            TextView q=k.text(t.question,17,INK,false);q.setTag("full-question");
            q.setTextIsSelectable(true);k.block(content,q,6);
        }
        label(content,t.state==Book.State.DONE?"A:  回答":"状態");
        TextView answer=k.text(t.display(),17,INK,false);answer.setTag("full-answer");
        answer.setTextIsSelectable(true);k.block(content,answer,6);
        k.block(content,k.note("受付番号  "+t.ticket+"　"+(t.usb?"USB":"端末内")),12);
        dialog("対話 "+(i+1)+" / "+a.book.size(),content).setNegativeButton("閉じる",null).show();
    }

    void profile() {
        LinearLayout content=form();
        if(a.needsModel)k.block(content,k.note("旧設定の機種は対象外です。接続する機種を選び［適用］してください。会話はそのまま残ります。"),4);
        Spinner names=k.spinner("models",Profile.choices(),Profile.position(a.profile.model));
        k.block(content,names,0);
        TextView warning=k.text("",13,DANGER,false);k.block(content,warning,6);
        LinearLayout custom=k.column();
        label(custom,"画面の桁数と行数");
        LinearLayout dims=k.row(); EditText cols=k.edit("cols","桁",2),rows=k.edit("rows","行",1);
        for(EditText e: new EditText[]{cols,rows})e.setInputType(InputType.TYPE_CLASS_NUMBER);
        k.cell(dims,cols,1,0);k.cell(dims,k.note("桁  ×"),0,8);
        k.cell(dims,rows,1,8);k.cell(dims,k.note("行"),0,8);k.block(custom,dims,6);
        label(custom,"文字表");
        Spinner code=k.spinner("encoding",new String[]{"カナ仮表（A1–DF）","英数・ローマ字","個別の仮名表"},0);
        k.block(custom,code,0);
        EditText mapping=k.edit("mapping","A1 A2 … DF に対応する 63 バイト",256);
        mapping.setMinLines(2);k.block(custom,mapping,0);
        code.setOnItemSelectedListener(listen(()->mapping.setVisibility(code.getSelectedItemPosition()==2?View.VISIBLE:View.GONE)));
        k.block(custom,k.note("桁数は 8～40、行数は 1～8。濁点は 1 桁。個別表は半角の「｡」から「ﾟ」まで順に 16 進で指定します。"),6);
        k.fold(content,"profile-more","桁数・行数・文字表を変更",custom);
        Runnable load=()->{
            Profile p=a.profileFor(Profile.atPosition(names.getSelectedItemPosition()));
            cols.setText(String.valueOf(p.cols)); rows.setText(String.valueOf(p.rows));
            code.setSelection(p.roman?1:p.mapping.isEmpty()?0:2);
            mapping.setText(p.mapping); mapping.setVisibility(code.getSelectedItemPosition()==2?View.VISIBLE:View.GONE);
            String note;
            switch (p.model) {
                case Profile.VX4: note="VX4.BAS 用。32×4・カナ仮表。UUFT CMT の USB 側、CSO 表示と側面の 30 ピンを確認してください。";break;
                case Profile.PB1000: note="FA-7 と PB2.BAS で対話できます。32×4・カナ仮表で 4 行を一括受信します。";break;
                case Profile.OM53B: note="BASIC カードと FA-7 用。AI2.BAS を使い、32×4・カナ仮表に設定してください。標準 LISP は対象外です。";break;
                case Profile.E500: note="E5.BAS 用。国内版 40×4・カナ仮表。UUFT CMT の USB 側、SHP 表示と 15 ピン SIO を確認してください。";break;
                default: throw new IllegalArgumentException("機種を選択してください");
            }
            warning.setText(note+(p.supportsK2()?"":"\n現在は "+p.cols+"×"+p.rows+"・"+p.encoding()+" です。"));
        };
        names.setOnItemSelectedListener(listen(load));load.run();
        AlertDialog d=dialog("機種と表示",content).setNeutralButton("文字表を確認",null).setPositiveButton("適用",null).show();
        View.OnClickListener apply=v->{
            try {
                int type=code.getSelectedItemPosition();
                Profile p=new Profile(Profile.atPosition(names.getSelectedItemPosition()),Integer.parseInt(cols.getText().toString()),
                        Integer.parseInt(rows.getText().toString()),type==1,type==2?mapping.getText().toString().replaceAll("\\s",""):"");
                if(type==2&&p.mapping.isEmpty()){mapping.setError("仮名表を指定してください");return;}
                if(v==d.getButton(DialogInterface.BUTTON_NEUTRAL)){
                    info(p.name()+" ・ "+p.encoding(),"実機の ASC などで照合してください。値はこの設定での候補です。\n\n"+p.chart());
                } else {a.use(p);d.dismiss();}
            } catch(NumberFormatException bad) {warning.setText("桁数と行数は数値で入力してください");}
            catch(IllegalArgumentException bad){warning.setText(bad.getMessage());}
        };
        d.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(apply);
        d.getButton(DialogInterface.BUTTON_NEUTRAL).setOnClickListener(apply);
    }

    void usb(){
        if(a.usb.busy()){a.usb.disconnect();return;}
        if(a.needsModel){profile();return;}
        final DirectClient session=a.relay;
        List<UsbLink.Item> items=a.usb.enumerate();
        LinearLayout content=form();
        k.block(content,k.note("接続先と VID/PID を確認してください。"),0);
        if(items.isEmpty()){
            k.block(content,k.text(a.usb.hasHost()?"USB 機器がありません":"USB ホスト機能を確認できません",16,INK,true),14);
            k.block(content,k.note("対応端末でアダプター単体を認識できるか確認します。ポケコンはまだ接続しません。デモは USB なしで試せます。"),10);
            new AlertDialog.Builder(a).setTitle("USB 機器").setView(k.scroll(content)).setNegativeButton("閉じる",null)
                    .setPositiveButton("再検索",(d,w)->usb()).show();return;
        }
        Spinner devices=k.spinner("devices",items.toArray(),0);
        k.block(content,devices,3);
        LinearLayout advanced=k.column();
        TextView detail=k.note("");detail.setTag("descriptor");
        TextView summary=k.text("",14,INK,true);summary.setTag("usb-settings");
        Button permit=k.secondary("permission","Android に許可を申請",()->a.usb.request(items.get(devices.getSelectedItemPosition())));
        k.block(content,permit,9);
        k.block(content,summary,6);
        label(advanced,"シリアル設定（8N1）");
        Integer[] speeds={300,600,1200,2400,4800,9600};
        boolean e500=a.profile.model==Profile.E500;
        Spinner baud=k.spinner("baud",speeds,e500?2:3);
        Spinner eol=k.spinner("eol",Wire.End.values(),0);
        LinearLayout format=k.row();
        k.cell(format,baud,1,0);k.cell(format,k.note("bps"),0,3);k.cell(format,eol,1,8);k.block(advanced,format,1);
        boolean pb=a.profile.supportsK2();
        String terminal=a.profile.terminal();
        String[] waits={"応答待ち 0 ms","応答待ち 300 ms","応答待ち 700 ms","応答待ち 1500 ms"};
        if(pb) {
            waits=Arrays.copyOf(waits,5);
            waits[4]="自動　K2 100 ms / K1 700 ms";
        }
        Spinner delay=k.spinner("delay",waits,e500?1:pb?4:2);
        int[] delays={0,300,700,1500,Pump.AUTO};k.block(advanced,delay,0);
        if(pb&&e500)k.block(advanced,k.note("E5.BAS　1200 bps・CRLF・300 ms。15 ピン用変換器を確認。FTDI では RTS を固定します。"),2);
        else if(pb&&a.profile.model==Profile.VX4)k.block(advanced,k.note("VX4.BAS　2400 bps・CRLF・自動。AI オフで RUN 2 → VX4 LINK OK の後に RUN。"),2);
        else if(pb)k.block(advanced,k.note(a.profile.model==Profile.OM53B ?
            "AI2.BAS　RUN は 2400 bps・CRLF・自動。9 でページ番号と USB / RAM を表示します。" :
            "PB2.BAS　RUN は 2400 bps、RUN 6 は 4800、RUN 7 は 9600。まずは 2400・CRLF・自動で試してください。"),2);
        else if(a.profile.hasTerminal())k.block(advanced,k.note(terminal+".BAS を使うには "+(e500?40:32)+"×4・カナ仮表に設定してください。"),2);
        CheckBox flow=new CheckBox(a);flow.setTag("usb-flow");flow.setTextSize(14);k.block(advanced,flow,0);
        k.block(advanced,detail,5);
        k.fold(content,"usb-more","通信設定・機器情報",advanced);
        k.block(content,k.text("接続先からこの会話の USB 質問・回答を読めます。本人だけで使い、席を離れる前に切断してください。",13,DANGER,false),5);
        if(pb&&a.book.size()>0)k.block(content,k.note("保存した対話は RUN → 3 で読み返せます。以前のページも入れ替わります。"),3);
        CheckBox demonstration=new CheckBox(a);
        demonstration.setText(pb?"長文デモ（"+terminal+" で TEST と入力）":"テスト用に長いデモ応答を返す");
        demonstration.setTag("usb-demo");demonstration.setTextSize(14);
        if(a.relay==null&&!a.manual)k.block(content,demonstration,3);
        if(a.manual)k.block(content,k.note("ポケコンの質問はスマホで手動回答します。アプリを離れた場合は、回答保存後に同じ会話へ再接続してください。"),4);
        CheckBox verified=new CheckBox(a);verified.setTag("checked");verified.setTextSize(14);
        verified.setText("シリアルの端子・電圧・極性・給電と接続先を確認済み");
        k.block(content,verified,6);
        CheckBox billing=new CheckBox(a);billing.setTextSize(14);
        billing.setTag("usb-plan");
        if(session!=null){
            billing.setText("今回の接続で自分だけが質問する（あと "+session.remaining()+" 回）");
            billing.setFilterTouchesWhenObscured(true);
            k.block(content,billing,4);
            TextView scope=k.note(session.disclosure()+" 開始時に Android で本人確認します。");
            scope.setTag("usb-scope");k.block(content,scope,2);
        }
        AlertDialog d=dialog("USB ・ "+a.profile.name(),content)
                .setNeutralButton("再検索",(x,w)->usb()).setPositiveButton(a.manual?"手動で開始":a.relay==null?"エコー開始":"AI で開始",null).show();
        usbDialog=d;
        Button start=d.getButton(DialogInterface.BUTTON_POSITIVE);
        start.setFilterTouchesWhenObscured(true);
        demonstration.setOnCheckedChangeListener((v,on)->start.setText(on?(pb?"テスト開始":"デモ開始"):"エコー開始"));
        Runnable refresh=()->{
            UsbLink.Item item=items.get(devices.getSelectedItemPosition());
            boolean allowed=a.usb.permitted(item);
            boolean serial=item.port>=0;
            boolean fixed=item.fixedRts(a.profile.model);
            if(fixed)flow.setChecked(false);
            flow.setEnabled(!fixed);
            flow.setText(fixed?"RTS/CTS オフ（PC-E500・FTDI 専用）":"RTS/CTS（対応品のみ）");
            detail.setText(item.details()+"\n"+(!serial?"ドライバー未対応。観察のみ":allowed?"Android 許可済み":"Android 未許可"));
            if(fixed)detail.append("\n接続時に RTS をオンに固定・DTR オフ。対応する 15 ピン変換器専用です。");
            permit.setVisibility(allowed?View.GONE:View.VISIBLE);
            permit.setEnabled(serial&&!allowed);
            String pause=delay.getSelectedItemPosition()==4?"自動":delays[delay.getSelectedItemPosition()]+" ms";
            summary.setText((serial?allowed?"許可済み":"許可が必要":"ドライバー未対応")+" ・ "+baud.getSelectedItem()+" bps / 8N1 / "+eol.getSelectedItem()+"\n応答待ち "+pause+" ・ "+(fixed?"RTS 固定 ON / DTR OFF":flow.isChecked()?"RTS/CTS オン":"RTS/CTS オフ"));
            start.setEnabled(allowed&&serial&&verified.isChecked()&&a.relay==session&&(session==null||billing.isChecked()));
        };
        repaint=refresh;
        baud.setOnItemSelectedListener(listen(refresh));eol.setOnItemSelectedListener(listen(refresh));
        delay.setOnItemSelectedListener(listen(refresh));flow.setOnCheckedChangeListener((v,b)->refresh.run());
        devices.setOnItemSelectedListener(listen(()->{verified.setChecked(false);billing.setChecked(false);refresh.run();}));
        verified.setOnCheckedChangeListener((x,b)->refresh.run());billing.setOnCheckedChangeListener((x,b)->refresh.run());
        refresh.run();
        d.setOnDismissListener(x->{if(d==usbDialog){usbDialog=null;repaint=null;}});
        start.setOnClickListener(v->{
            if(!verified.isChecked()||a.relay!=session||(session!=null&&!billing.isChecked()))return;
            UsbLink.Item item=items.get(devices.getSelectedItemPosition());
            if(!a.usb.permitted(item)){refresh.run();return;}
            d.dismiss();
            a.connect(item,(Integer)baud.getSelectedItem(),flow.isChecked(),(Wire.End)eol.getSelectedItem(),
                    delays[delay.getSelectedItemPosition()],demonstration.isChecked(),session);
        });
    }
    void permitted(boolean ok) {
        if(repaint!=null)repaint.run();
        a.toast(ok?"USB が許可されました。通信は未開始です":"USB の許可を確認できませんでした");
    }
    void manual() {
        if(a.book==null||a.relay!=null)return;
        Book.Turn pending=a.book.pendingManual();
        if(pending!=null){
            new AlertDialog.Builder(a).setTitle("手動回答を取り消しますか")
                    .setMessage("入力中の回答を破棄します。質問は取消済みとして残ります。\n\n"+pending.question)
                    .setNegativeButton("続ける",null).setPositiveButton("取り消す",(d,w)->a.finishAnswer(pending,null)).show();
        }else if(a.manual){
            a.manual=false;a.render();
        }else{
            new AlertDialog.Builder(a).setTitle("コピーと貼り付けで対話")
                    .setMessage("① このアプリかポケコンで質問を確定します。\n\n② 「質問を表示」で指示文と質問をコピーし、自分で選んだ ChatGPT などの会話に貼り付けます。\n\n③ 返答をここに貼り付けるかテキスト共有し、「回答を確認」で内容を見て保存します。\n\n自動送信や履歴の同期はありません。アプリを離れると USB は切断されます。")
                    .setNegativeButton("取消",null).setPositiveButton("手動で始める",(d,w)->{a.manual=true;a.render();}).show();
        }
    }
    void copyQuestion(Book.Turn t) {
        String text=PlanStream.guide(a.profile)+"\n\n"+t.question;
        new AlertDialog.Builder(a).setTitle("指示文と質問")
                .setMessage(text+"\n\nコピーすると、クリップボードからほかのアプリに渡せます。内容を確認してください。")
                .setNegativeButton("閉じる",null).setPositiveButton("コピー",(d,w)->{
                    if(a.book==null||a.book.pendingManual()!=t)return;
                    try{
                        ClipData clip=ClipData.newPlainText("ポケかな",text);
                        PersistableBundle meta=new PersistableBundle();
                        meta.putBoolean("android.content.extra.IS_SENSITIVE",true);
                        clip.getDescription().setExtras(meta);
                        a.getSystemService(ClipboardManager.class).setPrimaryClip(clip);
                        a.toast("コピーしました。貼り付け先の会話を確認してください");
                    } catch(RuntimeException e){a.toast("クリップボードを使えませんでした");}
                }).show();
    }
    void confirmAnswer(Book.Turn t,String draft) {
        try {
            String answer=Book.manualAnswer(draft);
            if(Kana.layout(a.profile,answer).replacements!=0)throw new IllegalArgumentException("この機種で表示できない文字があります");
            Kana.Pages preview=Kana.dialogue(a.profile,t.question,answer);
            new AlertDialog.Builder(a).setTitle("手動回答を保存しますか")
                    .setMessage("Q: "+t.question+"\n\nA: "+answer+"\n\n"
                            +(preview.questionOmitted?"表示上限のためポケコンには回答だけを表示します。":"質問と回答で ")+preview.count+" ページ"
                            +(t.usb?"\n\nUSB からこの質問と回答を読めるようになります。再接続した場合は同じ会話で「5」を押してください。":""))
                    .setNegativeButton("編集に戻る",null).setPositiveButton("保存",(d,w)->a.finishAnswer(t,answer)).show();
        } catch(IllegalArgumentException invalid) { a.notice(invalid.getMessage()); }
    }
    void help(){
        new AlertDialog.Builder(a).setTitle("ポケかな 接続  0.4.3-rc5")
                .setMessage("初回は Continue with ChatGPT。接続後は［AI 接続］でモデルと送信上限（最大 100 回）を確認して有効化。USB から AI に送るときは接続ごとに Android で本人確認します。新規の質問が 15 分なければ受付を終了します。プラン利用枠やクレジットを使います。履歴・Web 検索は初期状態でオフです。検索の出典はスマホで番号をタップ。WAIT が出たら 5。アプリを離れると自動対話と USB を停止します。\n\n① 会話を選び、機種名を押して桁数・行数と文字表を設定します。\n\n② AI・手動対話では Q: が質問、A: が回答です。ポケコンで 3 は最新、4・6 で前後の対話、2・8 でページ移動。スマホでは［全文を見る］で保存した文章を読めます。AI の回答のうち、表示できない文字は ? で示します。\n\n③ FA-7 で PB-1000 は PB2.BAS、AI-1000＋OM-53B は AI2.BAS。どちらも 32×4・カナ仮表、2400 bps・CRLF・自動で 4 行を一括受信します。\n\n④ PC-E500 は E5.BASと専用 15 ピン SIO 変換器。40×4・カナ仮表、1200 bps・CRLF・300 ms から試します。\n\n⑤ VX-4 は側面 30 ピンの通信ボードと VX4.BAS。32×4・カナ仮表、2400 bps・CRLF・自動。AI オフで RUN 2 → VX4 LINK OK の後に RUN。\n\n共通キー　1 質問、3 最新、2 次頁、8 前頁、4 と 6 で履歴、5 再表示、7 再受信、9 ページ情報、0 終了。文字化けしたら 7。更新後は同じ会話で再接続し、RUN → 3 で旧ページを入れ替えてください。\n\n会話はアプリ内に保存され、ChatGPT の履歴とは同期しません。")
                .setNeutralButton("データの扱い",(d,w)->PrivacyNotice.show(a))
                .setNegativeButton("閉じる",null).setPositiveButton("ライセンス",(d,w)->{
                    String[] labels={"ポケかな (MIT)","USB ライブラリの表示","usb-serial-for-android (MIT)","HexDump (Apache-2.0)"};
                    String[] assets={"pokekana-MIT.txt","usb-serial-NOTICE.txt","usb-serial-MIT.txt","Apache-2.0.txt"};
                    new AlertDialog.Builder(a).setTitle("ライセンス").setItems(labels,(dialog,i)->{
                        try(InputStream in=a.getAssets().open(assets[i]);Scanner s=new Scanner(in,StandardCharsets.UTF_8.name())){
                            info(labels[i],s.useDelimiter("\\A").next());
                        }catch(Exception e){a.toast("同梱のライセンスを参照してください");}
                    }).setNegativeButton("閉じる",null).show();
                }).show();
    }
}
