package Columbina.Hyposelenia;

import android.animation.ValueAnimator;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Space;
import android.widget.Switch;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

import static Columbina.Hyposelenia.LauncherTheme.*;

/** The actual APK UI: Android views throughout; remote pages are opened by MainActivity only. */
final class LauncherView extends FrameLayout {
    interface Actions {void send(String action,JSONObject params);}
    interface Images {void load(ImageView view,String url);default void close(){}}
    private static final String[] TABS={"home","accounts","news","settings"};
    private static final String[] TITLES={"启动","账号","资讯","设置"};
    private static final String[] ICONS={"game","user","news","settings"};
    private final Actions actions;
    private final Images images;
    private final SharedPreferences prefs;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Map<String,Integer> scrollPositions=new HashMap<>();
    private final Map<String,LinearLayout> navItems=new HashMap<>();
    private final boolean wide;
    private JSONObject state=new JSONObject();
    private String tab="home",filter="all",query="",wallpaperUrl="";
    private FrameLayout pageHost;
    private LinearLayout chrome,body,feedRows;
    private ImageView wallpaper;
    private View scrim;
    private TextView progressText,toast;
    private LinearLayout progress;
    private Button refreshButton;
    private ScrollView scroll;
    private Dialog sheet;
    private EditText search;
    private int bannerIndex;
    private boolean active=true,disposed;
    private long lastBack;
    private final Runnable hideToast=()->{if(toast!=null)toast.animate().alpha(0).setDuration(150).start();};
    private final Runnable rotateBanner=new Runnable(){
        @Override public void run(){
            if(!active||disposed||!tab.equals("home")||!motion()||sheet!=null)return;
            if(array(content(),"banners").length()>1){
                bannerIndex++;
                View previous=pageHost.findViewWithTag("home:feature");
                if(previous!=null&&previous.getParent() instanceof ViewGroup){
                    ViewGroup parent=(ViewGroup)previous.getParent();int index=parent.indexOfChild(previous);
                    ViewGroup.LayoutParams params=previous.getLayoutParams();parent.removeView(previous);
                    View featured=feature();parent.addView(featured,index,params);
                    featured.setAlpha(0);featured.animate().alpha(1).setDuration(340).start();
                }
            }
            scheduleBanner();
        }
    };

    LauncherView(Context c,Actions actions){this(c,actions,new LauncherImages(c));}
    LauncherView(Context c,Actions actions,Images images){
        super(c);this.actions=actions;this.images=images;
        prefs=c.getSharedPreferences("native-launcher",Context.MODE_PRIVATE);
        wide=c.getResources().getConfiguration().screenWidthDp>=700;
        setBackgroundColor(BG);
        addView(new LauncherBackdrop(c),new FrameLayout.LayoutParams(-1,-1));
        wallpaper=new ImageView(c);wallpaper.setScaleType(ImageView.ScaleType.CENTER_CROP);
        wallpaper.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(wallpaper,new FrameLayout.LayoutParams(-1,-1));
        View shade=new View(c);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x9c10151e,0x2b10151e,0xb510151e,0xff10151e}));
        addView(shade,new FrameLayout.LayoutParams(-1,-1));
        if(wide){
            View leftShade=new View(c);
            leftShade.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{0xff10151e,0xff10151e,0x0010151e}));
            addView(leftShade,new FrameLayout.LayoutParams(d(650),-1));
        }
        scrim=new View(c);scrim.setBackgroundColor(0xed10151e);scrim.setAlpha(0);
        addView(scrim,new FrameLayout.LayoutParams(-1,-1));
        chrome=column();addView(chrome,new FrameLayout.LayoutParams(-1,-1));
        chrome.addView(topbar(),new LinearLayout.LayoutParams(-1,d(64)));
        body=new LinearLayout(c);body.setOrientation(LinearLayout.HORIZONTAL);
        chrome.addView(body,new LinearLayout.LayoutParams(-1,0,1));
        if(wide)body.addView(navigation(true),new LinearLayout.LayoutParams(d(82),-1));
        LinearLayout pane=column();body.addView(pane,new LinearLayout.LayoutParams(0,-1,1));
        progress=row();progress.setPadding(d(18),d(8),d(18),d(8));
        progress.setBackgroundColor(0xef263142);progress.setVisibility(GONE);
        ProgressBar spinner=new ProgressBar(c);spinner.setIndeterminateTintList(ColorStateList.valueOf(GOLD));
        progress.addView(spinner,new LinearLayout.LayoutParams(d(20),d(20)));
        progressText=label("",12,GOLD,false);pad(progressText,10,0,0,0);
        progressText.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        progress.addView(progressText,new LinearLayout.LayoutParams(0,-2,1));pane.addView(progress);
        pageHost=new FrameLayout(c);pageHost.setClipChildren(false);
        pane.addView(pageHost,new LinearLayout.LayoutParams(-1,0,1));
        if(!wide)chrome.addView(navigation(false),new LinearLayout.LayoutParams(-1,d(70)));
        toast=label("",13,TEXT,false);toast.setGravity(Gravity.CENTER);pad(toast,20,14,20,14);
        toast.setBackground(shape(c,RAISED,16,LINE));toast.setElevation(d(12));toast.setAlpha(0);
        toast.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        FrameLayout.LayoutParams tp=new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM);
        tp.setMargins(d(wide?104:22),0,d(22),d(wide?24:84));addView(toast,tp);
        setOnApplyWindowInsetsListener((v,i)->{
            chrome.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),
                    i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());
            FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)toast.getLayoutParams();
            lp.bottomMargin=d(wide?24:84)+i.getSystemWindowInsetBottom();toast.setLayoutParams(lp);
            return i;
        });
        render(false);updateNavigation();
    }
    private int d(float n){return dp(getContext(),n);}
    private void pad(View v,int l,int t,int r,int b){v.setPadding(d(l),d(t),d(r),d(b));}
    private TextView label(String s,int size,int color,boolean bold){return text(getContext(),s,size,color,bold);}
    private LinearLayout column(){LinearLayout l=new LinearLayout(getContext());l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout row(){LinearLayout l=new LinearLayout(getContext());l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private void gap(LinearLayout l,int height){l.addView(new Space(getContext()),new LinearLayout.LayoutParams(1,d(height)));}
    private void line(LinearLayout l){View v=new View(getContext());v.setBackgroundColor(LINE);l.addView(v,new LinearLayout.LayoutParams(-1,d(1)));}
    private static JSONArray array(JSONObject o,String key){JSONArray a=o.optJSONArray(key);return a==null?new JSONArray():a;}
    private JSONObject content(){JSONObject c=state.optJSONObject("content");return c==null?new JSONObject():c;}
    private boolean busy(){return state.optBoolean("busy")||!state.optString("vaultError").isEmpty();}
    private boolean motion(){return !prefs.getBoolean("reduceMotion",false)&&ValueAnimator.areAnimatorsEnabled();}
    private JSONObject account(){
        JSONArray a=array(state,"accounts");
        for(int i=0;i<a.length();i++)if(a.optJSONObject(i)!=null&&a.optJSONObject(i).optString("id").equals(state.optString("selected")))return a.optJSONObject(i);
        return a.optJSONObject(0);
    }
    private void fire(String action,Object...params){
        if(disposed)return;
        JSONObject data=new JSONObject();
        try{for(int i=0;i<params.length;i+=2)data.put((String)params[i],params[i+1]);}
        catch(Exception ignored){notice("操作参数无效");return;}
        actions.send(action,data);
    }
    private ImageView glyph(String name,int color){
        ImageView i=new ImageView(getContext());i.setImageDrawable(icon(name,color));
        i.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);return i;
    }
    private Button button(String title,String symbol,String tag,boolean primary,Runnable click){
        Button b=new Button(getContext());styleButton(b,primary);press(b,motion());
        b.setText(title);b.setTag(tag);b.setOnClickListener(v->click.run());
        if(symbol!=null){
            android.graphics.drawable.Drawable icon=icon(symbol,primary?INK:GOLD);
            icon.setBounds(0,0,d(19),d(19));b.setCompoundDrawables(icon,null,null,null);b.setCompoundDrawablePadding(d(8));
        }
        return b;
    }
    private Button iconButton(String name,String description,String tag,Runnable click){
        Button b=button("",null,tag,false,click);b.setContentDescription(description);
        b.setBackground(ripple(getContext(),0x2810151e,14,LINE));pad(b,13,13,13,13);
        android.graphics.drawable.Drawable icon=icon(name,TEXT);icon.setBounds(0,0,d(20),d(20));
        b.setCompoundDrawables(icon,null,null,null);return b;
    }
    private LinearLayout topbar(){
        LinearLayout top=row();pad(top,wide?24:20,8,wide?26:20,8);
        ImageView logo=new ImageView(getContext());logo.setImageResource(R.drawable.ic_columbina);
        logo.setScaleType(ImageView.ScaleType.CENTER_CROP);logo.setContentDescription("Columbina");
        logo.setBackground(shape(getContext(),0x3810151e,13,0x55e9c484));logo.setClipToOutline(true);
        top.addView(logo,new LinearLayout.LayoutParams(d(38),d(38)));
        LinearLayout brand=column();pad(brand,11,0,8,0);
        brand.addView(label("Columbina",16,TEXT,true));
        TextView caption=label("GAME COMPANION",8,0xffc5cbd5,false);caption.setLetterSpacing(.14f);gap(brand,4);brand.addView(caption);
        top.addView(brand,new LinearLayout.LayoutParams(0,-2,1));
        refreshButton=iconButton("refresh","刷新官方内容","refresh",()->fire("refresh"));
        top.addView(refreshButton,new LinearLayout.LayoutParams(d(46),d(46)));return top;
    }
    private LinearLayout navigation(boolean rail){
        boolean shortRail=rail&&getResources().getConfiguration().screenHeightDp<560;
        LinearLayout nav=new LinearLayout(getContext());nav.setTag(rail?"navigation:rail":"navigation:bottom");
        nav.setOrientation(rail?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
        nav.setBackgroundColor(0xe610151e);nav.setGravity(Gravity.CENTER);pad(nav,rail?10:12,rail?(shortRail?10:24):4,rail?10:12,rail?16:4);
        for(int i=0;i<TABS.length;i++){
            final String id=TABS[i];
            LinearLayout item=column();item.setGravity(Gravity.CENTER);item.setTag("nav:"+id);
            item.setContentDescription(TITLES[i]);item.setFocusable(true);item.setClickable(true);
            pad(item,4,8,4,8);
            ImageView image=glyph(ICONS[i],MUTED);item.addView(image,new LinearLayout.LayoutParams(d(22),d(22)));
            gap(item,5);TextView caption=label(TITLES[i],11,MUTED,false);caption.setGravity(Gravity.CENTER);item.addView(caption);
            item.setOnClickListener(v->navigate(id));navItems.put(id,item);
            LinearLayout.LayoutParams lp=rail?new LinearLayout.LayoutParams(-1,d(shortRail?56:66)):new LinearLayout.LayoutParams(0,-1,1);
            if(rail){lp.bottomMargin=d(shortRail?7:14);}else{lp.leftMargin=d(4);lp.rightMargin=d(4);}
            nav.addView(item,lp);
        }
        if(rail){nav.addView(new Space(getContext()),new LinearLayout.LayoutParams(1,0,1));
            TextView build=label("v"+BuildConfig.VERSION_NAME,10,MUTED,false);build.setGravity(Gravity.CENTER);nav.addView(build);}
        return nav;
    }
    private void updateNavigation(){
        for(int i=0;i<TABS.length;i++){
            LinearLayout item=navItems.get(TABS[i]);boolean selected=tab.equals(TABS[i]);item.setSelected(selected);
            item.setBackground(ripple(getContext(),selected?0x29e9c484:Color.TRANSPARENT,14,0));
            ((ImageView)item.getChildAt(0)).setImageDrawable(icon(ICONS[i],selected?GOLD:MUTED));
            ((TextView)item.getChildAt(2)).setTextColor(selected?GOLD:MUTED);
        }
    }
    private void navigate(String next){
        if(tab.equals(next))return;rememberScroll();tab=next;closeSheet();updateNavigation();render(true);scheduleBanner();
    }
    private void rememberScroll(){if(scroll!=null)scrollPositions.put(tab,scroll.getScrollY());}
    private ScrollView scroller(LinearLayout child){
        ScrollView s=new ScrollView(getContext());s.setFillViewport(true);s.setClipToPadding(false);
        s.setVerticalScrollBarEnabled(false);s.setOverScrollMode(OVER_SCROLL_IF_CONTENT_SCROLLS);
        s.addView(child,new ScrollView.LayoutParams(-1,-2));scroll=s;return s;
    }
    private void render(boolean transition){
        int old=scroll!=null&&!transition?scroll.getScrollY():scrollPositions.getOrDefault(tab,0);
        boolean typing=search!=null&&search.hasFocus()&&tab.equals("news")&&!transition;
        int caret=typing?search.getSelectionStart():-1;
        search=null;scroll=null;feedRows=null;
        pageHost.animate().cancel();pageHost.setAlpha(1);pageHost.setTranslationY(0);
        pageHost.removeAllViews();
        View page=tab.equals("home")?home():tab.equals("accounts")?accounts():tab.equals("news")?news():settings();
        pageHost.addView(page,new FrameLayout.LayoutParams(-1,-1));
        if(scroll!=null){ScrollView target=scroll;target.post(()->{if(scroll==target)target.scrollTo(0,old);});}
        if(typing&&search!=null){search.requestFocus();search.setSelection(Math.max(0,Math.min(caret,search.length())));}
        scrim.animate().cancel();
        if(motion()&&transition){
            pageHost.setAlpha(0);pageHost.setTranslationY(d(14));
            pageHost.animate().alpha(1).translationY(0).setDuration(260).setInterpolator(new DecelerateInterpolator(1.6f)).start();
            scrim.animate().alpha(tab.equals("home")?0:1).setDuration(260).start();
        }else scrim.setAlpha(tab.equals("home")?0:1);
    }
    private LinearLayout panel(){
        LinearLayout p=column();pad(p,18,18,18,18);
        p.setBackground(shape(getContext(),PANEL,22,LINE));return p;
    }
    private TextView eyebrow(String value){TextView t=label(value,10,GOLD,true);t.setLetterSpacing(.12f);return t;}
    private LinearLayout heading(String title,String sub){
        LinearLayout h=column();gap(h,4);h.addView(label(title,28,TEXT,true));gap(h,8);h.addView(label(sub,12,MUTED,false));gap(h,24);return h;
    }
    private LinearLayout pageColumn(){LinearLayout l=column();pad(l,wide?32:22,wide?24:20,wide?32:22,24);return l;}
    private void warning(LinearLayout target,String message){
        if(message.isEmpty())return;
        TextView t=label(message,12,0xffefd1a5,false);pad(t,14,12,14,12);
        t.setBackground(shape(getContext(),0xff3b332a,12,0x55e9c484));target.addView(t);gap(target,12);
    }
    private View home(){
        LinearLayout layout=pageColumn();layout.setTag("page:home");
        warning(layout,state.optString("vaultError"));
        LinearLayout scene=new LinearLayout(getContext());scene.setOrientation(wide?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        layout.addView(scene,new LinearLayout.LayoutParams(-1,-1));
        LinearLayout title=column();pad(title,wide?8:2,wide?22:12,wide?24:0,0);
        title.addView(eyebrow("GENSHIN IMPACT  /  国服官服"));gap(title,15);
        TextView game=label("原神",wide?58:52,TEXT,true);game.setShadowLayer(d(16),0,d(2),0x8010151e);title.addView(game);
        gap(title,12);title.addView(label("向着新的旅途",wide?21:17,TEXT,false));gap(title,8);
        title.addView(label("你的冒险，从这里继续。",12,0xffd0d8e2,false));
        if(wide){
            scene.addView(title,new LinearLayout.LayoutParams(0,-1,1));
            title.addView(new Space(getContext()),new LinearLayout.LayoutParams(1,0,1));gap(title,22);
            title.addView(feature(),new LinearLayout.LayoutParams(-1,-2));
        }else{
            scene.addView(title);
            scene.addView(new Space(getContext()),new LinearLayout.LayoutParams(1,0,1));
            gap(scene,28);
        }
        LinearLayout controls=column();controls.setGravity(Gravity.BOTTOM);
        scene.addView(controls,wide?new LinearLayout.LayoutParams(d(320),-1):new LinearLayout.LayoutParams(-1,-2));
        if(wide)controls.addView(new Space(getContext()),new LinearLayout.LayoutParams(1,0,1));
        JSONObject a=account();LinearLayout daily=panel();
        LinearLayout identity=row();ImageView avatar=glyph("user",GOLD);pad(avatar,10,10,10,10);
        avatar.setBackground(shape(getContext(),0x26e9c484,14,0));
        identity.addView(avatar,new LinearLayout.LayoutParams(d(44),d(44)));
        LinearLayout identityText=column();pad(identityText,12,0,8,0);
        TextView name=label(a==null?"欢迎回来，旅行者":a.optString("name","旅行者"),15,TEXT,true);
        name.setMaxLines(1);name.setEllipsize(TextUtils.TruncateAt.END);identityText.addView(name);
        gap(identityText,5);identityText.addView(label(a==null?"登录后，管理你的每日奖励":"米哈游账号 · "+masked(a.optString("id")),11,MUTED,false));
        identity.addView(identityText,new LinearLayout.LayoutParams(0,-2,1));
        ImageView more=glyph("chevron",MUTED);identity.addView(more,new LinearLayout.LayoutParams(d(18),d(18)));
        identity.setTag("home:account");identity.setContentDescription(a==null?"添加账号":"管理账号");
        identity.setBackground(ripple(getContext(),Color.TRANSPARENT,10,0));identity.setFocusable(true);
        identity.setOnClickListener(v->{if(a==null)addAccount();else navigate("accounts");});daily.addView(identity);
        gap(daily,16);line(daily);gap(daily,14);
        LinearLayout sign=row();LinearLayout count=column();count.addView(label("每日签到",13,TEXT,true));gap(count,5);
        JSONArray roles=a==null?new JSONArray():array(a,"roles");int done=0;
        for(int i=0;i<roles.length();i++){
            JSONObject role=roles.optJSONObject(i);if(role!=null&&today(role.optLong("checked"))&&
                    (role.optString("status").contains("今日已签")||role.optString("status").contains("签到成功")))done++;
        }
        count.addView(label(a==null?"游戏 · 社区 · 云原神":done+" / "+roles.length()+" 个角色今日已签",11,MUTED,false));
        sign.addView(count,new LinearLayout.LayoutParams(0,-2,1));
        Button signButton=button(a==null?"添加账号":"一键签到",null,"home:sign",false,
                ()->{if(a==null)addAccount();else fire("sign","id",a.optString("id"));});
        signButton.setEnabled(!busy());sign.addView(signButton);daily.addView(sign);controls.addView(daily);
        gap(controls,12);
        if(!wide){controls.addView(feature());gap(controls,14);}
        LinearLayout dock=wide?controls:column();
        if(!wide){pad(dock,22,10,22,8);dock.setBackgroundColor(0xc910151e);pad(layout,22,20,22,8);}
        Button launch=button("启动游戏","play","launch",true,()->fire("launch"));launch.setTextSize(18);
        dock.addView(launch,new LinearLayout.LayoutParams(-1,d(62)));gap(dock,6);
        TextView tip=label("局内优化  ·  进入游戏后打开「助手」",11,0xffc7d0dc,false);
        tip.setGravity(Gravity.CENTER);tip.setMinHeight(d(36));tip.setTag("home:help");
        tip.setOnClickListener(v->fire("help"));tip.setBackground(ripple(getContext(),0,12,0));dock.addView(tip);
        if(!state.optString("feedError").isEmpty()){
            TextView offline=label("内容暂未更新 · 正在展示已缓存内容",10,MUTED,false);offline.setGravity(Gravity.CENTER);
            controls.addView(offline);
        }
        if(wide)return scroller(layout);
        LinearLayout home=column();home.addView(scroller(layout),new LinearLayout.LayoutParams(-1,0,1));home.addView(dock);
        return home;
    }
    private View feature(){
        JSONArray banners=array(content(),"banners"),posts=array(content(),"posts");
        JSONObject banner=banners.optJSONObject(banners.length()==0?0:bannerIndex%banners.length());
        LinearLayout card=row();card.setTag("home:feature");pad(card,12,12,12,12);
        card.setBackground(ripple(getContext(),0xdf1b2431,18,LINE));
        ImageView image=new ImageView(getContext());image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setBackground(shape(getContext(),RAISED,12,0));image.setClipToOutline(true);
        image.setImageDrawable(icon("news",MUTED));
        LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(d(84),d(72));ip.rightMargin=d(13);card.addView(image,ip);
        String title="提瓦特快讯",url=banner==null?"":banner.optString("link");
        if(banner!=null){
            images.load(image,banner.optString("url"));
            for(int i=0;i<posts.length();i++){JSONObject p=posts.optJSONObject(i);
                if(p!=null&&url.equals(p.optString("link"))){title=p.optString("title");break;}}
        }
        LinearLayout words=column();words.addView(eyebrow(banner==null?"官方内容":"官方精选  "+(bannerIndex%banners.length()+1)+" / "+banners.length()));
        gap(words,8);TextView subject=label(title,13,TEXT,true);subject.setMaxLines(2);subject.setEllipsize(TextUtils.TruncateAt.END);
        words.addView(subject);gap(words,6);words.addView(label(banner==null?"活动、公告与最新资讯":"查看详情  →",10,MUTED,false));
        card.addView(words,new LinearLayout.LayoutParams(0,-2,1));
        final String link=url;card.setFocusable(true);card.setContentDescription(title+"，查看详情");
        card.setOnClickListener(v->{if(link.isEmpty())navigate("news");else fire("open","url",link);});
        return card;
    }
    private View accounts(){
        LinearLayout page=pageColumn();page.setTag("page:accounts");
        page.addView(heading("账号与签到","游戏奖励、社区日常，在这里一起打理。"));
        warning(page,state.optString("vaultError"));
        JSONObject a=account();
        if(a==null){
            LinearLayout empty=panel();gap(empty,14);ImageView image=glyph("user",GOLD);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(d(54),d(54));lp.gravity=Gravity.CENTER;empty.addView(image,lp);
            gap(empty,20);TextView title=label("让奖励，成为每日的小确幸",18,TEXT,true);title.setGravity(Gravity.CENTER);empty.addView(title);
            gap(empty,12);TextView description=label("米游社扫码确认即可添加账号。\n社区和云原神凭据可在这里获取，无需手动导出。",13,MUTED,false);
            description.setGravity(Gravity.CENTER);empty.addView(description);gap(empty,24);
            Button add=button("扫码添加账号","plus","accounts:add",true,this::addAccount);add.setEnabled(!busy());empty.addView(add);
            page.addView(empty);gap(page,18);page.addView(privacyNote());return scroller(page);
        }
        String id=a.optString("id");LinearLayout identity=panel();
        LinearLayout head=row();LinearLayout info=column();info.addView(eyebrow("当前账号"));gap(info,8);
        info.addView(label(a.optString("name"),19,TEXT,true));gap(info,6);info.addView(label("米哈游 ID  "+id,11,MUTED,false));
        head.addView(info,new LinearLayout.LayoutParams(0,-2,1));
        Button change=button("切换",null,"accounts:switch",false,this::chooseAccount);change.setEnabled(!busy());head.addView(change);identity.addView(head);
        gap(identity,18);Button sign=button("为当前账号签到","check","accounts:sign",true,()->fire("sign","id",id));sign.setEnabled(!busy());identity.addView(sign);
        page.addView(identity);gap(page,22);
        LinearLayout section=row();section.addView(label("游戏角色",17,TEXT,true),new LinearLayout.LayoutParams(0,-2,1));
        Button refresh=button("刷新",null,"accounts:roles",false,()->fire("roles","id",id));refresh.setEnabled(!busy());section.addView(refresh);
        page.addView(section);gap(page,10);
        JSONArray roles=array(a,"roles"),disabled=array(a,"disabled");
        if(roles.length()==0)page.addView(empty("暂无游戏角色","刷新角色列表，或确认该账号绑定了支持的国服角色。"));
        for(int i=0;i<roles.length();i++){
            JSONObject r=roles.optJSONObject(i);if(r==null)continue;
            LinearLayout role=panel();String key=r.optString("key");
            LinearLayout header=row();LinearLayout roleInfo=column();
            roleInfo.addView(label(r.optString("game")+"  ·  "+r.optString("nickname"),14,TEXT,true));gap(roleInfo,7);
            roleInfo.addView(label(r.optString("server")+"  ·  Lv."+r.optInt("level")+"  ·  UID "+r.optString("uid"),11,MUTED,false));
            header.addView(roleInfo,new LinearLayout.LayoutParams(0,-2,1));
            Switch on=toggle("为"+r.optString("nickname")+"签到",!contains(disabled,key),"role:"+key,enabled->fire("options","id",id,"key",key,"enabled",enabled));
            on.setEnabled(!busy());header.addView(on);role.addView(header);gap(role,12);
            String status=r.optString("status","尚未查询");long checked=r.optLong("checked");
            role.addView(label(status+(checked>0?" · "+stamp(checked):""),12,status.contains("失败")?RED:GREEN,false));
            gap(role,10);LinearLayout links=row();
            Button calendar=button("奖励日历","calendar","calendar:"+key,false,()->fire("calendar","id",id,"key",key));
            calendar.setEnabled(!busy());links.addView(calendar,new LinearLayout.LayoutParams(0,-2,1));
            Space space=new Space(getContext());links.addView(space,new LinearLayout.LayoutParams(d(8),1));
            Button official=button("官方签到",null,"official:"+key,false,()->fire("open","url",officialSign(r.optString("biz"))));
            links.addView(official,new LinearLayout.LayoutParams(0,-2,1));role.addView(links);page.addView(role);gap(page,12);
        }
        gap(page,10);page.addView(label("更多每日奖励",17,TEXT,true));gap(page,12);
        page.addView(credential(a,false));gap(page,12);page.addView(credential(a,true));gap(page,22);
        LinearLayout records=panel();records.addView(label("最近签到记录",16,TEXT,true));gap(records,10);
        JSONArray results=array(a,"results");
        if(results.length()==0)records.addView(label("还没有记录。执行签到后，结果会出现在这里。",12,MUTED,false));
        for(int i=0;i<Math.min(results.length(),30);i++){
            JSONObject r=results.optJSONObject(i);if(r==null)continue;
            if(i>0){gap(records,12);line(records);gap(records,12);}
            records.addView(label(r.optString("game")+"  ·  "+stamp(r.optLong("time")),11,MUTED,false));gap(records,6);
            records.addView(label(r.optString("status"),13,r.optBoolean("ok")?GREEN:RED,false));
            if(!r.optString("reward").isEmpty()){gap(records,4);records.addView(label(r.optString("reward"),12,TEXT,false));}
        }
        page.addView(records);gap(page,16);
        Button all=button("为全部账号签到","check","accounts:all",false,()->fire("signAll"));all.setEnabled(!busy());page.addView(all);gap(page,10);
        Button remove=button("移除当前账号",null,"accounts:remove",false,()->fire("remove","id",id));remove.setTextColor(RED);remove.setEnabled(!busy());page.addView(remove);
        gap(page,14);page.addView(privacyNote());return scroller(page);
    }
    private View credential(JSONObject a,boolean cloud){
        String id=a.optString("id"),kind=cloud?"cloud":"community";
        boolean ready=a.optBoolean(cloud?"hasCloud":"hasCommunity");
        LinearLayout card=panel(),header=row(),words=column();
        ImageView glyph=glyph(cloud?"cloud":"spark",GOLD);LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(d(26),d(26));ip.rightMargin=d(12);header.addView(glyph,ip);
        words.addView(label(cloud?"云原神":"米游社社区",15,TEXT,true));gap(words,5);
        words.addView(label(ready?"凭据已就绪":"需要单独授权",11,ready?GREEN:MUTED,false));header.addView(words,new LinearLayout.LayoutParams(0,-2,1));
        Switch on=toggle((cloud?"云原神":"米游社社区")+"签到",a.optBoolean(kind),"option:"+kind,
                enabled->fire("options","id",id,"key",kind,"enabled",enabled));on.setEnabled(!busy());header.addView(on);card.addView(header);
        gap(card,14);card.addView(label(cloud?"登录官方云原神页面后，由助手识别同一账号的签到凭据。":"用米游社扫码确认，同时补全社区签到所需凭据。",12,MUTED,false));
        gap(card,14);Button login=button(ready?"重新授权":cloud?"登录获取云原神凭据":"扫码获取社区凭据",cloud?"cloud":"user",
                "credential:"+kind,!ready,()->fire(cloud?"cloudLogin":"communityLogin","id",id));login.setEnabled(!busy());card.addView(login);
        if(cloud){
            Button manual=button("手动填写已有凭据",null,"credential:manual",false,()->fire("cloudToken","id",id));
            manual.setEnabled(!busy());gap(card,8);card.addView(manual);
        }
        return card;
    }
    private interface ToggleAction{void set(boolean checked);}
    private Switch toggle(String title,boolean value,String tag,ToggleAction action){
        Switch s=new Switch(getContext());s.setTag(tag);s.setContentDescription(title);s.setChecked(value);
        s.setShowText(false);s.setMinHeight(d(48));s.setMinimumWidth(d(52));pad(s,8,0,0,0);
        s.setThumbTintList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},new int[]{GOLD,0xffa3afbf}));
        s.setTrackTintList(new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},new int[]{0xff736044,0xff465163}));
        s.setOnCheckedChangeListener((v,checked)->action.set(checked));return s;
    }
    private void addAccount(){
        if(busy()){notice("请等待当前账号任务完成");return;}
        LinearLayout content=column();content.addView(label("登录信息加密保存在本机，不会自动读取游戏账号。",12,MUTED,false));gap(content,18);
        content.addView(sheetOption("米游社扫码登录","推荐 · 同时获取游戏与社区签到凭据","user","add:qr",()->fire("communityLogin")));
        gap(content,10);content.addView(sheetOption("米哈游官方网页登录","仅用于游戏签到，社区授权可稍后补全","shield","add:web",()->fire("login")));
        gap(content,10);content.addView(sheetOption("导入已有 Cookie","已有凭据时使用，无需为此专门导出","book","add:import",()->fire("import")));
        showSheet("添加账号",content);
    }
    private void chooseAccount(){
        if(busy())return;LinearLayout list=column();JSONArray accounts=array(state,"accounts");
        for(int i=0;i<accounts.length();i++){
            JSONObject a=accounts.optJSONObject(i);if(a==null)continue;String id=a.optString("id");
            list.addView(sheetOption(a.optString("name"),"账号 "+masked(id),"user","select:"+id,()->fire("select","id",id)));gap(list,10);
        }
        list.addView(button("添加其他账号","plus","accounts:add",true,()->{closeSheet();addAccount();}));
        showSheet("切换账号",list);
    }
    private View sheetOption(String title,String subtitle,String icon,String tag,Runnable action){
        LinearLayout option=row();option.setTag(tag);pad(option,16,16,14,16);
        option.setBackground(ripple(getContext(),RAISED,16,LINE));option.setFocusable(true);
        ImageView image=glyph(icon,GOLD);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(d(24),d(24));lp.rightMargin=d(13);option.addView(image,lp);
        LinearLayout text=column();text.addView(label(title,14,TEXT,true));gap(text,6);text.addView(label(subtitle,11,MUTED,false));
        option.addView(text,new LinearLayout.LayoutParams(0,-2,1));
        option.setOnClickListener(v->{closeSheet();action.run();});press(option,motion());return option;
    }
    private TextView privacyNote(){return label("凭据仅保存在本机加密存储中。签到请求直接发往官方接口；验证码需要你在官方页面完成。",11,MUTED,false);}
    private View empty(String title,String description){
        LinearLayout e=panel();e.addView(label(title,16,TEXT,true));gap(e,10);e.addView(label(description,12,MUTED,false));return e;
    }
    private View news(){
        LinearLayout page=pageColumn();page.setTag("page:news");
        page.addView(heading("提瓦特快讯","活动、公告与资讯，不错过旅途的新消息。"));
        search=new EditText(getContext());search.setTag("news:search");search.setSingleLine(true);
        search.setTextColor(TEXT);search.setTextSize(14);search.setHintTextColor(MUTED);search.setHint("搜索活动或公告");search.setContentDescription("搜索活动或公告");
        search.setInputType(android.text.InputType.TYPE_CLASS_TEXT);search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        search.setBackground(shape(getContext(),PANEL,14,LINE));pad(search,16,13,16,13);search.setText(query);
        page.addView(search,new LinearLayout.LayoutParams(-1,d(50)));gap(page,14);
        HorizontalScrollView filters=new HorizontalScrollView(getContext());filters.setHorizontalScrollBarEnabled(false);
        LinearLayout chips=row();String[][] kinds={{"all","全部"},{"info","资讯"},{"activity","活动"},{"ann","公告"},{"ugc","千星奇域"}};
        for(String[] kind:kinds){
            Button chip=button(kind[1],null,"filter:"+kind[0],filter.equals(kind[0]),()->{
                filter=kind[0];render(false);
            });LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,d(46));lp.rightMargin=d(8);chips.addView(chip,lp);
        }
        filters.addView(chips);page.addView(filters);gap(page,16);
        warning(page,state.optString("feedError"));
        feedRows=column();page.addView(feedRows);renderFeed();
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){query=s.toString();renderFeed();}
            public void afterTextChanged(Editable e){}
        });
        gap(page,18);page.addView(label("米哈游官方内容 · "+(content().optLong("updated")>0?stamp(content().optLong("updated")):"尚未更新"),10,MUTED,false));
        return scroller(page);
    }
    private void renderFeed(){
        if(feedRows==null)return;feedRows.removeAllViews();
        JSONArray posts=array(content(),"posts"),ann=array(state,"announcements");int count=0;
        for(int i=0;i<posts.length()+ann.length();i++){
            boolean announcement=i>=posts.length();
            JSONObject p=announcement?ann.optJSONObject(i-posts.length()):posts.optJSONObject(i);
            if(p==null||!matches(p,announcement,filter,query))continue;
            feedRows.addView(newsItem(p,announcement));gap(feedRows,10);count++;
            if(count>=150)break;
        }
        if(count==0)feedRows.addView(empty(state.optBoolean("refreshing")?"正在获取官方内容":"没有匹配的内容",
                state.optBoolean("refreshing")?"稍等片刻，或在更新完成后查看。":"试试其他关键词，或点右上角刷新。"));
    }
    static boolean matches(JSONObject p,boolean announcement,String filter,String query){
        if(!p.optString("title").toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT)))return false;
        String type=p.optString("type"),group=p.optString("group");
        switch(filter){
            case "info":return type.equals("POST_TYPE_INFO");
            case "activity":return type.equals("POST_TYPE_ACTIVITY")||group.equals("活动公告");
            case "ann":return type.equals("POST_TYPE_ANNOUNCE")||group.equals("游戏公告");
            case "ugc":return group.equals("千星奇域");
            default:return true;
        }
    }
    private View newsItem(JSONObject p,boolean announcement){
        LinearLayout item=row();pad(item,16,16,14,16);item.setTag("news:item:"+p.optString("id"));
        item.setBackground(ripple(getContext(),PANEL,18,LINE));item.setFocusable(true);
        String url=p.optString("image");
        if(!url.isEmpty()){
            ImageView thumbnail=new ImageView(getContext());thumbnail.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumbnail.setBackground(shape(getContext(),RAISED,12,0));thumbnail.setClipToOutline(true);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(d(wide?100:70),d(64));lp.rightMargin=d(14);item.addView(thumbnail,lp);
            images.load(thumbnail,url);
        }
        LinearLayout words=column();TextView title=label(p.optString("title"),14,TEXT,true);title.setMaxLines(3);title.setEllipsize(TextUtils.TruncateAt.END);words.addView(title);
        String kind=announcement?p.optString("group","公告"):p.optString("type").equals("POST_TYPE_ACTIVITY")?"活动":p.optString("type").equals("POST_TYPE_ANNOUNCE")?"公告":"资讯";
        gap(words,9);words.addView(label(kind+"  ·  "+p.optString(announcement?"start":"date").replace("T"," "),10,MUTED,false));
        item.addView(words,new LinearLayout.LayoutParams(0,-2,1));ImageView next=glyph("chevron",MUTED);pad(next,5,0,0,0);item.addView(next,new LinearLayout.LayoutParams(d(20),d(20)));
        item.setOnClickListener(v->{if(announcement)fire("announcement","id",p.optInt("id"));else fire("open","url",p.optString("link"));});return item;
    }
    private View settings(){
        LinearLayout page=pageColumn();page.setTag("page:settings");
        page.addView(heading("你的助手","把日常打理好，把时间留给冒险。"));
        LinearLayout appearance=panel();appearance.addView(eyebrow("界面与体验"));gap(appearance,16);
        appearance.addView(settingToggle("减少动画","关闭切页、按压和横幅轮播动画","reduceMotion",prefs.getBoolean("reduceMotion",false),
                value->{prefs.edit().putBoolean("reduceMotion",value).apply();render(false);scheduleBanner();}));
        gap(appearance,12);line(appearance);gap(appearance,12);
        appearance.addView(settingToggle("官方启动器壁纸","首页显示官方壁纸；关闭后使用内置山景","wallpaper",prefs.getBoolean("wallpaper",true),
                value->{prefs.edit().putBoolean("wallpaper",value).apply();updateWallpaper();}));
        page.addView(appearance);gap(page,16);
        page.addView(sheetOption("局内优化菜单","进入原神，点「助手」或按 F9 / Insert","game","settings:help",()->fire("help")));gap(page,10);
        page.addView(sheetOption("刷新官方内容","更新资讯、公告和启动器壁纸","refresh","settings:refresh",()->fire("refresh")));gap(page,10);
        page.addView(sheetOption("开源与致谢","FufuLauncher · ZXing","book","settings:licenses",()->fire("licenses")));gap(page,20);
        LinearLayout privacy=panel();privacy.addView(label("账号与隐私",16,TEXT,true));gap(privacy,12);privacy.addView(privacyNote());gap(privacy,12);
        privacy.addView(label("键鼠、广角、画面、派蒙和传送设置仍在游戏内 ImGui 菜单中。APK 主界面负责账号、签到和资讯。",12,MUTED,false));
        gap(privacy,12);privacy.addView(label("允许与其他模块共存。同类功能若互相覆盖，可只关闭一边的重复选项，无需停用整个模块。",12,MUTED,false));
        page.addView(privacy);gap(page,28);TextView name=label("Columbina  ·  "+BuildConfig.VERSION_NAME,13,TEXT,true);name.setGravity(Gravity.CENTER);page.addView(name);gap(page,7);
        TextView build=label("原生界面  /  为每一段旅程",10,MUTED,false);build.setGravity(Gravity.CENTER);page.addView(build);return scroller(page);
    }
    private View settingToggle(String title,String description,String tag,boolean value,ToggleAction action){
        LinearLayout row=row(),words=column();words.addView(label(title,14,TEXT,true));gap(words,6);words.addView(label(description,11,MUTED,false));
        row.addView(words,new LinearLayout.LayoutParams(0,-2,1));row.addView(toggle(title,value,"setting:"+tag,action));return row;
    }
    void receive(String type,JSONObject data){
        if(disposed)return;
        if(type.equals("notice")){notice(data.optString("message"));return;}
        if(type.equals("calendar")){calendar(data);return;}
        if(!type.equals("state"))return;
        state=data;refreshButton.setEnabled(!state.optBoolean("refreshing"));
        progress.setVisibility(state.optBoolean("busy")?VISIBLE:GONE);
        progressText.setText(state.optString("progress","正在处理…"));
        updateWallpaper();render(false);scheduleBanner();
    }
    private void updateWallpaper(){
        boolean visible=prefs.getBoolean("wallpaper",true);wallpaper.setVisibility(visible?VISIBLE:GONE);
        String url=state.optString("wallpaper");
        if(visible&&!url.isEmpty()&&!url.equals(wallpaperUrl)){
            wallpaperUrl=url;images.load(wallpaper,url);
        }
    }
    void notice(String message){
        if(disposed)return;toast.animate().cancel();toast.setText(message);toast.setAlpha(1);
        handler.removeCallbacks(hideToast);handler.postDelayed(hideToast,4500);
    }
    private void calendar(JSONObject data){
        LinearLayout content=column();content.addView(label(data.optString("today","本月")+" · 已签到 "+data.optInt("days")+" 天 · "+
                (data.optBoolean("signed")?"今日已签":"今日待签"),12,MUTED,false));gap(content,18);
        JSONArray awards=array(data,"awards");GridLayout grid=new GridLayout(getContext());int columns=wide?7:4;grid.setColumnCount(columns);
        for(int i=0;i<awards.length();i++){
            JSONObject award=awards.optJSONObject(i);if(award==null)continue;
            boolean done=i<data.optInt("days");LinearLayout cell=column();cell.setGravity(Gravity.CENTER);pad(cell,4,12,4,12);
            cell.setTag("award:"+i);cell.setBackground(shape(getContext(),done?0xff293c35:RAISED,12,done?0x6696d5bb:LINE));
            cell.addView(label("第 "+(i+1)+" 天"+(done?" ✓":""),10,done?GREEN:MUTED,false));gap(cell,7);
            ImageView image=new ImageView(getContext());image.setScaleType(ImageView.ScaleType.FIT_CENTER);cell.addView(image,new LinearLayout.LayoutParams(d(36),d(36)));images.load(image,award.optString("icon"));
            gap(cell,6);TextView name=label(award.optString("name"),10,TEXT,false);name.setMaxLines(2);name.setGravity(Gravity.CENTER);cell.addView(name);
            gap(cell,4);cell.addView(label("× "+award.optInt("cnt"),11,GOLD,true));
            GridLayout.LayoutParams lp=new GridLayout.LayoutParams(GridLayout.spec(i/columns),GridLayout.spec(i%columns,1f));
            lp.width=0;lp.height=d(126);lp.setMargins(d(3),d(4),d(3),d(4));grid.addView(cell,lp);
        }
        content.addView(grid);gap(content,16);content.addView(label("奖励和累计签到天数来自官方接口。",11,MUTED,false));
        showSheet(data.optString("title","奖励日历"),content);
    }
    private void showSheet(String title,LinearLayout content){
        closeSheet();handler.removeCallbacks(rotateBanner);
        Dialog dialog=new Dialog(getContext(),R.style.LauncherTheme);sheet=dialog;
        LinearLayout container=column();pad(container,22,20,22,24);container.setBackground(shape(getContext(),PANEL,26,LINE));
        View handle=new View(getContext());handle.setBackground(shape(getContext(),0xff586170,3,0));
        LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(d(32),d(4));hp.gravity=Gravity.CENTER;hp.bottomMargin=d(18);container.addView(handle,hp);
        LinearLayout header=row();header.addView(label(title,19,TEXT,true),new LinearLayout.LayoutParams(0,-2,1));
        header.addView(iconButton("close","关闭","sheet:close",this::closeSheet),new LinearLayout.LayoutParams(d(46),d(46)));container.addView(header);gap(container,18);
        ScrollView scroll=new ScrollView(getContext());scroll.setVerticalScrollBarEnabled(false);scroll.addView(content);container.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        dialog.setContentView(container);dialog.setOnDismissListener(d->{if(sheet==dialog)sheet=null;scheduleBanner();});
        dialog.show();Window window=dialog.getWindow();
        if(window!=null){
            window.setBackgroundDrawableResource(android.R.color.transparent);window.setDimAmount(.65f);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);window.setGravity(Gravity.BOTTOM);
            int height=getHeight()>0?getHeight():getResources().getDisplayMetrics().heightPixels;
            int width=getWidth()>0?getWidth():getResources().getDisplayMetrics().widthPixels;
            window.setLayout(Math.min(width,d(680)),Math.min((int)(height*.88f),d(680)));
            container.setOnApplyWindowInsetsListener((v,i)->{pad(v,22,20,22,24);
                v.setPadding(v.getPaddingLeft()+i.getSystemWindowInsetLeft(),v.getPaddingTop(),
                        v.getPaddingRight()+i.getSystemWindowInsetRight(),d(24)+i.getSystemWindowInsetBottom());return i;});
            container.requestApplyInsets();
        }
        if(motion()){container.setAlpha(0);container.setTranslationY(d(30));container.animate().alpha(1).translationY(0).setDuration(240).setInterpolator(new DecelerateInterpolator()).start();}
    }
    private void closeSheet(){if(sheet!=null){Dialog old=sheet;sheet=null;old.dismiss();}scheduleBanner();}
    void back(){
        if(sheet!=null){closeSheet();return;}
        if(!tab.equals("home")){navigate("home");return;}
        long now=SystemClock.elapsedRealtime();
        if(lastBack>0&&now-lastBack<2000)fire("exit");else{lastBack=now;notice("再按一次返回退出");}
    }
    void setActive(boolean value){
        active=value;
        if(!value){
            handler.removeCallbacks(rotateBanner);pageHost.animate().cancel();
            pageHost.setAlpha(1);pageHost.setTranslationY(0);
            scrim.animate().cancel();scrim.setAlpha(tab.equals("home")?0:1);
        }else scheduleBanner();
    }
    private void scheduleBanner(){
        handler.removeCallbacks(rotateBanner);
        if(!disposed&&active&&tab.equals("home")&&sheet==null&&motion()&&array(content(),"banners").length()>1)
            handler.postDelayed(rotateBanner,7000);
    }
    void save(Bundle out){
        rememberScroll();out.putString("launcherTab",tab);out.putString("launcherFilter",filter);out.putString("launcherQuery",query);out.putInt("launcherBanner",bannerIndex);
        for(String key:TABS)out.putInt("launcherScroll:"+key,scrollPositions.getOrDefault(key,0));
    }
    void restore(Bundle state){
        String next=state.getString("launcherTab","home");
        for(String key:TABS)if(key.equals(next))tab=key;
        filter=state.getString("launcherFilter","all");query=state.getString("launcherQuery","");
        bannerIndex=Math.max(0,state.getInt("launcherBanner",0));
        for(String key:TABS)scrollPositions.put(key,Math.max(0,state.getInt("launcherScroll:"+key,0)));
        updateNavigation();render(true);
    }
    void dispose(){
        disposed=true;active=false;closeSheet();handler.removeCallbacksAndMessages(null);images.close();
        pageHost.animate().cancel();scrim.animate().cancel();toast.animate().cancel();
    }
    private static boolean contains(JSONArray array,String value){for(int i=0;i<array.length();i++)if(value.equals(array.optString(i)))return true;return false;}
    private static String masked(String id){return id.length()<7?id:id.substring(0,3)+"•••"+id.substring(id.length()-3);}
    static String stamp(long millis){
        if(millis<=0)return "尚未查询";SimpleDateFormat f=new SimpleDateFormat("MM-dd HH:mm",Locale.CHINA);
        f.setTimeZone(TimeZone.getTimeZone("Asia/Shanghai"));return f.format(new Date(millis));
    }
    private static boolean today(long time){
        if(time<=0)return false;SimpleDateFormat f=new SimpleDateFormat("yyyy-MM-dd",Locale.CHINA);f.setTimeZone(TimeZone.getTimeZone("Asia/Shanghai"));
        return f.format(new Date(time)).equals(f.format(new Date()));
    }
    static String officialSign(String biz){
        HubApi.Game g=HubApi.game(biz);if(g==null)g=HubApi.game("hk4e_cn");
        if(biz.equals("bh3_cn")||biz.equals("bh2_cn")||biz.equals("nxx_cn"))return g.referer;
        String game=biz.equals("hkrpg_cn")?"hkrpg":biz.equals("nap_cn")?"zzz":"hk4e";
        return "https://act.mihoyo.com/bbs/event/signin/"+game+"/index.html?act_id="+g.act;
    }
}
