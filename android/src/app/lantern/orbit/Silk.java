package app.lantern.orbit;

import android.graphics.*;
import android.view.*;
import android.os.SystemClock;
import android.animation.ValueAnimator;
import static app.lantern.orbit.TunnelService.*;

// Drawn independently of text, metrics and hit targets. Only this layer ticks.
final class Silk extends View {
    private final Loom loom = new Loom();
    private final int state;
    private float touchX, touchY;
    private long contact = -5000;
    private boolean visible;
    private final long born = SystemClock.uptimeMillis();
    private final boolean transition;
    Silk(MainActivity a, int phase) {
        super(a);
        state = phase;
        transition = a.phaseChanged;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    @Override public void onVisibilityAggregated(boolean shown) {
        super.onVisibilityAggregated(shown);
        visible = shown;
        if (shown) invalidate();
    }
    void touch(float x,float y,boolean down) {
        touchX = x / Math.max(1,getWidth());
        touchY = y / Math.max(1,getHeight());
        long now = SystemClock.uptimeMillis();
        contact = down ? now : Math.max(contact, now-320);
        invalidate();
    }
    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH) {
        if(w>0 && h>0)loom.prepare(w,h);
    }
    @Override protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        boolean animate = visible && ValueAnimator.areAnimatorsEnabled();
        float elapsed = animate ? (now-born)*.001f : 3;
        float k = transition ? Math.min(1, elapsed*1.65f) : 1;
        float energy = state==CONNECTED ? .36f+.64f*k : state==STARTING ? .38f*k :
                state==STOPPING ? 1-k : 0;
        loom.draw(c, animate ? (now % 62831853L)*.001f : 0, energy,
                animate ? (now-contact)*.001f : 3, touchX,touchY);
        if(animate) {
            if(now-contact<950 || elapsed<1 || state==STARTING)postInvalidateOnAnimation();
            else postInvalidateDelayed(30);
        }
    }

    static class Loom {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private float w,h,unit;
        private Shader sky,bloom,veil,flare;
        private final Shader[] cloth = new Shader[3];
        private final Shader[] shine = new Shader[3];
        private final Shader[] mint = new Shader[3];
        void prepare(float width,float height) {
            w=width;h=height;unit=w/350f;
            sky = new LinearGradient(0,0,w*.88f,h,new int[]{
                0xff10142d,0xff242366,0xff3848bd,0xff20255b},null,Shader.TileMode.CLAMP);
            bloom = new RadialGradient(.72f*w,h*.58f,.59f*w,
                0xad809bff,0x00586aff,Shader.TileMode.CLAMP);
            flare = new RadialGradient(0,0,unit*12,
                0xd0ffffff,0x00bbecff,Shader.TileMode.CLAMP);
            veil = new LinearGradient(0,h*.63f,0,h,0x00121a41,0xe00b1031,Shader.TileMode.CLAMP);
            int[][] pigments = {
                {0x504b47db,0x98794ffc,0xbcad98ff,0x854661ff,0xa18bd9ff},
                {0xbc7b90ff,0xe18de2ff,0xcd3877ff,0xb38270ff,0xcbf5caff},
                {0xee152585,0xe73b3fea,0xd69391ff,0xfa4482ff,0xdb0f279f}};
            for(int i=0;i<3;i++){
                cloth[i]=new LinearGradient(0,0,w,0,pigments[i],null,Shader.TileMode.CLAMP);
                shine[i]=new LinearGradient(0,0,w,0,new int[]{
                  0x3391aaff,0xf8f8ffff,0x50609cff,0xfcf9ffff,0x556dcaff},null,Shader.TileMode.CLAMP);
                mint[i]=new LinearGradient(0,0,w,h*(i+1)*.3f,new int[]{
                  0x805924fb,0xf505d4ff,0xf72affa8,0xe1278afe},null,Shader.TileMode.CLAMP);
            }
        }
        void fill(Canvas canvas, Shader shader) {
            p.setShader(shader);p.setStyle(Paint.Style.FILL);p.setAlpha(255);
            canvas.drawRect(0,0,w,h,p);
        }
        static float sin(double x){return (float)Math.sin(x);}
        float curve(float a,float b,float c,float d,float t){
            float r=1-t;return r*r*r*a+3*r*t*(r*b+t*c)+t*t*t*d;
        }
        void draw(Canvas canvas,float seconds,float energy,float age,float x,float y) {
            fill(canvas,sky);fill(canvas,bloom);
            p.setShader(null);
            float wake = age < 1 ? sin(age*3.14159)*(1-age) : 0;
            float u = seconds*.67f;
            for(int i=1;i<=44;i++){
                float dx=(i*73%101)*.01f, dy=(i*43%103)*.009f;
                float light = .5f+.5f*sin(1.4*u+i*18);
                p.setColor(0xffd9f5ff);p.setAlpha((int)(40+125*light));
                canvas.drawCircle(w*dx,h*(.09f+.69f*dy+.04f*sin(u+i)),unit*(.3f+.6f*light),p);
            }
            for(int i=0;i<3;i++){
                float t=u+i*2.06f;
                float lift=(.09f+.035f*energy)*sin(t);
                float bend=wake*(y-.66f)*.7f;
                float left=.56f+i*.072f+lift;
                float right=.49f+i*.098f-.85f*lift;
                float mid=.585f+.045f*i+.104f*sin(t+1.1)+bend-.05f*energy;
                float pivot=.48f+.146f*sin(.73*t)+wake*(x-.5f)*.4f;
                float slope=.18f*sin(t+.7)+.08f;
                // Curves share their tangent at the hinge. Offsetting each thread
                // by a different amount produces the twisting edge of the silk.
                for(int j=0;j<13;j++){
                    float q=j/12f;
                    float ya=left+q*(i==0?.16f:-.076f);
                    float yb=right+q*(i==2?-.13f:.18f);
                    float ym=mid+q*(i==1?-.10f:.097f);
                    float m=slope+q*.115f;
                    path.rewind();path.moveTo(-.03f*w,h*ya);
                    path.cubicTo(w*.18f,h*(ya-.25f*sin(t+.51)+q*.085f),
                        w*(pivot-.16f),h*(ym-m),w*pivot,h*ym);
                    path.cubicTo(w*(pivot+.16f),h*(ym+m),w*.82f,
                        h*(yb+.23f*sin(t-1)-q*.08f),w*1.03f,h*yb);
                    p.setStyle(Paint.Style.STROKE);p.setShader(shine[i]);
                    p.setStrokeWidth(unit*(j==0?1.35f:.52f));
                    p.setAlpha(j==0?240:Math.round(98*(1-q)+15));
                    canvas.drawPath(path,p);
                    if(j==0){
                        path.lineTo(w*1.03f,h*1.08f);path.lineTo(-.03f*w,h*1.08f);path.close();
                        p.setStyle(Paint.Style.FILL);p.setShader(cloth[i]);p.setAlpha(230);
                        canvas.drawPath(path,p);
                        if(energy>0){p.setShader(mint[i]);p.setAlpha((int)(energy*190));canvas.drawPath(path,p);}
                    }
                }
                if(i==0 || i==2){
                    float phase=(seconds*.105f+.335f*i)%1;
                    float k=phase*2,fx,fy;
                    if(k<1){
                        fx=curve(-.03f,.18f,pivot-.16f,pivot,k);
                        fy=curve(left,left-.25f*sin(t+.51),mid-slope,mid,k);
                    }else{
                        fx=curve(pivot,pivot+.16f,.82f,1.03f,k-1);
                        fy=curve(mid,mid+slope,right+.23f*sin(t-1),right,k-1);
                    }
                    canvas.save();canvas.translate(fx*w,fy*h);
                    p.setStyle(Paint.Style.FILL);p.setShader(flare);
                    p.setAlpha((int)(225*sin(phase*Math.PI)));
                    canvas.drawCircle(0,0,unit*12,p);
                    p.setShader(null);p.setColor(0xfff6fdff);
                    canvas.drawCircle(0,0,unit*1.65f,p);canvas.restore();
                }
            }
            fill(canvas,veil);
            p.setShader(null);
            if(wake>0){
                p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(unit*1.25f);
                p.setColor(0xffefffff);p.setAlpha((int)(180*wake));
                canvas.drawCircle(x*w,y*h,w*age*.5f,p);
            }
        }
    }
}
