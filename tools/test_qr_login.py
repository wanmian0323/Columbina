"""Exercise QR parsing, SDK routing and stale-response guards on the real Java code."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile
import urllib.request

ROOT = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument("--jdk", default=os.environ.get("JAVA_HOME", "C:/Program Files/Java/jdk-17"))
args = parser.parse_args()
java = Path(args.jdk) / "bin"
cache = ROOT / ".build/verification"
cache.mkdir(parents=True, exist_ok=True)
json_jar = cache / "json-20240303.jar"
if not json_jar.exists():
    url = "https://repo.maven.apache.org/maven2/org/json/json/20240303/json-20240303.jar"
    with urllib.request.urlopen(url, timeout=30) as response:
        json_jar.write_bytes(response.read())
dependency_sha256 = hashlib.sha256(json_jar.read_bytes()).hexdigest()
if dependency_sha256 != "3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed":
    raise SystemExit("JSON test dependency hash differs")

source = r'''
package Columbina.Hyposelenia;
import org.json.JSONObject;
import org.json.JSONArray;
import java.util.HashMap;
import java.util.Map;
public final class QrLoginTest {
  static int checks;
  interface Run {void run() throws Exception;}
  static void check(boolean value,String message){
    checks++;if(!value)throw new AssertionError(message);
  }
  static void rejected(Run action,String message)throws Exception{
    try{action.run();throw new AssertionError(message);}
    catch(QrLoginProtocol.Failure expected){checks++;}
  }
  static JSONObject confirmed()throws Exception{
    return new JSONObject("{\"status\":\"Confirmed\",\"app_id\":\"test-passport-app\","+
      "\"client_type\":2,\"tokens\":[{\"token_type\":1,\"token\":\"test-session-not-a-credential\"}],"+
      "\"user_info\":{\"aid\":\"123456\",\"mid\":\"test-account-mid\"}}");
  }
  static QrLoginProtocol.Credentials parse(JSONObject data)throws Exception{
    return QrLoginProtocol.credentials(data,"test-passport-app","2");
  }
  static JSONObject created(String url)throws Exception{
    return new JSONObject().put("url",url).put("ticket","testticket_123");
  }
  public static final class TestActivity {}
  public interface LoginCallback {
    void onSuccess(TestAccount account);
    void onFailed(int code,String message);
  }
  public static final class TestAccount {
    String aid,mid,token;int tokenType,loginType;
    public void setAid(String value){aid=value;}
    public void setMid(String value){mid=value;}
    public void setTokenStr(String value){token=value;}
    public void setTokenType(int value){tokenType=value;}
    public void setLoginType(int value){loginType=value;}
    public String getAid(){return aid;}
    public String getMid(){return mid;}
  }
  public static final class TestLoginManager {
    int calls,code;TestAccount submitted;
    private void loginVerify(TestActivity activity,TestAccount account,
        LoginCallback callback,boolean loading){
      calls++;submitted=account;
      if(code!=0)callback.onFailed(code,"synthetic-error-not-a-server-message");
      else callback.onSuccess(account);
    }
  }
  public static final class Result implements LoginCallback {
    int errors,successes,code;TestAccount account;
    public void onSuccess(TestAccount account){successes++;this.account=account;}
    public void onFailed(int code,String message){errors++;this.code=code;}
  }
  public static void main(String[] args)throws Exception{
    String endpoint="https://passport-api.mihoyo.com";
    check(QrLoginProtocol.endpoint(endpoint,"createQRLogin").getPath().equals(
      "/account/ma-cn-passport/app/createQRLogin"),"official app endpoint");
    check(QrLoginProtocol.endpoint(endpoint+"/","queryQRLoginStatus").getPath().equals(
      "/account/ma-cn-passport/app/queryQRLoginStatus"),"query uses the same app service");
    for(String bad:new String[]{
      endpoint.replace("https:","http:"),
      endpoint+".attacker.invalid",
      endpoint+"@attacker.invalid",
      endpoint+"?redirect=https://attacker.invalid",
      endpoint+"/account/ma-cn-passport/web",endpoint+"/..",endpoint+"#anything",endpoint+":8443"})
      rejected(()->QrLoginProtocol.endpoint(bad,"createQRLogin"),"foreign endpoint");
    rejected(()->QrLoginProtocol.endpoint(endpoint,"confirmQRLogin"),"requester must not confirm for the owner");
    String qr="https://user.mihoyo.com/login-platform/mobile.html?tk=testticket_123&token_types=1&expire=180#/login/qr";
    check(QrLoginProtocol.ticket(created(qr)).equals("testticket_123"),"modern ticket matches rendered QR");
    for(String bad:new String[]{
      qr.replace("token_types=1","token_types=4"),
      qr.replace("token_types=1","token_types=16"),
      qr.replace("token_types=1","token_types=1&token_types=4"),
      qr.replace("tk=testticket_123","tk=another_ticket"),
      qr.replace("tk=testticket_123","tk=testticket_123&tk=another_ticket"),
      qr.replace("user.mihoyo.com","user.mihoyo.com.attacker.invalid"),
      qr.replace("https:","http:"),qr.replace("testticket_123","%0Aabcdefgh"),
      qr.replace("mobile.html","payment.html"),qr.replace("#/login/qr","#/login/password"),
      qr.replace("user.mihoyo.com","user.mihoyo.com:8443"),
      qr.replace("user.mihoyo.com","someone@user.mihoyo.com")})
      rejected(()->QrLoginProtocol.ticket(created(bad)),"foreign/malformed QR");
    rejected(()->QrLoginProtocol.ticket(created(qr).put("ticket",JSONObject.NULL)),"missing response ticket");
    rejected(()->QrLoginProtocol.ticket(created(qr).put("ticket",new JSONObject())),"ticket must be text");
    JSONObject waiting=new JSONObject("{\"retcode\":0,\"data\":{\"status\":\"Created\","+
      "\"app_id\":\"test-passport-app\",\"client_type\":2,\"tokens\":[],\"user_info\":null,"+
      "\"realname_info\":null,\"need_realperson\":false,\"ext\":\"\",\"scan_game_biz\":\"\"}}");
    check(QrLoginProtocol.state(QrLoginProtocol.data(waiting),"test-passport-app","2").equals("Created"),"observed unconfirmed response");
    rejected(()->parse(QrLoginProtocol.data(waiting)),"created session has no login authority");
    rejected(()->QrLoginProtocol.data(new JSONObject("{\"retcode\":-3501,\"data\":{}}")),"expired ticket");
    rejected(()->QrLoginProtocol.data(new JSONObject("{\"retcode\":0}")),"missing response data");
    rejected(()->QrLoginProtocol.data(new JSONObject("{\"retcode\":0.5,\"data\":{}}")),"fractional code must not coerce to success");
    for(int code:new int[]{-3503,-3504,-3505,-3506,-5300})
      rejected(()->QrLoginProtocol.data(new JSONObject().put("retcode",code).put("data",confirmed())),"nonzero code cannot authorize login");
    try {
      QrLoginProtocol.data(new JSONObject("{\"retcode\":-3503,\"message\":\"test-sensitive-detail\",\"data\":{\"status\":\"Confirmed\"}}"));
      throw new AssertionError("risk rejection was accepted");
    } catch(QrLoginProtocol.Failure denied) {
      check(denied.code==-3503,"preserve risk error code for stage-only diagnostics");
      check(denied.getMessage().contains("-3503"),"show explicit risk rejection");
      check(!denied.getMessage().contains("test-sensitive-detail"),"do not copy raw service error into diagnostics");
    }
    Map<String,String> sdk=new HashMap<>();
    sdk.put("x-rpc-device_id","test-device");
    sdk.put("x-rpc-device_fp","sdk-supplied-test-fingerprint");
    sdk.put("x-rpc-client_type","2");
    sdk.put("x-rpc-game_biz","hk4e_cn");
    sdk.put("x-rpc-app_id","test-passport-app");
    sdk.put("x-rpc-sys_version","test-system");
    sdk.put("Cookie","not-a-real-credential");
    Map<String,String> headers=QrLoginProtocol.sdkHeaders(sdk,"test-device","test-passport-app");
    check(headers.get("x-rpc-client_type").equals("2"),"retain real SDK client type");
    check(headers.get("x-rpc-device_fp").equals("sdk-supplied-test-fingerprint"),"retain SDK fingerprint verbatim");
    check(headers.get("x-rpc-device_id").equals("test-device"),"body and header use same SDK device");
    check(!headers.containsKey("cookie"),"do not copy account cookies");
    rejected(()->QrLoginProtocol.sdkHeaders(sdk,"another-device","test-passport-app"),"reject changed device within QR attempt");
    rejected(()->QrLoginProtocol.sdkHeaders(sdk,"test-device","another-app"),"reject different passport app");
    sdk.put("x-rpc-device_fp","");
    rejected(()->QrLoginProtocol.sdkHeaders(sdk,"test-device","test-passport-app"),"wait for actual SDK fingerprint");
    check(headers.get("x-rpc-device_fp").equals("sdk-supplied-test-fingerprint"),"header snapshot detached from SDK map");
    sdk.put("x-rpc-device_fp","sdk-supplied-test-fingerprint");
    sdk.put("X-RPC-DEVICE_ID","test-device");
    rejected(()->QrLoginProtocol.sdkHeaders(sdk,"test-device","test-passport-app"),"reject case-folded duplicate headers");
    sdk.remove("X-RPC-DEVICE_ID");
    sdk.put("x-rpc-sys_version","bad\r\nInjected: value");
    rejected(()->QrLoginProtocol.sdkHeaders(sdk,"test-device","test-passport-app"),"reject header injection");
    sdk.put("x-rpc-sys_version","test-system");
    sdk.put("x-rpc-game_biz","hkrpg_cn");
    rejected(()->QrLoginProtocol.sdkHeaders(sdk,"test-device","test-passport-app"),"reject another game config");
    JSONObject payload=confirmed();
    QrLoginProtocol.Credentials v2=parse(payload);
    check(v2.accountId==123456&&v2.token.equals("test-session-not-a-credential"),"confirmed modern session");
    check(v2.mid.equals("test-account-mid"),"modern session retains account binding");
    check(!v2.toString().contains(v2.mid)&&!v2.toString().contains(v2.token)&&!v2.toString().contains("123456"),"redacted diagnostics");
    rejected(()->parse(confirmed().put("status","Scanned")),"scan alone is not owner confirmation");
    rejected(()->parse(confirmed().put("status","Unknown")),"unknown state is terminal");
    rejected(()->parse(confirmed().put("app_id","another-app")),"another application cannot consume the QR");
    rejected(()->parse(confirmed().put("client_type",1)),"another client cannot consume the QR");
    rejected(()->parse(confirmed().put("client_type",2.5)),"fractional client type rejected");
    rejected(()->parse(confirmed().put("user_info",JSONObject.NULL)),"missing account");
    for(Object aid:new Object[]{"2147483648","-1","0","",123.5,new JSONObject(),JSONObject.NULL}){
      JSONObject bad=confirmed();bad.getJSONObject("user_info").put("aid",aid);
      rejected(()->parse(bad),"invalid account id cannot truncate or alias");
    }
    JSONObject numericAid=confirmed();numericAid.getJSONObject("user_info").put("aid",123456);
    check(parse(numericAid).accountId==123456,"integer account id is supported by the official entity");
    for(Object mid:new Object[]{"","  ","bad\nmid",new JSONObject(),JSONObject.NULL}){
      JSONObject bad=confirmed();bad.getJSONObject("user_info").put("mid",mid);
      rejected(()->parse(bad),"invalid mid");
    }
    for(Object token:new Object[]{"","  ","a"+(char)0+"b",new JSONObject(),JSONObject.NULL}){
      JSONObject bad=confirmed();bad.getJSONArray("tokens").getJSONObject(0).put("token",token);
      rejected(()->parse(bad),"invalid session token");
    }
    for(Object type:new Object[]{0,2,4,16,1.5,JSONObject.NULL}){
      JSONObject bad=confirmed();bad.getJSONArray("tokens").getJSONObject(0).put("token_type",type);
      rejected(()->parse(bad),"never relabel cookies or game tokens as sessions");
    }
    rejected(()->parse(confirmed().put("tokens",new JSONArray())),"empty credential set");
    rejected(()->parse(confirmed().put("tokens",new JSONArray().put("session"))),"credential is a typed object");
    JSONObject duplicate=confirmed();
    duplicate.getJSONArray("tokens").put(new JSONObject("{\"token_type\":1,\"token\":\"another-test-session\"}"));
    rejected(()->parse(duplicate),"ambiguous session credentials");
    rejected(()->parse(new JSONObject("{\"stat\":\"Confirmed\",\"payload\":{\"proto\":\"Account\",\"raw\":{\"uid\":\"123456\",\"token\":\"legacy\"}}}")),"legacy Panda payload cannot enter modern flow");
    String schema=QrLoginProtocol.schema(payload);
    check(schema.contains("session_type=true"),"structural diagnosis records actual session type");
    check(!schema.contains("123456")&&!schema.contains(v2.mid)&&!schema.contains(v2.token),"structural diagnosis contains no credential values");
    check(QrLoginProtocol.schema(new JSONObject()).equals("payload schema unavailable"),"malformed diagnostic does not throw");
    String failure=QrLoginProtocol.sdkFailure(-5300,false);
    check(failure.contains("-5300")&&failure.contains("T4-V"),"failure shows numeric code and new stage");
    check(QrLoginProtocol.sdkFailure(0,true).contains("已取消"),"cancellation is distinguished from rejection");
    TestLoginManager passport=new TestLoginManager();
    QrLoginSdk sdkBridge=new QrLoginSdk(passport,TestActivity.class,TestAccount.class,LoginCallback.class);
    Result v2result=new Result();passport.code=-5300;
    sdkBridge.verify(new TestActivity(),v2,v2result);
    check(passport.calls==1,"a rejection is not retried");
    check(passport.submitted.token.equals(v2.token)&&passport.submitted.mid.equals(v2.mid),"v2 verifier receives stoken and matching mid");
    check(passport.submitted.tokenType==1&&passport.submitted.loginType==7,"v2 uses Android Passport token enum and QR login type");
    check(v2result.errors==1&&v2result.successes==0&&v2result.code==-5300,"server rejection remains terminal");
    passport.code=0;Result accepted=new Result();
    sdkBridge.verify(new TestActivity(),v2,accepted);
    check(accepted.successes==1&&accepted.errors==0,"only verifier success can continue");
    check(sdkBridge.matchesAccount(v2.accountId,v2.mid,accepted.account),"verified account binding");
    check(!sdkBridge.matchesAccount(v2.accountId,"another-test-mid",accepted.account),"another mid cannot consume confirmed QR");
    check(!sdkBridge.matchesAccount(654321,v2.mid,accepted.account),"another aid cannot consume confirmed QR");
    check(!sdkBridge.matchesAccount(v2.accountId,"",accepted.account),"mid binding must not be omitted");
    check(!sdkBridge.matchesAccount(v2.accountId,v2.mid,null),"missing verified account rejected");
    check(!sdkBridge.matchesAccount(v2.accountId,v2.mid,new Object()),"unexpected SDK result type rejected");
    QrLoginGate g=new QrLoginGate();Object original=new Object(),replacement=new Object();
    check(g.begin(null,100)==-1,"no synthetic game callback");
    int first=g.begin(original,100);
    check(g.accepts(first,original,101),"current pending callback");
    check(!g.accepts(first,replacement,101),"another login cannot consume the result");
    int refreshed=g.begin(original,102);
    check(!g.accepts(first,original,103),"old QR completion rejected after refresh");
    check(g.accepts(refreshed,original,103),"refreshed QR active");
    check(!g.confirm(first,original,103),"old confirmation rejected");
    check(g.confirm(refreshed,original,104),"current owner confirmed once");
    check(!g.confirm(refreshed,original,105),"no duplicate credential submission");
    check(g.begin(original,106)==-1,"no second QR while SDK verifies");
    check(g.accepts(refreshed,original,999999),"SDK-owned verification can outlive QR");
    check(!g.continueLogin(refreshed,replacement,999999),"SDK success remains bound to original callback");
    check(g.continueLogin(refreshed,original,999999),"SDK success continues original login once");
    check(!g.continueLogin(refreshed,original,999999),"duplicate SDK success cannot start another login");
    check(!g.accepts(refreshed,original,999999),"late callbacks ignored after continuation");
    check(g.begin(original,999999)==-1,"new QR blocked during normal login handoff");
    g.end();
    check(!g.accepts(refreshed,original,999999),"late SDK result ignored after return/cancel");
    int next=g.begin(replacement,200);
    check(!g.continueLogin(next,replacement,201),"unconfirmed QR cannot continue login");
    check(!g.accepts(next,original,201),"new attempt bound to new callback");
    check(!g.accepts(next,replacement,199),"clock regression rejected");
    check(!g.accepts(next,replacement,200+QrLoginProtocol.LIFETIME_MS),"expired QR rejected");
    check(g.matches(next,replacement),"expiration can still be shown to the user");
    check(!g.confirm(next,replacement,200+QrLoginProtocol.LIFETIME_MS),"expired confirmation rejected");
    g.end();check(!g.verifying(),"normal login completion clears experiment");
    System.out.println("PASS: "+checks+" QR protocol/SDK/lifecycle assertions");
  }
}
'''
with tempfile.TemporaryDirectory(prefix="mihayou-qr-") as directory:
    work = Path(directory)
    test = work / "QrLoginTest.java"
    test.write_text(source, encoding="utf-8")
    production = ROOT / "app/src/main/java/Columbina/Hyposelenia"
    subprocess.run([
        str(java / "javac.exe"), "-encoding", "UTF-8", "-cp", str(json_jar),
        "-d", str(work), str(test), str(production / "QrLoginProtocol.java"),
        str(production / "QrLoginGate.java"), str(production / "QrLoginSdk.java"),
    ], check=True)
    result = subprocess.run([
        str(java / "java.exe"), "-cp", str(work) + ";" + str(json_jar),
        "Columbina.Hyposelenia.QrLoginTest",
    ], check=True, capture_output=True, text=True)
    print(result.stdout.strip())
    count = int(re.search(r"PASS: (\d+) ", result.stdout).group(1))
    report = {
        "assertions_passed": count,
        "dependency_sha256": dependency_sha256,
        "source_sha256": {
            name: hashlib.sha256((production / name).read_bytes()).hexdigest()
            for name in ("QrLoginProtocol.java", "QrLoginGate.java", "QrLoginSdk.java")
        },
    }
    (cache / "protocol-tests.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
print("JSON test dependency SHA256:", dependency_sha256)
