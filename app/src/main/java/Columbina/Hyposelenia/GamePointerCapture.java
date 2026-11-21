package Columbina.Hyposelenia;

import android.app.Activity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** Window-local capture transport for the feature DEX, across class loaders. */
final class GamePointerCapture {
    // Shared with KeyboardMousePointer. Public View tags avoid hidden
    // ListenerInfo reflection and leave Unity's focus/listeners/tree untouched.
    static final int READY = 0x7e4d4701, RECEIVER = 0x7e4d4702;
    private static volatile boolean installed;

    static void install() {
        try {
            XposedHelpers.findAndHookMethod(ViewGroup.class, "dispatchCapturedPointerEvent",
                    MotionEvent.class, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    View view = (View)param.thisObject;
                    Object receiver = view.getTag(RECEIVER);
                    if (receiver instanceof View.OnCapturedPointerListener &&
                            ((View.OnCapturedPointerListener)receiver).onCapturedPointer(
                                    view, (MotionEvent)param.args[0])) param.setResult(true);
                }
            });
            XposedHelpers.findAndHookMethod(ViewGroup.class, "dispatchPointerCaptureChanged",
                    boolean.class, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    View view = (View)param.thisObject;
                    Object receiver = view.getTag(RECEIVER);
                    if (receiver instanceof View.OnCapturedPointerListener)
                        ((View.OnCapturedPointerListener)receiver).onCapturedPointer(view, null);
                }
            });
            installed = true;
        } catch (Throwable error) {
            XposedBridge.log("Mihayou input: mouse capture transport unavailable: " + error);
        }
    }

    static void prepare(Activity activity) {
        if (installed) activity.getWindow().getDecorView().setTag(READY, Boolean.TRUE);
    }
}
