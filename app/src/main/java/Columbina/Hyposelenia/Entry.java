package Columbina.Hyposelenia;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Bundle;
import java.util.concurrent.atomic.AtomicBoolean;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.IXposedHookZygoteInit;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/** Standalone QR login, keyboard/mouse and local display optimization module. */
public final class Entry implements IXposedHookLoadPackage, IXposedHookZygoteInit {
    static String moduleApk;
    private static final String GAME = "com.miHoYo.Yuanshen";
    private static final AtomicBoolean HOOKED = new AtomicBoolean();
    private static final AtomicBoolean ATTACHED = new AtomicBoolean();

    @Override public void initZygote(StartupParam param) { moduleApk = param.modulePath; }

    @Override public void handleLoadPackage(XC_LoadPackage.LoadPackageParam param) throws Throwable {
        String mainProcess = param.appInfo != null && param.appInfo.processName != null
                ? param.appInfo.processName : param.packageName;
        if (!GAME.equals(param.packageName) || !mainProcess.equals(param.processName) ||
                !HOOKED.compareAndSet(false, true)) return;
        XposedBridge.log("Mihayou: mobile game optimization helper active in main game process");
        // Keep the proven resume fallback alongside the Application callback.
        XposedHelpers.findAndHookMethod(Activity.class, "onResume", new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam hook) {
                if (!hook.hasThrowable()) {
                    GameQrLogin.prepare((Activity) hook.thisObject);
                    prepareInput((Activity) hook.thisObject);
                }
            }
        });
        XposedHelpers.findAndHookMethod(Application.class, "attach", Context.class, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam hook) {
                if (hook.hasThrowable() || !ATTACHED.compareAndSet(false, true)) return;
                Application app = (Application) hook.thisObject;
                GameQrLogin.install(app);
                try { GameInput.install(app); }
                catch (Throwable error) {
                    XposedBridge.log("Mihayou input: install failed " + error.getClass().getSimpleName());
                }
                app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
                    @Override public void onActivityResumed(Activity activity) {
                        GameQrLogin.prepare(activity);
                        prepareInput(activity);
                    }
                    @Override public void onActivityDestroyed(Activity activity) {
                        GameQrLogin.destroyed(activity);
                        GameInput.destroyed(activity);
                    }
                    @Override public void onActivityCreated(Activity activity, Bundle state) {}
                    @Override public void onActivityStarted(Activity activity) {}
                    @Override public void onActivityPaused(Activity activity) { GameInput.paused(activity); }
                    @Override public void onActivityStopped(Activity activity) {}
                    @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) {}
                });
            }
        });
    }

    private static void prepareInput(Activity activity) {
        try { GameInput.prepare(activity); }
        catch (Throwable error) {
            XposedBridge.log("Mihayou input: view unavailable " + error.getClass().getSimpleName());
        }
    }
}
