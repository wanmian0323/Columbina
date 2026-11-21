package Columbina.Hyposelenia;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.Toast;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.json.JSONObject;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * Standalone CN QR login. A confirmed QR result is submitted to the game's
 * own matching credential verifier, then its ordinary auto-login flow handles real-person /
 * account checks and the original pending game callback. No login-result hook
 * fabricates success, and no account/QR response is written to module storage.
 */
final class GameQrLogin {
    private static final String MANAGER = "com.miHoYo.sdk.platform.module.login.LoginManager";
    private static final String PASSPORT_LOGIN = "com.mihoyo.platform.account.sdk.login.LoginManager";
    private static final String PASSPORT_ACCOUNT = "com.mihoyo.platform.account.sdk.bean.Account";
    private static final String CALLBACK = "com.mihoyo.platform.account.sdk.callback.ILoginCallback";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "mihayou-qr-login");
        thread.setDaemon(true);
        return thread;
    });
    private static final QrLoginGate GATE = new QrLoginGate();
    private static ClassLoader loader;
    private static Context application;
    private static Object manager;
    private static boolean installed, pending;
    private static WeakReference<Activity> foreground = new WeakReference<>(null);
    private static Button entry;
    private static volatile Session session;

    static void install(Context context) {
        if (installed || !"com.miHoYo.Yuanshen".equals(context.getPackageName())) return;
        Context appContext = context.getApplicationContext();
        application = appContext != null ? appContext : context;
        loader = context.getClassLoader();
        try {
            Class<?> type = type(MANAGER);
            type.getMethod("getCallback");
            type.getMethod("autoLogin");
            type.getField("logining");
            for (String name : new String[]{"login", "phoneLogin", "accountLogin",
                    "showLoginUI", "reShowLoginUI", "showLoginHomePage", "setCallback"}) {
                XposedBridge.hookAllMethods(type, name, new XC_MethodHook() {
                    @Override protected void afterHookedMethod(MethodHookParam hook) {
                        if (hook.hasThrowable()) return;
                        Object owner = hook.thisObject;
                        String event = hook.method.getName();
                        MAIN.post(() -> observe(owner, event));
                    }
                });
            }
            for (String name : new String[]{"loginResult", "loginFailed", "loginCancel"}) {
                XposedBridge.hookAllMethods(type, name, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam hook) {
                        MAIN.post(() -> finishOriginal(hook.method.getName()));
                    }
                });
            }
            installed = true;
            log("bridge available");
        } catch (Throwable error) {
            log("bridge unavailable: " + error.getClass().getSimpleName());
        }
    }

    static void prepare(Activity activity) {
        if (!installed) return;
        if (foreground.get() != activity) removeEntry();
        foreground = new WeakReference<>(activity);
        updateEntry();
    }

    static void destroyed(Activity activity) {
        if (!installed) return;
        if (foreground.get() == activity) {
            removeEntry();
            foreground.clear();
        }
        Session current = session;
        if (current != null && current.activity.get() == activity && !current.handoff)
            current.close();
    }

    private static void observe(Object owner, String event) {
        try {
            manager = owner;
            Object callback = callback();
            boolean busy = owner != null && owner.getClass().getField("logining").getBoolean(owner);
            pending = callback != null && busy;
            Session current = session;
            if (current != null && (!pending || current.callback != callback ||
                    (current.handoff && !"setCallback".equals(event)))) current.close();
        } catch (Throwable error) {
            pending = false;
        }
        updateEntry();
    }

    private static void finishOriginal(String event) {
        pending = false;
        Session current = session;
        if (current != null) {
            log("original SDK " + event);
            current.close();
        }
        removeEntry();
    }

    private static Object callback() throws Exception {
        return manager == null ? null : manager.getClass().getMethod("getCallback").invoke(manager);
    }

    private static void removeEntry() {
        if (entry != null && entry.getParent() instanceof ViewGroup)
            ((ViewGroup) entry.getParent()).removeView(entry);
        entry = null;
    }

    private static void updateEntry() {
        Activity activity = foreground.get();
        if (!pending || !live(activity) || session != null) {
            removeEntry();
            return;
        }
        if (entry != null) return;
        View decor = activity.getWindow().getDecorView();
        if (!(decor instanceof FrameLayout)) return;
        Button button = new Button(activity);
        button.setText("扫码登录");
        button.setTextSize(14);
        button.setTextColor(Color.WHITE);
        button.setAllCaps(false);
        button.setMinHeight(dp(activity, 42));
        button.setPadding(dp(activity, 18), 0, dp(activity, 18), 0);
        GradientDrawable background = new GradientDrawable();
        background.setColor(Color.rgb(35, 64, 86));
        background.setCornerRadius(dp(activity, 22));
        button.setBackground(background);
        button.setElevation(dp(activity, 6));
        FrameLayout.LayoutParams layout = new FrameLayout.LayoutParams(-2, dp(activity, 44),
                Gravity.START | Gravity.BOTTOM);
        layout.setMargins(dp(activity, 16), dp(activity, 16), dp(activity, 16), dp(activity, 16));
        button.setOnClickListener(v -> open(activity));
        ((FrameLayout) decor).addView(button, layout);
        entry = button;
    }

    private static void open(Activity activity) {
        if (session != null) {
            if (session.dialog != null && !session.handoff) session.dialog.show();
            return;
        }
        try {
            Object cb = callback();
            if (!pending || cb == null) throw new QrLoginProtocol.Failure("请先打开原神账号登录界面");
            Bindings bindings = new Bindings();
            Session next = new Session(activity, manager, cb, bindings);
            session = next;
            updateEntry();
            try {
                next.show(activity);
            } catch (Throwable error) {
                next.close();
                throw error;
            }
        } catch (QrLoginProtocol.Failure error) {
            Toast.makeText(activity, error.getMessage(), Toast.LENGTH_LONG).show();
        } catch (Throwable error) {
            log("setup unavailable: " + error.getClass().getSimpleName());
            Toast.makeText(activity, "当前登录 SDK 未就绪或暂不支持扫码登录", Toast.LENGTH_LONG).show();
        }
    }

    private static boolean live(Activity activity) {
        return activity != null && !activity.isFinishing() && !activity.isDestroyed();
    }
    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
    private static Class<?> type(String name) throws ClassNotFoundException {
        return Class.forName(name, false, loader);
    }
    private static Object instance(String name) throws Exception {
        return type(name).getField("INSTANCE").get(null);
    }
    private static Object call(Object object, String name) throws Exception {
        return object.getClass().getMethod(name).invoke(object);
    }
    private static void log(String message) {
        // Only fixed stage names, numeric error codes, and exception class names.
        if (application != null) QrLog.append(application, "qr-login " + message);
        XposedBridge.log("Mihayou QR: " + message);
    }

    private static final class Bindings {
        final URI fetch, query;
        final String device, passportAppId, clientType;
        final Object network, gson;
        final Method sign, toJson;
        final Class<?> callbackType;
        final QrLoginSdk sdk;
        Bindings() throws Exception {
            if (!Boolean.TRUE.equals(type("com.miHoYo.sdk.platform.MDKInternal")
                    .getMethod("isOpenPassport").invoke(null)))
                throw new QrLoginProtocol.Failure("当前账号 SDK 暂不支持扫码登录");
            Object config = call(instance("com.mihoyo.combo.config.ConfigCenter"), "currentConfig");
            if (!"hk4e_cn".equals(call(config, "getGameBiz")) ||
                    !"cn".equals(call(config, "getArea")))
                throw new QrLoginProtocol.Failure("此扫码入口目前仅适配原神国服官服");
            int appId = ((Number) call(config, "getAppId")).intValue();
            if (appId != 4) throw new QrLoginProtocol.Failure("当前游戏配置不受支持");
            passportAppId = (String) call(config, "getPassportAppId");
            String base = (String) call(instance("com.mihoyo.platform.account.sdk.PorteInfo"),
                    "getLoginBaseUrl$passport_sdk_release");
            fetch = QrLoginProtocol.endpoint(base, "createQRLogin");
            query = QrLoginProtocol.endpoint(base, "queryQRLoginStatus");
            network = instance("com.mihoyo.platform.account.sdk.network.RequestUtils");
            Map<?, ?> initialHeaders = (Map<?, ?>) call(network, "getHeader");
            device = initialHeaders == null ? null : (String) initialHeaders.get("x-rpc-device_id");
            if (device == null || device.isEmpty() || device.length() > 1024)
                throw new QrLoginProtocol.Failure("登录 SDK 尚未初始化完成，请稍后再试");
            clientType = QrLoginProtocol.sdkHeaders(initialHeaders, device, passportAppId)
                    .get("x-rpc-client_type");
            sign = network.getClass().getMethod("createSign", HashMap.class);
            gson = type("com.google.gson.Gson").getConstructor().newInstance();
            toJson = gson.getClass().getMethod("toJson", Object.class);
            callbackType = type(CALLBACK);
            sdk = new QrLoginSdk(instance(PASSPORT_LOGIN), Activity.class,
                    type(PASSPORT_ACCOUNT), callbackType);
            type("com.google.zxing.qrcode.QRCodeWriter");
            type("com.google.zxing.BarcodeFormat");
            type("com.google.zxing.common.BitMatrix");
            log("official SDK request context ready");
        }
        Map<String, String> headers(HashMap<String, Object> request) throws Exception {
            Map<String, String> headers = QrLoginProtocol.sdkHeaders((Map<?, ?>) call(network, "getHeader"),
                    device, passportAppId);
            if (!clientType.equals(headers.get("x-rpc-client_type")))
                throw new QrLoginProtocol.Failure("原神登录配置已变化，请重新打开扫码登录");
            String signature = (String) sign.invoke(network, request);
            if (signature == null ||
                    !signature.matches("[0-9]+,[A-Za-z0-9]{6},[a-fA-F0-9]{32}"))
                throw new QrLoginProtocol.Failure("原神登录请求签名尚未就绪");
            headers.put("DS", signature);
            return headers;
        }
        HashMap<String, Object> request(String ticket) {
            HashMap<String, Object> data = new HashMap<>();
            if (ticket != null) data.put("ticket", ticket);
            return data;
        }
    }

    private static final class Session {
        final WeakReference<Activity> activity;
        final Object owner, callback;
        final Bindings bindings;
        final Object networkLock = new Object();
        volatile HttpURLConnection connection;
        volatile Future<?> task;
        QrLoginDialog dialog;
        boolean handoff, closing;

        Session(Activity activity, Object owner, Object callback, Bindings bindings) {
            this.activity = new WeakReference<>(activity);
            this.owner = owner;
            this.callback = callback;
            this.bindings = bindings;
        }

        void show(Activity activity) {
            dialog = new QrLoginDialog(activity, this::refresh, this::close);
            dialog.setOnDismissListener(d -> { if (!closing && !handoff) close(); });
            dialog.setOnShowListener(d -> refresh());
            dialog.show();
        }

        boolean matches(int attempt) {
            return session == this && GATE.matches(attempt, callback);
        }
        boolean accepts(int attempt) {
            return session == this && GATE.accepts(attempt, callback, SystemClock.elapsedRealtime());
        }
        void stopNetwork() {
            Future<?> running = task;
            if (running != null) running.cancel(true);
            synchronized (networkLock) {
                if (connection != null) connection.disconnect();
                connection = null;
            }
        }
        void refresh() {
            if (session != this || closing || handoff || GATE.verifying()) return;
            int attempt = GATE.begin(callback, SystemClock.elapsedRealtime());
            if (attempt < 0) return;
            stopNetwork();
            dialog.loading();
            task = WORKER.submit(() -> fetchAndPoll(attempt));
        }
        void fetchAndPoll(int attempt) {
            String stage = "create";
            try {
                JSONObject data = QrLoginProtocol.data(post(bindings.fetch, bindings.request(null), attempt));
                String url = data.getString("url");
                String ticket = QrLoginProtocol.ticket(data);
                Bitmap bitmap = qrBitmap(url);
                MAIN.post(() -> {
                    if (!accepts(attempt)) return;
                    dialog.code(bitmap);
                });
                log("T4 app QR displayed");
                stage = "query";
                while (accepts(attempt)) {
                    Thread.sleep(2000);
                    if (!accepts(attempt)) break;
                    JSONObject response = QrLoginProtocol.data(post(bindings.query, bindings.request(ticket), attempt));
                    String state = QrLoginProtocol.state(response, bindings.passportAppId, bindings.clientType);
                    if ("Confirmed".equals(state)) {
                        log(QrLoginProtocol.schema(response));
                        QrLoginProtocol.Credentials credentials = QrLoginProtocol.credentials(
                                response, bindings.passportAppId, bindings.clientType);
                        MAIN.post(() -> verify(attempt, credentials));
                        return;
                    }
                    if ("Scanned".equals(state)) {
                        MAIN.post(() -> { if (accepts(attempt)) dialog.scanned(); });
                    } else if (!"Created".equals(state)) {
                        throw new QrLoginProtocol.Failure("二维码已失效或登录已取消，请刷新");
                    }
                }
                fail(attempt, "二维码已过期，请刷新");
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            } catch (QrLoginProtocol.Failure error) {
                log(stage + " rejected code=" + error.code);
                String message = error.getMessage();
                fail(attempt, message.contains("（T4-") ? message :
                        message + ("create".equals(stage) ? "（T4-C）" : "（T4-Q）"));
            } catch (Exception error) {
                if (matches(attempt)) {
                    log("request failed: " + error.getClass().getSimpleName());
                    fail(attempt, "二维码请求失败，请检查游戏网络后刷新");
                }
            }
        }
        JSONObject post(URI endpoint, HashMap<String, Object> body, int attempt) throws Exception {
            if (!accepts(attempt)) throw new InterruptedException();
            HttpURLConnection net = (HttpURLConnection) endpoint.toURL().openConnection();
            synchronized (networkLock) {
                if (!accepts(attempt)) { net.disconnect(); throw new InterruptedException(); }
                connection = net;
            }
            try {
                net.setInstanceFollowRedirects(false);
                net.setConnectTimeout(10000);
                net.setReadTimeout(10000);
                net.setRequestMethod("POST");
                for (Map.Entry<String, String> header : bindings.headers(body).entrySet())
                    net.setRequestProperty(header.getKey(), header.getValue());
                net.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                net.setRequestProperty("Accept", "application/json");
                // Use the same Gson defaults and map that RequestUtils signs.
                byte[] bytes = ((String) bindings.toJson.invoke(bindings.gson, body))
                        .getBytes(StandardCharsets.UTF_8);
                net.setDoOutput(true);
                net.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream stream = net.getOutputStream()) { stream.write(bytes); }
                int code = net.getResponseCode();
                if (code != 200) throw new QrLoginProtocol.Failure("二维码请求失败（HTTP " + code + "）");
                try (InputStream stream = net.getInputStream();
                     ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                    byte[] buffer = new byte[4096];
                    int count;
                    while ((count = stream.read(buffer)) != -1) {
                        if (output.size() + count > QrLoginProtocol.MAX_RESPONSE)
                            throw new QrLoginProtocol.Failure("二维码服务响应过大");
                        output.write(buffer, 0, count);
                    }
                    return new JSONObject(new String(output.toByteArray(), StandardCharsets.UTF_8));
                }
            } finally {
                net.disconnect();
                synchronized (networkLock) { if (connection == net) connection = null; }
            }
        }
        Bitmap qrBitmap(String content) throws Exception {
            Class<?> format = type("com.google.zxing.BarcodeFormat");
            Object qr = format.getField("QR_CODE").get(null);
            Object writer = type("com.google.zxing.qrcode.QRCodeWriter").getConstructor().newInstance();
            int size = 512;
            Object matrix = writer.getClass().getMethod("encode", String.class, format,
                    int.class, int.class).invoke(writer, content, qr, size, size);
            Method get = matrix.getClass().getMethod("get", int.class, int.class);
            int[] pixels = new int[size * size];
            for (int y = 0; y < size; y++)
                for (int x = 0; x < size; x++)
                    pixels[y * size + x] = Boolean.TRUE.equals(get.invoke(matrix, x, y)) ?
                            Color.BLACK : Color.WHITE;
            return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888);
        }
        void verify(int attempt, QrLoginProtocol.Credentials credentials) {
            try {
                if (!accepts(attempt) || GATE.verifying()) return;
                Activity current = activity.get();
                Object currentCallback = GameQrLogin.callback();
                if (!live(current) || manager != owner ||
                        !GATE.confirm(attempt, currentCallback, SystemClock.elapsedRealtime())) {
                    fail(attempt, "原登录界面已变化，请返回后重新打开二维码");
                    return;
                }
                dialog.verifying();
                final int accountId = credentials.accountId;
                final String mid = credentials.mid;
                Object callbackProxy = Proxy.newProxyInstance(loader, new Class<?>[]{bindings.callbackType},
                        (proxy, method, args) -> {
                            if (method.getDeclaringClass() == Object.class) {
                                if ("toString".equals(method.getName())) return "MihayouQrLoginCallback";
                                if ("hashCode".equals(method.getName())) return System.identityHashCode(proxy);
                                if ("equals".equals(method.getName())) return proxy == args[0];
                            }
                            if ("onSuccess".equals(method.getName())) {
                                Object account = args != null && args.length > 0 ? args[0] : null;
                                MAIN.post(() -> verified(attempt, accountId, mid, account));
                            } else if ("onFailed".equals(method.getName()) ||
                                    "onCancel".equals(method.getName()) || "onClose".equals(method.getName())) {
                                int code = args != null && args.length > 0 && args[0] instanceof Number ?
                                        ((Number) args[0]).intValue() : 0;
                                if (accepts(attempt)) {
                                    log("SDK PASSPORT_V2 " + method.getName() + " code=" + code);
                                    fail(attempt, QrLoginProtocol.sdkFailure(code,
                                            !"onFailed".equals(method.getName())));
                                }
                            }
                            return null;
                        });
                log("confirmed; submitting to original SDK PASSPORT_V2");
                bindings.sdk.verify(current, credentials, callbackProxy);
            } catch (Throwable error) {
                log("SDK handoff failed: " + error.getClass().getSimpleName());
                fail(attempt, "当前 SDK 无法接入扫码结果，请返回原登录");
            }
        }
        void verified(int attempt, int accountId, String mid, Object account) {
            try {
                if (!accepts(attempt)) return;
                if (!live(activity.get()) || manager != owner || GameQrLogin.callback() != callback) {
                    close();
                    return;
                }
                if (!bindings.sdk.matchesAccount(accountId, mid, account))
                    throw new QrLoginProtocol.Failure("原神返回的账号结果不匹配");
                Object accounts = instance("com.miHoYo.sdk.platform.module.passport.MDKAccountManager");
                Object first = accounts.getClass().getMethod("getFirstAccount", boolean.class)
                        .invoke(accounts, true);
                if (first == null || !Integer.toString(accountId).equals(call(first, "getUid")))
                    throw new QrLoginProtocol.Failure("原神当前选择的账号已变化");
                if (!GATE.continueLogin(attempt, callback, SystemClock.elapsedRealtime())) return;
                log("original SDK verified; continuing normal login");
                dialog.continuing();
                // SDK autoLogin handles loginCheck, real-person requirements,
                // the normal game callback, and closing its own login UI.
                handoff = true;
                owner.getClass().getMethod("autoLogin").invoke(owner);
                dialog.dismiss();
                removeEntry();
            } catch (Throwable error) {
                handoff = false;
                log("normal login continuation failed: " + error.getClass().getSimpleName());
                fail(attempt, "原神后续登录尚未完成，请返回原登录重试");
            }
        }
        void fail(int attempt, String message) {
            MAIN.post(() -> {
                if (!matches(attempt) || handoff) return;
                GATE.end();
                stopNetwork();
                if (dialog != null) dialog.failed(message);
                log("attempt ended");
            });
        }
        void close() {
            if (session != this) return;
            session = null;
            GATE.end();
            stopNetwork();
            closing = true;
            if (dialog != null) dialog.clearCode();
            if (dialog != null) dialog.dismiss();
            activity.clear();
            updateEntry();
        }
    }
}
