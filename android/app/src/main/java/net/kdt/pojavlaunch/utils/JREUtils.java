package net.kdt.pojavlaunch.utils;

/**
 * Native entry points that libpojavexec exports for the app VM. The class name and package are
 * fixed by the JNI symbol names in egl_bridge.c, so they must not change.
 */
public final class JREUtils {
    private JREUtils() {}

    /** Hands the game's drawing surface to the native GL bridge. */
    public static native void setupBridgeWindow(Object surface);

    /** Releases the surface given to {@link #setupBridgeWindow}. */
    public static native void releaseBridgeWindow();
}
