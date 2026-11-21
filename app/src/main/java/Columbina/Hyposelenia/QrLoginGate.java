package Columbina.Hyposelenia;

/** Main-thread lifecycle guard, also rejects stale asynchronous completions. */
final class QrLoginGate {
    private int generation;
    private Object callback;
    private long started;
    private boolean active, verifying, continued;

    synchronized int begin(Object owner, long now) {
        if (owner == null || verifying) return -1;
        generation++;
        callback = owner;
        started = now;
        active = true;
        continued = false;
        return generation;
    }

    synchronized boolean accepts(int attempt, Object owner, long now) {
        return matches(attempt, owner) && !continued &&
                now >= started && (verifying || now - started < QrLoginProtocol.LIFETIME_MS);
    }

    synchronized boolean matches(int attempt, Object owner) {
        return active && attempt == generation && owner != null && owner == callback;
    }

    synchronized boolean confirm(int attempt, Object owner, long now) {
        if (verifying || !accepts(attempt, owner, now)) return false;
        verifying = true;
        return true;
    }

    synchronized boolean verifying() { return active && verifying; }

    synchronized boolean continueLogin(int attempt, Object owner, long now) {
        if (!verifying || !accepts(attempt, owner, now)) return false;
        continued = true;
        return true;
    }

    synchronized void end() {
        generation++;
        callback = null;
        active = verifying = continued = false;
    }
}
