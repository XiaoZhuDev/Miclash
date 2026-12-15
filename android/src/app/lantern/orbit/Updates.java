// SPDX-License-Identifier: GPL-3.0-or-later
package app.lantern.orbit;

import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.widget.CheckBox;
import java.util.concurrent.atomic.AtomicBoolean;

final class Updates {
    private static final AtomicBoolean running=new AtomicBoolean();
    private static final String AUTO="updates.auto", LAST="updates.attempt", SKIP="updates.skip";
    private final MainActivity a;
    Updates(MainActivity activity){a=activity;}
    private void downloads(){
        try{a.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(ReleaseInfo.PAGE)));}
        catch(android.content.ActivityNotFoundException ex){a.alert("下载中心",ReleaseInfo.PAGE);}
    }
    void options(){
        CheckBox auto=new CheckBox(a);
        auto.setText("每天首次打开时检查更新");
        auto.setChecked(a.prefs.getBoolean(AUTO,true));
        auto.setOnCheckedChangeListener((v,on)->a.prefs.edit().putBoolean(AUTO,on).apply());
        android.widget.LinearLayout box=a.box(false);a.pad(box,22,8);
        box.addView(auto,-1,-2);
        box.addView(a.label("只向 Miclash 官网读取公开版本信息。不会上传订阅或账号，也不会自动安装。",14,a.gray));
        new AlertDialog.Builder(a).setTitle("版本更新").setView(box)
            .setPositiveButton("立即检查",(d,i)->check(true))
            .setNeutralButton("下载中心",(d,i)->downloads()).setNegativeButton("关闭",null).show();
    }
    void check(boolean manual){
        long now=System.currentTimeMillis();
        if(!manual&&(!a.prefs.getBoolean(AUTO,true)||!ReleaseInfo.due(now,a.prefs.getLong(LAST,0))))return;
        if(!running.compareAndSet(false,true)){if(manual)a.toast("正在检查更新");return;}
        if(manual)a.toast("正在检查更新");
        a.prefs.edit().putLong(LAST,now).apply();
        new Thread(()->{
            try{
                ReleaseInfo next=ReleaseInfo.fetch();
                android.content.pm.PackageInfo current=a.getPackageManager().getPackageInfo(a.getPackageName(),0);
                a.handler.post(()->{
                    if(a.isDestroyed()||a.isFinishing()||!a.hasWindowFocus())return;
                    if(!next.newer(current.versionCode)){
                        if(manual)a.toast("已是最新版本 · "+current.versionName);
                        return;
                    }
                    if(!manual&&(a.busy||!a.prefs.getBoolean(AUTO,true)||next.code<=a.prefs.getInt(SKIP,0)))return;
                    AlertDialog.Builder dialog=new AlertDialog.Builder(a).setTitle("发现新版本 "+next.name)
                        .setMessage(next.notes+"\n\n当前版本  "+current.versionName+"\nSHA-256  "+next.sha256)
                        .setPositiveButton("前往下载",(d,i)->downloads()).setNegativeButton("稍后",null);
                    if(!manual)dialog.setNeutralButton("跳过此版",(d,i)->a.prefs.edit().putInt(SKIP,next.code).apply());
                    dialog.show();
                });
            }catch(Exception ex){
                if(manual)a.handler.post(()->{
                    if(!a.isDestroyed()&&!a.isFinishing())a.toast("暂时无法检查更新，请稍后再试");
                });
            }finally{running.set(false);}
        },"miclash-update").start();
    }
}
