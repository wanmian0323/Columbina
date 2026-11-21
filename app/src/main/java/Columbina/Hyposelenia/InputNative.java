package Columbina.Hyposelenia;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.LinkedHashSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import de.robv.android.xposed.XposedBridge;

/** Loads the one bundled local optimization library on demand; no server or module account. */
final class InputNative {
    private static final ExecutorService LOADER = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "mihayou-input-loader");
        thread.setDaemon(true);
        return thread;
    });
    private static volatile boolean loaded, inputWanted, fovWanted, fpsWanted, loading;
    private static volatile boolean paimonFollowWanted, disableFogWanted;
    private static volatile boolean disableEventCameraWanted, hideUidWanted;
    private static volatile boolean hideProfileUidWanted, instantTransmitWanted;
    private static volatile String failure;
    private static float multiplier = 1f, fov = 75f;
    private static int fps = 165;

    private static native void configure(boolean input, float sensitivity,
                                         boolean fovEnabled, float fov,
                                         boolean fpsEnabled, int fps,
                                         boolean paimonFollow, boolean disableFog,
                                         boolean disableEventCamera, boolean hideUid,
                                         boolean hideProfileUid, boolean instantTransmit);
    private static native int flags();
    private static native String stateText();
    private static native int pointerMode(boolean focused, boolean panel, boolean map);
    private static native void pointerCapture(boolean active, int status);
    private static native void pointerMotion(float x, float y, float v, float h, int buttons);
    private static native void mapPointerState(float x, float y, int buttons);
    private static native boolean keyboardState(int mask);
    private static native String diagnosticText();

    static native long menuCreate(float density);
    static native void menuDestroy(long handle);
    static native void menuConfigure(long handle, float[] values);
    static native float[] menuRender(long handle, int width, int height, float delta, String status);
    static native void menuInput(long handle, int action, float x, float y, float scroll, boolean mouse);
    static native void menuOpen(long handle, boolean opened);

    static boolean available() { return loaded; }
    static synchronized void ensure(Context context) { publish(context, true); }

    static synchronized void apply(Context context, InputSettings value) {
        inputWanted = value.enabled;
        multiplier = Float.isFinite(value.sensitivity) ?
                Math.max(0f, Math.min(100f, value.sensitivity)) : 1f;
        fovWanted = value.fovEnabled;
        fov = Float.isFinite(value.fov) ? Math.max(30f, Math.min(120f, value.fov)) : 75f;
        fpsWanted = value.fpsEnabled;
        fps = Math.max(30, Math.min(165, value.fps));
        paimonFollowWanted = value.paimonFollow;
        disableFogWanted = value.disableFog;
        disableEventCameraWanted = value.disableEventCamera;
        hideUidWanted = value.hideUid;
        hideProfileUidWanted = value.hideProfileUid;
        instantTransmitWanted = value.instantTransmit;
        publish(context);
    }

    static synchronized void toggleInput(Context context, boolean enabled) {
        inputWanted = enabled;
        publish(context);
    }

    static synchronized void stop(Context context) {
        inputWanted = false;
        fovWanted = false;
        fpsWanted = false;
        paimonFollowWanted = false;
        disableFogWanted = false;
        disableEventCameraWanted = false;
        hideUidWanted = false;
        hideProfileUidWanted = false;
        instantTransmitWanted = false;
        publish(context);
    }

    private static boolean wanted() {
        return inputWanted || fovWanted || fpsWanted || paimonFollowWanted ||
                disableFogWanted || disableEventCameraWanted || hideUidWanted ||
                hideProfileUidWanted || instantTransmitWanted;
    }

    private static void publish(Context context) { publish(context, false); }

    private static void publish(Context context, boolean menuRequired) {
        if (loaded) {
            configure(inputWanted, multiplier, fovWanted, fov, fpsWanted, fps,
                    paimonFollowWanted, disableFogWanted, disableEventCameraWanted,
                    hideUidWanted, hideProfileUidWanted, instantTransmitWanted);
            return;
        }
        if ((!wanted() && !menuRequired) || loading) return;
        loading = true;
        failure = null;
        Context application = context.getApplicationContext();
        LOADER.execute(() -> {
            try {
                System.load(resolve(application).getAbsolutePath());
                synchronized (InputNative.class) {
                    loaded = true;
                    // A cancellation while loading must never re-enable any feature.
                    configure(inputWanted, multiplier, fovWanted, fov, fpsWanted, fps,
                            paimonFollowWanted, disableFogWanted,
                            disableEventCameraWanted, hideUidWanted,
                            hideProfileUidWanted, instantTransmitWanted);
                }
            } catch (Throwable error) {
                synchronized (InputNative.class) {
                    inputWanted = fovWanted = fpsWanted = false;
                    paimonFollowWanted = disableFogWanted = false;
                    disableEventCameraWanted = hideUidWanted =
                            hideProfileUidWanted = instantTransmitWanted = false;
                    failure = "优化组件加载失败，请重新安装模块并重启游戏";
                }
                XposedBridge.log("Mihayou input: load failed " + error.getClass().getSimpleName());
            } finally {
                loading = false;
            }
        });
    }

    static int currentFlags() { return loaded ? flags() : inputWanted ? 1 : 0; }
    static String currentText() {
        if (failure != null) return failure;
        if (!loaded) return wanted() ? "正在加载优化组件…" :
                "优化功能已关闭；请在局内菜单选择";
        return stateText();
    }
    static String failureText() {
        if (failure != null) return failure;
        return loaded && (flags() & 16) != 0 ? stateText() : null;
    }
    static boolean keys(int mask) { return loaded && keyboardState(mask); }
    static int mode(boolean focused, boolean panel, boolean map) {
        return loaded ? pointerMode(focused, panel, map) : 0;
    }
    static void capture(boolean active, int status) {
        if (loaded) pointerCapture(active, status);
    }
    static void motion(float x, float y, float vertical, float horizontal, int buttons) {
        if (loaded) pointerMotion(x, y, vertical, horizontal, buttons);
    }
    static void mapPointer(float x, float y, int buttons) {
        if (loaded) mapPointerState(x, y, buttons);
    }
    static String diagnostics() {
        if (!loaded) return null;
        try { return diagnosticText(); }
        catch (Throwable ignored) { return null; }
    }

    private static File resolve(Context context) throws Exception {
        LinkedHashSet<String> apks = new LinkedHashSet<>();
        if (Entry.moduleApk != null) apks.add(Entry.moduleApk);
        try {
            ApplicationInfo info = context.getPackageManager().getApplicationInfo(
                    BuildConfig.APPLICATION_ID, 0);
            if (info.sourceDir != null) apks.add(info.sourceDir);
        } catch (Exception ignored) {}
        File directory = context.getDir("mihayou-input", Context.MODE_PRIVATE);
        File output = new File(directory, "libinput-" + BuildConfig.INPUT_SHA256 + ".so");
        if (output.isFile() && BuildConfig.INPUT_SHA256.equals(hash(output))) return output;
        for (String path : apks) {
            File apk = new File(path);
            if (!apk.isFile() || !apk.canRead()) continue;
            File temporary = File.createTempFile("input-", ".so", directory);
            try (ZipFile zip = new ZipFile(apk)) {
                ZipEntry entry = zip.getEntry("lib/arm64-v8a/libmihayou_input.so");
                if (entry == null || entry.getSize() < 1 || entry.getSize() > 8 * 1024 * 1024)
                    continue;
                try (InputStream input = zip.getInputStream(entry);
                     FileOutputStream stream = new FileOutputStream(temporary)) {
                    byte[] buffer = new byte[65536];
                    int count;
                    long total = 0;
                    while ((count = input.read(buffer)) != -1) {
                        total += count;
                        if (total > 8 * 1024 * 1024) throw new java.io.IOException("Input library too large");
                        stream.write(buffer, 0, count);
                    }
                    stream.getFD().sync();
                }
                if (!BuildConfig.INPUT_SHA256.equals(hash(temporary)))
                    throw new java.io.IOException("Input library checksum differs");
                if (!temporary.setReadable(true, true) || !temporary.setExecutable(true, true) ||
                        !temporary.setWritable(false, false))
                    throw new java.io.IOException("Input library permissions");
                if (output.exists() && !output.delete())
                    throw new java.io.IOException("Input library replacement");
                if (!temporary.renameTo(output))
                    throw new java.io.IOException("Input library publish");
                return output;
            } finally {
                if (temporary.exists()) temporary.delete();
            }
        }
        throw new java.io.IOException("Bundled ARM64 input library unavailable");
    }

    private static String hash(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream input = new FileInputStream(file)) {
            byte[] buffer = new byte[65536];
            int count;
            while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
        }
        StringBuilder text = new StringBuilder();
        for (byte value : digest.digest())
            text.append(String.format(java.util.Locale.ROOT, "%02x", value & 255));
        return text.toString();
    }
}
