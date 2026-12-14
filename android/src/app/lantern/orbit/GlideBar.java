package app.lantern.orbit;

import android.animation.ValueAnimator;
import android.graphics.*;
import android.view.*;
import android.view.animation.PathInterpolator;
import android.widget.*;

// One continuous highlight for equally weighted children. Retarget from the
// current bounds even if a second tap interrupts the previous movement.
final class GlideBar extends LinearLayout {
    final MainActivity a;
    private final boolean dock;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private float left,right;
    private int index=-1;
    private ValueAnimator animator;
    GlideBar(MainActivity host,boolean dock){
        super(host);a=host;this.dock=dock;
        setGravity(Gravity.CENTER_VERTICAL);
        setOrientation(HORIZONTAL);
        a.pad(this,4,4);
        a.round(this,dock?a.paper:a.well,dock?36:19);
        paint.setColor(dock?(a.dark?0xff353561:0xffebecff):a.paper);
        setWillNotDraw(false);
    }
    void item(String name,int drawable,Runnable action){
        LinearLayout box=a.box(false);box.setGravity(Gravity.CENTER);
        if(dock)box.addView(a.icon(drawable,a.gray),a.dp(23),a.dp(23));
        TextView label=a.label(name,dock?12:15,a.gray);
        label.setGravity(Gravity.CENTER);label.setSingleLine();a.bold(label);
        if(dock)label.setPadding(0,a.dp(3),0,0);
        box.addView(label,-1,-2);
        a.pad(box,0,dock?7:9);
        box.setMinimumHeight(a.dp(dock?54:40));
        box.setOnClickListener(v->action.run());Motion.press(box);
        addView(box,new LayoutParams(0,-2,1));
    }
    void select(int n){
        if(n==index)return;
        if(animator!=null)animator.cancel();
        boolean play=index!=-1 && isAttachedToWindow() && ValueAnimator.areAnimatorsEnabled();
        index=n;
        for(int i=0;i<getChildCount();i++){
            LinearLayout item=(LinearLayout)getChildAt(i);
            boolean on=i==n;
            int tint=on?a.blue:a.gray;
            item.setSelected(on);
            ((TextView)item.getChildAt(dock?1:0)).setTextColor(tint);
            if(dock){
                ImageView glyph=(ImageView)item.getChildAt(0);
                glyph.setColorFilter(tint);
                glyph.animate().cancel();
                if(play && on){
                    glyph.setTranslationY(a.dp(3));
                    glyph.animate().translationY(0).setDuration(350)
                        .setInterpolator(new android.view.animation.OvershootInterpolator(2.5f)).start();
                }else glyph.setTranslationY(0);
            }
        }
        if(!play){left=n;right=n+1;invalidate();return;}
        float startL=left,startR=right;
        animator=ValueAnimator.ofFloat(0,1);
        animator.setDuration(dock?375:290);
        animator.setInterpolator(new PathInterpolator(.22f,.82f,.22f,1));
        animator.addUpdateListener(value->{
            float t=(float)value.getAnimatedValue();
            float stretch=.13f*4*t*(1-t);
            left=startL+(n-startL)*t-stretch;
            right=startR+(n+1-startR)*t+stretch;
            invalidate();
        });
        animator.start();
    }
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);
        float x=getPaddingLeft(),y=getPaddingTop();
        float width=(getWidth()-x*2)/Math.max(1,getChildCount());
        int r=a.dp(dock?32:15);
        c.drawRoundRect(x+width*Math.max(0,left),y,x+width*Math.min(getChildCount(),right),
            getHeight()-y,r,r,paint);
    }
    @Override protected void onDetachedFromWindow(){
        if(animator!=null)animator.cancel();
        super.onDetachedFromWindow();
    }
}
