package app.lantern.orbit;

import android.animation.ValueAnimator;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.*;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.net.Inet4Address;
import java.util.Arrays;
import org.json.JSONObject;
import static app.lantern.orbit.TunnelService.*;

final class Dashboard {
    final MainActivity a;
    static final int N=36;
    final long[][] history=new long[2][N+1];
    final TextView[] rates=new TextView[2], totals=new TextView[2];
    final long[] cumulative=new long[2];
    final int[] colors=new int[2];
    TextView route;
    Graph graph;
    long session=-1;
    Dashboard(MainActivity host){a=host;}
    int dp(int d){return a.dp(d);}
    void build(){
        int state=a.seen;
        if(state!=CONNECTED || session!=since){
            for(long[] series:history)Arrays.fill(series,0);
            Arrays.fill(cumulative,0);session=since;
        }
        colors[0]=a.blue;colors[1]=a.dark?0xff46e2c8:0xff00877d;
        hero(state);
        a.space(14);
        GlideBar modes=new GlideBar(a,false);
        for(int i=0;i<3;i++){
            final int n=i;
            modes.item(MainActivity.modes[i],0,()->{
                if(a.mode==n)return;
                a.setMode(n);
                modes.select(a.mode);updateRoute();
            });
        }
        modes.select(a.mode);a.page.addView(modes,-1,-2);
        a.space(14);
        LinearLayout card=a.group();a.pad(card,17,15);
        LinearLayout top=a.box(true);card.addView(top,-1,-2);
        TextView heading=a.label("实时速率",16,a.ink);a.bold(heading);a.flex(top,heading);
        if(state==CONNECTED){
            TextView more=a.label("活动连接  ›",14,a.blue);
            more.setOnClickListener(v->a.tools.connections());top.addView(more);Motion.press(more);
        }else top.addView(a.label("等待连接",12,a.gray));
        LinearLayout meters=a.box(true);meters.setPadding(0,dp(13),0,0);card.addView(meters,-1,-2);
        for(int i=0;i<2;i++){
            LinearLayout col=a.box(false);a.flex(meters,col);
            TextView direction=a.label(i==0?"↓  下载":"↑  上传",13,colors[i]);a.bold(direction);col.addView(direction);
            TextView rate=rates[i]=a.label(a.rate(history[i][N]),21,a.ink);
            rate.setTypeface(Typeface.DEFAULT_BOLD);rate.setFontFeatureSettings("tnum");
            rate.setMaxLines(1);
            rate.setAutoSizeTextTypeUniformWithConfiguration(11,21,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            col.addView(rate,-1,dp(32));
            TextView total=totals[i]=a.label("累计 "+ToolsPanel.size(cumulative[i]),12,a.gray);
            col.addView(total);
        }
        graph=new Graph();card.addView(graph,-1,dp(62));
        a.space(14);
        LinearLayout details=a.group();
        a.row(details,R.drawable.ic_stack,"当前配置",a.profile==null?"添加配置":a.profile.optString("title"),()->{
            if(a.profile==null)a.addMenu();else {a.tab=2;a.render();}
        });
        ConnectivityManager cm=a.getSystemService(ConnectivityManager.class);
        Network active=cm.getActiveNetwork();NetworkCapabilities caps=active==null?null:cm.getNetworkCapabilities(active);
        LinkProperties links=active==null?null:cm.getLinkProperties(active);String addr="—";
        if(links!=null)for(LinkAddress link:links.getLinkAddresses())if(link.getAddress() instanceof Inet4Address){addr=link.getAddress().getHostAddress();break;}
        a.row(details,R.drawable.ic_shield_check,"网络检测",caps==null?"未连接网络":caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)?"系统已验证":"待系统验证",null);
        a.row(details,R.drawable.ic_globe,"内网 IP",addr,null);
    }

    void hero(int state){
        boolean add=state==IDLE && a.profile==null, online=state==CONNECTED;
        FrameLayout frame=new FrameLayout(a);
        a.round(frame,0xff191b4b,30);frame.setClipToOutline(true);
        a.page.addView(frame,-1,-2);
        Silk art=new Silk(a,state);frame.addView(art,-1,-1);
        frame.setOnTouchListener((v,event)->{
            if(event.getActionMasked()==MotionEvent.ACTION_DOWN || event.getActionMasked()==MotionEvent.ACTION_MOVE)
                art.touch(event.getX(),event.getY(),event.getActionMasked()==MotionEvent.ACTION_DOWN);
            return true;
        });
        LinearLayout content=a.box(false);a.pad(content,18,17);frame.addView(content,-1,-2);
        LinearLayout head=a.box(true);content.addView(head,-1,-2);
        LinearLayout text=a.box(false);a.flex(head,text);
        LinearLayout title=a.box(true);text.addView(title);
        View dot=new View(a);a.round(dot,online?0xff59ffd2:state==IDLE?0xffb5bcf6:0xffffcd87,6);
        title.addView(dot,dp(9),dp(9));title.addView(new Space(a),dp(8),1);
        TextView status=a.label(new String[]{"未连接","正在连接","已连接","正在断开"}[state],26,-1);
        status.setTypeface(Typeface.DEFAULT_BOLD);title.addView(status);
        TextView sub=a.label(online?"00:00:00":add?"添加配置后即可连接":state==IDLE?"轻点右侧按钮连接":state==STARTING?"轻点右侧按钮取消":"正在结束会话",14,0xffe2e6ff);
        sub.setPadding(0,dp(4),0,0);text.addView(sub);
        if(online){a.clock=sub;sub.setFontFeatureSettings("tnum");}
        if(a.phaseChanged)Motion.enter(text,dp(7),true);
        FrameLayout power=new FrameLayout(a);
        head.addView(power,dp(76),dp(76));
        power.addView(new Pulse(state),-1,-1);
        ImageView button=a.icon(add?R.drawable.ic_plus:R.drawable.ic_power,0xff151747);
        a.round(button,online?0xff96ffe2:-1,38);a.pad(button,14,14);
        power.addView(button,new FrameLayout.LayoutParams(dp(56),dp(56),Gravity.CENTER));
        power.setContentDescription(add?"添加配置":state==IDLE?"连接":state==STARTING?"取消连接":"断开连接");
        power.setOnClickListener(v->a.toggle());Motion.press(power);power.setEnabled(!a.busy&&state!=STOPPING);
        content.addView(new Space(a),1,dp(64));
        LinearLayout bottom=a.box(true);a.pad(bottom,13,10);bottom.setMinimumHeight(dp(44));
        GradientDrawable glass=new GradientDrawable();glass.setColor(0xa3131948);
        glass.setCornerRadius(dp(17));glass.setStroke(1,0x66ffffff);bottom.setBackground(glass);
        bottom.addView(a.icon(R.drawable.ic_lightning,-1),dp(19),dp(19));
        route=a.label("",14,-1);route.setSingleLine();route.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        a.pad(route,9,0);a.flex(bottom,route);updateRoute();
        bottom.addView(a.icon(R.drawable.ic_caret_right,0xffe5eaff),dp(17),dp(17));
        bottom.setOnClickListener(v->{if(a.busy)return;if(a.profile==null)a.addMenu();else a.choose();});
        Motion.press(bottom);content.addView(bottom,-1,-2);
    }
    void updateRoute(){
        String s=a.profile==null?"添加订阅或本地配置":a.selected();
        if(!TextUtils.equals(route.getText(),s)){
            route.setText(s);if(route.isAttachedToWindow())Motion.enter(route,dp(5),true);
        }
    }
    void update(JSONObject s){
        if(graph==null||!graph.isShown())return;
        for(int i=0;i<2;i++){
            long[] series=history[i];System.arraycopy(series,1,series,0,N);
            series[N]=s.optLong(i==0?"down":"up");cumulative[i]=s.optLong(i==0?"totalDown":"totalUp");
            rates[i].setText(a.rate(series[N]));totals[i].setText("累计 "+ToolsPanel.size(cumulative[i]));
        }
        graph.advance();
    }
    class Pulse extends View{
        final int state;
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        final long start=SystemClock.uptimeMillis();
        Pulse(int state){super(a);this.state=state;}
        @Override protected void onDraw(Canvas c){
            float t=(SystemClock.uptimeMillis()-start)*.001f;
            boolean run=ValueAnimator.areAnimatorsEnabled()&&isShown()&&getWindowVisibility()==VISIBLE;
            float r=getWidth()*.5f;
            p.setColor(0x2effffff);p.setStyle(Paint.Style.FILL);c.drawCircle(r,r,r*.88f,p);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(2));p.setStrokeCap(Paint.Cap.ROUND);
            if(state==STARTING||state==STOPPING){
                p.setColor(0xffb8ffed);float gap=dp(3);
                c.drawArc(gap,gap,getWidth()-gap,getHeight()-gap,t*340,112,false,p);
                if(run)postInvalidateOnAnimation();
            }else if(state==CONNECTED&&run&&t<1.45f){
                float f=(t/.725f)%1;p.setColor(0xffa5ffe7);p.setAlpha((int)(225*(1-f)));
                c.drawCircle(r,r,r*(.76f+.21f*f),p);postInvalidateOnAnimation();
            }
        }
    }
    class Graph extends View{
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path path=new Path();
        final Shader[] shade=new Shader[2];
        long start=-1000;
        Graph(){super(a);}
        void advance(){start=SystemClock.uptimeMillis();invalidate();}
        protected void onSizeChanged(int w,int h,int ow,int oh){
            if(h>0)for(int i=0;i<2;i++)shade[i]=new LinearGradient(0,0,0,h,
                colors[i]&0x00ffffff|0x48000000,colors[i]&0x00ffffff,Shader.TileMode.CLAMP);
        }
        protected void onDraw(Canvas c){
            float w=getWidth()-dp(8),h=getHeight(),step=w/(N-1);
            float f=ValueAnimator.areAnimatorsEnabled()?Math.min(1,(SystemClock.uptimeMillis()-start)/400f):1;
            f=1-(1-f)*(1-f);
            long peak=1024;for(long[] series:history)for(long v:series)peak=Math.max(peak,v);
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1);paint.setColor(a.well);
            for(int j=1;j<4;j++)c.drawLine(0,h*.29f*j,getWidth(),h*.29f*j,paint);
            for(int i=1;i>=0;i--){
                path.rewind();float x=0,y=0;
                for(int j=0;j<N;j++){
                    x=dp(4)+step*j;
                    float value=history[i][j]*(1-f)+history[i][j+1]*f;
                    float next=h*(.87f-value/peak*.73f);
                    if(j==0)path.moveTo(x,next);
                    else path.cubicTo(x-step/2,y,x-step/2,next,x,next);
                    y=next;
                }
                paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(2));paint.setColor(colors[i]);
                if(peak==1024 && history[i][N]==0)paint.setAlpha(150);
                c.drawPath(path,paint);paint.setStyle(Paint.Style.FILL);
                path.lineTo(x,h);path.lineTo(dp(4),h);path.close();
                paint.setShader(shade[i]);c.drawPath(path,paint);paint.setShader(null);
                if(history[i][N]>0)c.drawCircle(x,y,dp(3),paint);
            }
            if(f<1)postInvalidateOnAnimation();
        }
    }
}
