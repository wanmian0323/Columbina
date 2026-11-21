package Columbina.Hyposelenia;

import android.content.Context;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.PointerIcon;
import android.view.View;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;

/** Main-thread capture ownership; keyboard focus and Unity listeners stay intact. */
final class KeyboardMousePointer implements View.OnCapturedPointerListener {
    static final int READY = 0x7e4d4701, RECEIVER = 0x7e4d4702;
    interface Sink {
        int mode();
        void capture(boolean active, int status);
        void motion(float x, float y, float vertical, float horizontal, int buttons);
        void cancel();
    }
    private static final class Saved {
        PointerIcon original, applied;
        Saved(PointerIcon original) { this.original = original; }
    }
    private final IdentityHashMap<View, Saved> saved = new IdentityHashMap<>();
    private final IdentityHashMap<View, Boolean> releasing = new IdentityHashMap<>();
    private final PointerIcon hidden, arrow;
    private final Sink sink;
    private View root;
    private View gameOwner;
    private int desired;
    private int heldButtons;
    private long requestedAt;
    private boolean requested;

    KeyboardMousePointer(Context context, Sink sink) {
        this.sink = sink;
        hidden = PointerIcon.getSystemIcon(context, PointerIcon.TYPE_NULL);
        arrow = PointerIcon.getSystemIcon(context, PointerIcon.TYPE_ARROW);
    }
    private static boolean equal(PointerIcon a, PointerIcon b) {
        return a == b || (a != null && a.equals(b));
    }
    private static void restore(View view, Saved value) {
        if (equal(view.getPointerIcon(), value.applied))
            view.setPointerIcon(value.original);
    }
    void clear() {
        desired = 0;
        gameOwner = null;
        releaseCapture();
        for (Map.Entry<View, Saved> entry : saved.entrySet())
            restore(entry.getKey(), entry.getValue());
        saved.clear();
    }
    private void finishRelease(View view) {
        if (!view.hasPointerCapture() || !view.isAttachedToWindow() ||
                view.getTag(RECEIVER) != this) {
            if (view.getTag(RECEIVER) == this) view.setTag(RECEIVER, null);
            releasing.remove(view);
        }
    }
    private void releaseCapture() {
        View previous = root;
        boolean owned = requested;
        if (heldButtons != 0) sink.cancel();
        heldButtons = 0;
        root = null; requested = false; requestedAt = 0;
        sink.capture(false, 0);
        if (previous != null) {
            boolean receiverOwned = previous.getTag(RECEIVER) == this;
            // Release even an asynchronous request that has not been granted yet.
            if (owned && receiverOwned) {
                // Keep swallowing relative events until the OS confirms release.
                releasing.put(previous, Boolean.TRUE);
                previous.releasePointerCapture();
                finishRelease(previous);
            } else if (receiverOwned) previous.setTag(RECEIVER, null);
        }
    }
    private boolean validRoot() {
        return root != null && root.isAttachedToWindow() && root.hasWindowFocus() &&
                root.findFocus() != null && root.getTag(RECEIVER) == this;
    }
    private boolean capture(View game) {
        View next = game.getRootView();
        if (next != root) releaseCapture();
        if (!Boolean.TRUE.equals(next.getTag(READY)) ||
                !next.hasWindowFocus() || next.findFocus() == null) {
            releaseCapture(); sink.capture(false, 3); return false;
        }
        if (root == null) {
            if (releasing.containsKey(next)) {
                finishRelease(next);
                if (releasing.containsKey(next)) { sink.capture(false, 1); return false; }
            }
            // Never take over capture or a receiver owned by another component.
            if (next.hasPointerCapture() || next.getTag(RECEIVER) != null) {
                sink.capture(false, 3); return false;
            }
            root = next; root.setTag(RECEIVER, this);
        }
        if (!validRoot()) {
            releaseCapture(); sink.capture(false, 3); return false;
        }
        if (!root.hasPointerCapture()) {
            sink.capture(false, 1);
            long now = SystemClock.uptimeMillis();
            if (!requested || now - requestedAt >= 500) {
                requested = true; requestedAt = now;
                root.requestPointerCapture();
            }
        }
        boolean active = root != null && root.hasPointerCapture();
        sink.capture(active, active ? 2 : 1);
        return active;
    }
    @Override public boolean onCapturedPointer(View view, MotionEvent event) {
        if (releasing.containsKey(view)) {
            finishRelease(view);
            return event != null;
        }
        if (view != root) return false;
        int mode = sink.mode();
        if ((desired != 2 && desired != 3) || (mode != 2 && mode != 3) || !validRoot()) {
            releaseCapture();
            return event != null; // Last relative event must never reach absolute input.
        }
        if (!root.hasPointerCapture()) {
            if (heldButtons != 0) {
                sink.cancel();
                heldButtons = 0;
            }
            sink.capture(false, 1);
            return event != null;
        }
        sink.capture(true, 2);
        if (event == null) return false; // Capture grant/loss notification.
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_CANCEL) {
            sink.cancel();
            heldButtons = 0;
            releaseCapture(); return true;
        }
        if (SystemClock.uptimeMillis() - event.getEventTime() >= 250) return true;
        float x = 0, y = 0, vertical = 0, horizontal = 0;
        if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_HOVER_MOVE) {
            // Captured mouse X/Y are deltas. Touchpad X/Y can still be absolute;
            // accept only its explicit relative axes, never absolute coordinates.
            boolean relative = event.isFromSource(InputDevice.SOURCE_MOUSE_RELATIVE);
            for (int i = 0; i < event.getHistorySize(); i++) {
                x += relative ? event.getHistoricalX(i) :
                        event.getHistoricalAxisValue(MotionEvent.AXIS_RELATIVE_X, i);
                y += relative ? event.getHistoricalY(i) :
                        event.getHistoricalAxisValue(MotionEvent.AXIS_RELATIVE_Y, i);
            }
            x += relative ? event.getX() : event.getAxisValue(MotionEvent.AXIS_RELATIVE_X);
            y += relative ? event.getY() : event.getAxisValue(MotionEvent.AXIS_RELATIVE_Y);
        } else if (action == MotionEvent.ACTION_SCROLL) {
            vertical = event.getAxisValue(MotionEvent.AXIS_VSCROLL);
            horizontal = event.getAxisValue(MotionEvent.AXIS_HSCROLL);
        }
        int androidButtons = event.getButtonState();
        if (action == MotionEvent.ACTION_BUTTON_PRESS)
            heldButtons = androidButtons | event.getActionButton();
        else if (action == MotionEvent.ACTION_BUTTON_RELEASE)
            heldButtons = (heldButtons | androidButtons) & ~event.getActionButton();
        else if (action == MotionEvent.ACTION_DOWN)
            heldButtons = androidButtons | MotionEvent.BUTTON_PRIMARY;
        else if (action == MotionEvent.ACTION_UP)
            heldButtons = androidButtons & ~MotionEvent.BUTTON_PRIMARY;
        else
            // Captured-pointer MOVE/HOVER snapshots can omit button bits.
            // Releases have their own action edge, so retain the ledger here.
            heldButtons |= androidButtons;
        int buttons = 0;
        androidButtons = heldButtons;
        if ((androidButtons & MotionEvent.BUTTON_PRIMARY) != 0) buttons |= 1;
        if ((androidButtons & MotionEvent.BUTTON_SECONDARY) != 0) buttons |= 2;
        if ((androidButtons & MotionEvent.BUTTON_TERTIARY) != 0) buttons |= 4;
        if ((androidButtons & MotionEvent.BUTTON_BACK) != 0) buttons |= 8;
        if ((androidButtons & MotionEvent.BUTTON_FORWARD) != 0) buttons |= 16;
        sink.motion(x, y, vertical, horizontal, buttons);
        return true;
    }
    void update(View game, View overlay, int mode) {
        if (mode == 0 || game == null ||
                !game.isAttachedToWindow() || (overlay != null && !overlay.isAttachedToWindow())) {
            clear();
            return;
        }
        if (game != gameOwner) { releaseCapture(); gameOwner = game; }
        desired = mode;
        boolean active = false;
        if (mode == 2 || mode == 3) active = capture(game); else releaseCapture();
        // Surface replacement must release the old View before claiming the new one.
        Iterator<Map.Entry<View, Saved>> iterator = saved.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<View, Saved> entry = iterator.next();
            if (entry.getKey() != game && entry.getKey() != overlay) {
                restore(entry.getKey(), entry.getValue());
                iterator.remove();
            }
        }
        // Hide only after Android grants real capture, never just hide an
        // unconfined pointer while continuing to send absolute input to Unity.
        PointerIcon desired = active ? hidden : arrow;
        for (View view : new View[] {game, overlay}) {
            if (view == null) continue;
            PointerIcon current = view.getPointerIcon();
            Saved value = saved.get(view);
            if (value == null) {
                value = new Saved(current);
                saved.put(view, value);
            } else if (!equal(current, value.applied)) {
                // Retain a later icon set by Unity instead of a stale snapshot.
                value.original = current;
            }
            if (!equal(current, desired)) view.setPointerIcon(desired);
            value.applied = desired;
        }
    }
}
