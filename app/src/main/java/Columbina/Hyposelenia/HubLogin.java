package Columbina.Hyposelenia;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.json.JSONObject;

/** Native, user-visible credential acquisition; no remote page receives a JavaScript bridge. */
final class HubLogin {
    private final Activity activity;
    private final HubController hub;
    private final String expectedId;
    private final boolean cloud;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Dialog dialog;
    private final TextView status;
    private final Button save,refresh;
    private ImageView qrImage;
    private WebView browser;
    private LinearLayout browserHost;
    private Future<?> pending;
    private volatile boolean closed;
    private volatile int generation;
    private String candidate="";
    private boolean saving;
    private Runnable clearBack;

    HubLogin(Activity activity,HubController hub,String expectedId,boolean cloud){
        this.activity=activity;this.hub=hub;this.expectedId=expectedId;this.cloud=cloud;
        dialog=new Dialog(activity,R.style.LauncherTheme);
        LinearLayout root=new LinearLayout(activity);root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(LauncherTheme.BG);
        root.setOnApplyWindowInsetsListener((v,i)->{
            v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),
                    i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());return i;
        });
        LinearLayout top=new LinearLayout(activity);top.setGravity(Gravity.CENTER_VERTICAL);
        Button back=new Button(activity);back.setText("返回");back.setOnClickListener(v->close());
        LauncherTheme.styleButton(back,false);top.setPadding(dp(16),dp(12),dp(16),dp(12));
        TextView title=label(cloud?"获取云原神凭据":"米游社扫码 · 社区凭据",18);
        top.addView(back);top.addView(title,new LinearLayout.LayoutParams(0,-2,1));root.addView(top);
        TextView guide=label(cloud?
                "请在官方弹窗登录同一个账号；若未弹出登录框，点页面“开始游戏”。识别后直接保存，无需排队或进入游戏。官方钱包页可能领取当日免费时长。":
                "使用米游社 App 扫码并由你确认。可截图后在米游社“扫一扫”中从相册识别，或用另一设备扫码。成功后点保存，无需导出 Cookie。",13);
        guide.setPadding(dp(16),dp(10),dp(16),dp(10));root.addView(guide);
        if(!expectedId.isEmpty()){
            TextView target=label("绑定到米哈游账号 ID："+expectedId+"（不是游戏 UID）",12);
            target.setPadding(dp(16),0,dp(16),dp(8));root.addView(target);
        }
        if(cloud){
            browserHost=new LinearLayout(activity);
            root.addView(browserHost,new LinearLayout.LayoutParams(-1,0,1));
        }else{
            ScrollView scroll=new ScrollView(activity);LinearLayout content=new LinearLayout(activity);
            content.setGravity(Gravity.CENTER);content.setOrientation(LinearLayout.VERTICAL);
            qrImage=new ImageView(activity);qrImage.setContentDescription("米游社官方登录二维码");
            qrImage.setAdjustViewBounds(true);qrImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
            content.addView(qrImage,new LinearLayout.LayoutParams(-1,dp(280)));
            TextView note=label("二维码仅用于本次社区登录；约 3 分钟失效。不要把二维码发给陌生人。",12);
            note.setPadding(dp(20),dp(12),dp(20),dp(12));content.addView(note);
            scroll.addView(content);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        }
        status=label(cloud?"等待官方网页登录…":"正在获取官方二维码…",14);
        status.setPadding(dp(16),dp(10),dp(16),dp(10));root.addView(status);
        LinearLayout actions=new LinearLayout(activity);
        refresh=new Button(activity);refresh.setText(cloud?"重新登录":"刷新二维码");
        save=new Button(activity);save.setText(cloud?"保存并启用云原神签到":"保存并启用社区签到");save.setEnabled(false);
        LauncherTheme.styleButton(refresh,false);LauncherTheme.styleButton(save,true);
        actions.setPadding(dp(16),dp(12),dp(16),dp(16));
        actions.addView(refresh,new LinearLayout.LayoutParams(0,-2,1));
        actions.addView(save,new LinearLayout.LayoutParams(0,-2,2));root.addView(actions);
        refresh.setOnClickListener(v->{if(!saving){if(cloud)startCloud();else startQr();}});
        save.setOnClickListener(v->save());
        dialog.setContentView(root);
        dialog.setOnDismissListener(d->dispose());
        dialog.setOnKeyListener((d,key,event)->{
            if(key!=android.view.KeyEvent.KEYCODE_BACK)return false;
            if(event.getAction()==android.view.KeyEvent.ACTION_UP&&!event.isCanceled())goBack();
            return true;
        });
        dialog.show();dialog.getWindow().setLayout(-1,-1);root.requestApplyInsets();
        if(Build.VERSION.SDK_INT>=33)clearBack=BackCallback.register(dialog,this::goBack);
        if(cloud){dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);startCloud();}
        else startQr();
    }
    private int dp(int n){return Math.round(n*activity.getResources().getDisplayMetrics().density);}
    private TextView label(String text,int size){
        TextView t=new TextView(activity);t.setText(text);t.setTextSize(size);t.setTextColor(Color.rgb(233,240,235));return t;
    }
    private boolean active(int current){return !closed&&generation==current&&!activity.isDestroyed();}
    private void post(int current,Runnable task){main.post(()->{if(active(current))task.run();});}
    private int reset(){
        int current=++generation;
        if(pending!=null)pending.cancel(true);
        candidate="";saving=false;save.setEnabled(false);refresh.setEnabled(true);
        return current;
    }
    private void startQr(){
        final int current=reset();qrImage.setImageDrawable(null);
        dialog.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        status.setText("正在获取官方二维码…");
        android.content.SharedPreferences prefs=activity.getSharedPreferences("hub-login-device",Activity.MODE_PRIVATE);
        String device=prefs.getString("id","");
        if(device.isEmpty()){device=UUID.randomUUID().toString().replace("-","");prefs.edit().putString("id",device).apply();}
        final String sessionDevice=device;
        pending=worker.submit(()->{
            try{
                HubAuthApi auth=new HubAuthApi(new HubApi.HttpTransport(),sessionDevice);
                HubAuthApi.Qr qr=auth.create();if(!active(current))return;
                BitMatrix matrix=new QRCodeWriter().encode(qr.url,BarcodeFormat.QR_CODE,640,640,
                        Collections.singletonMap(EncodeHintType.MARGIN,4));
                int[] pixels=new int[640*640];
                for(int y=0;y<640;y++)for(int x=0;x<640;x++)pixels[y*640+x]=matrix.get(x,y)?Color.BLACK:Color.WHITE;
                Bitmap bitmap=Bitmap.createBitmap(pixels,640,640,Bitmap.Config.ARGB_8888);
                post(current,()->{qrImage.setImageBitmap(bitmap);status.setText("请用米游社 App 扫码，并在手机端确认登录");});
                long deadline=System.nanoTime()+HubAuthApi.QR_LIFETIME_MS*1000000L;
                while(active(current)&&System.nanoTime()<deadline){
                    Thread.sleep(3000);if(!active(current))return;
                    JSONObject result=auth.poll(qr);if(!active(current))return;
                    String phase=HubAuthApi.state(result);
                    if(phase.equals("scanned"))post(current,()->status.setText("已扫码，请在米游社 App 确认登录"));
                    if(!phase.equals("confirmed"))continue;
                    post(current,()->status.setText("已确认，正在获取并核对社区登录凭据…"));
                    String cookie=auth.exchange(result,expectedId);if(!active(current))return;
                    post(current,()->{
                        candidate=cookie;qrImage.setImageDrawable(null);
                        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
                        status.setText("已取得同一账号的社区凭据。点击保存后加密保存在本机，并启用社区签到。");
                        save.setEnabled(true);
                    });
                    return;
                }
                post(current,()->{qrImage.setImageDrawable(null);status.setText("二维码已过期，请刷新后重新扫码");});
            }catch(InterruptedException ignored){Thread.currentThread().interrupt();}
            catch(Exception e){post(current,()->{qrImage.setImageDrawable(null);status.setText(HubController.error(e));});}
        });
    }
    private void configureCloud(){
        WebSettings s=browser.getSettings();s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);s.setAllowContentAccess(false);s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setJavaScriptCanOpenWindowsAutomatically(false);s.setSupportMultipleWindows(false);
        s.setMediaPlaybackRequiresUserGesture(true);s.setSafeBrowsingEnabled(true);s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        // The cloud game's desktop landing page exposes browser login without starting a stream.
        s.setUserAgentString("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36");
        s.setUseWideViewPort(true);s.setLoadWithOverviewMode(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(browser,false);
    }
    private void startCloud(){
        final int current=reset();status.setText("请在官方云原神页面登录同一个账号，等待识别…");
        if(browser!=null){
            browser.stopLoading();browserHost.removeView(browser);browser.destroy();
        }
        // A fresh view per attempt prevents requests from a previous account reusing new cookies.
        browser=new WebView(activity);configureCloud();
        browserHost.addView(browser,new LinearLayout.LayoutParams(-1,-1));
        final WebView target=browser;
        browser.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){
                return !HubApi.officialUrl(r.getUrl().toString());
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){
                String url=r.getUrl().toString();
                if(active(current)&&HubAuthApi.cloudWalletRequest(url,r.getMethod())){
                    try{
                        String cookies=CookieManager.getInstance().getCookie(HubAuthApi.CLOUD_PAGE);
                        String token=HubAuthApi.cloudCandidate(url,r.getMethod(),r.getRequestHeaders(),cookies,expectedId);
                        if(!token.isEmpty())post(current,()->{
                            if(saving)return;
                            candidate=token;save.setEnabled(true);
                            status.setText("已识别与当前账号一致的云原神凭据。点击保存即可，无需手动复制。");
                        });
                    }catch(Exception e){post(current,()->{
                        if(saving)return;
                        candidate="";save.setEnabled(false);status.setText(HubController.error(e)+"；请点重新登录");
                    });}
                }
                if(allowedBrowserResource(url))return null;
                return new WebResourceResponse("text/plain","UTF-8",403,"Blocked",new LinkedHashMap<>(),
                        new ByteArrayInputStream(new byte[0]));
            }
        });
        CookieManager.getInstance().removeAllCookies(ok->{
            if(active(current)&&browser==target){
                WebStorage.getInstance().deleteAllData();
                target.loadUrl(HubAuthApi.CLOUD_PAGE);
            }
        });
    }
    private static boolean allowedBrowserResource(String url){
        if(HubApi.officialUrl(url)||url.equals("about:blank")||url.startsWith("data:"))return true;
        try{
            URI uri=new URI(url);String host=uri.getHost();
            return "https".equals(uri.getScheme())&&host!=null&&uri.getUserInfo()==null&&
                    (uri.getPort()==-1||uri.getPort()==443)&&
                    (host.equals("geetest.com")||host.endsWith(".geetest.com")||
                            host.equals("geetest.cn")||host.endsWith(".geetest.cn"));
        }catch(Exception ignored){return false;}
    }
    private void save(){
        if(saving||candidate.isEmpty())return;
        saving=true;save.setEnabled(false);refresh.setEnabled(false);status.setText("正在验证并加密保存…");
        final int current=generation;String value=candidate;
        HubController.Completion done=error->{
            if(!active(current))return;
            saving=false;
            if(error.isEmpty()){candidate="";close();}
            else{status.setText(error);save.setEnabled(true);refresh.setEnabled(true);}
        };
        if(cloud)hub.saveCloudLogin(expectedId,expectedId,value,done);
        else hub.importCommunity(value,expectedId,done);
    }
    private void goBack(){
        if(browser!=null&&browser.canGoBack()&&!saving)browser.goBack();else close();
    }
    void close(){if(!closed)dialog.dismiss();}
    private void dispose(){
        if(closed)return;closed=true;generation++;candidate="";
        if(clearBack!=null)clearBack.run();
        if(pending!=null)pending.cancel(true);worker.shutdownNow();
        if(browser!=null){
            browser.stopLoading();browser.loadUrl("about:blank");browser.destroy();browser=null;
            CookieManager.getInstance().removeAllCookies(null);WebStorage.getInstance().deleteAllData();
        }
        if(qrImage!=null)qrImage.setImageDrawable(null);
    }
    private static final class BackCallback{
        static Runnable register(Dialog dialog,Runnable action){
            android.window.OnBackInvokedDispatcher dispatcher=dialog.getOnBackInvokedDispatcher();
            android.window.OnBackInvokedCallback callback=action::run;
            dispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,callback);
            return ()->dispatcher.unregisterOnBackInvokedCallback(callback);
        }
    }
}
