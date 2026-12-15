// SPDX-License-Identifier: GPL-3.0-or-later
package app.lantern.orbit;

import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;

final class ReleaseInfo {
    static final String SITE="https://miclash.hdtysport.cn";
    static final String PAGE=SITE+"/#download";
    final int code;
    final String name,sha256,notes;
    ReleaseInfo(String json) throws Exception {
        JSONObject r=new JSONObject(json);
        code=r.getInt("code");
        name=r.getString("version");
        notes=r.getString("notes");
        sha256=r.getString("sha256");
        if(!"app.lantern.orbit".equals(r.getString("package"))||!"arm64-v8a".equals(r.getString("abi"))||
           code<=0||!name.matches("[0-9]{1,4}(\\.[0-9]{1,4}){2}(-beta[0-9]{1,4})?")||
           notes.length()>350||!sha256.matches("[a-f0-9]{64}"))throw new IOException();
    }
    boolean newer(int installed){return code>installed;}
    static boolean due(long now,long last){return last<=0||now<last||now-last>=86400000L;}
    static ReleaseInfo fetch() throws Exception {
        HttpsURLConnection c=(HttpsURLConnection)new URL(SITE+"/static/android.json").openConnection();
        try{
            c.setConnectTimeout(5500);c.setReadTimeout(5500);
            c.setUseCaches(false);c.setInstanceFollowRedirects(false);
            c.setRequestProperty("Accept","application/json");
            if(c.getResponseCode()!=200||!"application/json".equalsIgnoreCase(
                String.valueOf(c.getContentType()).split(";")[0].trim()))throw new IOException();
            try(InputStream in=c.getInputStream(); ByteArrayOutputStream body=new ByteArrayOutputStream()){
                byte[] chunk=new byte[2048];int n;
                while((n=in.read(chunk))!=-1){
                    if(body.size()+n>8192)throw new IOException();
                    body.write(chunk,0,n);
                }
                return new ReleaseInfo(body.toString(StandardCharsets.UTF_8.name()));
            }
        }finally{c.disconnect();}
    }
}
