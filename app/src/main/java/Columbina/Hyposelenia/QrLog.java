package Columbina.Hyposelenia;

import android.content.Context;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/** Bounded stage-only diagnostics in game-private storage; no account/QR values. */
final class QrLog {
    static synchronized void append(Context context, String message) {
        try {
            File directory = new File(context.getFilesDir(), "mihayou-qr-login");
            if (!directory.isDirectory() && !directory.mkdirs()) return;
            File file = new File(directory, "qr-login.log");
            try (FileOutputStream stream = new FileOutputStream(file, file.length() < 65536)) {
                stream.write((System.currentTimeMillis() + " " + message + "\n")
                        .getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {
            // Diagnostics must never interfere with the game's login.
        }
    }
}
