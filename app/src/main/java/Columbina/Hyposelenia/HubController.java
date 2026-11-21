package Columbina.Hyposelenia;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import org.json.JSONArray;
import org.json.JSONObject;
import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Process-owned queue: a screen rotation cannot duplicate or interrupt a check-in batch. */
final class HubController {
    interface Listener { void event(String type,JSONObject data); }
    private static HubController instance;
    static synchronized HubController get(Context context) {
        if(instance==null)instance=new HubController(context.getApplicationContext());
        return instance;
    }
    private final HubVault vault;
    private final SharedPreferences cache;
    private final HubApi api=new HubApi();
    private final ExecutorService accounts=Executors.newSingleThreadExecutor(),feeds=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private WeakReference<Listener> listener=new WeakReference<>(null);
    private final AtomicBoolean busy=new AtomicBoolean(),refreshing=new AtomicBoolean();
    private JSONObject state;
    private String committedState;
    private volatile String progress="",vaultError="";
    private HubController(Context context) {
        vault=new HubVault(context);cache=context.getSharedPreferences("public-content",Context.MODE_PRIVATE);
        try{state=vault.load();}catch(Exception e){vaultError="账号存储无法读取，请保留应用数据并重试";state=new JSONObject();}
        committedState=state.toString();
    }
    void attach(Listener value) {listener=new WeakReference<>(value);publish();refresh(false);}
    void detach(Listener value) {if(listener.get()==value)listener.clear();}
    private void emit(String type,JSONObject data) {
        main.post(()->{Listener target=listener.get();if(target!=null)target.event(type,data);});
    }
    private static JSONObject obj(String key,Object value) {
        try{return new JSONObject().put(key,value);}catch(Exception ignored){return new JSONObject();}
    }
    static String error(Exception e) {
        if(e instanceof java.net.SocketTimeoutException)return "连接超时，请检查网络后重试";
        if(e instanceof java.net.UnknownHostException)return "无法连接网络，已保留本地内容";
        if(e instanceof java.io.IOException)return e.getMessage()==null?"网络请求失败，请重试":e.getMessage();
        return "操作未完成，请重试；账号数据不会被覆盖";
    }
    void notice(String text) {emit("notice",obj("message",text));}
    synchronized void publish() {
        try {
            JSONArray publicAccounts=new JSONArray(),list=state.optJSONArray("accounts");
            if(list!=null)for(int i=0;i<list.length();i++)publicAccounts.put(HubVault.publicAccount(list.getJSONObject(i)));
            JSONObject output=new JSONObject().put("accounts",publicAccounts).put("selected",state.optString("selected"))
                    .put("busy",busy.get()).put("progress",progress).put("vaultError",vaultError)
                    .put("refreshing",refreshing.get()).put("version",BuildConfig.VERSION_NAME);
            String content=cache.getString("content","{}"),announcements=cache.getString("announcements","[]");
            output.put("content",new JSONObject(content)).put("announcements",new JSONArray(announcements))
                    .put("annUpdated",cache.getLong("annUpdated",0)).put("feedError",cache.getString("feedError",""))
                    .put("wallpaper",cache.getString("wallpaper",""));
            emit("state",output);
        }catch(Exception ignored){notice("页面数据读取失败，请重新打开应用");}
    }
    interface Work { void run() throws Exception; }
    interface Completion { void done(String error); }
    private void accountWork(String message,Work task) {
        accountWork(message,task,null);
    }
    private void complete(Completion callback,String error){
        if(callback!=null)main.post(()->callback.done(error));
    }
    private void accountWork(String message,Work task,Completion callback) {
        if(!vaultError.isEmpty()){notice(vaultError);complete(callback,vaultError);return;}
        if(!busy.compareAndSet(false,true)){
            String error="正在处理账号任务，请稍候";notice(error);complete(callback,error);return;
        }
        progress=message;publish();
        accounts.execute(()->{
            String failure="";
            try{task.run();}
            catch(Exception e){failure=error(e);notice(failure);}
            finally{busy.set(false);progress="";publish();}
            complete(callback,failure);
        });
    }
    private synchronized JSONObject account(String id) throws Exception {
        JSONArray list=state.getJSONArray("accounts");
        for(int i=0;i<list.length();i++)if(id.equals(list.getJSONObject(i).getString("id")))return list.getJSONObject(i);
        throw new java.io.IOException("账号不存在，请重新选择");
    }
    private synchronized void persist() throws Exception {
        try{vault.save(state);committedState=state.toString();}
        catch(Exception failure){
            // A failed save must not leave a removed account or a changed credential in memory.
            state=new JSONObject(committedState);
            throw failure;
        }
    }
    private synchronized void replace(JSONObject a) throws Exception {
        JSONArray list=state.getJSONArray("accounts");
        for(int i=0;i<list.length();i++)if(a.getString("id").equals(list.getJSONObject(i).getString("id"))){list.put(i,a);persist();return;}
        if(list.length()>=20)throw new java.io.IOException("最多保存 20 个账号，请先移除不用的账号");
        list.put(a);persist();
    }
    void importCookie(String raw,String name) {
        importCookie(raw,name,"",false,null);
    }
    void importCommunity(String raw,String expectedId,Completion done){
        importCookie(raw,"",expectedId,true,done);
    }
    private void importCookie(String raw,String name,String expectedId,boolean community,Completion done) {
        accountWork("正在验证并保存登录信息…",()->{
            Map<String,String> pairs=HubApi.parseCookie(raw);String id=HubApi.accountId(pairs),cookie=HubApi.cookie(pairs);
            HubAuthApi.sameAccount(expectedId,id);
            if(!expectedId.isEmpty())account(expectedId);
            if(community&&!HubAuthApi.hasCommunity(cookie))throw new java.io.IOException("缺少社区登录凭据，请重新扫码");
            JSONArray roles=api.roles(cookie);
            JSONObject a;
            try{a=new JSONObject(account(id).toString());}
            catch(java.io.IOException absent){a=new JSONObject().put("id",id).put("disabled",new JSONArray()).put("results",new JSONArray());}
            // A later ordinary web login must not erase an existing community authorization.
            if(!community&&!HubAuthApi.hasCommunity(cookie)&&HubAuthApi.hasCommunity(a.optString("cookie"))){
                Map<String,String> previous=HubApi.parseCookie(a.getString("cookie"));
                for(String key:new String[]{"stuid","stuid_v2","stoken","stoken_v2","mid"})
                    if(previous.containsKey(key))pairs.put(key,previous.get(key));
                cookie=HubApi.cookie(pairs);
            }
            a.put("cookie",cookie).put("name",name.trim().isEmpty()?a.optString("name","旅行者 "+id):
                    name.trim().substring(0,Math.min(32,name.trim().length())))
                    .put("roles",roles).put("updated",System.currentTimeMillis());
            if(community)a.put("community",true);
            synchronized(this){state.put("selected",id);replace(a);}
            notice(community?"社区登录凭据已加密保存，已启用社区签到；尚未执行签到":
                    roles.length()==0?"账号已保存，暂未发现支持的国服游戏角色":"账号已保存，找到 "+roles.length()+" 个角色");
        },done);
    }
    void select(String id) {
        accountWork("正在切换账号…",()->{account(id);synchronized(this){state.put("selected",id);persist();}});
    }
    void remove(String id) {
        accountWork("正在移除本地账号…",()->{
            synchronized(this){
                JSONArray list=state.getJSONArray("accounts");
                for(int i=list.length()-1;i>=0;i--)if(id.equals(list.getJSONObject(i).getString("id")))list.remove(i);
                if(id.equals(state.optString("selected")))state.put("selected",list.length()>0?list.getJSONObject(0).getString("id"):"");
                persist();
            }
            notice("已移除本机保存的账号和签到记录");
        });
    }
    void options(String id,String key,boolean enabled) {
        accountWork("正在保存…",()->{
            synchronized(this) {
                JSONObject a=account(id);
                if(key.equals("community")||key.equals("cloud"))a.put(key,enabled);
                else {
                    JSONArray disabled=a.optJSONArray("disabled");if(disabled==null)disabled=new JSONArray();
                    for(int i=disabled.length()-1;i>=0;i--)if(disabled.optString(i).equals(key))disabled.remove(i);
                    if(!enabled)disabled.put(key);
                    a.put("disabled",disabled);
                }
                persist();
            }
        });
    }
    void cloudToken(String id,String token) {
        accountWork("正在保存云原神凭据…",()->{
            if(token.length()>8192||(!token.isEmpty()&&!token.matches("[\\x20-\\x7e]+")))
                throw new java.io.IOException("凭据格式错误");
            synchronized(this){account(id).put("combo",token.trim());persist();}
            notice("云原神凭据已加密保存在本机");
        });
    }
    boolean canAcquire(String id){
        if(!vaultError.isEmpty()){notice(vaultError);return false;}
        if(busy.get()){notice("正在处理账号任务，请完成后再获取凭据");return false;}
        try{if(!id.isEmpty())account(id);return true;}
        catch(Exception ignored){notice("账号不存在，请重新选择");return false;}
    }
    void saveCloudLogin(String id,String observedId,String token,Completion done){
        accountWork("正在验证云原神凭据…",()->{
            HubAuthApi.sameAccount(id,observedId);account(id);
            api.cloudWallet(token); // This official wallet read may itself grant the daily free time.
            synchronized(this){account(id).put("combo",token).put("cloud",true);persist();}
            notice("云原神凭据已加密保存，已启用云原神签到");
        },done);
    }
    private static boolean enabled(JSONObject a,String key) {
        JSONArray disabled=a.optJSONArray("disabled");
        if(disabled!=null)for(int i=0;i<disabled.length();i++)if(key.equals(disabled.optString(i)))return false;
        return true;
    }
    void refreshRoles(String id) {
        accountWork("正在查询角色与今日签到状态…",()->{
            JSONObject a=account(id);String cookie=a.getString("cookie");JSONArray roles=api.roles(cookie);
            for(int i=0;i<roles.length();i++) {
                JSONObject role=roles.getJSONObject(i);
                try {
                    JSONObject result=api.status(cookie,role);
                    role.put("status",result.optBoolean("is_sign")?"今日已签":"今日待签").put("days",result.optInt("total_sign_day"));
                }catch(Exception e){role.put("status",error(e));}
                role.put("checked",System.currentTimeMillis());
            }
            synchronized(this){a.put("roles",roles).put("updated",System.currentTimeMillis());persist();}
        });
    }
    private synchronized void record(JSONObject a,JSONObject result) throws Exception {
        JSONArray previous=a.optJSONArray("results"),next=new JSONArray();
        result.put("time",System.currentTimeMillis());next.put(result);
        if(previous!=null)for(int i=0;i<Math.min(59,previous.length());i++)next.put(previous.get(i));
        a.put("results",next);persist();publish();
    }
    void sign(String id,boolean all) {
        accountWork("正在准备签到…",()->{
            JSONArray targets=new JSONArray();
            synchronized(this) {
                if(all) {
                    JSONArray a=state.getJSONArray("accounts");
                    for(int i=0;i<a.length();i++)targets.put(a.getJSONObject(i).getString("id"));
                }else targets.put(id);
            }
            if(targets.length()==0)throw new java.io.IOException("请先添加账号");
            for(int index=0;index<targets.length();index++){
                JSONObject a=account(targets.getString(index));String cookie=a.getString("cookie");
                JSONArray roles=null;
                try{roles=api.roles(cookie);}
                catch(Exception e){record(a,obj("status",error(e)).put("game","账号验证").put("ok",false));}
                if(roles!=null)synchronized(this){a.put("roles",roles).put("updated",System.currentTimeMillis());persist();}
                // Cloud authorization is independent; a stale game Cookie must not skip it.
                for(int i=0;roles!=null&&i<roles.length();i++){
                    JSONObject role=roles.getJSONObject(i);if(!enabled(a,role.getString("key")))continue;
                    progress=a.optString("name")+" · "+role.getString("game")+" · 正在签到";publish();
                    JSONObject result;
                    try{result=api.sign(cookie,role);}catch(Exception e){result=obj("status",error(e)).put("ok",false);}
                    result.put("game",role.getString("game")).put("uid",role.getString("uid"));
                    synchronized(this){role.put("status",result.optString("status")).put("days",result.optInt("days"))
                            .put("checked",System.currentTimeMillis());record(a,result);}
                }
                if(a.optBoolean("community")){
                    progress=a.optString("name")+" · 米游社社区签到";publish();JSONObject r;
                    try{r=api.community(cookie);}catch(Exception e){r=obj("ok",false).put("status",error(e));}
                    record(a,r.put("game","米游社社区"));
                }
                if(a.optBoolean("cloud")){
                    progress=a.optString("name")+" · 云原神签到";publish();JSONObject r;
                    try{r=api.cloud(a.optString("combo"));}catch(Exception e){r=obj("ok",false).put("status",error(e));}
                    record(a,r.put("game","云原神"));
                }
            }
            notice("签到处理完成，请查看每个项目的结果");
        });
    }
    void calendar(String id,String roleKey){
        accountWork("正在获取签到日历…",()->{
            JSONObject a=account(id);JSONArray roles=a.getJSONArray("roles");
            for(int i=0;i<roles.length();i++){
                JSONObject r=roles.getJSONObject(i);if(!roleKey.equals(r.getString("key")))continue;
                JSONObject state=api.status(a.getString("cookie"),r);
                emit("calendar",obj("title",r.getString("game")+" · "+r.getString("nickname"))
                        .put("awards",api.awards(a.getString("cookie"),r)).put("days",state.optInt("total_sign_day"))
                        .put("signed",state.optBoolean("is_sign")).put("today",state.optString("today")));
                return;
            }
            throw new java.io.IOException("角色列表已变化，请刷新后重试");
        });
    }
    void announcement(int id){
        feeds.execute(()->{try{emit("article",obj("html",api.announcement(id)));}
            catch(Exception e){notice(error(e));}});
    }
    void refresh(boolean force){
        long age=System.currentTimeMillis()-cache.getLong("lastRefresh",0);
        if((!force&&age>=0&&age<30*60*1000)||!refreshing.compareAndSet(false,true))return;
        publish();
        feeds.execute(()->{
            StringBuilder errors=new StringBuilder();
            try{cache.edit().putString("content",api.content().toString()).apply();}
            catch(Exception e){errors.append("资讯：").append(error(e));}
            try{cache.edit().putString("announcements",api.announcements().toString())
                    .putLong("annUpdated",System.currentTimeMillis()).apply();}
            catch(Exception e){if(errors.length()>0)errors.append("；");errors.append("公告：").append(error(e));}
            // Cosmetic failure cannot turn successfully fetched news into a failed refresh.
            try{String wallpaper=api.wallpaper();if(!wallpaper.isEmpty())cache.edit().putString("wallpaper",wallpaper).apply();}
            catch(Exception ignored){/* Preserve the last image; the native mountain scene remains available. */}
            cache.edit().putString("feedError",errors.toString())
                    .putLong("lastRefresh",errors.length()==0?System.currentTimeMillis():0).apply();
            refreshing.set(false);publish();
        });
    }
}
