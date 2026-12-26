package dev.kanalink.pocket;

import android.content.*;
import android.content.res.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.*;
import android.text.InputFilter;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;

final class Kit {
    static final int INK=0xff173538, SECONDARY=0xff516867, PAPER=0xfff3f5f1, WHITE=0xffffffff,
            GREEN=0xff00665c, PALE=0xffd9eae3, EDGE=0xffcad8d3, DANGER=0xff943919, PEACH=0xffffe3d1,
            LCD=0xffd5e5bd, DIM=0xff829490;
    final Context context;
    Kit(Context c){context=c;}
    int dp(float d){return Math.round(d*context.getResources().getDisplayMetrics().density);}
    void inset(View view,int h,int v){view.setPadding(dp(h),dp(v),dp(h),dp(v));}

    LinearLayout column(){LinearLayout x=new LinearLayout(context);x.setOrientation(LinearLayout.VERTICAL);return x;}
    LinearLayout row(){LinearLayout x=new LinearLayout(context);x.setGravity(Gravity.CENTER_VERTICAL);return x;}
    void block(LinearLayout root,View child,int gap){
        LinearLayout.LayoutParams l=new LinearLayout.LayoutParams(-1,-2);l.topMargin=dp(gap);root.addView(child,l);
    }
    void cell(LinearLayout row,View child,float weight,int gap){
        LinearLayout.LayoutParams l=new LinearLayout.LayoutParams(weight>0?0:-2,-2,weight);
        l.leftMargin=dp(gap);row.addView(child,l);
    }
    GradientDrawable panel(int color,int radius,int outline) {
        GradientDrawable bg=new GradientDrawable();
        bg.setColor(color);bg.setCornerRadius(dp(radius));
        if(outline!=0)bg.setStroke(Math.max(1,dp(1)),outline);
        return bg;
    }
    TextView text(String value,float sp,int color,boolean bold){
        TextView t=new TextView(context);
        t.setText(value);t.setTextSize(TypedValue.COMPLEX_UNIT_SP,sp);t.setTextColor(color);
        t.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));
        t.setIncludeFontPadding(false);t.setLineSpacing(dp(2),1f);
        return t;
    }
    TextView note(String msg) {return text(msg,13,SECONDARY,false);}
    Button button(String tag,String label,int bg,int fg,Runnable action) {
        Button b=new Button(context);
        b.setTag(tag);b.setText(label);b.setAllCaps(false);b.setLetterSpacing(0);
        b.setMinWidth(0);b.setMinimumWidth(0);b.setMinHeight(dp(46));b.setMinimumHeight(dp(46));
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP,14);b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setMaxLines(2);b.setEllipsize(TextUtils.TruncateAt.END);
        b.setStateListAnimator(null); b.setBackgroundTintList(null);
        StateListDrawable states=new StateListDrawable();
        states.addState(new int[]{-android.R.attr.state_enabled},panel(0xffe4eae6,12,0));
        states.addState(new int[]{},panel(bg,12,bg==WHITE?EDGE:0));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x3891aca0),states,null));
        b.setTextColor(new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},new int[]{}},new int[]{0xff6c7f7c,fg}));
        b.setGravity(Gravity.CENTER);inset(b,10,7);
        b.setOnClickListener(v->action.run());
        return b;
    }
    Button secondary(String tag,String label,Runnable click){return button(tag,label,WHITE,INK,click);}
    Button fold(LinearLayout host,String tag,String label,View details){
        details.setVisibility(View.GONE);
        Button toggle=button(tag,label+"  ▾",PAPER,GREEN,()->{});
        toggle.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        toggle.setOnClickListener(v->{
            boolean expand=details.getVisibility()!=View.VISIBLE;
            details.setVisibility(expand?View.VISIBLE:View.GONE);
            toggle.setText(label+(expand?"  ▴":"  ▾"));
        });
        block(host,toggle,5);block(host,details,0);return toggle;
    }
    EditText edit(String tag,String hint,int length) {
        EditText t=new EditText(context);
        t.setTag(tag); t.setHint(hint);t.setHintTextColor(0xff637a74);t.setTextColor(INK);t.setTextSize(16);
        t.setFilters(new InputFilter[]{new InputFilter.LengthFilter(length)});
        t.setBackground(panel(WHITE,12,EDGE));inset(t,12,10);
        t.setMinHeight(dp(48));t.setSaveEnabled(false);t.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        t.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        return t;
    }
    Spinner spinner(String tag,Object[] items,int position){
        Spinner s=new Spinner(context); s.setTag(tag);
        ArrayAdapter<Object> adapter=new ArrayAdapter<>(context,android.R.layout.simple_spinner_item,items);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        s.setAdapter(adapter);if(position>=0 && position<items.length)s.setSelection(position);
        s.setMinimumHeight(dp(48));return s;
    }
    ScrollView scroll(LinearLayout body) {
        ScrollView sc=new ScrollView(context);
        sc.addView(body,new ScrollView.LayoutParams(-1,-2));
        inset(body,20,12);
        return sc;
    }
}
