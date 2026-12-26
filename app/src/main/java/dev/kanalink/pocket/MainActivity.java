package dev.kanalink.pocket;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.os.*;
import android.text.*;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import dev.kanalink.pocket.core.*;
import dev.kanalink.pocket.usb.UsbLink;
import java.util.*;
import java.util.concurrent.Callable;

import static dev.kanalink.pocket.Kit.*;

/** A foreground-only bridge. Scrolling and editing remain local until the explicit send action. */
public final class MainActivity extends Activity implements UsbLink.Ui {
    Kit kit;
    Shelf shelf;
    UsbLink usb;
    SharedPreferences prefs;
    Book book;
    Profile profile;
    boolean needsModel;
    DirectClient relay;
    private PlanHub plan;
    private PlanPanel settings;
    private Button usage;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Runnable planTick=()->{if(this.alive&&this.foreground&&relay!=null)render();};
    private Panels panels;
    private LinearLayout root;
    private PocketScreen screen;
    private LinearLayout reviewHeader;
    private TextView origin,answer,citations;
    private TextView mode,notice,position,turnInfo,question,inputHint,usbInfo;
    private Button session,create,model,older,newer,previous,next,send,demo,usbButton,service,hand;
    private EditText draft;
    private int selected=-1, page=1, visibleCount;
    private boolean working,alive,foreground;
    private final Map<String,String> drafts=new HashMap<>();
    private final Map<String,Integer> places=new HashMap<>();
    private final Runnable refresh=this::dataChanged;
    private Bundle saved;
    private String shared;
    boolean manual;
    private String replyTarget,parked="";

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        alive=true;saved=state;
        kit=new Kit(this);prefs=getSharedPreferences("prefs",MODE_PRIVATE);
        shelf=((KanaApp)getApplication()).shelf;
        plan=((KanaApp)getApplication()).plan;
        settings=new PlanPanel(this,plan);
        // Do not reinterpret an old preference as a picker index or as another connector.
        int id;
        try {id=prefs.getInt("model",Profile.PB1000);} catch(ClassCastException bad){id=-1;}
        needsModel=Profile.position(id)<0;
        profile=needsModel?Profile.preset(Profile.PB1000):profileFor(id);
        usb=new UsbLink(this,this);panels=new Panels(this);
        build();
        if(state==null)receive(getIntent());else shared=state.getString("share");
        work(shelf::current,this::activate);
    }
    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i); receive(i);offerShare();
    }
    private void receive(Intent i){
        if(!Intent.ACTION_SEND.equals(i.getAction())||!"text/plain".equals(i.getType()))return;
        try {
            CharSequence incoming=i.getCharSequenceExtra(Intent.EXTRA_TEXT);
            if(incoming==null||incoming.length()>Book.ANSWER_LIMIT||incoming.toString().trim().isEmpty()) {
                toast("共有は質問 512 文字、手動回答 2048 文字までです");return;
            }
            shared=incoming.toString();
        } catch(RuntimeException invalid) { toast("共有された本文を読めませんでした"); }
    }
    private void offerShare(){
        if(shared==null||book==null||!foreground)return;
        String proposed=shared; shared=null;
        Book.Turn forTurn=book.pendingManual();
        int limit=forTurn==null?Book.PHONE_LIMIT:Book.ANSWER_LIMIT;
        if(proposed.length()>limit){toast("共有は "+limit+" 文字までです");return;}
        new AlertDialog.Builder(this).setTitle(forTurn==null?"共有テキストを下書きに追加":"手動回答の下書きに追加")
                .setMessage("リンク先は開きません。追加後に編集・確認できます。\n\n"+proposed)
                .setNegativeButton("取消",null)
                .setPositiveButton("追加",(d,w)->{
                    if(book.pendingManual()!=forTurn){toast("質問が変わりました。もう一度確認してください");return;}
                    String old=draft.getText().toString();
                    String combined=old.isEmpty()?proposed:old+"\n"+proposed;
                    if(combined.length()>limit){toast("下書きと合わせて "+limit+" 文字を超えます");return;}
                    draft.setText(combined);draft.setSelection(draft.length());
                }).show();
    }
    @Override protected void onStart(){
        super.onStart();foreground=true;shelf.observer=refresh;
        dataChanged();offerShare();
    }
    @Override protected void onResume(){
        super.onResume();plan.attach(this);
    }
    @Override protected void onPause(){
        plan.detach(this);super.onPause();
    }
    @Override protected void onStop(){
        foreground=false;
        if(shelf.observer==refresh)shelf.observer=null;
        usb.disconnect();disarm();settings.close();panels.background();
        super.onStop();
    }
    @Override protected void onDestroy() {
        alive=false; main.removeCallbacks(planTick); settings.close();usb.dispose(); disarm();
        super.onDestroy();
    }
    @Override protected void onSaveInstanceState(Bundle out){
        if(book!=null) {
            out.putString("book",book.id);out.putString("draft",draft.getText().toString());
            out.putBoolean("manual",manual);out.putString("reply",replyTarget);out.putString("parked",parked);
            out.putInt("turn",selected);out.putInt("page",page);
        }
        out.putString("share",shared);
        super.onSaveInstanceState(out);
    }

    interface Done<T> {void accept(T value);}
    <T> void work(Callable<T> job,Done<T> complete) {
        if(working)return;
        working=true;render();
        shelf.worker.execute(()->{
            try{
                T result=job.call();
                runOnUiThread(()->{
                    if(!alive)return;
                    working=false;complete.accept(result);render();plan.present();
                });
            } catch(Exception e){
                runOnUiThread(()->{
                    if(!alive)return;
                    working=false;
                    String why=e instanceof Book.Problem||e instanceof IllegalArgumentException?
                            e.getMessage():"端末内の会話を読み書きできません。空き容量を確認してください";
                    notice(why);render();
                    if(book==null) {
                        session.setText("もう一度読み込む");session.setEnabled(true);
                    }
                });
            }
        });
    }
    void activate(Book b){
        if(book!=null)drafts.put(book.id,draft.getText().toString());
        disarm();book=b;
        manual=b.pendingManual()!=null;
        replyTarget=null;parked="";
        selected=b.size()-1;visibleCount=b.size();page=1;
        String content=drafts.get(b.id);
        if(saved!=null&&b.id.equals(saved.getString("book"))) {
            selected=Math.min(Math.max(0,saved.getInt("turn",selected)),b.size()-1);
            page=saved.getInt("page",1);content=saved.getString("draft","");
            manual=manual||saved.getBoolean("manual");
            if(saved.getString("reply")!=null){
                parked=saved.getString("parked","");
                if(b.pendingManual()!=null&&b.pendingManual().ticket.equals(saved.getString("reply")))
                    replyTarget=saved.getString("reply");
                else {content=parked;parked="";}
            }
        }
        configureInput(replyTarget!=null);
        saved=null;draft.setText(content==null?"":content);draft.setSelection(draft.length());
        prefs.edit().putString("book",b.id).apply();
        notice(null);render();offerShare();
    }
    void afterDelete(Book old,Book next) {
        drafts.remove(old.id);
        for(int i=0;i<old.size();i++)places.remove(old.at(i).ticket);
        book=null;activate(next);
    }
    Profile profileFor(int index) {
        if(Profile.position(index)<0)throw new IllegalArgumentException("機種の再選択が必要です");
        try {
            Profile d=Profile.preset(index);
            String k="machine."+index+".";
            return new Profile(index,prefs.getInt(k+"cols",d.cols),prefs.getInt(k+"rows",d.rows),
                    prefs.getBoolean(k+"roman",false),prefs.getString(k+"map",""));
        } catch(RuntimeException invalid){return Profile.preset(index);}
    }
    void use(Profile p) {
        if(usb.busy()||!p.hasTerminal())return;
        needsModel=false;
        profile=p;places.clear();page=1;
        String k="machine."+p.model+".";
        prefs.edit().putInt("model",p.model).putInt(k+"cols",p.cols).putInt(k+"rows",p.rows)
                .putBoolean(k+"roman",p.roman).putString(k+"map",p.mapping).apply();
        render();
    }

    private void build() {
        Kit k=kit;
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);
        scroll.setTag("workspace");scroll.setBackgroundColor(PAPER);
        root=k.column();
        int maxWidth=Math.min(getResources().getDisplayMetrics().widthPixels,k.dp(620));
        scroll.addView(root,new FrameLayout.LayoutParams(maxWidth,-2,Gravity.CENTER_HORIZONTAL));
        k.inset(root,16,14);
        if (Build.VERSION.SDK_INT>=35) {
            scroll.setOnApplyWindowInsetsListener((v,insets)->{
                android.graphics.Insets i=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
                v.setPadding(i.left,i.top,i.right,i.bottom); return insets;
            });
        }
        setContentView(scroll);
        LinearLayout title=k.row();
        LinearLayout identity=k.column();
        k.block(identity,k.text("ポケかな 接続",22,INK,true),0);
        mode=k.text("",12,GREEN,true); mode.setTag("mode");k.block(identity,mode,4);
        k.cell(title,identity,1,0);
        usbButton=k.button("usb","USB 接続",PALE,GREEN,()->panels.usb());
        k.cell(title,usbButton,0,4); k.block(root,title,0);
        // The last AI stage is session feedback, independent of the selected display page.
        notice=k.text("",14,DANGER,true);notice.setTag("notice");
        notice.setVisibility(View.GONE);notice.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        k.block(root,notice,6);

        usage=k.button("usage","利用状況を管理  ↗",PAPER,GREEN,()->{
            new AlertDialog.Builder(this).setTitle("ChatGPT の設定を開きますか")
                .setMessage("ブラウザーに移ると USB と自動対話が終了します。")
                .setNegativeButton("取消",null).setPositiveButton("開く",(d,w)->openBrowser(Plan.USAGE)).show();
        });usage.setVisibility(View.GONE);k.block(root,usage,0);
        usbInfo=k.note("");usbInfo.setTag("usb-status");usbInfo.setVisibility(View.GONE);
        k.block(root,usbInfo,5);
        LinearLayout sessions=k.row();
        session=k.secondary("sessions","会話を読込中…",()->{
            if(book==null)work(shelf::current,this::activate);else panels.sessions();
        });
        session.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);session.setMaxLines(1);
        create=k.button("new","＋ 新規",PALE,GREEN,()->panels.create());
        k.cell(sessions,session,1,0);k.cell(sessions,create,0,8);k.block(root,sessions,15);

        LinearLayout device=k.column();k.inset(device,12,10);device.setBackground(k.panel(INK,18,0));
        model=k.button("model","",INK,WHITE,()->panels.profile());
        model.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);k.inset(model,3,2);
        model.setMinimumHeight(k.dp(39));model.setMinHeight(k.dp(39));k.block(device,model,0);
        screen=new PocketScreen(this);k.block(device,screen,3);
        LinearLayout controls=k.row();
        previous=k.button("previous","前ページ",PALE,INK,()->turnPage(-1));
        next=k.button("next","次ページ",PALE,INK,()->turnPage(1));
        position=k.text("",15,WHITE,true);position.setGravity(Gravity.CENTER);position.setTag("page");
        k.cell(controls,previous,1.3f,0);k.cell(controls,position,1,4);k.cell(controls,next,1.3f,4);
        k.block(device,controls,12);k.block(root,device,12);
        LinearLayout history=k.row();
        older=k.secondary("older","前の対話",()->choose(selected-1));
        newer=k.secondary("newer","次の対話",()->choose(selected+1));
        turnInfo=k.text("",13,SECONDARY,true);turnInfo.setTag("turn");turnInfo.setGravity(Gravity.CENTER);
        k.cell(history,older,1,0);k.cell(history,turnInfo,1,4);k.cell(history,newer,1,4);k.block(root,history,9);

        LinearLayout review=k.column();review.setTag("review");review.setBackground(k.panel(WHITE,12,EDGE));k.inset(review,13,8);
        reviewHeader=k.row();
        origin=k.text("",13,SECONDARY,true);origin.setTag("turn-kind");
        Button detail=k.button("detail","全文を見る",WHITE,GREEN,()->panels.detail(selected));
        k.cell(reviewHeader,origin,1,0);k.cell(reviewHeader,detail,0,4);k.block(review,reviewHeader,0);
        question=excerpt("last-question",2);k.block(review,question,0);
        answer=excerpt("last-answer",3);k.block(review,answer,5);
        citations=k.text("",16,INK,false);citations.setTag("sources");
        citations.setLinkTextColor(GREEN);citations.setMovementMethod(LinkMovementMethod.getInstance());
        citations.setVisibility(View.GONE);k.block(review,citations,5);
        k.block(root,review,8);

        draft=k.edit("draft","かな・英数字で入力",Book.PHONE_LIMIT);
        draft.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        draft.setMinLines(2);draft.setMaxLines(5);draft.setGravity(Gravity.START|Gravity.TOP);
        draft.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int n,int c){}
            public void onTextChanged(CharSequence s,int a,int n,int c){}
            public void afterTextChanged(Editable e){inputState();}
        });
        k.block(root,draft,8);
        inputHint=k.note("");inputHint.setTag("input-hint");k.block(root,inputHint,6);
        LinearLayout actions=k.row();
        demo=k.button("demo","デモを試す",PALE,GREEN,()->send(true));
        send=k.button("send","エコー送信",GREEN,WHITE,()->send(false));
        k.cell(actions,demo,1,0);k.cell(actions,send,1.2f,8);k.block(root,actions,10);

        LinearLayout links=k.row();
        hand=k.button("manual","手動で対話",PAPER,GREEN,()->panels.manual());
        service=k.button("service","AI 接続",PALE,GREEN,()->{if(relay!=null)disarm();else plan.open();});
        Button help=k.button("help","使い方",PAPER,GREEN,()->panels.help());
        k.cell(links,hand,1.25f,0);k.cell(links,service,1,3);k.cell(links,help,.86f,3);
        k.block(root,links,4);
    }
    private TextView excerpt(String tag,int lines) {
        TextView text=kit.text("",16,INK,false);
        text.setTag(tag);text.setMaxLines(lines);text.setEllipsize(TextUtils.TruncateAt.END);
        text.setOnClickListener(v->panels.detail(selected));
        return text;
    }
    private void configureInput(boolean answer){
        draft.setHint(answer?"回答を貼り付けるか入力":"かな・英数字で入力");
        draft.setFilters(new InputFilter[]{new InputFilter.LengthFilter(answer?Book.ANSWER_LIMIT:Book.PHONE_LIMIT)});
    }
    private void syncManual(Book.Turn pending){
        if(pending!=null&&!pending.ticket.equals(replyTarget)){
            manual=true;replyTarget=pending.ticket;
            parked=pending.usb?draft.getText().toString():"";
            configureInput(true);draft.setText("");
        }else if(pending==null&&replyTarget!=null){
            replyTarget=null;configureInput(false);
            draft.setText(parked);parked="";draft.setSelection(draft.length());
        }
    }
    private void inputState(){
        if(send==null)return;
        int length=draft.length();
        boolean answer=replyTarget!=null;
        boolean available=book!=null&&!working&&!book.fault()&&(answer||(!book.waiting()&&!usb.busy()));
        send.setEnabled(available&&length>0&&!draft.getText().toString().trim().isEmpty()&&(relay==null||relay.available()));
        draft.setEnabled(!working);
        boolean pbPanel=profile.supportsK2() && usb.busy() && !answer;
        draft.setVisibility(pbPanel?View.GONE:View.VISIBLE);
        if(pbPanel) {
            String context=manual?"手動回答は質問を受け取ったら入力できます。":
                    relay!=null?(book.waiting()?"WAIT が出たら 5 で回答を確認します。":
                    relay.remaining()>0?"プランへの送信はあと "+relay.remaining()+" 回です。":"新しい質問は USB 切断 → AI 終了 → AI 接続で再設定します。") :
                    usbTesting?profile.terminal()+" で TEST を送ると長文、それ以外はエコーです。":profile.terminal()+" に入力した文字をそのまま返します。";
            if(relay!=null&&!relay.receipt().isEmpty())context=relay.receipt()+"\n"+context;
            inputHint.setText(context+"\n1 質問　3 最新　2 次頁　8 前頁　7 再受信\n4・6 履歴　9 ページ情報　0 終了\nスマホの表示は最後に通信したページです。");
            return;
        }
        String note=manual?"手動対話 ・ 自動送信なし":relay==null?"エコーは端末内で動きます":"プランを使用 ・ あと "+relay.remaining()+" 回";
        inputHint.setText((answer?"確認後に回答を保存します":usb.busy()?"USB 通信中はポケコンから入力":note)+"　"+length+(answer?" / 2048":" / 512"));
    }
    private void send(boolean isDemo){
        if(working||book==null)return;
        Book.Turn pending=book.pendingManual();
        if(pending!=null){
            if(isDemo)panels.copyQuestion(pending);
            else if(pending.ticket.equals(replyTarget))panels.confirmAnswer(pending,draft.getText().toString());
            return;
        }
        if(usb.busy()||book.waiting())return;
        if(!isDemo && relay!=null){
            final DirectClient sessionAtPrompt=relay;
            new AlertDialog.Builder(this).setTitle("ChatGPT プランを使用しますか")
                    .setMessage(relay.label+"\n\n"+relay.disclosure())
                    .setNegativeButton("取消",null).setPositiveButton("送信",(d,w)->{if(relay==sessionAtPrompt&&relay.available()&&foreground)submit(false);}).show();
        } else submit(isDemo);
    }
    private void submit(boolean isDemo) {
        final Book target=book;
        final String text=draft.getText().toString();
        final String key=target.ticket(false);
        final Profile display=profile;
        final Book.Relay gateway=relay;
        final Book.Mode kind=manual?Book.Mode.MANUAL:gateway==null?Book.Mode.ECHO:Book.Mode.RELAY;
        notice(null);
        InputMethodManager ime=(InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
        if(ime!=null)ime.hideSoftInputFromWindow(draft.getWindowToken(),0);
        work(()->{
            if(isDemo){
                Wire.Frame a=new Protocol(display,target,false,Book.Mode.DEMO,null,null).demoQuestion();
                if(a.op!='A')throw new Book.Problem(a.body,"デモを保存できませんでした。会話の容量を確認してください");
                return target.find(a.ticket);
            }
            return target.submit(key,text,false,kind,gateway,display);
        },turn->{
            if(!isDemo&&kind!=Book.Mode.MANUAL&&draft.getText().toString().equals(text))draft.setText("");
            selected=target.size()-1;page=1;visibleCount=target.size();render();
        });
    }
    void finishAnswer(Book.Turn pending,String answer) {
        if(book==null||book.pendingManual()!=pending||working)return;
        Book target=book;
        work(()->target.resolveManual(pending.ticket,answer),done->{
            selected=target.size()-1;page=1;notice(null);render();
        });
    }
    private void choose(int i) {
        if(book==null||i<0||i>=book.size())return;
        selected=i;
        Integer savedPage=places.get(book.at(selected).ticket);
        page=savedPage==null?1:savedPage;
        render();
    }
    private void turnPage(int delta) {
        if(selected<0)return;
        page+=delta;render();
        places.put(book.at(selected).ticket,page);
    }
    private void dataChanged(){
        if(!alive||book==null)return;
        if(book.size()!=visibleCount) {visibleCount=book.size();selected=visibleCount-1;page=1;}
        render();
    }
    private void viewed(String id,int number) {
        runOnUiThread(()->{
            if(!alive||!usb.busy()||book==null)return;
            for(int i=book.size()-1;i>=0;i--) {
                if(book.at(i).ticket.equals(id)) {selected=i;page=number;places.put(id,number);render();return;}
            }
        });
    }
    private static SpannableStringBuilder field(String label,String text){
        SpannableStringBuilder value=new SpannableStringBuilder(label);
        value.setSpan(new StyleSpan(Typeface.BOLD),0,label.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        value.setSpan(new ForegroundColorSpan(GREEN),0,label.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return value.append(" ").append(text);
    }

    // Only the actual answer may contain citation links. A marker typed in a question is plain text.
    private void showReview(Book.Turn t,String kind,String status){
        reviewHeader.setVisibility(View.VISIBLE);
        if(relay!=null&&t.state==Book.State.DONE&&t.sources.isEmpty()&&relay.noSearch(book.id,t.ticket))
            kind+=" ・ 検索なし";
        origin.setText(kind+(t.sources.isEmpty()?"":" ・ Web 検索")+(status.isEmpty()?"":"\n"+status));
        origin.setTextColor(status.isEmpty()?SECONDARY:DANGER);
        boolean hasQuestion=Kana.hasQuestion(t.question);
        question.setVisibility(hasQuestion?View.VISIBLE:View.GONE);
        question.setText(hasQuestion?field("Q:",t.question):"");question.setTextColor(INK);
        boolean plain=t.state==Book.State.DONE && t.sources.isEmpty();
        answer.setText(plain?field("A:",t.answer):"");
        answer.setVisibility(plain?View.VISIBLE:View.GONE);
        if(t.sources.isEmpty()){citations.setText("");citations.setVisibility(View.GONE);return;}
        SpannableStringBuilder text=field("A:",t.answer);
        int start=text.length()-t.answer.length();
        for(int j=0;j<t.sources.size();j++){
            Source s=t.sources.get(j);
            String marker="["+(j+1)+"]";
            for(int pos=t.answer.indexOf(marker);pos>=0;pos=t.answer.indexOf(marker,pos+marker.length()))
                sourceLink(text,start+pos,start+pos+marker.length(),s);
            text.append("\n");int at=text.length();
            text.append(marker).append(" ").append(s.host).append(" ↗");
            sourceLink(text,at,text.length(),s);
        }
        citations.setText(text);citations.setVisibility(View.VISIBLE);
    }
    private void sourceLink(SpannableStringBuilder text,int start,int end,Source source){
        text.setSpan(new ClickableSpan(){
            @Override public void updateDrawState(TextPaint paint){
                super.updateDrawState(paint);paint.setFakeBoldText(true);
            }
            @Override public void onClick(View view){
                if(!foreground||book==null||book.waiting()){toast("回答が届いてから開いてください。");return;}
                new AlertDialog.Builder(MainActivity.this).setTitle(source.host+" を開きますか")
                    .setMessage("外部のサイトです。ブラウザーに移ると USB と自動対話が終了します。\n\n"+source.url)
                    .setNegativeButton("取消",null).setPositiveButton("開く",(d,w)->{
                        if(foreground&&book!=null&&!book.waiting())PlanHub.source(MainActivity.this,source);
                    }).show();
            }
        },start,end,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }
    void render(){
        if(!alive||root==null)return;
        boolean ready=book!=null&&!working;
        boolean available=ready&&!usb.busy()&&!book.waiting();
        Book.Turn pending=book==null?null:book.pendingManual();
        syncManual(pending);
        boolean answering=pending!=null;
        mode.setText(answering?"手動対話  /  回答待ち":manual?"手動対話  /  自動送信なし":
                relay==null?"端末内の会話  /  AI オフ":ready&&book.waiting()?
                (usb.busy()?"AI 回答待ち  /  WAIT は 5 で確認":"AI 回答を待っています…"):relay.remaining()>0?"ChatGPT プラン使用中  /  "+relay.label:"プラン送信の受付終了");
        if(relay!=null){
            mode.append(relay.history>0?"\n履歴送信オン ・ 同じ会話と入力元の直近 "+relay.history+" 往復まで":"\n履歴送信オフ ・ この質問だけ");
            mode.append(relay.web?"\nWeb 検索オン ・ 必要なときだけ検索":"\nWeb 検索オフ");
        }
        mode.setTextColor(relay==null?GREEN:DANGER);
        hand.setText(answering?"質問を取消":manual?"エコーに戻る":"手動で対話");
        hand.setEnabled((available||ready&&answering)&&relay==null);
        usage.setVisibility(relay!=null?View.VISIBLE:View.GONE);
        usage.setEnabled(!usb.busy()&&available);
        main.removeCallbacks(planTick);
        if(relay!=null&&relay.remaining()>0&&foreground)main.postDelayed(planTick,15000);
        service.setText(relay!=null?"AI 終了":"AI 接続");
        service.setEnabled(available&&!manual);
        if(plan.busy)service.setText("認証状況");
        usbButton.setText(usb.busy()?usb.stopping()?"切断中…":"USB 切断":"USB 接続");
        usbButton.setEnabled((available||usb.busy())&&!usb.stopping());
        session.setEnabled(available);create.setEnabled(available);model.setEnabled(available);
        demo.setText(answering?"質問を表示":"デモを試す");
        demo.setEnabled(ready&&answering||available&&relay==null&&!book.fault());
        send.setText(answering?"回答を確認":manual?"質問を確定":relay==null?"エコー送信":"AI に送信");
        model.setText(needsModel?"機種を選び直してください（仮表示 32×4） ▾":profile.name()+"　"+profile.cols+"×"+profile.rows+"　"+profile.encoding()+(usb.busy()?"":"  ▾"));
        inputState();

        if(book==null)return;
        session.setText("会話　"+book.name+"  ▾");
        int count=book.size();
        older.setEnabled(selected>0);newer.setEnabled(selected+1<count);
        int pages=0;
        if(selected<0 || selected>=count){
            page=0;screen.show(profile,profile.sample());
            reviewHeader.setVisibility(View.GONE);
            citations.setText("");citations.setVisibility(View.GONE);
            answer.setText("");answer.setVisibility(View.GONE);question.setVisibility(View.VISIBLE);
            question.setText(relay!=null&&usb.busy()&&profile.supportsK2()?profile.terminal()+" で質問を送信します。WAIT が出たら 5 で確認。":relay!=null?"質問を入力するか、USB 接続でポケコンを使えます。":manual?"質問を確定し、「質問を表示」でコピーします。":"「デモを試す」でページ送りを体験できます。");
            question.setTextColor(SECONDARY);
            turnInfo.setText("履歴なし");
        }else{
            Book.Turn t=book.at(selected);
            Kana.Pages p=Kana.turn(profile,t);
            pages=p.count;page=Math.max(1,Math.min(page,pages));
            String[] lines;
            if(t.state==Book.State.DONE) {
                Protocol preview=new Protocol(profile,book,t.usb,t.mode,null,null);
                lines=preview.preview(t.ticket,page);
            } else {
                lines=new String[profile.rows];for(int i=0;i<lines.length;i++)lines[i]=p.text(page,i+1);
            }
            screen.show(profile,lines);
            turnInfo.setText("対話 "+(selected+1)+" / "+count);
            String kind=(t.usb?"USB":"スマホ")+" ・ "+(t.mode==Book.Mode.RELAY?"AI":
                    t.mode==Book.Mode.MANUAL?"手動":t.mode==Book.Mode.DEMO?"デモ":"エコー");
            String status=t.state==Book.State.CANCELLED?"取消済み":t.state==Book.State.FAILED?
                    (t.mode==Book.Mode.RELAY?(t.usb?"USB から質問を受付済み。":"質問を保存済み。")+"AI 回答を確認できません。自動再送なし":"回答を確認できません。自動再送なし"):
                    t.state==Book.State.PENDING?(t.mode==Book.Mode.MANUAL?"手動回答待ち":"応答待ち"):
                    p.questionOmitted?"表示上限のためポケコンには回答だけを表示します":
                    p.onPhone?"ポケコンで表せない回答です。［全文を見る］で確認できます":
                    p.replacements>0?"表示外 "+p.replacements+" 字を ? に置換。［全文を見る］で確認できます":
                    p.adapted?"ポケコン用に表記を調整。［全文を見る］で確認できます":"";
            if(t.mode==Book.Mode.RELAY&&t.answer.endsWith(PocketText.SHORTENED))
                status="長文のため末尾を省略"+(status.isEmpty()?"":" ・ "+status);
            showReview(t,kind,status);
        }
        position.setText(pages==0?"表示見本":page+" / "+pages);previous.setEnabled(page>1);next.setEnabled(page<pages);
        if(book.fault())notice("保存に失敗しました。自動再送はしません");
    }
    private boolean usbTesting;
    void connect(UsbLink.Item item,int baud,boolean flow,Wire.End end,int delay,boolean demoMode){
        if(needsModel||!profile.hasTerminal()||!foreground||working||book.waiting()||usb.busy())return;
        if(relay!=null&&!relay.available()){notice("送信の上限または期限です。AI 終了後に接続を設定してください。");return;}
        Protocol host=new Protocol(profile,book,true,manual?Book.Mode.MANUAL:relay!=null?Book.Mode.RELAY:demoMode?Book.Mode.DEMO:Book.Mode.ECHO,relay,this::viewed);
        usbTesting=demoMode && relay==null && !manual;
        usb.start(item,profile.model,baud,flow,end,delay,host);render();
    }
    @Override public void permission(boolean ok){panels.permitted(ok);}
    @Override public void status(String message){
        if(!alive)return;
        root.setKeepScreenOn(usb.busy()&&!usb.stopping());
        usbInfo.setText(message);usbInfo.setVisibility(View.VISIBLE);
        if(!usb.busy())render();
        else usbButton.setEnabled(!usb.stopping());
    }
    boolean planAvailable(){return alive&&foreground&&book!=null&&!working&&!usb.busy()&&!manual&&relay==null&&!book.waiting();}
    void showPlan(){settings.show();}
    void showPlanWelcome(){settings.welcome();}
    boolean openBrowser(String address){return alive&&foreground&&PlanHub.browser(this,address);}
    void planError(String error){runOnUiThread(()->{if(alive)notice("直近の AI 処理　"+error);});}
    void disarm(){
        if(relay!=null){relay.close();relay=null;render();}
    }
    void notice(String msg){notice.setText(msg);notice.setVisibility(msg==null?View.GONE:View.VISIBLE);}
    void toast(String text){Toast.makeText(this,text,Toast.LENGTH_LONG).show();}
}
