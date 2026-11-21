package Columbina.Hyposelenia;

/** Confined virtual mouse position for the Tab wheel and M map. */
final class WheelPointer {
    private float width, height;
    float x, y;
    boolean active;
    void clear() { active = false; }
    boolean start(int w, int h) {
        if (w <= 0 || h <= 0) { clear(); return false; }
        if (!active || width != w || height != h) {
            width = w; height = h;
            x = width / 2f; y = height / 2f;
        }
        active = true;
        return true;
    }
    boolean move(float dx, float dy, float sensitivity) {
        if (!active || !Float.isFinite(dx) || !Float.isFinite(dy) ||
                !Float.isFinite(sensitivity) || Math.abs(dx) > 4096 || Math.abs(dy) > 4096)
            return false;
        float scale = Math.max(0f, Math.min(100f, sensitivity));
        x = Math.max(0f, Math.min(width - 1f, x + dx * scale));
        y = Math.max(0f, Math.min(height - 1f, y + dy * scale));
        return true;
    }
}
