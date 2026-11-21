package Columbina.Hyposelenia;

import android.app.Activity;
import android.graphics.PixelFormat;
import android.opengl.GLSurfaceView;
import android.opengl.GLES20;
import android.os.Handler;
import android.os.Looper;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.widget.FrameLayout;
import android.widget.Toast;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;
import de.robv.android.xposed.XposedBridge;

/** In-process Dear ImGui surface. Only its actual window receives touch input. */
final class GameMenu extends GLSurfaceView implements GLSurfaceView.Renderer {
    interface Listener {
        void options(InputSettings value);
        void interaction();
    }
    private final Activity activity;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile float[] values;
    private volatile boolean opened, paused, disposed, failed;
    private volatile String status = "正在加载优化组件…";
    private volatile float left, top, right, bottom;
    // Only accessed by the GLSurfaceView render thread.
    private long nativeMenu, lastFrame;
    private float nativeScale;
    private long appliedRevision = -1;
    private int finger = -1;
    private boolean dragging;
    private InputSettings pendingSave;
    private final Runnable save = this::savePending;
    private void savePending() {
        if (pendingSave != null) {
            GameSettings.save(activity, pendingSave, success -> {
                if (!success && !disposed)
                    Toast.makeText(activity, "局内设置保存失败，本次选择仍生效", Toast.LENGTH_LONG).show();
            });
            pendingSave = null;
        }
    }
    private final Runnable redraw = new Runnable() {
        @Override public void run() {
            if (paused || disposed || failed) return;
            requestRender();
            main.postDelayed(this, opened ? 16 : 100);
        }
    };

    GameMenu(Activity activity, Listener listener) {
        super(activity);
        this.activity = activity;
        this.listener = listener;
        setEGLContextClientVersion(3);
        setEGLConfigChooser(8, 8, 8, 8, 0, 0);
        getHolder().setFormat(PixelFormat.TRANSLUCENT);
        setZOrderOnTop(true);
        setPreserveEGLContextOnPause(true);
        setFocusable(false);
        setFocusableInTouchMode(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setRenderer(this);
        setRenderMode(RENDERMODE_WHEN_DIRTY);
        main.post(redraw);
    }

    void options(InputSettings settings) {
        float[] snapshot = settings.menuValues();
        values = snapshot;
        queueEvent(() -> {
            if (nativeMenu != 0) InputNative.menuConfigure(nativeMenu, snapshot);
        });
        requestRender();
    }

    void status(String text) { status = text; }
    boolean isOpen() { return opened; }

    void open(boolean value) {
        if (disposed) return;
        opened = value;
        listener.interaction();
        queueEvent(() -> {
            if (nativeMenu != 0) InputNative.menuOpen(nativeMenu, value);
        });
        requestRender();
    }

    void pauseMenu() {
        if (paused) return;
        paused = true;
        opened = false;
        dragging = false;
        finger = -1;
        main.removeCallbacks(redraw);
        queueEvent(() -> {
            if (nativeMenu != 0) {
                InputNative.menuInput(nativeMenu, MotionEvent.ACTION_CANCEL, 0, 0, 0, false);
                InputNative.menuOpen(nativeMenu, false);
            }
        });
        save.run();
        super.onPause();
    }

    void resumeMenu() {
        if (!paused || disposed) return;
        paused = false;
        super.onResume();
        main.removeCallbacks(redraw);
        main.post(redraw);
    }

    void disposeMenu() {
        if (disposed) return;
        // Resume the private render thread to run cleanup with its own context.
        if (paused) resumeMenu();
        disposed = true;
        opened = false;
        main.removeCallbacks(redraw);
        main.removeCallbacks(save);
        save.run();
        queueEvent(() -> {
            if (nativeMenu != 0) {
                InputNative.menuDestroy(nativeMenu);
                nativeMenu = 0;
            }
        });
        super.onPause();
        if (getParent() instanceof FrameLayout) ((FrameLayout) getParent()).removeView(this);
    }

    @Override public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        // The previous EGL context may have been lost while in the background.
        if (nativeMenu != 0) {
            InputNative.menuDestroy(nativeMenu);
            nativeMenu = 0;
        }
        lastFrame = 0;
        main.post(() -> appliedRevision = -1);
    }

    @Override public void onSurfaceChanged(GL10 gl, int width, int height) {
        requestRender();
    }

    @Override public void onDrawFrame(GL10 gl) {
        GLES20.glClearColor(0, 0, 0, 0);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        if (disposed || failed || !InputNative.available() || values == null) return;
        try {
            float scale = Math.max(.75f, Math.min(getResources().getDisplayMetrics().density,
                    Math.min(getWidth() / 420f, getHeight() / 340f)));
            if (nativeMenu != 0 && Math.abs(scale - nativeScale) > .01f) {
                InputNative.menuDestroy(nativeMenu);
                nativeMenu = 0;
            }
            if (nativeMenu == 0) {
                nativeMenu = InputNative.menuCreate(scale);
                nativeScale = scale;
                if (nativeMenu == 0) throw new IllegalStateException("ImGui init");
                InputNative.menuConfigure(nativeMenu, values);
                InputNative.menuOpen(nativeMenu, opened);
            }
            long now = System.nanoTime();
            float delta = lastFrame == 0 ? 1f / 60f : (now - lastFrame) / 1_000_000_000f;
            lastFrame = now;
            float[] snapshot = InputNative.menuRender(nativeMenu, getWidth(), getHeight(), delta, status);
            if (snapshot != null) main.post(() -> receive(snapshot));
        } catch (Throwable error) {
            failed = true;
            main.post(() -> {
                opened = false;
                listener.interaction();
                Toast.makeText(activity, "局内菜单初始化失败，请重启游戏并查看模块日志",
                        Toast.LENGTH_LONG).show();
            });
            XposedBridge.log("Mihayou menu: renderer unavailable " + error.getClass().getSimpleName());
        }
    }

    private void receive(float[] snapshot) {
        final int count = InputSettings.MENU_VALUE_COUNT;
        if (disposed || paused || snapshot.length < count + 5) return;
        left = snapshot[count + 1]; top = snapshot[count + 2];
        right = snapshot[count + 3]; bottom = snapshot[count + 4];
        boolean nowOpen = snapshot[count] != 0;
        if (nowOpen != opened) {
            opened = nowOpen;
            listener.interaction();
        }
        long revision = (long) snapshot[0];
        if (revision != appliedRevision) {
            appliedRevision = revision;
            InputSettings settings = new InputSettings(snapshot);
            values = settings.menuValues();
            listener.options(settings);
            pendingSave = settings;
            main.removeCallbacks(save);
            main.postDelayed(save, 400);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (disposed || paused || failed || values == null) return false;
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            if (!inside(event.getX(), event.getY())) return false;
            finger = event.getPointerId(0);
            dragging = true;
            listener.interaction();
        }
        if (!dragging) return false;
        int index = event.findPointerIndex(finger);
        if (action == MotionEvent.ACTION_POINTER_UP) {
            if (event.getPointerId(event.getActionIndex()) != finger) return true;
            action = MotionEvent.ACTION_UP;
            index = event.getActionIndex();
        } else if (action == MotionEvent.ACTION_POINTER_DOWN) return true;
        if (index < 0) action = MotionEvent.ACTION_CANCEL;
        float x = index >= 0 ? event.getX(index) : 0;
        float y = index >= 0 ? event.getY(index) : 0;
        send(action, x, y, 0, event.isFromSource(InputDevice.SOURCE_MOUSE));
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            dragging = false;
            finger = -1;
        }
        return true;
    }

    @Override public boolean onGenericMotionEvent(MotionEvent event) {
        if (disposed || paused || failed || !inside(event.getX(), event.getY())) return false;
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_HOVER_MOVE || action == MotionEvent.ACTION_HOVER_ENTER ||
                action == MotionEvent.ACTION_HOVER_EXIT || action == MotionEvent.ACTION_SCROLL) {
            send(action, event.getX(), event.getY(), event.getAxisValue(MotionEvent.AXIS_VSCROLL), true);
            return true;
        }
        return false;
    }

    private boolean inside(float x, float y) {
        return right > left && bottom > top && x >= left && x <= right && y >= top && y <= bottom;
    }
    private void send(int action, float x, float y, float scroll, boolean mouse) {
        queueEvent(() -> {
            if (nativeMenu != 0) InputNative.menuInput(nativeMenu, action, x, y, scroll, mouse);
        });
        requestRender();
    }
}
