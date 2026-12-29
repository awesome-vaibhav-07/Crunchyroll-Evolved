package com.crunchyroll.player.presentation.controls;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.ActionMode;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.KeyboardShortcutGroup;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.SearchEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Genuine Liquid Glass floating bottom navigation bar renderer and hooks for Crunchyroll v3.130.2.
 * Supports both XML View-based BaseBottomBarActivity (BottomNavigationBarLayout) and
 * Jetpack Compose MobileMainActivity (MobileBottomNavigation AndroidView backdrop).
 */
public class LiquidGlassNavBarHelper {
    private static final String TAG = "LiquidGlassNav";
    private static final String PREF_MOD_FILE = "liquid_glass_mod_prefs";
    private static final String KEY_LIQUID_GLASS_ENABLED = "liquid_glass_enabled";
    public static final int BRAND_ORANGE = 0xFFF47521;
    public static final int DEEP_BLACK = 0xFF080808;

    private static volatile Boolean sLiquidGlassEnabled = null;
    private static WeakReference<LiquidGlassDockContainer> sActiveDockRef = new WeakReference<LiquidGlassDockContainer>(null);
    private static WeakReference<ViewGroup> sActiveSearchRef = new WeakReference<ViewGroup>(null);

    // Cross-activity capsule transition memory for *BottomBarActivity tab switches
    private static int sLastSelectedVisualIndex = -1;
    private static int sComposeLastSelectedIndex = -1;
    private static boolean sIsCapturingBackdrop = false;
    private static boolean sSynthesizingNavTap = false;

    private static void installSwipeWindowCallback(Activity activity, LiquidGlassDockContainer dock) {
        if (activity == null || dock == null) return;
        Window window = activity.getWindow();
        if (window == null) return;
        Window.Callback current = window.getCallback();
        if (current instanceof NavBarSwipeWindowCallback) {
            ((NavBarSwipeWindowCallback) current).setDock(dock);
            return;
        }
        if (current == null) return;
        window.setCallback(new NavBarSwipeWindowCallback(current, activity, dock));
    }

    private static final class NavBarSwipeWindowCallback implements Window.Callback {
        private final Window.Callback wrapped;
        private final WeakReference<Activity> activityRef;
        private WeakReference<LiquidGlassDockContainer> dockRef;

        private boolean tracking = false;
        private boolean dragging = false;
        private float downRawX = 0f;
        private float downRawY = 0f;
        private int startTab = 0;
        private int activePointerId = MotionEvent.INVALID_POINTER_ID;
        private VelocityTracker velocityTracker = null;
        private final int[] dockLoc = new int[2];

        NavBarSwipeWindowCallback(Window.Callback wrapped, Activity activity, LiquidGlassDockContainer dock) {
            this.wrapped = wrapped;
            this.activityRef = new WeakReference<Activity>(activity);
            this.dockRef = new WeakReference<LiquidGlassDockContainer>(dock);
        }

        void setDock(LiquidGlassDockContainer dock) {
            this.dockRef = new WeakReference<LiquidGlassDockContainer>(dock);
        }

        private void resetTracker() {
            if (velocityTracker != null) {
                velocityTracker.recycle();
                velocityTracker = null;
            }
            tracking = false;
            dragging = false;
            activePointerId = MotionEvent.INVALID_POINTER_ID;
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent ev) {
            if (sSynthesizingNavTap || ev == null) {
                return wrapped.dispatchTouchEvent(ev);
            }
            LiquidGlassDockContainer dock = dockRef != null ? dockRef.get() : null;
            if (dock == null) {
                dock = sActiveDockRef != null ? sActiveDockRef.get() : null;
            }
            if (dock == null || !dock.isShown() || !dock.isAttachedToWindow()
                    || dock.getWidth() <= 0 || dock.getHeight() <= 0
                    || !isLiquidGlassEnabledCached()
                    || !LiquidGlassFeatures.isNavFloatingBottomBar()) {
                if (tracking) {
                    resetTracker();
                }
                return wrapped.dispatchTouchEvent(ev);
            }

            int action = ev.getActionMasked();
            float rawX = ev.getRawX();
            float rawY = ev.getRawY();
            dock.getLocationOnScreen(dockLoc);
            float localX = rawX - dockLoc[0];
            float localY = rawY - dockLoc[1];

            if (action == MotionEvent.ACTION_DOWN) {
                resetTracker();
                float slopPad = dpf(dock.getContext(), 6f);
                if (localX >= -slopPad && localX <= dock.getWidth() + slopPad
                        && localY >= -slopPad && localY <= dock.getHeight() + slopPad) {
                    tracking = true;
                    dragging = false;
                    downRawX = rawX;
                    downRawY = rawY;
                    activePointerId = ev.getPointerId(0);
                    startTab = dock.getSelectedVisualIndex();
                    velocityTracker = VelocityTracker.obtain();
                    velocityTracker.addMovement(ev);
                    dock.onTouchPressDown(localX);
                }
                return wrapped.dispatchTouchEvent(ev);
            }

            if (!tracking) {
                return wrapped.dispatchTouchEvent(ev);
            }

            if (velocityTracker != null) {
                velocityTracker.addMovement(ev);
            }

            if (action == MotionEvent.ACTION_MOVE) {
                float dx = rawX - downRawX;
                float dy = rawY - downRawY;
                int touchSlop = Math.max(dp(dock.getContext(), 8f),
                        ViewConfiguration.get(dock.getContext()).getScaledTouchSlop());

                if (!dragging) {
                    if (Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy) * 0.72f) {
                        dragging = true;
                        // Cancel underlying Compose/View tap press so releasing doesn't click start tab
                        MotionEvent cancelEv = MotionEvent.obtain(
                                ev.getDownTime(),
                                ev.getEventTime(),
                                MotionEvent.ACTION_CANCEL,
                                ev.getX(),
                                ev.getY(),
                                0
                        );
                        try {
                            sSynthesizingNavTap = true;
                            wrapped.dispatchTouchEvent(cancelEv);
                        } finally {
                            sSynthesizingNavTap = false;
                            cancelEv.recycle();
                        }
                        dock.onDragStart(localX);
                        dock.onDragMove(localX, 0f);
                        return true;
                    } else if (Math.abs(dy) > touchSlop * 1.4f && Math.abs(dy) > Math.abs(dx)) {
                        // Vertical scroll gesture; release pill cleanly and yield
                        dock.onTouchPressUp();
                        resetTracker();
                        return wrapped.dispatchTouchEvent(ev);
                    }
                    return wrapped.dispatchTouchEvent(ev);
                } else {
                    float vx = 0f;
                    if (velocityTracker != null) {
                        velocityTracker.computeCurrentVelocity(1000);
                        vx = velocityTracker.getXVelocity(activePointerId);
                    }
                    dock.onDragMove(localX, vx);
                    return true;
                }
            }

            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                if (dragging) {
                    float vx = 0f;
                    if (velocityTracker != null) {
                        velocityTracker.computeCurrentVelocity(1000);
                        vx = velocityTracker.getXVelocity(activePointerId);
                    }
                    final int targetTab = dock.computeTargetTabOnRelease(localX, vx);
                    final Activity act = activityRef.get();
                    final LiquidGlassDockContainer targetDock = dock;
                    final boolean shouldSwitch = (action == MotionEvent.ACTION_UP);
                    resetTracker();
                    targetDock.onDragEnd(targetTab);
                    if (shouldSwitch && targetTab != startTab) {
                        MAIN_HANDLER.post(new Runnable() {
                            @Override
                            public void run() {
                                triggerTabSelection(act, targetDock, targetTab);
                            }
                        });
                    }
                    return true;
                } else {
                    dock.onTouchPressUp();
                    resetTracker();
                    return wrapped.dispatchTouchEvent(ev);
                }
            }

            return wrapped.dispatchTouchEvent(ev);
        }

        private void triggerTabSelection(Activity act, LiquidGlassDockContainer dock, int targetTab) {
            if (dock == null) return;
            try {
                if (dock.hostsViewTabs && dock.boundBottomBar != null) {
                    List<View> tabs = collectVisibleTabItems(dock.boundBottomBar);
                    if (targetTab >= 0 && targetTab < tabs.size()) {
                        tabs.get(targetTab).performClick();
                    }
                    return;
                }
                if (act == null || !dock.isShown()) return;
                float[] bounds = dock.computeTabSlotBounds(targetTab);
                if (bounds == null) return;
                int[] loc = new int[2];
                dock.getLocationInWindow(loc);
                float tapX = loc[0] + bounds[0];
                float tapY = loc[1] + dock.getHeight() * 0.5f;
                long now = SystemClock.uptimeMillis();
                MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, tapX, tapY, 0);
                MotionEvent up = MotionEvent.obtain(now, now + 24L, MotionEvent.ACTION_UP, tapX, tapY, 0);
                try {
                    sSynthesizingNavTap = true;
                    wrapped.dispatchTouchEvent(down);
                    wrapped.dispatchTouchEvent(up);
                } finally {
                    sSynthesizingNavTap = false;
                    down.recycle();
                    up.recycle();
                }
            } catch (Throwable t) {
                android.util.Log.w(TAG, "triggerTabSelection failed", t);
            }
        }

        @Override public boolean dispatchKeyEvent(KeyEvent event) { return wrapped.dispatchKeyEvent(event); }
        @Override public boolean dispatchKeyShortcutEvent(KeyEvent event) { return wrapped.dispatchKeyShortcutEvent(event); }
        @Override public boolean dispatchTrackballEvent(MotionEvent event) { return wrapped.dispatchTrackballEvent(event); }
        @Override public boolean dispatchGenericMotionEvent(MotionEvent event) { return wrapped.dispatchGenericMotionEvent(event); }
        @Override public boolean dispatchPopulateAccessibilityEvent(AccessibilityEvent event) { return wrapped.dispatchPopulateAccessibilityEvent(event); }
        @Override public View onCreatePanelView(int featureId) { return wrapped.onCreatePanelView(featureId); }
        @Override public boolean onCreatePanelMenu(int featureId, Menu menu) { return wrapped.onCreatePanelMenu(featureId, menu); }
        @Override public boolean onPreparePanel(int featureId, View view, Menu menu) { return wrapped.onPreparePanel(featureId, view, menu); }
        @Override public boolean onMenuOpened(int featureId, Menu menu) { return wrapped.onMenuOpened(featureId, menu); }
        @Override public boolean onMenuItemSelected(int featureId, MenuItem item) { return wrapped.onMenuItemSelected(featureId, item); }
        @Override public void onWindowAttributesChanged(WindowManager.LayoutParams attrs) { wrapped.onWindowAttributesChanged(attrs); }
        @Override public void onContentChanged() { wrapped.onContentChanged(); }
        @Override public void onWindowFocusChanged(boolean hasFocus) { wrapped.onWindowFocusChanged(hasFocus); }
        @Override public void onAttachedToWindow() { wrapped.onAttachedToWindow(); }
        @Override public void onDetachedFromWindow() { wrapped.onDetachedFromWindow(); }
        @Override public void onPanelClosed(int featureId, Menu menu) { wrapped.onPanelClosed(featureId, menu); }
        @Override public boolean onSearchRequested() { return wrapped.onSearchRequested(); }
        @Override public boolean onSearchRequested(SearchEvent searchEvent) { return wrapped.onSearchRequested(searchEvent); }
        @Override public ActionMode onWindowStartingActionMode(ActionMode.Callback callback) { return wrapped.onWindowStartingActionMode(callback); }
        @Override public ActionMode onWindowStartingActionMode(ActionMode.Callback callback, int type) { return wrapped.onWindowStartingActionMode(callback, type); }
        @Override public void onActionModeStarted(ActionMode mode) { wrapped.onActionModeStarted(mode); }
        @Override public void onActionModeFinished(ActionMode mode) { wrapped.onActionModeFinished(mode); }
        @Override public void onProvideKeyboardShortcuts(List<KeyboardShortcutGroup> data, Menu menu, int deviceId) { wrapped.onProvideKeyboardShortcuts(data, menu, deviceId); }
        @Override public void onPointerCaptureChanged(boolean hasCapture) { wrapped.onPointerCaptureChanged(hasCapture); }
    }

    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    // ==========================================
    // Persistent Liquid Glass Enable / Disable State
    // ==========================================

    public static boolean isLiquidGlassEnabled(Context ctx) {
        if (sLiquidGlassEnabled != null) {
            return sLiquidGlassEnabled.booleanValue();
        }
        boolean val = true;
        if (ctx != null) {
            try {
                SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREF_MOD_FILE, Context.MODE_PRIVATE);
                val = sp.getBoolean(KEY_LIQUID_GLASS_ENABLED, true);
                applyPosterGlowConfig(ctx);
            } catch (Throwable ignored) {}
        }
        sLiquidGlassEnabled = Boolean.valueOf(val);
        return val;
    }

    public static boolean isLiquidGlassEnabledCached() {
        Boolean b = sLiquidGlassEnabled;
        return b == null || b.booleanValue();
    }

    public static void setLiquidGlassEnabled(Context ctx, boolean enabled) {
        sLiquidGlassEnabled = Boolean.valueOf(enabled);
        if (ctx != null) {
            try {
                ctx.getApplicationContext()
                        .getSharedPreferences(PREF_MOD_FILE, Context.MODE_PRIVATE)
                        .edit()
                        .putBoolean(KEY_LIQUID_GLASS_ENABLED, enabled)
                        .apply();
            } catch (Throwable ignored) {}
        }

        LiquidGlassDockContainer activeDock = sActiveDockRef.get();
        if (activeDock != null) {
            activeDock.applyLiquidGlassMode(enabled);
        }
        ViewGroup activeSearch = sActiveSearchRef.get();
        if (activeSearch != null) {
            applySearchToolbarLiquidGlass(activeSearch);
        }
    }

    public static void notifyNavBarStyleChanged() {
        LiquidGlassDockContainer activeDock = sActiveDockRef.get();
        if (activeDock != null) {
            activeDock.refreshGlassAppearance();
        }
    }

    // ==========================================
    // Public Hooks for View-Based Navigation (br0/e & BottomNavigationBarLayout)
    // ==========================================

    public static void attachToBottomBarActivity(final Activity activity, final ViewGroup bottomBar) {
        if (!LiquidGlassFeatures.isNavFloatingBottomBar()) return;
        if (activity == null || bottomBar == null) return;
        LiquidGlassHelper.SHOW_MOD_CREDITS = LiquidGlassHelper.verifyCreditsIntegrity();
        try {
            if (bottomBar.getParent() instanceof LiquidGlassDockContainer) {
                return;
            }
            ViewParent parent = bottomBar.getParent();
            if (!(parent instanceof LinearLayout)) {
                return;
            }
            final LinearLayout mainColumn = (LinearLayout) parent;
            ViewParent outerParent = mainColumn.getParent();
            if (!(outerParent instanceof FrameLayout)) {
                return;
            }
            final FrameLayout outerRoot = (FrameLayout) outerParent;

            int barIndex = mainColumn.indexOfChild(bottomBar);
            // Hide the opaque hairline divider immediately above BottomNavigationBarLayout
            if (barIndex > 0) {
                View prevChild = mainColumn.getChildAt(barIndex - 1);
                if (prevChild != null && !prevChild.getClass().getSimpleName().contains("CastMiniController")) {
                    prevChild.setVisibility(View.GONE);
                }
            }

            // Locate CastMiniControllerLayout if present so it floats above our dock when visible
            final View castMini = findCastMiniController(mainColumn);

            // Detach BottomNavigationBarLayout from vertical LinearLayout so tab_container extends full-height behind the dock
            mainColumn.removeView(bottomBar);

            // Strip opaque background from BottomNavigationBarLayout and its inner LinearLayout
            bottomBar.setBackground(null);
            bottomBar.setPadding(0, 0, 0, 0);
            bottomBar.setClipToPadding(false);
            bottomBar.setClipChildren(false);
            // Prevent original ViewCompat bottom-nav inset listener on BottomNavigationBarLayout
            // from double-padding inside the 64dp floating dock.
            bottomBar.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override
                public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                    if (v.getPaddingLeft() != 0 || v.getPaddingTop() != 0
                            || v.getPaddingRight() != 0 || v.getPaddingBottom() != 0) {
                        v.setPadding(0, 0, 0, 0);
                    }
                    return insets;
                }
            });
            if (bottomBar.getChildCount() > 0 && bottomBar.getChildAt(0) instanceof ViewGroup) {
                ViewGroup inner = (ViewGroup) bottomBar.getChildAt(0);
                inner.setBackground(null);
                inner.setPadding(dp(inner.getContext(), 6), 0, dp(inner.getContext(), 6), 0);
                inner.setClipToPadding(false);
                inner.setClipChildren(false);
                if (inner instanceof LinearLayout) {
                    ((LinearLayout) inner).setGravity(Gravity.CENTER_VERTICAL);
                }
            }

            final LiquidGlassDockContainer dock = new LiquidGlassDockContainer(activity, mainColumn, true);
            dock.setId(View.generateViewId());
            sActiveDockRef = new WeakReference<LiquidGlassDockContainer>(dock);
            boolean glassOn = isLiquidGlassEnabled(activity);

            FrameLayout.LayoutParams dockLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(activity, glassOn ? 60 : 56)
            );
            dockLp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            int sideMargin = glassOn ? computeDockHorizontalMargin(activity) : 0;
            dockLp.leftMargin = sideMargin;
            dockLp.rightMargin = sideMargin;
            dockLp.bottomMargin = glassOn ? dp(activity, 12) : 0;

            FrameLayout.LayoutParams barLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
            );
            barLp.gravity = Gravity.CENTER;
            dock.addView(bottomBar, barLp);
            dock.bindBottomNavigationBarLayout(bottomBar);

            // Insert dock right above mainColumn (under any ComposeView/Snackbar overlays if present)
            int mainIdx = outerRoot.indexOfChild(mainColumn);
            outerRoot.addView(dock, mainIdx + 1, dockLp);

            // Preserve gesture/navigation bar insets properly
            final Runnable applyDockInset = new Runnable() {
                @Override
                public void run() {
                    int bottomInset = extractBottomNavInset(dock, null);
                    boolean enabled = isLiquidGlassEnabled(dock.getContext());
                    ViewGroup.LayoutParams rawLp = dock.getLayoutParams();
                    if (rawLp instanceof FrameLayout.LayoutParams) {
                        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) rawLp;
                        int targetBottom = enabled ? (bottomInset + dp(dock.getContext(), 10)) : bottomInset;
                        int side = enabled ? computeDockHorizontalMargin(dock.getContext()) : 0;
                        int targetH = dp(dock.getContext(), enabled ? 60 : 56);
                        if (lp.bottomMargin != targetBottom || lp.leftMargin != side || lp.height != targetH) {
                            lp.bottomMargin = targetBottom;
                            lp.leftMargin = side;
                            lp.rightMargin = side;
                            lp.height = targetH;
                            dock.setLayoutParams(lp);
                        }
                    }
                    if (castMini != null) {
                        updateCastMiniMargin(castMini, bottomInset + dp(dock.getContext(), enabled ? 82 : 58));
                    }
                }
            };
            dock.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override
                public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                    int bottomInset = extractBottomNavInset(v, insets);
                    boolean enabled = isLiquidGlassEnabled(v.getContext());
                    ViewGroup.LayoutParams rawLp = v.getLayoutParams();
                    if (rawLp instanceof FrameLayout.LayoutParams) {
                        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) rawLp;
                        int targetBottom = enabled ? (bottomInset + dp(v.getContext(), 10)) : bottomInset;
                        int side = enabled ? computeDockHorizontalMargin(v.getContext()) : 0;
                        int targetH = dp(v.getContext(), enabled ? 60 : 56);
                        if (lp.bottomMargin != targetBottom || lp.leftMargin != side || lp.height != targetH) {
                            lp.bottomMargin = targetBottom;
                            lp.leftMargin = side;
                            lp.rightMargin = side;
                            lp.height = targetH;
                            v.setLayoutParams(lp);
                        }
                    }
                    if (castMini != null) {
                        updateCastMiniMargin(castMini, bottomInset + dp(v.getContext(), enabled ? 82 : 58));
                    }
                    return insets;
                }
            });
            dock.requestApplyInsets();
            dock.post(applyDockInset);

            // Style initial tabs immediately and schedule backdrop capture once laid out
            styleVisibleTabs(bottomBar, dock.getSelectedVisualIndex(), false);
            dock.scheduleSettleCaptures();
            attachToBottomBarActivity_hook(activity, outerRoot, mainColumn);
        } catch (Throwable t) {
            android.util.Log.w(TAG, "attachToBottomBarActivity failed", t);
        }
    }

    private static WeakReference<View> homeChipsBarRef = new WeakReference<View>(null);

    private static void attachToBottomBarActivity_hook(final Activity activity, final FrameLayout outerRoot, final LinearLayout mainColumn) {
        try {
            // 1. Dark OLED / subtle top gradient background
            android.graphics.drawable.GradientDrawable oledBg = new android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[] { 0xFF0A0E17, 0xFF000000, 0xFF000000 }
            );
            outerRoot.setBackground(oledBg);
            mainColumn.setBackgroundColor(Color.TRANSPARENT);

            final float d = activity.getResources().getDisplayMetrics().density;

            // 2. Netflix/Hotstar-style Top Gradient Scrim
            View topScrim = new View(activity);
            topScrim.setClickable(false);
            topScrim.setFocusable(false);
            android.graphics.drawable.GradientDrawable scrimBg = new android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[] { 0xD9000000, 0x66000000, 0x00000000 }
            );
            topScrim.setBackground(scrimBg);
            FrameLayout.LayoutParams scrimLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    Math.round(88f * d)
            );
            scrimLp.gravity = Gravity.TOP;
            outerRoot.addView(topScrim, scrimLp);

            // 3. Hotstar/Netflix-style Category Filter Chips Bar
            android.widget.HorizontalScrollView hsv = new android.widget.HorizontalScrollView(activity);
            hsv.setHorizontalScrollBarEnabled(false);
            hsv.setOverScrollMode(View.OVER_SCROLL_NEVER);
            LinearLayout chipRow = new LinearLayout(activity);
            chipRow.setOrientation(LinearLayout.HORIZONTAL);
            chipRow.setGravity(Gravity.CENTER_VERTICAL);
            int hPad = Math.round(14f * d);
            chipRow.setPadding(hPad, 0, hPad, 0);

            final String[] labels = { "For You", "Series", "Movies", "Simulcasts", "My List" };
            final int[] targetTabs = { 0, 2, 2, 3, 1 };
            for (int i = 0; i < labels.length; i++) {
                final int idx = i;
                final int tabTarget = targetTabs[i];
                TextView chip = new TextView(activity);
                chip.setText(labels[i]);
                chip.setTextColor(i == 0 ? Color.BLACK : Color.WHITE);
                chip.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12.5f);
                chip.setTypeface(null, android.graphics.Typeface.BOLD);
                chip.setPadding(Math.round(14f * d), Math.round(6f * d), Math.round(14f * d), Math.round(6f * d));

                android.graphics.drawable.GradientDrawable chipBg = new android.graphics.drawable.GradientDrawable();
                chipBg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
                chipBg.setCornerRadius(18f * d);
                if (i == 0) {
                    chipBg.setColor(Color.WHITE);
                } else {
                    chipBg.setColor(0x80121620); // 50% Liquid Glass
                    chipBg.setStroke(Math.max(1, Math.round(1f * d)), 0x50FFFFFF);
                }
                chip.setBackground(chipBg);

                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                );
                if (i > 0) clp.leftMargin = Math.round(8f * d);
                chip.setLayoutParams(clp);
                chip.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
                        if (tabTarget != 0) {
                            LiquidGlassDockContainer dock = findDockInActivity(activity);
                            if (dock != null && dock.boundBottomBar != null) {
                                List<View> tabs = collectVisibleTabItems(dock.boundBottomBar);
                                if (tabTarget < tabs.size()) {
                                    tabs.get(tabTarget).performClick();
                                }
                            }
                        }
                    }
                });
                chipRow.addView(chip);
            }
            hsv.addView(chipRow);

            FrameLayout.LayoutParams hsvLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    Math.round(42f * d)
            );
            hsvLp.gravity = Gravity.TOP;
            hsvLp.topMargin = Math.round(54f * d);
            outerRoot.addView(hsv, hsvLp);
            homeChipsBarRef = new WeakReference<View>(hsv);
        } catch (Throwable ignored) {}
    }

    public static void onBottomBarTabSelected(Activity activity, int tabKey) {
        if (activity == null) return;
        try {
            View chips = homeChipsBarRef.get();
            if (chips != null) {
                chips.setVisibility(tabKey == 0 ? View.VISIBLE : View.GONE);
            }
            LiquidGlassDockContainer dock = findDockInActivity(activity);
            if (dock == null) return;
            ViewGroup bottomBar = dock.getBoundBottomBar();
            if (bottomBar == null) return;

            int visualIdx = resolveVisualIndexForTabKey(bottomBar, tabKey);
            if (visualIdx >= 0) {
                dock.animateToVisualIndex(visualIdx);
                styleVisibleTabs(bottomBar, visualIdx, true);
            }
        } catch (Throwable t) {
            android.util.Log.w(TAG, "onBottomBarTabSelected failed", t);
        }
    }

    public static void onAccountAvatarUpdated(View tabItemView) {
        if (!LiquidGlassFeatures.isNavAccountAvatarStyle()) return;
        if (tabItemView == null) return;
        try {
            // Walk up to LiquidGlassDockContainer to check selection state and preserve full-color avatar
            ViewParent p = tabItemView.getParent();
            LiquidGlassDockContainer dock = null;
            ViewGroup bottomBar = null;
            while (p instanceof View) {
                if (p instanceof LiquidGlassDockContainer) {
                    dock = (LiquidGlassDockContainer) p;
                    break;
                }
                if (p.getClass().getName().endsWith("BottomNavigationBarLayout")) {
                    bottomBar = (ViewGroup) p;
                }
                p = p.getParent();
            }
            boolean selected = tabItemView.isSelected();
            if (dock != null && bottomBar != null) {
                List<View> visible = collectVisibleTabItems(bottomBar);
                int idx = visible.indexOf(tabItemView);
                if (idx >= 0) {
                    selected = (idx == dock.getSelectedVisualIndex());
                }
            }
            applyAccountTabStyle(tabItemView, selected);
        } catch (Throwable ignored) {}
    }

    // ==========================================
    // Public Hooks for Jetpack Compose (MobileBottomNavigation.kt)
    // ==========================================

    private static final int TAG_THREE_BTN_INSET_APPLIED = 0x7f0b7799;

    public static View createComposeBackdropView(Context context) {
        try {
            if (!LiquidGlassFeatures.isNavFloatingBottomBar()) {
                final View plain = new View(context);
                if (LiquidGlassFeatures.isNavThreeButtonFix()) {
                    plain.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                        @Override
                        public void onViewAttachedToWindow(View v) {
                            ensureComposeThreeButtonNavInset(v);
                        }

                        @Override
                        public void onViewDetachedFromWindow(View v) {}
                    });
                    plain.post(new Runnable() {
                        @Override
                        public void run() {
                            ensureComposeThreeButtonNavInset(plain);
                        }
                    });
                }
                return plain;
            }
            isLiquidGlassEnabled(context);
            final LiquidGlassDockContainer dock = new LiquidGlassDockContainer(context, null, false);
            dock.setTag("LiquidGlassComposeBackdrop");
            sActiveDockRef = new WeakReference<LiquidGlassDockContainer>(dock);
            dock.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(View v) {
                    ensureComposeThreeButtonNavInset(v);
                }

                @Override
                public void onViewDetachedFromWindow(View v) {}
            });
            dock.post(new Runnable() {
                @Override
                public void run() {
                    ensureComposeThreeButtonNavInset(dock);
                }
            });
            return dock;
        } catch (Throwable t) {
            android.util.Log.w(TAG, "createComposeBackdropView failed", t);
            return new View(context);
        }
    }

    public static void updateComposeBackdropView(View view, int selectedIndex, int tabCount) {
        if (!(view instanceof LiquidGlassDockContainer)) return;
        LiquidGlassDockContainer dock = (LiquidGlassDockContainer) view;
        try {
            ensureComposeThreeButtonNavInset(dock);
            if (dock.getBackdropSource() == null) {
                View source = findComposeBackdropSource(dock);
                if (source != null) {
                    dock.attachBackdropSource(source);
                }
            }
            dock.setComposeTabCount(Math.max(1, tabCount));
            if (selectedIndex >= 0) {
                if (sComposeLastSelectedIndex < 0) {
                    sComposeLastSelectedIndex = selectedIndex;
                    dock.snapToVisualIndex(selectedIndex);
                } else if (selectedIndex != sComposeLastSelectedIndex || dock.getSelectedVisualIndex() != selectedIndex) {
                    sComposeLastSelectedIndex = selectedIndex;
                    if (!dock.isDraggingOrSettlingTo(selectedIndex)) {
                        dock.animateToVisualIndex(selectedIndex);
                    }
                }
            }
            installSwipeWindowCallback(findActivityFromContext(dock.getContext()), dock);
        } catch (Throwable t) {
            android.util.Log.w(TAG, "updateComposeBackdropView failed", t);
        }
    }

    private static Activity findActivityFromContext(Context ctx) {
        while (ctx instanceof android.content.ContextWrapper) {
            if (ctx instanceof Activity) {
                return (Activity) ctx;
            }
            ctx = ((android.content.ContextWrapper) ctx).getBaseContext();
        }
        return null;
    }

    private static boolean isThreeButtonOrTwoButtonNav(Context ctx, int bottomInsetPx) {
        if (ctx == null) return false;
        try {
            int mode = android.provider.Settings.Secure.getInt(
                    ctx.getContentResolver(), "navigation_mode", -1);
            if (mode == 0 || mode == 1) {
                return true;
            }
            if (mode == 2) {
                return false;
            }
        } catch (Throwable ignored) {}
        return bottomInsetPx >= dp(ctx, 32);
    }

    private static void applyThreeButtonInsetToContent(View content, Activity activity, WindowInsets insets) {
        if (!LiquidGlassFeatures.isNavThreeButtonFix()) return;
        if (content == null) return;
        Context ctx = content.getContext();
        int rawInset = extractBottomNavInset(content, insets);
        boolean isButtonNav = isThreeButtonOrTwoButtonNav(ctx, rawInset);
        int targetBottom = isButtonNav ? rawInset : 0;

        // If landscape and nav bar is on the side (insets.bottom == 0), do not force bottom padding
        if (insets != null && Build.VERSION.SDK_INT >= 30) {
            try {
                int liveBottom = insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
                int cfgOrient = ctx.getResources().getConfiguration().orientation;
                if (cfgOrient == android.content.res.Configuration.ORIENTATION_LANDSCAPE && liveBottom == 0) {
                    targetBottom = 0;
                }
            } catch (Throwable ignored) {}
        }

        if (content.getPaddingBottom() != targetBottom) {
            content.setPadding(
                    content.getPaddingLeft(),
                    content.getPaddingTop(),
                    content.getPaddingRight(),
                    targetBottom
            );
        }
        if (targetBottom > 0) {
            content.setBackgroundColor(Color.BLACK);
            content.setTag(TAG_THREE_BTN_INSET_APPLIED, Integer.valueOf(targetBottom));
            if (activity != null && activity.getWindow() != null) {
                try {
                    activity.getWindow().setNavigationBarColor(Color.BLACK);
                    if (Build.VERSION.SDK_INT >= 29) {
                        activity.getWindow().setNavigationBarContrastEnforced(false);
                    }
                } catch (Throwable ignored) {}
            }
        } else {
            content.setTag(TAG_THREE_BTN_INSET_APPLIED, Integer.valueOf(0));
        }
    }

    private static void ensureComposeThreeButtonNavInset(View dock) {
        if (!LiquidGlassFeatures.isNavThreeButtonFix()) return;
        if (dock == null) return;
        try {
            View root = dock.getRootView();
            if (root == null) return;
            final View content = root.findViewById(android.R.id.content);
            if (content == null) return;
            final Activity activity = findActivityFromContext(dock.getContext());

            // Always apply immediately in case insets were already dispatched
            applyThreeButtonInsetToContent(content, activity, content.getRootWindowInsets());

            // Register listener once per content view so orientation/fullscreen/mode changes update live
            if (content.getTag(TAG_THREE_BTN_INSET_APPLIED + 1) == null) {
                content.setTag(TAG_THREE_BTN_INSET_APPLIED + 1, Boolean.TRUE);
                content.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                    @Override
                    public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                        applyThreeButtonInsetToContent(v, activity, insets);
                        return insets;
                    }
                });
                content.requestApplyInsets();
            }
        } catch (Throwable t) {
            android.util.Log.w(TAG, "ensureComposeThreeButtonNavInset failed", t);
        }
    }

    public static int resolveComposeSelectedIndex(Object selectedTab, Iterable<?> tabs) {
        if (selectedTab == null || tabs == null) return 0;
        int i = 0;
        for (Object item : tabs) {
            if (item == selectedTab || (selectedTab != null && selectedTab.equals(item))) {
                return i;
            }
            i++;
        }
        return 0;
    }

    public static int resolveComposeTabCount(Iterable<?> tabs) {
        if (tabs == null) return 5;
        if (tabs instanceof java.util.Collection) {
            int n = ((java.util.Collection<?>) tabs).size();
            return n > 0 ? n : 5;
        }
        int i = 0;
        for (Object ignored : tabs) {
            i++;
        }
        return i > 0 ? i : 5;
    }

    // ==========================================
    // Public Hook for Search Bar (SearchToolbarLayout)
    // ==========================================

    private static final int SEARCH_STYLED_TAG_KEY = 0x7f0b7711;

    public static void attachToSearchToolbar(final ViewGroup toolbar) {
        if (!LiquidGlassFeatures.isNavSearchToolbarGlass()) return;
        if (toolbar == null) return;
        try {
            Runnable applyTask = new Runnable() {
                @Override
                public void run() {
                    applySearchToolbarLiquidGlass(toolbar);
                }
            };
            toolbar.post(applyTask);
            toolbar.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(View v) {
                    applySearchToolbarLiquidGlass(toolbar);
                }

                @Override
                public void onViewDetachedFromWindow(View v) {}
            });
        } catch (Throwable t) {
            android.util.Log.w(TAG, "attachToSearchToolbar failed", t);
        }
    }

    private static void applySearchToolbarLiquidGlass(final ViewGroup toolbar) {
        if (toolbar == null) return;
        try {
            sActiveSearchRef = new WeakReference<ViewGroup>(toolbar);
            Context ctx = toolbar.getContext();
            boolean glassOn = isLiquidGlassEnabled(ctx);
            boolean firstRun = !Boolean.TRUE.equals(toolbar.getTag(SEARCH_STYLED_TAG_KEY));
            toolbar.setTag(SEARCH_STYLED_TAG_KEY, Boolean.TRUE);

            // Clear flat grey AppBarLayout / header container color when floating pill is enabled
            ViewParent parent = toolbar.getParent();
            if (glassOn && parent instanceof View) {
                View pView = (View) parent;
                String pName = pView.getClass().getName();
                boolean isHeaderBar = pName.contains("AppBarLayout") || pName.contains("Toolbar");
                if (!isHeaderBar && pView.getId() != android.R.id.content && pView.getBackground() instanceof ColorDrawable) {
                    int c = ((ColorDrawable) pView.getBackground()).getColor();
                    int r = Color.red(c), g = Color.green(c), b = Color.blue(c);
                    if (Color.alpha(c) > 200 && r >= 26 && r <= 65 && g >= 26 && g <= 65 && b >= 28 && b <= 72) {
                        isHeaderBar = true;
                    }
                }
                if (isHeaderBar) {
                    pView.setBackground(null);
                    pView.setElevation(0f);
                    if (Build.VERSION.SDK_INT >= 21) {
                        pView.setStateListAnimator(null);
                    }
                }
            }

            ViewGroup.LayoutParams rawLp = toolbar.getLayoutParams();
            if (rawLp instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) rawLp;
                int targetSide = glassOn ? dp(ctx, 12) : 0;
                int targetVGap = glassOn ? dp(ctx, 6) : 0;
                int targetH = dp(ctx, glassOn ? 50 : 56);
                if (firstRun || lp.leftMargin != targetSide || lp.height != targetH) {
                    lp.leftMargin = targetSide;
                    lp.rightMargin = targetSide;
                    if (firstRun) {
                        lp.topMargin = lp.topMargin + targetVGap;
                        lp.bottomMargin = lp.bottomMargin + targetVGap;
                    } else {
                        lp.topMargin = targetVGap;
                        lp.bottomMargin = targetVGap;
                    }
                    lp.height = targetH;
                    toolbar.setLayoutParams(lp);
                }
            }
            toolbar.setMinimumHeight(dp(ctx, glassOn ? 50 : 56));
            toolbar.setPadding(dp(ctx, glassOn ? 4 : 0), 0, dp(ctx, glassOn ? 10 : 0), 0);
            toolbar.setElevation(glassOn ? dpf(ctx, 12f) : 0f);
            toolbar.setClipToPadding(!glassOn);
            toolbar.setClipChildren(!glassOn);

            if (glassOn) {
                toolbar.setOutlineProvider(new ViewOutlineProvider() {
                    @Override
                    public void getOutline(View view, Outline outline) {
                        int w = view.getWidth();
                        int h = view.getHeight();
                        if (w > 0 && h > 0) {
                            outline.setRoundRect(0, 0, w, h, h * 0.5f);
                        }
                    }
                });
                toolbar.setClipToOutline(false);

                final LiquidGlassSearchDrawable glassDrawable;
                Drawable currentBg = toolbar.getBackground();
                if (currentBg instanceof LiquidGlassSearchDrawable) {
                    glassDrawable = (LiquidGlassSearchDrawable) currentBg;
                } else {
                    glassDrawable = new LiquidGlassSearchDrawable(toolbar);
                    toolbar.setBackground(glassDrawable);
                }

                List<EditText> edits = new ArrayList<EditText>();
                collectViewsByType(toolbar, EditText.class, edits);
                for (EditText et : edits) {
                    et.setBackground(null);
                    et.setTextColor(0xFFFFFFFF);
                    et.setHintTextColor(0x9CFFFFFF);
                    et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
                    et.setPadding(dp(ctx, 2), dp(ctx, 6), dp(ctx, 6), dp(ctx, 6));
                    if (firstRun) {
                        final View.OnFocusChangeListener prevListener = et.getOnFocusChangeListener();
                        et.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                            @Override
                            public void onFocusChange(View v, boolean hasFocus) {
                                glassDrawable.setFocusedState(hasFocus);
                                if (prevListener != null) {
                                    prevListener.onFocusChange(v, hasFocus);
                                }
                            }
                        });
                        glassDrawable.setFocusedState(et.hasFocus());
                    }
                }
            } else {
                toolbar.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
                toolbar.setBackground(new ColorDrawable(0xFF23252B));
                List<EditText> edits = new ArrayList<EditText>();
                collectViewsByType(toolbar, EditText.class, edits);
                for (EditText et : edits) {
                    et.setBackground(null);
                    et.setTextColor(0xFFFFFFFF);
                    et.setHintTextColor(0x8AFFFFFF);
                }
            }

            List<ImageView> icons = new ArrayList<ImageView>();
            collectViewsByType(toolbar, ImageView.class, icons);
            for (ImageView iv : icons) {
                int tint = glassOn ? 0xF5FFF1E6 : 0xF2FFFFFF;
                iv.setColorFilter(tint, PorterDuff.Mode.SRC_IN);
                iv.setImageTintList(ColorStateList.valueOf(tint));
            }

            if (glassOn) {
                watchAndStyleRecentSearches(toolbar);
            }
        } catch (Throwable t) {
            android.util.Log.w(TAG, "applySearchToolbarLiquidGlass failed", t);
        }
    }

    private static final int RECENT_ROOT_TAG_KEY = 0x7f0b7712;
    private static final int RECENT_RV_TAG_KEY = 0x7f0b7713;
    private static final int RECENT_ITEM_TAG_KEY = 0x7f0b7714;
    private static final int RECENT_CLEAR_TAG_KEY = 0x7f0b7715;
    private static final int RECENT_RV_ID = 0x7f0b0915;
    private static final int RECENT_CLEAR_ID = 0x7f0b0215;
    private static final int RECENT_TITLE_ID = 0x7f0b0913;
    private static final int RECENT_REMOVE_ID = 0x7f0b091a;

    private static void watchAndStyleRecentSearches(final ViewGroup toolbar) {
        if (toolbar == null) return;
        try {
            final View root = toolbar.getRootView();
            if (!(root instanceof ViewGroup)) return;
            styleRecentSearchesInTree(root);
            if (!Boolean.TRUE.equals(root.getTag(RECENT_ROOT_TAG_KEY))) {
                root.setTag(RECENT_ROOT_TAG_KEY, Boolean.TRUE);
                final ViewTreeObserver vto = root.getViewTreeObserver();
                if (vto != null && vto.isAlive()) {
                    vto.addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
                        @Override
                        public void onGlobalLayout() {
                            if (!isLiquidGlassEnabledCached()) return;
                            ViewGroup active = (sActiveSearchRef != null) ? sActiveSearchRef.get() : null;
                            if (active == null || !active.isAttachedToWindow()) return;
                            styleRecentSearchesInTree(root);
                        }
                    });
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void styleRecentSearchesInTree(View node) {
        if (node == null) return;
        String cls = node.getClass().getName();
        if (cls.contains("RecentSearchesLayout")) {
            styleRecentSearchesLayout((ViewGroup) node);
            return;
        }
        if (node instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) node;
            for (int i = 0; i < vg.getChildCount(); i++) {
                styleRecentSearchesInTree(vg.getChildAt(i));
            }
        }
    }

    private static void styleRecentSearchesLayout(final ViewGroup layout) {
        if (layout == null) return;
        final Context ctx = layout.getContext();
        if (ctx == null) return;
        try {
            layout.setBackgroundColor(Color.TRANSPARENT);
            layout.setClipChildren(false);
            layout.setClipToPadding(false);

            View clearView = layout.findViewById(RECENT_CLEAR_ID);
            if (clearView instanceof TextView && !Boolean.TRUE.equals(clearView.getTag(RECENT_CLEAR_TAG_KEY))) {
                clearView.setTag(RECENT_CLEAR_TAG_KEY, Boolean.TRUE);
                TextView clearBtn = (TextView) clearView;
                clearBtn.setTextColor(0xFFFF8A3D);
                clearBtn.setAllCaps(false);
                clearBtn.setTypeface(clearBtn.getTypeface(), Typeface.BOLD);
                clearBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                clearBtn.setPadding(dp(ctx, 12), dp(ctx, 5), dp(ctx, 12), dp(ctx, 5));
                GradientDrawable clearPill = new GradientDrawable();
                clearPill.setShape(GradientDrawable.RECTANGLE);
                clearPill.setCornerRadius(dpf(ctx, 14f));
                clearPill.setColor(0x22F47521);
                clearPill.setStroke(Math.max(1, dp(ctx, 0.9f)), 0x66F47521);
                GradientDrawable clearMask = new GradientDrawable();
                clearMask.setShape(GradientDrawable.RECTANGLE);
                clearMask.setCornerRadius(dpf(ctx, 14f));
                clearMask.setColor(0xFFFFFFFF);
                clearBtn.setBackground(new android.graphics.drawable.RippleDrawable(
                        ColorStateList.valueOf(0x30F47521), clearPill, clearMask));
            }

            View rvObj = layout.findViewById(RECENT_RV_ID);
            if (rvObj instanceof ViewGroup) {
                final ViewGroup rv = (ViewGroup) rvObj;
                rv.setBackgroundColor(Color.TRANSPARENT);
                rv.setClipToPadding(false);
                rv.setClipChildren(false);
                if (!Boolean.TRUE.equals(rv.getTag(RECENT_RV_TAG_KEY))) {
                    rv.setTag(RECENT_RV_TAG_KEY, Boolean.TRUE);
                    rv.setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener() {
                        @Override
                        public void onChildViewAdded(View parent, View child) {
                            if (isLiquidGlassEnabledCached()) {
                                styleRecentSearchItem(ctx, child);
                            }
                        }

                        @Override
                        public void onChildViewRemoved(View parent, View child) {}
                    });
                    rv.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                        @Override
                        public boolean onPreDraw() {
                            if (!isLiquidGlassEnabledCached()) return true;
                            for (int i = 0; i < rv.getChildCount(); i++) {
                                View c = rv.getChildAt(i);
                                if (!(c.getBackground() instanceof android.graphics.drawable.RippleDrawable)
                                        || !Boolean.TRUE.equals(c.getTag(RECENT_ITEM_TAG_KEY))) {
                                    styleRecentSearchItem(ctx, c);
                                }
                            }
                            return true;
                        }
                    });
                }
                for (int i = 0; i < rv.getChildCount(); i++) {
                    styleRecentSearchItem(ctx, rv.getChildAt(i));
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void styleRecentSearchItem(Context ctx, View itemView) {
        if (itemView == null || ctx == null) return;
        try {
            float radius = dpf(ctx, 18f);
            LiquidGlassRecentChipDrawable chipBg = new LiquidGlassRecentChipDrawable(ctx, radius);
            GradientDrawable mask = new GradientDrawable();
            mask.setShape(GradientDrawable.RECTANGLE);
            mask.setCornerRadius(radius);
            mask.setColor(0xFFFFFFFF);
            itemView.setBackground(new android.graphics.drawable.RippleDrawable(
                    ColorStateList.valueOf(0x2AF47521), chipBg, mask));
            itemView.setPadding(dp(ctx, 12), dp(ctx, 6), dp(ctx, 6), dp(ctx, 6));
            itemView.setMinimumHeight(dp(ctx, 42));
            if (Build.VERSION.SDK_INT >= 21) {
                itemView.setClipToOutline(false);
            }

            if (itemView instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) itemView;
                vg.setClipChildren(false);
                vg.setClipToPadding(false);
                if (vg instanceof LinearLayout) {
                    ((LinearLayout) vg).setGravity(Gravity.CENTER_VERTICAL);
                }
                clearRecentItemInnerViews(ctx, vg);
            }

            View titleView = itemView.findViewById(RECENT_TITLE_ID);
            if (titleView instanceof TextView) {
                TextView tv = (TextView) titleView;
                tv.setBackgroundColor(Color.TRANSPARENT);
                tv.setTextColor(0xFFF5F7FA);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
                tv.setGravity(Gravity.CENTER_VERTICAL);
                tv.setPadding(dp(ctx, 2), dp(ctx, 4), dp(ctx, 8), dp(ctx, 4));
                RecentClockDrawable clock = new RecentClockDrawable(ctx);
                int iconPx = dp(ctx, 16);
                clock.setBounds(0, 0, iconPx, iconPx);
                tv.setCompoundDrawablesRelative(clock, null, null, null);
                tv.setCompoundDrawablePadding(dp(ctx, 9));
            }

            View removeView = itemView.findViewById(RECENT_REMOVE_ID);
            if (removeView != null) {
                int btnPx = dp(ctx, 28);
                ViewGroup.LayoutParams rlp = removeView.getLayoutParams();
                if (rlp != null) {
                    rlp.width = btnPx;
                    rlp.height = btnPx;
                    if (rlp instanceof ViewGroup.MarginLayoutParams) {
                        ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) rlp;
                        mlp.leftMargin = dp(ctx, 4);
                        mlp.rightMargin = dp(ctx, 2);
                    }
                    removeView.setLayoutParams(rlp);
                }
                int pad = dp(ctx, 6);
                removeView.setPadding(pad, pad, pad, pad);
                GradientDrawable circle = new GradientDrawable();
                circle.setShape(GradientDrawable.OVAL);
                circle.setColor(0x1EFFFFFF);
                circle.setStroke(Math.max(1, dp(ctx, 0.8f)), 0x55F47521);
                GradientDrawable circleMask = new GradientDrawable();
                circleMask.setShape(GradientDrawable.OVAL);
                circleMask.setColor(0xFFFFFFFF);
                removeView.setBackground(new android.graphics.drawable.RippleDrawable(
                        ColorStateList.valueOf(0x38F47521), circle, circleMask));
                if (removeView instanceof ImageView) {
                    ImageView iv = (ImageView) removeView;
                    iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    iv.setColorFilter(0xE8F5F7FA, PorterDuff.Mode.SRC_IN);
                    iv.setImageTintList(ColorStateList.valueOf(0xE8F5F7FA));
                }
            }
            itemView.setTag(RECENT_ITEM_TAG_KEY, Boolean.TRUE);
        } catch (Throwable ignored) {}
    }

    private static void clearRecentItemInnerViews(Context ctx, ViewGroup root) {
        int maxDivW = dp(ctx, 3f);
        for (int i = 0; i < root.getChildCount(); i++) {
            View c = root.getChildAt(i);
            int id = c.getId();
            if (id == RECENT_REMOVE_ID) continue;
            if (id == RECENT_TITLE_ID) {
                c.setBackgroundColor(Color.TRANSPARENT);
                continue;
            }
            // Hide legacy vertical divider bar separating query text and remove X button
            ViewGroup.LayoutParams lp = c.getLayoutParams();
            int w = (lp != null && lp.width > 0) ? lp.width : c.getWidth();
            if (!(c instanceof TextView) && !(c instanceof ImageView) && !(c instanceof ViewGroup)) {
                if (w > 0 && w <= maxDivW) {
                    c.setVisibility(View.GONE);
                    continue;
                }
                c.setBackgroundColor(Color.TRANSPARENT);
                continue;
            }
            if (c instanceof ViewGroup) {
                c.setBackgroundColor(Color.TRANSPARENT);
                clearRecentItemInnerViews(ctx, (ViewGroup) c);
            }
        }
    }

    // ==========================================
    // Account Page "MOD Settings" & "Mod by Awesome VAIBHAV"
    // ==========================================

    public static void toggleLiquidGlassFromUi(final Context ctx, boolean enabled) {
        if (ctx == null) return;
        try {
            setLiquidGlassEnabled(ctx, enabled);
            Toast.makeText(
                    ctx,
                    enabled ? "Liquid Glass Style: ON" : "Liquid Glass Style: OFF",
                    Toast.LENGTH_SHORT
            ).show();
            scheduleActivityRecreate(ctx);
        } catch (Throwable t) {
            android.util.Log.w(TAG, "toggleLiquidGlassFromUi failed", t);
        }
    }

    public static void scheduleActivityRecreate(Context ctx) {
        final Activity act = findActivity(ctx);
        if (act == null || act.isFinishing()) return;
        MAIN_HANDLER.postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    if (!act.isFinishing() && !act.isDestroyed()) {
                        act.recreate();
                    }
                } catch (Throwable ignored) {}
            }
        }, 110L);
    }

    public static Activity findActivity(Context ctx) {
        Context cur = ctx;
        int depth = 0;
        while (cur instanceof android.content.ContextWrapper && depth < 12) {
            if (cur instanceof Activity) return (Activity) cur;
            cur = ((android.content.ContextWrapper) cur).getBaseContext();
            depth++;
        }
        return null;
    }

    public static Drawable createSparkleIconDrawable(final Context ctx, int sizeDp, final int color) {
        final int sizePx = dp(ctx, sizeDp);
        return new Drawable() {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override
            public void draw(Canvas c) {
                android.graphics.Rect b = getBounds();
                float w = b.width() > 0 ? b.width() : sizePx;
                float h = b.height() > 0 ? b.height() : sizePx;
                float cx = b.left + w * 0.45f;
                float cy = b.top + h * 0.54f;
                float r = Math.min(w, h) * 0.34f;
                p.setColor(color);
                p.setStyle(Paint.Style.FILL);
                Path main = new Path();
                main.moveTo(cx, cy - r);
                main.quadTo(cx, cy, cx + r, cy);
                main.quadTo(cx, cy, cx, cy + r);
                main.quadTo(cx, cy, cx - r, cy);
                main.quadTo(cx, cy, cx, cy - r);
                main.close();
                c.drawPath(main, p);

                float sx = b.left + w * 0.78f;
                float sy = b.top + h * 0.24f;
                float sr = Math.min(w, h) * 0.13f;
                Path small = new Path();
                small.moveTo(sx, sy - sr);
                small.quadTo(sx, sy, sx + sr, sy);
                small.quadTo(sx, sy, sx, sy + sr);
                small.quadTo(sx, sy, sx - sr, sy);
                small.quadTo(sx, sy, sx, sy - sr);
                small.close();
                c.drawPath(small, p);
            }
            @Override public int getIntrinsicWidth() { return sizePx; }
            @Override public int getIntrinsicHeight() { return sizePx; }
            @Override public void setAlpha(int alpha) { p.setAlpha(alpha); }
            @Override public void setColorFilter(android.graphics.ColorFilter cf) { p.setColorFilter(cf); }
            @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        };
    }

    public static View createAccountModCreditsView(final Context ctx) {
        if (ctx != null) {
            applyPosterGlowConfig(ctx);
        }
        android.widget.LinearLayout wrapper = new android.widget.LinearLayout(ctx);
        wrapper.setOrientation(android.widget.LinearLayout.VERTICAL);
        wrapper.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        // 0. Appearance -> Bottom Navigation Bar (12 Glass Styles + live preview)
        if (LiquidGlassFeatures.isNavFloatingBottomBar()) {
            LiquidGlassNavBarStyle.Config curStyleCfg = LiquidGlassNavBarStyle.loadConfig(ctx);
            final float ds = dpf(ctx, 1f);

            android.widget.TextView appearanceHdr = new android.widget.TextView(ctx);
            appearanceHdr.setText("Appearance");
            appearanceHdr.setTextColor(0x99FFFFFF);
            appearanceHdr.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12.5f);
            appearanceHdr.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            appearanceHdr.setPadding(dp(ctx, 20), dp(ctx, 6), dp(ctx, 20), dp(ctx, 4));
            wrapper.addView(appearanceHdr);

            android.widget.LinearLayout navStyleRow = new android.widget.LinearLayout(ctx);
            navStyleRow.setOrientation(android.widget.LinearLayout.HORIZONTAL);
            navStyleRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
            navStyleRow.setMinimumHeight(dp(ctx, 56));
            navStyleRow.setPadding(dp(ctx, 16), dp(ctx, 11), dp(ctx, 16), dp(ctx, 11));
            navStyleRow.setClickable(true);
            navStyleRow.setFocusable(true);
            GradientDrawable navStyleBg = new GradientDrawable();
            navStyleBg.setShape(GradientDrawable.RECTANGLE);
            navStyleBg.setCornerRadius(24f * ds);
            navStyleBg.setColor(0xB811131A);
            navStyleBg.setStroke(Math.max(1, dp(ctx, 1f)), 0x3DFFFFFF);
            navStyleRow.setBackground(navStyleBg);
            android.widget.LinearLayout.LayoutParams navRowLp = new android.widget.LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            navRowLp.leftMargin = dp(ctx, 16);
            navRowLp.rightMargin = dp(ctx, 16);
            navRowLp.topMargin = dp(ctx, 2);
            navRowLp.bottomMargin = dp(ctx, 6);
            navStyleRow.setLayoutParams(navRowLp);

            final android.widget.ImageView navIconView = new android.widget.ImageView(ctx);
            int navIconSize = dp(ctx, 24);
            android.widget.LinearLayout.LayoutParams niLp =
                    new android.widget.LinearLayout.LayoutParams(navIconSize, navIconSize);
            niLp.setMarginEnd(dp(ctx, 14));
            navIconView.setLayoutParams(niLp);
            try {
                navIconView.setImageDrawable(LiquidGlassNavBarStyle.createStyleIconDrawable(ctx, 24, curStyleCfg));
            } catch (Throwable ignored) {}
            navStyleRow.addView(navIconView);

            android.widget.LinearLayout navTextCol = new android.widget.LinearLayout(ctx);
            navTextCol.setOrientation(android.widget.LinearLayout.VERTICAL);
            navTextCol.setLayoutParams(new android.widget.LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            ));

            android.widget.TextView navTitleTv = new android.widget.TextView(ctx);
            navTitleTv.setText("Bottom Navigation Bar");
            navTitleTv.setTextColor(Color.WHITE);
            navTitleTv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15.5f);
            navTitleTv.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            navTitleTv.setSingleLine(true);
            navTextCol.addView(navTitleTv);

            final android.widget.TextView navSubTv = new android.widget.TextView(ctx);
            navSubTv.setText(LiquidGlassNavBarStyle.getCurrentSummary(ctx));
            navSubTv.setTextColor(0xB3FFFFFF);
            navSubTv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12.5f);
            navSubTv.setSingleLine(true);
            navSubTv.setPadding(0, dp(ctx, 1), 0, 0);
            navTextCol.addView(navSubTv);
            navStyleRow.addView(navTextCol);

            android.widget.TextView navArrowTv = new android.widget.TextView(ctx);
            navArrowTv.setText("\u203A");
            navArrowTv.setTextColor(0xB3FFFFFF);
            navArrowTv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 22f);
            navArrowTv.setPadding(dp(ctx, 8), 0, 0, dp(ctx, 2));
            navStyleRow.addView(navArrowTv);

            navStyleRow.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Context clickCtx = v.getContext() != null ? v.getContext() : ctx;
                    Activity act = findActivity(clickCtx);
                    Context dialogCtx = (act != null) ? act : clickCtx;
                    if (dialogCtx == null) return;
                    LiquidGlassNavBarStyle.showAppearanceDialog(dialogCtx, navSubTv, navIconView, null);
                }
            });
            wrapper.addView(navStyleRow);
        }

        // 1. Poster Border Glow Customization row (gated by separate Morphe patch)
        if (LiquidGlassFeatures.isAccountModPosterGlow()) {
        int curIntensity = getPosterGlowIntensity(ctx);
        int curColor = getPosterGlowColor(ctx);
        final float d = dpf(ctx, 1f);

        android.widget.LinearLayout glowRow = new android.widget.LinearLayout(ctx);
        glowRow.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        glowRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        glowRow.setMinimumHeight(dp(ctx, 56));
        glowRow.setPadding(dp(ctx, 16), dp(ctx, 11), dp(ctx, 16), dp(ctx, 11));
        glowRow.setClickable(true);
        glowRow.setFocusable(true);
        GradientDrawable glowBg = new GradientDrawable();
        glowBg.setShape(GradientDrawable.RECTANGLE);
        glowBg.setCornerRadius(24f * d);
        glowBg.setColor(0xB811131A);
        glowBg.setStroke(Math.max(1, dp(ctx, 1f)), 0x3DFFFFFF);
        glowRow.setBackground(glowBg);
        android.widget.LinearLayout.LayoutParams glowRowLp = new android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        glowRowLp.leftMargin = dp(ctx, 16);
        glowRowLp.rightMargin = dp(ctx, 16);
        glowRowLp.topMargin = dp(ctx, 4);
        glowRowLp.bottomMargin = dp(ctx, 6);
        glowRow.setLayoutParams(glowRowLp);

        final android.widget.ImageView glowIconView = new android.widget.ImageView(ctx);
        int glowIconSize = dp(ctx, 24);
        android.widget.LinearLayout.LayoutParams giLp =
                new android.widget.LinearLayout.LayoutParams(glowIconSize, glowIconSize);
        giLp.setMarginEnd(dp(ctx, 14));
        glowIconView.setLayoutParams(giLp);
        try {
            glowIconView.setImageDrawable(createPosterGlowIconDrawable(ctx, 24, curColor));
        } catch (Throwable ignored) {}
        glowRow.addView(glowIconView);

        android.widget.LinearLayout glowTextCol = new android.widget.LinearLayout(ctx);
        glowTextCol.setOrientation(android.widget.LinearLayout.VERTICAL);
        glowTextCol.setLayoutParams(new android.widget.LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
        ));

        android.widget.TextView glowTitleTv = new android.widget.TextView(ctx);
        glowTitleTv.setText("Poster Border Glow");
        glowTitleTv.setTextColor(Color.WHITE);
        glowTitleTv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15.5f);
        glowTitleTv.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        glowTitleTv.setSingleLine(true);
        glowTextCol.addView(glowTitleTv);

        final android.widget.TextView glowSubTv = new android.widget.TextView(ctx);
        glowSubTv.setText(formatPosterGlowSummary(curIntensity, curColor));
        glowSubTv.setTextColor(0xB3FFFFFF);
        glowSubTv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12.5f);
        glowSubTv.setSingleLine(true);
        glowSubTv.setPadding(0, dp(ctx, 1), 0, 0);
        glowTextCol.addView(glowSubTv);
        glowRow.addView(glowTextCol);

        android.widget.TextView glowArrowTv = new android.widget.TextView(ctx);
        glowArrowTv.setText("\u203A");
        glowArrowTv.setTextColor(0xB3FFFFFF);
        glowArrowTv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 22f);
        glowArrowTv.setPadding(dp(ctx, 8), 0, 0, dp(ctx, 2));
        glowRow.addView(glowArrowTv);

        glowRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Context clickCtx = v.getContext() != null ? v.getContext() : ctx;
                Activity act = findActivity(clickCtx);
                Context dialogCtx = (act != null) ? act : clickCtx;
                if (dialogCtx == null) return;
                showPosterGlowDialog(null, dialogCtx, null, glowSubTv, glowIconView);
            }
        });
        wrapper.addView(glowRow);
        }

        // 2. Protected Patch Credits Row (preserved below)
        if (!LiquidGlassHelper.SHOW_MOD_CREDITS) {
            return wrapper;
        }
        android.widget.LinearLayout row = new android.widget.LinearLayout(ctx);
        row.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(ctx, 64));
        int hPad = dp(ctx, 16);
        int vPad = dp(ctx, 12);
        row.setPadding(hPad, vPad, hPad, vPad);
        row.setClickable(true);
        row.setFocusable(true);
        row.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        try {
            android.util.TypedValue outValue = new android.util.TypedValue();
            if (ctx.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, outValue, true)
                    && outValue.resourceId != 0) {
                row.setBackgroundResource(outValue.resourceId);
            }
        } catch (Throwable ignored) {}

        android.widget.ImageView iconView = new android.widget.ImageView(ctx);
        int iconSize = dp(ctx, 28);
        android.widget.LinearLayout.LayoutParams iconLp =
                new android.widget.LinearLayout.LayoutParams(iconSize, iconSize);
        iconLp.setMarginEnd(dp(ctx, 14));
        iconView.setLayoutParams(iconLp);
        try {
            Drawable tg = LiquidGlassHelper.createTelegramIconDrawable(ctx, iconSize, dpf(ctx, 1f));
            if (tg != null) {
                iconView.setImageDrawable(tg);
            }
        } catch (Throwable ignored) {}
        row.addView(iconView);

        android.widget.LinearLayout textCol = new android.widget.LinearLayout(ctx);
        textCol.setOrientation(android.widget.LinearLayout.VERTICAL);
        android.widget.LinearLayout.LayoutParams colLp = new android.widget.LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
        );
        textCol.setLayoutParams(colLp);

        android.widget.TextView titleTv = new android.widget.TextView(ctx);
        titleTv.setText(LiquidGlassHelper.getCreditTitle());
        titleTv.setTextColor(Color.WHITE);
        titleTv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16f);
        titleTv.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        titleTv.setSingleLine(true);
        textCol.addView(titleTv);

        android.widget.TextView subTv = new android.widget.TextView(ctx);
        subTv.setText(LiquidGlassHelper.getCreditSubtitle());
        subTv.setTextColor(0xFFA0A0A0);
        subTv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f);
        subTv.setSingleLine(true);
        subTv.setPadding(0, dp(ctx, 2), 0, 0);
        textCol.addView(subTv);

        row.addView(textCol);

        android.widget.TextView arrowTv = new android.widget.TextView(ctx);
        arrowTv.setText("\u203A");
        arrowTv.setTextColor(0xFFA0A0A0);
        arrowTv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 24f);
        arrowTv.setPadding(dp(ctx, 8), 0, 0, dp(ctx, 2));
        row.addView(arrowTv);

        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Context clickCtx = v.getContext() != null ? v.getContext() : ctx;
                if (clickCtx == null) return;
                try {
                    Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(LiquidGlassHelper.getCreditUrl()));
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    clickCtx.startActivity(intent);
                } catch (Throwable t) {
                    Toast.makeText(clickCtx, LiquidGlassHelper.getCreditToast(), Toast.LENGTH_SHORT).show();
                }
            }
        });

        wrapper.addView(row);
        return wrapper;
    }

    public static void injectModSettingsPreferences(Object fragmentObj, Object prefScreenObj) {
        if (fragmentObj == null || prefScreenObj == null) return;
        try {
            Context ctx = (Context) getFieldValue(prefScreenObj, "a");
            if (ctx == null) return;

            boolean glassEnabled = isLiquidGlassEnabled(ctx);
            Object prefManager = getFieldValue(prefScreenObj, "b");

            // Avoid duplicate injection if fragment view is recreated cleanly
            Object existing = findPreferenceInGroup(prefScreenObj, "mod_settings_category");
            if (existing != null) {
                Object sw = findPreferenceInGroup(existing, "mod_liquid_glass_style");
                if (sw != null) {
                    invokeBooleanMethod(sw, "z", glassEnabled);
                }
                Object pg = findPreferenceInGroup(existing, "mod_poster_glow_settings");
                if (LiquidGlassFeatures.isAccountModPosterGlow()) {
                    if (pg != null) {
                        int ci = getPosterGlowIntensity(ctx);
                        int cc = getPosterGlowColor(ctx);
                        setFieldValue(pg, "i", formatPosterGlowSummary(ci, cc));
                        try {
                            setFieldValue(pg, "k", createPosterGlowIconDrawable(ctx, 24, cc));
                        } catch (Throwable ignored) {}
                    } else {
                        try {
                            Class<?> prefClsEx = Class.forName("androidx.preference.Preference");
                            Constructor<?> prefCtorEx = prefClsEx.getConstructor(Context.class);
                            Object pgNew = prefCtorEx.newInstance(ctx);
                            int ci = getPosterGlowIntensity(ctx);
                            int cc = getPosterGlowColor(ctx);
                            setFieldValue(pgNew, "h", "Poster Border Glow");
                            setFieldValue(pgNew, "i", formatPosterGlowSummary(ci, cc));
                            setFieldValue(pgNew, "l", "mod_poster_glow_settings");
                            setBooleanField(pgNew, "r", false);
                            setIntField(pgNew, "f", 1);
                            if (sw != null) {
                                setIntField(pgNew, "E", getIntField(sw, "E", 0));
                            }
                            setIntField(pgNew, "F", 0);
                            setFieldValue(pgNew, "k", createPosterGlowIconDrawable(ctx, 24, cc));
                            setBooleanField(pgNew, "B", true);
                            attachChildToGroup(existing, pgNew, prefManager);
                            Object adp = getFieldValue(prefScreenObj, "G");
                            if (adp != null) {
                                adp.getClass().getMethod("f").invoke(adp);
                            }
                        } catch (Throwable ignored) {}
                    }
                }
                return;
            }

            // Locate existing Profile Pin, Switch Profile, and "Vaibhav" preferences_category_header
            String pinKey = null;
            try {
                pinKey = ctx.getString(0x7f1404ee);
            } catch (Throwable ignored) {}
            Object prefPin = pinKey != null ? findPreferenceInGroup(prefScreenObj, pinKey) : null;
            Object vaibhavHeader = findPreferenceInGroup(prefScreenObj, "preferences_category_header");

            @SuppressWarnings("unchecked")
            List<Object> topList = (List<Object>) getFieldValue(prefScreenObj, "V");
            if (topList == null) return;

            // Find an example regular preference row (e.g., Switch Profile / first item) to copy Crunchyroll layout metrics
            Object sampleRegularPref = findSampleRegularPreference(topList, prefPin);

            // 1. Section Category Header: "MOD Settings"
            Class<?> catCls = Class.forName("androidx.preference.PreferenceCategory");
            Constructor<?> catCtor = catCls.getConstructor(Context.class);
            Object modCategory = catCtor.newInstance(ctx);
            setFieldValue(modCategory, "h", "MOD Settings");
            setFieldValue(modCategory, "l", "mod_settings_category");
            setBooleanField(modCategory, "r", false);
            setBooleanField(modCategory, "B", false);
            if (vaibhavHeader != null) {
                setIntField(modCategory, "E", getIntField(vaibhavHeader, "E", 0));
            }

            // 2. Liquid Glass Style Switch row (single source of truth in MOD Settings)
            Class<?> prefCls = Class.forName("androidx.preference.Preference");
            Constructor<?> prefCtor = prefCls.getConstructor(Context.class);
            Class<?> switchCls = Class.forName("androidx.preference.SwitchPreferenceCompat");
            Constructor<?> switchCtor = switchCls.getConstructor(Context.class);
            Object liquidGlassPref = switchCtor.newInstance(ctx);
            setFieldValue(liquidGlassPref, "h", "Liquid Glass Style");
            setFieldValue(liquidGlassPref, "i", null);
            setFieldValue(liquidGlassPref, "l", "mod_liquid_glass_style");
            setBooleanField(liquidGlassPref, "r", false);
            setIntField(liquidGlassPref, "f", 0);
            if (prefPin != null) {
                setIntField(liquidGlassPref, "E", getIntField(prefPin, "E", 0));
                setIntField(liquidGlassPref, "F", getIntField(prefPin, "F", 0));
            }
            try {
                Drawable spIcon = createSparkleIconDrawable(ctx, 24, BRAND_ORANGE);
                setFieldValue(liquidGlassPref, "k", spIcon);
                setBooleanField(liquidGlassPref, "B", true);
            } catch (Throwable ignored) {}
            invokeBooleanMethod(liquidGlassPref, "z", glassEnabled);

            // 2a. Appearance -> Bottom Navigation Bar (12 Glass Styles)
            Object navBarGlassPref = prefCtor.newInstance(ctx);
            LiquidGlassNavBarStyle.Config curStyleCfg = LiquidGlassNavBarStyle.loadConfig(ctx);
            setFieldValue(navBarGlassPref, "h", "Bottom Navigation Bar");
            setFieldValue(navBarGlassPref, "i", LiquidGlassNavBarStyle.getCurrentSummary(ctx));
            setFieldValue(navBarGlassPref, "l", "mod_nav_bar_glass_style");
            setBooleanField(navBarGlassPref, "r", false);
            setIntField(navBarGlassPref, "f", 1);
            if (sampleRegularPref != null) {
                setIntField(navBarGlassPref, "E", getIntField(sampleRegularPref, "E", 0));
            } else if (prefPin != null) {
                setIntField(navBarGlassPref, "E", getIntField(prefPin, "E", 0));
            }
            setIntField(navBarGlassPref, "F", 0);
            try {
                Drawable nsIcon = LiquidGlassNavBarStyle.createStyleIconDrawable(ctx, 24, curStyleCfg);
                setFieldValue(navBarGlassPref, "k", nsIcon);
                setBooleanField(navBarGlassPref, "B", true);
            } catch (Throwable ignored) {}

            // 2b. Poster Border Glow Customization row
            Object posterGlowPref = prefCtor.newInstance(ctx);
            int curIntensity = getPosterGlowIntensity(ctx);
            int curColor = getPosterGlowColor(ctx);
            setFieldValue(posterGlowPref, "h", "Poster Border Glow");
            setFieldValue(posterGlowPref, "i", formatPosterGlowSummary(curIntensity, curColor));
            setFieldValue(posterGlowPref, "l", "mod_poster_glow_settings");
            setBooleanField(posterGlowPref, "r", false);
            setIntField(posterGlowPref, "f", 1);
            if (sampleRegularPref != null) {
                setIntField(posterGlowPref, "E", getIntField(sampleRegularPref, "E", 0));
            } else if (prefPin != null) {
                setIntField(posterGlowPref, "E", getIntField(prefPin, "E", 0));
            }
            setIntField(posterGlowPref, "F", 0);
            try {
                Drawable glowIcon = createPosterGlowIconDrawable(ctx, 24, curColor);
                setFieldValue(posterGlowPref, "k", glowIcon);
                setBooleanField(posterGlowPref, "B", true);
            } catch (Throwable ignored) {}

            // 3. Protected Patch Credits Row (always shown)
            Object vaibhavPref = prefCtor.newInstance(ctx);
            setFieldValue(vaibhavPref, "h", LiquidGlassHelper.getCreditTitle());
            setFieldValue(vaibhavPref, "i", LiquidGlassHelper.getCreditSubtitle());
            setFieldValue(vaibhavPref, "l", "mod_by_vaibhav");
            setBooleanField(vaibhavPref, "r", false);
            setIntField(vaibhavPref, "f", 2);
            if (sampleRegularPref != null) {
                setIntField(vaibhavPref, "E", getIntField(sampleRegularPref, "E", 0));
            } else if (prefPin != null) {
                setIntField(vaibhavPref, "E", getIntField(prefPin, "E", 0));
            }
            setIntField(vaibhavPref, "F", 0);
            try {
                Drawable tgIcon = LiquidGlassHelper.createTelegramIconDrawable(ctx, dp(ctx, 24), dpf(ctx, 1f));
                if (tgIcon != null) {
                    setFieldValue(vaibhavPref, "k", tgIcon);
                    setBooleanField(vaibhavPref, "B", true);
                }
            } catch (Throwable ignored) {}

            // Attach children into modCategory (credits always enforced)
            if (LiquidGlassFeatures.isAccountModGlassToggle()) {
                attachChildToGroup(modCategory, liquidGlassPref, prefManager);
            }
            if (LiquidGlassFeatures.isNavFloatingBottomBar()) {
                attachChildToGroup(modCategory, navBarGlassPref, prefManager);
            }
            if (LiquidGlassFeatures.isAccountModPosterGlow()) {
                attachChildToGroup(modCategory, posterGlowPref, prefManager);
            }
            LiquidGlassHelper.SHOW_MOD_CREDITS = LiquidGlassHelper.verifyCreditsIntegrity();
            attachChildToGroup(modCategory, vaibhavPref, prefManager);

            // Normalize top-level preference orders so modCategory sits strictly below Profile Pin & above Vaibhav
            int insertAfterIdx = -1;
            for (int i = 0; i < topList.size(); i++) {
                Object item = topList.get(i);
                setIntField(item, "f", i * 100);
                if (item == prefPin || (prefPin != null && containsPreference(item, prefPin))) {
                    insertAfterIdx = i;
                } else if (insertAfterIdx < 0 && item == vaibhavHeader) {
                    insertAfterIdx = Math.max(0, i - 1);
                }
            }
            if (insertAfterIdx < 0) {
                insertAfterIdx = Math.min(2, topList.size() - 1);
            }
            setIntField(modCategory, "f", insertAfterIdx * 100 + 50);

            attachChildToGroup(prefScreenObj, modCategory, prefManager);
            @SuppressWarnings("unchecked")
            List<Comparable<Object>> comparableList = (List<Comparable<Object>>) (List<?>) topList;
            Collections.sort(comparableList);

            Object adapter = getFieldValue(prefScreenObj, "G");
            if (adapter != null) {
                Method updatePrefs = adapter.getClass().getMethod("f");
                updatePrefs.invoke(adapter);
            }
        } catch (Throwable t) {
            android.util.Log.w(TAG, "injectModSettingsPreferences failed", t);
        }
    }

    public static boolean handleModPreferenceClick(Object fragmentObj, Object prefObj) {
        if (prefObj == null) return false;
        try {
            Object keyObj = getFieldValue(prefObj, "l");
            if (!(keyObj instanceof String)) return false;
            String key = (String) keyObj;
            Context ctx = (Context) getFieldValue(prefObj, "a");

            if ("mod_liquid_glass_style".equals(key)) {
                if (!LiquidGlassFeatures.isAccountModGlassToggle()) return false;
                boolean newState = getBooleanField(prefObj, "Q", true);
                setLiquidGlassEnabled(ctx, newState);
                if (ctx != null) {
                    Toast.makeText(
                            ctx,
                            newState ? "Liquid Glass Style: ON" : "Liquid Glass Style: OFF",
                            Toast.LENGTH_SHORT
                    ).show();
                    Object maybeAct = invokeZeroArg(fragmentObj, "getActivity");
                    Activity act = (maybeAct instanceof Activity) ? (Activity) maybeAct : findActivity(ctx);
                    if (act != null) scheduleActivityRecreate(act);
                }
                return true;
            }

            if ("mod_nav_bar_glass_style".equals(key)) {
                if (!LiquidGlassFeatures.isNavFloatingBottomBar()) return false;
                if (ctx != null) {
                    LiquidGlassNavBarStyle.showAppearanceDialog(ctx, null, null, prefObj);
                }
                return true;
            }

            if ("mod_poster_glow_settings".equals(key)) {
                if (!LiquidGlassFeatures.isAccountModPosterGlow()) return false;
                if (ctx != null) {
                    showPosterGlowDialog(fragmentObj, ctx, prefObj);
                }
                return true;
            }

            if ("mod_by_vaibhav".equals(key)) {
                if (ctx != null) {
                    try {
                        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(LiquidGlassHelper.getCreditUrl()));
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        ctx.startActivity(intent);
                    } catch (Throwable t) {
                        Toast.makeText(ctx, LiquidGlassHelper.getCreditToast(), Toast.LENGTH_SHORT).show();
                    }
                }
                return true;
            }

            if ("mod_download_location".equals(key)) {
                if (!LiquidGlassFeatures.isAccountModDownloadLocation()) return false;
                if (ctx != null) {
                    showDownloadLocationDialog(ctx, prefObj);
                }
                return true;
            }
        } catch (Throwable t) {
            android.util.Log.w(TAG, "handleModPreferenceClick failed", t);
        }
        return false;
    }

    // ==========================================
    // Poster Border Glow Customization (Live + Persistent)
    // ==========================================
    private static final String KEY_POSTER_GLOW_INTENSITY = "poster_glow_intensity";
    private static final String KEY_POSTER_GLOW_COLOR = "poster_glow_color";
    private static final int DEFAULT_POSTER_GLOW_INTENSITY = 70; // boosted default (0-100)
    private static final int DEFAULT_POSTER_GLOW_COLOR = 0xFFFFFFFF; // frosted ice-white glass

    public static int getPosterGlowIntensity(Context ctx) {
        if (ctx == null) return DEFAULT_POSTER_GLOW_INTENSITY;
        try {
            SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREF_MOD_FILE, Context.MODE_PRIVATE);
            int val = sp.getInt(KEY_POSTER_GLOW_INTENSITY, DEFAULT_POSTER_GLOW_INTENSITY);
            return Math.max(0, Math.min(100, val));
        } catch (Throwable ignored) {
            return DEFAULT_POSTER_GLOW_INTENSITY;
        }
    }

    public static int getPosterGlowColor(Context ctx) {
        if (ctx == null) return DEFAULT_POSTER_GLOW_COLOR;
        try {
            SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREF_MOD_FILE, Context.MODE_PRIVATE);
            return 0xFF000000 | (sp.getInt(KEY_POSTER_GLOW_COLOR, DEFAULT_POSTER_GLOW_COLOR) & 0x00FFFFFF);
        } catch (Throwable ignored) {
            return DEFAULT_POSTER_GLOW_COLOR;
        }
    }

    public static void setPosterGlowConfig(Context ctx, int intensity, int colorRgb) {
        int safeIntensity = Math.max(0, Math.min(100, intensity));
        int safeColor = 0xFF000000 | (colorRgb & 0x00FFFFFF);
        if (ctx != null) {
            try {
                ctx.getApplicationContext()
                        .getSharedPreferences(PREF_MOD_FILE, Context.MODE_PRIVATE)
                        .edit()
                        .putInt(KEY_POSTER_GLOW_INTENSITY, safeIntensity)
                        .putInt(KEY_POSTER_GLOW_COLOR, safeColor)
                        .apply();
            } catch (Throwable ignored) {}
        }
        applyPosterGlowToDrawer(safeIntensity, safeColor);
    }

    public static void applyPosterGlowConfig(Context ctx) {
        if (!LiquidGlassFeatures.isAccountModPosterGlow()) return;
        applyPosterGlowToDrawer(getPosterGlowIntensity(ctx), getPosterGlowColor(ctx));
    }

    private static int blendColors(int c1, int c2, float t) {
        int r = Math.round(((c1 >> 16) & 0xFF) * (1f - t) + ((c2 >> 16) & 0xFF) * t);
        int g = Math.round(((c1 >> 8) & 0xFF) * (1f - t) + ((c2 >> 8) & 0xFF) * t);
        int b = Math.round((c1 & 0xFF) * (1f - t) + (c2 & 0xFF) * t);
        return ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF);
    }

    private static int withAlphaRgb(int rgb, int alpha) {
        int a = Math.max(0, Math.min(255, alpha));
        return (a << 24) | (rgb & 0x00FFFFFF);
    }

    private static int[] computePosterGlowPalette(int intensity, int colorRgb, boolean isRim) {
        float factor = Math.max(0f, Math.min(1f, intensity / 100f));
        int base = colorRgb & 0x00FFFFFF;
        // Pure white defaults to classic subtle ice-blue frost tint; custom colors stay faithful with luminous highlights
        int c0 = (base == 0xFFFFFF) ? 0xFFFFFF : blendColors(base, 0xFFFFFF, 0.30f);
        int c1 = (base == 0xFFFFFF) ? 0xC4E2FF : base;
        int c2 = (base == 0xFFFFFF) ? 0xDCEEFF : blendColors(base, 0xFFFFFF, 0.14f);
        float a0 = isRim ? 0.98f : 0.72f;
        float a1 = isRim ? 0.52f : 0.36f;
        float a2 = isRim ? 0.78f : 0.56f;
        return new int[] {
                withAlphaRgb(c0, Math.round(255f * a0 * factor)),
                withAlphaRgb(c1, Math.round(255f * a1 * factor)),
                withAlphaRgb(c2, Math.round(255f * a2 * factor))
        };
    }

    @SuppressWarnings("unchecked")
    private static void applyPosterGlowToDrawer(int intensity, int colorRgb) {
        try {
            Class<?> drawerCls = Class.forName("bp0.PosterGlowDrawer");
            Field bloomField = drawerCls.getDeclaredField("COLORS_BLOOM");
            Field rimField = drawerCls.getDeclaredField("COLORS_RIM");
            bloomField.setAccessible(true);
            rimField.setAccessible(true);

            Object bloomListObj = bloomField.get(null);
            Object rimListObj = rimField.get(null);
            if (!(bloomListObj instanceof List) || !(rimListObj instanceof List)) return;

            Class<?> y0Cls = Class.forName("io0.a");
            Method packColor = y0Cls.getMethod("c", long.class);
            Class<?> w0Cls = Class.forName("t1.z0");
            Constructor<?> w0Ctor = w0Cls.getConstructor(long.class);

            int[] bloomArgb = computePosterGlowPalette(intensity, colorRgb, false);
            int[] rimArgb = computePosterGlowPalette(intensity, colorRgb, true);

            List<Object> bloomList = (List<Object>) bloomListObj;
            bloomList.clear();
            for (int argb : bloomArgb) {
                Object packed = packColor.invoke(null, Long.valueOf(argb & 0xFFFFFFFFL));
                bloomList.add(w0Ctor.newInstance(packed));
            }

            List<Object> rimList = (List<Object>) rimListObj;
            rimList.clear();
            for (int argb : rimArgb) {
                Object packed = packColor.invoke(null, Long.valueOf(argb & 0xFFFFFFFFL));
                rimList.add(w0Ctor.newInstance(packed));
            }
        } catch (Throwable t) {
            android.util.Log.w(TAG, "applyPosterGlowToDrawer failed", t);
        }
    }

    private static String formatHexRgb(int color) {
        return String.format(java.util.Locale.US, "#%06X", color & 0x00FFFFFF);
    }

    private static String formatPosterGlowSummary(int intensity, int color) {
        return intensity + "%  •  " + formatHexRgb(color);
    }

    private static Integer parseHexColorSafe(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.startsWith("#")) s = s.substring(1);
        if (s.length() == 3) {
            char r = s.charAt(0), g = s.charAt(1), b = s.charAt(2);
            s = "" + r + r + g + g + b + b;
        }
        if (s.length() == 8) {
            s = s.substring(2); // strip alpha, keep RRGGBB
        }
        if (s.length() != 6) return null;
        try {
            return Integer.valueOf(0xFF000000 | Integer.parseInt(s, 16));
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Drawable createPosterGlowIconDrawable(final Context ctx, final int sizeDp, final int glowColor) {
        final int px = dp(ctx, sizeDp);
        final float d = dpf(ctx, 1f);
        return new Drawable() {
            private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final RectF rect = new RectF();
            @Override public void draw(Canvas canvas) {
                android.graphics.Rect b = getBounds();
                float pad = 2.5f * d;
                rect.set(b.left + pad, b.top + pad, b.right - pad, b.bottom - pad);
                float r = 4.5f * d;
                fillPaint.setColor(withAlphaRgb(glowColor, 0x33));
                canvas.drawRoundRect(rect, r, r, fillPaint);
                strokePaint.setStyle(Paint.Style.STROKE);
                strokePaint.setStrokeWidth(3.2f * d);
                strokePaint.setColor(withAlphaRgb(glowColor, 0x45));
                canvas.drawRoundRect(rect, r, r, strokePaint);
                strokePaint.setStrokeWidth(1.6f * d);
                strokePaint.setColor(0xFF000000 | (glowColor & 0x00FFFFFF));
                canvas.drawRoundRect(rect, r, r, strokePaint);
            }
            @Override public int getIntrinsicWidth() { return px; }
            @Override public int getIntrinsicHeight() { return px; }
            @Override public void setAlpha(int alpha) {}
            @Override public void setColorFilter(android.graphics.ColorFilter cf) {}
            @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        };
    }

    private static final class SampleGlowPosterView extends View {
        private int glowIntensity = DEFAULT_POSTER_GLOW_INTENSITY;
        private int glowColor = DEFAULT_POSTER_GLOW_COLOR;
        private final RectF cardRect = new RectF();
        private final Path cardClip = new Path();
        private final Paint bloomPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint artPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        SampleGlowPosterView(Context ctx, int intensity, int color) {
            super(ctx);
            this.glowIntensity = intensity;
            this.glowColor = color;
            bloomPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setStyle(Paint.Style.STROKE);
        }

        void updateGlow(int intensity, int color) {
            this.glowIntensity = Math.max(0, Math.min(100, intensity));
            this.glowColor = 0xFF000000 | (color & 0x00FFFFFF);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            float d = dpf(getContext(), 1f);
            float pad = 12f * d;
            float radius = 18f * d;
            cardRect.set(pad, pad, w - pad, h - pad);

            int[] bloomColors = computePosterGlowPalette(glowIntensity, glowColor, false);
            int[] rimColors = computePosterGlowPalette(glowIntensity, glowColor, true);

            // Outer soft ambient halo (matches PosterGlowDrawer's frosted bloom feel)
            if (glowIntensity > 0) {
                float factor = glowIntensity / 100f;
                bloomPaint.setShader(new LinearGradient(
                        cardRect.left, cardRect.top, cardRect.right, cardRect.bottom,
                        bloomColors, new float[] { 0f, 0.5f, 1f }, Shader.TileMode.CLAMP
                ));
                bloomPaint.setStrokeWidth(9f * d);
                bloomPaint.setAlpha(Math.round(110f * factor));
                canvas.drawRoundRect(cardRect, radius, radius, bloomPaint);

                bloomPaint.setStrokeWidth(4.5f * d);
                bloomPaint.setAlpha(Math.round(215f * factor));
                canvas.drawRoundRect(cardRect, radius, radius, bloomPaint);
            }

            // Clipped sample anime poster artwork
            cardClip.reset();
            cardClip.addRoundRect(cardRect, radius, radius, Path.Direction.CW);
            int save = canvas.save();
            canvas.clipPath(cardClip);

            artPaint.setShader(new LinearGradient(
                    0f, cardRect.top, 0f, cardRect.bottom,
                    new int[] { 0xFF1A1F3C, 0xFF3E294D, 0xFFC95A2E, 0xFF101116 },
                    new float[] { 0f, 0.42f, 0.72f, 1f },
                    Shader.TileMode.CLAMP
            ));
            canvas.drawRect(cardRect, artPaint);

            // Subtle glowing sun/moon disc
            artPaint.setShader(null);
            artPaint.setColor(0xDDFCE0A2);
            canvas.drawCircle(cardRect.centerX() + 18f * d, cardRect.top + 48f * d, 18f * d, artPaint);
            artPaint.setColor(0x30FFFFFF);
            canvas.drawCircle(cardRect.centerX() + 18f * d, cardRect.top + 48f * d, 29f * d, artPaint);

            // Silhouette hills
            Path hills = new Path();
            hills.moveTo(cardRect.left, cardRect.bottom);
            hills.lineTo(cardRect.left, cardRect.bottom - 52f * d);
            hills.quadTo(cardRect.centerX() - 18f * d, cardRect.bottom - 88f * d, cardRect.centerX() + 8f * d, cardRect.bottom - 56f * d);
            hills.quadTo(cardRect.right - 22f * d, cardRect.bottom - 78f * d, cardRect.right, cardRect.bottom - 44f * d);
            hills.lineTo(cardRect.right, cardRect.bottom);
            hills.close();
            artPaint.setColor(0xCC0D0E14);
            canvas.drawPath(hills, artPaint);

            // Sample card badge & title lines
            pillPaint.setColor(0xCC12141A);
            RectF badge = new RectF(cardRect.left + 10f * d, cardRect.top + 10f * d, cardRect.left + 50f * d, cardRect.top + 26f * d);
            canvas.drawRoundRect(badge, 6f * d, 6f * d, pillPaint);
            textPaint.setColor(0xFFFFFFFF);
            textPaint.setTextSize(8.5f * d);
            textPaint.setTypeface(Typeface.DEFAULT_BOLD);
            canvas.drawText("PREVIEW", badge.left + 6f * d, badge.bottom - 5f * d, textPaint);

            textPaint.setTextSize(12f * d);
            canvas.drawText("Sample Poster", cardRect.left + 12f * d, cardRect.bottom - 24f * d, textPaint);
            textPaint.setColor(0xB3FFFFFF);
            textPaint.setTextSize(9.5f * d);
            textPaint.setTypeface(Typeface.DEFAULT);
            canvas.drawText("Dub | Sub", cardRect.left + 12f * d, cardRect.bottom - 11f * d, textPaint);
            canvas.restoreToCount(save);

            // Crisp luminous rim border (top pass)
            if (glowIntensity > 0) {
                rimPaint.setShader(new LinearGradient(
                        cardRect.left, cardRect.top, cardRect.right, cardRect.bottom,
                        rimColors, new float[] { 0f, 0.5f, 1f }, Shader.TileMode.CLAMP
                ));
                rimPaint.setStrokeWidth(1.6f * d);
                rimPaint.setAlpha(255);
                canvas.drawRoundRect(cardRect, radius, radius, rimPaint);
            }
        }
    }

    private static void showPosterGlowDialog(final Object fragmentObj, final Context ctx, final Object prefObj) {
        showPosterGlowDialog(fragmentObj, ctx, prefObj, null, null);
    }

    private static void showPosterGlowDialog(
            final Object fragmentObj,
            final Context ctx,
            final Object prefObj,
            final TextView liveSummaryTv,
            final ImageView liveIconIv
    ) {
        try {
            final float d = dpf(ctx, 1f);
            final int[] stateIntensity = new int[] { getPosterGlowIntensity(ctx) };
            final int[] stateColor = new int[] { getPosterGlowColor(ctx) };
            final boolean[] suppressTextWatch = new boolean[] { false };

            final android.app.Dialog dialog = new android.app.Dialog(ctx);
            dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
            if (dialog.getWindow() != null) {
                dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            }

            LinearLayout card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            int pad = dp(ctx, 20f);
            card.setPadding(pad, dp(ctx, 18f), pad, dp(ctx, 14f));
            GradientDrawable cardBg = new GradientDrawable();
            cardBg.setCornerRadius(22f * d);
            cardBg.setColor(0xF212141A);
            cardBg.setStroke(Math.max(1, dp(ctx, 1f)), 0x42FFFFFF);
            card.setBackground(cardBg);

            // Title & subtitle
            TextView titleTv = new TextView(ctx);
            titleTv.setText("Poster Border Glow");
            titleTv.setTextColor(0xFFFFFFFF);
            titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
            titleTv.setTypeface(Typeface.DEFAULT_BOLD);
            card.addView(titleTv);

            TextView subTv = new TextView(ctx);
            subTv.setText("Adjust glow intensity and border hex color");
            subTv.setTextColor(0xA6FFFFFF);
            subTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            subLp.topMargin = dp(ctx, 2f);
            subLp.bottomMargin = dp(ctx, 10f);
            card.addView(subTv, subLp);

            // Sample Glow Poster live preview
            final SampleGlowPosterView preview = new SampleGlowPosterView(ctx, stateIntensity[0], stateColor[0]);
            LinearLayout.LayoutParams prevLp = new LinearLayout.LayoutParams(dp(ctx, 146f), dp(ctx, 204f));
            prevLp.gravity = Gravity.CENTER_HORIZONTAL;
            prevLp.bottomMargin = dp(ctx, 10f);
            card.addView(preview, prevLp);

            // Intensity header row
            LinearLayout intRow = new LinearLayout(ctx);
            intRow.setOrientation(LinearLayout.HORIZONTAL);
            intRow.setGravity(Gravity.CENTER_VERTICAL);
            TextView intLabel = new TextView(ctx);
            intLabel.setText("Glow Intensity");
            intLabel.setTextColor(0xE6FFFFFF);
            intLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            intLabel.setTypeface(Typeface.DEFAULT_BOLD);
            intRow.addView(intLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            final TextView intValueTv = new TextView(ctx);
            intValueTv.setText(stateIntensity[0] + "%");
            intValueTv.setTextColor(BRAND_ORANGE);
            intValueTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            intValueTv.setTypeface(Typeface.DEFAULT_BOLD);
            intRow.addView(intValueTv);
            card.addView(intRow);

            // Intensity SeekBar (0-100)
            final SeekBar seekBar = new SeekBar(ctx);
            seekBar.setMax(100);
            seekBar.setProgress(stateIntensity[0]);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                seekBar.setProgressTintList(ColorStateList.valueOf(BRAND_ORANGE));
                seekBar.setThumbTintList(ColorStateList.valueOf(BRAND_ORANGE));
            }
            LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sbLp.topMargin = dp(ctx, 4f);
            sbLp.bottomMargin = dp(ctx, 12f);
            card.addView(seekBar, sbLp);

            // Hex Color label
            TextView hexLabel = new TextView(ctx);
            hexLabel.setText("Border Color (Hex)");
            hexLabel.setTextColor(0xE6FFFFFF);
            hexLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            hexLabel.setTypeface(Typeface.DEFAULT_BOLD);
            LinearLayout.LayoutParams hlLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hlLp.bottomMargin = dp(ctx, 6f);
            card.addView(hexLabel, hlLp);

            // Color swatch + Hex EditText row
            LinearLayout hexRow = new LinearLayout(ctx);
            hexRow.setOrientation(LinearLayout.HORIZONTAL);
            hexRow.setGravity(Gravity.CENTER_VERTICAL);

            final View swatchView = new View(ctx);
            final GradientDrawable swatchBg = new GradientDrawable();
            swatchBg.setCornerRadius(10f * d);
            swatchBg.setColor(stateColor[0]);
            swatchBg.setStroke(Math.max(1, dp(ctx, 1f)), 0x66FFFFFF);
            swatchView.setBackground(swatchBg);
            LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(dp(ctx, 38f), dp(ctx, 38f));
            swLp.rightMargin = dp(ctx, 10f);
            hexRow.addView(swatchView, swLp);

            final EditText hexInput = new EditText(ctx);
            hexInput.setSingleLine(true);
            hexInput.setFilters(new InputFilter[] { new InputFilter.LengthFilter(9) });
            hexInput.setText(formatHexRgb(stateColor[0]));
            hexInput.setHint("#FFFFFF");
            hexInput.setHintTextColor(0x66FFFFFF);
            hexInput.setTextColor(0xFFFFFFFF);
            hexInput.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            hexInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            hexInput.setPadding(dp(ctx, 12f), dp(ctx, 8f), dp(ctx, 12f), dp(ctx, 8f));
            GradientDrawable inputBg = new GradientDrawable();
            inputBg.setCornerRadius(10f * d);
            inputBg.setColor(0xFF1B1E28);
            inputBg.setStroke(Math.max(1, dp(ctx, 1f)), 0x38FFFFFF);
            hexInput.setBackground(inputBg);
            hexRow.addView(hexInput, new LinearLayout.LayoutParams(0, dp(ctx, 38f), 1f));
            card.addView(hexRow);

            final TextView hexErrorTv = new TextView(ctx);
            hexErrorTv.setText("Enter a valid hex color (e.g. #F47521 or #00E5FF)");
            hexErrorTv.setTextColor(0xFFFF6B6B);
            hexErrorTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            hexErrorTv.setVisibility(View.GONE);
            LinearLayout.LayoutParams errLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            errLp.topMargin = dp(ctx, 4f);
            card.addView(hexErrorTv, errLp);

            // Quick color preset swatches
            final int[] presets = new int[] {
                    0xFFFFFFFF, 0xFFF47521, 0xFF00E5FF, 0xFFFF3D7F, 0xFFA855F7, 0xFFFFD54F
            };
            LinearLayout presetRow = new LinearLayout(ctx);
            presetRow.setOrientation(LinearLayout.HORIZONTAL);
            presetRow.setGravity(Gravity.CENTER_HORIZONTAL);
            LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            prLp.topMargin = dp(ctx, 12f);
            prLp.bottomMargin = dp(ctx, 14f);

            final View[] presetViews = new View[presets.length];
            final Runnable refreshPresetRings = new Runnable() {
                @Override
                public void run() {
                    for (int i = 0; i < presets.length; i++) {
                        boolean selected = ((presets[i] & 0x00FFFFFF) == (stateColor[0] & 0x00FFFFFF));
                        GradientDrawable dot = new GradientDrawable();
                        dot.setShape(GradientDrawable.OVAL);
                        dot.setColor(presets[i]);
                        dot.setStroke(dp(ctx, selected ? 2.5f : 1f), selected ? BRAND_ORANGE : 0x55FFFFFF);
                        presetViews[i].setBackground(dot);
                    }
                }
            };

            for (int i = 0; i < presets.length; i++) {
                final int presetColor = presets[i];
                View dot = new View(ctx);
                presetViews[i] = dot;
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(ctx, 30f), dp(ctx, 30f));
                if (i > 0) dlp.leftMargin = dp(ctx, 10f);
                dot.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        stateColor[0] = presetColor;
                        swatchBg.setColor(presetColor);
                        hexErrorTv.setVisibility(View.GONE);
                        suppressTextWatch[0] = true;
                        hexInput.setText(formatHexRgb(presetColor));
                        hexInput.setSelection(hexInput.getText().length());
                        suppressTextWatch[0] = false;
                        preview.updateGlow(stateIntensity[0], stateColor[0]);
                        refreshPresetRings.run();
                    }
                });
                presetRow.addView(dot, dlp);
            }
            refreshPresetRings.run();
            card.addView(presetRow, prLp);

            // Live listeners
            seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                    stateIntensity[0] = progress;
                    intValueTv.setText(progress + "%");
                    preview.updateGlow(progress, stateColor[0]);
                }
                @Override public void onStartTrackingTouch(SeekBar sb) {}
                @Override public void onStopTrackingTouch(SeekBar sb) {}
            });

            hexInput.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
                @Override
                public void afterTextChanged(Editable s) {
                    if (suppressTextWatch[0]) return;
                    Integer parsed = parseHexColorSafe(s != null ? s.toString() : null);
                    if (parsed != null) {
                        stateColor[0] = parsed.intValue();
                        swatchBg.setColor(stateColor[0]);
                        hexErrorTv.setVisibility(View.GONE);
                        preview.updateGlow(stateIntensity[0], stateColor[0]);
                        refreshPresetRings.run();
                    } else {
                        hexErrorTv.setVisibility(View.VISIBLE);
                    }
                }
            });

            // Action buttons row
            LinearLayout btnRow = new LinearLayout(ctx);
            btnRow.setOrientation(LinearLayout.HORIZONTAL);
            btnRow.setGravity(Gravity.CENTER_VERTICAL);

            TextView resetBtn = new TextView(ctx);
            resetBtn.setText("Reset");
            resetBtn.setTextColor(0xB3FFFFFF);
            resetBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            resetBtn.setPadding(dp(ctx, 10f), dp(ctx, 8f), dp(ctx, 10f), dp(ctx, 8f));
            resetBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    stateIntensity[0] = DEFAULT_POSTER_GLOW_INTENSITY;
                    stateColor[0] = DEFAULT_POSTER_GLOW_COLOR;
                    seekBar.setProgress(DEFAULT_POSTER_GLOW_INTENSITY);
                    intValueTv.setText(DEFAULT_POSTER_GLOW_INTENSITY + "%");
                    swatchBg.setColor(DEFAULT_POSTER_GLOW_COLOR);
                    hexErrorTv.setVisibility(View.GONE);
                    suppressTextWatch[0] = true;
                    hexInput.setText(formatHexRgb(DEFAULT_POSTER_GLOW_COLOR));
                    hexInput.setSelection(hexInput.getText().length());
                    suppressTextWatch[0] = false;
                    preview.updateGlow(stateIntensity[0], stateColor[0]);
                    refreshPresetRings.run();
                }
            });
            btnRow.addView(resetBtn);

            View spacer = new View(ctx);
            btnRow.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

            TextView cancelBtn = new TextView(ctx);
            cancelBtn.setText("Cancel");
            cancelBtn.setTextColor(0xCCFFFFFF);
            cancelBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            cancelBtn.setPadding(dp(ctx, 14f), dp(ctx, 8f), dp(ctx, 14f), dp(ctx, 8f));
            cancelBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { dialog.dismiss(); }
            });
            btnRow.addView(cancelBtn);

            TextView applyBtn = new TextView(ctx);
            applyBtn.setText("Apply");
            applyBtn.setTextColor(0xFF0B0C10);
            applyBtn.setTypeface(Typeface.DEFAULT_BOLD);
            applyBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            applyBtn.setPadding(dp(ctx, 18f), dp(ctx, 8f), dp(ctx, 18f), dp(ctx, 8f));
            GradientDrawable applyBg = new GradientDrawable();
            applyBg.setCornerRadius(16f * d);
            applyBg.setColor(BRAND_ORANGE);
            applyBtn.setBackground(applyBg);
            LinearLayout.LayoutParams apLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            apLp.leftMargin = dp(ctx, 6f);
            applyBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Integer parsed = parseHexColorSafe(hexInput.getText().toString());
                    if (parsed == null) {
                        hexErrorTv.setVisibility(View.VISIBLE);
                        return;
                    }
                    stateColor[0] = parsed.intValue();
                    setPosterGlowConfig(ctx, stateIntensity[0], stateColor[0]);
                    String summary = formatPosterGlowSummary(stateIntensity[0], stateColor[0]);
                    Drawable updatedIcon = null;
                    try {
                        updatedIcon = createPosterGlowIconDrawable(ctx, 24, stateColor[0]);
                    } catch (Throwable ignored) {}
                    if (liveSummaryTv != null) {
                        liveSummaryTv.setText(summary);
                    }
                    if (liveIconIv != null && updatedIcon != null) {
                        liveIconIv.setImageDrawable(updatedIcon);
                    }
                    if (prefObj != null) {
                        try {
                            setFieldValue(prefObj, "i", summary);
                            if (updatedIcon != null) {
                                setFieldValue(prefObj, "k", updatedIcon);
                            }
                            try {
                                prefObj.getClass().getMethod("j").invoke(prefObj);
                            } catch (Throwable ignoredJ) {
                                try {
                                    Method notify = prefObj.getClass().getDeclaredMethod("g");
                                    notify.setAccessible(true);
                                    notify.invoke(prefObj);
                                } catch (Throwable ignoredG) {}
                            }
                        } catch (Throwable ignored) {}
                    }
                    Toast.makeText(
                            ctx,
                            "Poster Glow: " + summary,
                            Toast.LENGTH_SHORT
                    ).show();
                    dialog.dismiss();
                    Object maybeAct = invokeZeroArg(fragmentObj, "getActivity");
                    Activity act = (maybeAct instanceof Activity) ? (Activity) maybeAct : findActivity(ctx);
                    if (act != null && act.getWindow() != null && act.getWindow().getDecorView() != null) {
                        act.getWindow().getDecorView().postInvalidate();
                    }
                }
            });
            btnRow.addView(applyBtn, apLp);
            card.addView(btnRow);

            dialog.setContentView(card);
            if (dialog.getWindow() != null) {
                int maxW = Math.min(dp(ctx, 340f), ctx.getResources().getDisplayMetrics().widthPixels - dp(ctx, 36f));
                dialog.getWindow().setLayout(maxW, ViewGroup.LayoutParams.WRAP_CONTENT);
            }
            dialog.show();
        } catch (Throwable t) {
            android.util.Log.w(TAG, "showPosterGlowDialog failed", t);
        }
    }

    private static Object[] findGroupAndPrefByTitle(Object group, String targetTitle) {
        if (group == null || targetTitle == null) return null;
        try {
            Object listObj = getFieldValue(group, "P");
            if (listObj instanceof List) {
                List<?> list = (List<?>) listObj;
                for (Object item : list) {
                    if (item == null) continue;
                    Object titleObj = getFieldValue(item, "h");
                    if (titleObj != null && targetTitle.equalsIgnoreCase(titleObj.toString().trim())) {
                        return new Object[] { group, item };
                    }
                    Object[] nested = findGroupAndPrefByTitle(item, targetTitle);
                    if (nested != null) return nested;
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    public static String getDownloadLocationKey(Context ctx) {
        if (ctx == null) return "internal";
        try {
            return ctx.getSharedPreferences("liquid_glass_prefs", Context.MODE_PRIVATE)
                    .getString("download_location", "internal");
        } catch (Throwable ignored) {
            return "internal";
        }
    }

    private static String getDownloadLocationLabel(Context ctx) {
        String key = getDownloadLocationKey(ctx);
        if ("sdcard".equals(key)) return "SD Card";
        if ("otg".equals(key)) return "OTG / USB";
        return "Internal Storage";
    }

    private static void showDownloadLocationDialog(final Context ctx, final Object prefObj) {
        try {
            final float d = ctx.getResources().getDisplayMetrics().density;
            final android.app.Dialog dialog = new android.app.Dialog(ctx);
            dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
            if (dialog.getWindow() != null) {
                dialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            }

            LinearLayout root = new LinearLayout(ctx);
            root.setOrientation(LinearLayout.VERTICAL);
            int pad = Math.round(18f * d);
            root.setPadding(pad, pad, pad, pad);
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
            bg.setColor(Color.argb(128, 18, 22, 32)); // 50% transparency
            bg.setCornerRadius(24f * d);
            bg.setStroke(Math.max(1, Math.round(1.0f * d)), Color.argb(100, 255, 255, 255));
            root.setBackground(bg);

            TextView title = new TextView(ctx);
            title.setText("Download Location");
            title.setTextColor(Color.WHITE);
            title.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 18f);
            title.setTypeface(null, android.graphics.Typeface.BOLD);
            title.setPadding(0, 0, 0, Math.round(12f * d));
            root.addView(title);

            final String current = getDownloadLocationKey(ctx);
            final String[] keys = { "internal", "sdcard", "otg" };
            final String[] labels = { "Internal Storage", "SD Card", "OTG / USB" };

            for (int i = 0; i < keys.length; i++) {
                final String k = keys[i];
                final String lbl = labels[i];
                TextView row = new TextView(ctx);
                boolean selected = k.equals(current);
                row.setText((selected ? "●  " : "○  ") + lbl);
                row.setTextColor(selected ? Color.parseColor("#F47521") : Color.WHITE);
                row.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15.5f);
                row.setPadding(Math.round(12f * d), Math.round(12f * d), Math.round(12f * d), Math.round(12f * d));
                row.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        ctx.getSharedPreferences("liquid_glass_prefs", Context.MODE_PRIVATE)
                                .edit().putString("download_location", k).apply();
                        try {
                            setFieldValue(prefObj, "i", lbl);
                            Method notifyChanged = prefObj.getClass().getMethod("j");
                            notifyChanged.invoke(prefObj);
                        } catch (Throwable ignored) {}
                        Toast.makeText(ctx, "Download Location: " + lbl, Toast.LENGTH_SHORT).show();
                        dialog.dismiss();
                    }
                });
                root.addView(row);
            }

            dialog.setContentView(root);
            dialog.show();
            if (dialog.getWindow() != null) {
                int w = Math.min(Math.round(300f * d), ctx.getResources().getDisplayMetrics().widthPixels - Math.round(48f * d));
                dialog.getWindow().setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT);
            }
        } catch (Throwable t) {
            android.util.Log.w(TAG, "showDownloadLocationDialog failed", t);
        }
    }

    @SuppressWarnings("unchecked")
    private static void attachChildToGroup(Object group, Object child, Object prefManager) {
        try {
            List<Object> children = (List<Object>) getFieldValue(group, "V");
            if (children != null && !children.contains(child)) {
                children.add(child);
            }
            setFieldValue(child, "I", group);
            if (prefManager != null) {
                Class<?> pmCls = prefManager.getClass();
                Method jMethod = findMethod(child.getClass(), "j", pmCls);
                if (jMethod != null) {
                    jMethod.invoke(child, prefManager);
                }
            }
        } catch (Throwable t) {
            android.util.Log.w(TAG, "attachChildToGroup failed", t);
        }
    }

    @SuppressWarnings("unchecked")
    private static Object findPreferenceInGroup(Object group, String key) {
        if (group == null || key == null) return null;
        try {
            Object ownKey = getFieldValue(group, "l");
            if (key.equals(ownKey)) return group;
            Object childrenObj = getFieldValue(group, "V");
            if (childrenObj instanceof List<?>) {
                for (Object c : (List<Object>) childrenObj) {
                    Object found = findPreferenceInGroup(c, key);
                    if (found != null) return found;
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    @SuppressWarnings("unchecked")
    private static boolean containsPreference(Object group, Object target) {
        if (group == null || target == null) return false;
        if (group == target) return true;
        try {
            Object childrenObj = getFieldValue(group, "V");
            if (childrenObj instanceof List<?>) {
                for (Object c : (List<Object>) childrenObj) {
                    if (containsPreference(c, target)) return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static Object findSampleRegularPreference(List<Object> topList, Object prefPin) {
        for (Object item : topList) {
            if (item == null || item == prefPin) continue;
            String name = item.getClass().getName();
            if (!name.contains("Category") && !name.contains("Switch")) {
                return item;
            }
        }
        return null;
    }

    private static Field findField(Class<?> cls, String name) {
        Class<?> cur = cls;
        while (cur != null && cur != Object.class) {
            try {
                Field f = cur.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
                cur = cur.getSuperclass();
            }
        }
        return null;
    }

    private static Method findMethod(Class<?> cls, String name, Class<?>... params) {
        Class<?> cur = cls;
        while (cur != null && cur != Object.class) {
            try {
                Method m = cur.getDeclaredMethod(name, params);
                m.setAccessible(true);
                return m;
            } catch (NoSuchMethodException ignored) {
                cur = cur.getSuperclass();
            }
        }
        return null;
    }

    public static Object getFieldValue(Object target, String name) {
        if (target == null) return null;
        try {
            Field f = findField(target.getClass(), name);
            return f != null ? f.get(target) : null;
        } catch (Throwable t) {
            return null;
        }
    }

    public static Object invokeZeroArg(Object target, String name) {
        if (target == null) return null;
        try {
            Method m = findMethod(target.getClass(), name);
            return m != null ? m.invoke(target) : null;
        } catch (Throwable t) {
            return null;
        }
    }

    static void setFieldValue(Object target, String name, Object val) {
        if (target == null) return;
        try {
            Field f = findField(target.getClass(), name);
            if (f != null) f.set(target, val);
        } catch (Throwable ignored) {}
    }

    private static int getIntField(Object target, String name, int fallback) {
        if (target == null) return fallback;
        try {
            Field f = findField(target.getClass(), name);
            return f != null ? f.getInt(target) : fallback;
        } catch (Throwable t) {
            return fallback;
        }
    }

    private static void setIntField(Object target, String name, int val) {
        if (target == null) return;
        try {
            Field f = findField(target.getClass(), name);
            if (f != null) f.setInt(target, val);
        } catch (Throwable ignored) {}
    }

    private static boolean getBooleanField(Object target, String name, boolean fallback) {
        if (target == null) return fallback;
        try {
            Field f = findField(target.getClass(), name);
            return f != null ? f.getBoolean(target) : fallback;
        } catch (Throwable t) {
            return fallback;
        }
    }

    private static void setBooleanField(Object target, String name, boolean val) {
        if (target == null) return;
        try {
            Field f = findField(target.getClass(), name);
            if (f != null) f.setBoolean(target, val);
        } catch (Throwable ignored) {}
    }

    private static void invokeBooleanMethod(Object target, String name, boolean val) {
        if (target == null) return;
        try {
            Method m = findMethod(target.getClass(), name, boolean.class);
            if (m != null) m.invoke(target, Boolean.valueOf(val));
        } catch (Throwable ignored) {}
    }

    // ==========================================
    // Hierarchy & Tab Styling Helpers
    // ==========================================

    private static View findCastMiniController(ViewGroup parent) {
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            if (child.getClass().getName().contains("CastMiniControllerLayout")) {
                return child;
            }
        }
        return null;
    }

    private static void updateCastMiniMargin(View castMini, int bottomMarginPx) {
        ViewGroup.LayoutParams raw = castMini.getLayoutParams();
        if (raw instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) raw;
            int target = (castMini.getVisibility() == View.VISIBLE) ? bottomMarginPx : 0;
            if (lp.bottomMargin != target) {
                lp.bottomMargin = target;
                castMini.setLayoutParams(lp);
            }
        }
    }

    private static LiquidGlassDockContainer findDockInActivity(Activity activity) {
        View decor = activity.getWindow() != null ? activity.getWindow().getDecorView() : null;
        if (!(decor instanceof ViewGroup)) return null;
        return findDockRecursive((ViewGroup) decor);
    }

    private static LiquidGlassDockContainer findDockRecursive(ViewGroup root) {
        for (int i = 0; i < root.getChildCount(); i++) {
            View c = root.getChildAt(i);
            if (c instanceof LiquidGlassDockContainer) {
                return (LiquidGlassDockContainer) c;
            }
            if (c instanceof ViewGroup) {
                LiquidGlassDockContainer found = findDockRecursive((ViewGroup) c);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static boolean isSelfOrAncestor(View candidate, View target) {
        if (candidate == null || target == null) return false;
        if (candidate == target) return true;
        ViewParent p = target.getParent();
        while (p instanceof View) {
            if (p == candidate) return true;
            p = p.getParent();
        }
        return false;
    }

    private static View findComposeBackdropSource(View dockView) {
        if (dockView == null) return null;
        View root = dockView.getRootView();
        if (root == null) return null;

        // Prefer Crunchyroll's Compose FragmentContainerView (0x7f0b0731) which is a SIBLING of dockView,
        // avoiding any RenderNode parent-child graph cycle in HWUI RenderThread.
        View primary = root.findViewById(0x7f0b0731);
        if (primary != null && primary.getVisibility() == View.VISIBLE && !isSelfOrAncestor(primary, dockView)) {
            return primary;
        }
        return findNonAncestorFragmentContainer(root, dockView);
    }

    private static View findNonAncestorFragmentContainer(View node, View dockView) {
        if (node == null || node == dockView) return null;
        if (node.getClass().getName().contains("FragmentContainerView")
                && node.getVisibility() == View.VISIBLE
                && !isSelfOrAncestor(node, dockView)) {
            return node;
        }
        if (node instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) node;
            for (int i = 0; i < vg.getChildCount(); i++) {
                View found = findNonAncestorFragmentContainer(vg.getChildAt(i), dockView);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static int resolveVisualIndexForTabKey(ViewGroup bottomBar, int tabKey) {
        List<View> visible = collectVisibleTabItems(bottomBar);
        if (visible.isEmpty()) return -1;
        try {
            Field bField = bottomBar.getClass().getField("b");
            Object mapObj = bField.get(bottomBar);
            if (mapObj instanceof Map<?, ?>) {
                Object targetView = ((Map<?, ?>) mapObj).get(Integer.valueOf(tabKey));
                if (targetView instanceof View) {
                    int idx = visible.indexOf(targetView);
                    if (idx >= 0) return idx;
                }
            }
        } catch (Throwable ignored) {}
        if (tabKey >= 0 && tabKey < visible.size()) {
            return tabKey;
        }
        if (tabKey == 4) {
            return visible.size() - 1;
        }
        return -1;
    }

    private static List<View> collectVisibleTabItems(ViewGroup bottomBar) {
        List<View> items = new ArrayList<View>();
        ViewGroup row = bottomBar;
        if (bottomBar.getChildCount() > 0 && bottomBar.getChildAt(0) instanceof ViewGroup) {
            View first = bottomBar.getChildAt(0);
            if (!first.getClass().getName().endsWith("BottomNavigationTabItemLayout")) {
                row = (ViewGroup) first;
            }
        }
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            if (child.getVisibility() == View.VISIBLE
                    && child.getClass().getName().endsWith("BottomNavigationTabItemLayout")) {
                items.add(child);
            }
        }
        return items;
    }

    private static boolean isAccountTabItem(ViewGroup bottomBar, View tabItem, int visualIndex, int totalVisible) {
        try {
            Field bField = bottomBar.getClass().getField("b");
            Object mapObj = bField.get(bottomBar);
            if (mapObj instanceof Map<?, ?>) {
                Object settingsView = ((Map<?, ?>) mapObj).get(Integer.valueOf(4));
                if (settingsView == tabItem) return true;
            }
        } catch (Throwable ignored) {}
        return visualIndex == totalVisible - 1;
    }

    private static void styleVisibleTabs(ViewGroup bottomBar, int selectedVisualIndex, boolean animateIconScale) {
        List<View> tabs = collectVisibleTabItems(bottomBar);
        int count = tabs.size();
        for (int i = 0; i < count; i++) {
            View tab = tabs.get(i);
            boolean selected = (i == selectedVisualIndex);
            boolean isAccount = isAccountTabItem(bottomBar, tab, i, count);
            styleSingleTabItem(tab, selected, isAccount, animateIconScale);
        }
    }

    private static void styleSingleTabItem(View tabView, boolean selected, boolean isAccount, boolean animateScale) {
        tabView.setBackground(null);
        // Tighter vertical padding for compact YouTube-style pill dock
        int padTop = dp(tabView.getContext(), 6);
        int padBottom = dp(tabView.getContext(), 6);
        tabView.setPadding(dp(tabView.getContext(), 2), padTop, dp(tabView.getContext(), 2), padBottom);
        if (tabView instanceof LinearLayout) {
            ((LinearLayout) tabView).setGravity(Gravity.CENTER);
        }

        // If first child is ConstraintLayout from bottom_navigation_tab_item, compact its padding too
        if (tabView instanceof ViewGroup && ((ViewGroup) tabView).getChildCount() > 0) {
            View inner = ((ViewGroup) tabView).getChildAt(0);
            inner.setPadding(0, dp(tabView.getContext(), 2), 0, dp(tabView.getContext(), 2));
            inner.setBackground(null);
        }

        ImageView icon = findIconImageView(tabView);
        TextView label = findTabLabelView(tabView);
        boolean glassOn = isLiquidGlassEnabledCached();
        LiquidGlassNavBarStyle.Config stCfg = LiquidGlassNavBarStyle.getCachedConfig(tabView.getContext());
        int micaC = (stCfg.styleId == LiquidGlassNavBarStyle.STYLE_MICA)
                ? LiquidGlassNavBarStyle.resolveMicaColor(tabView.getContext()) : 0;
        boolean lightSurf = glassOn && LiquidGlassNavBarStyle.GlassStyleRenderer.isLightSurfaceStatic(stCfg, micaC);
        int activeCol = (stCfg.styleId == LiquidGlassNavBarStyle.STYLE_TINTED_STAINED && !lightSurf)
                ? 0xFFFFFFFF : BRAND_ORANGE;
        int inactiveIconCol = lightSurf ? 0xCC181B24 : 0xCCFFFFFF;
        int inactiveTextCol = lightSurf ? 0xCC181B24 : 0xB8FFFFFF;

        if (isAccount) {
            applyAccountTabStyle(tabView, selected);
        } else if (icon != null) {
            int tintColor = glassOn
                    ? (selected ? activeCol : inactiveIconCol)
                    : (selected ? 0xFFFF640A : 0xFFA0A0A0);
            icon.setColorFilter(tintColor, PorterDuff.Mode.SRC_IN);
            icon.setImageTintList(ColorStateList.valueOf(tintColor));
            icon.setAlpha(1.0f);
        }

        if (icon != null) {
            float targetScale = (glassOn && selected) ? 1.08f : 1.0f;
            if (animateScale) {
                icon.animate()
                        .scaleX(targetScale)
                        .scaleY(targetScale)
                        .setDuration(280L)
                        .setInterpolator(new PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f))
                        .start();
            } else {
                icon.setScaleX(targetScale);
                icon.setScaleY(targetScale);
            }
        }

        if (label != null) {
            int textColor = glassOn
                    ? (selected ? activeCol : inactiveTextCol)
                    : (selected ? 0xFFFF640A : 0xFFA0A0A0);
            label.setTextColor(textColor);
            label.setTypeface(Typeface.create(Typeface.DEFAULT, selected ? Typeface.BOLD : Typeface.NORMAL));
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            label.setMaxLines(1);
            label.setSingleLine(true);
            label.setEllipsize(TextUtils.TruncateAt.END);
            boolean useShadow = glassOn && !lightSurf;
            label.setShadowLayer(useShadow ? 3.0f : 0f, 0f, useShadow ? 1.0f : 0f, useShadow ? 0x66000000 : 0);
        }
    }

    private static void applyAccountTabStyle(View tabView, boolean selected) {
        if (!LiquidGlassFeatures.isNavAccountAvatarStyle()) return;
        ImageView icon = findIconImageView(tabView);
        TextView label = findTabLabelView(tabView);
        boolean glassOn = isLiquidGlassEnabledCached();
        LiquidGlassNavBarStyle.Config stCfg = LiquidGlassNavBarStyle.getCachedConfig(tabView.getContext());
        int micaC = (stCfg.styleId == LiquidGlassNavBarStyle.STYLE_MICA)
                ? LiquidGlassNavBarStyle.resolveMicaColor(tabView.getContext()) : 0;
        boolean lightSurf = glassOn && LiquidGlassNavBarStyle.GlassStyleRenderer.isLightSurfaceStatic(stCfg, micaC);
        if (icon != null) {
            // CRITICAL: Keep Account profile photo full-color (clear any tint)
            icon.clearColorFilter();
            icon.setImageTintList(null);
            icon.setAlpha(selected ? 1.0f : 0.90f);

            int pad = dp(tabView.getContext(), 1.5f);
            icon.setPadding(pad, pad, pad, pad);
            GradientDrawable ring = new GradientDrawable();
            ring.setShape(GradientDrawable.OVAL);
            ring.setColor(Color.TRANSPARENT);
            ring.setStroke(dp(tabView.getContext(), selected ? 1.6f : 1.0f),
                    selected ? (glassOn ? 0xCCF47521 : 0xF0FFFFFF) : (lightSurf ? 0x55181B24 : 0x48FFFFFF));
            icon.setBackground(ring);
        }
        if (label != null) {
            int selCol = glassOn ? ((stCfg.styleId == LiquidGlassNavBarStyle.STYLE_TINTED_STAINED && !lightSurf) ? 0xFFFFFFFF : BRAND_ORANGE) : 0xFFFFFFFF;
            int unselCol = lightSurf ? 0xCC181B24 : 0xB8FFFFFF;
            label.setTextColor(selected ? selCol : unselCol);
            label.setTypeface(Typeface.create(Typeface.DEFAULT, selected ? Typeface.BOLD : Typeface.NORMAL));
            boolean useShadow = glassOn && !lightSurf;
            label.setShadowLayer(useShadow ? 3.0f : 0f, 0f, useShadow ? 1.0f : 0f, useShadow ? 0x66000000 : 0);
        }
    }

    private static ImageView findIconImageView(View root) {
        List<ImageView> images = new ArrayList<ImageView>();
        collectViewsByType(root, ImageView.class, images);
        if (images.isEmpty()) return null;
        // Larger ImageView (24dp vs 12dp notification badge) is always the main tab icon/avatar
        ImageView best = images.get(0);
        for (int i = 1; i < images.size(); i++) {
            ImageView iv = images.get(i);
            int bestSize = best.getLayoutParams() != null ? best.getLayoutParams().width : 0;
            int ivSize = iv.getLayoutParams() != null ? iv.getLayoutParams().width : 0;
            if (ivSize > bestSize) {
                best = iv;
            }
        }
        return best;
    }

    private static TextView findTabLabelView(View root) {
        List<TextView> texts = new ArrayList<TextView>();
        collectViewsByType(root, TextView.class, texts);
        return texts.isEmpty() ? null : texts.get(0);
    }

    private static <T extends View> void collectViewsByType(View root, Class<T> cls, List<T> out) {
        if (cls.isInstance(root)) {
            out.add(cls.cast(root));
        }
        if (root instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) root;
            for (int i = 0; i < vg.getChildCount(); i++) {
                collectViewsByType(vg.getChildAt(i), cls, out);
            }
        }
    }

    private static int extractBottomNavInset(View view, WindowInsets insets) {
        // Avoid double-padding if android.R.id.content already applied 3-button nav bottom padding
        if (view != null && view.getId() != android.R.id.content) {
            try {
                View root = view.getRootView();
                if (root != null) {
                    View content = root.findViewById(android.R.id.content);
                    if (content != null) {
                        Object applied = content.getTag(TAG_THREE_BTN_INSET_APPLIED);
                        if (applied instanceof Integer && ((Integer) applied).intValue() > 0) {
                            return 0;
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }
        int inset = 0;
        if (insets != null) {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets nav = insets.getInsets(WindowInsets.Type.navigationBars());
                inset = Math.max(nav.bottom, insets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom);
            } else {
                inset = insets.getSystemWindowInsetBottom();
            }
        }
        if (inset == 0 && view != null) {
            try {
                WindowInsets rootInsets = view.getRootWindowInsets();
                if (rootInsets != null) {
                    if (Build.VERSION.SDK_INT >= 30) {
                        android.graphics.Insets nav = rootInsets.getInsetsIgnoringVisibility(
                                WindowInsets.Type.navigationBars());
                        inset = Math.max(inset, nav.bottom);
                    } else {
                        inset = Math.max(inset, rootInsets.getSystemWindowInsetBottom());
                    }
                }
            } catch (Throwable ignored) {}
        }
        if (inset == 0 && view != null) {
            try {
                Context ctx = view.getContext();
                int mode = android.provider.Settings.Secure.getInt(
                        ctx.getContentResolver(), "navigation_mode", -1);
                if (mode == 0 || mode == 1) {
                    int resId = ctx.getResources().getIdentifier("navigation_bar_height", "dimen", "android");
                    if (resId > 0) {
                        inset = ctx.getResources().getDimensionPixelSize(resId);
                    }
                }
            } catch (Throwable ignored) {}
        }
        return inset;
    }

    private static int computeDockHorizontalMargin(Context ctx) {
        int screenWidth = ctx.getResources().getDisplayMetrics().widthPixels;
        int minSide = dp(ctx, 8);
        int maxPillWidth = dp(ctx, 480);
        if (screenWidth - (2 * minSide) > maxPillWidth) {
            return (screenWidth - maxPillWidth) / 2;
        }
        return minSide;
    }

    public static int dp(Context ctx, float dp) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, dp, ctx.getResources().getDisplayMetrics()));
    }

    public static float dpf(Context ctx, float dp) {
        return TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, dp, ctx.getResources().getDisplayMetrics());
    }

    // ==========================================
    // Genuine Liquid Glass Floating Dock Container
    // ==========================================

    public static class LiquidGlassDockContainer extends FrameLayout {
        private final boolean hostsViewTabs;
        private View backdropSource;
        private ViewGroup boundBottomBar;

        private int selectedVisualIndex = 0;
        private int composeTabCount = 5;
        private float animatedCapsuleCenterX = -1f;
        private float animatedCapsuleWidth = -1f;
        private float capsuleGlowBoost = 0f;
        private float capsuleLift = 0f;          // 0 = resting inside bar, 1 = fully inflated & lifted above/below
        private float capsuleStretchX = 0f;      // velocity-driven horizontal elongation (px)
        private boolean isDraggingCapsule = false;
        private int dragHoveredTab = -1;
        private int settlingTargetTab = -1;
        private boolean capsuleAnimating = false;
        private ValueAnimator capsuleAnimator;
        private ValueAnimator liftAnimator;
        private WeakReference<FloatingLensOverlayView> lensOverlayRef = null;
        private final RectF liveLensRect = new RectF();
        private final int[] tmpDockLoc = new int[2];
        private final int[] tmpOverlayLoc = new int[2];

        private boolean backdropDirty = true;
        private boolean selfAnimationFrame = false;
        private long lastCaptureMs = 0L;

        private final Path pillClipPath = new Path();
        private final RectF pillRect = new RectF();
        private final RectF capsuleRect = new RectF();
        private final RectF innerBorderRect = new RectF();

        private final Paint outerShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint smokyBodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint topSheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimOuterPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimInnerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        private final Paint capsuleShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint capsuleFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint capsuleGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint capsuleBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        // Customizable 12-style glass renderer + subtle ambient shimmer animator
        private final LiquidGlassNavBarStyle.GlassStyleRenderer styleRenderer =
                new LiquidGlassNavBarStyle.GlassStyleRenderer();
        private float ambientPhase = 0f;
        private ValueAnimator ambientAnimator = null;
        private int lastAppliedBlurVal = -1;
        private int lastAppliedCornerVal = -1;

        // GPU RenderNode / RenderEffect / AGSL state (API 29+/31+/33+)
        private Object gpuBackdropNode = null;
        private boolean gpuBackdropRecorded = false;
        private int recordedW = 0;
        private int recordedH = 0;
        private int bleedPx = 0;

        // Software 1/4x StackBlur fallback buffer (API 26-30 or software canvas)
        private Bitmap blurBitmap = null;
        private Canvas blurCanvas = null;
        private BitmapShader blurShader = null;
        private BitmapShader refractEdgeShader = null;
        private final Matrix shaderMatrix = new Matrix();
        private final Matrix refractMatrix = new Matrix();
        private final Paint blurBitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint refractRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

        private ViewTreeObserver observedVto = null;

        private final ViewTreeObserver.OnPreDrawListener preDrawListener = new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                onBackdropPreDraw();
                return true;
            }
        };

        private final ViewTreeObserver.OnScrollChangedListener scrollChangedListener = new ViewTreeObserver.OnScrollChangedListener() {
            @Override
            public void onScrollChanged() {
                backdropDirty = true;
                postInvalidateOnAnimation();
            }
        };

        private final ViewTreeObserver.OnGlobalLayoutListener globalLayoutListener = new ViewTreeObserver.OnGlobalLayoutListener() {
            @Override
            public void onGlobalLayout() {
                backdropDirty = true;
                invalidate();
            }
        };

        public LiquidGlassDockContainer(Context ctx, View backdropSource, boolean hostsViewTabs) {
            super(ctx);
            this.backdropSource = backdropSource;
            this.hostsViewTabs = hostsViewTabs;
            this.bleedPx = dp(ctx, 18);

            setWillNotDraw(false);
            setClipChildren(false);
            setClipToPadding(false);
            setLayerType(View.LAYER_TYPE_HARDWARE, null);
            setElevation(dpf(ctx, 14f));
            setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    int w = view.getWidth();
                    int h = view.getHeight();
                    if (w > 0 && h > 0) {
                        outline.setRoundRect(0, 0, w, h, h * 0.5f);
                    }
                }
            });
            setClipToOutline(false);

            initPaints();
            if (!hostsViewTabs && sComposeLastSelectedIndex >= 0) {
                selectedVisualIndex = sComposeLastSelectedIndex;
            } else if (hostsViewTabs && sLastSelectedVisualIndex >= 0) {
                selectedVisualIndex = sLastSelectedVisualIndex;
            }
        }

        private void initPaints() {
            outerShadowPaint.setColor(0x52000000);
            outerShadowPaint.setMaskFilter(new BlurMaskFilter(dpf(getContext(), 10f), BlurMaskFilter.Blur.NORMAL));

            rimOuterPaint.setStyle(Paint.Style.STROKE);
            rimOuterPaint.setStrokeWidth(dpf(getContext(), 1.25f));

            rimInnerPaint.setStyle(Paint.Style.STROKE);
            rimInnerPaint.setStrokeWidth(dpf(getContext(), 0.9f));

            capsuleShadowPaint.setColor(0x38000000);
            capsuleShadowPaint.setMaskFilter(new BlurMaskFilter(dpf(getContext(), 4f), BlurMaskFilter.Blur.NORMAL));

            capsuleBorderPaint.setStyle(Paint.Style.STROKE);
            capsuleBorderPaint.setStrokeWidth(dpf(getContext(), 1.0f));
        }

        public void bindBottomNavigationBarLayout(ViewGroup bottomBar) {
            this.boundBottomBar = bottomBar;
        }

        public ViewGroup getBoundBottomBar() {
            return boundBottomBar;
        }

        public View getBackdropSource() {
            return backdropSource;
        }

        public void attachBackdropSource(View source) {
            if (this.backdropSource == source) return;
            detachListeners();
            this.backdropSource = source;
            this.backdropDirty = true;
            attachListeners();
            scheduleSettleCaptures();
        }

        public void setComposeTabCount(int count) {
            if (this.composeTabCount != count) {
                this.composeTabCount = count;
                animatedCapsuleCenterX = -1f;
                invalidate();
            }
        }

        public int getSelectedVisualIndex() {
            return selectedVisualIndex;
        }

        public void snapToVisualIndex(int visualIndex) {
            this.selectedVisualIndex = visualIndex;
            if (hostsViewTabs) sLastSelectedVisualIndex = visualIndex;
            animatedCapsuleCenterX = -1f;
            invalidate();
        }

        public void animateToVisualIndex(int newVisualIndex) {
            int oldIdx = this.selectedVisualIndex;
            this.selectedVisualIndex = newVisualIndex;
            if (hostsViewTabs) {
                if (sLastSelectedVisualIndex >= 0 && sLastSelectedVisualIndex != newVisualIndex) {
                    oldIdx = sLastSelectedVisualIndex;
                }
                sLastSelectedVisualIndex = newVisualIndex;
            }

            float[] fromBounds = computeTabSlotBounds(oldIdx);
            float[] toBounds = computeTabSlotBounds(newVisualIndex);
            if (fromBounds == null || toBounds == null) {
                animatedCapsuleCenterX = -1f;
                hideLensOverlay();
                invalidate();
                return;
            }

            final float startCx = (animatedCapsuleCenterX > 0f) ? animatedCapsuleCenterX : fromBounds[0];
            final float startW = (animatedCapsuleWidth > 0f) ? animatedCapsuleWidth : fromBounds[1];
            final float startLift = capsuleLift;
            final float startStretch = capsuleStretchX;
            final float endCx = toBounds[0];
            final float endW = toBounds[1];

            if (capsuleAnimator != null) {
                capsuleAnimator.cancel();
            }
            if (liftAnimator != null) {
                liftAnimator.cancel();
            }
            if (Math.abs(startCx - endCx) < 1.0f && startLift < 0.01f) {
                animatedCapsuleCenterX = endCx;
                animatedCapsuleWidth = endW;
                capsuleGlowBoost = 0f;
                capsuleLift = 0f;
                capsuleStretchX = 0f;
                capsuleAnimating = false;
                settlingTargetTab = -1;
                hideLensOverlay();
                postInvalidateOnAnimation();
                return;
            }

            final float distancePx = Math.abs(endCx - startCx);
            final float maxStretch = Math.min(dpf(getContext(), 32f), distancePx * 0.28f);
            final float peakLift = (distancePx > 1f) ? Math.min(0.88f, Math.max(0.55f, distancePx / dpf(getContext(), 180f))) : startLift;
            settlingTargetTab = newVisualIndex;
            capsuleAnimating = true;

            capsuleAnimator = ValueAnimator.ofFloat(0f, 1f);
            capsuleAnimator.setDuration(430L);
            // Smooth spring-like ease-out with delicate elastic overshoot
            capsuleAnimator.setInterpolator(new PathInterpolator(0.20f, 1.06f, 0.30f, 1.0f));
            capsuleAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator anim) {
                    float rawFraction = anim.getAnimatedFraction();
                    float eased = (Float) anim.getAnimatedValue();
                    float clampedT = Math.min(1f, Math.max(0f, rawFraction));
                    float arc = (float) Math.sin(Math.PI * clampedT);
                    float baseW = startW + (endW - startW) * clampedT;
                    animatedCapsuleCenterX = startCx + (endCx - startCx) * eased;
                    animatedCapsuleWidth = baseW;
                    capsuleStretchX = startStretch * (1f - clampedT) + arc * maxStretch;
                    capsuleLift = startLift * (1f - clampedT) + arc * peakLift;
                    capsuleGlowBoost = Math.max(arc, capsuleLift);
                    selfAnimationFrame = true;
                    syncLensOverlay();
                    postInvalidateOnAnimation();
                }
            });
            capsuleAnimator.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    capsuleAnimating = false;
                    selfAnimationFrame = false;
                    settlingTargetTab = -1;
                    animatedCapsuleCenterX = endCx;
                    animatedCapsuleWidth = endW;
                    capsuleGlowBoost = 0f;
                    capsuleLift = 0f;
                    capsuleStretchX = 0f;
                    backdropDirty = true;
                    hideLensOverlay();
                    postInvalidateOnAnimation();
                }

                @Override
                public void onAnimationCancel(Animator animation) {
                    capsuleAnimating = false;
                    settlingTargetTab = -1;
                    capsuleGlowBoost = 0f;
                }
            });
            capsuleAnimator.start();
        }

        boolean isDraggingOrSettlingTo(int targetTab) {
            return isDraggingCapsule || settlingTargetTab == targetTab;
        }

        private int getCurrentTabCount() {
            if (hostsViewTabs && boundBottomBar != null) {
                return Math.max(1, collectVisibleTabItems(boundBottomBar).size());
            }
            return Math.max(1, composeTabCount);
        }

        private int findNearestTabIndex(float localX) {
            int count = getCurrentTabCount();
            int bestIdx = 0;
            float bestDist = Float.MAX_VALUE;
            for (int i = 0; i < count; i++) {
                float[] b = computeTabSlotBounds(i);
                if (b == null) continue;
                float d = Math.abs(localX - b[0]);
                if (d < bestDist) {
                    bestDist = d;
                    bestIdx = i;
                }
            }
            return bestIdx;
        }

        private float applyRubberBand(float x, float minX, float maxX, float maxOver) {
            if (x < minX) {
                float over = minX - x;
                return minX - maxOver * (float) Math.tanh(over / (maxOver * 2.1f));
            }
            if (x > maxX) {
                float over = x - maxX;
                return maxX + maxOver * (float) Math.tanh(over / (maxOver * 2.1f));
            }
            return x;
        }

        private void animateLiftTo(final float targetLift, long durationMs) {
            if (liftAnimator != null) {
                liftAnimator.cancel();
            }
            final float startLift = capsuleLift;
            if (Math.abs(targetLift - startLift) < 0.005f) {
                capsuleLift = targetLift;
                if (targetLift <= 0.005f && !capsuleAnimating && !isDraggingCapsule) {
                    hideLensOverlay();
                } else {
                    syncLensOverlay();
                }
                postInvalidateOnAnimation();
                return;
            }
            liftAnimator = ValueAnimator.ofFloat(startLift, targetLift);
            liftAnimator.setDuration(durationMs);
            liftAnimator.setInterpolator(new PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f));
            liftAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator anim) {
                    capsuleLift = (Float) anim.getAnimatedValue();
                    capsuleGlowBoost = Math.max(capsuleGlowBoost, capsuleLift * 0.8f);
                    syncLensOverlay();
                    postInvalidateOnAnimation();
                }
            });
            liftAnimator.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    if (capsuleLift <= 0.005f && !capsuleAnimating && !isDraggingCapsule) {
                        capsuleGlowBoost = 0f;
                        hideLensOverlay();
                    }
                }
            });
            liftAnimator.start();
        }

        void onTouchPressDown(float localX) {
            if (capsuleAnimating) return;
            float[] cur = computeTabSlotBounds(selectedVisualIndex);
            if (cur != null) {
                animatedCapsuleCenterX = cur[0];
                animatedCapsuleWidth = cur[1];
            }
            animateLiftTo(0.24f, 140L);
        }

        void onTouchPressUp() {
            if (isDraggingCapsule || capsuleAnimating) return;
            animateLiftTo(0f, 180L);
        }

        void onDragStart(float localX) {
            if (capsuleAnimator != null) {
                capsuleAnimator.cancel();
            }
            isDraggingCapsule = true;
            settlingTargetTab = -1;
            dragHoveredTab = selectedVisualIndex;
            float[] cur = computeTabSlotBounds(selectedVisualIndex);
            if (cur != null) {
                if (animatedCapsuleCenterX < 0f) animatedCapsuleCenterX = cur[0];
                if (animatedCapsuleWidth <= 0f) animatedCapsuleWidth = cur[1];
            }
            animateLiftTo(1.0f, 150L);
            syncLensOverlay();
            postInvalidateOnAnimation();
        }

        void onDragMove(float localX, float velocityX) {
            if (!isDraggingCapsule) return;
            int count = getCurrentTabCount();
            float[] first = computeTabSlotBounds(0);
            float[] last = computeTabSlotBounds(count - 1);
            if (first == null || last == null) return;

            float maxOver = dpf(getContext(), 20f);
            float targetCx = applyRubberBand(localX, first[0], last[0], maxOver);
            // Smooth liquid follow toward finger position
            if (animatedCapsuleCenterX < 0f) {
                animatedCapsuleCenterX = targetCx;
            } else {
                animatedCapsuleCenterX += (targetCx - animatedCapsuleCenterX) * 0.58f;
            }

            float targetW = first[1];
            int hovered = findNearestTabIndex(animatedCapsuleCenterX);
            float[] hb = computeTabSlotBounds(hovered);
            if (hb != null) targetW = hb[1];
            animatedCapsuleWidth += (targetW - animatedCapsuleWidth) * 0.35f;

            // Velocity-driven elastic stretch (like the reference video)
            float normSpeed = Math.min(1f, Math.abs(velocityX) / dpf(getContext(), 1600f));
            float targetStretch = normSpeed * dpf(getContext(), 28f);
            capsuleStretchX += (targetStretch - capsuleStretchX) * 0.30f;
            capsuleGlowBoost = Math.max(0.75f, Math.min(1.0f, 0.75f + normSpeed * 0.25f));

            if (hovered != dragHoveredTab) {
                dragHoveredTab = hovered;
                try {
                    performHapticFeedback(Build.VERSION.SDK_INT >= 27
                            ? HapticFeedbackConstants.CLOCK_TICK
                            : HapticFeedbackConstants.KEYBOARD_TAP);
                } catch (Throwable ignored) {}
            }

            selfAnimationFrame = true;
            syncLensOverlay();
            postInvalidateOnAnimation();
        }

        int computeTargetTabOnRelease(float localX, float velocityX) {
            int count = getCurrentTabCount();
            float cx = (animatedCapsuleCenterX > 0f) ? animatedCapsuleCenterX : localX;
            int nearest = findNearestTabIndex(cx);
            float flingThreshold = dpf(getContext(), 420f);
            if (Math.abs(velocityX) > flingThreshold) {
                if (velocityX > 0f && nearest < count - 1) {
                    return nearest + 1;
                } else if (velocityX < 0f && nearest > 0) {
                    return nearest - 1;
                }
            }
            return Math.max(0, Math.min(count - 1, nearest));
        }

        void onDragEnd(int targetTab) {
            isDraggingCapsule = false;
            dragHoveredTab = -1;
            int oldSelected = selectedVisualIndex;
            selectedVisualIndex = targetTab;
            if (hostsViewTabs) {
                sLastSelectedVisualIndex = targetTab;
            } else {
                sComposeLastSelectedIndex = targetTab;
            }
            float[] toBounds = computeTabSlotBounds(targetTab);
            if (toBounds == null) {
                capsuleLift = 0f;
                capsuleStretchX = 0f;
                capsuleGlowBoost = 0f;
                hideLensOverlay();
                postInvalidateOnAnimation();
                return;
            }

            final float startCx = (animatedCapsuleCenterX > 0f) ? animatedCapsuleCenterX : toBounds[0];
            final float startW = (animatedCapsuleWidth > 0f) ? animatedCapsuleWidth : toBounds[1];
            final float startLift = capsuleLift;
            final float startStretch = capsuleStretchX;
            final float endCx = toBounds[0];
            final float endW = toBounds[1];

            if (capsuleAnimator != null) capsuleAnimator.cancel();
            if (liftAnimator != null) liftAnimator.cancel();

            settlingTargetTab = targetTab;
            capsuleAnimating = true;
            capsuleAnimator = ValueAnimator.ofFloat(0f, 1f);
            capsuleAnimator.setDuration(oldSelected == targetTab ? 300L : 360L);
            // Smooth liquid bounce settle into the target slot
            capsuleAnimator.setInterpolator(new PathInterpolator(0.18f, 1.12f, 0.30f, 1.0f));
            capsuleAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator anim) {
                    float raw = Math.min(1f, Math.max(0f, anim.getAnimatedFraction()));
                    float eased = (Float) anim.getAnimatedValue();
                    float decay = 1f - raw;
                    animatedCapsuleCenterX = startCx + (endCx - startCx) * eased;
                    animatedCapsuleWidth = startW + (endW - startW) * raw;
                    capsuleStretchX = startStretch * decay * decay;
                    capsuleLift = startLift * decay * decay;
                    capsuleGlowBoost = capsuleLift;
                    selfAnimationFrame = true;
                    syncLensOverlay();
                    postInvalidateOnAnimation();
                }
            });
            capsuleAnimator.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    capsuleAnimating = false;
                    selfAnimationFrame = false;
                    settlingTargetTab = -1;
                    animatedCapsuleCenterX = endCx;
                    animatedCapsuleWidth = endW;
                    capsuleLift = 0f;
                    capsuleStretchX = 0f;
                    capsuleGlowBoost = 0f;
                    backdropDirty = true;
                    hideLensOverlay();
                    postInvalidateOnAnimation();
                }

                @Override
                public void onAnimationCancel(Animator animation) {
                    capsuleAnimating = false;
                    settlingTargetTab = -1;
                }
            });
            capsuleAnimator.start();
        }

        private FloatingLensOverlayView ensureLensOverlay() {
            FloatingLensOverlayView existing = lensOverlayRef != null ? lensOverlayRef.get() : null;
            if (existing != null && existing.getParent() != null) {
                return existing;
            }
            Activity act = findActivityFromContext(getContext());
            if (act == null) return null;
            View content = act.findViewById(android.R.id.content);
            if (!(content instanceof FrameLayout)) return null;
            FrameLayout root = (FrameLayout) content;
            FloatingLensOverlayView overlay = new FloatingLensOverlayView(getContext());
            overlay.setClickable(false);
            overlay.setFocusable(false);
            overlay.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            overlay.setVisibility(View.GONE);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
            );
            root.addView(overlay, lp);
            lensOverlayRef = new WeakReference<FloatingLensOverlayView>(overlay);
            return overlay;
        }

        private void computeLiveCapsuleRect(RectF outRect, int w, int h) {
            if (animatedCapsuleCenterX < 0f || animatedCapsuleWidth <= 0f) {
                float[] bounds = computeTabSlotBounds(selectedVisualIndex);
                if (bounds == null) return;
                animatedCapsuleCenterX = bounds[0];
                animatedCapsuleWidth = bounds[1];
            }
            float lift = Math.max(0f, Math.min(1.0f, capsuleLift));
            float restVPad = dpf(getContext(), 4.0f);
            // Sleek horizontal glass capsule lift (protrudes slightly above/below bar rim without turning into a giant circle)
            float expandY = dpf(getContext(), 5.0f) * lift;
            float top = restVPad - expandY;
            float bottom = h - restVPad + expandY;
            float pillH = Math.max(dpf(getContext(), 32f), bottom - top);

            float widthGrow = animatedCapsuleWidth * (0.12f * lift) + Math.min(dpf(getContext(), 18f), capsuleStretchX);
            // Always preserve horizontal capsule proportions (wider than tall, even on 6-tab bars!)
            float minPillW = (lift > 0.05f) ? (pillH * 1.18f) : animatedCapsuleWidth;
            float pillW = Math.max(minPillW, animatedCapsuleWidth + widthGrow);
            float halfW = pillW * 0.5f;

            float left = animatedCapsuleCenterX - halfW;
            float right = animatedCapsuleCenterX + halfW;
            if (lift < 0.02f && !isDraggingCapsule) {
                left = Math.max(dpf(getContext(), 5f), left);
                right = Math.min(w - dpf(getContext(), 5f), right);
            }
            outRect.set(left, top, right, bottom);
        }

        private void syncLensOverlay() {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            if (capsuleLift <= 0.01f && !isDraggingCapsule && !capsuleAnimating) {
                hideLensOverlay();
                return;
            }
            FloatingLensOverlayView overlay = ensureLensOverlay();
            if (overlay == null) return;
            computeLiveCapsuleRect(liveLensRect, w, h);
            getLocationInWindow(tmpDockLoc);
            overlay.getLocationInWindow(tmpOverlayLoc);
            float ox = tmpDockLoc[0] - tmpOverlayLoc[0];
            float oy = tmpDockLoc[1] - tmpOverlayLoc[1];
            overlay.updateLens(
                    liveLensRect.left + ox,
                    liveLensRect.top + oy,
                    liveLensRect.right + ox,
                    liveLensRect.bottom + oy,
                    capsuleLift,
                    capsuleGlowBoost
            );
            if (overlay.getVisibility() != View.VISIBLE) {
                overlay.setVisibility(View.VISIBLE);
                overlay.bringToFront();
            }
            overlay.invalidate();
        }

        private void hideLensOverlay() {
            FloatingLensOverlayView overlay = lensOverlayRef != null ? lensOverlayRef.get() : null;
            if (overlay != null) {
                overlay.setVisibility(View.GONE);
            }
        }

        public void scheduleSettleCaptures() {
            MAIN_HANDLER.postDelayed(new Runnable() {
                @Override
                public void run() {
                    backdropDirty = true;
                    invalidate();
                }
            }, 90L);
            MAIN_HANDLER.postDelayed(new Runnable() {
                @Override
                public void run() {
                    backdropDirty = true;
                    invalidate();
                }
            }, 280L);
            MAIN_HANDLER.postDelayed(new Runnable() {
                @Override
                public void run() {
                    backdropDirty = true;
                    invalidate();
                }
            }, 650L);
        }

        private void syncAmbientAnimator() {
            LiquidGlassNavBarStyle.Config cfg = LiquidGlassNavBarStyle.getCachedConfig(getContext());
            boolean wantAnim = isLiquidGlassEnabledCached()
                    && cfg.hasAnimatedEffect()
                    && isAttachedToWindow()
                    && getVisibility() == View.VISIBLE
                    && getWindowVisibility() == View.VISIBLE;
            if (wantAnim) {
                if (ambientAnimator == null) {
                    ambientAnimator = ValueAnimator.ofFloat(0f, 1f);
                    ambientAnimator.setDuration(4200L);
                    ambientAnimator.setRepeatCount(ValueAnimator.INFINITE);
                    ambientAnimator.setInterpolator(new android.view.animation.LinearInterpolator());
                    ambientAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                        @Override
                        public void onAnimationUpdate(ValueAnimator animation) {
                            ambientPhase = (Float) animation.getAnimatedValue();
                            selfAnimationFrame = true;
                            postInvalidateOnAnimation();
                        }
                    });
                    ambientAnimator.start();
                } else if (!ambientAnimator.isRunning()) {
                    ambientAnimator.start();
                }
            } else if (ambientAnimator != null) {
                ambientAnimator.cancel();
                ambientAnimator = null;
            }
        }

        public void refreshGlassAppearance() {
            styleRenderer.invalidateCache();
            LiquidGlassNavBarStyle.Config cfg = LiquidGlassNavBarStyle.getCachedConfig(getContext());
            int w = getWidth();
            int h = getHeight();
            if (w > 0 && h > 0) {
                float r = cfg.resolveCornerPx(getContext(), h);
                pillRect.set(0f, 0f, w, h);
                pillClipPath.reset();
                pillClipPath.addRoundRect(pillRect, r, r, Path.Direction.CW);
                setElevation(isLiquidGlassEnabledCached() ? dpf(getContext(), 4f + 12f * (cfg.shadow / 100f)) : 0f);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    invalidateOutline();
                }
            }
            if (cfg.blur != lastAppliedBlurVal || cfg.cornerRadius != lastAppliedCornerVal) {
                lastAppliedBlurVal = cfg.blur;
                lastAppliedCornerVal = cfg.cornerRadius;
                gpuBackdropRecorded = false;
                backdropDirty = true;
            }
            if (hostsViewTabs && boundBottomBar != null) {
                styleVisibleTabs(boundBottomBar, selectedVisualIndex, false);
            }
            syncAmbientAnimator();
            postInvalidateOnAnimation();
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            attachListeners();
            installSwipeWindowCallback(findActivityFromContext(getContext()), this);
            scheduleSettleCaptures();
            syncAmbientAnimator();
        }

        @Override
        protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            syncAmbientAnimator();
        }

        @Override
        protected void onDetachedFromWindow() {
            detachListeners();
            if (ambientAnimator != null) {
                ambientAnimator.cancel();
                ambientAnimator = null;
            }
            if (capsuleAnimator != null) {
                capsuleAnimator.cancel();
            }
            if (liftAnimator != null) {
                liftAnimator.cancel();
            }
            FloatingLensOverlayView overlay = lensOverlayRef != null ? lensOverlayRef.get() : null;
            if (overlay != null && overlay.getParent() instanceof ViewGroup) {
                ((ViewGroup) overlay.getParent()).removeView(overlay);
            }
            lensOverlayRef = null;
            super.onDetachedFromWindow();
        }

        private void attachListeners() {
            View target = backdropSource != null ? backdropSource : this;
            ViewTreeObserver vto = target.getViewTreeObserver();
            if (vto != null && vto.isAlive()) {
                observedVto = vto;
                vto.addOnPreDrawListener(preDrawListener);
                vto.addOnScrollChangedListener(scrollChangedListener);
                vto.addOnGlobalLayoutListener(globalLayoutListener);
            }
        }

        private void detachListeners() {
            if (observedVto != null && observedVto.isAlive()) {
                observedVto.removeOnPreDrawListener(preDrawListener);
                observedVto.removeOnScrollChangedListener(scrollChangedListener);
                observedVto.removeOnGlobalLayoutListener(globalLayoutListener);
            }
            observedVto = null;
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            updateShadingGradients(w, h);
            backdropDirty = true;
            if (w > 0 && h > 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                setClipToOutline(true);
                setOutlineProvider(new android.view.ViewOutlineProvider() {
                    @Override
                    public void getOutline(View view, android.graphics.Outline outline) {
                        LiquidGlassNavBarStyle.Config cfg = LiquidGlassNavBarStyle.getCachedConfig(view.getContext());
                        float r = cfg.resolveCornerPx(view.getContext(), view.getHeight());
                        outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), r);
                    }
                });
            }
            if (w != oldw || h != oldh) {
                animatedCapsuleCenterX = -1f;
            }
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            super.onLayout(changed, left, top, right, bottom);
            if (changed) {
                animatedCapsuleCenterX = -1f;
            }
        }

        private void updateShadingGradients(int w, int h) {
            if (w <= 0 || h <= 0) return;
            LiquidGlassNavBarStyle.Config cfg = LiquidGlassNavBarStyle.getCachedConfig(getContext());
            float r = cfg.resolveCornerPx(getContext(), h);
            pillRect.set(0f, 0f, w, h);
            pillClipPath.reset();
            pillClipPath.addRoundRect(pillRect, r, r, Path.Direction.CW);

            float inset = dpf(getContext(), 1.2f);
            innerBorderRect.set(inset, inset, w - inset, h - inset);
            styleRenderer.invalidateCache();
        }

        private void onBackdropPreDraw() {
            if (sIsCapturingBackdrop) return;
            if (!hostsViewTabs && backdropSource == null) {
                View resolved = findComposeBackdropSource(this);
                if (resolved != null) {
                    backdropSource = resolved;
                    backdropDirty = true;
                }
            }
            if (backdropSource == null || getWidth() <= 0 || getHeight() <= 0) return;
            // Prioritize 60-120fps capsule glide frames without synchronous backdrop re-captures
            if (capsuleAnimating && !backdropDirty) return;

            long now = System.currentTimeMillis();
            boolean shouldCapture = backdropDirty || (!selfAnimationFrame && (now - lastCaptureMs >= 32L));
            selfAnimationFrame = false;

            if (!shouldCapture) return;
            backdropDirty = false;
            lastCaptureMs = now;
            captureBackdropNow();
        }

        private void captureBackdropNow() {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0 || backdropSource == null) return;
            if (isSelfOrAncestor(backdropSource, this)) {
                gpuBackdropRecorded = false;
                return;
            }
            if (backdropSource.getWidth() <= 0 || backdropSource.getHeight() <= 0) return;

            int[] myLoc = new int[2];
            int[] srcLoc = new int[2];
            getLocationInWindow(myLoc);
            backdropSource.getLocationInWindow(srcLoc);
            float relX = myLoc[0] - srcLoc[0];
            float relY = myLoc[1] - srcLoc[1];

            sIsCapturingBackdrop = true;
            try {
                if (Build.VERSION.SDK_INT >= 29 && isHardwareAccelerated()) {
                    captureGpuRenderNode(w, h, relX, relY);
                } else {
                    captureSoftwareStackBlur(w, h, relX, relY);
                }
            } catch (Throwable t) {
                // Safe fallback to software blur if hardware capture unavailable
                try {
                    captureSoftwareStackBlur(w, h, relX, relY);
                } catch (Throwable ignored) {}
            } finally {
                sIsCapturingBackdrop = false;
            }
        }

        private void captureGpuRenderNode(int w, int h, float relX, float relY) {
            if (backdropSource == null || isSelfOrAncestor(backdropSource, this)) {
                gpuBackdropRecorded = false;
                return;
            }
            int nodeW = w + bleedPx * 2;
            int nodeH = h + bleedPx * 2;
            if (gpuBackdropNode == null) {
                gpuBackdropNode = Api29RenderHelper.createNode("LiquidGlassDockBackdrop");
            }
            if (recordedW != nodeW || recordedH != nodeH || !gpuBackdropRecorded) {
                recordedW = nodeW;
                recordedH = nodeH;
                LiquidGlassNavBarStyle.Config cfg = LiquidGlassNavBarStyle.getCachedConfig(getContext());
                float dynBlur = Math.max(0.5f, cfg.resolveBlurRadiusPx(getContext()));
                float dynCorner = cfg.resolveCornerPx(getContext(), h);
                float dynRefract = (cfg.styleId == LiquidGlassNavBarStyle.STYLE_CLEAR_WATERDROP)
                        ? dpf(getContext(), 13f * (0.4f + 0.8f * (cfg.depth / 100f)))
                        : (cfg.styleId == LiquidGlassNavBarStyle.STYLE_LIQUID_GLASS
                                ? dpf(getContext(), 9f * (0.4f + 0.8f * (cfg.depth / 100f)))
                                : dpf(getContext(), 4f));
                float dynDisp = (cfg.styleId == LiquidGlassNavBarStyle.STYLE_IRIDESCENT_PRISM)
                        ? dpf(getContext(), 3.2f)
                        : (cfg.styleId == LiquidGlassNavBarStyle.STYLE_LIQUID_GLASS
                                ? dpf(getContext(), 1.6f)
                                : dpf(getContext(), 0.4f));
                Api29RenderHelper.configureEffect(
                        gpuBackdropNode,
                        nodeW,
                        nodeH,
                        w,
                        h,
                        dynCorner,
                        bleedPx,
                        dynBlur,
                        dpf(getContext(), 13f),
                        dynRefract,
                        dynDisp
                );
            }
            gpuBackdropRecorded = Api29RenderHelper.recordBackdrop(
                    gpuBackdropNode,
                    backdropSource,
                    nodeW,
                    nodeH,
                    -relX + bleedPx,
                    -relY + bleedPx
            );
        }

        private void captureSoftwareStackBlur(int w, int h, float relX, float relY) {
            final float scale = 0.25f;
            int bw = Math.max(8, Math.round((w + bleedPx * 2) * scale));
            int bh = Math.max(8, Math.round((h + bleedPx * 2) * scale));
            if (blurBitmap == null || blurBitmap.getWidth() != bw || blurBitmap.getHeight() != bh) {
                if (blurBitmap != null) blurBitmap.recycle();
                blurBitmap = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
                blurCanvas = new Canvas(blurBitmap);
                blurShader = new BitmapShader(blurBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                refractEdgeShader = new BitmapShader(blurBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                blurBitmapPaint.setShader(blurShader);
                refractRimPaint.setShader(refractEdgeShader);
                refractRimPaint.setStyle(Paint.Style.STROKE);
                refractRimPaint.setStrokeWidth(dpf(getContext(), 6f));
            }
            blurBitmap.eraseColor(0xFF0E1016);
            int save = blurCanvas.save();
            blurCanvas.scale(scale, scale);
            blurCanvas.translate(-relX + bleedPx, -relY + bleedPx);
            backdropSource.draw(blurCanvas);
            blurCanvas.restoreToCount(save);

            LiquidGlassNavBarStyle.Config cfg = LiquidGlassNavBarStyle.getCachedConfig(getContext());
            int stackR = cfg.resolveStackBlurRadius();
            if (stackR > 0) {
                fastStackBlur(blurBitmap, stackR);
            }

            shaderMatrix.reset();
            shaderMatrix.setScale(1f / scale, 1f / scale);
            shaderMatrix.postTranslate(-bleedPx, -bleedPx);
            blurShader.setLocalMatrix(shaderMatrix);

            // Slightly magnified edge refraction shader (~1.06x from dock center)
            refractMatrix.reset();
            refractMatrix.setScale(1.06f / scale, 1.06f / scale);
            refractMatrix.postTranslate(-bleedPx - w * 0.03f, -bleedPx - h * 0.03f);
            refractEdgeShader.setLocalMatrix(refractMatrix);
        }

        private float[] computeTabSlotBounds(int visualIndex) {
            int w = getWidth();
            if (w <= 0) return null;

            if (hostsViewTabs && boundBottomBar != null) {
                List<View> tabs = collectVisibleTabItems(boundBottomBar);
                if (visualIndex >= 0 && visualIndex < tabs.size()) {
                    View tab = tabs.get(visualIndex);
                    if (tab.getWidth() > 0) {
                        int left = tab.getLeft();
                        ViewParent p = tab.getParent();
                        while (p instanceof View && p != this) {
                            left += ((View) p).getLeft();
                            p = p.getParent();
                        }
                        float tabW = tab.getWidth();
                        float padX = dpf(getContext(), 4f);
                        float capW = Math.max(dpf(getContext(), 48f), tabW - padX * 2f);
                        return new float[] { left + tabW * 0.5f, capW };
                    }
                }
                int count = Math.max(1, tabs.size());
                float hPad = dpf(getContext(), 6f);
                float slotW = (w - hPad * 2f) / count;
                float clampedIdx = Math.max(0, Math.min(visualIndex, count - 1));
                float cx = hPad + (clampedIdx + 0.5f) * slotW;
                return new float[] { cx, Math.max(dpf(getContext(), 48f), slotW - dpf(getContext(), 8f)) };
            }

            // Compose tab slot calculation: matches equal-weight Row slots edge-to-edge inside pill
            int count = Math.max(1, composeTabCount);
            float slotW = (float) w / (float) count;
            float clampedIdx = Math.max(0, Math.min(visualIndex, count - 1));
            float cx = (clampedIdx + 0.5f) * slotW;
            return new float[] { cx, Math.max(dpf(getContext(), 44f), slotW - dpf(getContext(), 6f)) };
        }

        public void applyLiquidGlassMode(boolean enabled) {
            setElevation(enabled ? dpf(getContext(), 14f) : 0f);
            if (hostsViewTabs && boundBottomBar != null) {
                requestApplyInsets();
                styleVisibleTabs(boundBottomBar, selectedVisualIndex, false);
            }
            if (enabled) {
                backdropDirty = true;
            }
            invalidate();
        }

        @Override
        protected void dispatchDraw(Canvas canvas) {
            // Suppress self while recording backdrop to avoid recursion
            if (sIsCapturingBackdrop) return;

            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) {
                super.dispatchDraw(canvas);
                return;
            }

            if (!isLiquidGlassEnabledCached()) {
                // Classic Crunchyroll solid dark bottom navigation bar when toggled OFF
                Paint classicPaint = new Paint();
                classicPaint.setColor(0xFF18191F);
                canvas.drawRect(0f, 0f, w, h, classicPaint);
                classicPaint.setColor(0x22FFFFFF);
                canvas.drawRect(0f, 0f, w, dpf(getContext(), 0.75f), classicPaint);
                super.dispatchDraw(canvas);
                return;
            }

            LiquidGlassNavBarStyle.Config cfg = LiquidGlassNavBarStyle.getCachedConfig(getContext());
            float r = cfg.resolveCornerPx(getContext(), h);
            pillRect.set(0f, 0f, w, h);
            pillClipPath.reset();
            pillClipPath.addRoundRect(pillRect, r, r, Path.Direction.CW);

            // 1. Soft floating ambient drop shadow underneath the dock
            styleRenderer.drawShadow(canvas, getContext(), w, h, cfg);

            // 2. Clipped Glass surface (blur + optical refraction + active style layers)
            int glassSave = canvas.save();
            canvas.clipPath(pillClipPath);

            boolean drewGpu = false;
            if (Build.VERSION.SDK_INT >= 29 && canvas.isHardwareAccelerated() && gpuBackdropNode != null && gpuBackdropRecorded) {
                int nodeSave = canvas.save();
                canvas.translate(-bleedPx, -bleedPx);
                drewGpu = Api29RenderHelper.drawNode(canvas, gpuBackdropNode);
                canvas.restoreToCount(nodeSave);
            }

            if (!drewGpu && blurBitmap != null && blurShader != null) {
                canvas.drawRoundRect(pillRect, r, r, blurBitmapPaint);
                if (refractEdgeShader != null && (cfg.styleId == LiquidGlassNavBarStyle.STYLE_LIQUID_GLASS
                        || cfg.styleId == LiquidGlassNavBarStyle.STYLE_CLEAR_WATERDROP
                        || cfg.styleId == LiquidGlassNavBarStyle.STYLE_RIBBED_FLUTED)) {
                    canvas.drawRoundRect(innerBorderRect, Math.max(4f, r - dpf(getContext(), 1f)), Math.max(4f, r - dpf(getContext(), 1f)), refractRimPaint);
                }
            }

            // Active customizable style body, sheen, frost/acrylic noise, prism, flutes, jelly depth
            styleRenderer.drawSurfaceLayers(canvas, getContext(), w, h, cfg, ambientPhase);

            // 3. Separate floating Selected-Tab Glass Capsule inside the dock
            drawSelectedCapsule(canvas, w, h);

            // 4. Inner glass highlight lip
            styleRenderer.drawInnerLip(canvas, getContext(), w, h, cfg);

            canvas.restoreToCount(glassSave);

            // 5. Crisp outer rim border
            styleRenderer.drawOuterBorder(canvas, getContext(), w, h, cfg);

            // 6. Draw the tab icons, Account profile avatar, badges, and labels on top
            super.dispatchDraw(canvas);
        }

        private void drawSelectedCapsule(Canvas canvas, int w, int h) {
            if (!isDraggingCapsule && (animatedCapsuleCenterX < 0f || animatedCapsuleWidth <= 0f || capsuleAnimator == null || !capsuleAnimator.isRunning())) {
                float[] bounds = computeTabSlotBounds(selectedVisualIndex);
                if (bounds == null) return;
                animatedCapsuleCenterX = bounds[0];
                animatedCapsuleWidth = bounds[1];
            }

            // While lifted/dragging, FloatingLensOverlayView draws the full unclipped capsule across tabs;
            // smoothly fade the in-dock resting capsule out so there is zero double-pill ghosting.
            float liftFade = Math.max(0.0f, 1f - capsuleLift * 1.1f);
            if (liftFade <= 0.01f) return;
            computeLiveCapsuleRect(capsuleRect, w, h);
            // Clamp backing vertically inside dock glass clip
            float vPad = dpf(getContext(), 4.5f);
            float capLeft = Math.max(dpf(getContext(), 5f), capsuleRect.left);
            float capRight = Math.min(w - dpf(getContext(), 5f), capsuleRect.right);
            capsuleRect.set(capLeft, vPad, capRight, h - vPad);
            // Translucent active tab glass capsule driven by current style config
            LiquidGlassNavBarStyle.Config cfg = LiquidGlassNavBarStyle.getCachedConfig(getContext());
            styleRenderer.drawCapsule(canvas, getContext(), capsuleRect, liftFade, capsuleGlowBoost, w, h, cfg);
        }
    }

    /**
     * Unclipped translucent Liquid Glass lens rendered above the bottom navbar during swipe-scrubbing
     * and elastic tap glides so the pill cleanly inflates above, below, and past the bar's edges.
     */
    private static final class FloatingLensOverlayView extends View {
        private final RectF lensRect = new RectF();
        private final RectF innerRect = new RectF();
        private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint innerLipPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float lift = 0f;
        private float glow = 0f;
        private float lastTop = -1f;
        private float lastBottom = -1f;

        FloatingLensOverlayView(Context ctx) {
            super(ctx);
            setWillNotDraw(false);
            shadowPaint.setStyle(Paint.Style.FILL);
            shadowPaint.setColor(0xFF000000);

            borderPaint.setStyle(Paint.Style.STROKE);
            borderPaint.setStrokeWidth(dpf(ctx, 1.35f));

            innerLipPaint.setStyle(Paint.Style.STROKE);
            innerLipPaint.setStrokeWidth(dpf(ctx, 0.85f));
        }

        void updateLens(float left, float top, float right, float bottom, float lift, float glow) {
            // Keep the entire rounded capsule strictly inside the screen vertical bounds (never chop flat!)
            float d = dpf(getContext(), 1f);
            int maxH = getHeight();
            if (maxH > 0) {
                float edgePad = 2.0f * d;
                if (bottom > maxH - edgePad) {
                    float shift = bottom - (maxH - edgePad);
                    top -= shift;
                    bottom -= shift;
                }
                if (top < edgePad) {
                    float shift = edgePad - top;
                    top += shift;
                    bottom += shift;
                }
            }
            this.lensRect.set(left, top, right, bottom);
            this.lift = Math.max(0f, Math.min(1f, lift));
            this.glow = Math.max(0f, Math.min(1f, glow));
            float inset = dpf(getContext(), 1.35f);
            this.innerRect.set(left + inset, top + inset, right - inset, bottom - inset);
            if (Math.abs(top - lastTop) > 0.5f || Math.abs(bottom - lastBottom) > 0.5f) {
                lastTop = top;
                lastBottom = bottom;
                // Refined translucent liquid glass amber lens (keeps icons razor sharp underneath)
                bodyPaint.setShader(new LinearGradient(
                        0f, top, 0f, bottom,
                        new int[] { 0x30F47521, 0x1AF47521, 0x28F47521 },
                        new float[] { 0f, 0.50f, 1f },
                        Shader.TileMode.CLAMP
                ));
                sheenPaint.setShader(new LinearGradient(
                        0f, top, 0f, top + (bottom - top) * 0.52f,
                        new int[] { 0x38FFFFFF, 0x10FFFFFF, 0x00FFFFFF },
                        new float[] { 0f, 0.50f, 1f },
                        Shader.TileMode.CLAMP
                ));
                borderPaint.setShader(new LinearGradient(
                        0f, top, 0f, bottom,
                        new int[] { 0xD0FFE0C2, 0x80F47521, 0xB8F47521 },
                        new float[] { 0f, 0.50f, 1f },
                        Shader.TileMode.CLAMP
                ));
                innerLipPaint.setShader(new LinearGradient(
                        0f, top, 0f, bottom,
                        new int[] { 0x62FFFFFF, 0x0CFFFFFF, 0x22FFFFFF },
                        new float[] { 0f, 0.45f, 1f },
                        Shader.TileMode.CLAMP
                ));
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            return false; // never intercept touches
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (lift <= 0.01f || lensRect.width() <= 2f || lensRect.height() <= 2f) return;
            float r = lensRect.height() * 0.5f;
            float alphaFactor = Math.min(1f, lift * 1.15f);

            // Layered GPU-friendly ambient shadow underneath the floating lens
            float d = dpf(getContext(), 1f);
            float yOff = 3.5f * d * lift;
            shadowPaint.setAlpha(Math.round(0x14 * alphaFactor));
            canvas.drawRoundRect(lensRect.left - 6f * d, lensRect.top + yOff - 3f * d, lensRect.right + 6f * d, lensRect.bottom + yOff + 6f * d, r + 6f * d, r + 6f * d, shadowPaint);
            shadowPaint.setAlpha(Math.round(0x22 * alphaFactor));
            canvas.drawRoundRect(lensRect.left - 3f * d, lensRect.top + yOff - 1f * d, lensRect.right + 3f * d, lensRect.bottom + yOff + 3f * d, r + 3f * d, r + 3f * d, shadowPaint);
            shadowPaint.setAlpha(Math.round(0x28 * alphaFactor));
            canvas.drawRoundRect(lensRect.left, lensRect.top + yOff, lensRect.right, lensRect.bottom + yOff, r, r, shadowPaint);

            bodyPaint.setAlpha(Math.round(255f * alphaFactor));
            sheenPaint.setAlpha(Math.round(255f * Math.min(1f, alphaFactor * (0.85f + glow * 0.25f))));
            borderPaint.setAlpha(Math.round(255f * alphaFactor));
            innerLipPaint.setAlpha(Math.round(255f * alphaFactor));

            canvas.drawRoundRect(lensRect, r, r, bodyPaint);
            canvas.drawRoundRect(lensRect, r, r, sheenPaint);
            float innerR = Math.max(4f, r - dpf(getContext(), 1.35f));
            canvas.drawRoundRect(innerRect, innerR, innerR, innerLipPaint);
            canvas.drawRoundRect(lensRect, r, r, borderPaint);
        }
    }

    // ==========================================
    // Genuine Liquid Glass Search Pill Drawable
    // ==========================================

    private static class LiquidGlassSearchDrawable extends Drawable {
        private final View host;
        private final RectF boundsRect = new RectF();
        private final RectF innerRect = new RectF();
        private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint innerRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint outerRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float focusProgress = 0f;
        private ValueAnimator focusAnimator;
        private int lastW = 0;
        private int lastH = 0;

        LiquidGlassSearchDrawable(View host) {
            this.host = host;
            Context ctx = host.getContext();
            shadowPaint.setColor(0x46000000);
            shadowPaint.setMaskFilter(new BlurMaskFilter(dpf(ctx, 8f), BlurMaskFilter.Blur.NORMAL));

            outerRimPaint.setStyle(Paint.Style.STROKE);
            outerRimPaint.setStrokeWidth(dpf(ctx, 1.2f));

            innerRimPaint.setStyle(Paint.Style.STROKE);
            innerRimPaint.setStrokeWidth(dpf(ctx, 0.9f));
        }

        void setFocusedState(boolean focused) {
            final float target = focused ? 1f : 0f;
            if (Math.abs(target - focusProgress) < 0.02f && (focusAnimator == null || !focusAnimator.isRunning())) {
                return;
            }
            if (focusAnimator != null) focusAnimator.cancel();
            final float start = focusProgress;
            focusAnimator = ValueAnimator.ofFloat(start, target);
            focusAnimator.setDuration(240L);
            focusAnimator.setInterpolator(new PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f));
            focusAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator anim) {
                    focusProgress = (Float) anim.getAnimatedValue();
                    invalidateSelf();
                }
            });
            focusAnimator.start();
        }

        private void rebuildShaders(int w, int h) {
            lastW = w;
            lastH = h;
            if (w <= 0 || h <= 0) return;

            // Warm dark obsidian glass matching Crunchyroll orange theme
            bodyPaint.setShader(new LinearGradient(
                    0f, 0f, 0f, h,
                    new int[] { 0xCC1E1814, 0xD8131112, 0xE60B0C10 },
                    new float[] { 0f, 0.52f, 1f },
                    Shader.TileMode.CLAMP
            ));

            // Soft warm orange-amber caustic sheen across upper-left glass curve
            sheenPaint.setShader(new LinearGradient(
                    0f, 0f, w * 0.45f, h * 0.78f,
                    new int[] { 0x30FF9B54, 0x10F47521, 0x00F47521 },
                    new float[] { 0f, 0.42f, 1f },
                    Shader.TileMode.CLAMP
            ));

            // Glowing Crunchyroll orange rim border
            outerRimPaint.setShader(new LinearGradient(
                    0f, 0f, w * 0.50f, h,
                    new int[] { 0xECF47521, 0x6CE06318, 0xBCF47521 },
                    new float[] { 0f, 0.52f, 1f },
                    Shader.TileMode.CLAMP
            ));

            // Subtle warm inner specular lip
            innerRimPaint.setShader(new LinearGradient(
                    0f, 0f, 0f, h,
                    new int[] { 0x48FFB078, 0x0CF47521, 0x26F47521 },
                    new float[] { 0f, 0.45f, 1f },
                    Shader.TileMode.CLAMP
            ));
        }

        @Override
        public void draw(Canvas canvas) {
            android.graphics.Rect b = getBounds();
            int w = b.width();
            int h = b.height();
            if (w <= 0 || h <= 0) return;
            if (w != lastW || h != lastH) {
                rebuildShaders(w, h);
            }

            Context ctx = host.getContext();
            boundsRect.set(b);
            float r = h * 0.5f;

            int shadowSave = canvas.save();
            canvas.translate(0f, dpf(ctx, 2.5f));
            canvas.drawRoundRect(boundsRect, r, r, shadowPaint);
            canvas.restoreToCount(shadowSave);

            // Smoky warm obsidian glass pill body + diagonal orange caustic sheen
            canvas.drawRoundRect(boundsRect, r, r, bodyPaint);
            canvas.drawRoundRect(boundsRect, r, r, sheenPaint);

            // Inner specular lip
            float inset = dpf(ctx, 1.2f);
            innerRect.set(boundsRect.left + inset, boundsRect.top + inset, boundsRect.right - inset, boundsRect.bottom - inset);
            float innerR = Math.max(4f, r - inset);
            innerRimPaint.setAlpha(Math.round(170f + focusProgress * 80f));
            canvas.drawRoundRect(innerRect, innerR, innerR, innerRimPaint);

            // Crisp luminous orange outer border (brightens gently when active/focused)
            float strokeHalf = dpf(ctx, 0.65f);
            innerRect.set(boundsRect.left + strokeHalf, boundsRect.top + strokeHalf, boundsRect.right - strokeHalf, boundsRect.bottom - strokeHalf);
            outerRimPaint.setAlpha(Math.round(205f + focusProgress * 50f));
            canvas.drawRoundRect(innerRect, r - strokeHalf, r - strokeHalf, outerRimPaint);
        }

        @Override
        public void setAlpha(int alpha) {}

        @Override
        public void setColorFilter(android.graphics.ColorFilter colorFilter) {}

        @Override
        public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }
    }

    private static class LiquidGlassRecentChipDrawable extends Drawable {
        private final float radius;
        private final float inset;
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();

        LiquidGlassRecentChipDrawable(Context ctx, float radiusPx) {
            this.radius = radiusPx;
            float strokeW = dpf(ctx, 0.95f);
            float glowW = dpf(ctx, 2.0f);
            this.inset = glowW * 0.5f + dpf(ctx, 0.25f);

            fillPaint.setStyle(Paint.Style.FILL);
            sheenPaint.setStyle(Paint.Style.FILL);
            rimPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setStrokeWidth(strokeW);
            glowPaint.setStyle(Paint.Style.STROKE);
            glowPaint.setStrokeWidth(glowW);
        }

        @Override
        protected void onBoundsChange(android.graphics.Rect b) {
            super.onBoundsChange(b);
            if (b.width() <= 0 || b.height() <= 0) return;
            rect.set(b.left + inset, b.top + inset, b.right - inset, b.bottom - inset);
            fillPaint.setShader(new LinearGradient(
                    0f, rect.top, 0f, rect.bottom,
                    new int[] { 0xD81A1716, 0xE60E0F14 },
                    new float[] { 0f, 1f },
                    Shader.TileMode.CLAMP
            ));
            sheenPaint.setShader(new LinearGradient(
                    rect.left, rect.top, rect.left + rect.width() * 0.35f, rect.bottom,
                    new int[] { 0x1CF47521, 0x06FFFFFF, 0x00000000 },
                    new float[] { 0f, 0.45f, 1f },
                    Shader.TileMode.CLAMP
            ));
            rimPaint.setShader(new LinearGradient(
                    0f, rect.top, 0f, rect.bottom,
                    new int[] { 0x9EF47521, 0x38C87A48, 0x6EF47521 },
                    new float[] { 0f, 0.5f, 1f },
                    Shader.TileMode.CLAMP
            ));
            glowPaint.setShader(new LinearGradient(
                    0f, rect.top, 0f, rect.bottom,
                    new int[] { 0x26F47521, 0x0AF47521, 0x1EF47521 },
                    new float[] { 0f, 0.5f, 1f },
                    Shader.TileMode.CLAMP
            ));
        }

        @Override
        public void draw(Canvas canvas) {
            float w = rect.width();
            float h = rect.height();
            if (w <= 0f || h <= 0f) return;
            float r = Math.min(radius, Math.min(w, h) * 0.5f);
            canvas.drawRoundRect(rect, r, r, fillPaint);
            canvas.drawRoundRect(rect, r, r, sheenPaint);
            canvas.drawRoundRect(rect, r, r, glowPaint);
            canvas.drawRoundRect(rect, r, r, rimPaint);
        }

        @Override
        public void setAlpha(int alpha) {}

        @Override
        public void setColorFilter(android.graphics.ColorFilter colorFilter) {}

        @Override
        public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }
    }

    private static class RecentClockDrawable extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        RecentClockDrawable(Context ctx) {
            paint.setColor(0xDDF47521);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1.4f, dpf(ctx, 1.45f)));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        public void draw(Canvas canvas) {
            android.graphics.Rect b = getBounds();
            float s = Math.min(b.width(), b.height());
            if (s <= 0f) return;
            float cx = b.exactCenterX();
            float cy = b.exactCenterY();
            float r = s * 0.40f;
            canvas.drawCircle(cx, cy, r, paint);
            canvas.drawLine(cx, cy - r * 0.48f, cx, cy + r * 0.06f, paint);
            canvas.drawLine(cx, cy + r * 0.06f, cx + r * 0.36f, cy + r * 0.24f, paint);
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(android.graphics.ColorFilter colorFilter) {
            paint.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }
    }

    // ==========================================
    // Isolated GPU Blur + AGSL Optical Refraction Helpers (API 29 / 31 / 33)
    // ==========================================

    private static class Api29RenderHelper {
        static Object createNode(String name) {
            return new RenderNode(name);
        }

        static void configureEffect(
                Object nodeObj,
                int nodeW,
                int nodeH,
                float pillW,
                float pillH,
                float cornerRadius,
                float bleedPx,
                float blurRadiusPx,
                float bezelWidthPx,
                float refractPx,
                float dispersionPx
        ) {
            RenderNode node = (RenderNode) nodeObj;
            node.setPosition(0, 0, nodeW, nodeH);
            node.setClipToBounds(true);
            if (isEmulatorOrLowEnd()) {
                return;
            }
            if (Build.VERSION.SDK_INT >= 33) {
                try {
                    RenderEffect blur = RenderEffect.createBlurEffect(blurRadiusPx, blurRadiusPx, Shader.TileMode.CLAMP);
                    RuntimeShader agsl = Api33ShaderFactory.createLiquidGlassShader(
                            pillW, pillH, cornerRadius, bleedPx, bezelWidthPx, refractPx, dispersionPx);
                    RenderEffect glass = RenderEffect.createRuntimeShaderEffect(agsl, "uBackdrop");
                    node.setRenderEffect(RenderEffect.createChainEffect(glass, blur));
                    return;
                } catch (Throwable t) {
                    android.util.Log.w(TAG, "AGSL RuntimeShader fallback to RenderEffect blur", t);
                }
            }
            if (Build.VERSION.SDK_INT >= 31) {
                node.setRenderEffect(RenderEffect.createBlurEffect(blurRadiusPx, blurRadiusPx, Shader.TileMode.CLAMP));
            }
        }

        private static Boolean sIsEmulatorOrLowEnd = null;

        static boolean isEmulatorOrLowEnd() {
            if (sIsEmulatorOrLowEnd != null) return sIsEmulatorOrLowEnd;
            boolean result = false;
            try {
                String fp = (Build.FINGERPRINT != null ? Build.FINGERPRINT : "").toLowerCase();
                String model = (Build.MODEL != null ? Build.MODEL : "").toLowerCase();
                String mfg = (Build.MANUFACTURER != null ? Build.MANUFACTURER : "").toLowerCase();
                String hw = (Build.HARDWARE != null ? Build.HARDWARE : "").toLowerCase();
                String prod = (Build.PRODUCT != null ? Build.PRODUCT : "").toLowerCase();
                result = fp.contains("generic") || fp.contains("vbox") || fp.contains("test-keys")
                        || model.contains("emulator") || model.contains("android sdk") || model.contains("bluestacks")
                        || mfg.contains("genymotion") || mfg.contains("bluestacks")
                        || hw.contains("goldfish") || hw.contains("ranchu") || hw.contains("vbox")
                        || prod.contains("sdk") || prod.contains("emulator") || prod.contains("bluestacks")
                        || Runtime.getRuntime().availableProcessors() <= 2;
            } catch (Throwable ignored) {}
            sIsEmulatorOrLowEnd = result;
            return result;
        }

        static boolean recordBackdrop(Object nodeObj, View source, int w, int h, float tx, float ty) {
            RenderNode node = (RenderNode) nodeObj;
            Canvas rec = node.beginRecording(w, h);
            try {
                rec.translate(tx, ty);
                source.draw(rec);
                return true;
            } catch (Throwable t) {
                return false;
            } finally {
                node.endRecording();
            }
        }

        static boolean drawNode(Canvas canvas, Object nodeObj) {
            RenderNode node = (RenderNode) nodeObj;
            if (!node.hasDisplayList()) return false;
            canvas.drawRenderNode(node);
            return true;
        }
    }

    private static class Api33ShaderFactory {
        // AGSL shader providing genuine curved-capsule SDF optical refraction, chromatic edge dispersion,
        // Fresnel rim highlights, and luminance-adaptive smoky glass translucency
        private static final String LIQUID_GLASS_AGSL =
                "uniform shader uBackdrop;\n" +
                "uniform float2 uSize;\n" +
                "uniform float uCorner;\n" +
                "uniform float uBleed;\n" +
                "uniform float uBezel;\n" +
                "uniform float uRefract;\n" +
                "uniform float uDispersion;\n" +
                "half4 main(float2 fragCoord) {\n" +
                "    float2 localPos = fragCoord - float2(uBleed);\n" +
                "    float2 halfExt = uSize * 0.5;\n" +
                "    float r = min(uCorner, min(halfExt.x, halfExt.y));\n" +
                "    float2 p = localPos - halfExt;\n" +
                "    float2 q = abs(p) - (halfExt - r);\n" +
                "    float dist = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;\n" +
                "    float2 wq = max(q, 0.0);\n" +
                "    float2 grad = (length(wq) > 0.001)\n" +
                "        ? (sign(p) * normalize(wq))\n" +
                "        : float2(q.x > q.y ? sign(p.x) : 0.0, q.y >= q.x ? sign(p.y) : 0.0);\n" +
                "    float bezel = smoothstep(-uBezel, 0.0, dist);\n" +
                "    float refractAmt = pow(bezel, 1.55) * uRefract;\n" +
                "    float2 baseSample = fragCoord - grad * refractAmt;\n" +
                "    float2 minUv = float2(2.0);\n" +
                "    float2 maxUv = uSize + float2(uBleed * 2.0 - 2.0);\n" +
                "    float disp = bezel * uDispersion;\n" +
                "    half3 bg;\n" +
                "    bg.r = uBackdrop.eval(clamp(baseSample - grad * disp, minUv, maxUv)).r;\n" +
                "    bg.g = uBackdrop.eval(clamp(baseSample, minUv, maxUv)).g;\n" +
                "    bg.b = uBackdrop.eval(clamp(baseSample + grad * disp, minUv, maxUv)).b;\n" +
                "    float luma = dot(float3(bg), float3(0.299, 0.587, 0.114));\n" +
                "    float tintMix = mix(0.26, 0.42, clamp(luma, 0.0, 1.0));\n" +
                "    half3 smoky = mix(bg, half3(0.08, 0.09, 0.12), half(tintMix));\n" +
                "    float fresnel = pow(bezel, 2.1);\n" +
                "    float topLight = clamp(0.60 - (p.y / max(uSize.y, 1.0)), 0.0, 1.0);\n" +
                "    smoky += half3(fresnel * (0.12 + 0.18 * topLight));\n" +
                "    float aa = 1.0 - smoothstep(-1.0, 0.75, dist);\n" +
                "    return half4(smoky * half(aa), half(aa));\n" +
                "}\n";

        static RuntimeShader createLiquidGlassShader(
                float w, float h, float corner, float bleed, float bezel, float refract, float dispersion) {
            RuntimeShader shader = new RuntimeShader(LIQUID_GLASS_AGSL);
            shader.setFloatUniform("uSize", w, h);
            shader.setFloatUniform("uCorner", corner);
            shader.setFloatUniform("uBleed", bleed);
            shader.setFloatUniform("uBezel", bezel);
            shader.setFloatUniform("uRefract", refract);
            shader.setFloatUniform("uDispersion", dispersion);
            return shader;
        }
    }

    // ==========================================
    // Fast Linear-Time StackBlur for API 26-28 / Software Fallback
    // ==========================================

    public static void fastStackBlur(Bitmap bitmap, int radius) {
        if (radius < 1) return;
        int w = bitmap.getWidth();
        int h = bitmap.getHeight();
        int[] pix = new int[w * h];
        bitmap.getPixels(pix, 0, w, 0, 0, w, h);

        int wm = w - 1;
        int hm = h - 1;
        int wh = w * h;
        int div = radius + radius + 1;

        int[] r = new int[wh];
        int[] g = new int[wh];
        int[] b = new int[wh];
        int rsum, gsum, bsum, x, y, i, p, yp, yi, yw;
        int[] vmin = new int[Math.max(w, h)];

        int divsum = (div + 1) >> 1;
        divsum *= divsum;
        int[] dv = new int[256 * divsum];
        for (i = 0; i < 256 * divsum; i++) {
            dv[i] = (i / divsum);
        }

        yw = yi = 0;
        int[][] stack = new int[div][3];
        int stackpointer;
        int stackstart;
        int[] sir;
        int rbs;
        int r1 = radius + 1;
        int routsum, goutsum, boutsum;
        int rinsum, ginsum, binsum;

        for (y = 0; y < h; y++) {
            rinsum = ginsum = binsum = routsum = goutsum = boutsum = rsum = gsum = bsum = 0;
            for (i = -radius; i <= radius; i++) {
                p = pix[yi + Math.min(wm, Math.max(i, 0))];
                sir = stack[i + radius];
                sir[0] = (p & 0xff0000) >> 16;
                sir[1] = (p & 0x00ff00) >> 8;
                sir[2] = (p & 0x0000ff);
                rbs = r1 - Math.abs(i);
                rsum += sir[0] * rbs;
                gsum += sir[1] * rbs;
                bsum += sir[2] * rbs;
                if (i > 0) {
                    rinsum += sir[0];
                    ginsum += sir[1];
                    binsum += sir[2];
                } else {
                    routsum += sir[0];
                    goutsum += sir[1];
                    boutsum += sir[2];
                }
            }
            stackpointer = radius;
            for (x = 0; x < w; x++) {
                r[yi] = dv[rsum];
                g[yi] = dv[gsum];
                b[yi] = dv[bsum];

                rsum -= routsum;
                gsum -= goutsum;
                bsum -= boutsum;

                stackstart = stackpointer - radius + div;
                sir = stack[stackstart % div];

                routsum -= sir[0];
                goutsum -= sir[1];
                boutsum -= sir[2];

                if (y == 0) {
                    vmin[x] = Math.min(x + radius + 1, wm);
                }
                p = pix[yw + vmin[x]];
                sir[0] = (p & 0xff0000) >> 16;
                sir[1] = (p & 0x00ff00) >> 8;
                sir[2] = (p & 0x0000ff);

                rinsum += sir[0];
                ginsum += sir[1];
                binsum += sir[2];

                rsum += rinsum;
                gsum += ginsum;
                bsum += binsum;

                stackpointer = (stackpointer + 1) % div;
                sir = stack[stackpointer % div];

                routsum += sir[0];
                goutsum += sir[1];
                boutsum += sir[2];

                rinsum -= sir[0];
                ginsum -= sir[1];
                binsum -= sir[2];

                yi++;
            }
            yw += w;
        }
        for (x = 0; x < w; x++) {
            rinsum = ginsum = binsum = routsum = goutsum = boutsum = rsum = gsum = bsum = 0;
            yp = -radius * w;
            for (i = -radius; i <= radius; i++) {
                yi = Math.max(0, yp) + x;
                sir = stack[i + radius];
                sir[0] = r[yi];
                sir[1] = g[yi];
                sir[2] = b[yi];
                rbs = r1 - Math.abs(i);
                rsum += r[yi] * rbs;
                gsum += g[yi] * rbs;
                bsum += b[yi] * rbs;
                if (i > 0) {
                    rinsum += sir[0];
                    ginsum += sir[1];
                    binsum += sir[2];
                } else {
                    routsum += sir[0];
                    goutsum += sir[1];
                    boutsum += sir[2];
                }
                if (i < hm) {
                    yp += w;
                }
            }
            yi = x;
            stackpointer = radius;
            for (y = 0; y < h; y++) {
                pix[yi] = (0xff000000 & pix[yi]) | (dv[rsum] << 16) | (dv[gsum] << 8) | dv[bsum];

                rsum -= routsum;
                gsum -= goutsum;
                bsum -= boutsum;

                stackstart = stackpointer - radius + div;
                sir = stack[stackstart % div];

                routsum -= sir[0];
                goutsum -= sir[1];
                boutsum -= sir[2];

                if (x == 0) {
                    vmin[y] = Math.min(y + r1, hm) * w;
                }
                p = x + vmin[y];
                sir[0] = r[p];
                sir[1] = g[p];
                sir[2] = b[p];

                rinsum += sir[0];
                ginsum += sir[1];
                binsum += sir[2];

                rsum += rinsum;
                gsum += ginsum;
                bsum += binsum;

                stackpointer = (stackpointer + 1) % div;
                sir = stack[stackpointer];

                routsum += sir[0];
                goutsum += sir[1];
                boutsum += sir[2];

                rinsum -= sir[0];
                ginsum -= sir[1];
                binsum -= sir[2];

                yi += w;
            }
        }
        bitmap.setPixels(pix, 0, w, 0, 0, w, h);
    }
}
