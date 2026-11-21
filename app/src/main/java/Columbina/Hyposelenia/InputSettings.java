package Columbina.Hyposelenia;

import android.content.SharedPreferences;

/** Validated options shared by the native menu and the optimization runtime. */
final class InputSettings {
    static final int MENU_VALUE_COUNT = 13;
    static final String ENABLED = "enabled", SENSITIVITY = "sensitivity";
    static final String FOV_ENABLED = "fov_enabled", FOV = "fov";
    static final String FPS_ENABLED = "fps_enabled", FPS = "fps", REVISION = "revision";
    static final String PAIMON_FOLLOW = "paimon_follow";
    static final String DISABLE_FOG = "disable_fog";
    static final String DISABLE_EVENT_CAMERA = "disable_event_camera";
    static final String HIDE_UID = "hide_uid";
    static final String HIDE_PROFILE_UID = "hide_profile_uid";
    static final String INSTANT_TRANSMIT = "instant_transmit";
    final boolean enabled;
    final float sensitivity;
    final boolean fovEnabled;
    final float fov;
    final boolean fpsEnabled;
    final int fps;
    final boolean paimonFollow;
    final boolean disableFog;
    final boolean disableEventCamera;
    final boolean hideUid;
    final boolean hideProfileUid;
    final boolean instantTransmit;
    final long revision;

    InputSettings(SharedPreferences prefs) {
        enabled = bool(prefs, ENABLED, false);
        float speed = decimal(prefs, SENSITIVITY, 1f);
        sensitivity = Float.isFinite(speed) ? Math.max(0f, Math.min(100f, speed)) : 1f;
        fovEnabled = bool(prefs, FOV_ENABLED, false);
        float angle = decimal(prefs, FOV, 75f);
        fov = Float.isFinite(angle) ? Math.max(30f, Math.min(120f, angle)) : 75f;
        fpsEnabled = bool(prefs, FPS_ENABLED, false);
        fps = Math.max(30, Math.min(165, integer(prefs, FPS, 165)));
        paimonFollow = bool(prefs, PAIMON_FOLLOW, false);
        disableFog = bool(prefs, DISABLE_FOG, false);
        disableEventCamera = bool(prefs, DISABLE_EVENT_CAMERA, false);
        hideUid = bool(prefs, HIDE_UID, false);
        hideProfileUid = bool(prefs, HIDE_PROFILE_UID, false);
        instantTransmit = bool(prefs, INSTANT_TRANSMIT, false);
        revision = Math.max(0, number(prefs, REVISION, 0));
    }

    /** Revision, then twelve option values; old twelve-float settings remain readable. */
    InputSettings(float[] values) {
        if (values == null || values.length < 12) throw new IllegalArgumentException("menu snapshot");
        revision = Math.max(0L, (long) values[0]);
        enabled = selected(values[1]);
        sensitivity = Float.isFinite(values[2]) ? Math.max(0f, Math.min(100f, values[2])) : 1f;
        fovEnabled = selected(values[3]);
        fov = Float.isFinite(values[4]) ? Math.max(30f, Math.min(120f, values[4])) : 75f;
        fpsEnabled = selected(values[5]);
        fps = Math.max(30, Math.min(165, Float.isFinite(values[6]) ? Math.round(values[6]) : 165));
        paimonFollow = selected(values[7]);
        disableFog = selected(values[8]);
        disableEventCamera = selected(values[9]);
        hideUid = selected(values[10]);
        hideProfileUid = selected(values[11]);
        instantTransmit = values.length >= MENU_VALUE_COUNT && selected(values[12]);
    }

    float[] menuValues() {
        return new float[]{0, enabled ? 1 : 0, sensitivity, fovEnabled ? 1 : 0, fov,
                fpsEnabled ? 1 : 0, fps, paimonFollow ? 1 : 0, disableFog ? 1 : 0,
                disableEventCamera ? 1 : 0, hideUid ? 1 : 0, hideProfileUid ? 1 : 0,
                instantTransmit ? 1 : 0};
    }

    private static boolean selected(float value) { return Float.isFinite(value) && value > .5f; }

    static boolean save(SharedPreferences prefs, boolean enabled, float sensitivity,
                        boolean fovEnabled, float fov, boolean fpsEnabled, int fps,
                        boolean paimonFollow, boolean disableFog,
                        boolean disableEventCamera, boolean hideUid,
                        boolean hideProfileUid, boolean instantTransmit) {
        long revision = new InputSettings(prefs).revision;
        return prefs.edit().putBoolean(ENABLED, enabled)
                .putFloat(SENSITIVITY, Float.isFinite(sensitivity) ?
                        Math.max(0f, Math.min(100f, sensitivity)) : 1f)
                .putBoolean(FOV_ENABLED, fovEnabled)
                .putFloat(FOV, Float.isFinite(fov) ? Math.max(30f, Math.min(120f, fov)) : 75f)
                .putBoolean(FPS_ENABLED, fpsEnabled)
                .putInt(FPS, Math.max(30, Math.min(165, fps)))
                .putBoolean(PAIMON_FOLLOW, paimonFollow)
                .putBoolean(DISABLE_FOG, disableFog)
                .putBoolean(DISABLE_EVENT_CAMERA, disableEventCamera)
                .putBoolean(HIDE_UID, hideUid)
                .putBoolean(HIDE_PROFILE_UID, hideProfileUid)
                .putBoolean(INSTANT_TRANSMIT, instantTransmit)
                .putLong(REVISION, revision + 1).commit();
    }

    private static boolean bool(SharedPreferences prefs, String key, boolean fallback) {
        try { return prefs.getBoolean(key, fallback); }
        catch (RuntimeException ignored) { return fallback; }
    }
    private static float decimal(SharedPreferences prefs, String key, float fallback) {
        try { return prefs.getFloat(key, fallback); }
        catch (RuntimeException ignored) { return fallback; }
    }
    private static int integer(SharedPreferences prefs, String key, int fallback) {
        try { return prefs.getInt(key, fallback); }
        catch (RuntimeException ignored) { return fallback; }
    }
    private static long number(SharedPreferences prefs, String key, long fallback) {
        try { return prefs.getLong(key, fallback); }
        catch (RuntimeException ignored) { return fallback; }
    }
}
