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
    volatile DirectClient relay;
    private PlanHub plan;
    private PlanPanel settings;
    private Button usage;
    private final Handler main=new Handler(Looper.getMainLooper());
    private boolean checkQueued;
    private final Runnable planTick=()->{checkQueued=false;checkSession();};
    private int slot=-1;
    private volatile boolean resumed,consented,fullScreen;
    private volatile UsbLink.Item authorizedPort;
    private final UsbApproval approval=new UsbApproval(this);
    private boolean initial=true;
    private final Map<Integer,Map<String,String>> localDrafts=new HashMap<>();
    private Panels panels;
    private LinearLayout root;
    private PocketScreen screen;
    private LinearLayout reviewHeader,history,controls,review,actions;
    private Button diagnostics,signIn,usageLimit,explain;
    private TextView connection;
    private TextView origin,answer,citations;
    private TextView mode,notice,position,turnInfo,question,inputHint,usbInfo;
    private Button session,create,model,older,newer,previous,next,send,demo,usbButton,service,hand;
    private EditText draft;
    private int selected=-1, page=1, visibleCount;
    private boolean working,alive,foreground;
    private Map<String,String> drafts;
    private final Map<String,Integer> places=new HashMap<>();
    private final Runnable refresh=this::dataChanged;
    private Bundle saved;
    private String shared;
    boolean manual;
    private String replyTarget,parked="";

    @Override protected void onCreate(Bundle state) {
        // Do not open a previous book, the vault or an incoming share until accepted.
        consented=PrivacyNotice.accepted(this);
        super.onCreate(consented?state:null);
        alive=true;saved=consented?state:null;
        kit=new Kit(this);
        if(consented)prepare();else PrivacyNotice.first(this);
    }
    void page(ScrollView scroll){
        if(Build.VERSION.SDK_INT>=35){
            scroll.setOnApplyWindowInsetsListener((v,insets)->{
                android.graphics.Insets i=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
                v.setPadding(i.left,i.top,i.right,i.bottom);return insets;
            });
        }
        setContentView(scroll);
    }
    boolean consentGiven(){return consented&&alive&&!isFinishing()&&PrivacyNotice.accepted(this);}
    void acceptNotice(){
        if(consented||!resumed||!alive||isFinishing())return;
        if(!PrivacyNotice.set(this,true)){toast("同意を保存できませんでした。空き容量を確認してください。");return;}
        consented=true;prepare();plan.attach(this);
    }
    void declineNotice(){
        setIntent(new Intent());shared=null;finishAndRemoveTask();
    }
    boolean canWithdraw(){return plan!=null&&!plan.busy&&!working;}
    void withdrawNotice(){
        if(!canWithdraw())return;
        consented=false;leaveSession();plan.detach(this);
        if(!PrivacyNotice.set(this,false))toast("同意の取り消しを保存できませんでした。端末の空き容量を確認してください。");
        declineNotice();
    }
    private void prepare(){
        plan=((KanaApp)getApplication()).hub();
        settings=new PlanPanel(this,plan);
        TextView opening=kit.text("会話を開いています…",16,GREEN,true);
        opening.setGravity(Gravity.CENTER);setContentView(opening);
    }
    void storageFailure(){
        LinearLayout column=kit.column();
        kit.block(column,kit.text("認証記録を開けません。端末のロックと空き容量を確認してください。保存した会話は削除しません。",16,INK,false),32);
        kit.block(column,kit.secondary("retry-local","開き直す",()->plan.start(PlanHub.Task.LOCAL)),12);
        kit.block(column,kit.secondary("notice","データの扱い",()->PrivacyNotice.show(this)),6);
        page(kit.scroll(column));
    }
    void selectShelf(int chosen){
        if(chosen==slot){render();return;}
        if(!consentGiven()||!resumed)return;
        if(shelf!=null){
            leaveSession();settings.close();panels.background();
            if(book!=null)drafts.put(book.id,draft.getText().toString());
            if(shelf.observer==refresh)shelf.observer=null;
            usb.dispose();
        }
        slot=chosen;working=false;manual=false;replyTarget=null;parked="";
        selected=-1;page=1;visibleCount=0;places.clear();book=null;send=null;
        drafts=localDrafts.computeIfAbsent(slot,i->new HashMap<>());
        if(saved!=null&&saved.getInt("slot",0)!=slot)saved=null;
        prefs=getSharedPreferences(Shelf.prefs(slot),MODE_PRIVATE);
        shelf=((KanaApp)getApplication()).shelf(slot);
        shelf.observer=refresh;
        // Do not reinterpret an old preference as a picker index or as another connector.
        int id;
        try {id=prefs.getInt("model",Profile.PB1000);} catch(ClassCastException bad){id=-1;}
        needsModel=Profile.position(id)<0;
        profile=needsModel?Profile.preset(Profile.PB1000):profileFor(id);
        usb=new UsbLink(this,this);panels=new Panels(this);
        build();
        if(initial){
            if(saved==null)receive(getIntent());else shared=saved.getString("share");
            setIntent(new Intent());initial=false;
        }else shared=null;
        work(shelf::current,this::activate);
    }
    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if(!consentGiven()||initial){setIntent(i);return;}
        if(Intent.ACTION_SEND.equals(i.getAction())){
            if(relay!=null||approval.waiting())leaveSession();
            if(plan.busy){toast("認証後にもう一度共有してください。");return;}
            receive(i);offerShare();
        }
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
        if(shared==null||book==null||!resumed||!consentGiven()||plan.busy)return;
        String proposed=shared; shared=null;
        Book original=book;Book.Turn forTurn=book.pendingManual();
        int limit=forTurn==null?Book.PHONE_LIMIT:Book.ANSWER_LIMIT;
        if(proposed.length()>limit){toast("共有は "+limit+" 文字までです");return;}
        new AlertDialog.Builder(this).setTitle(forTurn==null?"共有テキストを下書きに追加":"手動回答の下書きに追加")
                .setMessage("リンク先は開きません。追加後に編集・確認できます。\n\n"+proposed)
                .setNegativeButton("取消",null)
                .setPositiveButton("追加",(d,w)->{
                    if(!consentGiven()||book!=original||book.pendingManual()!=forTurn){toast("質問が変わりました。もう一度確認してください");return;}
                    String old=draft.getText().toString();
                    String combined=old.isEmpty()?proposed:old+"\n"+proposed;
                    if(combined.length()>limit){toast("下書きと合わせて "+limit+" 文字を超えます");return;}
                    draft.setText(combined);draft.setSelection(draft.length());
                }).show();
    }
    @Override protected void onStart(){
        super.onStart();foreground=true;
        if(shelf!=null&&consentGiven())shelf.observer=refresh;
    }
    private void fullScreenState(){
        fullScreen=!isInMultiWindowMode()&&!isInPictureInPictureMode();
        if(!fullScreen&&(relay!=null||approval.waiting()))leaveSession();
    }
    @Override public void onMultiWindowModeChanged(boolean multi,android.content.res.Configuration config){
        super.onMultiWindowModeChanged(multi,config);fullScreenState();
    }
    @Override protected void onResume(){
        super.onResume();resumed=true;fullScreenState();
        if(plan==null)return;
        if(!consentGiven()){declineNotice();return;}
        plan.attach(this);approval.resume();checkSession();dataChanged();offerShare();
    }
    @Override protected void onPause(){
        resumed=false;
        if(plan!=null)plan.detach(this);
        if(!approval.waiting()&&relay!=null&&(authorizedPort!=null||book!=null&&book.waiting()))leaveSession();
        super.onPause();
    }
    @Override protected void onStop(){
        foreground=false;
        if(shelf!=null&&shelf.observer==refresh)shelf.observer=null;
        if(!approval.waiting())leaveSession();
        if(settings!=null)settings.close();
        if(panels!=null)panels.background();
        super.onStop();
    }
    @Override protected void onDestroy(){
        alive=false;resumed=false;
        if(plan!=null)plan.detach(this);
        leaveSession();main.removeCallbacks(planTick);
        if(settings!=null)settings.close();
        if(usb!=null)usb.dispose();
        super.onDestroy();
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        if(request==UsbApproval.REQUEST){approval.result(result);return;}
        super.onActivityResult(request,result,data);
    }
    @Override protected void onSaveInstanceState(Bundle out){
        if(consentGiven()&&book!=null) {
            out.putInt("slot",slot);
            out.putString("book",book.id);out.putString("draft",draft.getText().toString());
            out.putBoolean("manual",manual);out.putString("reply",replyTarget);out.putString("parked",parked);
            out.putInt("turn",selected);out.putInt("page",page);
        }
        if(consentGiven())out.putString("share",shared);
        super.onSaveInstanceState(out);
    }

    interface Done<T> {void accept(T value);}
    <T> void work(Callable<T> job,Done<T> complete) {
        if(working)return;
        working=true;render();
        Shelf origin=shelf;
        shelf.worker.execute(()->{
            try{
                T result=job.call();
                runOnUiThread(()->{
                    if(!consentGiven()||origin!=shelf)return;
                    working=false;complete.accept(result);render();plan.present();
                });
            } catch(Exception e){
                runOnUiThread(()->{
                    if(!consentGiven()||origin!=shelf)return;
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
        k.inset(root,14,10);page(scroll);
        LinearLayout title=k.row();
        k.cell(title,k.text("ポケかな 接続",19,INK,true),1,0);
        service=k.button("service","AI 接続",PALE,GREEN,()->{if(relay!=null)leaveSession();else plan.open();});
        usbButton=k.button("usb","USB 接続",GREEN,WHITE,()->panels.usb());
        k.cell(title,service,0,4);k.cell(title,usbButton,0,6);k.block(root,title,0);
        LinearLayout statusRow=k.row();
        mode=k.text("",13,GREEN,true);mode.setTag("mode");
        k.cell(statusRow,mode,1,0);
        usage=k.button("usage","利用状況 ↗",PAPER,GREEN,this::usageSettings);
        usage.setVisibility(View.GONE);k.cell(statusRow,usage,0,4);
        k.block(root,statusRow,4);
        signIn=k.button("first-login","Continue with ChatGPT",0xff000000,WHITE,()->plan.start(PlanHub.Task.LOGIN));
        signIn.setFilterTouchesWhenObscured(true);signIn.setVisibility(View.GONE);k.block(root,signIn,3);
        notice=k.text("",14,DANGER,true);notice.setTag("notice");
        notice.setVisibility(View.GONE);notice.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        usageLimit=k.button("usage-limit","ChatGPT の利用状況を管理 ↗",GREEN,WHITE,this::usageSettings);
        usageLimit.setVisibility(View.GONE);k.block(root,usageLimit,6);
        explain=k.fold(root,"ai-detail","AI の詳細",notice);
        explain.setVisibility(View.GONE);
        connection=k.note("");connection.setTag("usb-summary");connection.setVisibility(View.GONE);
        k.block(root,connection,1);
        LinearLayout sessions=k.row();
        session=k.secondary("sessions","会話を読込中…",()->{
            if(book==null)work(shelf::current,this::activate);else panels.sessions();
        });
        session.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);session.setMaxLines(1);
        create=k.button("new","＋ 新規",PALE,GREEN,()->panels.create());
        k.cell(sessions,session,1,0);k.cell(sessions,create,0,8);k.block(root,sessions,8);

        LinearLayout device=k.column();k.inset(device,12,10);device.setBackground(k.panel(INK,18,0));
        model=k.button("model","",INK,WHITE,()->panels.profile());
        model.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);k.inset(model,3,2);
        model.setMinimumHeight(k.dp(39));model.setMinHeight(k.dp(39));k.block(device,model,0);
        screen=new PocketScreen(this);k.block(device,screen,3);
        controls=k.row();
        previous=k.button("previous","前ページ",PALE,INK,()->turnPage(-1));
        next=k.button("next","次ページ",PALE,INK,()->turnPage(1));
        position=k.text("",15,WHITE,true);position.setGravity(Gravity.CENTER);position.setTag("page");
        k.cell(controls,previous,1.3f,0);k.cell(controls,position,1,4);k.cell(controls,next,1.3f,4);
        k.block(device,controls,12);k.block(root,device,9);
        history=k.row();
        older=k.secondary("older","前の対話",()->choose(selected-1));
        newer=k.secondary("newer","次の対話",()->choose(selected+1));
        turnInfo=k.text("",13,SECONDARY,true);turnInfo.setTag("turn");turnInfo.setGravity(Gravity.CENTER);
        k.cell(history,older,1,0);k.cell(history,turnInfo,1,4);k.cell(history,newer,1,4);k.block(root,history,9);

        review=k.column();review.setTag("review");review.setBackground(k.panel(WHITE,12,EDGE));k.inset(review,11,4);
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
        draft.setMinLines(1);draft.setMaxLines(5);draft.setGravity(Gravity.START|Gravity.TOP);
        draft.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int n,int c){}
            public void onTextChanged(CharSequence s,int a,int n,int c){}
            public void afterTextChanged(Editable e){inputState();}
        });
        k.block(root,draft,8);
        inputHint=k.note("");inputHint.setTag("input-hint");k.block(root,inputHint,6);
        actions=k.row();
        demo=k.button("demo","デモを試す",PALE,GREEN,()->send(true));
        send=k.button("send","エコー送信",GREEN,WHITE,()->send(false));
        k.cell(actions,demo,1,0);k.cell(actions,send,1.2f,8);k.block(root,actions,10);

        LinearLayout links=k.row();
        hand=k.button("manual","手動で対話",PAPER,GREEN,()->panels.manual());

        Button help=k.button("help","使い方",PAPER,GREEN,()->panels.help());
        k.cell(links,hand,1.15f,0);k.cell(links,help,1,3);
        usbInfo=k.note("");usbInfo.setTag("usb-status");
        diagnostics=k.fold(root,"usb-diagnostics","通信診断",usbInfo);
        diagnostics.setVisibility(View.GONE);k.block(root,links,1);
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
        boolean available=book!=null&&!working&&!plan.busy&&!book.fault()&&(answer||(!book.waiting()&&!usb.busy()));
        send.setEnabled(available&&length>0&&!draft.getText().toString().trim().isEmpty()&&(relay==null||relay.available()));
        draft.setEnabled(!working&&!plan.busy);
        boolean pbPanel=profile.supportsK2() && usb.busy() && !answer;
        draft.setVisibility(pbPanel?View.GONE:View.VISIBLE);
        actions.setVisibility(pbPanel?View.GONE:View.VISIBLE);
        demo.setVisibility(relay==null?View.VISIBLE:View.GONE);
        if(pbPanel) {
            String context=manual?"質問が届いたらここで回答できます。":
                    relay!=null?(book.waiting()?"WAIT が出たら 5 で確認":
                    relay.remaining()>0?"1 質問　3 最新　2・8 ページ　4・6 履歴":"新しい質問は［AI 終了］後にもう一度接続してください。") :
                    usbTesting?"TEST で長文、ほかはエコーです。":"ポケコンに入力した文字をそのまま返します。";
            if(relay!=null&&!relay.receipt().isEmpty()&&!book.waiting())context=relay.receipt()+"\n"+context;
            inputHint.setText(context);
            return;
        }
        String note=manual?"手動対話":relay==null?"端末内でエコー":"質問";
        inputHint.setText((answer?"確認後に回答を保存します":usb.busy()?"USB 通信中はポケコンから入力":note)+"　"+length+(answer?" / 2048":" / 512"));
    }
    private void send(boolean isDemo){
        if(working||book==null||!consentGiven()||plan.busy)return;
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
                        if(resumed&&consentGiven()&&book!=null&&!book.waiting()){leaveSession();PlanHub.source(MainActivity.this,source);}
                    }).show();
            }
        },start,end,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }
    void render(){
        if(!alive||root==null)return;
        boolean ready=book!=null&&!working&&!plan.busy&&!approval.waiting();
        boolean available=ready&&!usb.busy()&&!book.waiting();
        Book.Turn pending=book==null?null:book.pendingManual();
        syncManual(pending);
        boolean answering=pending!=null;
        PlanAccount.View registration=plan.account.view();
        boolean first=available&&!manual&&relay==null&&!registration.registered&&book.size()==0;
        Plan.Action action=relay==null?Plan.Action.NONE:relay.action();
        boolean limited=action.usage();
        if(action!=Plan.Action.NONE){
            mode.setText("AI 停止 ・ "+action.summary);
        }else if(relay!=null){
            String phase=book!=null&&book.waiting()?"回答待ち":relay.remaining()>0?"あと "+relay.remaining()+" 回":"受付終了";
            mode.setText("ChatGPT プラン使用中 ・ "+phase+"\n"+relay.label
                    +" ・ "+(relay.history>0?"履歴 "+relay.history+" 往復":"履歴オフ")+" ・ Web "+(relay.web?"オン":"オフ"));
        }else{
            String login=registration.expired?"再ログインが必要":!registration.logged?"未ログイン":
                    !registration.allowed?"プラン未許可":"ログイン済み";
            mode.setText(answering?"手動対話 ・ 回答待ち":manual?"手動対話 ・ 自動送信なし":
                    plan.busy?"AI 設定を確認中…":first?"AI オフ ・ ログインは任意です。OpenAI の認証画面が開きます。":
                    "AI オフ ・ "+login);
        }
        mode.setTextColor(action!=Plan.Action.NONE?DANGER:relay==null?GREEN:INK);
        hand.setText(answering?"質問を取消":manual?"エコーに戻る":"手動で対話");
        hand.setEnabled((available||ready&&answering)&&relay==null);
        hand.setVisibility(relay==null&&(!usb.busy()||answering)?View.VISIBLE:View.GONE);
        usage.setVisibility(relay!=null&&!limited?View.VISIBLE:View.GONE);
        usageLimit.setVisibility(limited?View.VISIBLE:View.GONE);
        usage.setEnabled(book!=null&&!book.waiting()&&!working);
        // Rendering, history reads and repeated status checks are not new questions.
        // Never let a burst of USB polls postpone the inactivity check.
        if(relay!=null&&resumed&&!checkQueued){
            checkQueued=main.postDelayed(planTick,Math.min(15000,relay.idleMillisLeft()));
        }
        service.setText(plan.busy?"認証状況":relay!=null?"AI 終了":"AI 接続");
        service.setEnabled(relay!=null||plan.busy||(available&&!manual));
        signIn.setVisibility(first?View.VISIBLE:View.GONE);
        service.setVisibility(first||manual?View.GONE:View.VISIBLE);
        usbButton.setText(usb.busy()?usb.stopping()?"切断中…":"USB 切断":"USB 接続");
        usbButton.setEnabled((usb.busy()||available&&(relay==null||relay.available()))&&!usb.stopping());
        session.setEnabled(available);create.setEnabled(available);model.setEnabled(available);
        demo.setText(answering?"質問を表示":"デモを試す");
        demo.setEnabled(ready&&answering||available&&relay==null&&!book.fault());
        send.setText(answering?"回答を確認":manual?"質問を確定":relay==null?"エコー送信":"AI に送信");
        model.setText(needsModel?"機種を選び直してください（仮表示 32×4） ▾":"機種　"+profile.name()+"　"+profile.cols+"×"+profile.rows+(profile.supportsK2()?"":"　"+profile.encoding())+(usb.busy()?"":"  ▾"));
        inputState();

        if(book==null)return;
        session.setText("会話　"+book.name+"  ▾");
        int count=book.size();
        history.setVisibility(count>1?View.VISIBLE:View.GONE);
        review.setVisibility(count>0?View.VISIBLE:View.GONE);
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
            if(pages==1&&profile.supportsK2()&&status.isEmpty()&&t.sources.isEmpty()
                    &&(t.mode==Book.Mode.RELAY||t.mode==Book.Mode.MANUAL)){
                question.setVisibility(View.GONE);answer.setVisibility(View.GONE);
            }
        }
        controls.setVisibility(pages>1?View.VISIBLE:View.GONE);
        position.setText(pages==0?"表示見本":page+" / "+pages);previous.setEnabled(page>1);next.setEnabled(page<pages);
        if(book.fault())notice("保存に失敗しました。自動再送はしません");
    }
    private boolean usbTesting;
    boolean inFront(){return resumed&&alive&&consentGiven();}
    boolean mayArm(UsbLink.Item item){
        return inFront()&&fullScreen&&!manual&&book!=null&&relay!=null&&relay.available()
                &&!working&&!book.waiting()&&!plan.busy&&!usb.busy()&&usb.permitted(item);
    }
    void connect(UsbLink.Item item,int baud,boolean flow,Wire.End end,int delay,boolean demoMode,DirectClient agreed){
        if(needsModel||!profile.hasTerminal()||!inFront()||working||plan.busy||book.waiting()||usb.busy()||agreed!=relay)return;
        if(relay!=null){
            if(!fullScreen){notice("USB で AI を使うときはアプリを全画面にしてください。");return;}
            if(!relay.available()){notice("送信の上限または期限です。AI 終了後に接続を設定してください。");return;}
            approval.request(item,()->{
                authorizedPort=item;
                startConnection(item,baud,flow,end,delay,false);
            });
        }else startConnection(item,baud,flow,end,delay,demoMode);
    }
    private void startConnection(UsbLink.Item item,int baud,boolean flow,Wire.End end,int delay,boolean demoMode){
        if(relay!=null&&authorizedPort!=item)return;
        Protocol host=new Protocol(profile,book,true,manual?Book.Mode.MANUAL:relay!=null?Book.Mode.RELAY:demoMode?Book.Mode.DEMO:Book.Mode.ECHO,relay,this::viewed);
        usbTesting=demoMode&&relay==null&&!manual;
        usbInfo.setVisibility(View.GONE);diagnostics.setText("通信診断  ▾");
        usb.start(item,profile.model,baud,flow,end,delay,host);render();
    }
    @Override public void permission(boolean ok){panels.permitted(ok);}
    @Override public void invalidated(){
        if(approval.waiting()||relay!=null)leaveSession();
    }
    @Override public void status(String message){
        if(!alive)return;
        if((!usb.busy()||usb.stopping())&&authorizedPort!=null)disarm();
        root.setKeepScreenOn(usb.busy()&&!usb.stopping());
        usbInfo.setText(message);
        if(!usb.busy()){
            usbInfo.setVisibility(View.GONE);
            diagnostics.setText("通信診断  ▾");
        }
        diagnostics.setVisibility(View.VISIBLE);
        String state=message.contains("要求待ち")?"要求待ち":message.contains(" bps / ")?"通信中":message.split("\n",2)[0];
        if(!usb.busy()||usb.stopping())state=message.split("\n",2)[0];
        else state="USB ・ "+state;
        connection.setText(state);connection.setVisibility(View.VISIBLE);
        if(!usb.busy())render();else usbButton.setEnabled(!usb.stopping());
    }
    boolean planAvailable(){return inFront()&&book!=null&&!working&&!usb.busy()&&!manual&&relay==null&&!book.waiting();}
    void showPlan(){settings.show();}
    boolean openBrowser(String address){return inFront()&&PlanHub.browser(this,address);}
    private void usageSettings(){
        if(book==null||book.waiting()||!inFront())return;
        if(relay!=null&&relay.action().usage()){
            leaveSession();openBrowser(Plan.USAGE);return;
        }
        new AlertDialog.Builder(this).setTitle("ChatGPT の設定を開きますか")
            .setMessage("ブラウザーに移ると USB と自動対話が終了します。")
            .setNegativeButton("取消",null).setPositiveButton("開く",(d,w)->{leaveSession();openBrowser(Plan.USAGE);}).show();
    }
    void enablePlan(Plan.Model model,int budget,int history,boolean web){
        PlanAccount.View v=plan.account.view();
        if(!planAvailable()||plan.busy||!v.allowed||slot!=v.slot||!plan.choices.contains(model))return;
        if(!fullScreen||!approval.unlocked(false)){
            toast("画面のロックを解除し、全画面で開始してください。");return;
        }
        final long generation=v.generation;
        final Book chosen=book;
        final DirectClient[] created=new DirectClient[1];
        created[0]=new DirectClient(plan.account,model,budget,history,web,
                message->planError(created[0],message),generation,SystemClock::elapsedRealtimeNanos,plan.network,
                fromUsb->{
                    if(!resumed||!fullScreen||!consented||relay!=created[0]||book!=chosen
                            ||plan.account.view().generation!=generation||!approval.unlocked(fromUsb))return false;
                    return fromUsb?usb.carrying(authorizedPort):authorizedPort==null&&!usb.busy();
                });
        prefs.edit().putString("plan-model",model.slug).apply();
        relay=created[0];settings.close();notice(null);render();
    }
    void planError(String message){planError(relay,message);}
    private void planError(DirectClient source,String message){
        runOnUiThread(()->{
            if(alive&&source!=null&&relay==source){
                plan.report(source,message);notice("直近の AI 処理　"+message);
                if(source.action()!=Plan.Action.NONE){
                    explain.setVisibility(View.VISIBLE);notice.setVisibility(View.GONE);
                }
                render();
            }
        });
    }
    void leaveSession(){
        approval.cancel();
        disarm();
        if(usb!=null&&usb.busy()&&!usb.stopping())usb.disconnect();
    }
    private void checkSession(){
        if(!resumed||relay==null)return;
        if(relay.expired()||!approval.unlocked(authorizedPort!=null)){
            leaveSession();notice("画面ロックまたは 15 分間の無操作で AI を停止しました。");
        }else render();
    }
    void disarm(){
        authorizedPort=null;main.removeCallbacks(planTick);checkQueued=false;
        if(relay!=null){DirectClient old=relay;relay=null;old.close();render();}
    }
    void notice(String msg){
        if(notice==null)return;
        explain.setVisibility(View.GONE);explain.setText("AI の詳細  ▾");
        notice.setText(msg);notice.setVisibility(msg==null?View.GONE:View.VISIBLE);
    }
    void toast(String text){Toast.makeText(this,text,Toast.LENGTH_LONG).show();}
}
