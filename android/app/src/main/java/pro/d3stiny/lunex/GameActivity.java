package pro.d3stiny.lunex;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;
import net.kdt.pojavlaunch.utils.JREUtils;
import org.lwjgl.glfw.CallbackBridge;

/**
 * The game window. It runs in the `:game` process next to the JVM, so the surface it creates
 * reaches the native GL bridge directly. Touch input becomes mouse and key events.
 */
public class GameActivity extends Activity
        implements SurfaceHolder.Callback, CallbackBridge.GrabListener {
    // GLFW key codes.
    private static final int KEY_SPACE = 32;
    private static final int KEY_ESCAPE = 256;
    private static final int KEY_ENTER = 257;
    private static final int KEY_TAB = 258;
    private static final int KEY_BACKSPACE = 259;
    private static final int KEY_RIGHT = 262;
    private static final int KEY_LEFT = 263;
    private static final int KEY_DOWN = 264;
    private static final int KEY_UP = 265;
    private static final int KEY_LEFT_SHIFT = 340;
    private static final int KEY_LEFT_CONTROL = 341;
    private static final int KEY_LEFT_ALT = 342;

    private static final int MOUSE_LEFT = 0;
    private static final int MOUSE_RIGHT = 1;
    private static final int PRESS = 1;
    private static final int RELEASE = 0;
    private static final int REPEAT = 2;

    private static final long LONG_PRESS_MS = 350;
    private static final float LOOK_SPEED = 1.4f;

    private int gameW;
    private int gameH;
    private float cursorX;
    private float cursorY;
    private volatile boolean grabbing;
    private float density;
    private CursorView cursorView;
    private TextView status;
    private boolean sneakOn;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                        | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        density = getResources().getDisplayMetrics().density;
        try {
            GameBridge.prepare(getApplicationContext());
        } catch (Throwable t) {
            showError("Could not start the game window: " + t);
            return;
        }
        int[] size = GameBridge.gameSize(this);
        gameW = size[0];
        gameH = size[1];
        cursorX = gameW / 2f;
        cursorY = gameH / 2f;

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        root.setMotionEventSplittingEnabled(true);

        SurfaceView surface = new SurfaceView(this);
        // The game draws at its own resolution and the system scales it to the screen.
        surface.getHolder().setFixedSize(gameW, gameH);
        surface.getHolder().addCallback(this);
        root.addView(surface, match());

        root.addView(new TouchPad(this), match());
        cursorView = new CursorView(this);
        root.addView(cursorView, match());
        addControls(root);

        status = new TextView(this);
        status.setText("Starting Minecraft...\nThis can take a few minutes.");
        status.setTextColor(Color.WHITE);
        status.setGravity(Gravity.CENTER);
        status.setShadowLayer(4f, 0f, 0f, Color.BLACK);
        FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sp.gravity = Gravity.CENTER;
        root.addView(status, sp);

        setContentView(root);
        CallbackBridge.setGrabListener(this);
    }

    private void showError(String message) {
        TextView view = new TextView(this);
        view.setText(message);
        view.setTextColor(Color.WHITE);
        view.setBackgroundColor(Color.BLACK);
        view.setPadding(48, 48, 48, 48);
        setContentView(view);
    }

    private static FrameLayout.LayoutParams match() {
        return new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    @Override
    protected void onDestroy() {
        CallbackBridge.setGrabListener(null);
        super.onDestroy();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemUi();
    }

    @SuppressWarnings("deprecation")
    private void hideSystemUi() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    // Surface

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        JREUtils.setupBridgeWindow(holder.getSurface());
        GameBridge.windowReady();
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        CallbackBridge.nativeSendScreenSize(width, height);
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        JREUtils.releaseBridgeWindow();
    }

    // Mouse grab, called from the game's thread.

    @Override
    public void onGrabStateChanged(boolean isGrabbing) {
        runOnUiThread(() -> {
            grabbing = isGrabbing;
            cursorX = gameW / 2f;
            cursorY = gameH / 2f;
            CallbackBridge.nativeSendCursorPos(cursorX, cursorY);
            hideStatus();
            cursorView.invalidate();
        });
    }

    private void hideStatus() {
        if (status != null && status.getVisibility() != View.GONE) status.setVisibility(View.GONE);
    }

    // Sending input

    private static void key(int key, int action) {
        CallbackBridge.nativeSendKey(key, 0, action, 0);
    }

    private static void mouse(int button, int action) {
        CallbackBridge.nativeSendMouseButton(button, action, 0);
    }

    // Touch pad: the whole screen under the buttons.

    /**
     * In menus the cursor sits under the finger, and holding the finger down holds the left
     * button, so buttons, sliders and inventory drags work. In the world, dragging looks
     * around, a tap is a click and a long press holds the left button to mine.
     */
    private final class TouchPad extends View {
        private int activeId = -1;
        private float lastX;
        private float lastY;
        private float downX;
        private float downY;
        private long downTime;
        private boolean moved;
        private boolean holding;
        private boolean menuMode;
        private final int slop;
        private final Runnable longPress = () -> {
            if (activeId != -1 && !moved && !menuMode) {
                holding = true;
                mouse(MOUSE_LEFT, PRESS);
            }
        };

        TouchPad(Context context) {
            super(context);
            slop = ViewConfiguration.get(context).getScaledTouchSlop();
        }

        private void moveCursorToFinger(float x, float y) {
            cursorX = clamp(x * gameW / Math.max(1, getWidth()), 0, gameW);
            cursorY = clamp(y * gameH / Math.max(1, getHeight()), 0, gameH);
            CallbackBridge.nativeSendCursorPos(cursorX, cursorY);
            cursorView.invalidate();
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override
        public boolean onTouchEvent(MotionEvent e) {
            int index = e.getActionIndex();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                case MotionEvent.ACTION_POINTER_DOWN:
                    if (activeId != -1) return true;
                    hideStatus();
                    activeId = e.getPointerId(index);
                    lastX = downX = e.getX(index);
                    lastY = downY = e.getY(index);
                    downTime = e.getEventTime();
                    moved = false;
                    holding = false;
                    menuMode = !grabbing;
                    if (menuMode) {
                        moveCursorToFinger(lastX, lastY);
                        mouse(MOUSE_LEFT, PRESS);
                    } else {
                        postDelayed(longPress, LONG_PRESS_MS);
                    }
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    int i = e.findPointerIndex(activeId);
                    if (i < 0) return true;
                    float x = e.getX(i);
                    float y = e.getY(i);
                    if (!moved && Math.hypot(x - downX, y - downY) > slop) moved = true;
                    if (menuMode) {
                        moveCursorToFinger(x, y);
                    } else {
                        float sx = gameW / (float) Math.max(1, getWidth());
                        float sy = gameH / (float) Math.max(1, getHeight());
                        cursorX += (x - lastX) * sx * LOOK_SPEED;
                        cursorY += (y - lastY) * sy * LOOK_SPEED;
                        CallbackBridge.nativeSendCursorPos(cursorX, cursorY);
                    }
                    lastX = x;
                    lastY = y;
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_POINTER_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (e.getPointerId(index) != activeId
                            && e.getActionMasked() != MotionEvent.ACTION_CANCEL) {
                        return true;
                    }
                    removeCallbacks(longPress);
                    if (menuMode) {
                        mouse(MOUSE_LEFT, RELEASE);
                    } else if (holding) {
                        mouse(MOUSE_LEFT, RELEASE);
                    } else if (!moved && e.getEventTime() - downTime < LONG_PRESS_MS) {
                        mouse(MOUSE_LEFT, PRESS);
                        mouse(MOUSE_LEFT, RELEASE);
                    }
                    activeId = -1;
                    holding = false;
                    return true;
                default:
                    return true;
            }
        }
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    // Mouse pointer: white fill with a black outline.

    private final class CursorView extends View {
        private final Path arrow = new Path();
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint outline = new Paint(Paint.ANTI_ALIAS_FLAG);

        CursorView(Context context) {
            super(context);
            float u = 1.7f * density;
            arrow.moveTo(0f, 0f);
            arrow.lineTo(0f, 16.5f * u);
            arrow.lineTo(4.2f * u, 12.6f * u);
            arrow.lineTo(7.2f * u, 19.5f * u);
            arrow.lineTo(9.7f * u, 18.4f * u);
            arrow.lineTo(6.8f * u, 11.8f * u);
            arrow.lineTo(12f * u, 11.8f * u);
            arrow.close();
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(Color.WHITE);
            outline.setStyle(Paint.Style.STROKE);
            outline.setColor(Color.BLACK);
            outline.setStrokeWidth(1.5f * density);
            outline.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (grabbing || gameW == 0) return;
            canvas.save();
            canvas.translate(cursorX * getWidth() / gameW, cursorY * getHeight() / gameH);
            canvas.drawPath(arrow, fill);
            canvas.drawPath(arrow, outline);
            canvas.restore();
        }
    }

    // On-screen buttons

    private void addControls(FrameLayout root) {
        int s = (int) (52 * density);
        int m = (int) (12 * density);

        // Movement cross, bottom left. The middle button toggles sneaking.
        addKeyButton(root, "W", 'W', s, Gravity.BOTTOM | Gravity.LEFT, m + s, m + 2 * s);
        addKeyButton(root, "A", 'A', s, Gravity.BOTTOM | Gravity.LEFT, m, m + s);
        addKeyButton(root, "S", 'S', s, Gravity.BOTTOM | Gravity.LEFT, m + s, m);
        addKeyButton(root, "D", 'D', s, Gravity.BOTTOM | Gravity.LEFT, m + 2 * s, m + s);
        Button sneak = makeButton("Sneak", s);
        sneak.setOnTouchListener((v, ev) -> {
            if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                sneakOn = !sneakOn;
                key(KEY_LEFT_SHIFT, sneakOn ? PRESS : RELEASE);
                v.setAlpha(sneakOn ? 1f : 0.6f);
            }
            return true;
        });
        place(root, sneak, s, Gravity.BOTTOM | Gravity.LEFT, m + s, m + s);

        // Actions, bottom right.
        addKeyButton(root, "Jump", KEY_SPACE, s, Gravity.BOTTOM | Gravity.RIGHT, m, m + s);
        addMouseButton(root, "Use", MOUSE_RIGHT, s, Gravity.BOTTOM | Gravity.RIGHT, m, m);
        addMouseButton(root, "Hit", MOUSE_LEFT, s, Gravity.BOTTOM | Gravity.RIGHT, m + s, m);
        addKeyButton(root, "Drop", 'Q', s, Gravity.BOTTOM | Gravity.RIGHT, m + 2 * s, m);

        // Menu keys, top left.
        addKeyButton(root, "Esc", KEY_ESCAPE, s, Gravity.TOP | Gravity.LEFT, m, m);
        addKeyButton(root, "Inv", 'E', s, Gravity.TOP | Gravity.LEFT, m + s, m);
        addKeyButton(root, "Chat", 'T', s, Gravity.TOP | Gravity.LEFT, m + 2 * s, m);

        // Hotbar scrolling, top right.
        addScrollButton(root, "<", 1.0, s, Gravity.TOP | Gravity.RIGHT, m + s, m);
        addScrollButton(root, ">", -1.0, s, Gravity.TOP | Gravity.RIGHT, m, m);
    }

    private Button makeButton(String label, int size) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setTextSize(12f);
        b.setPadding(0, 0, 0, 0);
        b.setAlpha(0.6f);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(0x66000000);
        shape.setStroke((int) (1.5f * density), 0xCCFFFFFF);
        shape.setCornerRadius(10f * density);
        b.setBackground(shape);
        return b;
    }

    private void place(FrameLayout root, View v, int size, int gravity, int side, int edge) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(size, size);
        lp.gravity = gravity;
        boolean right = (gravity & Gravity.RIGHT) == Gravity.RIGHT;
        boolean bottom = (gravity & Gravity.BOTTOM) == Gravity.BOTTOM;
        if (right) lp.rightMargin = side; else lp.leftMargin = side;
        if (bottom) lp.bottomMargin = edge; else lp.topMargin = edge;
        root.addView(v, lp);
    }

    @SuppressLint("ClickableViewAccessibility")
    private void addKeyButton(
            FrameLayout root, String label, int key, int size, int gravity, int side, int edge) {
        Button b = makeButton(label, size);
        b.setOnTouchListener((v, ev) -> {
            int a = ev.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                v.setAlpha(1f);
                key(key, PRESS);
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                v.setAlpha(0.6f);
                key(key, RELEASE);
            }
            return true;
        });
        place(root, b, size, gravity, side, edge);
    }

    @SuppressLint("ClickableViewAccessibility")
    private void addMouseButton(
            FrameLayout root, String label, int button, int size, int gravity, int side, int edge) {
        Button b = makeButton(label, size);
        b.setOnTouchListener((v, ev) -> {
            int a = ev.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                v.setAlpha(1f);
                mouse(button, PRESS);
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                v.setAlpha(0.6f);
                mouse(button, RELEASE);
            }
            return true;
        });
        place(root, b, size, gravity, side, edge);
    }

    @SuppressLint("ClickableViewAccessibility")
    private void addScrollButton(
            FrameLayout root, String label, double amount, int size, int gravity, int side, int edge) {
        Button b = makeButton(label, size);
        b.setOnTouchListener((v, ev) -> {
            if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                CallbackBridge.nativeSendScroll(0.0, amount);
            }
            return true;
        });
        place(root, b, size, gravity, side, edge);
    }

    // Hardware keyboard and the back button

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) {
            return super.dispatchKeyEvent(e);
        }
        int key = code == KeyEvent.KEYCODE_BACK ? KEY_ESCAPE : mapKey(code);
        if (key < 0) return super.dispatchKeyEvent(e);
        int action = e.getAction();
        if (action != KeyEvent.ACTION_DOWN && action != KeyEvent.ACTION_UP) return true;
        int mods = 0;
        if (e.isShiftPressed()) mods |= 1;
        if (e.isCtrlPressed()) mods |= 2;
        if (e.isAltPressed()) mods |= 4;
        int glfwAction = action == KeyEvent.ACTION_UP ? RELEASE : (e.getRepeatCount() > 0 ? REPEAT : PRESS);
        CallbackBridge.nativeSendKey(key, 0, glfwAction, mods);
        if (action == KeyEvent.ACTION_DOWN) {
            int ch = e.getUnicodeChar();
            if (ch >= 32 && ch != 127) CallbackBridge.nativeSendChar((char) ch);
        }
        return true;
    }

    private static int mapKey(int code) {
        if (code >= KeyEvent.KEYCODE_A && code <= KeyEvent.KEYCODE_Z) {
            return 'A' + (code - KeyEvent.KEYCODE_A);
        }
        if (code >= KeyEvent.KEYCODE_0 && code <= KeyEvent.KEYCODE_9) {
            return '0' + (code - KeyEvent.KEYCODE_0);
        }
        if (code >= KeyEvent.KEYCODE_F1 && code <= KeyEvent.KEYCODE_F12) {
            return 290 + (code - KeyEvent.KEYCODE_F1);
        }
        switch (code) {
            case KeyEvent.KEYCODE_SPACE: return KEY_SPACE;
            case KeyEvent.KEYCODE_ENTER: return KEY_ENTER;
            case KeyEvent.KEYCODE_ESCAPE: return KEY_ESCAPE;
            case KeyEvent.KEYCODE_TAB: return KEY_TAB;
            case KeyEvent.KEYCODE_DEL: return KEY_BACKSPACE;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return KEY_RIGHT;
            case KeyEvent.KEYCODE_DPAD_LEFT: return KEY_LEFT;
            case KeyEvent.KEYCODE_DPAD_DOWN: return KEY_DOWN;
            case KeyEvent.KEYCODE_DPAD_UP: return KEY_UP;
            case KeyEvent.KEYCODE_SHIFT_LEFT: return KEY_LEFT_SHIFT;
            case KeyEvent.KEYCODE_CTRL_LEFT: return KEY_LEFT_CONTROL;
            case KeyEvent.KEYCODE_ALT_LEFT: return KEY_LEFT_ALT;
            default: return -1;
        }
    }
}
