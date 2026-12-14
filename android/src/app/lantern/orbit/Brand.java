package app.lantern.orbit;

import android.animation.ValueAnimator;
import android.graphics.*;
import android.view.*;
import android.view.animation.PathInterpolator;
import android.widget.*;

final class Brand extends TextView {
    private final Paint dot=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect stem=new Rect();
    private float fall=1;
    Brand(MainActivity a,int size){
        super(a);
        setText("M\u0131clash");
        setContentDescription("Miclash");
        setTextColor(a.ink);setTextSize(size);
        setIncludeFontPadding(false);setTypeface(Typeface.DEFAULT_BOLD);
        setLetterSpacing(-.045f);setSingleLine();
        setGravity(Gravity.CENTER_VERTICAL);
        dot.setColor(a.blue);
    }
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);
        Paint p=getPaint();
        p.getTextBounds("\u0131",0,1,stem);
        float em=getTextSize();
        float x=getCompoundPaddingLeft()+p.measureText("M\u0131")-p.measureText("\u0131")*.5f;
        float y=getBaseline()+stem.top-.13f*em;
        float t=(fall-.66f)/.34f;
        float lift=fall<.66f?(1-(fall/.66f)*(fall/.66f))*.87f:
                (float)Math.sin(t*Math.PI)*.16f*(1-t);
        c.drawCircle(x,y-lift*em,.083f*em,dot);
    }
    static void start(MainActivity a){
        if(!ValueAnimator.areAnimatorsEnabled())return;
        FrameLayout parent=a.findViewById(android.R.id.content);
        FrameLayout cover=new FrameLayout(a);
        cover.setBackgroundColor(a.bg);cover.setClipChildren(false);
        parent.addView(cover,-1,-1);
        Brand mark=new Brand(a,48);
        TextView line=a.label("世界，近一点。",15,a.gray);
        line.setLetterSpacing(.17f);
        cover.addView(mark,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER);
        lp.topMargin=a.dp(52);cover.addView(line,lp);
        mark.setPivotX(0);mark.setPivotY(0);
        mark.setAlpha(0);line.setAlpha(0);
        ValueAnimator v=ValueAnimator.ofFloat(0,1);
        v.setDuration(1140);v.setInterpolator(null);
        int[] end=new int[2],origin=new int[2];
        PathInterpolator ease=new PathInterpolator(.23f,.86f,.21f,1);
        v.addUpdateListener(animation->{
            float t=(float)animation.getAnimatedValue();
            float enter=ease.getInterpolation(Math.min(1,t*4));
            float exit=ease.getInterpolation(Math.max(0,(t-.59f)/.41f));
            mark.fall=Math.min(1,t*2.15f);
            mark.invalidate();
            float reveal=Math.max(0,(t-.71f)/.29f);
            mark.setAlpha(enter*(1-reveal));
            line.setAlpha(Math.max(0,Math.min(1,(t-.17f)*5))*(1-exit));
            line.setTranslationY(a.dp(12)*(1-enter-exit));
            View header=a.page.getChildAt(0);
            if(header!=null&&header.getWidth()>0&&a.tab==0){
                header.getLocationInWindow(end);cover.getLocationInWindow(origin);
                float scale=1-exit*(1-32f/48f);
                mark.setScaleX(scale);mark.setScaleY(scale);
                mark.setTranslationX((end[0]-origin[0]-mark.getLeft())*exit);
                mark.setTranslationY((end[1]-origin[1]-mark.getTop()+(header.getHeight()-mark.getHeight()*32f/48f)*.5f)*exit+(1-enter)*a.dp(12));
            }
            cover.setAlpha(1-reveal);
        });
        v.addListener(new android.animation.AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(android.animation.Animator ignored){parent.removeView(cover);}
        });
        cover.setOnClickListener(view->v.cancel());
        cover.post(()->{if(cover.isAttachedToWindow())v.start();});
    }
}
