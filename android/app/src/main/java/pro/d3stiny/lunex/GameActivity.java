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
import android.os.Process;
import android.text.InputType;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.kdt.pojavlaunch.utils.JREUtils;
import org.lwjgl.glfw.CallbackBridge;

/**
 * The game window. It runs in the `:game` process next to the JVM, so the surface it creates
 * reaches the native GL bridge directly. Touch input becomes mouse and key events, using the
 * layout the player saved on the Controls screen.
 */
public class GameActivity extends Activity
        implements SurfaceHolder.Callback, CallbackBridge.GrabListener {
    private static final int MOUSE_LEFT = 0;
    private static final int MOUSE_RIGHT = 1;
    private static final int MOUSE_MIDDLE = 2;
    private static final int PRESS = 1;
    private static final int RELEASE = 0;
    private static final int REPEAT = 2;

    /** Mouse movement per pixel of finger movement, before the sensitivity setting. */
    private static final float MOUSE_SPEED = 1.4f;
    private static final String[] MOVE_KEYS = {"W", "A", "S", "D"};
    private static final String[] MOVE_KEYS_SPRINT = {"W", "A", "S", "D", "CTRL"};

    private ControlsConfig config;
    private int gameW;
    private int gameH;
    private float cursorX;
    private float cursorY;
    private volatile boolean grabbing;
    private float density;
    private CursorView cursorView;
    private TextView status;
    private FrameLayout root;
    private KeyInput keyInput;
    private FrameLayout menuOverlay;
    private boolean controlsHidden;

    /** Controls that sit on the screen, with their centres as fractions of the screen. */
    private final List<Placed> placed = new ArrayList<>();
    /** Every on-screen control that was added, so they can be removed when the layout changes. */
    private final List<View> controlViews = new ArrayList<>();
    /** The layout the controls were built from, as JSON. Used to notice edits made in the launcher. */
    private String appliedLayout = "";

    private static final class Placed {
        final View view;
        final float fx;
        final float fy;
        /** Offset from the centre in pixels, used by the WASD keys around the movement centre. */
        final float ox;
        final float oy;
        final int sizePx;

        Placed(View view, float fx, float fy, float ox, float oy, int sizePx) {
            this.view = view;
            this.fx = fx;
            this.fy = fy;
            this.ox = ox;
            this.oy = oy;
            this.sizePx = sizePx;
        }
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                        | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        density = getResources().getDisplayMetrics().density;
        // The keyboard must not resize or shift the game picture.
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        try {
            GameBridge.prepare(getApplicationContext());
        } catch (Throwable t) {
            showError("Could not start the game window: " + t);
            return;
        }
        config = AppSettings.INSTANCE.load().getControls();
        int[] size = GameBridge.gameSize(this);
        gameW = size[0];
        gameH = size[1];
        cursorX = gameW / 2f;
        cursorY = gameH / 2f;

        root = new FrameLayout(this);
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
        buildControls();
        keyInput = new KeyInput(this);
        root.addView(keyInput, new FrameLayout.LayoutParams(1, 1));
        addMenuButton();

        status = new TextView(this);
        status.setText("Starting Minecraft...\nThis can take a few minutes.");
        status.setTextColor(Color.WHITE);
        status.setGravity(Gravity.CENTER);
        status.setShadowLayer(4f, 0f, 0f, Color.BLACK);
        FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sp.gravity = Gravity.CENTER;
        root.addView(status, sp);

        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> placeControls());
        setContentView(root);
        CallbackBridge.setGrabListener(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshControls();
    }

    /**
     * Rebuilds the on-screen controls when the layout was changed in the launcher's Controls
     * screen while the game was running. Nothing changes if the layout is the same.
     */
    private void refreshControls() {
        if (root == null || config == null) return;
        ControlsConfig latest;
        try {
            latest = AppSettings.INSTANCE.load().getControls();
        } catch (Throwable t) {
            return;
        }
        if (latest.toJson().toString().equals(appliedLayout)) return;
        releaseHeldKeys();
        config = latest;
        for (View v : controlViews) root.removeView(v);
        controlViews.clear();
        placed.clear();
        buildControls();
        applyControlsVisibility();
        placeControls();
        cursorView.invalidate();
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
        releaseHeldKeys();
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
            if (isGrabbing) releaseHeldKeys();
            hideStatus();
            cursorView.invalidate();
        });
    }

    private void hideStatus() {
        if (status != null && status.getVisibility() != View.GONE) status.setVisibility(View.GONE);
    }

    // Pointer. The pointer moves by the distance the finger moves, never jumps to it.

    private void moveCursorBy(float dx, float dy) {
        cursorX += dx;
        cursorY += dy;
        if (!grabbing) {
            // In menus the pointer stays on the screen. In the world it is free so looking is not capped.
            cursorX = clamp(cursorX, 0, gameW);
            cursorY = clamp(cursorY, 0, gameH);
        }
        CallbackBridge.nativeSendCursorPos(cursorX, cursorY);
        cursorView.invalidate();
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    // Sending input

    private static void mouse(int button, int action) {
        CallbackBridge.nativeSendMouseButton(button, action, 0);
    }

    /** Keys held down by the on-screen controls, so they can be released together. */
    private final Set<String> held = new HashSet<>();

    /** Presses or releases one configured key. Mouse and scroll actions are handled here too. */
    private void sendKey(String key, boolean down) {
        int action = down ? PRESS : RELEASE;
        switch (key) {
            case "MOUSE_LEFT": mouse(MOUSE_LEFT, action); return;
            case "MOUSE_RIGHT": mouse(MOUSE_RIGHT, action); return;
            case "MOUSE_MIDDLE": mouse(MOUSE_MIDDLE, action); return;
            case "SCROLL_UP":
                if (down) CallbackBridge.nativeSendScroll(0.0, 1.0);
                return;
            case "SCROLL_DOWN":
                if (down) CallbackBridge.nativeSendScroll(0.0, -1.0);
                return;
            case "KEYBOARD":
                if (down) showKeyboard();
                return;
            default:
                break;
        }
        int code = keyCode(key);
        if (code < 0) return;
        if (down) held.add(key); else held.remove(key);
        CallbackBridge.nativeSendKey(code, 0, action, 0);
    }

    private void releaseHeldKeys() {
        for (String key : new ArrayList<>(held)) sendKey(key, false);
        held.clear();
    }

    /** GLFW key code for a key name from ControlsConfig.KEYS, or -1. */
    static int keyCode(String key) {
        switch (key) {
            case "SPACE": return 32;
            case "/": return 47;
            case "ESC": return 256;
            case "ENTER": return 257;
            case "TAB": return 258;
            case "BACKSPACE": return 259;
            case "SHIFT": return 340;
            case "CTRL": return 341;
            case "ALT": return 342;
            case "RIGHT": return 262;
            case "LEFT": return 263;
            case "DOWN": return 264;
            case "UP": return 265;
            default: break;
        }
        if (key.length() == 1) {
            char c = key.charAt(0);
            if ((c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')) return c;
        }
        if (key.length() >= 2 && key.charAt(0) == 'F') {
            try {
                return 289 + Integer.parseInt(key.substring(1));
            } catch (NumberFormatException e) {
                return -1;
            }
        }
        return -1;
    }

    // Touch pad: the whole screen under the controls.

    /**
     * Dragging moves the pointer by the finger's distance, scaled by the mouse speed. A tap clicks
     * where the pointer is. In menus holding the finger holds the left button, so sliders and
     * inventory drags work. In the world a long press holds the left button to mine.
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
        private final int slop;
        private final Runnable longPress = () -> {
            if (activeId != -1 && !moved && grabbing) {
                holding = true;
                mouse(MOUSE_LEFT, PRESS);
            }
        };

        TouchPad(Context context) {
            super(context);
            slop = ViewConfiguration.get(context).getScaledTouchSlop();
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
                    if (!grabbing) {
                        // In menus, pressing now means a drag moves items and a tap clicks.
                        holding = true;
                        mouse(MOUSE_LEFT, PRESS);
                    } else {
                        postDelayed(longPress, config.getLongPressMs());
                    }
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    int i = e.findPointerIndex(activeId);
                    if (i < 0) return true;
                    float x = e.getX(i);
                    float y = e.getY(i);
                    if (!moved && Math.hypot(x - downX, y - downY) > slop) moved = true;
                    float sx = gameW / (float) Math.max(1, getWidth()) * config.getSensitivity() * MOUSE_SPEED;
                    float sy = gameH / (float) Math.max(1, getHeight()) * config.getSensitivity() * MOUSE_SPEED;
                    if (grabbing && config.getInvertLook()) sy = -sy;
                    moveCursorBy((x - lastX) * sx, (y - lastY) * sy);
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
                    if (holding) {
                        mouse(MOUSE_LEFT, RELEASE);
                    } else if (!moved && e.getEventTime() - downTime < config.getLongPressMs()) {
                        int slot = grabbing && config.getHotbarTap()
                                ? hotbarSlotAt(downX, downY, getWidth(), getHeight()) : -1;
                        if (slot >= 0) {
                            // A tap on the hotbar picks the slot, like pressing its number key.
                            String number = String.valueOf(slot + 1);
                            sendKey(number, true);
                            sendKey(number, false);
                        } else if (config.getTapToClick() || !grabbing) {
                            mouse(MOUSE_LEFT, PRESS);
                            mouse(MOUSE_LEFT, RELEASE);
                        }
                    }
                    activeId = -1;
                    holding = false;
                    return true;
                default:
                    return true;
            }
        }
    }

    // Mouse pointer. Its size comes from the Controls screen.

    private final class CursorView extends View {
        private final Path arrow = new Path();
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint outline = new Paint(Paint.ANTI_ALIAS_FLAG);

        CursorView(Context context) {
            super(context);
            float[] p = ControlsConfig.CURSOR_POINTS;
            float u = ControlsConfig.CURSOR_UNIT_DP * density;
            arrow.moveTo(p[0] * u, p[1] * u);
            for (int i = 2; i < p.length; i += 2) {
                arrow.lineTo(p[i] * u, p[i + 1] * u);
            }
            arrow.close();
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(ControlsConfig.cursorFillArgb(config.getCursorFill()));
            outline.setStyle(Paint.Style.STROKE);
            outline.setColor(ControlsConfig.cursorOutlineArgb(config.getCursorOutline()));
            outline.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (grabbing || gameW == 0) return;
            // Read here, not when the view is made, so changes in the launcher show up at once.
            fill.setColor(ControlsConfig.cursorFillArgb(config.getCursorFill()));
            outline.setColor(ControlsConfig.cursorOutlineArgb(config.getCursorOutline()));
            float k = config.getCursorScale();
            canvas.save();
            canvas.translate(cursorX * getWidth() / gameW, cursorY * getHeight() / gameH);
            canvas.scale(k, k);
            canvas.drawPath(arrow, fill);
            if (outline.getColor() != 0) {
                outline.setStrokeWidth(ControlsConfig.STROKE_DP * density / k);
                canvas.drawPath(arrow, outline);
            }
            canvas.restore();
        }
    }

    // On-screen controls, from the saved layout.

    private int buttonPx() {
        return Math.round(ControlsConfig.BUTTON_DP * density * config.getButtonScale());
    }

    private void buildControls() {
        for (TouchButton b : config.getButtons()) {
            int px = Math.round(buttonPx() * b.getSize());
            Button view = makeButton(b.getLabel(), px);
            wireKey(view, b.getKey());
            addControl(view, px);
            placed.add(new Placed(view, b.getX(), b.getY(), 0, 0, px));
        }
        String move = config.getMovement();
        if (ControlsConfig.MOVE_JOYSTICK.equals(move)) {
            int px = Math.round(ControlsConfig.JOYSTICK_DP * density * config.getButtonScale()
                    * config.getJoystickScale());
            JoystickView stick = new JoystickView(this);
            addControl(stick, px);
            placed.add(new Placed(stick, config.getJoystickX(), config.getJoystickY(), 0, 0, px));
        } else if (ControlsConfig.MOVE_WASD.equals(move)) {
            // Four keys around the movement centre. Each is a normal key button.
            int px = buttonPx();
            addWasd("W", 0, -1, px);
            addWasd("A", -1, 0, px);
            addWasd("S", 0, 1, px);
            addWasd("D", 1, 0, px);
        }
        appliedLayout = config.toJson().toString();
    }

    private void addControl(View view, int px) {
        root.addView(view, new FrameLayout.LayoutParams(px, px));
        controlViews.add(view);
    }

    private void addWasd(String key, int dx, int dy, int px) {
        // Each key sits one button-width from the centre, so the four keys form a cross.
        Button view = makeButton(key, px);
        wireKey(view, key);
        addControl(view, px);
        float step = px * 1.05f;
        placed.add(new Placed(view, config.getJoystickX(), config.getJoystickY(), dx * step, dy * step, px));
    }

    /** Positions every control. The fractions are of the screen, so they are converted to pixels here. */
    private void placeControls() {
        int w = root.getWidth();
        int h = root.getHeight();
        if (w == 0 || h == 0) return;
        for (Placed p : placed) {
            float cx = p.fx * w + p.ox;
            float cy = p.fy * h + p.oy;
            p.view.setX(cx - p.sizePx / 2f);
            p.view.setY(cy - p.sizePx / 2f);
        }
    }

    private Button makeButton(String label, int px) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(ControlsConfig.textArgb(config.getButtonTheme()));
        b.setTextSize(ControlsConfig.BUTTON_TEXT_SP);
        b.setPadding(0, 0, 0, 0);
        b.setAlpha(config.getButtonOpacity());
        b.setBackground(buttonShape());
        return b;
    }

    /** The rounded box every on-screen button is drawn with. Matches the Controls screen. */
    private GradientDrawable buttonShape() {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(ControlsConfig.fillArgb(config.getButtonTheme()));
        shape.setStroke(
                Math.round(ControlsConfig.STROKE_DP * density),
                ControlsConfig.strokeArgb(config.getButtonTheme()));
        shape.setCornerRadius(ControlsConfig.BUTTON_CORNER_DP * density);
        return shape;
    }

    @SuppressLint("ClickableViewAccessibility")
    private void wireKey(Button b, String key) {
        b.setOnTouchListener((v, ev) -> {
            int a = ev.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                v.setAlpha(1f);
                if (config.getHapticFeedback()) {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                }
                sendKey(key, true);
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                v.setAlpha(config.getButtonOpacity());
                sendKey(key, false);
            }
            return true;
        });
    }

    /**
     * A joystick: drag the knob, and the keys W, A, S, D are held while it is pushed past the dead
     * zone in each direction. Diagonals hold two keys.
     */
    private final class JoystickView extends View {
        private final Paint base = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint knob = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int activeId = -1;
        private float knobX;
        private float knobY;

        JoystickView(Context context) {
            super(context);
            String theme = config.getButtonTheme();
            base.setColor(ControlsConfig.fillArgb(theme));
            base.setStyle(Paint.Style.FILL);
            ring.setColor(ControlsConfig.strokeArgb(theme));
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeWidth(ControlsConfig.STROKE_DP * density);
            knob.setColor(ControlsConfig.strokeArgb(theme));
            knob.setStyle(Paint.Style.FILL);
            setAlpha(config.getButtonOpacity());
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float cx = getWidth() / 2f;
            float cy = getHeight() / 2f;
            float r = getWidth() / 2f - ring.getStrokeWidth();
            canvas.drawCircle(cx, cy, r, base);
            canvas.drawCircle(cx, cy, r, ring);
            canvas.drawCircle(cx + knobX * r * 0.6f, cy + knobY * r * 0.6f, r * 0.35f, knob);
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override
        public boolean onTouchEvent(MotionEvent e) {
            int index = e.getActionIndex();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                case MotionEvent.ACTION_POINTER_DOWN:
                    if (activeId != -1) return true;
                    activeId = e.getPointerId(index);
                    setKnob(e.getX(index), e.getY(index));
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    int i = e.findPointerIndex(activeId);
                    if (i >= 0) setKnob(e.getX(i), e.getY(i));
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_POINTER_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (e.getPointerId(index) != activeId
                            && e.getActionMasked() != MotionEvent.ACTION_CANCEL) {
                        return true;
                    }
                    activeId = -1;
                    knobX = 0;
                    knobY = 0;
                    setPressed(new HashSet<String>());
                    invalidate();
                    return true;
                default:
                    return true;
            }
        }

        private void setKnob(float x, float y) {
            float r = getWidth() / 2f;
            float dx = (x - r) / r;
            float dy = (y - r) / r;
            float dz = config.getDeadZone();
            float len = (float) Math.hypot(dx, dy);
            if (len > 1f) {
                dx /= len;
                dy /= len;
            }
            knobX = dx;
            knobY = dy;
            Set<String> want = new HashSet<>();
            if (dy < -dz) want.add("W");
            if (dy > dz) want.add("S");
            if (dx < -dz) want.add("A");
            if (dx > dz) want.add("D");
            // All the way forward also sprints, when the Controls screen turns it on.
            if (config.getJoystickSprint() && dy < -dz && Math.min(len, 1f) >= 0.92f) want.add("CTRL");
            setPressed(want);
            invalidate();
        }

        /** Presses and releases the movement keys so exactly the wanted ones are held. */
        private void setPressed(Set<String> want) {
            for (String k : config.getJoystickSprint() ? MOVE_KEYS_SPRINT : MOVE_KEYS) {
                boolean isHeld = held.contains(k);
                boolean wanted = want.contains(k);
                if (wanted && !isHeld) {
                    sendKey(k, true);
                } else if (!wanted && isHeld) {
                    sendKey(k, false);
                }
            }
        }
    }

    // Hardware keyboard and the back button

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) {
            return super.dispatchKeyEvent(e);
        }
        int key = code == KeyEvent.KEYCODE_BACK ? 256 : mapKey(code);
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
            if (ch >= 32 && ch != 127) sendChar((char) ch);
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
            return 289 + (code - KeyEvent.KEYCODE_F1 + 1);
        }
        switch (code) {
            case KeyEvent.KEYCODE_SPACE: return 32;
            case KeyEvent.KEYCODE_ENTER: return 257;
            case KeyEvent.KEYCODE_ESCAPE: return 256;
            case KeyEvent.KEYCODE_TAB: return 258;
            case KeyEvent.KEYCODE_DEL: return 259;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return 262;
            case KeyEvent.KEYCODE_DPAD_LEFT: return 263;
            case KeyEvent.KEYCODE_DPAD_DOWN: return 264;
            case KeyEvent.KEYCODE_DPAD_UP: return 265;
            case KeyEvent.KEYCODE_SHIFT_LEFT: return 340;
            case KeyEvent.KEYCODE_CTRL_LEFT: return 341;
            case KeyEvent.KEYCODE_ALT_LEFT: return 342;
            default: return -1;
        }
    }

    // Typing. Minecraft's text boxes (world name, server address, chat) need characters, not keys.

    /** Sends one typed character to the game, for both of GLFW's character callbacks. */
    private static void sendChar(char c) {
        CallbackBridge.nativeSendChar(c);
        CallbackBridge.nativeSendCharMods(c, 0);
    }

    private static void sendBackspace() {
        CallbackBridge.nativeSendKey(259, 0, PRESS, 0);
        CallbackBridge.nativeSendKey(259, 0, RELEASE, 0);
    }

    private void showKeyboard() {
        if (keyInput == null) return;
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm == null) return;
        keyInput.requestFocus();
        imm.showSoftInput(keyInput, 0);
    }

    /**
     * An invisible text field. It only exists so the on-screen keyboard has somewhere to send
     * letters to. What is typed goes straight to the game and nothing is kept here.
     */
    private final class KeyInput extends View {
        /** Letters from a half-typed word that were already sent, so they can be replaced. */
        private int composing;

        KeyInput(Context context) {
            super(context);
            setFocusable(true);
            setFocusableInTouchMode(true);
        }

        @Override
        public boolean onCheckIsTextEditor() {
            return true;
        }

        @Override
        public InputConnection onCreateInputConnection(EditorInfo out) {
            out.inputType = InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                    | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD;
            out.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN
                    | EditorInfo.IME_FLAG_NO_EXTRACT_UI
                    | EditorInfo.IME_ACTION_NONE;
            return new BaseInputConnection(this, false) {
                @Override
                public boolean setComposingText(CharSequence text, int newCursorPosition) {
                    replaceComposing(text);
                    composing = text.length();
                    return true;
                }

                @Override
                public boolean commitText(CharSequence text, int newCursorPosition) {
                    replaceComposing(text);
                    composing = 0;
                    return true;
                }

                @Override
                public boolean finishComposingText() {
                    composing = 0;
                    return true;
                }

                @Override
                public boolean deleteSurroundingText(int before, int after) {
                    composing = 0;
                    for (int i = 0; i < before; i++) sendBackspace();
                    return true;
                }
            };
        }

        /** Takes back the letters of the word being typed and sends the new version of it. */
        private void replaceComposing(CharSequence text) {
            for (int i = 0; i < composing; i++) sendBackspace();
            for (int i = 0; i < text.length(); i++) sendChar(text.charAt(i));
        }
    }

    // Hotbar. Tapping it picks a slot. Its size follows Minecraft's GUI scale.

    private int guiScaleSetting() {
        try {
            java.io.File dirFile = new java.io.File(AppPaths.INSTANCE.getFiles(), "game-dir.txt");
            if (!dirFile.isFile()) return 0;
            String dir = new String(java.nio.file.Files.readAllBytes(dirFile.toPath())).trim();
            java.io.File options = new java.io.File(dir, "options.txt");
            if (!options.isFile()) return 0;
            for (String line : java.nio.file.Files.readAllLines(options.toPath())) {
                if (line.startsWith("guiScale:")) return Integer.parseInt(line.substring(9).trim());
            }
        } catch (Throwable ignored) {
            // The size is a guess anyway. Fall back to automatic.
        }
        return 0;
    }

    /** The hotbar slot (0 to 8) under a touch, or -1 when the touch is not on the hotbar. */
    private int hotbarSlotAt(float x, float y, int viewW, int viewH) {
        if (viewW <= 0 || viewH <= 0) return -1;
        float gx = x / viewW * gameW;
        float gy = y / viewH * gameH;
        // Cheap check first: the hotbar is never above the bottom fifth of the picture.
        if (gy < gameH * 0.8f) return -1;
        int auto = Math.max(1, Math.min(gameW / 320, gameH / 240));
        int chosen = guiScaleSetting();
        int scale = chosen <= 0 || chosen > auto ? auto : chosen;
        float left = (gameW - 182f * scale) / 2f;
        if (gy < gameH - 22f * scale || gx < left || gx >= left + 182f * scale) return -1;
        int slot = (int) ((gx - left - scale) / (20f * scale));
        return slot >= 0 && slot < 9 ? slot : -1;
    }

    // In-game menu, like PojavLauncher's: a small button at the top right opens a list.

    private void addMenuButton() {
        int px = Math.round(36f * density);
        Button menu = makeButton("\u2630", px);
        menu.setOnClickListener(v -> toggleMenu());
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(px, px);
        lp.gravity = Gravity.TOP | Gravity.END;
        lp.topMargin = Math.round(8f * density);
        lp.rightMargin = Math.round(8f * density);
        root.addView(menu, lp);
    }

    private void toggleMenu() {
        if (menuOverlay != null) {
            root.removeView(menuOverlay);
            menuOverlay = null;
            return;
        }
        FrameLayout scrim = new FrameLayout(this);
        scrim.setBackgroundColor(0x66000000);
        scrim.setOnClickListener(v -> toggleMenu());

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(8f * density);
        panel.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xEE1B1B1F);
        bg.setCornerRadius(14f * density);
        panel.setBackground(bg);

        addMenuItem(panel, "Keyboard", v -> {
            toggleMenu();
            showKeyboard();
        });
        addMenuItem(panel, controlsHidden ? "Show controls" : "Hide controls", v -> {
            controlsHidden = !controlsHidden;
            applyControlsVisibility();
            toggleMenu();
        });
        addMenuItem(panel, "Pause (ESC)", v -> {
            toggleMenu();
            CallbackBridge.nativeSendKey(256, 0, PRESS, 0);
            CallbackBridge.nativeSendKey(256, 0, RELEASE, 0);
        });
        final Button[] force = new Button[1];
        force[0] = addMenuItem(panel, "Force close game", v -> {
            if (force[0].getText().toString().startsWith("Tap again")) {
                Process.killProcess(Process.myPid());
            } else {
                force[0].setText("Tap again to close");
            }
        });

        FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(
                Math.round(200f * density), ViewGroup.LayoutParams.WRAP_CONTENT);
        pp.gravity = Gravity.TOP | Gravity.END;
        pp.topMargin = Math.round(52f * density);
        pp.rightMargin = Math.round(8f * density);
        scrim.addView(panel, pp);
        menuOverlay = scrim;
        root.addView(scrim, match());
    }

    private Button addMenuItem(LinearLayout panel, String label, View.OnClickListener action) {
        Button item = new Button(this);
        item.setText(label);
        item.setAllCaps(false);
        item.setTextColor(Color.WHITE);
        item.setBackgroundColor(Color.TRANSPARENT);
        item.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        item.setOnClickListener(action);
        panel.addView(item, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.round(44f * density)));
        return item;
    }

    private void applyControlsVisibility() {
        int visibility = controlsHidden ? View.GONE : View.VISIBLE;
        for (View v : controlViews) v.setVisibility(visibility);
    }
}
