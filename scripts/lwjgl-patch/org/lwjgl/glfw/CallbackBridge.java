package org.lwjgl.glfw;

import java.nio.ByteBuffer;

/**
 * JRE-side input bridge for Lunex. Base: PojavLauncher jre_lwjgl3glfw CallbackBridge.
 * Adds the natives that PojavLauncher's input_bridge_v3.c registers on this class
 * (nativeSetUseInputStackQueue and the nativeSend* family), which the older base lacked.
 * Java 8 compatible, no Android classes.
 */
public class CallbackBridge {
    public static final int CLIPBOARD_COPY = 2000;
    public static final int CLIPBOARD_PASTE = 2001;

    public static final int EVENT_TYPE_CHAR = 1000;
    public static final int EVENT_TYPE_CHAR_MODS = 1001;
    public static final int EVENT_TYPE_CURSOR_ENTER = 1002;
    public static final int EVENT_TYPE_CURSOR_POS = 1003;
    public static final int EVENT_TYPE_FRAMEBUFFER_SIZE = 1004;
    public static final int EVENT_TYPE_KEY = 1005;
    public static final int EVENT_TYPE_MOUSE_BUTTON = 1006;
    public static final int EVENT_TYPE_SCROLL = 1007;
    public static final int EVENT_TYPE_WINDOW_SIZE = 1008;

    public static final int ANDROID_TYPE_GRAB_STATE = 0;

    public static final boolean INPUT_DEBUG_ENABLED;

    public static boolean sGamepadDirectEnabled;

    static {
        INPUT_DEBUG_ENABLED = Boolean.parseBoolean(System.getProperty("glfwstub.debugInput", "false"));
    }

    public static void enableGamepadDirectInput() {
        if (sGamepadDirectEnabled) return;
        sGamepadDirectEnabled = nativeEnableGamepadDirectInput();
    }

    public static void sendData(int type, String data) {
        nativeSendData(false, type, data);
    }

    public static native void nativeSendData(boolean isAndroid, int type, String data);
    public static native boolean nativeSetInputReady(boolean ready);
    public static native String nativeClipboard(int action, byte[] copy);
    public static native void nativeSetGrabbing(boolean grab);
    public static native ByteBuffer nativeCreateGamepadButtonBuffer();
    public static native ByteBuffer nativeCreateGamepadAxisBuffer();
    private static native boolean nativeEnableGamepadDirectInput();

    // Registered by input_bridge_v3.c (critical and non-critical tables).
    public static native void nativeSetUseInputStackQueue(boolean useInputStackQueue);
    private static native boolean nativeSendChar(char codepoint);
    private static native boolean nativeSendCharMods(char codepoint, int mods);
    private static native void nativeSendKey(int key, int scancode, int action, int mods);
    private static native void nativeSendCursorPos(float x, float y);
    private static native void nativeSendMouseButton(int button, int action, int mods);
    private static native void nativeSendScroll(double xoffset, double yoffset);
    private static native void nativeSendScreenSize(int width, int height);
    public static native void nativeSetWindowAttrib(int attrib, int value);
}
