// SPDX-License-Identifier: GPL-3.0-or-later
package app.lantern.orbit;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONArray;
import org.json.JSONObject;

/** The first item in the encrypted library is active. Legacy single profiles migrate on first load. */
final class Vault {
    static volatile JSONObject cached;
    static volatile JSONObject[] library=new JSONObject[0];
    static volatile boolean ready;
    static synchronized JSONObject load(Context context) throws Exception {
        if(ready)return cached;
        JSONObject p=read(context);
        if(p!=null&&!p.getJSONObject("data").has("groups")){
            JSONObject upgraded=new JSONObject(bridge.Bridge.upgrade(p.getJSONObject("data").toString(),p.optInt("selected",-1)));
            if(!upgraded.has("groups"))throw new IllegalStateException();
            p.put("data",upgraded);save(context,p);
        }
        cached=p; ready=true;return p;
    }
    private static final String ALIAS = "orbit.profile.v1";
    private static final String ALG = "AES/GCM/NoPadding";
    private static AtomicFile file(Context context) {
        return new AtomicFile(new File(context.getNoBackupFilesDir(), "orbit.bin"));
    }
    private static SecretKey key(boolean create) throws Exception {
        return key(ALIAS,create);
    }
    private static SecretKey key(String alias,boolean create) throws Exception {
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(alias)) return (SecretKey)ks.getKey(alias,null);
        if (!create) throw new IllegalStateException("Missing key");
        KeyGenerator gen=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return gen.generateKey();
    }
    private static final String ACCOUNT = "miclash.account.v1";
    private static AtomicFile accountFile(Context c){
        return new AtomicFile(new File(c.getNoBackupFilesDir(),"account.bin"));
    }
    static synchronized void forgetAccount(Context c){accountFile(c).delete();}
    static synchronized void link(Context c,JSONObject login) throws Exception {
        Cipher cipher=Cipher.getInstance(ALG);
        cipher.init(Cipher.ENCRYPT_MODE,key(ACCOUNT,true));
        byte[] buf=cipher.doFinal(login.toString().getBytes(StandardCharsets.UTF_8));
        AtomicFile f=accountFile(c);
        FileOutputStream out=f.startWrite();
        try{out.write(cipher.getIV());out.write(buf);f.finishWrite(out);}
        catch(Exception e){f.failWrite(out);throw e;}
    }
    static synchronized JSONObject account(Context c) throws Exception {
        AtomicFile f=accountFile(c);
        if(!f.getBaseFile().exists()&&!new File(f.getBaseFile().getPath()+".bak").exists())return null;
        byte[] buf=f.readFully();
        if(buf.length<28)throw new IllegalStateException();
        Cipher cipher=Cipher.getInstance(ALG);
        cipher.init(Cipher.DECRYPT_MODE,key(ACCOUNT,false),new GCMParameterSpec(128,Arrays.copyOf(buf,12)));
        return new JSONObject(new String(cipher.doFinal(buf,12,buf.length-12),StandardCharsets.UTF_8));
    }
    static synchronized JSONObject read(Context context) throws Exception {
        AtomicFile f=file(context);
        if (!f.getBaseFile().exists() && !new File(f.getBaseFile().getPath()+".bak").exists()) return null;
        byte[] buf=f.readFully();
        if (buf.length<28) throw new IllegalStateException("Bad data");
        Cipher cipher=Cipher.getInstance(ALG);
        cipher.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,Arrays.copyOf(buf,12)));
        JSONObject root=new JSONObject(new String(cipher.doFinal(buf,12,buf.length-12),StandardCharsets.UTF_8));
        JSONArray entries=root.optJSONArray("library");
        if(entries==null){library=new JSONObject[]{root};return root;}
        JSONObject[] loaded=new JSONObject[entries.length()];
        for(int i=0;i<loaded.length;i++)loaded[i]=entries.getJSONObject(i);
        library=loaded;return loaded.length==0?null:loaded[0];
    }
    static synchronized void save(Context context,JSONObject profile) throws Exception {
        java.util.ArrayList<JSONObject> list=new java.util.ArrayList<>();
        list.add(profile);
        for(JSONObject p:library)if(!p.optString("url").equals(profile.optString("url")))list.add(p);
        persist(context,list.toArray(new JSONObject[0]));
    }
    private static void persist(Context context,JSONObject[] entries)throws Exception{
        Cipher cipher=Cipher.getInstance(ALG);
        cipher.init(Cipher.ENCRYPT_MODE,key(true));
        byte[] encrypted=cipher.doFinal(new JSONObject().put("library",new JSONArray(java.util.Arrays.asList(entries))).toString().getBytes(StandardCharsets.UTF_8));
        AtomicFile f=file(context);
        FileOutputStream out=f.startWrite();
        try {
            out.write(cipher.getIV());
            out.write(encrypted);
            f.finishWrite(out);library=entries;cached=entries[0];ready=true;
        } catch(Exception ex) {
            f.failWrite(out);
            throw ex;
        }
    }
    static synchronized void delete(Context context) throws Exception {
        if(library.length>1){persist(context,Arrays.copyOfRange(library,1,library.length));return;}
        file(context).delete();cached=null;library=new JSONObject[0];ready=true;
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(ALIAS)) ks.deleteEntry(ALIAS);
    }
    static JSONObject imported(String url, String title, JSONObject core, JSONObject old) throws Exception {
        int selected=-1;
        JSONArray names=core.getJSONArray("names");
        if (old!=null && old.optString("url").equals(url)) {
            String name=old.getJSONObject("data").getJSONArray("names").optString(old.optInt("selected",-1),null);
            JSONObject prev=old.getJSONObject("data");
            if(prev.has("userRules"))core.put("userRules",prev.getJSONArray("userRules"));
            JSONObject picks=prev.optJSONObject("picks");
            if(picks!=null){
                JSONObject next=new JSONObject();
                java.util.Map<String,String> ids=new java.util.HashMap<>();
                for(int i=0;i<names.length();i++)ids.put("P:"+names.optString(i),"P"+i);
                JSONArray groups=core.getJSONArray("groups");
                for(int i=0;i<groups.length();i++){JSONObject g=groups.getJSONObject(i);ids.put("G:"+g.getString("name"),g.getString("id"));}
                JSONArray before=prev.optJSONArray("groups");
                java.util.Map<String,String> oldIds=new java.util.HashMap<>();
                if(before!=null)for(int i=0;i<before.length();i++){JSONObject g=before.getJSONObject(i);oldIds.put(g.getString("id"),"G:"+g.getString("name"));}
                for(int i=0;i<prev.getJSONArray("names").length();i++)oldIds.put("P"+i,"P:"+prev.getJSONArray("names").optString(i));
                for(int i=0;i<groups.length();i++){
                    JSONObject g=groups.getJSONObject(i);
                    for(String id:oldIds.keySet()){
                        if(!picks.has(id)||!oldIds.get(id).equals("G:"+g.optString("name")))continue;
                        String member=picks.optString(id);String mapped=oldIds.containsKey(member)?ids.get(oldIds.get(member)):member;
                        JSONArray options=g.getJSONArray("items");
                        for(int j=0;j<options.length();j++)if(options.optString(j).equals(mapped))next.put(g.optString("id"),mapped);
                    }
                }
                core.put("picks",next);
            }
            if(name!=null) for(int i=0;i<names.length();i++) if(name.equals(names.getString(i))){selected=i;break;}
        }
        return new JSONObject().put("title",title).put("url",url).put("data",core).put("updated",System.currentTimeMillis()).put("selected",selected);
    }
}
