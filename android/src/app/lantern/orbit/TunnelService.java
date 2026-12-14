// SPDX-License-Identifier: GPL-3.0-or-later
package app.lantern.orbit;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.net.VpnService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import bridge.Bridge;
import org.json.JSONObject;

public final class TunnelService extends VpnService {
    static final String START="app.lantern.orbit.CONNECT", STOP="app.lantern.orbit.DISCONNECT";
    static final int IDLE=0, STARTING=1, CONNECTED=2, STOPPING=3;
    static volatile int phase=IDLE, actual=-1;
    static volatile long since;
    static volatile String error="";
    private static final String CHANNEL="orbit_vpn";
    private static final int NOTIFICATION=73;
    private static final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private volatile boolean cancelled;
    private ParcelFileDescriptor device;

    @Override public void onCreate(){
        super.onCreate();
        getSystemService(NotificationManager.class).createNotificationChannel(
            new NotificationChannel(CHANNEL,"VPN 连接状态",NotificationManager.IMPORTANCE_LOW));
    }
    private Notification notification(String state){
        PendingIntent show=PendingIntent.getActivity(this,0,
            new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,TunnelService.class).setAction(STOP),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ic_globe)
            .setContentTitle("Miclash").setContentText(state).setContentIntent(show)
            .setOngoing(true).setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PRIVATE)
            .addAction(new Notification.Action.Builder(null,"断开连接",stop).build()).build();
    }
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        if(intent==null || !START.equals(intent.getAction())){
            closeSession("");
            return START_NOT_STICKY;
        }
        if(phase!=IDLE) return START_NOT_STICKY;
        cancelled=false;
        phase=STARTING;
        error="";
        try {
            startForeground(NOTIFICATION,notification("正在连接…"));
            worker.execute(this::connect);
        } catch(RuntimeException ex) {
            error="系统未允许启动 VPN 服务，请检查应用权限。";
            phase=IDLE;
            stopSelf();
        }
        return START_NOT_STICKY;
    }
    private void connect(){
        try {
            go.Seq.setContext(getApplicationContext());
            JSONObject saved=Vault.load(this);
            if(saved==null){failed("请先导入订阅。");return;}
            int mode=getSharedPreferences("options",MODE_PRIVATE).getInt("mode",0);
            String data=saved.getJSONObject("data").toString();
            if(!saved.getJSONObject("data").has("groups"))data=Bridge.upgrade(data,saved.optInt("selected",-1));
            int index=-2;
            if(cancelled)return;
            Builder builder=new Builder().setSession("Miclash").setMtu(1500)
                .addAddress("198.18.0.1",30).addRoute("0.0.0.0",0)
                .addDnsServer("198.18.0.2").addDisallowedApplication(getPackageName())
                .setBlocking(false).setConfigureIntent(PendingIntent.getActivity(this,0,
                    new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
            for(String excluded:getSharedPreferences("options",MODE_PRIVATE).getStringSet("bypass",java.util.Collections.emptySet())){
                try{builder.addDisallowedApplication(excluded);}catch(android.content.pm.PackageManager.NameNotFoundException ignored){}
            }
            if (Build.VERSION.SDK_INT>=29) builder.setMetered(false);
            device=builder.establish();
            if(device==null){failed("未取得 VPN 授权，请重新连接。");return;}
            if(cancelled)return;
            JSONObject result=new JSONObject(Bridge.start(new File(getNoBackupFilesDir(),"engine").getPath(),
                data,index,mode,device.getFd()));
            if(result.has("error")){failed(result.getString("error"));return;}
            main.post(()->{
                if(cancelled)return;
                actual=-1;
                since=SystemClock.elapsedRealtime();
                phase=CONNECTED;
                QuickTile.refresh(this);
                getSystemService(NotificationManager.class).notify(NOTIFICATION,
                    notification("VPN 已连接"));
            });
        }catch(Exception | LinkageError ex) {
            failed("Android 无法建立 VPN（系统接口或应用权限异常）。");
        }
    }
    private void failed(String message){main.post(()->{if(!cancelled)closeSession(message);});}
    private void closeSession(String reason){
        if(cancelled) return;
        cancelled=true;
        phase=STOPPING;
        worker.execute(()->{
            try{Bridge.stop();}catch(LinkageError ignored){}
            if(device!=null){
                try{device.close();}catch(Exception ignored){}
                device=null;
            }
            main.post(()->{
                actual=-1;
                since=0;
                error=reason;
                phase=IDLE;
                QuickTile.refresh(this);
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf();
            });
        });
    }
    @Override public void onRevoke(){main.post(()->closeSession("系统已撤销 VPN 授权。"));}
    @Override public void onDestroy(){
        if(!cancelled && phase!=IDLE)closeSession("");
        super.onDestroy();
    }
}
