package pro.d3stiny.lunex;

import android.content.Context;
import android.system.Os;
import android.util.DisplayMetrics;
import java.io.File;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Sets up the Android half of the PojavLauncher bridge in the `:game` process.
 *
 * Order matters: libpojavexec must be loaded by this app VM first, because the first VM that
 * loads it is treated as the Android VM. The game's JVM loads it second.
 */
public final class GameBridge {
    private static final CountDownLatch WINDOW = new CountDownLatch(1);
    private static boolean prepared;

    private GameBridge() {}

    /** Sets the renderer environment and loads the bridge in this VM. Safe to call twice. */
    public static synchronized void prepare(Context app) throws Exception {
        // The game runs in its own process, where the launcher's startup code has not run.
        // Without this, the saved settings and controls cannot be read and defaults are used.
        AppPaths.INSTANCE.init(app);
        if (prepared) return;
        String nativeDir = app.getApplicationInfo().nativeLibraryDir;
        File home = homeDir(app);
        if (!home.isDirectory() && !home.mkdirs()) {
            throw new IllegalStateException("Cannot create " + home);
        }
        setenv("POJAV_NATIVEDIR", nativeDir);
        // The native bridge appends its messages here (Android/data/<app>/files/logs/native.log).
        File ext = app.getExternalFilesDir(null);
        if (ext != null) {
            File logs = new File(ext, "logs");
            logs.mkdirs();
            File nativeLog = new File(logs, "native.log");
            nativeLog.delete();
            setenv("LUNEX_NATIVE_LOG", nativeLog.getAbsolutePath());
        }
        setenv("HOME", home.getAbsolutePath());
        setenv("TMPDIR", app.getCacheDir().getAbsolutePath());
        // GL4ES translates the game's desktop OpenGL to OpenGL ES 2.
        setenv("POJAV_RENDERER", "opengles2");
        setenv("LIBGL_ES", "2");
        setenv("FORCE_VSYNC", "false");
        setenv("LIBGL_MIPMAP", "3");
        setenv("LIBGL_NOERROR", "1");
        // Diagnostics: gl4es logs each GL entry point it resolves. Slow, so only when asked.
        if (AppSettings.INSTANCE.load().getDebugLogging()) setenv("LIBGL_DEBUG", "1");
        setenv("LIBGL_NOINTOVLHACK", "1");
        setenv("LIBGL_NORMALIZE", "1");
        String ld = Os.getenv("LD_LIBRARY_PATH");
        setenv("LD_LIBRARY_PATH", ld == null || ld.isEmpty() ? nativeDir : nativeDir + ":" + ld);
        // Loading the class loads libpojavexec in this VM.
        Class.forName("org.lwjgl.glfw.CallbackBridge");
        prepared = true;
    }

    private static void setenv(String name, String value) throws Exception {
        Os.setenv(name, value, true);
    }

    private static File homeDir(Context app) {
        return new File(AppPaths.INSTANCE.getFiles(), "game-home");
    }

    /** The game's own resolution: the screen, capped in height by the Settings screen, landscape. */
    public static int[] gameSize(Context context) {
        DisplayMetrics dm = context.getResources().getDisplayMetrics();
        int maxHeight = AppSettings.INSTANCE.load().getGameHeight();
        int w = Math.max(dm.widthPixels, dm.heightPixels);
        int h = Math.min(dm.widthPixels, dm.heightPixels);
        if (h > maxHeight) {
            w = Math.round(w * (maxHeight / (float) h));
            h = maxHeight;
        }
        return new int[] {w & ~1, h & ~1};
    }

    /** JVM options the renderer and the GLFW classes need. */
    public static String[] jvmArgs(Context app) {
        int[] size = gameSize(app);
        boolean debug = AppSettings.INSTANCE.load().getDebugLogging();
        java.util.List<String> args = new java.util.ArrayList<>(java.util.Arrays.asList(
            "-Dorg.lwjgl.opengl.libname=libgl4es_114.so",
            // The Mojang LWJGL build has no arm64 jemalloc, so use the system allocator.
            "-Dorg.lwjgl.system.allocator=system",
            // LWJGL checks each native library against a bundled hash. The natives in the APK
            // do not match that hash, so the check only prints a false warning. Skip it.
            "-Dorg.lwjgl.util.NoChecks=true",
            "-Dglfwstub.windowWidth=" + size[0],
            "-Dglfwstub.windowHeight=" + size[1],
            "-Dglfwstub.initEgl=false",
            "-Duser.home=" + homeDir(app).getAbsolutePath(),
            "-Djava.io.tmpdir=" + app.getCacheDir().getAbsolutePath(),
            "-Dos.name=Linux",
            "-Dlog4j2.formatMsgNoLookups=true",
            "-Djdk.lang.Process.launchMechanism=FORK"));
        if (debug) {
            // Diagnostics: LWJGL logs which jar and native library each class comes from.
            args.add("-Dorg.lwjgl.util.Debug=true");
            args.add("-Dorg.lwjgl.util.DebugLoader=true");
        }
        return args.toArray(new String[0]);
    }

    /** Called when the game surface exists. */
    public static void windowReady() {
        WINDOW.countDown();
    }

    /** Waits for the game surface, so the game does not start without a window. */
    public static boolean awaitWindow(long millis) throws InterruptedException {
        return WINDOW.await(millis, TimeUnit.MILLISECONDS);
    }
}
