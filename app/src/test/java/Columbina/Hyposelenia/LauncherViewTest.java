package Columbina.Hyposelenia;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.Switch;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.AfterClass;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowDialog;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

/** Real Android widgets, native Skia rendering, synthetic accounts; no account/network side effects. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,qualifiers="w392dp-h852dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class LauncherViewTest {
    private Activity activity;
    private LauncherView ui;
    private final List<JSONObject> calls=new ArrayList<>();
    private static int checks;
    private static final File REPORTS=new File("../.build/verification");
    private int width=392,height=852;
    private void check(boolean condition,String why){checks++;assertTrue(why,condition);}
    @Test public void brandingUsesRequestedIdentityAndOriginalIcon()throws Exception{
        check("Columbina.Hyposelenia".equals(BuildConfig.APPLICATION_ID),"exact requested application ID");
        check("1.7.0".equals(BuildConfig.VERSION_NAME),"renamed release version");
        android.content.Context context=RuntimeEnvironment.getApplication();
        check("Columbina".equals(context.getString(R.string.app_name)),"application label");
        Bitmap icon=BitmapFactory.decodeResource(context.getResources(),R.drawable.ic_columbina);
        check(icon!=null&&icon.getWidth()==1440&&icon.getHeight()==1440,"original square image is available");
        check(context.getApplicationInfo().icon==R.drawable.ic_columbina,"manifest selects provided icon");
        icon.recycle();
    }
    private void start(int w,int h)throws Exception{
        width=w;height=h;RuntimeEnvironment.setQualifiers("w"+w+"dp-h"+h+"dp-mdpi");
        activity=Robolectric.buildActivity(Activity.class).setup().get();activity.setTheme(R.style.LauncherTheme);
        activity.getSharedPreferences("native-launcher",0).edit().clear().commit();
        Bitmap background=BitmapFactory.decodeFile(new File(REPORTS,"launcher-wallpaper.webp").getPath());
        Bitmap banner=BitmapFactory.decodeFile(new File(REPORTS,"launcher-banner.image").getPath());
        ui=new LauncherView(activity,(action,p)->{
            try{calls.add(new JSONObject().put("action",action).put("data",p));}catch(Exception e){throw new AssertionError(e);}
        },(image,url)->{
            // Screenshots may use only already-downloaded anonymous official art. No test network.
            image.setTag("image:"+url);
            if(image.getScaleType()==ImageView.ScaleType.CENTER_CROP){
                boolean full=image.getLayoutParams()!=null&&image.getLayoutParams().height==ViewGroup.LayoutParams.MATCH_PARENT;
                if(full&&background!=null)image.setImageBitmap(background);
                else if(banner!=null)image.setImageBitmap(banner);
            }
        });
        activity.setContentView(ui);ui.receive("state",state(false));layout();
    }
    private void layout(){
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350));
        ui.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));
        ui.layout(0,0,width,height);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
    private View find(String tag){View v=ui.findViewWithTag(tag);assertNotNull("Missing "+tag,v);return v;}
    private void click(String tag){find(tag).performClick();layout();}
    private JSONObject last(){return calls.get(calls.size()-1);}
    private void screenshot(String name)throws Exception{
        layout();Bitmap bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);ui.draw(new Canvas(bitmap));
        REPORTS.mkdirs();try(FileOutputStream out=new FileOutputStream(new File(REPORTS,name))){bitmap.compress(Bitmap.CompressFormat.PNG,100,out);}
        check(bitmap.getPixel(width/2,height/2)!=0,"native screenshot has pixels");bitmap.recycle();
    }
    private JSONObject state(boolean account)throws Exception{
        JSONObject content=new JSONObject().put("banners",new JSONArray()
                .put(new JSONObject().put("url","https://launcher-webstatic.mihoyo.com/banner.webp").put("link","https://www.miyoushe.com/ys/article/1"))
                .put(new JSONObject().put("url","https://launcher-webstatic.mihoyo.com/banner2.webp").put("link","https://www.miyoushe.com/ys/article/2")))
                .put("posts",new JSONArray().put(new JSONObject().put("id","post1").put("title","旅途的新篇章")
                    .put("type","POST_TYPE_INFO").put("date","11-21").put("link","https://www.miyoushe.com/ys/article/1"))
                    .put(new JSONObject().put("id","post2").put("title","活动测试").put("type","POST_TYPE_ACTIVITY").put("link","https://www.miyoushe.com/ys/article/2")));
        JSONObject s=new JSONObject().put("accounts",new JSONArray()).put("content",content).put("selected","")
                .put("wallpaper","https://launcher-webstatic.mihoyo.com/wallpaper.webp").put("busy",false).put("refreshing",false)
                .put("announcements",new JSONArray().put(new JSONObject().put("id",99).put("title","测试游戏公告").put("group","游戏公告")));
        if(account){
            JSONObject a=new JSONObject().put("id","10000001").put("name","测试旅行者")
                .put("roles",new JSONArray().put(new JSONObject().put("key","hk4e:test:1001").put("biz","hk4e_cn")
                    .put("game","原神").put("nickname","测试旅行者").put("uid","100000001").put("server","天空岛").put("level",60).put("status","今日已签").put("checked",System.currentTimeMillis())))
                .put("results",new JSONArray().put(new JSONObject().put("game","原神").put("ok",true).put("status","签到成功").put("reward","原石 × 20").put("time",System.currentTimeMillis())))
                .put("disabled",new JSONArray()).put("hasCloud",false).put("hasCommunity",false);
            s.put("accounts",new JSONArray().put(a).put(new JSONObject(a.toString()).put("id","10000002").put("name","另一测试账号"))).put("selected","10000001");
        }
        return s;
    }
    private int webViews(View view){
        int n=view instanceof WebView?1:0;
        if(view instanceof ViewGroup){ViewGroup g=(ViewGroup)view;for(int i=0;i<g.getChildCount();i++)n+=webViews(g.getChildAt(i));}
        return n;
    }
    private int tagged(View view,String prefix){
        int n=view.getTag() instanceof String&&((String)view.getTag()).startsWith(prefix)?1:0;
        if(view instanceof ViewGroup){ViewGroup g=(ViewGroup)view;for(int i=0;i<g.getChildCount();i++)n+=tagged(g.getChildAt(i),prefix);}return n;
    }
    private void bounds(View view){
        if(view.getVisibility()!=View.VISIBLE||view.getWidth()==0)return;
        int[] xy=new int[2];view.getLocationOnScreen(xy);
        if(view instanceof TextView&&view.getParent() instanceof ViewGroup){
            check(view.getWidth()<=width,"text width bounded");
            check(((TextView)view).getText().length()==0||view.getHeight()>0,"text has measurable height");
        }
        if(view instanceof ViewGroup){ViewGroup g=(ViewGroup)view;for(int i=0;i<g.getChildCount();i++)bounds(g.getChildAt(i));}
    }
    @Test public void phoneHomeIsNativeAndLaunchIsPrimary()throws Exception{
        start(392,852);check(webViews(ui)==0,"homepage contains no WebView");
        check(find("launch").getHeight()>=60,"large native launch control");
        check(find("navigation:bottom")!=null,"phone bottom navigation");
        check(find("launch").getBottom()>0,"launch laid out");
        click("launch");check(last().getString("action").equals("launch"),"launch dispatched");
        screenshot("launcher-home-392.png");bounds(ui);
    }
    @Test public void smallPhoneAndTabletLayouts()throws Exception{
        start(320,640);bounds(ui);
        int[] launchAt=new int[2];find("launch").getLocationOnScreen(launchAt);
        int[] navAt=new int[2];find("navigation:bottom").getLocationOnScreen(navAt);
        check(launchAt[1]+find("launch").getHeight()<=navAt[1],"small phone launch stays above navigation without scrolling");
        screenshot("launcher-home-320.png");
        ui.dispose();activity.finish();start(1100,700);
        check(find("navigation:rail")!=null,"desktop rail at wide width");
        check(webViews(ui)==0,"wide view contains no browser");bounds(ui);screenshot("launcher-home-1100.png");
        ui.dispose();activity.finish();start(768,1024);check(find("navigation:rail")!=null,"tablet rail");
        screenshot("launcher-home-768.png");
    }
    @Test public void shortLandscapeAndLargeFontStayUsable()throws Exception{
        start(800,420);bounds(ui);
        int[] last=new int[2];find("nav:settings").getLocationOnScreen(last);
        check(last[1]+find("nav:settings").getHeight()<=height,"short landscape navigation fits");
        screenshot("launcher-home-landscape-800.png");
        ui.dispose();activity.finish();start(392,852);
        activity.getResources().getConfiguration().fontScale=1.3f;
        activity.getResources().getDisplayMetrics().scaledDensity=1.3f;
        ui.dispose();ui=new LauncherView(activity,(a,p)->{},(image,url)->{});activity.setContentView(ui);ui.receive("state",state(true));layout();
        click("nav:accounts");bounds(ui);check(webViews(ui)==0,"large text still native");screenshot("launcher-large-text-392.png");
    }
    @Test public void accountAcquisitionUsesExplicitOwnerActions()throws Exception{
        start(392,852);click("home:sign");
        Dialog dialog=ShadowDialog.getLatestDialog();check(dialog!=null&&dialog.isShowing(),"account chooser shown");
        View qr=dialog.findViewById(android.R.id.content).findViewWithTag("add:qr");check(qr!=null,"QR choice visible");
        qr.performClick();check(last().getString("action").equals("communityLogin"),"QR routed to credential UI");
        check(!dialog.isShowing(),"chooser closed before credentials");
        click("home:sign");dialog=ShadowDialog.getLatestDialog();dialog.findViewById(android.R.id.content).findViewWithTag("add:web").performClick();
        check(last().getString("action").equals("login"),"legacy official login preserved");
    }
    @Test public void authenticatedProjectsRemainAccountBound()throws Exception{
        start(392,852);ui.receive("state",state(true));click("nav:accounts");
        check(webViews(ui)==0,"account view native");
        click("credential:community");check(last().getString("action").equals("communityLogin")&&last().getJSONObject("data").getString("id").equals("10000001"),"community bound to selected account");
        click("credential:cloud");check(last().getString("action").equals("cloudLogin")&&last().getJSONObject("data").getString("id").equals("10000001"),"cloud bound to selected account");
        click("accounts:sign");check(last().getString("action").equals("sign"),"current check-in");
        ((Switch)find("option:community")).setChecked(true);check(last().getJSONObject("data").getBoolean("enabled"),"community opt in explicit");
        ((Switch)find("role:hk4e:test:1001")).setChecked(false);check(!last().getJSONObject("data").getBoolean("enabled"),"role disable explicit");
        click("calendar:hk4e:test:1001");check(last().getJSONObject("data").getString("key").equals("hk4e:test:1001"),"calendar correct role");
        click("official:hk4e:test:1001");check(last().getString("action").equals("open"),"official verification fallback preserved");
        click("accounts:all");check(last().getString("action").equals("signAll"),"all-account confirmation delegated");
        screenshot("launcher-accounts-fixture-392.png");
    }
    @Test public void busyStateDisablesDuplicateAndIdentityChangingWork()throws Exception{
        start(392,852);ui.receive("state",state(true).put("busy",true).put("progress","正在签到…"));click("nav:accounts");
        for(String tag:new String[]{"accounts:sign","accounts:switch","accounts:roles","accounts:all","accounts:remove",
                "credential:cloud","credential:community","credential:manual","option:cloud","option:community","role:hk4e:test:1001"})
            check(!find(tag).isEnabled(),"busy disables "+tag);
        ui.receive("state",state(true));check(find("accounts:sign").isEnabled(),"unlocks when complete");
    }
    @Test public void switchAndRemoveKeepExactIds()throws Exception{
        start(392,852);ui.receive("state",state(true));click("nav:accounts");click("accounts:switch");
        ShadowDialog.getLatestDialog().findViewById(android.R.id.content).findViewWithTag("select:10000002").performClick();
        check(last().getString("action").equals("select")&&last().getJSONObject("data").getString("id").equals("10000002"),"exact account selected");
        ui.receive("state",state(true).put("selected","10000002"));click("accounts:remove");
        check(last().getJSONObject("data").getString("id").equals("10000002"),"remove bound to second account");
    }
    @Test public void newsSearchFiltersAndAnnouncementsAreNative()throws Exception{
        start(392,852);click("nav:news");check(webViews(ui)==0,"news list native");check(tagged(ui,"news:item:")==3,"all public content");
        click("filter:activity");check(tagged(ui,"news:item:")==1,"activity filter");
        click("filter:ann");check(tagged(ui,"news:item:")==1,"announcement filter");
        click("news:item:99");check(last().getString("action").equals("announcement")&&last().getJSONObject("data").getInt("id")==99,"announcement routed");
        ((EditText)find("news:search")).setText("没有这条内容");check(tagged(ui,"news:item:")==0,"native query filters");
        ((EditText)find("news:search")).setText("");check(tagged(ui,"news:item:")==1,"clearing search restores results");
        click("filter:all");screenshot("launcher-news-392.png");
    }
    @Test public void rotationRestoresPageSearchAndFilter()throws Exception{
        start(392,852);click("nav:news");click("filter:activity");((EditText)find("news:search")).setText("活动");
        Bundle saved=new Bundle();ui.save(saved);ui.dispose();
        ui=new LauncherView(activity,(a,p)->{},(image,url)->{});activity.setContentView(ui);
        ui.restore(saved);ui.receive("state",state(false));layout();
        check(find("page:news")!=null,"page restored");check(((EditText)find("news:search")).getText().toString().equals("活动"),"query restored");
        check(tagged(ui,"news:item:")==1,"category restored");
    }
    @Test public void motionAndWallpaperSettingsPersistAndStopAnimations()throws Exception{
        start(392,852);click("nav:settings");
        ((Switch)find("setting:reduceMotion")).setChecked(true);
        check(activity.getSharedPreferences("native-launcher",0).getBoolean("reduceMotion",false),"reduced motion persisted");
        click("nav:home");check(find("launch").getStateListAnimator()==null,"press animation disabled");
        int before=calls.size();ui.setActive(false);Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(8));
        check(calls.size()==before,"background has no action side effects");
        ui.setActive(true);click("nav:settings");((Switch)find("setting:wallpaper")).setChecked(false);
        check(!activity.getSharedPreferences("native-launcher",0).getBoolean("wallpaper",true),"wallpaper choice persists");
        screenshot("launcher-settings-392.png");click("nav:home");screenshot("launcher-home-fallback-392.png");
    }
    @Test public void realAnimationsAndCarouselPreserveMainControls()throws Exception{
        start(392,852);View launch=find("launch"),feature=find("home:feature");
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(7));layout();
        check(find("launch")==launch,"carousel does not rebuild launch controls");
        check(find("home:feature")!=feature,"carousel replaces only featured content");
        check(find("launch").getStateListAnimator()!=null,"native press animator attached");
        find("nav:accounts").performClick();
        View host=(View)find("page:accounts").getParent().getParent();
        check(host.getAlpha()<1&&host.getTranslationY()>0,"page fade and translation start");
        ui.setActive(false);check(host.getAlpha()==1&&host.getTranslationY()==0,"pause settles interrupted transition");
        ui.setActive(true);layout();
        View page=find("page:accounts");Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(8));
        check(find("page:accounts")==page,"carousel stopped outside home");
    }
    @Test public void rewardCalendarAndBackNavigation()throws Exception{
        start(392,852);click("nav:accounts");
        ui.receive("calendar",new JSONObject().put("title","测试奖励日历").put("days",2).put("signed",true)
                .put("awards",new JSONArray().put(new JSONObject().put("name","原石").put("cnt",20))
                    .put(new JSONObject().put("name","摩拉").put("cnt",5000))
                    .put(new JSONObject().put("name","冒险家的经验").put("cnt",3))));
        Dialog dialog=ShadowDialog.getLatestDialog();check(dialog.isShowing(),"calendar modal shown");
        check(tagged(dialog.findViewById(android.R.id.content),"award:")==3,"native calendar awards");
        check(webViews(dialog.findViewById(android.R.id.content))==0,"calendar not HTML");
        ui.back();check(!dialog.isShowing(),"back closes sheet");ui.back();layout();check(find("page:home")!=null,"back returns home");
    }
    @Test public void emptyOfflineAndUntrustedTextRemainReadable()throws Exception{
        start(320,640);JSONObject s=state(true);s.getJSONArray("accounts").getJSONObject(0).put("name","<script>alert('not executable')</script>");
        s.put("feedError","网络暂不可用").put("content",new JSONObject()).put("announcements",new JSONArray()).put("wallpaper","");
        ui.receive("state",s);click("nav:accounts");check(webViews(ui)==0,"untrusted account text never executed");bounds(ui);
        click("nav:news");check(tagged(ui,"news:item:")==0,"offline empty list honest");bounds(ui);
    }
    @Test public void imageBoundsAndOfficialUrlPolicy()throws Exception{
        check(!HubApi.officialUrl("https://mihoyo.com.evil.test/a.png"),"untrusted host rejected");
        check(!HubApi.officialUrl("http://www.mihoyo.com/a.png"),"cleartext rejected");
        check(LauncherImages.decode(new byte[]{0,1,2,3})==null,"invalid image uses placeholder");
        check(LauncherView.officialSign("bh3_cn").contains("/bh3/"),"old game fallback preserved");
        check(LauncherView.officialSign("nap_cn").contains("/zzz/"),"ZZZ official route");
        check(LauncherView.matches(new JSONObject().put("title","标题").put("group","千星奇域"),true,"ugc","标题"),"UGC grouping");
    }
    @After public void cleanup(){if(ui!=null)ui.dispose();if(activity!=null)activity.finish();}
    @AfterClass public static void report()throws Exception{
        REPORTS.mkdirs();Files.write(new File(REPORTS,"launcher-native-count.json").toPath(),
                new JSONObject().put("assertions",checks).put("native_android_widgets",true).put("graphics","Robolectric native Skia")
                    .put("synthetic_accounts",true).put("authenticated_device_tested",false).toString(2).getBytes(StandardCharsets.UTF_8));
    }
}
