// SPDX-License-Identifier: GPL-3.0-or-later
package app.lantern.orbit;

import org.json.*;

public class SpaceSyncTest {
    static final String SITE="https://example.invalid";
    static void require(boolean ok){if(!ok)throw new AssertionError();}
    static void reject(String site,JSONObject info,JSONObject profile) throws Exception {
        try{SpaceSync.verify(site,info,profile);throw new AssertionError();}
        catch(SpaceSync.Changed expected){}
    }
    public static void main(String[] args) throws Exception {
        JSONObject feed=new JSONObject("{code:10,version:'2.1.0-beta4',notes:'update',package:'app.lantern.orbit',abi:'arm64-v8a'}");
        feed.put("sha256",SpaceSync.hash("test"));
        ReleaseInfo release=new ReleaseInfo(feed.toString());
        require(release.newer(9)&&!release.newer(10)&&!release.newer(11));
        require(ReleaseInfo.due(10,0)&&ReleaseInfo.due(86400001L,1)&&!ReleaseInfo.due(86400000L,1));
        for(String key:new String[]{"sha256","version","package","abi"}){
            try{new ReleaseInfo(new JSONObject(feed.toString()).put(key,"invalid").toString());throw new AssertionError();}
            catch(java.io.IOException expected){}
        }
        System.out.println("PASS update metadata, version comparisons, daily interval");
        JSONObject info=new JSONObject("{login:'owner',sources:[{id:2,name:'B',format:'yaml'},{id:1,name:'A',format:'yaml'}]}");
        SpaceSync link=new SpaceSync(SITE,info,new JSONArray("[1,2]"));
        JSONObject old=new JSONObject("{selected:0,data:{names:['A','B'],userRules:['x'],groups:[{id:'G0',name:'choose'}],picks:{G0:'P0'}}}");
        old.put("url",link.url).put("space",link.metadata(SpaceSync.hash("raw")));
        require(link.url.equals(new SpaceSync(SITE,info,new JSONArray("[2,1]")).url));
        require(!link.url.equals(new SpaceSync(SITE,info,new JSONArray("[2]")).url));
        require(SpaceSync.verify(SITE,info,old).ids.toString().equals("[2,1]"));
        reject("https://other.invalid",info,old);
        reject(SITE,new JSONObject(info.toString()).put("login","other"),old);
        reject(SITE,new JSONObject(info.toString()).put("sources",new JSONArray()),old);
        JSONObject row=info.getJSONArray("sources").getJSONObject(0);
        row.put("name","changed");reject(SITE,info,old);
        row.put("name","B").put("format","uri");reject(SITE,info,old);
        require(!SpaceSync.due(100+SpaceSync.INTERVAL-1,100));
        require(SpaceSync.due(100+SpaceSync.INTERVAL,100));
        JSONObject data=new JSONObject("{names:['B','A'],groups:[{id:'G1',name:'choose',items:['P0','P1']}]}");
        JSONObject next=Vault.imported(link.url,"test",data,old);
        require(next.getInt("selected")==1);
        require(data.getJSONArray("userRules").getString(0).equals("x"));
        require(data.getJSONObject("picks").getString("G1").equals("P1"));
        System.out.println("PASS source identity, account isolation, cooldown, node reorder, group and rules");
    }
}
