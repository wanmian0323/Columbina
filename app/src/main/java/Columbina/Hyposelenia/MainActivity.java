package Columbina.Hyposelenia;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONObject;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** APK account/content hub. Game controls continue to live in the injected ImGui menu. */
public final class MainActivity extends Activity implements HubController.Listener {
    private LauncherView launcher;
    private HubController hub;
    private Dialog browserDialog;
    private WebView browser;
    private Runnable clearBackCallback;
    private HubLogin credentialLogin;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(LauncherTheme.BG);
        getWindow().setNavigationBarColor(LauncherTheme.BG);
        getWindow().getDecorView().setSystemUiVisibility(0);
        // Discard any browser session left by an interrupted previous login.
        CookieManager.getInstance().removeAllCookies(null);
        android.webkit.WebStorage.getInstance().deleteAllData();
        hub=HubController.get(this);
        launcher=new LauncherView(this,(action,params)->{
            try{dispatch(action,params);}catch(Exception ignored){hub.notice("操作未完成，请重试");}
        });
        if(state!=null)launcher.restore(state);
        setContentView(launcher);launcher.requestApplyInsets();
        if(android.os.Build.VERSION.SDK_INT>=33)
            clearBackCallback=BackCallbacks.register(getOnBackInvokedDispatcher(),this::handleBack);
        hub.attach(this);
    }
    private static void configure(WebView view,boolean scripts){
        WebSettings s=view.getSettings();s.setJavaScriptEnabled(scripts);s.setDomStorageEnabled(scripts);
        s.setAllowFileAccess(false);s.setAllowContentAccess(false);s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setJavaScriptCanOpenWindowsAutomatically(false);s.setSupportMultipleWindows(false);
        s.setMediaPlaybackRequiresUserGesture(true);s.setSafeBrowsingEnabled(true);
    }
    private static WebResourceResponse blocked(){
        return new WebResourceResponse("text/plain","UTF-8",403,"Blocked",new LinkedHashMap<>(),
                new ByteArrayInputStream(new byte[0]));
    }
    private void dispatch(String action,JSONObject p) throws Exception {
        switch(action){
            case "refresh":hub.refresh(true);break;
            case "select":hub.select(p.getString("id"));break;
            case "roles":hub.refreshRoles(p.getString("id"));break;
            case "sign":hub.sign(p.getString("id"),false);break;
            case "signAll":
                new AlertDialog.Builder(this).setTitle("为全部账号签到")
                        .setMessage("将依次为本机保存的所有账号执行已勾选的签到项目。")
                        .setNegativeButton("取消",null).setPositiveButton("开始签到",(d,w)->hub.sign("",true)).show();break;
            case "options":hub.options(p.getString("id"),p.getString("key"),p.getBoolean("enabled"));break;
            case "calendar":hub.calendar(p.getString("id"),p.getString("key"));break;
            case "announcement":hub.notice("正在加载公告正文…");hub.announcement(p.getInt("id"));break;
            case "open":openOfficial(p.getString("url"),false);break;
            case "login":openOfficial("https://user.mihoyo.com/",true);break;
            case "import":importDialog();break;
            case "cloudToken":cloudDialog(p.getString("id"));break;
            case "communityLogin":acquire(p.optString("id"),false);break;
            case "cloudLogin":acquire(p.getString("id"),true);break;
            case "remove":
                String id=p.getString("id");
                new AlertDialog.Builder(this).setTitle("移除这个账号？")
                        .setMessage("将删除本机保存的登录凭据、角色和签到记录，不会注销米哈游账号。")
                        .setNegativeButton("取消",null).setPositiveButton("移除",(d,w)->hub.remove(id)).show();break;
            case "launch":
                Intent intent=getPackageManager().getLaunchIntentForPackage("com.miHoYo.Yuanshen");
                if(intent==null)hub.notice("未找到原神国服官服，请确认已经安装");
                else startActivity(intent);break;
            case "help":
                new AlertDialog.Builder(this).setTitle("局内功能与安装说明")
                        .setMessage(getString(R.string.instructions)+"\n\n"+getString(R.string.scope_note)+"\n\n"+getString(R.string.coexistence_note))
                        .setPositiveButton("知道了",null).show();break;
            case "licenses":
                String license;
                try(java.io.InputStream in=getAssets().open("licenses/FufuLauncher.txt")){
                    license=new String(HubApi.read(in,65536),StandardCharsets.UTF_8);
                }
                try(java.io.InputStream in=getAssets().open("licenses/ZXing.txt")){
                    license+="\n\n"+new String(HubApi.read(in,65536),StandardCharsets.UTF_8);
                }
                new AlertDialog.Builder(this).setTitle("FufuLauncher / ZXing · 开源许可").setMessage(
                        "移植来源：FufuLauncher/FufuLauncher\n提交：dd761a0a4e51e5e6dcf9aadf0d81e4c154eeda30\n\n"+license)
                        .setPositiveButton("关闭",null).show();break;
            case "exit":finish();break;
            default:hub.notice("暂不支持这个操作");
        }
    }
    @Override public void event(String type,JSONObject data){
        if(isDestroyed()||launcher==null)return;
        if(type.equals("article")){showArticle(data.optString("html"));return;}
        launcher.receive(type,data);
    }
    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
    private EditText secretInput(String hint){
        EditText field=new EditText(this);field.setHint(hint);field.setTextSize(14);
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);field.setMaxLines(5);return field;
    }
    private void importDialog(){
        LinearLayout layout=new LinearLayout(this);layout.setOrientation(LinearLayout.VERTICAL);layout.setPadding(dp(22),dp(8),dp(22),0);
        TextView hint=new TextView(this);hint.setText("导入你自己的米游社 Cookie。凭据会加密保存在本机，先验证账号，再保存。");
        EditText name=new EditText(this);name.setHint("账号备注（可选）");name.setSingleLine(true);
        EditText cookie=secretInput("account_id_v2=…; cookie_token_v2=…");
        layout.addView(hint);layout.addView(name);layout.addView(cookie);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("导入已有账号").setView(layout)
                .setNegativeButton("取消",null).setPositiveButton("验证并保存",null).create();
        dialog.setOnShowListener(d->{
            dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
                String value=cookie.getText().toString();
                if(value.trim().isEmpty()){cookie.setError("请填写 Cookie");return;}
                hub.importCookie(value,name.getText().toString());cookie.setText("");dialog.dismiss();
            });
        });dialog.show();
    }
    private void cloudDialog(String id){
        EditText field=secretInput("仅填写你自己的 combo_token；留空可清除");
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("云原神凭据").setView(field)
                .setMessage("云原神需要独立登录凭据。此凭据只会发送给云原神官方钱包接口。")
                .setNegativeButton("取消",null).setPositiveButton("保存",(d,w)->hub.cloudToken(id,field.getText().toString())).create();
        dialog.setOnShowListener(d->dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE));dialog.show();
    }
    private void acquire(String id,boolean cloud){
        if(cloud&&id.isEmpty()){hub.notice("请先添加账号，再获取云原神凭据");return;}
        if(!hub.canAcquire(id))return;
        closeBrowser();
        if(credentialLogin!=null)credentialLogin.close();
        credentialLogin=new HubLogin(this,hub,id,cloud);
    }
    private void closeBrowser(){if(browserDialog!=null)browserDialog.dismiss();}
    private void createBrowser(String title,boolean scripts,boolean secret){
        closeBrowser();
        Dialog dialog=new Dialog(this,R.style.LauncherTheme);
        LinearLayout container=new LinearLayout(this);container.setOrientation(LinearLayout.VERTICAL);
        LinearLayout toolbar=new LinearLayout(this);toolbar.setGravity(android.view.Gravity.CENTER_VERTICAL);
        Button close=new Button(this);close.setText("返回");LauncherTheme.styleButton(close,false);close.setOnClickListener(v->dialog.dismiss());
        TextView heading=new TextView(this);heading.setText(title);heading.setTextSize(16);
        toolbar.setPadding(dp(12),dp(8),dp(16),dp(8));toolbar.setBackgroundColor(LauncherTheme.PANEL);
        toolbar.addView(close);toolbar.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
        WebView view=new WebView(this);configure(view,scripts);
        view.getSettings().setCacheMode(WebSettings.LOAD_NO_CACHE);
        CookieManager.getInstance().setAcceptThirdPartyCookies(view,false);
        view.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){
                return !HubApi.officialUrl(r.getUrl().toString());
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest r){
                String url=r.getUrl().toString();
                if(HubApi.officialUrl(url)||url.equals("about:blank")||url.startsWith("data:"))return null;
                String host=r.getUrl().getHost();
                if(scripts&&"https".equals(r.getUrl().getScheme())&&host!=null&&
                        (host.endsWith(".geetest.com")||host.equals("geetest.com")||
                        host.endsWith(".geetest.cn")||host.equals("geetest.cn")))return null;
                return blocked();
            }
        });
        container.addView(toolbar);container.addView(view,new LinearLayout.LayoutParams(-1,0,1));
        if(secret){
            TextView tips=new TextView(this);tips.setPadding(dp(16),dp(8),dp(16),dp(8));
            tips.setText("在官方页面完成登录，再点下方保存。密码不会交给助手。");
            Button save=new Button(this);save.setText("已登录，保存账号");
            save.setOnClickListener(v->{
                try {
                    Map<String,String> merged=new LinkedHashMap<>();
                    CookieManager manager=CookieManager.getInstance();
                    for(String domain:new String[]{"https://user.mihoyo.com","https://api-takumi.mihoyo.com","https://www.miyoushe.com"}){
                        String c=manager.getCookie(domain);
                        if(c!=null)for(Map.Entry<String,String> item:HubApi.parseCookie(c).entrySet()){
                            if(merged.containsKey(item.getKey())&&!merged.get(item.getKey()).equals(item.getValue()))
                                throw new java.io.IOException("登录 Cookie 冲突");
                            merged.put(item.getKey(),item.getValue());
                        }
                    }
                    HubApi.accountId(merged);hub.importCookie(HubApi.cookie(merged),"");dialog.dismiss();
                }catch(Exception e){new AlertDialog.Builder(this).setMessage(
                        "尚未读取到完整登录凭据。请确认已经登录；如果官方页面限制了登录，也可以返回使用“导入 Cookie”。")
                        .setPositiveButton("继续登录",null).show();}
            });
            container.addView(tips);container.addView(save);
        }
        dialog.setContentView(container);
        final Runnable[] clearDialogBack={null};
        dialog.setOnKeyListener((d,key,event)->{
            if(key!=android.view.KeyEvent.KEYCODE_BACK)return false;
            if(event.getAction()==android.view.KeyEvent.ACTION_UP&&!event.isCanceled())
                browserBack(view,dialog);
            return true;
        });
        container.setOnApplyWindowInsetsListener((v,i)->{v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),
                i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());return i;});
        dialog.setOnDismissListener(d->{
            if(clearDialogBack[0]!=null)clearDialogBack[0].run();
            view.stopLoading();view.loadUrl("about:blank");view.destroy();
            CookieManager.getInstance().removeAllCookies(null);
            android.webkit.WebStorage.getInstance().deleteAllData();
            if(browserDialog==dialog){browser=null;browserDialog=null;}
        });
        browserDialog=dialog;browser=view;dialog.show();container.requestApplyInsets();
        if(android.os.Build.VERSION.SDK_INT>=33)
            clearDialogBack[0]=BackCallbacks.register(dialog.getOnBackInvokedDispatcher(),()->browserBack(view,dialog));
        dialog.getWindow().setLayout(-1,-1);
        if(secret)dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }
    private void openOfficial(String url,boolean login){
        if(!HubApi.officialUrl(url)){hub.notice("只支持打开官方 HTTPS 页面");return;}
        createBrowser(login?"米哈游官方登录":"官方内容",true,login);
        WebView target=browser;
        if(login)CookieManager.getInstance().removeAllCookies(ok->{
            if(browser==target){android.webkit.WebStorage.getInstance().deleteAllData();target.loadUrl(url);}
        });
        else target.loadUrl(url);
    }
    private void showArticle(String html){
        createBrowser("游戏公告",false,false);
        String csp="default-src 'none'; img-src https: data:; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'; frame-src 'none'";
        browser.loadDataWithBaseURL("https://hk4e-ann-api.mihoyo.com/",
                "<!doctype html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'><meta http-equiv='Content-Security-Policy' content=\""+csp+"\"><style>"+
                "body{font:16px/1.8 sans-serif;padding:16px;color:#263445;word-break:break-word}img,video{max-width:100%;height:auto}table{max-width:100%}a{color:#16775f}</style></head><body>"+html+"</body></html>",
                "text/html","UTF-8",null);
    }
    private static void browserBack(WebView view,Dialog dialog){
        if(view.canGoBack())view.goBack();else dialog.dismiss();
    }
    private void handleBack(){
        if(browser!=null&&browser.canGoBack()){browser.goBack();return;}
        if(browserDialog!=null){closeBrowser();return;}
        if(launcher!=null)launcher.back();
        else finish();
    }
    @Override public void onBackPressed(){handleBack();}
    @Override protected void onSaveInstanceState(Bundle out){
        if(launcher!=null)launcher.save(out);
        super.onSaveInstanceState(out);
    }
    @Override protected void onResume(){super.onResume();if(launcher!=null)launcher.setActive(true);}
    @Override protected void onPause(){if(launcher!=null)launcher.setActive(false);super.onPause();}
    /** Kept behind the API check so Android 8-12 never loads API 33 window classes. */
    private static final class BackCallbacks {
        static Runnable register(android.window.OnBackInvokedDispatcher dispatcher,Runnable action){
            android.window.OnBackInvokedCallback callback=action::run;
            dispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,callback);
            return ()->dispatcher.unregisterOnBackInvokedCallback(callback);
        }
    }
    @Override protected void onDestroy(){
        if(clearBackCallback!=null)clearBackCallback.run();
        if(credentialLogin!=null)credentialLogin.close();
        hub.detach(this);closeBrowser();if(launcher!=null){launcher.dispose();launcher=null;}
        super.onDestroy();
    }
}
