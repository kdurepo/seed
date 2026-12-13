package app.s.wear;

import android.app.Application;
import android.content.Context;

import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Records any crash to files/last_crash.txt so the next launch opens a safe screen that shows it. */
public final class SApp extends Application {
    @Override public void onCreate() {
        super.onCreate();
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            record(this, t.getName(), e);
            if (prev != null) prev.uncaughtException(t, e);
        });
    }

    static File crashFile(Context c) { return new File(c.getFilesDir(), "last_crash.txt"); }

    static void record(Context c, String where, Throwable e) {
        try {
            StringWriter w = new StringWriter();
            e.printStackTrace(new PrintWriter(w));
            String s = "S " + BuildConfigInfo.version(c) + " · " + android.os.Build.MODEL + " · API " + android.os.Build.VERSION.SDK_INT + " · " + where + "\n" + w;
            Files.write(crashFile(c).toPath(), s.getBytes(StandardCharsets.UTF_8));
        } catch (Throwable ignored) {}
    }

    static String lastCrash(Context c) {
        try { File f = crashFile(c); return f.exists() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : null; } catch (Throwable e) { return null; }
    }

    static void clearCrash(Context c) { crashFile(c).delete(); }

    static final class BuildConfigInfo {
        static String version(Context c) { try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; } catch (Throwable e) { return "?"; } }
    }
}
