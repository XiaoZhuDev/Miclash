package app.lantern.orbit;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.widget.*;
import android.os.*;
import java.util.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.json.*;
import bridge.Bridge;

final class ToolsPanel {
    private final MainActivity a;
    ToolsPanel(MainActivity owner){a=owner;}
    void chooseFile(){
        if(!a.editable())return;
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        a.startActivityForResult(i,72);
    }
    void readFile(android.net.Uri file){
        if(file==null||!"content".equals(file.getScheme())||!a.editable())return;
        a.begin("正在读取本地文件");
        MainActivity.io.execute(()->{
            String error="";
            try(InputStream in=a.getContentResolver().openInputStream(file);ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] block=new byte[16384];int count;
                while((count=in.read(block))!=-1){if(out.size()+count>4194304)throw new IOException();out.write(block,0,count);}
                JSONObject data=new JSONObject(Bridge.importText(new String(out.toByteArray(),StandardCharsets.UTF_8)));
                if(data.has("error"))error=data.optString("error");
                else{
                    String title="本地配置 "+android.text.format.DateFormat.format("MM-dd HH:mm",new Date());
                    Vault.save(a,Vault.imported("local:"+UUID.randomUUID(),title,data,null));
                }
            }catch(Exception e){error="无法读取文件。请选择 4 MB 以内的 YAML 或节点列表。";}
            a.finishImport(error,false);
        });
    }
    void activate(JSONObject next){
        if(!a.editable()||next==a.profile)return;
        a.begin("正在切换配置");
        MainActivity.io.execute(()->{try{Vault.save(a,next);a.finishImport("",false);}catch(Exception e){a.finishImport("切换失败，原配置已保留。",false);}});
    }
    void rules(){
        if(a.profile==null)return;
        JSONObject data=a.profile.optJSONObject("data");
        JSONArray own=data.optJSONArray("userRules"),remote=data.optJSONArray("rules");
        ArrayList<String> labels=new ArrayList<>();
        int count=own==null?0:own.length();
        for(int i=0;i<count;i++)labels.add("自定义  ·  "+readable(own.optString(i)));
        if(remote!=null)for(int i=0;i<remote.length();i++)labels.add(readable(remote.optString(i)));
        if(labels.isEmpty())labels.add("使用内置分流，可添加优先匹配的域名。");
        new AlertDialog.Builder(a).setTitle("分流规则").setItems(labels.toArray(new String[0]),(d,i)->{
            if(i<count&&a.editable())new AlertDialog.Builder(a).setTitle("移除这条自定义规则？").setMessage(labels.get(i))
                .setNegativeButton("取消",null).setPositiveButton("移除",(x,w)->saveRule(i,null)).show();
            else if(i>=count)a.alert("规则详情",labels.get(i));
        }).setPositiveButton("添加规则",(d,w)->{if(a.editable())addRule();}).setNegativeButton("完成",null).show();
    }
    String readable(String r){
        String[] f=r.split(",");int t=f.length>0&&f[0].equals("MATCH")?1:2;
        if(f.length<=t)return r;
        return (t==1?"其余流量":f[0]+"  "+f[1])+" → "+a.policy.title(f[t]);
    }
    void addRule(){
        EditText input=new EditText(a);input.setSingleLine();input.setHint("例如 example.com");a.pad(input,22,14);
        int[] target={0};
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("匹配域名及其子域名").setView(input)
          .setSingleChoiceItems(new String[]{"默认出口","直连","拒绝"},0,(d,i)->target[0]=i)
          .setNegativeButton("取消",null).setPositiveButton("保存",null).show();
        dialog.getButton(-1).setOnClickListener(v->{
            try{
                String host=java.net.IDN.toASCII(input.getText().toString().trim(),java.net.IDN.USE_STD3_ASCII_RULES).toLowerCase(Locale.ROOT);
                if(!host.contains(".")||host.endsWith(".")||host.length()>253||host.matches("[0-9.]+"))throw new IllegalArgumentException();
                saveRule(-1,"DOMAIN-SUFFIX,"+host+","+new String[]{"MAIN","DIRECT","REJECT"}[target[0]]);dialog.dismiss();
            }catch(Exception e){input.setError("请输入域名，不含协议或路径");}
        });
    }
    void saveRule(int remove,String rule){
        if(!a.editable())return;
        JSONObject p=a.profile;
        a.begin("正在保存规则");
        MainActivity.io.execute(()->{
            String err="";
            try{
                JSONObject copy=new JSONObject(p.toString());JSONObject data=copy.getJSONObject("data");JSONArray old=data.optJSONArray("userRules"),next=new JSONArray();
                if(rule!=null)next.put(rule);
                if(old!=null)for(int i=0;i<old.length();i++){
                    String entry=old.optString(i);
                    if(i!=remove&&(rule==null||!entry.split(",")[1].equals(rule.split(",")[1])))next.put(entry);
                }
                data.put("userRules",next);Vault.save(a,copy);
            }catch(Exception e){err="规则保存失败";}
            String msg=err;
            a.handler.post(()->{MainActivity.loading=a.busy=false;if(!a.isDestroyed()){a.reload();a.toast(msg.isEmpty()?"规则已保存":msg);}});
        });
    }
    void applications(){
        if(!a.editable())return;
        a.toast("正在读取可启动应用…");
        MainActivity.io.execute(()->{
            PackageManager pm=a.getPackageManager();
            Map<String,String> apps=new LinkedHashMap<>();
            for(ResolveInfo r:pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0)){
                String pkg=r.activityInfo.packageName;
                if(!pkg.equals(a.getPackageName()))apps.put(pkg,r.loadLabel(pm).toString());
            }
            ArrayList<String> keys=new ArrayList<>(apps.keySet());
            Collections.sort(keys,Comparator.comparing(apps::get));
            Set<String> bypass=new HashSet<>(a.prefs.getStringSet("bypass",Collections.emptySet()));
            String[] labels=new String[keys.size()];boolean[] checked=new boolean[keys.size()];
            for(int i=0;i<labels.length;i++){String k=keys.get(i);labels[i]=apps.get(k);checked[i]=bypass.contains(k);}
            a.handler.post(()->{
                if(a.isDestroyed())return;
                new AlertDialog.Builder(a).setTitle("勾选不经过 VPN 的应用").setMultiChoiceItems(labels,checked,(d,i,on)->{if(on)bypass.add(keys.get(i));else bypass.remove(keys.get(i));})
                  .setNegativeButton("取消",null).setNeutralButton("全部代理",(d,i)->{a.prefs.edit().remove("bypass").apply();a.render();})
                  .setPositiveButton("保存",(d,i)->{a.prefs.edit().putStringSet("bypass",bypass).apply();a.render();}).show();
            });
        });
    }
    void connections(){
        if(TunnelService.phase!=TunnelService.CONNECTED){a.toast("连接后可查看当前网络请求");return;}
        ListView list=new ListView(a);
        ArrayList<String> ids=new ArrayList<>(),labels=new ArrayList<>();
        ArrayAdapter<String> adapter=new ArrayAdapter<>(a,android.R.layout.simple_list_item_1,labels);list.setAdapter(adapter);
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("活动连接").setView(list).setPositiveButton("完成",null).setNeutralButton("断开全部",null).show();
        dialog.getButton(-3).setOnClickListener(v->new AlertDialog.Builder(a).setTitle("断开所有活动连接？").setMessage("VPN 将保持运行。").setPositiveButton("断开",(d,i)->MainActivity.io.execute(()->Bridge.closeConnection("*"))).setNegativeButton("取消",null).show());
        list.setOnItemClickListener((p,v,i,l)->{
            if(i>=ids.size())return;String id=ids.get(i);
            new AlertDialog.Builder(a).setTitle("连接详情").setMessage(labels.get(i)).setPositiveButton("断开此连接",(d,w)->MainActivity.io.execute(()->Bridge.closeConnection(id))).setNegativeButton("返回",null).show();
        });
        Runnable refresh=new Runnable(){public void run(){
            if(!dialog.isShowing()||a.isDestroyed())return;
            MainActivity.io.execute(()->{
                ArrayList<String> current=new ArrayList<>(),lines=new ArrayList<>();
                try{
                    JSONArray rows=new JSONArray(Bridge.connections());
                    for(int j=0;j<rows.length();j++){
                        JSONObject r=rows.getJSONObject(j);current.add(r.getString("id"));JSONArray chain=r.optJSONArray("chain");
                        StringJoiner via=new StringJoiner(" › ");
                        if(chain!=null)for(int i=chain.length()-1;i>=0;i--){String id=chain.optString(i);via.add(a.policy==null?id:a.policy.title(id));}
                        lines.add(r.optString("host")+"\n"+r.optString("rule")+"  ·  "+via+"\n↑ "+size(r.optLong("up"))+"      ↓ "+size(r.optLong("down")));
                    }
                }catch(Exception ignored){}
                a.handler.post(()->{
                    if(!dialog.isShowing()||a.isDestroyed())return;
                    ids.clear();ids.addAll(current);labels.clear();labels.addAll(lines);if(lines.isEmpty())labels.add("暂无活动连接");
                    adapter.notifyDataSetChanged();dialog.setTitle("活动连接 · "+ids.size());a.handler.postDelayed(this,1800);
                });
            });
        }};
        refresh.run();
    }
    static String size(long x){return x<1024?x+" B":x<1048576?String.format(Locale.ROOT,"%.1f KB",x/1024.0):String.format(Locale.ROOT,"%.1f MB",x/1048576.0);}
}
