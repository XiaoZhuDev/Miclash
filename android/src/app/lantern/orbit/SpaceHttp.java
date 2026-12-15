// SPDX-License-Identifier: GPL-3.0-or-later
package app.lantern.orbit;

import java.io.*;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.HttpsURLConnection;

final class SpaceHttp {
    static final class Refused extends IOException {
        final int status;
        Refused(int status){this.status=status;}
    }
    static String origin(String text) {
        URI u=URI.create(text.trim());
        if(!"https".equalsIgnoreCase(u.getScheme())||u.getHost()==null||
           u.getRawUserInfo()!=null||u.getRawFragment()!=null||u.getRawQuery()!=null||
           u.getPort()==0||u.getPort()>65535||!u.getRawPath().matches("/?"))
            throw new IllegalArgumentException();
        return "https://"+u.getRawAuthority();
    }
    static String post(String server,String action,String token,String payload) throws IOException {
        if(!action.matches("pair|status|export|disconnect"))throw new IllegalArgumentException();
        HttpsURLConnection conn=(HttpsURLConnection)new URL(origin(server)+"/api/mobile/"+action).openConnection();
        try {
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(9000);
            conn.setReadTimeout(15000);
            conn.setUseCaches(false);
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type","application/json");
            conn.setRequestProperty("X-Miclash","console");
            if(!action.equals("pair")){
                if(!token.matches("[A-Za-z0-9_-]{43}"))throw new IllegalArgumentException();
                conn.setRequestProperty("Authorization","Bearer "+token);
            }
            byte[] request=payload.getBytes(StandardCharsets.UTF_8);
            conn.setDoOutput(true);
            conn.setFixedLengthStreamingMode(request.length);
            try(OutputStream out=conn.getOutputStream()){out.write(request);}
            int status=conn.getResponseCode();
            if(status!=200)throw new Refused(status);
            String type=conn.getContentType();
            String expected=action.equals("export")?"application/octet-stream":"application/json";
            if(type==null||!expected.equalsIgnoreCase(type.split(";")[0].trim()))throw new IOException();
            int limit=action.equals("export")?4194304:131072;
            try(InputStream in=conn.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] buf=new byte[16384];int n;
                while((n=in.read(buf))!=-1){
                    if(out.size()+n>limit)throw new IOException();
                    out.write(buf,0,n);
                }
                return new String(out.toByteArray(),StandardCharsets.UTF_8);
            }
        }finally{conn.disconnect();}
    }
}
