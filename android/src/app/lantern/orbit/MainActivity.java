package app.lantern.orbit;
import android.app.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.content.*;
import android.net.VpnService;
import android.text.*;
import android.text.method.PasswordTransformationMethod;
import org.json.*;
import java.util.*;
import java.util.concurrent.*;
import bridge.Bridge;
import static app.lantern.orbit.TunnelService.*;

public class MainActivity extends Activity {
    static final String[] tabs={"仪表盘","代理","配置","工具"}, modes={"规则","全局","直连"};
    static final int[] icons={R.drawable.ic_squares_four,R.drawable.ic_path,R.drawable.ic_stack,R.drawable.ic_sliders_horizontal};
    final Handler handler=new Handler(Looper.getMainLooper());
    static final ExecutorService io=Executors.newSingleThreadExecutor();
    JSONObject profile;
    SharedPreferences prefs;
    int bg,ink,paper,blue,gray,well,red,tab,mode,seen=-1;
    boolean busy,checkSpace,checkVersion;
    final Updates updates=new Updates(this);
    LinearLayout page;
    TextView clock,traffic,progress;
    PolicyPage policy;
    final ToolsPanel tools=new ToolsPanel(this);
    LinearLayout root;
    GlideBar nav;
    boolean dark;
    FrameLayout body;
    final Dashboard dashboard=new Dashboard(this);
    boolean measuring;
    int displayedTab = -1;
    boolean phaseChanged;
    static volatile long importStart;
    static volatile String stage="";
    String rate(long bytes){return bytes<1024?bytes+" B/s":bytes<1048576?String.format(Locale.ROOT,"%.1f KB/s",bytes/1024.0):String.format(Locale.ROOT,"%.1f MB/s",bytes/1048576.0);}
    int dp(int v){return Math.round(v*getResources().getDisplayMetrics().density);}
    LinearLayout box(boolean horizontal){
        LinearLayout b=new LinearLayout(this);b.setOrientation(horizontal?0:1);b.setGravity(Gravity.CENTER_VERTICAL);return b;
    }
    void pad(View v,int h,int y){v.setPadding(dp(h),dp(y),dp(h),dp(y));}
    void round(View v,int color,int r){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(r));v.setBackground(d);
    }
    TextView label(String s,int size,int color){
        TextView v=new TextView(this);v.setIncludeFontPadding(false);v.setText(s);v.setTextSize(size);v.setTextColor(color);v.setGravity(Gravity.CENTER_VERTICAL);return v;
    }
    void bold(TextView v){v.setTypeface(Typeface.create("sans-serif-medium",0));}
    void flex(LinearLayout b,View v){b.addView(v,new LinearLayout.LayoutParams(0,-2,1));}
    ImageView icon(int id,int color){
        ImageView i=new ImageView(this);i.setImageResource(id);i.setColorFilter(color);return i;
    }
    void space(int h){page.addView(new Space(this),-1,dp(h));}
    void note(String msg){TextView t=label(msg,13,gray);pad(t,12,9);page.addView(t);}
    void center(TextView t){t.setGravity(Gravity.CENTER);page.addView(t,-1,-2);}
    LinearLayout group(){LinearLayout b=box(false);round(b,paper,19);page.addView(b,-1,-2);return b;}
    void row(LinearLayout b,int res,String title,String value,Runnable action){
        if(b.getChildCount()>0){View line=new View(this);line.setBackgroundColor(well);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,1);p.leftMargin=dp(50);b.addView(line,p);}
        LinearLayout r=box(true);pad(r,15,12);r.setMinimumHeight(dp(54));b.addView(r,-1,-2);
        r.addView(icon(res,blue),dp(22),dp(22));
        TextView a=label(title,16,ink);a.setMaxWidth(dp((int)(getResources().getConfiguration().screenWidthDp*.53)));a.setSingleLine();a.setEllipsize(TextUtils.TruncateAt.END);pad(a,11,0);r.addView(a);
        TextView v=label(value,15,gray);v.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);v.setSingleLine();v.setEllipsize(TextUtils.TruncateAt.END);flex(r,v);
        if(action!=null){Motion.press(r);r.addView(icon(R.drawable.ic_caret_right,gray),dp(17),dp(17));r.setOnClickListener(x->action.run());}
    }
    void button(String title,boolean stop,Runnable action){
        LinearLayout actionBar=box(true);actionBar.setGravity(Gravity.CENTER);round(actionBar,stop?red:(dark?0xff4d51d8:blue),38);pad(actionBar,12,14);
        if(busy){ProgressBar spin=new ProgressBar(this,null,android.R.attr.progressBarStyleSmall);spin.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(-1));actionBar.addView(spin,dp(20),dp(20));}
        else actionBar.addView(icon(title.contains("导入")?R.drawable.ic_plus:R.drawable.ic_power,-1),dp(21),dp(21));
        TextView t=label(title,17,-1);bold(t);t.setGravity(Gravity.CENTER);t.setPadding(dp(8),0,0,0);actionBar.addView(t,-2,-2);
        actionBar.setMinimumHeight(dp(52));page.addView(actionBar,-1,-2);actionBar.setContentDescription(title);
        Motion.press(actionBar);
        actionBar.setEnabled(!busy&&phase!=STOPPING);actionBar.setOnClickListener(x->action.run());
    }
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    void alert(String title,String s){new AlertDialog.Builder(this).setTitle(title).setMessage(s).setPositiveButton("好",null).show();}
    boolean editable(){if(busy||phase!=IDLE){toast("请先断开连接或等待操作完成。");return false;}return true;}
    JSONArray names(){return profile.optJSONObject("data").optJSONArray("names");}
    String selected(){
        if(profile==null)return "自动选择";
        return mode==2?"直连":policy==null?"自动选择":policy.path("MAIN");
    }
    @Override public void onCreate(Bundle saved){
        prefs=getSharedPreferences("options",0);mode=prefs.getInt("mode",0);
        int appearance=prefs.getInt("appearance",0);
        dark=appearance==2||(appearance==0&&(getResources().getConfiguration().uiMode&48)==32);
        setTheme(dark?R.style.MiclashDark:R.style.MiclashLight);
        super.onCreate(saved);
        bg=dark?0xff0c0e16:0xfff3f5fa;ink=dark?0xfff3f5ff:0xff14172a;paper=dark?0xff191d2a:0xffffffff;
        gray=dark?0xffabb2ca:0xff626981;blue=dark?0xffa2afff:0xff484add;well=dark?0xff282e40:0xffe5e9f3;
        red=dark?0xffff858c:0xffcc334d;
        if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
        getWindow().setStatusBarColor(bg);getWindow().setNavigationBarColor(bg);
        getWindow().getDecorView().setSystemUiVisibility((dark?0:8208)|1792);
        if(saved!=null)tab=saved.getInt("tab");
        if(Vault.ready){busy=loading;reload();}else{
            busy=true;stage="正在读取本地配置";render();
            io.execute(()->{
                try{go.Seq.setContext(getApplicationContext());Vault.load(this);}
                catch(Exception | LinkageError e){handler.post(()->{if(!isDestroyed())alert("无法读取旧配置","请重新导入订阅。");});}
                handler.post(()->{if(!isDestroyed()){busy=loading;reload();}});
            });
        }
        if(saved==null)Brand.start(this);
    }
    void reload(){
        if(profile!=Vault.cached){
            if(policy!=null)policy.dispose();
            profile=Vault.cached;
            policy=profile==null?null:new PolicyPage(this,profile.optJSONObject("data"));
        }
        render();
    }
    @Override protected void onDestroy(){if(policy!=null)policy.dispose();super.onDestroy();}
    @Override protected void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b);b.putInt("tab",tab);}
    final Runnable tick=new Runnable(){public void run(){
        if(seen!=phase||profile!=Vault.cached||(busy!=loading&&Vault.ready)){busy=loading;reload();}
        if(checkVersion&&Vault.ready&&!busy&&hasWindowFocus()){
            checkVersion=false;
            updates.check(false);
        }
        if(checkSpace&&Vault.ready&&!busy&&phase==IDLE&&hasWindowFocus()){
            checkSpace=false;
            if(profile!=null&&profile.has("space"))new PersonalSpace(MainActivity.this).checkOnOpen(profile);
        }
        if(progress!=null&&loading)progress.setText(stage+" · "+Math.max(0,(SystemClock.elapsedRealtime()-importStart)/1000)+" 秒");
        if(phase==CONNECTED&&!measuring&&tab<2){
            measuring=true;io.execute(()->{try{
                JSONObject state=new JSONObject(Bridge.metrics());
                handler.post(()->{
                    if(isDestroyed()||phase!=CONNECTED)return;
                    if(tab==0)dashboard.update(state);
                    if(traffic!=null)traffic.setText("↑  "+rate(state.optLong("up"))+"      ↓  "+rate(state.optLong("down")));
                    JSONObject live=state.optJSONObject("now");
                    if(policy!=null&&live!=null&&!live.toString().equals(policy.live.toString())){policy.live=live;if(tab==1)policy.refresh();else if(tab==0)dashboard.updateRoute();}
                });
            }catch(Exception ignored){}finally{handler.post(()->measuring=false);}});
        }
        if(!error.isEmpty()){String message=error;error="";alert("连接提示",message);}
        if(clock!=null&&phase==CONNECTED){
            long d=Math.max(0,(SystemClock.elapsedRealtime()-since)/1000);
            clock.setText(String.format(Locale.ROOT,"%02d:%02d:%02d",d/3600,d/60%60,d%60));
        }
        handler.postDelayed(this,phase==STARTING||phase==STOPPING?220:850);
    }};
    static volatile boolean loading;
    @Override protected void onResume(){super.onResume();checkVersion=checkSpace=true;handler.post(tick);}
    @Override protected void onPause(){handler.removeCallbacks(tick);super.onPause();}
    void render(){
        int oldTab = displayedTab;
        displayedTab = tab;
        phaseChanged = seen >= 0 && seen != phase;
        seen=phase;clock=null;traffic=null;progress=null;
        if(root==null){
            root=box(false);root.setBackgroundColor(bg);
            root.setOnApplyWindowInsetsListener((v,i)->{v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());return i;});
            body=new FrameLayout(this);root.addView(body,new LinearLayout.LayoutParams(-1,0,1));
            nav=new GlideBar(this,true);nav.setElevation(dp(4));
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);
            p.setMargins(dp(16),dp(5),dp(16),dp(10));root.addView(nav,p);
            for(int i=0;i<tabs.length;i++){
                int n=i;
                nav.item(tabs[n],icons[n],()->{if(tab!=n){tab=n;render();}});
            }
            setContentView(root);root.requestApplyInsets();
        }
        nav.select(tab);
        if(oldTab >= 0 && oldTab != tab) Motion.enter(body, dp(10) * Integer.signum(tab-oldTab), false);
        body.removeAllViews();page=box(false);pad(page,18,14);
        if(tab==1&&policy!=null){
            body.addView(page,-1,-1);policy.view(page);return;
        }
        ScrollView scroll=new ScrollView(this);scroll.setClipToPadding(false);scroll.setPadding(0,0,0,dp(tab==2?76:8));scroll.setVerticalScrollBarEnabled(false);body.addView(scroll,-1,-1);scroll.addView(page);
        LinearLayout header=box(true);page.addView(header);TextView title=tab==0?new Brand(this,32):label(tabs[tab],32,ink);title.setTypeface(Typeface.DEFAULT_BOLD);flex(header,title);
        ImageView info=icon(tab==2?R.drawable.ic_plus:R.drawable.ic_info,blue);pad(info,10,10);round(info,paper,26);Motion.press(info);
        info.setContentDescription(tab==2?"导入订阅":"关于Miclash");info.setOnClickListener(v->{if(tab==2)addMenu();else about();});header.addView(info,dp(44),dp(44));space(14);
        if(busy){
            LinearLayout task=group();task.setOrientation(LinearLayout.HORIZONTAL);pad(task,14,12);
            ProgressBar spin=new ProgressBar(this,null,android.R.attr.progressBarStyleSmall);
            spin.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(blue));
            task.addView(spin,dp(20),dp(20));progress=label(stage,14,ink);pad(progress,10,0);
            flex(task,progress);space(12);
        }
        if(tab==0)dashboard.build();else if(tab==1||tab==2)config();else settings();
        if(oldTab!=tab && oldTab>=0)Motion.cascade(page);
    }
    void floating(String text,Runnable action){
        TextView fab=label(text,16,-1);fab.setGravity(Gravity.CENTER);pad(fab,20,0);round(fab,dark?0xff4d51d8:blue,27);fab.setElevation(dp(4));
        FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(-2,dp(54),Gravity.BOTTOM|Gravity.END);
        p.setMargins(0,0,dp(16),dp(16));body.addView(fab,p);Motion.press(fab);fab.setOnClickListener(v->action.run());
    }
    void setMode(int n){
        if(busy||phase==STARTING||phase==STOPPING)return;
        if(phase==CONNECTED&&!Bridge.changeMode(n)){toast("模式切换失败");return;}
        mode=n;prefs.edit().putInt("mode",n).apply();
    }
    void toggle(){
        if(busy||phase==STOPPING)return;
        if(phase!=IDLE)startService(new Intent(this,TunnelService.class).setAction(STOP));
        else if(profile==null)addMenu();else authorize();
    }
    void addMenu(){
        new AlertDialog.Builder(this).setTitle("添加配置").setItems(new String[]{"订阅链接","本地文件","从个人空间导入"},(d,i)->{if(i==0)editor();else if(i==1)tools.chooseFile();else new PersonalSpace(this).open();}).show();
    }
    void config(){
        if(profile==null){
            boolean configs=tab==2;
            space(16);
            LinearLayout card=group();pad(card,20,28);card.setGravity(Gravity.CENTER);
            FrameLayout stack=new FrameLayout(this);stack.setClipChildren(false);
            card.addView(stack,dp(170),dp(128));
            for(int i=0;i<3;i++){
                int n=i;
                ImageView sheet=icon(configs?R.drawable.ic_folder_plus:R.drawable.ic_path,-1);
                round(sheet,new int[]{0xffa7b9fb,0xff777bea,0xff474adb}[i],20);
                pad(sheet,23,18);
                FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(dp(94),dp(76),Gravity.CENTER);
                lp.leftMargin=dp((i-1)*9);stack.addView(sheet,lp);
                float angle=(i-1)*14;
                Runnable appear=()->{
                    sheet.animate().cancel();
                    if(android.animation.ValueAnimator.areAnimatorsEnabled()){
                        sheet.setRotation(0);sheet.setTranslationX(0);sheet.setTranslationY(dp(10));
                        sheet.animate().rotation(angle).translationX(dp((n-1)*16)).translationY(dp(n==2?3:-4))
                            .setStartDelay(55L*n).setDuration(520)
                            .setInterpolator(new android.view.animation.OvershootInterpolator(1.35f)).start();
                    }else {sheet.setRotation(angle);sheet.setTranslationX(dp((n-1)*16));}
                };
                appear.run();
            }
            TextView title=label(configs?"添加第一份配置":"还没有可用节点",21,ink);
            title.setTypeface(Typeface.DEFAULT_BOLD);pad(title,0,6);card.addView(title);
            TextView hint=label(configs?"使用订阅链接或本地文件导入":"导入配置后，在这里切换策略组和测试延迟",14,gray);
            hint.setGravity(Gravity.CENTER);pad(hint,0,8);card.addView(hint);
            space(16);button("导入配置",false,this::addMenu);return;
        }
        for(JSONObject entry:Vault.library){
            boolean on=entry==profile;
            LinearLayout card=group();pad(card,17,15);Motion.press(card);
            GradientDrawable shape=new GradientDrawable();shape.setColor(on?(dark?0xff252b4b:0xffe6ebff):paper);shape.setCornerRadius(dp(20));shape.setStroke(dp(1),on?blue:paper);card.setBackground(shape);
            LinearLayout top=box(true);card.addView(top);
            if(on){top.addView(icon(R.drawable.ic_check_circle,blue),dp(22),dp(22));top.addView(new Space(this),dp(8),1);}
            TextView name=label(entry.optString("title"),19,ink);bold(name);name.setSingleLine();name.setEllipsize(TextUtils.TruncateAt.END);flex(top,name);
            ImageView more=icon(R.drawable.ic_dots_three,gray);pad(more,9,9);Motion.press(more);more.setContentDescription("配置操作");top.addView(more,dp(44),dp(44));more.setOnClickListener(v->profileMenu(entry));
            JSONObject data=entry.optJSONObject("data"),q=data.optJSONObject("quota");
            if(q!=null&&q.optLong("total")>0){
                double used=(double)q.optLong("upload")+q.optLong("download");
                card.addView(label(ToolsPanel.size((long)used)+" / "+ToolsPanel.size(q.optLong("total")),15,ink));
                ProgressBar bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);bar.setMax(1000);bar.setProgressTintList(android.content.res.ColorStateList.valueOf(blue));
                int fill=(int)Math.min(1000,1000*used/q.optLong("total"));
                card.addView(bar,-1,dp(16));bar.post(()->bar.setProgress(fill,android.animation.ValueAnimator.areAnimatorsEnabled()));
            }else card.addView(label(data.optJSONArray("names").length()+" 个节点  ·  "+data.optString("format"),15,gray));
            if(q!=null&&q.optLong("expire")>0)card.addView(label("到期 "+java.text.DateFormat.getDateInstance().format(new Date(q.optLong("expire")*1000L)),13,gray));
            TextView updated=label((on?"使用中  ·  ":"")+"更新于 "+java.text.DateFormat.getDateTimeInstance(3,3).format(new Date(entry.optLong("updated"))),13,gray);
            updated.setPadding(0,dp(7),0,0);card.addView(updated);
            if(entry.has("space")){
                String url=entry.optString("url");
                boolean auto=prefs.getBoolean("auto."+url,false),failed=prefs.getBoolean("failed."+url,false);
                String status=auto?"自动同步":"手动同步";
                long checked=prefs.getLong("checked."+url,0);
                if(failed)status+=" · 同步失败，请重试";
                else if(checked>0)status+=" · 已检查 "+java.text.DateFormat.getDateTimeInstance(3,3).format(new Date(checked));
                card.addView(label("个人空间 · "+status,13,failed?red:blue));
            }
            card.setOnClickListener(v->{if(on)profileMenu(entry);else tools.activate(entry);});space(12);
        }
        floating("＋  添加配置",this::addMenu);
    }
    void profileMenu(JSONObject entry){
        if(entry!=profile){new AlertDialog.Builder(this).setTitle(entry.optString("title")).setPositiveButton("使用此配置",(d,i)->tools.activate(entry)).setNegativeButton("取消",null).show();return;}
        ArrayList<String> options=new ArrayList<>();if(!entry.optString("url").startsWith("local:"))options.add("更新订阅");
        if(entry.has("space")){
            options.add("立即同步个人空间");
            options.add(prefs.getBoolean("auto."+entry.optString("url"),false)?"关闭自动同步":"开启自动同步");
        }
        options.add("策略组");options.add("分流规则");options.add("删除配置");
        new AlertDialog.Builder(this).setTitle(entry.optString("title")).setItems(options.toArray(new String[0]),(d,i)->{
            switch(options.get(i)){case "更新订阅":if(editable())download(entry.optString("url"),entry.optString("title"));break;
            case "立即同步个人空间":new PersonalSpace(this).sync(entry);break;
            case "关闭自动同步":case "开启自动同步":new PersonalSpace(this).toggle(entry);break;
            case "策略组":choose();break;case "分流规则":tools.rules();break;
            default:if(editable())new AlertDialog.Builder(this).setTitle("删除当前配置？").setNegativeButton("取消",null).setPositiveButton("删除",(x,w)->{begin("正在删除配置");io.execute(()->{try{Vault.delete(this);
                String url=entry.optString("url");
                prefs.edit().remove("auto."+url).remove("attempt."+url).remove("checked."+url).remove("failed."+url).apply();
            }catch(Exception e){handler.post(()->toast("删除失败"));}handler.post(()->{loading=busy=false;reload();});});}).show();}
        }).show();
    }
    void settings(){
        note("账户");row(group(),R.drawable.ic_lock_key,"个人空间","配对与同步",()->new PersonalSpace(this).open());space(12);
        note("网络工具");LinearLayout b=group();row(b,R.drawable.ic_lightning,"连接","查看当前连接数据",tools::connections);row(b,R.drawable.ic_list_bullets,"规则","查看或修改分流规则",tools::rules);space(12);note("设置");b=group();row(b,R.drawable.ic_shield_check,"网络范围","系统 VPN · IPv4",null);
        row(b,R.drawable.ic_list_bullets,"分应用代理",prefs.getStringSet("bypass",Collections.emptySet()).size()+" 个应用直连",tools::applications);

        row(b,R.drawable.ic_lock_key,"订阅存储","设备加密",null);row(b,R.drawable.ic_gear,"主题",new String[]{"跟随系统","浅色","深色"}[prefs.getInt("appearance",0)],()->{
            String[] themes={"跟随系统","浅色","深色"};
            new AlertDialog.Builder(this).setTitle("主题").setSingleChoiceItems(themes,prefs.getInt("appearance",0),(dialog,i)->{
                prefs.edit().putInt("appearance",i).apply();dialog.dismiss();recreate();
            }).setNegativeButton("取消",null).show();
        });
        note("可在系统快捷设置中添加Miclash开关。首次连接需允许 Android 创建 VPN。Miclash自身的请求不进入 VPN，避免循环转发。此版本未开启 IPv6。");
        space(12);b=group();row(b,R.drawable.ic_arrows_clockwise,"检查更新","2.1.0-beta4",updates::options);
        row(b,R.drawable.ic_info,"关于 Miclash","",this::about);
        row(b,R.drawable.ic_book_open,"开源许可","",()->{
            StringBuilder s=new StringBuilder();
            try{for(String f:new String[]{"Map.txt","Phosphor.txt","GPL.txt"})try(java.io.InputStream in=getAssets().open(f);Scanner sc=new Scanner(in,"UTF-8")){sc.useDelimiter("\\A");s.append(sc.next()).append("\n\n");}alert("开源许可",s.toString());}catch(Exception ex){toast("无法打开许可");}
        });
        note("自动选择会通过候选节点访问 Apple 的网络检测页。只导入你信任的订阅，服务商可能看到连接目标。");
    }
    void about(){alert("Miclash 2.1.0-beta4","基于 Mihomo 1.19.34。支持 Clash 内联节点与通用订阅，可导入手选、自动测速、故障转移和负载均衡组。支持常用域名、IP 网段和 MATCH 规则。外部规则集、地理库和脚本不会加载。\n\n已连接时可以切换模式和手动组，新连接使用新策略。");}
    void choose(){if(profile==null){editor();return;}tab=1;render();}
    void editor(){
        if(!editable())return;
        LinearLayout form=box(false);pad(form,20,8);
        EditText title=new EditText(this);title.setHint("名称（选填）");title.setSingleLine();title.setFilters(new InputFilter[]{new InputFilter.LengthFilter(36)});form.addView(title);
        EditText url=new EditText(this);url.setHint("粘贴订阅链接");url.setSingleLine();url.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);url.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);url.setSaveEnabled(false);form.addView(url);
        TextView hint=label("支持 Clash YAML 和通用订阅。链接仅加密保存在本机。",13,gray);pad(hint,4,8);form.addView(hint);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("添加订阅").setView(form).setNegativeButton("取消",null).setPositiveButton("导入",null).create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);dialog.show();
        dialog.getButton(-1).setOnClickListener(v->{
            String u=url.getText().toString().trim(),t=title.getText().toString().trim();
            if(!u.startsWith("https://")&&!u.startsWith("http://")){url.setError("请输入完整的订阅网址");return;}
            Runnable accept=()->{dialog.dismiss();download(u,t.isEmpty()?"个人订阅":t);};
            if(u.startsWith("http://"))new AlertDialog.Builder(this).setTitle("链接没有加密").setMessage("HTTP 可能泄露订阅凭据。建议改用 HTTPS。").setNegativeButton("取消",null).setPositiveButton("继续",(d,w)->accept.run()).show();else accept.run();
        });
    }
    void begin(String s){loading=busy=true;stage=s;importStart=SystemClock.elapsedRealtime();render();}
    void finishImport(String message, boolean unchanged){
        handler.post(()->{loading=busy=false;if(isDestroyed())return;
            if(unchanged)toast("订阅已经是最新版本");
            else if(message.isEmpty()){tab=1;toast("已载入 "+Vault.cached.optJSONObject("data").optJSONArray("names").length()+" 个节点");}
            else alert("未能导入",message);reload();
        });
    }
    void download(String url,String title){
        begin("正在下载和解析订阅");
        io.execute(()->{
            String msg="";boolean unchanged=false;
            try{
                JSONObject old=null;
                for(JSONObject p:Vault.library)if(url.equals(p.optString("url"))){old=p;break;}
                JSONObject prior=old==null?new JSONObject():old.getJSONObject("data");
                JSONObject data=new JSONObject(Bridge.update(url,prior.optString("etag"),prior.optString("digest")));
                if(data.has("error"))msg=data.getString("error");
                else if(data.optBoolean("unchanged")&&old!=null){unchanged=true;old.put("updated",System.currentTimeMillis());if(data.has("quota"))old.getJSONObject("data").put("quota",data.getJSONObject("quota"));Vault.save(this,old);}
                else {stage="正在加密保存";Vault.save(this,Vault.imported(url,title,data,old));}
            }catch(Exception|LinkageError e){msg="导入失败，请检查订阅和本机存储。";}
            finishImport(msg,unchanged);
        });
    }
    void authorize(){
        try{Intent i=VpnService.prepare(this);if(i==null)connect();else startActivityForResult(i,61);}
        catch(Exception e){alert("无法申请 VPN","请检查系统 VPN 设置。");}
    }
    void connect(){try{startForegroundService(new Intent(this,TunnelService.class).setAction(START));}catch(Exception e){toast("无法启动服务，请检查系统权限。");}}
    @Override protected void onActivityResult(int code,int result,Intent data){super.onActivityResult(code,result,data);if(code==72&&result==RESULT_OK&&data!=null){tools.readFile(data.getData());return;}if(code==61){if(result==RESULT_OK)connect();else toast("未授权 VPN，连接已取消。");}}
}
