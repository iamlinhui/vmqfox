package com.vone.vmq;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Insets;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.provider.Settings;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;

/** Service-owned status indicator. Instance methods are called on the main thread. */
public final class MonitorOverlay {
    public enum State { ACTIVE, WAITING, INACTIVE }

    public static final String ACTION_OPEN_HOME = "com.vmq.action.OPEN_HOME";

    private static final String PREFERENCES = "monitor_overlay";
    private static final String ENABLED = "enabled";
    // Keep a 48dp touch area while the visible button occupies just 38dp.
    private static final int SIZE_DP = 48;
    private static final int MARGIN_DP = 8;

    private final Context appContext;
    private WindowManager windowManager;
    private WindowManager.LayoutParams params;
    private IndicatorView ball;
    private State displayedState;
    private boolean closed;
    // Fractions of the draggable area keep the position on-screen after rotation.
    private float horizontalPosition = 1f;
    private float verticalPosition = 0.34f;

    public MonitorOverlay(Context context) {
        appContext = context.getApplicationContext();
    }

    public static boolean isEnabled(Context context) {
        return preferences(context).getBoolean(ENABLED, false);
    }

    public static void setEnabled(Context context, boolean enabled) {
        preferences(context).edit().putBoolean(ENABLED, enabled).apply();
    }

    public static boolean canDraw(Context context) {
        try {
            return Settings.canDrawOverlays(context);
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }

    public void update(State state) {
        if (closed) {
            return;
        }
        if (!isEnabled(appContext) || !canDraw(appContext)) {
            removeBall();
            return;
        }
        try {
            if (ball == null) {
                addBall(state);
            } else {
                if (displayedState != state) {
                    renderState(state);
                }
                applyPosition(dragRange());
            }
        } catch (RuntimeException ignored) {
            // Revocation or a display change can race the check; retry at the next update.
            removeBall();
        }
    }

    public void close() {
        closed = true;
        removeBall();
    }

    @SuppressWarnings("deprecation")
    private void addBall(State state) {
        Context windowContext = appContext;
        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            DisplayManager displays = appContext.getSystemService(DisplayManager.class);
            Display display = displays == null ? null : displays.getDisplay(Display.DEFAULT_DISPLAY);
            if (display == null) {
                return;
            }
            windowContext = appContext.createDisplayContext(display).createWindowContext(type, null);
        }
        windowManager = windowContext.getSystemService(WindowManager.class);
        if (windowManager == null) {
            return;
        }

        IndicatorView view = new IndicatorView(windowContext);
        ball = view;
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        view.setOnClickListener(v -> openHome());
        view.setOnTouchListener(new DragListener(windowContext));

        params = new WindowManager.LayoutParams(dp(SIZE_DP), dp(SIZE_DP), type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        // Use physical left so X coordinates do not reverse on RTL devices.
        params.gravity = Gravity.TOP | Gravity.LEFT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            params.setFitInsetsTypes(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            params.setFitInsetsIgnoringVisibility(true);
        }
        renderState(state);
        updateLayoutValues(dragRange());
        windowManager.addView(view, params);
    }

    private void renderState(State state) {
        final String description;
        switch (state) {
            case ACTIVE:
                description = "监控正常";
                break;
            case WAITING:
                description = "监控尚未确认";
                break;
            case INACTIVE:
            default:
                description = "监控未运行";
                break;
        }
        ball.state = state;
        ball.setContentDescription(description + "，点按打开收款首页");
        ball.invalidate();
        displayedState = state;
    }

    /** A compact, high-contrast glyph and status light. Only the light changes color. */
    private static final class IndicatorView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path pulse = new Path();
        private State state = State.INACTIVE;

        IndicatorView(Context context) {
            super(context);
            pulse.moveTo(14f, 24f);
            pulse.lineTo(19.5f, 24f);
            pulse.lineTo(22.5f, 18f);
            pulse.lineTo(26f, 30f);
            pulse.lineTo(29f, 24f);
            pulse.lineTo(34f, 24f);
        }

        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setClassName(Button.class.getName());
        }

        @Override protected void drawableStateChanged() {
            super.drawableStateChanged();
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float size = Math.min(getWidth(), getHeight());
            canvas.save();
            canvas.translate((getWidth() - size) / 2, (getHeight() - size) / 2);
            canvas.scale(size / 48f, size / 48f);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x26081220);
            canvas.drawCircle(24f, 25.5f, 20f, paint);
            paint.setColor(isPressed() ? 0xff344b62 : 0xff1d3042);
            canvas.drawCircle(24f, 24f, 19f, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1f);
            paint.setColor(0xff65798b);
            canvas.drawCircle(24f, 24f, 18.5f, paint);
            paint.setColor(0xffe6eef4);
            paint.setStrokeWidth(1.9f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            canvas.drawPath(pulse, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xff142536);
            canvas.drawCircle(38f, 11f, 5.8f, paint);
            paint.setColor(state == State.ACTIVE ? 0xff5ee2a5
                    : state == State.WAITING ? 0xffffc56e : 0xffacbac6);
            canvas.drawCircle(38f, 11f, 3.5f, paint);
            canvas.restore();
        }
    }

    private void openHome() {
        if (closed || !isEnabled(appContext) || !canDraw(appContext)) {
            removeBall();
            return;
        }
        Intent intent = new Intent(appContext, MainActivity.class)
                .setAction(ACTION_OPEN_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try {
            appContext.startActivity(intent);
        } catch (RuntimeException ignored) {
            // The system can reject a background launch as visibility/permissions change.
        }
    }

    private void removeBall() {
        View view = ball;
        WindowManager manager = windowManager;
        ball = null;
        params = null;
        displayedState = null;
        windowManager = null;
        if (view != null && manager != null) {
            try {
                manager.removeViewImmediate(view);
            } catch (RuntimeException ignored) {
                // The system may already have detached it or rejected addView().
            }
        }
    }

    @SuppressWarnings("deprecation")
    private DragRange dragRange() {
        int width;
        int height;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowMetrics metrics = windowManager.getCurrentWindowMetrics();
            Rect bounds = metrics.getBounds();
            Insets unsafe = metrics.getWindowInsets().getInsetsIgnoringVisibility(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            width = bounds.width() - unsafe.left - unsafe.right;
            height = bounds.height() - unsafe.top - unsafe.bottom;
        } else {
            Point size = new Point();
            windowManager.getDefaultDisplay().getSize(size);
            width = size.x;
            height = size.y;
            if (ball.isAttachedToWindow()) {
                Rect visible = new Rect();
                ball.getWindowVisibleDisplayFrame(visible);
                if (!visible.isEmpty()) {
                    width = Math.min(width, visible.width());
                    height = Math.min(height, visible.height());
                }
            }
        }
        int size = Math.max(1, Math.min(dp(SIZE_DP), Math.min(width, height)));
        return new DragRange(size, Math.max(0, width - size), Math.max(0, height - size), dp(MARGIN_DP));
    }

    private void applyPosition(DragRange range) {
        if (updateLayoutValues(range)) {
            windowManager.updateViewLayout(ball, params);
        }
    }

    private boolean updateLayoutValues(DragRange range) {
        int x = range.minX + Math.round(horizontalPosition * range.spanX);
        int y = range.minY + Math.round(verticalPosition * range.spanY);
        if (params.x == x && params.y == y && params.width == range.size && params.height == range.size) {
            return false;
        }
        params.x = x;
        params.y = y;
        params.width = range.size;
        params.height = range.size;
        return true;
    }

    private int dp(int value) {
        return Math.round(value * ball.getResources().getDisplayMetrics().density);
    }

    private static float positionFraction(float position, int start, int span) {
        return Math.max(0f, Math.min(1f, (position - start) / span));
    }

    private static final class DragRange {
        private final int size;
        private final int minX;
        private final int minY;
        private final int spanX;
        private final int spanY;

        private DragRange(int size, int availableX, int availableY, int margin) {
            this.size = size;
            minX = Math.min(margin, availableX / 2);
            minY = Math.min(margin, availableY / 2);
            spanX = availableX - 2 * minX;
            spanY = availableY - 2 * minY;
        }
    }

    private final class DragListener implements View.OnTouchListener {
        private final int touchSlop;
        private float downX;
        private float downY;
        private int startX;
        private int startY;
        private boolean moved;
        private boolean tracking;

        private DragListener(Context context) {
            touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        }

        @Override
        public boolean onTouch(View view, MotionEvent event) {
            if (view != ball) {
                return true;
            }
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = event.getRawX();
                    downY = event.getRawY();
                    startX = params.x;
                    startY = params.y;
                    moved = false;
                    tracking = true;
                    view.setPressed(true);
                    return true;
                case MotionEvent.ACTION_MOVE:
                case MotionEvent.ACTION_UP:
                    if (!tracking) {
                        return true;
                    }
                    float dx = event.getRawX() - downX;
                    float dy = event.getRawY() - downY;
                    if (moved || dx * dx + dy * dy > touchSlop * touchSlop) {
                        moved = true;
                        view.setPressed(false);
                        try {
                            DragRange range = dragRange();
                            if (range.spanX > 0) {
                                horizontalPosition = positionFraction(startX + dx, range.minX, range.spanX);
                            }
                            if (range.spanY > 0) {
                                verticalPosition = positionFraction(startY + dy, range.minY, range.spanY);
                            }
                            applyPosition(range);
                        } catch (RuntimeException ignored) {
                            removeBall();
                        }
                    }
                    if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                        tracking = false;
                        view.setPressed(false);
                        if (!moved) {
                            view.performClick();
                        }
                    }
                    return true;
                case MotionEvent.ACTION_POINTER_DOWN:
                case MotionEvent.ACTION_CANCEL:
                    tracking = false;
                    view.setPressed(false);
                    return true;
                default:
                    return true;
            }
        }
    }
}
