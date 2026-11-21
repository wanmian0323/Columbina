"""Actual credential acquisition protocol; synthetic auth fixtures, optional unconfirmed QR smoke test."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument("--live", action="store_true", help="Create and query one unconfirmed official QR; never log in")
args = parser.parse_args()
JAVA = Path(os.environ.get("JAVA_HOME", "C:/Program Files/Java/jdk-17")) / "bin"
JAR = ROOT / ".build/verification/json-20240303.jar"
assert hashlib.sha256(JAR.read_bytes()).hexdigest() == "3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed"
harness = r"""
package Columbina.Hyposelenia;
import org.json.*;
import java.io.*;
import java.util.*;
public final class HubAuthTest {
 static int checks;
 static void check(boolean value,String why){checks++;if(!value)throw new AssertionError(why);}
 interface Action{void run()throws Exception;}
 static void reject(Action a,String why)throws Exception{
   try{a.run();throw new AssertionError(why);}catch(Exception expected){checks++;}
 }
 static final class Fake implements HubApi.Transport {
   final Deque<JSONObject> responses=new ArrayDeque<>();
   final List<String> urls=new ArrayList<>(),bodies=new ArrayList<>();
   final List<Map<String,String>> headers=new ArrayList<>();
   Fake add(JSONObject d){responses.add(new JSONObject().put("retcode",0).put("data",d));return this;}
   public JSONObject send(String u,String b,Map<String,String> h){
     urls.add(u);bodies.add(b);headers.add(new LinkedHashMap<>(h));
     if(responses.isEmpty())throw new AssertionError("Unexpected request");return responses.remove();
   }
 }
 static JSONObject qr() {
   return new JSONObject().put("ticket","synthetic_ticket_123")
     .put("url","https://user.mihoyo.com/login-platform/mobile.html?expire=180&tk=synthetic_ticket_123&token_types=1#/login/qr");
 }
 static JSONObject status(String state){
   return new JSONObject().put("status",state).put("app_id",HubAuthApi.APP_ID).put("client_type",3);
 }
 static JSONObject confirmed(){
   return status("Confirmed").put("user_info",new JSONObject().put("aid","123").put("mid","synthetic-mid"))
     .put("tokens",new JSONArray().put(new JSONObject().put("token_type",1).put("token","v2_synthetic_stoken")));
 }
 static HubAuthApi api(Fake f){return new HubAuthApi(f,"SYNTHETIC-DEVICE-123456789");}
 public static void main(String[] args)throws Exception {
   check(HubApi.apiUrl(HubAuthApi.CREATE),"passport transport host explicitly allowed");
   check(HubAuthApi.parseQr(qr()).ticket.equals("synthetic_ticket_123"),"QR ticket parsed and matched");
   check(HubAuthApi.parseQr(qr()).toString().equals("CommunityLoginQr[redacted]"),"QR toString redacted");
   for(String url:new String[]{
     "http://user.mihoyo.com/login-platform/mobile.html?tk=synthetic_ticket_123&token_types=1#/login/qr",
     "https://user.mihoyo.com.evil.test/login-platform/mobile.html?tk=synthetic_ticket_123&token_types=1#/login/qr",
     "https://evil.test/?tk=synthetic_ticket_123&token_types=1#/login/qr",
     "https://user.mihoyo.com/login-platform/mobile.html?tk=different_ticket&token_types=1#/login/qr",
     "https://user.mihoyo.com/login-platform/mobile.html?tk=synthetic_ticket_123&token_types=4#/login/qr",
     "https://user.mihoyo.com/login-platform/mobile.html?tk=synthetic_ticket_123&token_types=1&token_types=1#/login/qr",
     "https://user.mihoyo.com/login-platform/mobile.html?tk=synthetic_ticket_123&token_types=1#/elsewhere",
     "https://user.mihoyo.com:8443/login-platform/mobile.html?tk=synthetic_ticket_123&token_types=1#/login/qr",
     "https://x@user.mihoyo.com/login-platform/mobile.html?tk=synthetic_ticket_123&token_types=1#/login/qr"
   })reject(()->HubAuthApi.parseQr(qr().put("url",url)),"unsafe QR rejected");
   for(String phase:new String[]{"Created","Scanned","Confirmed"})
     check(HubAuthApi.state(status(phase)).equals(phase.toLowerCase()),"known QR state");
   reject(()->HubAuthApi.state(status("unknown")),"unknown state");
   reject(()->HubAuthApi.state(status("Confirmed").put("app_id","other-app")),"wrong passport application");
   reject(()->HubAuthApi.state(status("Confirmed").put("client_type",2)),"wrong client context");
   Fake fake=new Fake().add(qr()).add(status("Created"));
   HubAuthApi auth=api(fake);HubAuthApi.Qr request=auth.create();auth.poll(request);
   check(fake.urls.equals(Arrays.asList(HubAuthApi.CREATE,HubAuthApi.QUERY)),"only create/poll, never scan or confirm for owner");
   check(fake.bodies.get(0).equals("{}")&&new JSONObject(fake.bodies.get(1)).getString("ticket").equals(request.ticket),"exact poll session body");
   check(fake.headers.stream().noneMatch(h->h.containsKey("Cookie")),"unauthenticated QR requests carry no saved credentials");
   check(fake.headers.stream().allMatch(h->h.get("x-rpc-device_id").equals("SYNTHETIC-DEVICE-123456789")),"stable device identity within login");
   check(fake.headers.get(0).get("DS").split(",")[1].length()==6,"passport DS nonce length");
   check(HubAuthApi.passportDs("salt-test",1700000000L,"abcdef","{}").equals("EXPECTED_DS"),"passport DS fixture body binding");
   fake=new Fake().add(new JSONObject().put("cookie_token","v2_cookie_fixture").put("uid","123"))
     .add(new JSONObject().put("ltoken","v2_ltoken_fixture"));
   String cookie=api(fake).exchange(confirmed(),"123");
   Map<String,String> pairs=HubApi.parseCookie(cookie);
   check(HubApi.accountId(pairs).equals("123"),"canonical confirmed identity");
   check(pairs.get("stoken").equals("v2_synthetic_stoken")&&pairs.get("mid").equals("synthetic-mid"),"community credentials retained");
   check(pairs.get("cookie_token_v2").equals("v2_cookie_fixture")&&pairs.get("ltoken_v2").equals("v2_ltoken_fixture"),"web token names derived from token version");
   check(pairs.get("account_mid_v2").equals("synthetic-mid")&&pairs.get("ltmid_v2").equals("synthetic-mid"),"v2 identity linkage");
   check(fake.urls.equals(Arrays.asList(HubAuthApi.COOKIE,HubAuthApi.LTOKEN)),"exchange restricted to declared official APIs");
   check(fake.headers.get(0).get("Cookie").equals("stuid=123; stoken=v2_synthetic_stoken; mid=synthetic-mid"),"exchange sends scoped app credentials only");
   check(fake.headers.get(0).get("x-rpc-client_type").equals("2"),"exchange uses app context");
   final Fake mismatch=new Fake();
   reject(()->api(mismatch).exchange(confirmed(),"999"),"QR for other account refused");
   check(mismatch.urls.isEmpty(),"account mismatch rejected before token exchange");
   reject(()->api(new Fake()).exchange(status("Scanned"),"123"),"scanned is not confirmed");
   reject(()->api(new Fake()).exchange(confirmed().put("tokens",new JSONArray().put(new JSONObject().put("token_type",4).put("token","x"))),"123"),"web token never interpreted as stoken");
   reject(()->api(new Fake()).exchange(confirmed().put("user_info",new JSONObject().put("aid","123").put("mid","bad;cookie")),"123"),"response credential injection");
   reject(()->api(new Fake()).exchange(confirmed().put("tokens",new JSONArray().put(new JSONObject().put("token_type",1).put("token","one")).put(new JSONObject().put("token_type",1).put("token","two"))),"123"),"ambiguous duplicate stokens refused");
   final Fake crossed=new Fake().add(new JSONObject().put("cookie_token","v2_fixture").put("uid","999"));
   reject(()->api(crossed).exchange(confirmed(),"123"),"exchange account UID must match");
   check(crossed.urls.size()==1,"mismatched exchange stops immediately");
   for(int code:new int[]{-3501,-106,-3505,-3506,1034,-100}){
     final Fake failure=new Fake();failure.responses.add(new JSONObject().put("retcode",code));
     reject(()->api(failure).create(),"login failures never return usable QR");
   }
   check(HubAuthApi.hasCommunity(cookie)&&!HubAuthApi.hasCommunity("account_id=123; cookie_token=x"),"community readiness is based on real fields");
   check(HubAuthApi.identity(HubApi.parseCookie("account_id=123; ltuid_v2=123")).equals("123"),"cloud identity without exporting cookie token");
   reject(()->HubAuthApi.identity(HubApi.parseCookie("account_id=123; ltuid=999")),"conflicting cloud identity");
   reject(()->HubAuthApi.identity(HubApi.parseCookie("cookie_token=x")),"missing cloud identity");
   Map<String,String> headers=new LinkedHashMap<>();headers.put("X-Rpc-Combo_Token","synthetic_cloud_token");
   check(HubAuthApi.cloudCandidate(HubApi.CLOUD,"GET",headers,"account_id=123","123").equals("synthetic_cloud_token"),"official wallet header captured case-insensitively");
   check(HubAuthApi.cloudCandidate(HubApi.CLOUD+"?timestamp=1","GET",headers,"ltuid_v2=123","123").equals("synthetic_cloud_token"),"wallet query arguments allowed");
   for(String url:new String[]{"http://api-cloudgame.mihoyo.com/hk4e_cg_cn/wallet/wallet/get",
       HubApi.CLOUD+"/other",HubApi.CLOUD+"#frag",HubApi.CLOUD.replace(".mihoyo.com",".mihoyo.com.evil.test"),
       HubApi.CLOUD.replace("https://","https://user@"),HubApi.CLOUD.replace(".com/",".com:8443/")}){
     check(HubAuthApi.cloudCandidate(url,"GET",headers,"account_id=123","123").isEmpty(),"non-exact wallet requests ignored");
   }
   check(HubAuthApi.cloudCandidate(HubApi.CLOUD,"POST",headers,"account_id=123","123").isEmpty(),"non-GET wallet request ignored");
   check(HubAuthApi.cloudCandidate(HubApi.CLOUD,"GET",new LinkedHashMap<>(),"account_id=123","123").isEmpty(),"no-header request is not a credential");
   reject(()->HubAuthApi.cloudCandidate(HubApi.CLOUD,"GET",headers,"account_id=999","123"),"cloud login cannot overwrite other account");
   reject(()->HubAuthApi.cloudCandidate(HubApi.CLOUD,"GET",Collections.singletonMap("x-rpc-combo_token","bad\r\nheader"),"account_id=123","123"),"cloud credential CRLF rejected");
   reject(()->HubAuthApi.cloudCandidate(HubApi.CLOUD,"GET",headers,"account_id=123; ltuid_v2=999","123"),"mixed cookie identities refused");
   JSONObject report=new JSONObject();
   if(args.length>0){
     HubAuthApi live=new HubAuthApi(new HubApi.HttpTransport(),UUID.randomUUID().toString().replace("-",""));
     HubAuthApi.Qr liveQr=live.create();check(liveQr.url.startsWith("https://user.mihoyo.com/"),"real official QR initiation");
     JSONObject waiting=live.poll(liveQr);check(HubAuthApi.state(waiting).equals("created"),"real unconfirmed QR query");
     report.put("live_unconfirmed_qr",true).put("live_authenticated",false);
   }
   report.put("assertions",checks);System.out.println(report.toString());
 }
}
"""
fixed = "1700000000,abcdef," + hashlib.md5(b"salt=salt-test&t=1700000000&r=abcdef&b={}&q=").hexdigest()
with tempfile.TemporaryDirectory(prefix="hub-auth-tests-") as directory:
    folder = Path(directory)
    target = folder / "HubAuthTest.java"
    target.write_text(harness.replace("EXPECTED_DS", fixed), encoding="utf-8")
    sources = [ROOT / "app/src/main/java/Columbina/Hyposelenia" / name for name in ("HubApi.java", "HubAuthApi.java")]
    subprocess.run([str(JAVA / "javac.exe"), "-encoding", "UTF-8", "-cp", str(JAR), "-d", str(folder),
                    *map(str, sources), str(target)], check=True)
    result = subprocess.check_output([str(JAVA / "java.exe"), "-Dfile.encoding=UTF-8", "-cp", f"{folder};{JAR}",
                                      "Columbina.Hyposelenia.HubAuthTest", *(["live"] if args.live else [])],
                                     encoding="utf-8", timeout=60)
    report = json.loads(result)
paths = [*sources, ROOT/"app/src/main/java/Columbina/Hyposelenia/HubLogin.java",
         ROOT/"app/src/main/java/Columbina/Hyposelenia/MainActivity.java", Path(__file__).resolve()]
report["source_sha256"] = {p.relative_to(ROOT).as_posix(): hashlib.sha256(p.read_bytes()).hexdigest() for p in paths}
report["authenticated_device_tested"] = False
(ROOT/".build/verification/hub-auth.json").write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
print(f'PASS: {report["assertions"]} credential acquisition assertions; live unconfirmed QR={args.live}')
