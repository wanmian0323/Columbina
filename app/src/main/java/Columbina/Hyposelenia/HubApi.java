/*
 * Android adaptation of FufuLauncher check-in and announcement services.
 * Copyright (c) 2025 Dev. CodeCubist / FufuLauncher Dev Team.
 * MIT license: assets/licenses/FufuLauncher.txt.
 */
package Columbina.Hyposelenia;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** No Android dependency: the real request/result paths are also exercised on the host. */
final class HubApi {
    static final String CONTENT = "https://hyp-api.mihoyo.com/hyp/hyp-connect/api/getGameContent?launcher_id=jGHBHlcOq1&game_id=1Z8W5NHUQb&language=zh-cn";
    static final String BACKGROUND = "https://hyp-api.mihoyo.com/hyp/hyp-connect/api/getAllGameBasicInfo?launcher_id=jGHBHlcOq1&language=zh-cn&game_id=1Z8W5NHUQb";
    static final String ANN = "https://hk4e-ann-api.mihoyo.com/common/hk4e_cn/announcement/api/";
    static final String ANN_QUERY = "?game=hk4e&game_biz=hk4e_cn&lang=zh-cn&bundle_id=hk4e_cn&platform=pc&region=cn_gf01&level=55&uid=100000000";
    static final String ROLES = "https://api-takumi.mihoyo.com/binding/api/getUserGameRolesByCookie";
    static final String LUNA = "https://api-takumi.mihoyo.com/event/luna";
    static final String COMMUNITY = "https://bbs-api.miyoushe.com/apihub/";
    static final String CLOUD = "https://api-cloudgame.mihoyo.com/hk4e_cg_cn/wallet/wallet/get";
    static final String USER_AGENT = "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/103.0.5060.129 Mobile Safari/537.36 miHoYoBBS/2.93.1";
    static final Set<String> API_HOSTS = new HashSet<>(Arrays.asList(
            "hyp-api.mihoyo.com", "hk4e-ann-api.mihoyo.com", "api-takumi.mihoyo.com",
            "act-nap-api.mihoyo.com", "bbs-api.miyoushe.com", "api-cloudgame.mihoyo.com",
            "passport-api.mihoyo.com"));
    static final Set<String> COOKIE_NAMES = new HashSet<>(Arrays.asList("account_id", "account_id_v2",
            "cookie_token", "cookie_token_v2", "ltuid", "ltuid_v2", "ltoken", "ltoken_v2",
            "account_mid_v2", "ltmid_v2", "stuid", "stuid_v2", "stoken", "stoken_v2", "mid"));
    static final SecureRandom RANDOM = new SecureRandom();

    static final class Game {
        final String biz, name, act, api, referer, signGame;
        Game(String b, String n, String a, String endpoint, String ref, String sign) {
            biz=b; name=n; act=a; api=endpoint; referer=ref; signGame=sign;
        }
    }
    static final Game[] GAMES = {
        new Game("hk4e_cn","原神","e202311201442471",LUNA,"https://act.mihoyo.com/","hk4e"),
        new Game("hkrpg_cn","崩坏：星穹铁道","e202304121516551",LUNA,"https://act.mihoyo.com/",""),
        new Game("nap_cn","绝区零","e202406242138391","https://act-nap-api.mihoyo.com/event/luna/zzz","https://act.mihoyo.com/","zzz"),
        new Game("bh3_cn","崩坏3","e202306201626331",LUNA,"https://webstatic.mihoyo.com/bbs/event/signin/bh3/index.html?act_id=e202306201626331",""),
        new Game("bh2_cn","崩坏学园2","e202203291431091",LUNA,"https://webstatic.mihoyo.com/bbs/event/signin/bh2/index.html?act_id=e202203291431091",""),
        new Game("nxx_cn","未定事件簿","e202202251749321",LUNA,"https://webstatic.mihoyo.com/bbs/event/signin/nxx/index.html?act_id=e202202251749321","")
    };
    interface Transport { JSONObject send(String url, String body, Map<String,String> headers) throws Exception; }
    interface Pause { void waitMs(long milliseconds) throws InterruptedException; }
    final Transport transport;
    final Pause pause;
    HubApi() { this(new HttpTransport(), Thread::sleep); }
    HubApi(Transport transport, Pause pause) { this.transport=transport; this.pause=pause; }

    static Game game(String biz) {
        for (Game g:GAMES) if(g.biz.equals(biz)) return g;
        return null;
    }
    static String encode(String s) throws Exception { return URLEncoder.encode(s, "UTF-8"); }
    static boolean officialUrl(String url) {
        try {
            URI u = new URI(url);
            String h=u.getHost();
            if(!"https".equals(u.getScheme()) || h==null || u.getUserInfo()!=null ||
                    (u.getPort()!=-1 && u.getPort()!=443)) return false;
            h=h.toLowerCase(Locale.ROOT);
            for(String domain:new String[]{"mihoyo.com","miyoushe.com","hoyoverse.com","hoyolab.com"})
                if(h.equals(domain)||h.endsWith("."+domain)) return true;
        } catch(Exception ignored) {}
        return false;
    }
    static boolean apiUrl(String url) {
        try { return officialUrl(url) && API_HOSTS.contains(new URI(url).getHost()); }
        catch(Exception ignored) { return false; }
    }
    static String text(String value) {
        return value.replaceAll("<[^>]*>", "").replace("&nbsp;"," ").replace("&amp;","&").trim();
    }
    static String digest(String value) throws Exception {
        byte[] bytes=MessageDigest.getInstance("MD5").digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder s=new StringBuilder();
        for(byte b:bytes) s.append(String.format(Locale.ROOT,"%02x",b&255));
        return s.toString();
    }
    static String ds(long time,String nonce) throws Exception {
        return time+","+nonce+","+digest("salt=G1ktdwFL4IyGkHuuWSmz0wUe9Db9scyK&t="+time+"&r="+nonce);
    }
    static Map<String,String> parseCookie(String raw) throws IOException {
        if(raw==null || raw.length()>16384 || raw.indexOf('\r')>=0 || raw.indexOf('\n')>=0)
            throw new IOException("Cookie 格式不正确，请粘贴单行 Cookie");
        Map<String,String> result=new LinkedHashMap<>();
        for(String part:raw.split(";")) {
            int i=part.indexOf('=');
            if(i<1) continue;
            String key=part.substring(0,i).trim(),value=part.substring(i+1).trim();
            if(!COOKIE_NAMES.contains(key)) continue;
            if(!value.matches("[\\x21-\\x7e]+")) throw new IOException("Cookie 含有非法字符");
            if(result.containsKey(key) && !result.get(key).equals(value))
                throw new IOException("Cookie 中有冲突的账号字段，请重新登录");
            result.put(key,value);
        }
        return result;
    }
    static String cookie(Map<String,String> values) {
        StringBuilder b=new StringBuilder();
        for(Map.Entry<String,String> e:values.entrySet()) {
            if(b.length()>0)b.append("; ");
            b.append(e.getKey()).append('=').append(e.getValue());
        }
        return b.toString();
    }
    static String first(Map<String,String> values,String...names) {
        for(String name:names) { String v=values.get(name);if(v!=null&&!v.isEmpty())return v; }
        return "";
    }
    static String accountId(Map<String,String> values) throws IOException {
        String id=first(values,"account_id_v2","ltuid_v2","account_id","ltuid","stuid","stuid_v2");
        if(!id.matches("[0-9]{1,20}") || first(values,"cookie_token_v2","cookie_token","ltoken_v2","ltoken").isEmpty())
            throw new IOException("缺少账号 ID 或 Cookie/ltoken 登录凭据，请完成官方登录后再导入");
        for(String name:new String[]{"account_id_v2","ltuid_v2","account_id","ltuid","stuid","stuid_v2"})
            if(values.containsKey(name)&&!values.get(name).equals(id))
                throw new IOException("检测到多个账号的 Cookie，请重新登录后导入");
        return id;
    }
    JSONObject request(String url,String body,String credential,Game g) throws Exception {
        if(!apiUrl(url))throw new IOException("接口地址不受支持");
        if(Thread.currentThread().isInterrupted())throw new InterruptedException();
        Map<String,String> headers=new LinkedHashMap<>();
        headers.put("User-Agent",USER_AGENT);
        if(credential!=null) {
            StringBuilder random=new StringBuilder();
            String alphabet="abcdefghijklmnopqrstuvwxyz0123456789";
            for(int i=0;i<6;i++)random.append(alphabet.charAt(RANDOM.nextInt(alphabet.length())));
            String nonce=random.toString();
            headers.put("Cookie",credential);
            headers.put("DS",ds(System.currentTimeMillis()/1000,nonce));
            headers.put("x-rpc-device_id",digest(credential));
            headers.put("x-rpc-client_type","5");
            headers.put("x-rpc-app_version","2.93.1");
            headers.put("x-rpc-channel","miyousheluodi");
            headers.put("X-Requested-With","com.mihoyo.hyperion");
            headers.put("Referer",g==null?"https://act.mihoyo.com/":g.referer);
            headers.put("Origin",g!=null&&g.referer.startsWith("https://webstatic.")?
                    "https://webstatic.mihoyo.com":"https://act.mihoyo.com");
            if(g!=null&&!g.signGame.isEmpty())headers.put("x-rpc-signgame",g.signGame);
            pause.waitMs(650);
        }
        return data(transport.send(url,body,headers));
    }
    static JSONObject data(JSONObject response) throws Exception {
        if(!response.has("retcode"))throw new IOException("服务返回格式异常，请稍后重试");
        int code=response.getInt("retcode");
        if(code==-100||code==10001)throw new IOException("登录已失效，请重新登录这个账号");
        if(code==1034||code==1028)throw new IOException("需要安全验证，请在官方签到页面完成验证后重试");
        if(code==-500004||code==429)throw new IOException("请求较频繁，请稍后重试");
        if(code!=0)throw new IOException("官方接口未完成请求（"+code+"）");
        JSONObject data=response.optJSONObject("data");
        if(data==null)throw new IOException("服务未返回有效数据，请稍后重试");
        return data;
    }
    JSONArray roles(String credential) throws Exception {
        JSONArray list=request(ROLES,null,credential,null).getJSONArray("list"), result=new JSONArray();
        Set<String> seen=new HashSet<>();
        for(int i=0;i<list.length();i++) {
            JSONObject r=list.getJSONObject(i);Game g=game(r.optString("game_biz"));
            if(g==null || r.optString("game_uid").isEmpty() || r.optString("region").isEmpty())continue;
            String key=g.biz+":"+r.getString("region")+":"+r.getString("game_uid");
            if(!seen.add(key))continue;
            result.put(new JSONObject().put("key",key).put("biz",g.biz).put("game",g.name)
                    .put("uid",r.getString("game_uid")).put("region",r.getString("region"))
                    .put("server",r.optString("region_name")).put("nickname",r.optString("nickname"))
                    .put("level",r.optInt("level")).put("status","待查询"));
        }
        return result;
    }
    JSONObject status(String credential,JSONObject role) throws Exception {
        Game g=game(role.getString("biz"));if(g==null)throw new IOException("暂不支持这个游戏");
        JSONObject state=request(g.api+"/info?lang=zh-cn&act_id="+g.act+
                "&region="+encode(role.getString("region"))+"&uid="+encode(role.getString("uid")),null,credential,g);
        if(!state.has("is_sign"))throw new IOException("签到状态格式异常");
        return state;
    }
    JSONArray awards(String credential,JSONObject role) throws Exception {
        Game g=game(role.getString("biz"));if(g==null)throw new IOException("暂不支持这个游戏");
        return request(g.api+"/home?lang=zh-cn&act_id="+g.act,null,credential,g).getJSONArray("awards");
    }
    JSONObject sign(String credential,JSONObject role) throws Exception {
        JSONObject state=status(credential,role);
        if(state.optBoolean("first_bind"))throw new IOException("首次签到需先到官方签到页完成角色绑定");
        boolean already=state.getBoolean("is_sign");
        if(!already) {
            Game g=game(role.getString("biz"));
            String body=new JSONObject().put("act_id",g.act).put("region",role.getString("region"))
                    .put("uid",role.getString("uid")).toString();
            JSONObject signed=request(g.api+"/sign",body,credential,g);
            JSONObject gt=signed.optJSONObject("gt_result");
            if(signed.optInt("success")!=0 || (gt!=null&&gt.optBoolean("is_risk")) ||
                    signed.optBoolean("is_risk"))
                throw new IOException("需要安全验证，请打开官方签到页面完成验证");
            state=status(credential,role);
            if(!state.getBoolean("is_sign"))throw new IOException("服务端尚未确认签到，稍后刷新状态");
        }
        int days=state.optInt("total_sign_day");String reward="";
        try {
            JSONArray list=awards(credential,role);
            if(days>0&&days<=list.length()) {
                JSONObject a=list.getJSONObject(days-1);
                reward=a.optString("name")+" × "+a.optInt("cnt");
            }
        } catch(InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch(Exception ignored) { /* Sign was confirmed; optional or malformed rewards cannot undo it. */ }
        return new JSONObject().put("ok",true).put("status",already?"今日已签":"签到成功")
                .put("days",days).put("reward",reward);
    }
    JSONObject community(String credential) throws Exception {
        Map<String,String> c=parseCookie(credential);
        String token=first(c,"stoken","stoken_v2"),mid=first(c,"mid","account_mid_v2","ltmid_v2");
        if(token.isEmpty()||mid.isEmpty())throw new IOException("社区签到需要 stoken 和 mid，可使用完整 Cookie 导入");
        String body="{\"gids\":2}",nonce=Integer.toString(100001+RANDOM.nextInt(99999));
        long t=System.currentTimeMillis()/1000;
        Map<String,String> h=new LinkedHashMap<>();
        h.put("Cookie","stuid="+accountId(c)+"; stoken="+token+"; mid="+mid);
        h.put("DS",t+","+nonce+","+digest("salt=t0qEgfub6cvueAPgR5m9aQWWVciEer7v&t="+t+"&r="+nonce+"&b="+body+"&q="));
        h.put("User-Agent","okhttp/4.9.3");h.put("Referer","https://app.mihoyo.com");
        h.put("x-rpc-device_id",digest(credential));h.put("x-rpc-app_version","2.99.1");
        h.put("x-rpc-client_type","2");h.put("x-rpc-channel","miyousheluodi");
        h.put("x-rpc-csm_source","discussion");h.put("x-rpc-verify_key","bll8iq97cem8");
        h.put("x-rpc-device_name","Android");h.put("x-rpc-device_model","Android");
        h.put("x-rpc-sys_version","12");h.put("x-rpc-h265_supported","1");
        pause.waitMs(650);
        JSONObject response=transport.send(COMMUNITY+"app/api/signIn",body,h);
        if(response.optInt("retcode",-1)!=1008)data(response);
        // A successful POST alone is not shown as confirmed: recheck the server.
        Map<String,String> statusHeaders=new LinkedHashMap<>();
        Map<String,String> statusCookies=new LinkedHashMap<>();
        for(String key:new String[]{"ltuid","ltoken","account_id","cookie_token"}) {
            String value=first(c,key+"_v2",key);if(!value.isEmpty())statusCookies.put(key,value);
        }
        statusHeaders.put("Cookie",cookie(statusCookies));statusHeaders.put("User-Agent",USER_AGENT);
        statusHeaders.put("Referer","https://www.miyoushe.com/ys/");
        statusHeaders.put("Origin","https://www.miyoushe.com");statusHeaders.put("x-rpc-client_type","4");
        pause.waitMs(650);
        JSONObject state=data(transport.send(COMMUNITY+"api/querySignInStatus?gids=2",null,statusHeaders));
        if(!state.optBoolean("is_signed"))throw new IOException("社区签到尚未确认，请到米游社查看");
        return new JSONObject().put("ok",true).put("status","社区今日已签");
    }
    JSONObject cloud(String combo) throws Exception {
        JSONObject free=cloudWallet(combo).getJSONObject("free_time");
        int current=free.optInt("free_time"),gained=free.optInt("send_freetime");
        if(gained<=0&&current<600) {
            pause.waitMs(3000);
            JSONObject again=cloudWallet(combo).getJSONObject("free_time");
            gained=Math.max(0,again.optInt("free_time")-current);
            current=again.optInt("free_time");
        }
        return new JSONObject().put("ok",true).put("status",gained>0?"云原神领取 "+gained+" 分钟":"云原神本次未检测到新增时长")
                .put("reward","钱包免费时长 "+current+" 分钟");
    }
    JSONObject cloudWallet(String combo) throws Exception {
        HubAuthApi.validateCombo(combo);
        Map<String,String> h=new LinkedHashMap<>();
        h.put("x-rpc-combo_token",combo);h.put("User-Agent",USER_AGENT);h.put("Referer","https://app.mihoyo.com");
        JSONObject wallet=data(transport.send(CLOUD,null,h)),free=wallet.optJSONObject("free_time");
        if(free==null||!free.has("free_time"))throw new IOException("云原神钱包状态格式异常");
        return wallet;
    }
    JSONObject content() throws Exception {
        JSONObject content=request(CONTENT,null,null,null).getJSONObject("content");
        JSONArray posts=content.optJSONArray("posts"),banners=content.optJSONArray("banners");
        JSONArray p=new JSONArray(),b=new JSONArray();
        if(posts!=null)for(int i=0;i<posts.length();i++) {
            JSONObject item=posts.getJSONObject(i);
            if(officialUrl(item.optString("link")))p.put(new JSONObject().put("id",item.optString("id"))
                    .put("title",text(item.optString("title"))).put("type",item.optString("type"))
                    .put("date",item.optString("date")).put("link",item.optString("link")));
        }
        if(banners!=null)for(int i=0;i<banners.length();i++) {
            JSONObject image=banners.getJSONObject(i).optJSONObject("image");
            if(image!=null&&officialUrl(image.optString("url"))&&officialUrl(image.optString("link")))
                b.put(new JSONObject().put("url",image.getString("url")).put("link",image.getString("link")));
        }
        return new JSONObject().put("posts",p).put("banners",b).put("updated",System.currentTimeMillis());
    }
    String wallpaper() throws Exception {
        JSONArray games=request(BACKGROUND,null,null,null).getJSONArray("game_info_list");
        for(int i=0;i<games.length();i++){
            JSONObject item=games.getJSONObject(i),game=item.optJSONObject("game");
            if(game==null||!"1Z8W5NHUQb".equals(game.optString("id"))||!"hk4e_cn".equals(game.optString("biz")))continue;
            JSONArray backgrounds=item.optJSONArray("backgrounds");if(backgrounds==null)continue;
            String fallback="";
            for(int j=0;j<backgrounds.length();j++){
                JSONObject bg=backgrounds.getJSONObject(j),image=bg.optJSONObject("background");
                if(image==null||!officialUrl(image.optString("url")))continue;
                String url=image.optString("url");
                if(!bg.optString("type").equals("BACKGROUND_TYPE_VIDEO"))return url;
                fallback=url; // A video's still cover is allowed, but no video is downloaded.
            }
            return fallback;
        }
        return "";
    }
    JSONArray announcements() throws Exception {
        JSONArray groups=request(ANN+"getAnnList"+ANN_QUERY,null,null,null).getJSONArray("list");
        JSONArray items=new JSONArray();
        for(int i=0;i<groups.length();i++) {
            JSONArray list=groups.getJSONObject(i).optJSONArray("list");if(list==null)continue;
            for(int j=0;j<list.length();j++) {
                JSONObject a=list.getJSONObject(j);
                items.put(new JSONObject().put("id",a.getInt("ann_id")).put("title",text(a.optString("title")))
                        .put("subtitle",text(a.optString("subtitle"))).put("group",a.optString("type_label"))
                        .put("tag",a.optString("tag_label")).put("start",a.optString("start_time"))
                        .put("end",a.optString("end_time")).put("image",officialUrl(a.optString("banner"))?a.optString("banner"):""));
            }
        }
        return items;
    }
    String announcement(int id) throws Exception {
        JSONArray items=request(ANN+"getAnnContent"+ANN_QUERY,null,null,null).getJSONArray("list");
        for(int i=0;i<items.length();i++) {
            JSONObject item=items.getJSONObject(i);
            if(item.optInt("ann_id")==id)return item.optString("content")
                    .replaceAll("(?s)&lt;t class=\"t_(?:gl|lc)\".*?&gt;(.*?)&lt;/t&gt;","$1");
        }
        throw new IOException("该公告暂时没有正文，请刷新列表");
    }
    static final class HttpTransport implements Transport {
        @Override public JSONObject send(String url,String body,Map<String,String> headers) throws Exception {
            if(!apiUrl(url))throw new IOException("接口地址不受支持");
            HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
            c.setConnectTimeout(12000);c.setReadTimeout(18000);c.setInstanceFollowRedirects(false);
            c.setRequestProperty("Accept","application/json");
            for(Map.Entry<String,String> e:headers.entrySet())c.setRequestProperty(e.getKey(),e.getValue());
            try {
                if(body!=null) {
                    c.setRequestMethod("POST");c.setDoOutput(true);
                    c.setRequestProperty("Content-Type","application/json;charset=UTF-8");
                    byte[] bytes=body.getBytes(StandardCharsets.UTF_8);
                    c.setFixedLengthStreamingMode(bytes.length);
                    try(java.io.OutputStream out=c.getOutputStream()){out.write(bytes);}
                }
                int status=c.getResponseCode();
                if(status==429)throw new IOException("请求较频繁，请稍后重试");
                if(status<200||status>=300)throw new IOException("网络请求未完成（HTTP "+status+"）");
                if(c.getHeaderField("x-rpc-aigis")!=null)throw new IOException("需要安全验证，请打开官方页面完成");
                try(InputStream in=c.getInputStream()) {
                    return new JSONObject(new String(read(in,4*1024*1024),StandardCharsets.UTF_8));
                }
            } finally { c.disconnect(); }
        }
    }
    static byte[] read(InputStream input,int limit) throws IOException {
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[8192];int n;
        while((n=input.read(buffer))!=-1) {
            if(Thread.currentThread().isInterrupted())throw new IOException("操作已取消");
            if(out.size()+n>limit)throw new IOException("内容超过大小限制");
            out.write(buffer,0,n);
        }
        return out.toByteArray();
    }
}
