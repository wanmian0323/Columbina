/*
 * Adapted from FufuLauncher AppQrLogin, PassportClient and CloudCredentialIdentity.
 * MIT: assets/licenses/FufuLauncher.txt. Only user-initiated, owner-confirmed login.
 */
package Columbina.Hyposelenia;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/** Credential acquisition is separate from the game SDK and never logs token responses. */
final class HubAuthApi {
    static final String APP_ID="bll8iq97cem8";
    static final String CREATE="https://passport-api.mihoyo.com/account/ma-cn-passport/app/createQRLogin";
    static final String QUERY="https://passport-api.mihoyo.com/account/ma-cn-passport/app/queryQRLoginStatus";
    static final String COOKIE="https://passport-api.mihoyo.com/account/auth/api/getCookieAccountInfoBySToken";
    static final String LTOKEN="https://passport-api.mihoyo.com/account/auth/api/getLTokenBySToken";
    static final String CLOUD_PAGE="https://ys.mihoyo.com/cloud/#/";
    static final long QR_LIFETIME_MS=180000;
    private final HubApi.Transport transport;
    private final String device;

    HubAuthApi(HubApi.Transport transport,String device) {
        if(device==null||!device.matches("[A-Za-z0-9-]{16,64}"))throw new IllegalArgumentException("Invalid device identifier");
        this.transport=transport;this.device=device;
    }
    static String scalar(JSONObject data,String key,int limit) throws IOException {
        Object raw=data.opt(key);
        if(!(raw instanceof String)&&!(raw instanceof Integer)&&!(raw instanceof Long))
            throw new IOException("登录响应缺少必要字段，请重新扫码");
        String value=String.valueOf(raw);
        if(value.isEmpty()||value.length()>limit||!value.matches("[\\x21-\\x7e]+")||value.contains(";"))
            throw new IOException("登录凭据格式不受支持，请重新扫码");
        return value;
    }
    static String requireId(String value) throws IOException {
        if(value==null||!value.matches("[0-9]{1,20}"))throw new IOException("无法确认登录账号");
        return value;
    }
    static String identity(Map<String,String> cookies) throws IOException {
        String found="";
        for(String key:new String[]{"account_id_v2","account_id","ltuid_v2","ltuid","stuid","stuid_v2"}){
            String value=cookies.get(key);if(value==null||value.isEmpty())continue;
            requireId(value);
            if(!found.isEmpty()&&!found.equals(value))throw new IOException("登录信息包含不同账号，请退出后重新登录");
            found=value;
        }
        return requireId(found);
    }
    static void sameAccount(String expected,String actual) throws IOException {
        requireId(actual);
        if(expected!=null&&!expected.isEmpty()&&!expected.equals(actual))
            throw new IOException("登录的账号与当前选中账号不一致，请使用同一个米哈游账号重新登录");
    }
    static boolean hasCommunity(String cookie) {
        try {
            Map<String,String> c=HubApi.parseCookie(cookie);
            return !HubApi.first(c,"stoken","stoken_v2").isEmpty()&&
                    !HubApi.first(c,"mid","account_mid_v2","ltmid_v2").isEmpty();
        }catch(Exception ignored){return false;}
    }
    static String passportDs(String salt,long time,String nonce,String body) throws Exception {
        return time+","+nonce+","+HubApi.digest("salt="+salt+"&t="+time+"&r="+nonce+"&b="+body+"&q=");
    }
    private JSONObject request(String url,String body,String cookie,boolean exchange) throws Exception {
        if(Thread.currentThread().isInterrupted())throw new InterruptedException();
        if(!url.equals(CREATE)&&!url.equals(QUERY)&&!url.equals(COOKIE)&&!url.equals(LTOKEN))
            throw new IOException("不支持的登录接口");
        String alphabet="abcdefghijklmnopqrstuvwxyz0123456789";StringBuilder nonce=new StringBuilder();
        for(int i=0;i<6;i++)nonce.append(alphabet.charAt(HubApi.RANDOM.nextInt(alphabet.length())));
        Map<String,String> headers=new LinkedHashMap<>();
        headers.put("User-Agent","Mozilla/5.0 miHoYoBBS/2.90.1");
        headers.put("Accept","application/json");headers.put("Accept-Language","zh-cn");
        headers.put("x-rpc-app_id",APP_ID);headers.put("x-rpc-device_id",device);
        headers.put("x-rpc-client_type",exchange?"2":"3");
        headers.put("x-rpc-app_version",exchange?"2.95.1":"2.90.1");
        headers.put("x-rpc-sdk_version",exchange?"2.16.0":"2.90.1");
        headers.put("x-rpc-account_version","2.90.1");headers.put("x-rpc-game_biz","bbs_cn");
        headers.put("x-rpc-device_name","Mobile Game Helper");headers.put("x-rpc-device_model","Android");
        if(cookie!=null)headers.put("Cookie",cookie);
        headers.put("DS",passportDs(exchange?"JwYDpKvLj6MrMqqYU6jTKF17KNO2PXoS":"dDIQHbKOdaPaLuvQKVzUzqdeCaxjtaPV",
                System.currentTimeMillis()/1000,nonce.toString(),body==null?"":body));
        JSONObject response=transport.send(url,body,headers);
        if(Thread.currentThread().isInterrupted())throw new InterruptedException();
        int code=response.optInt("retcode",Integer.MIN_VALUE);
        if(code==-3501||code==-106)throw new IOException("二维码已过期，请点刷新重新获取");
        if(code==-3505)throw new IOException("手机端已取消登录，请刷新后重新扫码");
        if(code==-3506||code==1034||code==1028)throw new IOException("需要官方安全验证，请在米游社 App 完成后重新扫码");
        return HubApi.data(response);
    }
    static final class Qr {
        final String url,ticket;
        Qr(String url,String ticket){this.url=url;this.ticket=ticket;}
        @Override public String toString(){return "CommunityLoginQr[redacted]";}
    }
    static Qr parseQr(JSONObject data) throws Exception {
        String url=scalar(data,"url",4096),ticket=scalar(data,"ticket",1024);
        URI uri=new URI(url);
        if(!ticket.matches("[A-Za-z0-9_-]{8,1024}")||!"https".equals(uri.getScheme())||
                !"user.mihoyo.com".equals(uri.getHost())||uri.getUserInfo()!=null||
                (uri.getPort()!=-1&&uri.getPort()!=443)||!"/login-platform/mobile.html".equals(uri.getRawPath())||
                !"/login/qr".equals(uri.getRawFragment())||uri.getRawQuery()==null)
            throw new IOException("官方返回的二维码格式不受支持");
        Map<String,String> query=new LinkedHashMap<>();
        for(String field:uri.getRawQuery().split("&")){
            String[] pair=field.split("=",2);
            String key=URLDecoder.decode(pair[0],"UTF-8"),value=URLDecoder.decode(pair.length>1?pair[1]:"","UTF-8");
            if(query.put(key,value)!=null)throw new IOException("二维码参数重复");
        }
        if(!ticket.equals(query.get("tk"))||!"1".equals(query.get("token_types")))
            throw new IOException("二维码会话或登录类型不匹配");
        return new Qr(url,ticket);
    }
    Qr create() throws Exception {return parseQr(request(CREATE,"{}",null,false));}
    JSONObject poll(Qr qr) throws Exception {
        JSONObject data=request(QUERY,new JSONObject().put("ticket",qr.ticket).toString(),null,false);
        state(data);return data;
    }
    static String state(JSONObject data) throws Exception {
        // Bind the result to this app credential flow, never to an arbitrary game login.
        if(!APP_ID.equals(data.optString("app_id"))||data.optInt("client_type")!=3)
            throw new IOException("二维码登录配置不匹配，请重新获取");
        String status=data.optString("status").toLowerCase(Locale.ROOT);
        if(!status.equals("created")&&!status.equals("scanned")&&!status.equals("confirmed"))
            throw new IOException("二维码已失效，请刷新");
        return status;
    }
    String exchange(JSONObject confirmed,String expectedId) throws Exception {
        if(!state(confirmed).equals("confirmed"))throw new IOException("请先在米游社 App 确认登录");
        JSONObject user=confirmed.getJSONObject("user_info");
        String id=requireId(scalar(user,"aid",20)),mid=scalar(user,"mid",256);
        sameAccount(expectedId,id); // Reject before exchanging or saving another account's credential.
        JSONArray tokens=confirmed.getJSONArray("tokens");String token="";
        for(int i=0;i<tokens.length();i++){
            JSONObject item=tokens.getJSONObject(i);
            if(item.optInt("token_type")!=1)continue;
            if(!token.isEmpty())throw new IOException("扫码响应中包含重复凭据");
            token=scalar(item,"token",8192);
        }
        if(token.isEmpty())throw new IOException("扫码没有返回社区登录凭据，请使用米游社 App 扫描");
        String auth="stuid="+id+"; stoken="+token+"; mid="+mid;
        JSONObject cookieResult=request(COOKIE,null,auth,true);
        if(cookieResult.has("uid"))sameAccount(id,scalar(cookieResult,"uid",20));
        String cookieToken=scalar(cookieResult,"cookie_token",8192);
        JSONObject ltokenResult=request(LTOKEN,null,auth,true);
        String ltoken=scalar(ltokenResult,"ltoken",8192);
        Map<String,String> cookies=new LinkedHashMap<>();
        cookies.put("stuid",id);cookies.put("stoken",token);cookies.put("mid",mid);
        addWebToken(cookies,"cookie_token","account_id","account_mid_v2",cookieToken,id,mid);
        addWebToken(cookies,"ltoken","ltuid","ltmid_v2",ltoken,id,mid);
        String result=HubApi.cookie(cookies);
        HubApi.accountId(HubApi.parseCookie(result));
        return result;
    }
    private static void addWebToken(Map<String,String> cookies,String key,String uid,String midKey,
            String token,String id,String mid){
        String suffix=token.startsWith("v2_")?"_v2":"";
        cookies.put(key+suffix,token);cookies.put(uid+suffix,id);
        if(!suffix.isEmpty())cookies.put(midKey,mid);
    }
    static boolean cloudWalletRequest(String url,String method){
        try{
            URI u=new URI(url);
            return "GET".equals(method)&&"https".equals(u.getScheme())&&"api-cloudgame.mihoyo.com".equals(u.getHost())&&
                    u.getUserInfo()==null&&(u.getPort()==-1||u.getPort()==443)&&u.getFragment()==null&&
                    "/hk4e_cg_cn/wallet/wallet/get".equals(u.getRawPath());
        }catch(Exception ignored){return false;}
    }
    static String cloudCandidate(String url,String method,Map<String,String> headers,
            String rawCookies,String expectedId) throws Exception {
        if(!cloudWalletRequest(url,method))return "";
        String token="";
        for(Map.Entry<String,String> h:headers.entrySet())if("x-rpc-combo_token".equalsIgnoreCase(h.getKey())){
            if(!token.isEmpty()&&!token.equals(h.getValue()))throw new IOException("云原神请求凭据冲突");
            token=h.getValue();
        }
        if(token==null||token.isEmpty())return "";
        validateCombo(token);
        sameAccount(requireId(expectedId),identity(HubApi.parseCookie(rawCookies)));
        return token;
    }
    static void validateCombo(String token) throws IOException {
        if(token==null||token.isEmpty()||token.length()>8192||!token.matches("[\\x20-\\x7e]+"))
            throw new IOException("云原神凭据格式无效，请重新登录获取");
    }
}
