"""Run real HubApi code against deterministic transports; optional read-only public API smoke test."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument("--live", action="store_true")
args = parser.parse_args()
JAVA = Path(os.environ.get("JAVA_HOME", "C:/Program Files/Java/jdk-17")) / "bin"
JAR = ROOT / ".build/verification/json-20240303.jar"
assert hashlib.sha256(JAR.read_bytes()).hexdigest() == "3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed"
source = r'''
package Columbina.Hyposelenia;
import org.json.*;
import java.util.*;
import java.io.*;
public final class HubApiTest {
 static int checks=0;
 static void check(boolean b,String reason){checks++;if(!b)throw new AssertionError(reason);}
 interface Run {void run()throws Exception;}
 static void reject(Run f,String reason)throws Exception{
   try{f.run();throw new AssertionError(reason);}catch(IOException expected){checks++;}
 }
 static JSONObject ok(String data)throws Exception{return new JSONObject("{\"retcode\":0,\"data\":"+data+"}");}
 static JSONObject role()throws Exception{return new JSONObject("{\"biz\":\"hk4e_cn\",\"region\":\"cn_gf01\",\"uid\":\"100000001\"}");}
 static final class Fake implements HubApi.Transport {
   Deque<JSONObject> responses=new ArrayDeque<>();
   List<String> urls=new ArrayList<>(),bodies=new ArrayList<>();
   List<Map<String,String>> headers=new ArrayList<>();
   public JSONObject send(String u,String b,Map<String,String> h)throws Exception {
     urls.add(u);bodies.add(b);headers.add(new LinkedHashMap<>(h));
     if(responses.isEmpty())throw new AssertionError("Unexpected request: "+u);
     return responses.remove();
   }
   Fake add(String data)throws Exception{responses.add(ok(data));return this;}
 }
 public static void main(String[] args)throws Exception{
   check(HubApi.GAMES.length==6,"six supported CN games");
   Set<String> acts=new HashSet<>();for(HubApi.Game g:HubApi.GAMES){check(acts.add(g.act),"unique activity ids");check(HubApi.apiUrl(g.api),"catalog uses approved API hosts");}
   check(HubApi.game("hk4e_global")==null,"foreign game scope is not silently treated as CN");
   for(String url:new String[]{"http://api-takumi.mihoyo.com","https://mihoyo.com.evil.test/",
     "https://evil.test/mihoyo.com","https://user:password@api-takumi.mihoyo.com/",
     "https://api-takumi.mihoyo.com:8443/","javascript:alert(1)","file:///sdcard/private","https://127.0.0.1/"}){
     check(!HubApi.officialUrl(url),"reject non-official or unsafe URL");
   }
   check(HubApi.officialUrl(HubApi.CONTENT)&&!HubApi.apiUrl("https://www.mihoyo.com/"),"web and authenticated API policies differ");
   check(HubApi.ds(1700000000L,"abcdef").equals("EXPECTED_DS"),"known upstream web DS fixture");
   Map<String,String> c=HubApi.parseCookie("account_id_v2=123; cookie_token_v2=test-only-token; path=/; advertising=x; stoken=v2_test=a");
   check(c.size()==3&&!c.containsKey("advertising"),"only declared login cookies retained");
   check(c.get("stoken").equals("v2_test=a"),"token containing equals is preserved");
   check(HubApi.accountId(c).equals("123"),"canonical account identity");
   reject(()->HubApi.parseCookie("account_id=1\r\nX-Header: leak"),"header injection");
   reject(()->HubApi.parseCookie("account_id=1; account_id=2"),"conflicting repeated identities");
   reject(()->HubApi.accountId(HubApi.parseCookie("account_id=1; ltuid_v2=2; cookie_token=a")),"mixed-account cookie");
   reject(()->HubApi.accountId(HubApi.parseCookie("account_id=1")),"missing credential");
   reject(()->HubApi.accountId(HubApi.parseCookie("account_id=not-a-number; cookie_token=a")),"invalid identity");
   for(int code:new int[]{-100,10001,1034,1028,-500004,429,500})reject(()->HubApi.data(new JSONObject().put("retcode",code)),"API error is not success");
   reject(()->HubApi.data(new JSONObject("{}")),"missing return code");
   reject(()->HubApi.data(new JSONObject("{\"retcode\":0}")),"missing data");
   Fake f=new Fake().add("{\"list\":[{\"game_biz\":\"hk4e_cn\",\"game_uid\":\"1\",\"region\":\"cn_gf01\",\"nickname\":\"A\"},{\"game_biz\":\"hk4e_cn\",\"game_uid\":\"1\",\"region\":\"cn_gf01\"},{\"game_biz\":\"hk4e_cn\",\"game_uid\":\"1\",\"region\":\"cn_qd01\"},{\"game_biz\":\"unknown\",\"game_uid\":\"1\",\"region\":\"x\"}]}");
   JSONArray roles=new HubApi(f,ms->{}).roles("account_id=1; cookie_token=fake");
   check(roles.length()==2,"deduplicate by biz+region+uid, not uid alone");
   check(!roles.toString().contains("cookie_token"),"public roles contain no credential");
   f=new Fake().add("{\"is_sign\":true,\"total_sign_day\":1}").add("{\"awards\":[{\"name\":\"原石\",\"cnt\":20}]}");
   JSONObject result=new HubApi(f,ms->{}).sign("cookie_token=test",role());
   check(result.getString("status").equals("今日已签")&&f.bodies.stream().allMatch(b->b==null),"already signed never posts again");
   check(result.getString("reward").equals("原石 × 20"),"correct cumulative-day reward");
   f=new Fake().add("{\"is_sign\":true,\"total_sign_day\":1}").add("{\"awards\":\"malformed\"}");
   result=new HubApi(f,ms->{}).sign("cookie_token=test",role());
   check(result.getBoolean("ok")&&result.getString("reward").isEmpty(),"malformed optional rewards cannot undo confirmed sign");
   f=new Fake().add("{\"is_sign\":false}").add("{\"success\":0}").add("{\"is_sign\":true,\"total_sign_day\":2}").add("{\"awards\":[]}");
   result=new HubApi(f,ms->{}).sign("cookie_token=test",role());
   check(result.getBoolean("ok")&&f.urls.size()==4,"successful POST requires status recheck");
   JSONObject payload=new JSONObject(f.bodies.get(1));
   check(payload.getString("uid").equals("100000001")&&payload.getString("act_id").equals("e202311201442471"),"exact role/activity signed");
   check(f.headers.get(1).get("x-rpc-signgame").equals("hk4e"),"Genshin signgame header");
   check(f.headers.get(1).get("DS").split(",")[1].length()==6,"six-character random nonce");
   f=new Fake().add("{\"is_sign\":false}").add("{\"success\":1}");
   final Fake risk=f;reject(()->new HubApi(risk,ms->{}).sign("test",role()),"captcha result is not signed");
   check(f.urls.size()==2,"risk verification stops further requests");
   f=new Fake().add("{\"is_sign\":false}").add("{\"success\":0}").add("{\"is_sign\":false}");
   final Fake pending=f;reject(()->new HubApi(pending,ms->{}).sign("test",role()),"unconfirmed POST is not success");
   f=new Fake().add("{\"is_sign\":false,\"first_bind\":true}");
   final Fake first=f;reject(()->new HubApi(first,ms->{}).sign("test",role()),"first-bind requires official page");
   check(f.urls.size()==1,"no POST before first binding");
   f=new Fake();f.responses.add(new JSONObject("{\"retcode\":-100}"));
   final Fake expired=f;reject(()->new HubApi(expired,ms->{}).sign("test",role()),"expired credential never posts");
   f=new Fake();final Fake noToken=f;reject(()->new HubApi(noToken,ms->{}).community("account_id=1; cookie_token=t"),"community requires independent stoken");
   check(f.urls.isEmpty(),"missing community credential is local error");
   f=new Fake();f.responses.add(new JSONObject("{\"retcode\":1008}"));f.add("{\"is_signed\":true}");
   result=new HubApi(f,ms->{}).community("account_id=1; cookie_token=t; stoken=s; mid=m");
   check(result.getBoolean("ok")&&f.urls.size()==2,"community already-signed is rechecked");
   check(!f.headers.get(0).get("Cookie").contains("cookie_token"),"community post sends scoped stoken only");
   f=new Fake().add("{\"free_time\":{\"free_time\":\"100\",\"send_freetime\":\"15\"}}");
   result=new HubApi(f,ms->{}).cloud("test-only-combo");
   check(result.getString("status").contains("15")&&!f.headers.get(0).containsKey("Cookie"),"cloud uses only separate combo header");
   f=new Fake().add("{\"free_time\":{\"free_time\":600,\"send_freetime\":0}}");
   result=new HubApi(f,ms->{}).cloud("test-only-combo");
   check(!result.getString("status").contains("已签"),"no-gain wallet is not claimed as proved already-signed");
   f=new Fake();final Fake noCloud=f;reject(()->new HubApi(noCloud,ms->{}).cloud("x\r\ny"),"combo header injection rejected");
   f=new Fake().add("{\"content\":{\"posts\":[{\"title\":\"<b>标题</b>\",\"link\":\"https://www.miyoushe.com/ys/article/1\"},{\"title\":\"evil\",\"link\":\"javascript:alert(1)\"}],\"banners\":[{\"image\":{\"url\":\"https://launcher-webstatic.mihoyo.com/x.jpg\",\"link\":\"https://www.miyoushe.com/ys/\"}}]}}");
   JSONObject news=new HubApi(f,ms->{}).content();
   check(news.getJSONArray("posts").length()==1&&news.getJSONArray("posts").getJSONObject(0).getString("title").equals("标题"),"content text and links normalized");
   check(!f.headers.get(0).containsKey("Cookie")&&!f.headers.get(0).containsKey("DS"),"public content requests never get account headers");
   f=new Fake().add("{\"game_info_list\":[{\"game\":{\"id\":\"other\",\"biz\":\"hk4e_cn\"},\"backgrounds\":[{\"background\":{\"url\":\"https://www.mihoyo.com/wrong.png\"}}]},{\"game\":{\"id\":\"1Z8W5NHUQb\",\"biz\":\"hk4e_cn\"},\"backgrounds\":[{\"type\":\"BACKGROUND_TYPE_VIDEO\",\"background\":{\"url\":\"https://www.mihoyo.com/cover.webp\"}},{\"background\":{\"url\":\"https://evil.test/unsafe.png\"}},{\"background\":{\"url\":\"https://launcher-webstatic.mihoyo.com/still.webp\"}}]}]}");
   String wallpaper=new HubApi(f,ms->{}).wallpaper();
   check(wallpaper.equals("https://launcher-webstatic.mihoyo.com/still.webp"),"wallpaper selects target game official static image");
   check(!f.headers.get(0).containsKey("Cookie")&&!f.headers.get(0).containsKey("DS"),"wallpaper never sends credentials");
   f=new Fake().add("{\"game_info_list\":[{\"game\":{\"id\":\"1Z8W5NHUQb\",\"biz\":\"hk4e_cn\"},\"backgrounds\":[{\"type\":\"BACKGROUND_TYPE_VIDEO\",\"background\":{\"url\":\"https://www.mihoyo.com/cover.webp\"},\"video\":{\"url\":\"https://www.mihoyo.com/clip.webm\"}}]}]}");
   check(new HubApi(f,ms->{}).wallpaper().endsWith("cover.webp"),"video uses only still cover");
   f=new Fake().add("{\"game_info_list\":[]}");
   check(new HubApi(f,ms->{}).wallpaper().isEmpty(),"missing wallpaper has a native fallback");
   f=new Fake().add("{\"list\":[{\"list\":[{\"ann_id\":9,\"title\":\"活动\",\"type_label\":\"活动公告\",\"start_time\":\"2026-11-01\",\"end_time\":\"2026-12-01\"}]}]}");
   JSONArray ann=new HubApi(f,ms->{}).announcements();
   check(ann.length()==1&&ann.getJSONObject(0).getString("group").equals("活动公告"),"announcement groups retained");
   f=new Fake().add("{\"list\":[{\"ann_id\":9,\"content\":\"<table><tr><td>正文</td></tr></table>&lt;t class=\\\"t_gl\\\"&gt;时间&lt;/t&gt;\"}]}");
   String html=new HubApi(f,ms->{}).announcement(9);
   check(html.contains("<table>")&&html.endsWith("时间"),"time tag normalization preserves table markup");
   reject(()->HubApi.read(new ByteArrayInputStream(new byte[20]),10),"response bound enforced");
   check(HubApi.read(new ByteArrayInputStream(new byte[10]),10).length==10,"exact response limit accepted");
   JSONObject report=new JSONObject().put("assertions",checks);
   if(args.length>0){
     HubApi live=new HubApi();JSONObject liveContent=live.content();JSONArray liveAnn=live.announcements();
     String liveWallpaper=live.wallpaper();check(HubApi.officialUrl(liveWallpaper),"official launcher wallpaper discovered");
     check(liveContent.getJSONArray("posts").length()>0&&liveAnn.length()>0,"public production endpoints return content");
     String body=live.announcement(liveAnn.getJSONObject(0).getInt("id"));check(body.length()>0,"real announcement body");
     report.put("live_public_content",liveContent).put("live_announcements",liveAnn).put("live_wallpaper",liveWallpaper)
       .put("live_announcement_body_characters",body.length()).put("live_read_only",true).put("assertions",checks);
   }
   System.out.println(report.toString());
 }
}
'''
fixed = "1700000000,abcdef," + hashlib.md5(
    b"salt=G1ktdwFL4IyGkHuuWSmz0wUe9Db9scyK&t=1700000000&r=abcdef").hexdigest()
with tempfile.TemporaryDirectory(prefix="hub-tests-") as directory:
    folder = Path(directory)
    harness = folder / "HubApiTest.java"
    harness.write_text(source.replace("EXPECTED_DS", fixed), encoding="utf-8")
    subprocess.run([str(JAVA/"javac.exe"), "-encoding", "UTF-8", "-cp", str(JAR), "-d", str(folder),
                    str(ROOT/"app/src/main/java/Columbina/Hyposelenia/HubApi.java"),
                    str(ROOT/"app/src/main/java/Columbina/Hyposelenia/HubAuthApi.java"), str(harness)], check=True)
    output = subprocess.check_output([str(JAVA/"java.exe"), "-Dfile.encoding=UTF-8", "-cp", f"{folder};{JAR}",
                                      "Columbina.Hyposelenia.HubApiTest", *(["live"] if args.live else [])],
                                     encoding="utf-8")
    report = json.loads(output)
paths = list((ROOT/"app/src/main/java/Columbina/Hyposelenia").glob("Hub*.java"))
paths += [ROOT/"app/src/main/java/Columbina/Hyposelenia/MainActivity.java", ROOT/"app/src/main/AndroidManifest.xml"]
paths += list((ROOT/"app/src/main/java/Columbina/Hyposelenia").glob("Launcher*.java"))
report["source_sha256"] = {p.relative_to(ROOT).as_posix():hashlib.sha256(p.read_bytes()).hexdigest() for p in paths}
report["authenticated_device_tested"] = False
(ROOT/".build/verification/hub-tests.json").write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding="utf-8")
print(f'PASS: {report["assertions"]} account/content assertions; live public read={args.live}')
