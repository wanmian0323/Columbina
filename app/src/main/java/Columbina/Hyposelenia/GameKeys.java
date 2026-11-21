package Columbina.Hyposelenia;

import android.view.KeyEvent;
import java.util.HashMap;

/** Own only physical Escape/Back, Return and Tab while gameplay accepts keys. */
final class GameKeys {
    interface Sink { boolean keys(int mask); }
    private final HashMap<Long, Integer> held = new HashMap<>();
    private final Sink sink;
    GameKeys(Sink sink) { this.sink = sink; }

    static int bit(int code) {
        if (code == KeyEvent.KEYCODE_ESCAPE || code == KeyEvent.KEYCODE_BACK) return 1;
        if (code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER) return 2;
        return code == KeyEvent.KEYCODE_TAB ? 4 : 0;
    }
    int mask() {
        int result = 0;
        for (int value : held.values()) result |= value;
        return result;
    }
    void clear() { held.clear(); sink.keys(0); }

    boolean event(KeyEvent event, boolean accepts) {
        if (event == null || bit(event.getKeyCode()) == 0) return false;
        // Some Android keyboard firmwares expose the physical Esc key as Back.
        // Never take the virtual/system Back key or a soft-keyboard event.
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK && event.getDeviceId() <= 0)
            return false;
        long id = ((long) event.getDeviceId() << 32) | (event.getKeyCode() & 0xffffffffL);
        boolean owned = held.containsKey(id);
        if (event.getAction() == KeyEvent.ACTION_UP) {
            if (!owned) return false;
            held.remove(id);
            sink.keys(mask());
            return true;
        }
        if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
        if (owned) return true; // OS repeats are not additional presses.
        if (!accepts || event.getRepeatCount() != 0 ||
                (event.getFlags() & KeyEvent.FLAG_SOFT_KEYBOARD) != 0) return false;
        held.put(id, bit(event.getKeyCode()));
        if (sink.keys(mask())) return true;
        held.remove(id);
        return false;
    }
}
