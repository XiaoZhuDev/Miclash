package app.lantern.orbit;

import android.service.quicksettings.*;
import android.app.PendingIntent;
import android.os.Build;
import android.content.*;
import android.net.VpnService;
import static app.lantern.orbit.TunnelService.*;

public final class QuickTile extends TileService {
    static void refresh(Context c){
        try{requestListeningState(c,new ComponentName(c,QuickTile.class));}catch(RuntimeException ignored){}
    }
    @Override public void onStartListening(){
        Tile t=getQsTile();if(t==null)return;
        t.setState(phase==CONNECTED?Tile.STATE_ACTIVE:Tile.STATE_INACTIVE);
        t.setLabel(phase==STARTING?"正在连接":"Miclash");t.updateTile();
    }
    private void open(){
        Intent i=new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if(Build.VERSION.SDK_INT>=34)startActivityAndCollapse(PendingIntent.getActivity(this,31,i,PendingIntent.FLAG_IMMUTABLE));
        else startActivityAndCollapse(i);
    }
    @Override public void onClick(){
        if(isLocked()){unlockAndRun(this::toggle);return;}
        toggle();
    }
    private void toggle(){
        try{
            if(phase==IDLE&&(VpnService.prepare(this)!=null||!new java.io.File(getNoBackupFilesDir(),"orbit.bin").exists())){open();return;}
            if(phase==IDLE)startForegroundService(new Intent(this,TunnelService.class).setAction(START));
            else startService(new Intent(this,TunnelService.class).setAction(STOP));
            onStartListening();
        }catch(RuntimeException e){open();}
    }
}
