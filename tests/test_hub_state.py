"""Exercise actual HubController/HubVault with JVM Android boundaries and a host-only key store.

No credentials or network are used. This does not claim AndroidKeyStore/device verification.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument("--jdk", default=os.environ.get("JAVA_HOME", "C:/Program Files/Java/jdk-17"))
args = parser.parse_args()
JAVA = Path(args.jdk) / "bin"
REPORTS = ROOT / ".build/verification"
JAR = REPORTS / "json-20240303.jar"
assert hashlib.sha256(JAR.read_bytes()).hexdigest() == "3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed"

stubs = {
    "android/content/SharedPreferences.java": r"""
package android.content;
public interface SharedPreferences {
 boolean contains(String key); String getString(String key,String fallback); long getLong(String key,long fallback);
 Editor edit();
 interface Editor { Editor putString(String key,String value); Editor putLong(String key,long value);
   boolean commit(); void apply(); }
}""",
    "android/content/Context.java": r"""
package android.content;
import java.util.*;
public class Context {
 public static final int MODE_PRIVATE=0;
 private final Map<String,Prefs> stores=new HashMap<>();
 public Context getApplicationContext(){return this;}
 public SharedPreferences getSharedPreferences(String name,int mode){return prefs(name);}
 public Prefs prefs(String name){return stores.computeIfAbsent(name,k->new Prefs());}
 public static final class Prefs implements SharedPreferences {
   public final Map<String,Object> values=new java.util.concurrent.ConcurrentHashMap<>();
   public boolean failNextCommit;
   public boolean contains(String k){return values.containsKey(k);}
   public String getString(String k,String d){return (String)values.getOrDefault(k,d);}
   public long getLong(String k,long d){return (Long)values.getOrDefault(k,d);}
   public Editor edit(){return new Editor(){
     final Map<String,Object> staged=new HashMap<>();
     public Editor putString(String k,String v){staged.put(k,v);return this;}
     public Editor putLong(String k,long v){staged.put(k,v);return this;}
     public boolean commit(){if(failNextCommit){failNextCommit=false;return false;}values.putAll(staged);return true;}
     public void apply(){commit();}
   };}
 }
}""",
    "android/os/Looper.java": r"""
package android.os; public final class Looper {public static Looper getMainLooper(){return new Looper();}}
""",
    "android/os/Handler.java": r"""
package android.os;
public final class Handler {
 private static final java.util.Queue<Runnable> posted=new java.util.concurrent.ConcurrentLinkedQueue<>();
 public Handler(Looper ignored){}
 public boolean post(Runnable r){posted.add(r);return true;}
 public static void drain(){Runnable r;while((r=posted.poll())!=null)r.run();}
}""",
    "android/util/Base64.java": r"""
package android.util;
public final class Base64 {
 public static final int NO_WRAP=2;
 public static byte[] decode(String s,int ignored){return java.util.Base64.getDecoder().decode(s);}
 public static String encodeToString(byte[] b,int ignored){return java.util.Base64.getEncoder().encodeToString(b);}
}""",
    "android/security/keystore/KeyProperties.java": r"""
package android.security.keystore;
public final class KeyProperties {
 public static final String KEY_ALGORITHM_AES="AES",BLOCK_MODE_GCM="GCM",ENCRYPTION_PADDING_NONE="NoPadding";
 public static final int PURPOSE_ENCRYPT=1,PURPOSE_DECRYPT=2;
}""",
    "android/security/keystore/KeyGenParameterSpec.java": r"""
package android.security.keystore;
public final class KeyGenParameterSpec implements java.security.spec.AlgorithmParameterSpec {
 public static final class Builder {
   public Builder(String alias,int flags){}
   public Builder setBlockModes(String... modes){return this;}
   public Builder setEncryptionPaddings(String... paddings){return this;}
   public KeyGenParameterSpec build(){return new KeyGenParameterSpec();}
 }
}""",
    "Columbina/Hyposelenia/BuildConfig.java": r"""
package Columbina.Hyposelenia; public final class BuildConfig {public static final String VERSION_NAME="1.7.0";}
""",
}
harness = r"""
package Columbina.Hyposelenia;
import android.content.Context;
import android.os.Handler;
import java.io.*;
import java.lang.reflect.Field;
import java.security.*;
import java.security.cert.Certificate;
import java.util.*;
import java.util.concurrent.*;
import javax.crypto.*;
import org.json.*;

public final class HubStateTest {
 static int checks;
 static final String COOKIE="account_id=123; cookie_token=synthetic-only-secret";
 static final String KEY_ALIAS="mihayou-helper-hub-v1";
 static void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
 interface Run{void run()throws Exception;}
 static void reject(Run action,String message)throws Exception{
   try{action.run();throw new AssertionError(message);}catch(Exception expected){checks++;}
 }
 public static final class HostStore extends KeyStoreSpi {
   static Key key;
   public Key engineGetKey(String alias,char[] p){return key;}
   public Certificate[] engineGetCertificateChain(String a){return null;}
   public Certificate engineGetCertificate(String a){return null;}
   public Date engineGetCreationDate(String a){return new Date(0);}
   public void engineSetKeyEntry(String a,Key k,char[] p,Certificate[] c){key=k;}
   public void engineSetKeyEntry(String a,byte[] k,Certificate[] c){throw new UnsupportedOperationException();}
   public void engineSetCertificateEntry(String a,Certificate c){throw new UnsupportedOperationException();}
   public void engineDeleteEntry(String a){key=null;}
   public Enumeration<String> engineAliases(){return Collections.enumeration(key==null?Collections.emptyList():Collections.singletonList(KEY_ALIAS));}
   public boolean engineContainsAlias(String a){return key!=null&&KEY_ALIAS.equals(a);}
   public int engineSize(){return key==null?0:1;}
   public boolean engineIsKeyEntry(String a){return engineContainsAlias(a);}
   public boolean engineIsCertificateEntry(String a){return false;}
   public String engineGetCertificateAlias(Certificate c){return null;}
   public void engineStore(OutputStream s,char[] p){}
   public void engineLoad(InputStream s,char[] p){}
 }
 static final class Events implements HubController.Listener {
   JSONObject state;
   final List<String> messages=new ArrayList<>(),payloads=new ArrayList<>();
   JSONObject calendar;
   public void event(String type,JSONObject data){
     payloads.add(data.toString());
     if(type.equals("state"))state=data;
     if(type.equals("notice"))messages.add(data.optString("message"));
     if(type.equals("calendar"))calendar=data;
   }
   JSONObject account(){return state.getJSONArray("accounts").getJSONObject(0);}
 }
 static final class Fake implements HubApi.Transport {
   final Set<String> signed=new HashSet<>();
   int roleCalls,posts,cloudCalls;
   boolean failRoles;
   CountDownLatch started,release;
   public JSONObject send(String url,String body,Map<String,String> headers)throws Exception{
     if(url.equals(HubApi.ROLES)){
       roleCalls++;
       if(failRoles)throw new IOException("登录已失效");
       if(started!=null){started.countDown();if(!release.await(5,TimeUnit.SECONDS))throw new IOException("test timeout");started=null;}
       return ok(new JSONObject().put("list",new JSONArray().put(new JSONObject()
         .put("game_biz","hk4e_cn").put("game_uid","100000001").put("region","cn_gf01").put("nickname","fixture"))));
     }
     if(url.contains("/info?"))return ok(new JSONObject().put("is_sign",signed.contains(headers.get("Cookie")))
       .put("total_sign_day",1).put("today","2026-11-21"));
     if(url.endsWith("/sign")){posts++;signed.add(headers.get("Cookie"));return ok(new JSONObject().put("success",0));}
     if(url.contains("/home?"))return ok(new JSONObject().put("awards",new JSONArray().put(new JSONObject().put("name","fixture reward").put("cnt",1))));
     if(url.equals(HubApi.CLOUD)){cloudCalls++;return ok(new JSONObject().put("free_time",new JSONObject().put("free_time",600).put("send_freetime",0)));}
     throw new AssertionError("Unexpected network path in host fixture");
   }
   JSONObject ok(JSONObject data){return new JSONObject().put("retcode",0).put("data",data);}
 }
 static Object field(HubController c,String name)throws Exception{Field f=HubController.class.getDeclaredField(name);f.setAccessible(true);return f.get(c);}
 static void settle(HubController c)throws Exception{
   ((ExecutorService)field(c,"accounts")).submit(()->{}).get(5,TimeUnit.SECONDS);
   Handler.drain();
 }
 public static void main(String[] args)throws Exception {
   Provider provider=new Provider("AndroidKeyStore","1.0","JVM TEST DOUBLE; no hardware key store"){
     {put("KeyStore.AndroidKeyStore",HostStore.class.getName());}
   };
   Security.addProvider(provider);
   KeyGenerator generator=KeyGenerator.getInstance("AES");generator.init(256);HostStore.key=generator.generateKey();
   Context context=new Context();HubVault vault=new HubVault(context);
   check(vault.load().getJSONArray("accounts").length()==0,"fresh vault starts empty");
   JSONObject savedAccount=new JSONObject().put("id","123").put("name","fixture").put("cookie",COOKIE)
     .put("combo","synthetic-combo").put("roles",new JSONArray().put(new JSONObject().put("key","one")))
     .put("results",new JSONArray()).put("disabled",new JSONArray());
   JSONObject data=new JSONObject().put("accounts",new JSONArray().put(savedAccount)).put("selected","123");
   vault.save(data);
   String first=context.prefs("account-vault").getString("data","");
   check(!first.contains("synthetic")&&!first.contains("cookie_token"),"saved envelope contains no plaintext credential");
   check(vault.load().getJSONArray("accounts").getJSONObject(0).getString("cookie").equals(COOKIE),"AES-GCM round trip uses production vault");
   vault.save(data);
   String second=context.prefs("account-vault").getString("data","");
   check(!new JSONObject(first).getString("iv").equals(new JSONObject(second).getString("iv")),"every save gets a new GCM IV");
   JSONObject projection=HubVault.publicAccount(savedAccount);
   check(!projection.has("cookie")&&!projection.has("combo")&&projection.getBoolean("hasCloud"),"public account is a secret-free whitelist");
   savedAccount.getJSONArray("roles").getJSONObject(0).put("key","mutated");
   check(projection.getJSONArray("roles").getJSONObject(0).getString("key").equals("one"),"queued public snapshots do not share mutable arrays");
   JSONObject corrupt=new JSONObject(second);
   byte[] ciphertext=Base64.getDecoder().decode(corrupt.getString("cipher"));ciphertext[0]^=1;
   corrupt.put("cipher",Base64.getEncoder().encodeToString(ciphertext));
   context.prefs("account-vault").values.put("data",corrupt.toString());
   reject(vault::load,"GCM authentication rejects tampered saved account");
   context.prefs("account-vault").values.put("data",second);
   Key good=HostStore.key;HostStore.key=null;
   reject(vault::load,"missing key never triggers generation over existing ciphertext");
   check(context.prefs("account-vault").getString("data","").equals(second),"missing-key failure leaves ciphertext intact");
   HostStore.key=good;
   context=new Context();
   context.prefs("public-content").values.put("lastRefresh",System.currentTimeMillis());
   HubController controller=HubController.get(context);
   Fake fake=new Fake();
   Field api=HubController.class.getDeclaredField("api");api.setAccessible(true);api.set(controller,new HubApi(fake,ms->{}));
   Events events=new Events();
   try {
     controller.attach(events);Handler.drain();
     check(events.state.getJSONArray("accounts").length()==0,"controller initial public state");
     fake.started=new CountDownLatch(1);fake.release=new CountDownLatch(1);
     CountDownLatch started=fake.started;
     controller.importCookie(COOKIE,"测试账号");
     check(started.await(5,TimeUnit.SECONDS),"first import reached credential verification");
     controller.importCookie("account_id=456; cookie_token=other-synthetic","duplicate");
     Handler.drain();
     check(events.state.getBoolean("busy"),"account task publishes busy state");
     check(events.messages.stream().anyMatch(s->s.contains("正在处理")),"duplicate account tasks rejected visibly");
     controller.detach(events);Events rotated=new Events();controller.attach(rotated);Handler.drain();
     check(rotated.state.getBoolean("busy"),"reattached screen observes existing task");
     fake.release.countDown();settle(controller);events=rotated;
     check(fake.roleCalls==1,"screen recreation and duplicate click do not repeat import");
     check(events.account().getString("id").equals("123")&&!events.state.getBoolean("busy"),"verified identity imported once");
     check(events.state.getString("selected").equals("123"),"first import selects correct account");
     check(events.account().getJSONArray("results").length()==0,"import never silently checks in");
     check(!events.account().toString().contains("cookie_token"),"controller never exposes saved credential");
     context.prefs("account-vault").failNextCommit=true;
     controller.remove("123");settle(controller);
     check(events.state.getJSONArray("accounts").length()==1,"failed remove restores committed account in memory");
     check(events.state.getString("selected").equals("123"),"failed remove restores selection");
     context.prefs("account-vault").failNextCommit=true;
     controller.importCookie("account_id=456; cookie_token=other-synthetic","second");settle(controller);
     check(events.state.getJSONArray("accounts").length()==1,"failed import does not leave unsaved account");
     check(events.state.getString("selected").equals("123"),"failed import restores old selection");
     controller.sign("123",false);settle(controller);
     check(fake.posts==1,"manual sign executes one POST");
     check(events.account().getJSONArray("results").getJSONObject(0).getBoolean("ok"),"confirmed result saved");
     controller.sign("123",false);settle(controller);
     check(fake.posts==1,"already-signed role does not POST a second time");
     check(events.account().getJSONArray("results").getJSONObject(0).getString("status").equals("今日已签"),"already-signed state retained honestly");
     String key=events.account().getJSONArray("roles").getJSONObject(0).getString("key");
     controller.options("123",key,false);settle(controller);
     check(events.account().getJSONArray("disabled").getString(0).equals(key),"role opt-out persisted");
     int before=events.account().getJSONArray("results").length();
     controller.sign("123",false);settle(controller);
     check(events.account().getJSONArray("results").length()==before,"disabled roles produce no fake check-in result");
     controller.options("123",key,true);settle(controller);
     check(events.account().getJSONArray("disabled").length()==0,"role re-enable removes opt-out");
     controller.calendar("123",key);settle(controller);
     check(events.calendar.getJSONArray("awards").length()==1&&events.calendar.getBoolean("signed"),"calendar delivered for requested role");
     controller.cloudToken("123","bad\r\nheader");settle(controller);
     check(!events.account().getBoolean("hasCloud"),"invalid cloud header never stored");
     controller.cloudToken("123","synthetic-cloud-token");settle(controller);
     check(events.account().getBoolean("hasCloud")&&!events.account().has("combo"),"cloud presence exposed without value");
     controller.cloudToken("123","");settle(controller);
     check(!events.account().getBoolean("hasCloud"),"cloud credential can be removed");
     controller.importCookie("account_id=456; cookie_token=other-synthetic","第二账号");settle(controller);
     check(events.state.getJSONArray("accounts").length()==2,"second account remains independent");
     controller.select("123");settle(controller);
     check(events.state.getString("selected").equals("123"),"switch returns requested saved account");
     controller.sign("",true);settle(controller);
     check(fake.posts==2,"all-account batch does not re-post first account and signs the second");
     for(int i=0;i<62;i++){controller.sign("123",false);settle(controller);}
     check(events.account().getJSONArray("results").length()==60,"result history is bounded");
     check(!events.account().getBoolean("hasCommunity"),"ordinary web login is not a community authorization");
     String[] completion={null};
     controller.importCommunity("account_id=456; cookie_token=other; stoken=s; mid=m","123",error->completion[0]=error);
     settle(controller);
     check(completion[0]!=null&&!completion[0].isEmpty(),"community account mismatch reported to native acquisition dialog");
     check(events.state.getString("selected").equals("123")&&!events.account().getBoolean("hasCommunity"),"mismatched authorization never changes current account");
     controller.importCommunity(COOKIE+"; stoken=synthetic-community; mid=mid-test","123",error->completion[0]=error);
     settle(controller);
     check(completion[0].isEmpty()&&events.account().getBoolean("hasCommunity")&&events.account().getBoolean("community"),"matching community authorization saved and enabled");
     check(events.account().getString("name").equals("测试账号"),"credential refresh preserves the user's account name");
     controller.importCookie(COOKIE,"");settle(controller);
     check(events.account().getBoolean("hasCommunity"),"ordinary web relogin preserves existing community credential");
     controller.saveCloudLogin("123","456","synthetic-cloud-token",error->completion[0]=error);settle(controller);
     check(!completion[0].isEmpty()&&!events.account().getBoolean("hasCloud"),"cloud mismatch refuses persistence");
     controller.saveCloudLogin("123","123","synthetic-cloud-token",error->completion[0]=error);settle(controller);
     check(completion[0].isEmpty()&&events.account().getBoolean("hasCloud")&&events.account().getBoolean("cloud"),"validated cloud credential saved and enabled");
     check(events.payloads.stream().noneMatch(s->s.contains("synthetic-community")),"community token never enters UI events");
     controller.options("123","community",false);settle(controller);
     fake.failRoles=true;int cloudBefore=fake.cloudCalls;
     controller.sign("123",false);settle(controller);fake.failRoles=false;
     check(fake.cloudCalls==cloudBefore+1,"expired game Cookie does not skip independent cloud authorization");
     check(events.account().getJSONArray("roles").length()==1,"failed role refresh does not erase saved roles");
     controller.remove("123");settle(controller);
     check(events.state.getJSONArray("accounts").length()==1&&events.state.getString("selected").equals("456"),"remove selects remaining account");
     controller.remove("456");settle(controller);
     check(events.state.getJSONArray("accounts").length()==0&&events.state.getString("selected").isEmpty(),"last removal returns signed-out state");
     check(events.payloads.stream().noneMatch(s->s.contains("synthetic-only-secret")||s.contains("synthetic-cloud-token")||s.contains("other-synthetic")),
       "all queued UI payloads exclude synthetic credentials");
     System.out.println(new JSONObject().put("assertions",checks).toString());
   } finally {
     ((ExecutorService)field(controller,"accounts")).shutdownNow();
     ((ExecutorService)field(controller,"feeds")).shutdownNow();
     Security.removeProvider("AndroidKeyStore");
   }
 }
}
"""
with tempfile.TemporaryDirectory(prefix="hub-state-tests-") as directory:
    folder = Path(directory)
    files = []
    for relative, content in stubs.items():
        target = folder / relative
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content, encoding="utf-8")
        files.append(str(target))
    test = folder / "HubStateTest.java"
    test.write_text(harness, encoding="utf-8")
    production = [ROOT / "app/src/main/java/Columbina/Hyposelenia" / name
                  for name in ("HubApi.java", "HubAuthApi.java", "HubVault.java", "HubController.java")]
    subprocess.run([str(JAVA / "javac.exe"), "-encoding", "UTF-8", "-cp", str(JAR),
                    "-d", str(folder), *files, *map(str, production), str(test)], check=True)
    output = subprocess.check_output([str(JAVA / "java.exe"), "-Dfile.encoding=UTF-8",
                                      "-cp", f"{folder};{JAR}", "Columbina.Hyposelenia.HubStateTest"],
                                     encoding="utf-8", timeout=45)
    report = json.loads(output)
report.update({
    "source_sha256": {p.relative_to(ROOT).as_posix(): hashlib.sha256(p.read_bytes()).hexdigest()
                      for p in [*production, Path(__file__).resolve()]},
    "android_boundaries_mocked": True,
    "cipher": "actual_production_AES_GCM_vault_with_JVM_only_key_provider",
    "android_keystore_device_tested": False,
    "authenticated_network_used": False,
})
(REPORTS / "hub-state.json").write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
print(f'PASS: {report["assertions"]} account lifecycle/storage assertions; Android boundaries mocked')
