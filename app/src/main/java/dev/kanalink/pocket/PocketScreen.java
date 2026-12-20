package dev.kanalink.pocket;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import dev.kanalink.pocket.core.Profile;

/** Draw each glyph in an exact LCD cell even when Android substitutes a proportional font. */
final class PocketScreen extends View {
    private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    private int cols=32,rows=4;
    private final float scale;
    private String[] lines=new String[0];

    PocketScreen(Context c) {
        super(c);setTag("screen");
        scale=getResources().getDisplayMetrics().density;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        setBackground(new Kit(c).panel(Kit.LCD,8,0));
        pen.setTypeface(Typeface.MONOSPACE);
    }
    void show(Profile profile,String[] data) {
        cols=profile.cols; rows=profile.rows; lines=data.clone();
        StringBuilder a=new StringBuilder();
        for(String line:lines)a.append(line).append('\n');
        setContentDescription(a.toString().trim());requestLayout();invalidate();
    }
    @Override protected void onMeasure(int w,int h) {
        int width=MeasureSpec.getSize(w);
        float height=Math.max(23*scale,Math.min(34*scale,(width-16*scale)*2.1f/cols));
        setMeasuredDimension(resolveSize(width,w),resolveSize(Math.round(height*rows+18*scale),h));
    }
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float x=8*scale, y=9*scale;
        float cw=(getWidth()-2*x)/cols,ch=(getHeight()-2*y)/rows;
        if(cw<=0||ch<=0)return;
        pen.setTextSize(Math.min(cw*1.75f,ch*0.84f));
        Paint.FontMetrics m=pen.getFontMetrics();
        float baseline=(ch-m.ascent-m.descent)/2;
        for(int r=0;r<rows;r++){
            float top=y+r*ch;
            String s=r<lines.length?lines[r]:"";
            for(int j=0;j<cols;j++){
                float left=x+j*cw;
                pen.setColor(0x0b123934);
                canvas.drawRect(left+cw*.05f,top+ch*.09f,left+cw*.95f,top+ch*.91f,pen);
                if(j>=s.length()||s.charAt(j)==' ')continue;
                pen.setColor(0xff122d23);
                float width=pen.measureText(s,j,j+1);
                if(width<=0)continue;
                float factor=Math.min(1,cw*0.98f/width);
                canvas.save();canvas.translate(left+cw/2,top+baseline);
                canvas.scale(factor,1f);
                canvas.drawText(s,j,j+1,-width*.5f,0,pen);
                canvas.restore();
            }
        }
    }
}
