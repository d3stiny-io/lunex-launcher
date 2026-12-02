package org.lwjgl.glfw;

/**
 * Android-side half of the PojavLauncher input bridge, loaded in the app's own VM.
 *
 * libpojavexec treats the first VM that loads it as the Android VM: it looks up the
 * static callbacks below by name and registers the nativeSend* methods on this class.
 * The game's JVM has its own class with the same name (from the GLFW jar).
 */
public final class CallbackBridge {
    public static final int CLIPBOARD_COPY = 2000;
    public static final int CLIPBOARD_PASTE = 2001;

    /** Told when the game grabs or releases the mouse (in-game versus menus). */
    public interface GrabListener {
        void onGrabStateChanged(boolean grabbing);
    }

    private static volatile GrabListener grabListener;
    private static volatile boolean grabbing;
    private static volatile String clipboard = "";

    static {
        System.loadLibrary("pojavexec");
    }

    private CallbackBridge() {}

    public static void setGrabListener(GrabListener listener) {
        grabListener = listener;
    }

    public static boolean isGrabbing() {
        return grabbing;
    }

    // Called from native code. The names and signatures are looked up in JNI_OnLoad.

    public static String accessAndroidClipboard(int type, String contentToCopy) {
        if (type == CLIPBOARD_COPY && contentToCopy != null) clipboard = contentToCopy;
        return type == CLIPBOARD_PASTE ? clipboard : null;
    }

    public static void onGrabStateChanged(boolean isGrabbing) {
        grabbing = isGrabbing;
        GrabListener listener = grabListener;
        if (listener != null) listener.onGrabStateChanged(isGrabbing);
    }

    public static void onDirectInputEnable() {}

    // Registered by input_bridge_v3.c.

    public static native void nativeSetUseInputStackQueue(boolean useInputStackQueue);

    public static native boolean nativeSendChar(char codepoint);

    public static native boolean nativeSendCharMods(char codepoint, int mods);

    public static native void nativeSendKey(int key, int scancode, int action, int mods);

    public static native void nativeSendCursorPos(float x, float y);

    public static native void nativeSendMouseButton(int button, int action, int mods);

    public static native void nativeSendScroll(double xoffset, double yoffset);

    public static native void nativeSendScreenSize(int width, int height);
}
