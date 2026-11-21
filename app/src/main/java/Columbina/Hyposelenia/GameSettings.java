package Columbina.Hyposelenia;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import de.robv.android.xposed.XposedBridge;

/** Game-private options; all disk operations use one ordered background queue. */
final class GameSettings {
    interface Receiver { void settings(InputSettings value); }
    interface Saved { void complete(boolean success); }
    private static final String FILE = "mihayou-helper-imgui";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "mihayou-menu-settings");
        thread.setDaemon(true);
        return thread;
    });

    static void read(Context context, Receiver receiver) {
        Context app = context.getApplicationContext();
        IO.execute(() -> {
            InputSettings result;
            try { result = new InputSettings(app.getSharedPreferences(FILE, Context.MODE_PRIVATE)); }
            catch (RuntimeException error) { result = new InputSettings((SharedPreferences) null); }
            InputSettings value = result;
            MAIN.post(() -> receiver.settings(value));
        });
    }

    static void save(Context context, InputSettings value, Saved receiver) {
        Context app = context.getApplicationContext();
        IO.execute(() -> {
            boolean success = false;
            try {
                SharedPreferences prefs = app.getSharedPreferences(FILE, Context.MODE_PRIVATE);
                success = InputSettings.save(prefs, value.enabled, value.sensitivity,
                        value.fovEnabled, value.fov, value.fpsEnabled, value.fps,
                        value.paimonFollow, value.disableFog, value.disableEventCamera,
                        value.hideUid, value.hideProfileUid, value.instantTransmit);
            } catch (RuntimeException ignored) {}
            if (!success) XposedBridge.log("Mihayou menu: options could not be saved");
            boolean result = success;
            MAIN.post(() -> receiver.complete(result));
        });
    }
}
