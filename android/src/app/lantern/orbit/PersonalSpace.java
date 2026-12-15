// SPDX-License-Identifier: GPL-3.0-or-later
package app.lantern.orbit;

import android.app.AlertDialog;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.*;
import bridge.Bridge;

final class PersonalSpace {
    private static final String DEFAULT_SITE="https://miclash.hdtysport.cn";
    private final MainActivity a;
    private JSONObject account;
    private static final AtomicBoolean checking=new AtomicBoolean();
    PersonalSpace(MainActivity owner){a=owner;}

    private interface Work {Runnable run() throws Exception;}
    private void task(String title,Work work){
        if(a.busy)return;
        a.begin(title);
        MainActivity.io.execute(()->{
            Runnable done;
            try{done=work.run();}
            catch(SpaceHttp.Refused e){
                if(e.status==401){
                    Vault.forgetAccount(a);
                    done=()->a.alert("授权失效","请在个人空间重新配对。已导入的配置仍保留在本机。");
                }else if(e.status==403)done=()->a.alert("配对失败","请核对控制台地址并重新生成配对码。");
                else if(e.status==429)done=()->a.alert("请求过于频繁","请稍后再试。");
                else done=()->failure("服务器没有完成请求，请检查来源是否存在及格式是否一致。");
            }catch(SpaceSync.Changed e){
                done=()->a.alert("同步已暂停","账号或来源已变更。请在个人空间重新选择来源。原配置已保留。");
            }catch(Exception|LinkageError e){
                done=()->failure("请检查 HTTPS 地址、证书和网络，或稍后重试。");
            }
            final Runnable finish=done;
            a.handler.post(()->{
                MainActivity.loading=a.busy=false;
                if(a.isDestroyed()||a.isFinishing())return;
                a.reload();
                if(!a.isChangingConfigurations())finish.run();
            });
        });
    }
    void open(){
        task("正在打开个人空间",()->{
            account=Vault.account(a);
            if(account==null)return this::pair;
            return status();
        });
    }
    private void failure(String reason){
        new AlertDialog.Builder(a).setTitle("个人空间暂不可用").setMessage(reason)
            .setPositiveButton("重试",(d,i)->open()).setNegativeButton("取消",null)
            .setNeutralButton("清除本机授权",(d,i)->confirmForget()).show();
    }
    private void confirmForget(){
        new AlertDialog.Builder(a).setTitle("清除本机授权？")
            .setMessage("此操作只清除手机保存的授权。请在网页账户设置里撤销设备。已导入的配置将保留。")
            .setPositiveButton("清除",(d,i)->task("正在清除授权",()->{Vault.forgetAccount(a);return ()->a.toast("本机授权已清除");}))
            .setNegativeButton("取消",null).show();
    }
    private void pair(){
        LinearLayout form=a.box(false);a.pad(form,22,12);
        form.addView(a.label("在自己的 Miclash 控制台打开「账户设置」，生成 5 分钟有效的配对码。公开演示站不支持配对。",14,a.gray));
        EditText site=new EditText(a);site.setHint("https://你的控制台域名");
        site.setSingleLine();site.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        site.setText(DEFAULT_SITE);
        site.setSelectAllOnFocus(true);
        form.addView(site,-1,-2);
        Button web=new Button(a);
        web.setText("打开官网获取配对码");
        web.setOnClickListener(v->{
            try{
                a.startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse(DEFAULT_SITE+"/#account")));
            }catch(android.content.ActivityNotFoundException e){a.toast("请在浏览器打开官网的账户设置");}
        });
        form.addView(web,-1,-2);
        site.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){
                web.setVisibility(DEFAULT_SITE.contentEquals(s)?View.VISIBLE:View.GONE);
            }
            public void afterTextChanged(android.text.Editable s){}
        });
        EditText code=new EditText(a);code.setHint("一次性配对码");code.setSingleLine();
        code.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        code.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);code.setSaveEnabled(false);
        form.addView(code,-1,-2);
        form.addView(a.label("请核对地址。该设备将获得 30 天只读权限，可查看本人用量及导入个人节点。",13,a.gray));
        ScrollView scroll=new ScrollView(a);scroll.addView(form);
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("配对个人空间").setView(scroll)
            .setNegativeButton("取消",null).setPositiveButton("配对",null).create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);dialog.show();
        dialog.getButton(-1).setOnClickListener(v->{
            String server;
            try{server=SpaceHttp.origin(site.getText().toString());}
            catch(IllegalArgumentException e){site.setError("仅填写 HTTPS 站点地址，不包含路径");return;}
            String key=code.getText().toString().trim();
            if(!key.matches("[A-Za-z0-9_-]{22}")){code.setError("请粘贴完整配对码");return;}
            code.setText("");dialog.dismiss();
            task("正在配对",()->{
                String result=SpaceHttp.post(server,"pair","",new JSONObject().put("code",key).toString());
                String token=new JSONObject(result).getString("token");
                if(!token.matches("[A-Za-z0-9_-]{43}"))throw new JSONException("invalid");
                account=new JSONObject().put("server",server).put("token",token);
                Vault.link(a,account);
                return status();
            });
        });
    }
    private String call(String action,String payload) throws Exception {
        return SpaceHttp.post(account.getString("server"),action,account.getString("token"),payload);
    }
    private Runnable status() throws Exception {
        JSONObject info=new JSONObject(call("status","{}"));
        JSONArray rows=info.getJSONArray("sources");
        String used=String.format(Locale.ROOT,"%.2f MB",info.getDouble("used")/1000000);
        String text=info.getString("login")+"  ·  "+info.getString("device")+"\n"+account.getString("server")+
            "\n\n今日自建节点用量  "+used+"\n"+(rows.length()==0?"请先在网页中添加个人订阅源。":rows.length()+" 份来源可供导入，仅同步节点。");
        return ()->{
            AlertDialog.Builder b=new AlertDialog.Builder(a).setTitle("个人空间").setMessage(text)
                .setNegativeButton("关闭",null).setNeutralButton("解除配对",(d,i)->unlink());
            if(rows.length()>0)b.setPositiveButton("选择来源",(d,i)->select(info));
            b.show();
        };
    }
    private void unlink(){
        new AlertDialog.Builder(a).setTitle("解除配对？").setMessage("撤销本设备授权，保留已导入的本地配置。")
            .setNegativeButton("取消",null).setPositiveButton("解除",(d,i)->task("正在解除配对",()->{
                call("disconnect","{}");Vault.forgetAccount(a);return ()->a.toast("已解除配对");
            })).show();
    }
    private void select(JSONObject info){
        if(!a.editable())return;
        JSONArray rows=info.optJSONArray("sources");
        String[] labels=new String[rows.length()];
        boolean[] selected=new boolean[rows.length()];
        for(int i=0;i<rows.length();i++){
            JSONObject row=rows.optJSONObject(i);
            if(row==null){a.toast("来源信息异常");return;}
            labels[i]=row.optString("name")+"\n"+row.optString("format")+"  ·  "+row.optInt("count")+" 个节点";
        }
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("选择同格式的来源")
            .setMultiChoiceItems(labels,selected,(d,i,v)->selected[i]=v)
            .setNegativeButton("取消",null).setPositiveButton("导入或更新",null).show();
        dialog.getButton(-1).setOnClickListener(v->{
            JSONArray ids=new JSONArray();String format="",name="";
            for(int i=0;i<selected.length;i++)if(selected[i]){
                JSONObject row=rows.optJSONObject(i);
                if(ids.length()>0&&!format.equals(row.optString("format"))){a.toast("请将不同格式分开导入");return;}
                ids.put(row.optLong("id"));format=row.optString("format");name=row.optString("name");
            }
            if(ids.length()==0){a.toast("请选择来源");return;}
            if(ids.length()>24){a.toast("每份配置最多选择 24 个来源");return;}
            if(!a.editable())return;
            dialog.dismiss();
            String title=ids.length()==1?name:"个人空间 · "+ids.length()+" 份来源";
            task("正在导入个人节点",()->{
                SpaceSync link=new SpaceSync(account.getString("server"),info,ids);
                JSONObject old=null;
                for(JSONObject p:Vault.library)if(link.url.equals(p.optString("url"))){old=p;break;}
                return update(link,title,old,true);
            });
        });
    }

    private void checked(String url){
        a.prefs.edit().putLong("checked."+url,System.currentTimeMillis()).remove("failed."+url).apply();
    }
    private JSONObject parse(String raw) throws Exception {
        JSONObject data=new JSONObject(Bridge.importText(raw));
        if(data.has("error")||data.getJSONArray("names").length()==0)return null;
        return data;
    }
    private Runnable update(SpaceSync link,String title,JSONObject old,boolean activate) throws Exception {
        String raw=link.fetch(account), digest=SpaceSync.hash(raw);
        boolean same=old!=null&&digest.equals(old.getJSONObject("space").optString("digest"))
            &&link.metadata(digest).getString("identity").equals(old.getJSONObject("space").optString("identity"));
        JSONObject next=old;
        if(!same){
            JSONObject data=parse(raw);
            if(data==null)return ()->a.alert("同步失败","没有可导入的节点，原配置已保留。");
            next=Vault.imported(link.url,title,data,old).put("space",link.metadata(digest));
        }
        if(TunnelService.phase!=TunnelService.IDLE||(!activate&&Vault.cached!=old))
            return ()->a.toast("连接或配置已变更，请断开后重试");
        if(!same||next!=Vault.cached)Vault.save(a,next);
        checked(link.url);
        int count=next.getJSONObject("data").getJSONArray("names").length();
        return ()->{if(activate){a.tab=1;a.reload();}a.toast(same?"已是最新配置":"已同步 "+count+" 个节点");};
    }
    void sync(JSONObject entry){
        if(!a.editable()||entry!=Vault.cached)return;
        task("正在同步个人空间",()->{
            account=Vault.account(a);
            if(account==null)return this::pair;
            SpaceSync link=SpaceSync.verify(account.getString("server"),new JSONObject(call("status","{}")),entry);
            return update(link,entry.getString("title"),entry,false);
        });
    }
    void toggle(JSONObject entry){
        String key="auto."+entry.optString("url");
        if(a.prefs.getBoolean(key,false)){
            a.prefs.edit().remove(key).apply();a.reload();return;
        }
        new AlertDialog.Builder(a).setTitle("开启自动同步？")
            .setMessage("打开应用且未连接时，每 6 小时最多检查一次当前配置。同步网站已保存的节点，原始订阅需在网页刷新。")
            .setPositiveButton("开启",(d,i)->{a.prefs.edit().putBoolean(key,true).apply();a.reload();})
            .setNegativeButton("取消",null).show();
    }
    // Network work must not queue ahead of user actions on the app's serial executor.
    void checkOnOpen(JSONObject entry){
        String url=entry.optString("url");
        if(!a.prefs.getBoolean("auto."+url,false)||
            !SpaceSync.due(System.currentTimeMillis(),a.prefs.getLong("attempt."+url,0))||
            !SpaceSync.due(System.currentTimeMillis(),a.prefs.getLong("checked."+url,0))||
            !checking.compareAndSet(false,true))return;
        a.prefs.edit().putLong("attempt."+url,System.currentTimeMillis()).apply();
        new Thread(()->{
            try{
                account=Vault.account(a);
                if(account==null)throw new SpaceSync.Changed();
                SpaceSync link=SpaceSync.verify(account.getString("server"),new JSONObject(call("status","{}")),entry);
                String raw=link.fetch(account), digest=SpaceSync.hash(raw);
                if(digest.equals(entry.getJSONObject("space").getString("digest"))){
                    checked(url);return;
                }
                JSONObject data=parse(raw);
                if(data==null)throw new JSONException("empty");
                a.handler.post(()->commit(entry,link,digest,data));
            }catch(Exception|LinkageError ex){
                a.prefs.edit().putBoolean("failed."+url,true).apply();
                a.handler.post(()->{if(!a.isDestroyed()&&a.profile==entry&&a.tab==2&&!a.busy)a.reload();});
            }finally{checking.set(false);}
        },"space-sync").start();
    }
    private void commit(JSONObject entry,SpaceSync link,String digest,JSONObject data){
        if(a.isDestroyed()||a.isFinishing()||!a.hasWindowFocus()||a.busy||MainActivity.loading||
            TunnelService.phase!=TunnelService.IDLE||entry!=Vault.cached||!a.prefs.getBoolean("auto."+link.url,false)){
            a.prefs.edit().remove("attempt."+link.url).apply();return;
        }
        a.begin("正在保存个人空间配置");
        MainActivity.io.execute(()->{
            try{
                JSONObject current=Vault.account(a);
                if(entry==Vault.cached&&TunnelService.phase==TunnelService.IDLE&&current!=null&&
                    account.getString("token").equals(current.getString("token"))&&
                    account.getString("server").equals(current.getString("server"))){
                    JSONObject next=Vault.imported(link.url,entry.getString("title"),data,entry);
                    Vault.save(a,next.put("space",link.metadata(digest)));
                    checked(link.url);
                }
            }catch(Exception e){a.prefs.edit().putBoolean("failed."+link.url,true).apply();}
            finally{a.handler.post(()->{
                MainActivity.loading=a.busy=false;
                if(!a.isDestroyed())a.reload();
            });}
        });
    }
}
