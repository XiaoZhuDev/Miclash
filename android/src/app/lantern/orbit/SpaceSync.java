// SPDX-License-Identifier: GPL-3.0-or-later
package app.lantern.orbit;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.json.*;

/** Only the encrypted profile holds the selection. The device token stays in Vault. */
final class SpaceSync {
    static final long INTERVAL = 6 * 60 * 60 * 1000L;
    static boolean due(long now,long last){
        return last<=0 || now<last || now-last>=INTERVAL;
    }
    static String hash(String text) throws Exception {
        byte[] bytes=MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
        StringBuilder result=new StringBuilder();
        for(byte b:bytes)result.append(Integer.toHexString(256+(b&255)).substring(1));
        return result.toString();
    }
    static final class Changed extends Exception {}
    final String url;
    final JSONArray ids;
    private final String fingerprint;
    SpaceSync(String server,JSONObject info,JSONArray selected) throws Exception {
        TreeSet<Long> keys=new TreeSet<>(Collections.reverseOrder());
        for(int i=0;i<selected.length();i++)keys.add(selected.getLong(i));
        if(keys.isEmpty()||keys.size()>24||keys.last()<=0)throw new Changed();
        ids=new JSONArray(keys);
        url="local:space-"+hash(new JSONArray().put(server).put(info.getString("login")).put(ids).toString());
        JSONArray rows=info.getJSONArray("sources"), identity=new JSONArray();
        String format=null;
        for(long key:keys){
            JSONObject match=null;
            for(int j=0;j<rows.length();j++){
                JSONObject row=rows.getJSONObject(j);
                if(row.getLong("id")==key){match=row;break;}
            }
            if(match==null || (format!=null&&!format.equals(match.getString("format"))))throw new Changed();
            format=match.getString("format");
            identity.put(new JSONArray().put(key).put(match.getString("name")).put(format));
        }
        fingerprint=hash(identity.toString());
    }
    JSONObject metadata(String digest) throws JSONException {
        return new JSONObject().put("ids",ids).put("identity",fingerprint).put("digest",digest);
    }
    static SpaceSync verify(String server,JSONObject info,JSONObject profile) throws Exception {
        JSONObject saved=profile.getJSONObject("space");
        SpaceSync link=new SpaceSync(server,info,saved.getJSONArray("ids"));
        if(!link.url.equals(profile.getString("url"))||!link.fingerprint.equals(saved.getString("identity")))
            throw new Changed();
        return link;
    }
    String fetch(JSONObject account) throws Exception {
        return SpaceHttp.post(account.getString("server"),"export",account.getString("token"),
            new JSONObject().put("ids",ids).toString());
    }
}
