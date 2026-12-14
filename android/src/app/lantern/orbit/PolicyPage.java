package app.lantern.orbit;
import android.graphics.Typeface;
import android.text.*;
import android.view.*;
import android.widget.*;
import bridge.Bridge;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.*;
import static app.lantern.orbit.TunnelService.*;

final class PolicyPage extends BaseAdapter {
    final MainActivity a;
    final JSONObject data;
    final LinkedHashMap<String,JSONObject> groups=new LinkedHashMap<>();
    final Map<String,Integer> delays=new HashMap<>();
    final ArrayList<String> rows=new ArrayList<>();
    final ExecutorService tests=Executors.newFixedThreadPool(6);
    String active="MAIN",search="";
    int sort=0,remaining=0;
    int totalTests;
    ProgressBar testProgress;
    String confirmedMember;

    volatile int generation=0;
    JSONObject live=new JSONObject();
    TextView groupTitle,subtitle,test,order;
    GridView grid;
    HorizontalScrollView strip;
    LinearLayout tabs;
    EditText query;
    final Map<String,TextView> chips=new HashMap<>();
    final Map<String,Integer> offsets=new HashMap<>();
    final Set<String> pending=new HashSet<>();
    PolicyPage(MainActivity a,JSONObject data){
        this.a=a;this.data=data;
        JSONArray gs=data.optJSONArray("groups");
        for(int i=0;i<gs.length();i++){JSONObject g=gs.optJSONObject(i);groups.put(g.optString("id"),g);}
        if(data.optJSONArray("rules")!=null&&groups.size()>2)active=gs.optJSONObject(2).optString("id");
    }
    void dispose(){generation++;tests.shutdownNow();}
    String title(String id){
        if(groups.containsKey(id))return groups.get(id).optString("name");
        if(id.length()>1&&id.charAt(0)=='P'&&Character.isDigit(id.charAt(1)))return data.optJSONArray("names").optString(Integer.parseInt(id.substring(1)));
        return id.equals("DIRECT")?"直连":id.equals("REJECT")?"拒绝":id;
    }
    String kind(String id){
        if(!groups.containsKey(id))return id.startsWith("P")?data.optJSONArray("nodes").optJSONObject(Integer.parseInt(id.substring(1))).optString("type").toUpperCase(Locale.ROOT):"内置策略";
        switch(groups.get(id).optString("kind")){
            case "url-test":return "自动测速";case "fallback":return "故障转移";case "load-balance":return "负载均衡";default:return "手动选择";
        }
    }
    String selected(String id){
        if(phase==CONNECTED&&live.has(id))return live.optString(id);
        JSONObject picks=data.optJSONObject("picks");
        if(picks!=null&&picks.has(id))return picks.optString(id);
        return groups.get(id).optJSONArray("items").optString(0);
    }
    String path(String id){
        String text="";
        for(int i=0;i<5&&groups.containsKey(id);i++){
            if(!groups.get(id).optString("kind").equals("select")&&(phase!=CONNECTED||!live.has(id)))return text.isEmpty()?kind(id):text;
            id=selected(id);text+=(text.isEmpty()?"":" › ")+title(id);
        }
        return text;
    }
    void view(LinearLayout page){
        LinearLayout head=a.box(true);page.addView(head,-1,-2);
        TextView title=a.label("代理",32,a.ink);title.setTypeface(Typeface.DEFAULT_BOLD);a.flex(head,title);
        test=a.label("",14,-1);a.pad(test,15,10);test.setOnClickListener(v->testGroup());
        a.round(test,a.dark?0xff4d51d8:a.blue,23);Motion.press(test);
        test.setGravity(Gravity.CENTER);test.setMinimumHeight(a.dp(44));head.addView(test);
        LinearLayout bar=a.box(true);a.round(bar,a.paper,18);a.pad(bar,14,13);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.setMargins(0,a.dp(12),0,a.dp(10));page.addView(bar,p);
        LinearLayout left=a.box(false);groupTitle=a.label("",18,a.ink);a.bold(groupTitle);groupTitle.setSingleLine();groupTitle.setEllipsize(TextUtils.TruncateAt.END);left.addView(groupTitle);subtitle=a.label("",13,a.gray);subtitle.setSingleLine();subtitle.setEllipsize(TextUtils.TruncateAt.END);left.addView(subtitle);a.flex(bar,left);
        bar.addView(a.icon(R.drawable.ic_caret_down,a.blue),a.dp(22),a.dp(22));bar.setOnClickListener(v->menu());Motion.press(bar);
        testProgress=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
        testProgress.setProgressTintList(android.content.res.ColorStateList.valueOf(a.blue));
        page.addView(testProgress,-1,a.dp(4));
        strip=new HorizontalScrollView(a);strip.setHorizontalScrollBarEnabled(false);
        tabs=a.box(true);strip.addView(tabs);page.addView(strip,-1,-2);a.pad(strip,0,7);
        chips.clear();
        for(String id:groups.keySet()){
            TextView item=a.label(title(id),14,a.gray);
            item.setSingleLine();item.setEllipsize(TextUtils.TruncateAt.END);item.setMaxWidth(a.dp(199));
            a.pad(item,14,10);a.bold(item);tabs.addView(item);tabs.addView(new Space(a),a.dp(4),1);
            chips.put(id,item);Motion.press(item);
            item.setOnClickListener(v->{if(!id.equals(active))open(id);});
        }
        highlight(null);
        LinearLayout filter=a.box(true);page.addView(filter,-1,-2);
        query=new EditText(a);query.setHint("搜索节点或策略组");query.setTextSize(15);query.setTextColor(a.ink);query.setHintTextColor(a.gray);query.setSingleLine();query.setText(search);a.round(query,a.paper,16);a.pad(query,13,10);a.flex(filter,query);
        query.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){}public void afterTextChanged(Editable s){search=s.toString();filter();}});
        order=a.label("",14,a.blue);a.pad(order,10,12);filter.addView(order);Motion.press(order);order.setOnClickListener(v->{sort=(sort+1)%3;filter();});
        grid=new GridView(a);grid.setNumColumns(a.getResources().getConfiguration().fontScale>1.25f||a.getResources().getConfiguration().screenWidthDp<345?1:2);grid.setHorizontalSpacing(a.dp(9));grid.setVerticalSpacing(a.dp(9));grid.setPadding(0,a.dp(12),0,a.dp(14));grid.setClipToPadding(false);grid.setAdapter(this);
        grid.setOnItemClickListener((parent,v,i,l)->select(rows.get(i)));grid.setOnItemLongClickListener((parent,v,i,l)->{String id=rows.get(i);if(groups.containsKey(id))open(id);else if(id.startsWith("P"))startTests(Collections.singleton(id));return true;});
        page.addView(grid,new LinearLayout.LayoutParams(-1,0,1));
        TextView tip=a.label("点按选择，长按测速或进入子组",12,a.gray);
        tip.setGravity(Gravity.CENTER);a.pad(tip,0,6);page.addView(tip,-1,-2);
        filter();grid.setSelection(offsets.getOrDefault(active,0));
        grid.setVerticalScrollBarEnabled(false);
        arrive();
    }
    void arrive(){
        if(!android.animation.ValueAnimator.areAnimatorsEnabled())return;
        android.view.animation.AnimationSet motion=new android.view.animation.AnimationSet(true);
        motion.addAnimation(new android.view.animation.AlphaAnimation(.3f,1f));
        motion.addAnimation(new android.view.animation.TranslateAnimation(0,0,a.dp(14),0));
        motion.setDuration(240);motion.setInterpolator(new android.view.animation.DecelerateInterpolator(2));
        grid.setLayoutAnimation(new android.view.animation.LayoutAnimationController(motion,.08f));
        grid.scheduleLayoutAnimation();
    }
    void highlight(String previous){
        TextView old=chips.get(previous);
        if(old!=null){old.setSelected(false);old.setBackground(null);old.setTextColor(a.gray);}
        TextView chip=chips.get(active);
        if(chip==null)return;
        a.round(chip,a.dark?0xff30365e:0xffe0e4ff,22);chip.setTextColor(a.blue);chip.setSelected(true);
        strip.post(()->{
            if(!chip.isAttachedToWindow())return;
            int x=Math.max(0,chip.getLeft()+(chip.getWidth()-strip.getWidth())/2);
            if(previous==null||!android.animation.ValueAnimator.areAnimatorsEnabled())strip.scrollTo(x,0);
            else strip.smoothScrollTo(x,0);
        });
    }
    void menu(){
        ArrayList<String> ids=new ArrayList<>(groups.keySet());String[] labels=new String[ids.size()];
        for(int i=0;i<ids.size();i++){String id=ids.get(i);labels[i]=title(id)+"  ·  "+kind(id)+"  ("+groups.get(id).optJSONArray("items").length()+")";}
        new android.app.AlertDialog.Builder(a).setTitle("策略组").setSingleChoiceItems(labels,ids.indexOf(active),(d,i)->{d.dismiss();open(ids.get(i));}).setNegativeButton("取消",null).show();
    }
    void open(String id){
        if(active.equals(id))return;
        String previous=active;
        if(search.isEmpty())offsets.put(active,Math.max(0,grid.getFirstVisiblePosition()));
        active=id;confirmedMember=null;
        if(search.isEmpty())filter();else query.setText("");
        highlight(previous);
        grid.setSelection(offsets.getOrDefault(id,0));arrive();Motion.enter(subtitle,a.dp(6),true);
    }
    void filter(){
        rows.clear();JSONArray members=groups.get(active).optJSONArray("items");
        for(int i=0;i<members.length();i++){String id=members.optString(i);if(title(id).toLowerCase(Locale.ROOT).contains(search.trim().toLowerCase(Locale.ROOT)))rows.add(id);}
        if(sort==1)Collections.sort(rows,Comparator.comparingInt(id->{Integer ms=delays.get(id);return ms==null?100000:ms<0?200000:ms;}));
        if(sort==2)Collections.sort(rows,Comparator.comparing(this::title,String.CASE_INSENSITIVE_ORDER));
        order.setText(new String[]{"原始顺序","延迟优先","名称排序"}[sort]+" ↕");
        refresh();
    }
    void refresh(){
        if(groupTitle==null)return;
        groupTitle.setText(title(active)+"  ·  "+rows.size());
        subtitle.setText(kind(active)+"  ·  "+(rows.isEmpty()?"没有匹配项":path(active)));
        testProgress.setVisibility(remaining>0 ? View.VISIBLE : View.INVISIBLE);
        testProgress.setMax(Math.max(totalTests,1));
        testProgress.setProgress(totalTests-remaining,android.animation.ValueAnimator.areAnimatorsEnabled());
        test.setText(remaining>0?"停止测速 ("+remaining+")":"延迟测试");
        notifyDataSetChanged();
    }
    void select(String id){
        if(!groups.get(active).optString("kind").equals("select")){
            if(groups.containsKey(id))open(id);else a.toast("这个组由策略自动选择，请在手动组中选节点。");return;
        }
        if(phase==STARTING||phase==STOPPING||a.busy)return;
        String g=active;JSONObject profile=a.profile;
        a.io.execute(()->{
            try{
                if(phase==CONNECTED&&!Bridge.pick(g,id))throw new Exception();
                JSONObject picks=data.optJSONObject("picks");if(picks==null){picks=new JSONObject();data.put("picks",picks);}
                picks.put(g,id);Vault.save(a,profile);
                a.handler.post(()->{if(a.isDestroyed() || a.policy!=this)return;
                    live.remove(g);if(g.equals(active) && a.tab==1){
                        confirmedMember=id;grid.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                        grid.announceForAccessibility(title(g)+"已选择"+title(id));
                    }else if(a.tab==0)a.dashboard.updateRoute();
                    refresh();});
            }catch(Exception ex){a.handler.post(()->a.toast("策略切换或保存失败，请重试。"));}
        });
    }
    void collect(String id,Set<String> seen,Set<String> nodes){
        if(!seen.add(id))return;if(id.startsWith("P")){nodes.add(id);return;}
        if(!groups.containsKey(id))return;JSONArray members=groups.get(id).optJSONArray("items");
        for(int i=0;i<members.length();i++)collect(members.optString(i),seen,nodes);
    }
    void testGroup(){
        if(remaining>0){generation++;pending.clear();remaining=0;refresh();return;}
        Set<String> nodes=new LinkedHashSet<>();collect(active,new HashSet<>(),nodes);startTests(nodes);
    }
    void startTests(Set<String> ids){
        if(ids.isEmpty()){a.toast("当前组没有可测速节点");return;}
        int token=++generation;pending.clear();pending.addAll(ids);totalTests=ids.size();remaining=totalTests;refresh();
        for(String id:ids)tests.execute(()->{
            if(token!=generation)return;
            JSONObject n=data.optJSONArray("nodes").optJSONObject(Integer.parseInt(id.substring(1)));
            int ms=(int)Bridge.ping(n.toString());
            a.handler.post(()->{if(token!=generation||a.isDestroyed())return;pending.remove(id);delays.put(id,ms);if(--remaining==0){filter();if(a.tab==1 && test.isShown())Motion.confirm(test);}else if(remaining%4==0)refresh();});
        });
    }
    public int getCount(){return rows.size();}
    public Object getItem(int pos){return rows.get(pos);}
    public long getItemId(int pos){return pos;}
    final class Cell extends LinearLayout {
        final TextView name,protocol,result;
        final ImageView badge;
        final android.graphics.drawable.GradientDrawable shape=new android.graphics.drawable.GradientDrawable();
        Cell(){
            super(a);setOrientation(VERTICAL);a.pad(this,13,13);
            LinearLayout top=a.box(true);addView(top,-1,-2);
            name=a.label("",15,a.ink);a.bold(name);name.setSingleLine();
            name.setEllipsize(TextUtils.TruncateAt.MIDDLE);a.flex(top,name);
            badge=a.icon(R.drawable.ic_check,-1);a.pad(badge,3,3);
            a.round(badge,a.dark?0xff565cdd:a.blue,14);top.addView(badge,a.dp(20),a.dp(20));
            protocol=a.label("",12,a.gray);protocol.setSingleLine();protocol.setEllipsize(TextUtils.TruncateAt.END);
            protocol.setPadding(0,a.dp(18),0,a.dp(4));addView(protocol,-1,-2);
            result=a.label("",13,a.gray);result.setSingleLine();result.setEllipsize(TextUtils.TruncateAt.END);
            a.bold(result);addView(result,-1,-2);setMinimumHeight(a.dp(106));
            shape.setCornerRadius(a.dp(20));setBackground(shape);
        }
        void bind(String id,boolean chosen){
            if(!id.equals(getTag())){
                animate().cancel();setScaleX(1);setScaleY(1);setTag(id);
                badge.animate().cancel();badge.setScaleX(1);badge.setScaleY(1);
            }
            shape.setStroke(a.dp(1),chosen?a.blue:a.paper);
            shape.setColor(chosen?(a.dark?0xff282e50:0xffe6eaff):a.paper);
            badge.setVisibility(chosen?VISIBLE:GONE);
            name.setText(title(id));name.setTextColor(chosen?a.blue:a.ink);
            protocol.setText(kind(id));
            Integer ms=delays.get(id);boolean waiting=pending.contains(id);
            String hint=groups.containsKey(id)?path(id):!id.startsWith("P")?title(id):
                waiting?"测速中…":ms==null?"待测速":ms<0?"超时":ms+" ms";
            result.setText(hint.isEmpty()?"自动选择":hint);
            result.setTextColor(waiting?a.blue:ms==null?a.gray:ms<0?a.red:
                ms<300?(a.dark?0xff57e6be:0xff00785e):a.gray);
            setContentDescription((chosen?"已选中，":"")+name.getText()+" "+protocol.getText()+" "+result.getText());
            if(id.equals(confirmedMember)&&chosen){
                confirmedMember=null;Motion.confirm(this);
                if(android.animation.ValueAnimator.areAnimatorsEnabled()){
                    badge.setScaleX(.45f);badge.setScaleY(.45f);
                    badge.animate().scaleX(1).scaleY(1).setDuration(330)
                        .setInterpolator(new android.view.animation.OvershootInterpolator(2)).start();
                }
            }
        }
    }
    public View getView(int pos,View recycled,ViewGroup parent){
        Cell cell=recycled==null?new Cell():(Cell)recycled;
        String id=rows.get(pos);
        cell.bind(id,id.equals(selected(active))&&(groups.get(active).optString("kind").equals("select")||phase==CONNECTED&&live.has(active)));
        return cell;
    }
}
