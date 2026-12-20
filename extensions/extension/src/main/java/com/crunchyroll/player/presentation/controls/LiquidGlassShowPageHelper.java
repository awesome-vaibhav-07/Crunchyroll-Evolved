package com.crunchyroll.player.presentation.controls;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.InputStream;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Liquid Glass redesign helper for Anime Details (ShowPageActivity), Dynamic Poster Backdrop,
 * Season Selector (qr0/s), Episode Cards (mr0/l0), Featured Music (FeaturedMusicLayout), and More Like This.
 * Activates ONLY when LiquidGlassNavBarHelper.isLiquidGlassEnabled(ctx) is true.
 */
public class LiquidGlassShowPageHelper {
    private static final String TAG = "LiquidGlassShow";
    private static final String TAG_BACKDROP = "LG_SHOW_POSTER_BACKDROP";
    private static final String TAG_SEASON_PILL = "LG_SEASON_PILL";
    private static final int TAG_EPISODE_STYLED = 0x7f0b7741;
    private static final int TAG_WIRED = 0x7f0b7742;
    private static final int TAG_EPISODE_KIND = 0x7f0b7743;
    private static final int TAG_GLASS_CIRCLE = 0x7f0b7744;
    private static final int BRAND_ORANGE = LiquidGlassNavBarHelper.BRAND_ORANGE;

    private static final int KIND_EMPTY = 0;
    private static final int KIND_TOOLBAR = 1;
    private static final int KIND_SEASON_NAV = 2;
    private static final int KIND_EPISODE = 3;

    private static final int AMBIENT_BASE_RGB = 0x0B0D14;

    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
    private static final ExecutorService IO_EXECUTOR = Executors.newSingleThreadExecutor();

    private static final Map<String, Bitmap> BLUR_CACHE = new LinkedHashMap<String, Bitmap>(8, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Bitmap> eldest) {
            return size() > 6;
        }
    };

    public static void attachToShowPageActivity(final Activity activity) {
        if (activity == null) return;
        if (!LiquidGlassNavBarHelper.isLiquidGlassEnabled(activity)) return;

        try {
            View content = activity.findViewById(android.R.id.content);
            if (!(content instanceof ViewGroup)) return;
            final ViewGroup contentGroup = (ViewGroup) content;

            if (activity.getWindow() != null) {
                activity.getWindow().setBackgroundDrawable(new ColorDrawable(0xFF000000 | AMBIENT_BASE_RGB));
            }

            ShowPageBackdropView backdrop = findBackdrop(contentGroup);
            if (backdrop == null) {
                backdrop = new ShowPageBackdropView(activity);
                backdrop.setTag(TAG_BACKDROP);
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                );
                contentGroup.addView(backdrop, 0, lp);
            }

            final ShowPageBackdropView activeBackdrop = backdrop;
            contentGroup.post(new Runnable() {
                @Override
                public void run() {
                    if (!LiquidGlassNavBarHelper.isLiquidGlassEnabled(activity)) return;
                    applyShowPageTheme(activity, contentGroup, activeBackdrop);
                    tryResolvePosterFromViewModel(activity, activeBackdrop);
                }
            });
        } catch (Throwable t) {
            android.util.Log.w(TAG, "attachToShowPageActivity failed", t);
        }
    }

    public static void onShowContentLoaded(final Activity activity, final Object contentContainer) {
        if (activity == null || contentContainer == null) return;
        if (!LiquidGlassNavBarHelper.isLiquidGlassEnabled(activity)) return;

        try {
            View content = activity.findViewById(android.R.id.content);
            if (!(content instanceof ViewGroup)) return;
            final ViewGroup contentGroup = (ViewGroup) content;
            ShowPageBackdropView backdrop = findBackdrop(contentGroup);
            if (backdrop == null) {
                attachToShowPageActivity(activity);
                backdrop = findBackdrop(contentGroup);
            }
            if (backdrop != null) {
                String url = extractPosterUrl(contentContainer);
                if (url != null) {
                    backdrop.loadPosterUrl(activity, url);
                }
            }
            final ShowPageBackdropView finalBackdrop = backdrop;
            contentGroup.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (finalBackdrop != null && LiquidGlassNavBarHelper.isLiquidGlassEnabled(activity)) {
                        applyShowPageTheme(activity, contentGroup, finalBackdrop);
                    }
                }
            }, 80L);
        } catch (Throwable t) {
            android.util.Log.w(TAG, "onShowContentLoaded failed", t);
        }
    }

    /**
     * Hooked directly from qr0/s (ShowPageSeasonPicker) onViewCreated(View, Bundle).
     */
    public static void styleSeasonPickerView(final View seasonView) {
        if (seasonView == null) return;
        final Context ctx = seasonView.getContext();
        if (ctx == null || !LiquidGlassNavBarHelper.isLiquidGlassEnabled(ctx)) return;

        try {
            final float radius = LiquidGlassNavBarHelper.dpf(ctx, 22f);
            GradientDrawable pill = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[] { 0x661C202C, 0x76121620 }
            );
            pill.setShape(GradientDrawable.RECTANGLE);
            pill.setCornerRadius(radius);
            pill.setStroke(LiquidGlassNavBarHelper.dp(ctx, 1f), 0x30FFFFFF);

            // Apply curvy pill to the Season Picker fragment root (wrapping both title & overflow icon)
            seasonView.setTag(TAG_SEASON_PILL);
            seasonView.setBackground(wrapWithRipple(pill, radius));
            if (Build.VERSION.SDK_INT >= 21) {
                seasonView.setOutlineProvider(new ViewOutlineProvider() {
                    @Override
                    public void getOutline(View view, Outline outline) {
                        if (view.getWidth() > 0 && view.getHeight() > 0) {
                            outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
                        }
                    }
                });
                seasonView.setClipToOutline(true);
            }

            int hMargin = LiquidGlassNavBarHelper.dp(ctx, 12f);
            int vMargin = LiquidGlassNavBarHelper.dp(ctx, 4f);
            ViewGroup.LayoutParams raw = seasonView.getLayoutParams();
            if (raw instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) raw;
                if (lp.leftMargin != hMargin || lp.rightMargin != hMargin || lp.topMargin != vMargin || lp.bottomMargin != vMargin) {
                    lp.leftMargin = hMargin;
                    lp.rightMargin = hMargin;
                    lp.topMargin = vMargin;
                    lp.bottomMargin = vMargin;
                    seasonView.setLayoutParams(lp);
                }
            } else {
                // If root is inside a FragmentContainerView / FrameLayout, style parent wrapper too
                if (seasonView.getParent() instanceof ViewGroup) {
                    ViewGroup p = (ViewGroup) seasonView.getParent();
                    ViewGroup.LayoutParams pRaw = p.getLayoutParams();
                    if (pRaw instanceof ViewGroup.MarginLayoutParams) {
                        ViewGroup.MarginLayoutParams plp = (ViewGroup.MarginLayoutParams) pRaw;
                        plp.leftMargin = hMargin;
                        plp.rightMargin = hMargin;
                        plp.topMargin = vMargin;
                        plp.bottomMargin = vMargin;
                        p.setLayoutParams(plp);
                    }
                }
            }

            int padH = LiquidGlassNavBarHelper.dp(ctx, 14f);
            int padV = LiquidGlassNavBarHelper.dp(ctx, 4f);
            seasonView.setPadding(padH, padV, padH, padV);

            // Recursively clear opaque dark child backgrounds inside the season bar
            clearInnerDarkBackgrounds(seasonView, true);
        } catch (Throwable ignored) {}
    }

    private static Drawable wrapWithRipple(GradientDrawable shape, float radiusPx) {
        if (Build.VERSION.SDK_INT >= 21) {
            GradientDrawable mask = new GradientDrawable();
            mask.setShape(GradientDrawable.RECTANGLE);
            mask.setCornerRadius(radiusPx);
            mask.setColor(0xFFFFFFFF);
            return new RippleDrawable(ColorStateList.valueOf(0x28FFFFFF), shape, mask);
        }
        return shape;
    }

    private static Drawable createShowGlassCard(Context ctx, float radiusDp, int topColor, int bottomColor, int strokeColor) {
        float r = LiquidGlassNavBarHelper.dpf(ctx, radiusDp);
        GradientDrawable card = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] { topColor, bottomColor }
        );
        card.setShape(GradientDrawable.RECTANGLE);
        card.setCornerRadius(r);
        card.setStroke(LiquidGlassNavBarHelper.dp(ctx, 1f), strokeColor);
        return wrapWithRipple(card, r);
    }

    private static void setRoundedOutline(View v, final float radiusDp) {
        if (Build.VERSION.SDK_INT >= 21) {
            v.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    if (view.getWidth() > 0 && view.getHeight() > 0) {
                        outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(),
                                LiquidGlassNavBarHelper.dpf(view.getContext(), radiusDp));
                    }
                }
            });
            v.setClipToOutline(true);
        }
    }

    /**
     * Hooked from FeaturedMusicLayout.onAttachedToWindow() & ShowPage theme refresh.
     */
    public static void attachToFeaturedMusicRecycler(final View rvObj) {
        if (!(rvObj instanceof ViewGroup)) return;
        final ViewGroup rv = (ViewGroup) rvObj;
        final Context ctx = rv.getContext();
        if (ctx == null || !LiquidGlassNavBarHelper.isLiquidGlassEnabled(ctx)) return;

        try {
            rv.setBackgroundColor(Color.TRANSPARENT);
            rv.setClipToPadding(false);
            int bottomPad = LiquidGlassNavBarHelper.dp(ctx, 92f);
            if (rv.getPaddingBottom() < bottomPad) {
                rv.setPadding(rv.getPaddingLeft(), rv.getPaddingTop(), rv.getPaddingRight(), bottomPad);
            }
            if (rv.getParent() instanceof ViewGroup) {
                ((ViewGroup) rv.getParent()).setBackgroundColor(Color.TRANSPARENT);
            }

            if (!Integer.valueOf(1).equals(rv.getTag(TAG_WIRED))) {
                rv.setTag(TAG_WIRED, 1);
                rv.setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener() {
                    @Override
                    public void onChildViewAdded(View parent, View child) {
                        if (LiquidGlassNavBarHelper.isLiquidGlassEnabled(ctx)) {
                            styleEpisodeItemView(child);
                        }
                    }

                    @Override
                    public void onChildViewRemoved(View parent, View child) {}
                });
                rv.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                    @Override
                    public boolean onPreDraw() {
                        if (!LiquidGlassNavBarHelper.isLiquidGlassEnabledCached()) return true;
                        reconcileRecyclerChildren(rv);
                        return true;
                    }
                });
            }

            for (int i = 0; i < rv.getChildCount(); i++) {
                styleEpisodeItemView(rv.getChildAt(i));
            }
        } catch (Throwable ignored) {}
    }

    private static void reconcileRecyclerChildren(ViewGroup rv) {
        for (int i = 0; i < rv.getChildCount(); i++) {
            View child = rv.getChildAt(i);
            Object cachedKind = child.getTag(TAG_EPISODE_KIND);
            int curKind = classifyEpisodeItem(child);
            if (!Integer.valueOf(1).equals(child.getTag(TAG_EPISODE_STYLED))
                    || !(cachedKind instanceof Integer)
                    || ((Integer) cachedKind).intValue() != curKind
                    || (curKind != KIND_EMPTY && curKind != KIND_TOOLBAR && child.getBackground() == null)) {
                styleEpisodeItemView(child);
            }
        }
    }

    private static int classifyEpisodeItem(View itemView) {
        if (itemView == null || itemView.getVisibility() != View.VISIBLE) return KIND_EMPTY;
        Context ctx = itemView.getContext();
        if (ctx == null) return KIND_EMPTY;

        int minThumbW = LiquidGlassNavBarHelper.dp(ctx, 48f);
        int minThumbH = LiquidGlassNavBarHelper.dp(ctx, 40f);
        boolean[] flags = new boolean[4]; // [hasText, hasLargeImage, hasDownloadAll, hasSeasonNav]
        inspectItemSignals(itemView, minThumbW, minThumbH, flags);

        boolean hasText = flags[0];
        boolean hasLargeImage = flags[1];
        boolean hasDownloadAll = flags[2];
        boolean hasSeasonNav = flags[3];

        if (!hasText && !hasLargeImage) return KIND_EMPTY;
        if (hasDownloadAll && !hasLargeImage) return KIND_TOOLBAR;
        if (hasSeasonNav && !hasLargeImage) return KIND_SEASON_NAV;

        String cls = itemView.getClass().getName();
        if (!hasLargeImage && (cls.contains("Space") || cls.contains("Divider") || cls.contains("Footer")
                || cls.contains("Loading") || cls.contains("Empty") || cls.contains("Placeholder"))) {
            return hasText ? KIND_SEASON_NAV : KIND_EMPTY;
        }
        return KIND_EPISODE;
    }

    private static void inspectItemSignals(View v, int minThumbW, int minThumbH, boolean[] flags) {
        if (v == null || v.getVisibility() != View.VISIBLE) return;
        if (v instanceof TextView) {
            CharSequence cs = ((TextView) v).getText();
            if (cs != null) {
                String trimmed = cs.toString().trim();
                if (!trimmed.isEmpty()) {
                    flags[0] = true;
                    String lower = trimmed.toLowerCase();
                    if (lower.contains("download all") || lower.contains("download season")
                            || lower.contains("cancel download") || lower.contains("delete all")) {
                        flags[2] = true;
                    }
                    if (lower.contains("next season") || lower.contains("previous season")) {
                        flags[3] = true;
                    }
                }
            }
            return;
        }
        if (v instanceof ImageView) {
            ViewGroup.LayoutParams lp = v.getLayoutParams();
            int w = Math.max(v.getWidth(), lp != null && lp.width > 0 ? lp.width : 0);
            int h = Math.max(v.getHeight(), lp != null && lp.height > 0 ? lp.height : 0);
            if (w >= minThumbW || h >= minThumbH) {
                flags[1] = true;
            }
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                inspectItemSignals(vg.getChildAt(i), minThumbW, minThumbH, flags);
            }
        }
    }

    public static void styleEpisodeItemView(final View itemView) {
        if (itemView == null) return;
        Context ctx = itemView.getContext();
        if (ctx == null || !LiquidGlassNavBarHelper.isLiquidGlassEnabled(ctx)) return;

        try {
            if (itemView instanceof TextView) {
                itemView.setTag(TAG_EPISODE_STYLED, 1);
                itemView.setTag(TAG_EPISODE_KIND, KIND_EMPTY);
                itemView.setBackgroundColor(Color.TRANSPARENT);
                ((TextView) itemView).setTextColor(0xFFC2C8D4);
                return;
            }

            int kind = classifyEpisodeItem(itemView);
            itemView.setTag(TAG_EPISODE_STYLED, 1);
            itemView.setTag(TAG_EPISODE_KIND, kind);

            if (kind == KIND_EMPTY) {
                itemView.setBackgroundColor(Color.TRANSPARENT);
                if (Build.VERSION.SDK_INT >= 21) {
                    itemView.setClipToOutline(false);
                }
                clearInnerDarkBackgrounds(itemView, true);
                return;
            }

            if (kind == KIND_TOOLBAR) {
                // Keep Download All / Filter row open on the blurred backdrop instead of wrapping in a giant card
                itemView.setBackgroundColor(Color.TRANSPARENT);
                if (Build.VERSION.SDK_INT >= 21) {
                    itemView.setClipToOutline(false);
                }
                clearInnerDarkBackgrounds(itemView, true);

                int hMargin = LiquidGlassNavBarHelper.dp(ctx, 12f);
                int vMargin = LiquidGlassNavBarHelper.dp(ctx, 2f);
                applyMargins(itemView, hMargin, hMargin, vMargin, vMargin);
                itemView.setPadding(LiquidGlassNavBarHelper.dp(ctx, 2f), LiquidGlassNavBarHelper.dp(ctx, 2f),
                        LiquidGlassNavBarHelper.dp(ctx, 2f), LiquidGlassNavBarHelper.dp(ctx, 2f));
                styleToolbarRowControls(ctx, itemView);
                return;
            }

            if (kind == KIND_SEASON_NAV) {
                // Minimal, compact frosted glass pill(s) for Next Season / Previous Season (not a giant full-width box)
                itemView.setBackgroundColor(Color.TRANSPARENT);
                if (Build.VERSION.SDK_INT >= 21) {
                    itemView.setClipToOutline(false);
                }
                itemView.setMinimumHeight(0);
                clearInnerDarkBackgrounds(itemView, true);

                int hMargin = LiquidGlassNavBarHelper.dp(ctx, 12f);
                int vMargin = LiquidGlassNavBarHelper.dp(ctx, 8f);
                applyMargins(itemView, hMargin, hMargin, vMargin, vMargin);
                itemView.setPadding(0, LiquidGlassNavBarHelper.dp(ctx, 4f), 0, LiquidGlassNavBarHelper.dp(ctx, 8f));
                styleSeasonNavPills(ctx, itemView);
                return;
            }

            // Standard episode / featured music card: single translucent glass card with zero black inner rectangle
            clearInnerDarkBackgrounds(itemView, true);
            itemView.setBackground(createShowGlassCard(ctx, 18f, 0x56191D28, 0x6810131C, 0x2AFFFFFF));
            setRoundedOutline(itemView, 18f);

            int hMargin = LiquidGlassNavBarHelper.dp(ctx, 12f);
            int vMargin = LiquidGlassNavBarHelper.dp(ctx, 5f);
            applyMargins(itemView, hMargin, hMargin, vMargin, vMargin);

            int pad = LiquidGlassNavBarHelper.dp(ctx, 10f);
            itemView.setPadding(pad, pad, pad, pad);

            styleEpisodeChildren(ctx, itemView);
        } catch (Throwable ignored) {}
    }

    private static void applyMargins(View v, int left, int right, int top, int bottom) {
        ViewGroup.LayoutParams raw = v.getLayoutParams();
        if (raw instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) raw;
            if (lp.leftMargin != left || lp.rightMargin != right || lp.topMargin != top || lp.bottomMargin != bottom) {
                lp.leftMargin = left;
                lp.rightMargin = right;
                lp.topMargin = top;
                lp.bottomMargin = bottom;
                v.setLayoutParams(lp);
            }
        }
    }

    private static void clearInnerDarkBackgrounds(View root, boolean skipRoot) {
        if (root == null) return;
        if (!skipRoot && !TAG_SEASON_PILL.equals(root.getTag())) {
            String cls = root.getClass().getName();
            if (cls.contains("CardView")) {
                try {
                    root.getClass().getMethod("setCardBackgroundColor", int.class).invoke(root, Color.TRANSPARENT);
                    root.getClass().getMethod("setCardElevation", float.class).invoke(root, 0f);
                } catch (Throwable ignored) {}
            }
            if (!(root instanceof ImageView) && !(root instanceof ProgressBar) && !(root instanceof android.widget.Button)) {
                Drawable bg = root.getBackground();
                if (isDarkOpaqueDrawable(bg)) {
                    root.setBackgroundColor(Color.TRANSPARENT);
                } else if (root instanceof ViewGroup && bg != null && !(root instanceof TextView)) {
                    // For non-clickable inner containers, clear opaque StateList/Layer/Ripple dark fills
                    if (bg instanceof RippleDrawable) {
                        RippleDrawable rd = (RippleDrawable) bg;
                        if (rd.getNumberOfLayers() > 0 && isDarkOpaqueDrawable(rd.getDrawable(0))) {
                            root.setBackgroundColor(Color.TRANSPARENT);
                        }
                    } else if (bg instanceof LayerDrawable) {
                        LayerDrawable ld = (LayerDrawable) bg;
                        if (ld.getNumberOfLayers() > 0 && isDarkOpaqueDrawable(ld.getDrawable(0))) {
                            root.setBackgroundColor(Color.TRANSPARENT);
                        }
                    } else {
                        String bgCls = bg.getClass().getName();
                        if (bgCls.contains("StateListDrawable") || bgCls.contains("MaterialShapeDrawable")) {
                            root.setBackgroundColor(Color.TRANSPARENT);
                        }
                    }
                }
            }
        }
        if (root instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) root;
            for (int i = 0; i < vg.getChildCount(); i++) {
                clearInnerDarkBackgrounds(vg.getChildAt(i), false);
            }
        }
    }

    private static boolean isDarkOpaqueDrawable(Drawable d) {
        if (d instanceof ColorDrawable) {
            int col = ((ColorDrawable) d).getColor();
            int alpha = (col >>> 24) & 0xFF;
            int r = (col >>> 16) & 0xFF;
            int g = (col >>> 8) & 0xFF;
            int b = col & 0xFF;
            return alpha > 0 && r < 0x38 && g < 0x38 && b < 0x3C;
        }
        return false;
    }

    private static void styleToolbarRowControls(Context ctx, View root) {
        if (!(root instanceof ViewGroup)) return;
        ViewGroup vg = (ViewGroup) root;
        for (int i = 0; i < vg.getChildCount(); i++) {
            View c = vg.getChildAt(i);
            if (c.getVisibility() != View.VISIBLE) continue;

            if (c instanceof ImageButton || (c instanceof ImageView && c.isClickable())) {
                GradientDrawable circle = new GradientDrawable();
                circle.setShape(GradientDrawable.OVAL);
                circle.setColor(0x661A1F2B);
                circle.setStroke(LiquidGlassNavBarHelper.dp(ctx, 1f), 0x30FFFFFF);
                c.setBackground(circle);
                int p = LiquidGlassNavBarHelper.dp(ctx, 8f);
                c.setPadding(p, p, p, p);
                continue;
            }
            if (c instanceof TextView) {
                CharSequence txt = ((TextView) c).getText();
                if (txt != null && txt.toString().toLowerCase().contains("download")) {
                    c.setBackground(createShowGlassCard(ctx, 20f, 0x661A1F2B, 0x74121620, 0x30FFFFFF));
                    setRoundedOutline(c, 20f);
                    c.setPadding(LiquidGlassNavBarHelper.dp(ctx, 14f), LiquidGlassNavBarHelper.dp(ctx, 7f),
                            LiquidGlassNavBarHelper.dp(ctx, 14f), LiquidGlassNavBarHelper.dp(ctx, 7f));
                    continue;
                }
            }
            if (c instanceof ViewGroup) {
                boolean hasDownload = false;
                for (int j = 0; j < ((ViewGroup) c).getChildCount(); j++) {
                    View gc = ((ViewGroup) c).getChildAt(j);
                    if (gc instanceof TextView && ((TextView) gc).getText() != null
                            && ((TextView) gc).getText().toString().toLowerCase().contains("download")) {
                        hasDownload = true;
                        break;
                    }
                }
                if (hasDownload && ((ViewGroup) c).getChildCount() <= 3 && c.isClickable()) {
                    c.setBackground(createShowGlassCard(ctx, 20f, 0x661A1F2B, 0x74121620, 0x30FFFFFF));
                    setRoundedOutline(c, 20f);
                    c.setPadding(LiquidGlassNavBarHelper.dp(ctx, 12f), LiquidGlassNavBarHelper.dp(ctx, 6f),
                            LiquidGlassNavBarHelper.dp(ctx, 12f), LiquidGlassNavBarHelper.dp(ctx, 6f));
                } else {
                    styleToolbarRowControls(ctx, c);
                }
            }
        }
    }

    private static void styleEpisodeChildren(final Context ctx, View root) {
        if (root instanceof ProgressBar) {
            ProgressBar pb = (ProgressBar) root;
            if (Build.VERSION.SDK_INT >= 21) {
                pb.setProgressTintList(ColorStateList.valueOf(BRAND_ORANGE));
                pb.setProgressBackgroundTintList(ColorStateList.valueOf(0x38FFFFFF));
            }
            return;
        }
        if (root instanceof TextView) {
            TextView tv = (TextView) root;
            CharSequence txt = tv.getText();
            if (txt != null) {
                String lower = txt.toString().trim().toLowerCase();
                if (lower.contains("next season") || lower.contains("previous season")) {
                    tv.setTextColor(0xFFF5F7FA);
                }
            }
            return;
        }
        if (root instanceof ImageView) {
            ImageView iv = (ImageView) root;
            int w = Math.max(iv.getWidth(), iv.getLayoutParams() != null ? iv.getLayoutParams().width : 0);
            int h = Math.max(iv.getHeight(), iv.getLayoutParams() != null ? iv.getLayoutParams().height : 0);
            if (w >= LiquidGlassNavBarHelper.dp(ctx, 52f) || h >= LiquidGlassNavBarHelper.dp(ctx, 42f)) {
                setRoundedOutline(iv, 12f);
            }
            return;
        }
        if (root instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) root;
            for (int i = 0; i < vg.getChildCount(); i++) {
                styleEpisodeChildren(ctx, vg.getChildAt(i));
            }
        }
    }

    private static void applyShowPageTheme(final Activity activity, ViewGroup contentGroup, final ShowPageBackdropView backdrop) {
        // 1. Clear ALL opaque dark backgrounds on layout containers so ambient blurred poster renders everywhere
        clearShowOpaqueBackgrounds(contentGroup);

        // 1b. Keep original HeroImage visible so ONLY ONE clean, properly framed hero poster renders at top
        Object heroObj = LiquidGlassNavBarHelper.invokeZeroArg(activity, "xg");
        if (heroObj instanceof View) {
            View hero = (View) heroObj;
            hero.setVisibility(View.VISIBLE);
            hero.setAlpha(1f);
        }

        // 2. Wire AppBarLayout scroll -> progressive blur + parallax + scrolled toolbar scrim (prevents status bar clash)
        Object appBarObj = LiquidGlassNavBarHelper.invokeZeroArg(activity, "sg");
        if (appBarObj instanceof ViewGroup) {
            ViewGroup appBar = (ViewGroup) appBarObj;
            wireAppBarScroll(activity, appBar, contentGroup, backdrop);
            appBar.setBackgroundColor(Color.TRANSPARENT);
        }

        // 3. Soften ShowSummaryLayout gradient + add frosted glass circles under My List / Share / Manga
        Object summaryObj = LiquidGlassNavBarHelper.invokeZeroArg(activity, "Cg");
        if (summaryObj instanceof ViewGroup) {
            styleShowSummary(activity, (ViewGroup) summaryObj);
        }

        // 4. Season Picker Fragment ("Season 1 Part 1") -> extract Fragment.getView() & style as curvy glass pill!
        Object seasonObj = LiquidGlassNavBarHelper.invokeZeroArg(activity, "Bg");
        if (seasonObj instanceof View) {
            styleSeasonPickerView((View) seasonObj);
        } else if (seasonObj != null) {
            Object fragView = LiquidGlassNavBarHelper.invokeZeroArg(seasonObj, "getView");
            if (fragView instanceof View) {
                styleSeasonPickerView((View) fragView);
            }
        }

        // 5. Episodes & Featured Music & More Like This Tabs
        Object tabsObj = LiquidGlassNavBarHelper.invokeZeroArg(activity, "getContentTabs");
        if (tabsObj instanceof ViewGroup) {
            styleContentTabs(activity, (ViewGroup) tabsObj);
        }
        Object tabsContainerObj = LiquidGlassNavBarHelper.invokeZeroArg(activity, "getContentTabsContainer");
        if (tabsContainerObj instanceof View) {
            ((View) tabsContainerObj).setBackgroundColor(Color.TRANSPARENT);
        }

        // 6. SyncedToolbarLayout (Download All / Filter toolbar)
        Object syncedObj = LiquidGlassNavBarHelper.invokeZeroArg(activity, "getSyncedToolbar");
        if (syncedObj instanceof ViewGroup) {
            styleSyncedToolbar(activity, (ViewGroup) syncedObj);
        }

        // 7. AssetsRecyclerView (Episodes list)
        Object rvObj = LiquidGlassNavBarHelper.invokeZeroArg(activity, "tg");
        if (rvObj instanceof ViewGroup) {
            wireEpisodesRecyclerView(activity, (ViewGroup) rvObj, backdrop);
        }

        // 8. FeaturedMusicLayout (RecyclerView) & SimilarShowsLayout (More Like This)
        Object musicObj = LiquidGlassNavBarHelper.invokeZeroArg(activity, "wg");
        if (musicObj instanceof ViewGroup) {
            ((ViewGroup) musicObj).setBackgroundColor(Color.TRANSPARENT);
            List<View> musicRvs = new ArrayList<View>();
            collectByClassName((ViewGroup) musicObj, "RecyclerView", musicRvs);
            for (View mrv : musicRvs) {
                attachToFeaturedMusicRecycler(mrv);
            }
        }
        Object similarObj = LiquidGlassNavBarHelper.invokeZeroArg(activity, "Dg");
        if (similarObj instanceof ViewGroup) {
            ((ViewGroup) similarObj).setBackgroundColor(Color.TRANSPARENT);
        }

        // 9. Sticky Bottom Playback CTA (Rewatch / Start Watching + My List bookmark circle)
        Object ctaObj = LiquidGlassNavBarHelper.invokeZeroArg(activity, "vg");
        if (ctaObj instanceof ViewGroup) {
            styleStickyBottomCta(activity, (ViewGroup) ctaObj);
        }

        // 10. Top Navigation Buttons (Back / Cast / Overflow)
        styleTopBarGlassButtons(activity, contentGroup, 0f);
    }

    private static void clearShowOpaqueBackgrounds(ViewGroup root) {
        for (int i = 0; i < root.getChildCount(); i++) {
            View c = root.getChildAt(i);
            if (c instanceof ShowPageBackdropView) continue;
            if (TAG_SEASON_PILL.equals(c.getTag())) continue;
            if (Integer.valueOf(1).equals(c.getTag(TAG_EPISODE_STYLED))) continue;

            String cls = c.getClass().getName();
            if (cls.contains("ShowPageCtaLayout") || cls.contains("PlayableAssetItemView")) continue;

            // Clear opaque ColorDrawable backgrounds on generic containers & summary backdrop Views
            Drawable bg = c.getBackground();
            if (c instanceof ViewGroup && !cls.contains("Toolbar") && !cls.contains("Button")) {
                if (bg instanceof ColorDrawable || cls.contains("CoordinatorLayout")
                        || cls.contains("AppBarLayout") || cls.contains("CollapsingToolbarLayout")
                        || cls.contains("AssetsRecyclerView") || cls.contains("ShowSummaryLayout")) {
                    c.setBackgroundColor(Color.TRANSPARENT);
                }
                clearShowOpaqueBackgrounds((ViewGroup) c);
            } else if (!(c instanceof ImageView) && !(c instanceof android.widget.Button) && bg instanceof ColorDrawable) {
                int col = ((ColorDrawable) bg).getColor();
                if ((col & 0xFF000000) != 0 && (col & 0x00FFFFFF) < 0x00242424) {
                    c.setBackgroundColor(Color.TRANSPARENT);
                }
            }
        }
    }

    private static void wireAppBarScroll(final Activity activity, final ViewGroup appBar, final ViewGroup contentGroup, final ShowPageBackdropView backdrop) {
        if (Integer.valueOf(1).equals(appBar.getTag(TAG_WIRED))) return;
        appBar.setTag(TAG_WIRED, 1);

        try {
            Class<?> listenerCls = Class.forName("com.google.android.material.appbar.AppBarLayout$OnOffsetChangedListener");
            Object proxy = Proxy.newProxyInstance(
                    listenerCls.getClassLoader(),
                    new Class<?>[] { listenerCls },
                    new InvocationHandler() {
                        @Override
                        public Object invoke(Object proxyObj, Method method, Object[] args) {
                            if ("onOffsetChanged".equals(method.getName()) && args != null && args.length >= 2) {
                                int offset = ((Integer) args[1]).intValue();
                                int totalRange = Math.max(1, getTotalScrollRange(appBar));
                                float progress = Math.min(1f, Math.max(0f, Math.abs(offset) / (float) totalRange));
                                backdrop.setAppBarScroll(progress);
                                updateHeroBlurOnScroll(activity, backdrop);
                                styleTopBarGlassButtons(activity, contentGroup, progress);
                            }
                            return null;
                        }
                    }
            );
            Method addMethod = appBar.getClass().getMethod("addOnOffsetChangedListener", listenerCls);
            addMethod.invoke(appBar, proxy);
        } catch (Throwable ignored) {}
    }

    private static int getTotalScrollRange(View appBar) {
        Object res = LiquidGlassNavBarHelper.invokeZeroArg(appBar, "getTotalScrollRange");
        if (res instanceof Integer && ((Integer) res).intValue() > 0) {
            return ((Integer) res).intValue();
        }
        return Math.max(400, appBar.getHeight());
    }

    private static void wireEpisodesRecyclerView(final Activity activity, final ViewGroup rv, final ShowPageBackdropView backdrop) {
        rv.setBackgroundColor(Color.TRANSPARENT);
        rv.setClipToPadding(false);

        int bottomPad = LiquidGlassNavBarHelper.dp(activity, 92f);
        if (rv.getPaddingBottom() < bottomPad) {
            rv.setPadding(rv.getPaddingLeft(), rv.getPaddingTop(), rv.getPaddingRight(), bottomPad);
        }

        if (!Integer.valueOf(1).equals(rv.getTag(TAG_WIRED))) {
            rv.setTag(TAG_WIRED, 1);
            rv.setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener() {
                @Override
                public void onChildViewAdded(View parent, View child) {
                    if (LiquidGlassNavBarHelper.isLiquidGlassEnabled(activity)) {
                        styleEpisodeItemView(child);
                    }
                }

                @Override
                public void onChildViewRemoved(View parent, View child) {}
            });

            rv.getViewTreeObserver().addOnScrollChangedListener(new ViewTreeObserver.OnScrollChangedListener() {
                @Override
                public void onScrollChanged() {
                    int scrollY = rv.getChildCount() == 0 ? 0 : Math.max(0, -rv.getChildAt(0).getTop());
                    backdrop.setListScrollPx(scrollY);
                    updateHeroBlurOnScroll(activity, backdrop);
                }
            });

            rv.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                @Override
                public boolean onPreDraw() {
                    if (!LiquidGlassNavBarHelper.isLiquidGlassEnabledCached()) return true;
                    reconcileRecyclerChildren(rv);
                    return true;
                }
            });
        }

        for (int i = 0; i < rv.getChildCount(); i++) {
            styleEpisodeItemView(rv.getChildAt(i));
        }
    }

    private static void styleShowSummary(Context ctx, final ViewGroup summary) {
        summary.setBackgroundColor(Color.TRANSPARENT);
        Object summaryContentObj = LiquidGlassNavBarHelper.invokeZeroArg(summary, "getShowSummaryContent");
        if (summaryContentObj instanceof View) {
            View sc = (View) summaryContentObj;
            sc.setBackgroundColor(Color.TRANSPARENT);
            if (sc instanceof ViewGroup) {
                clearShowOpaqueBackgrounds((ViewGroup) sc);
            }
        }
        clearShowOpaqueBackgrounds(summary);

        Object gradObj = LiquidGlassNavBarHelper.invokeZeroArg(summary, "getGradient");
        if (gradObj instanceof View) {
            GradientDrawable softFade = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[] { 0x000B0D14, 0x360B0D14, 0x6A0B0D14 }
            );
            ((View) gradObj).setBackground(softFade);
        }

        Object moreBtnObj = LiquidGlassNavBarHelper.invokeZeroArg(summary, "getCtaButton");
        if (moreBtnObj instanceof TextView) {
            ((TextView) moreBtnObj).setTextColor(BRAND_ORANGE);
        }

        Object descObj = LiquidGlassNavBarHelper.invokeZeroArg(summary, "getDescription");
        if (descObj instanceof TextView) {
            TextView tv = (TextView) descObj;
            tv.setBackgroundColor(Color.TRANSPARENT);
            tv.setTextColor(0xFFEAECEF);
            tv.setLineSpacing(LiquidGlassNavBarHelper.dpf(ctx, 2f), 1.08f);
        }

        // Frosted glass circles around My List / Share / Manga are rendered directly in ShowCtaKt Compose
        // so count & alignment match exact visible buttons on every show.
        Object ctaContainerObj = LiquidGlassNavBarHelper.invokeZeroArg(summary, "getCtaContainer");
        if (ctaContainerObj instanceof View) {
            ((View) ctaContainerObj).setBackgroundColor(Color.TRANSPARENT);
        }
    }

    private static void styleContentTabs(Context ctx, ViewGroup tabs) {
        tabs.setBackgroundColor(Color.TRANSPARENT);
        try {
            Method setIndicatorColor = tabs.getClass().getMethod("setSelectedTabIndicatorColor", int.class);
            setIndicatorColor.invoke(tabs, BRAND_ORANGE);
        } catch (Throwable ignored) {}
    }

    private static void styleSyncedToolbar(Context ctx, ViewGroup toolbar) {
        toolbar.setBackgroundColor(Color.TRANSPARENT);
        for (int i = 0; i < toolbar.getChildCount(); i++) {
            View c = toolbar.getChildAt(i);
            if (c instanceof ViewGroup || c instanceof TextView) {
                CharSequence txt = (c instanceof TextView) ? ((TextView) c).getText() : null;
                if (txt != null && txt.toString().toLowerCase().contains("download")) {
                    GradientDrawable pill = new GradientDrawable();
                    pill.setShape(GradientDrawable.RECTANGLE);
                    pill.setCornerRadius(LiquidGlassNavBarHelper.dpf(ctx, 20f));
                    pill.setColor(0x7814161C);
                    pill.setStroke(LiquidGlassNavBarHelper.dp(ctx, 1f), 0x38FFFFFF);
                    c.setBackground(pill);
                }
            }
        }
    }

    private static void styleStickyBottomCta(final Context ctx, ViewGroup ctaLayout) {
        ctaLayout.setBackgroundColor(Color.TRANSPARENT);
        ctaLayout.setClipChildren(false);
        ctaLayout.setClipToPadding(false);

        Object ctaBtnObj = LiquidGlassNavBarHelper.invokeZeroArg(ctaLayout, "getCtaText");
        if (ctaBtnObj instanceof View) {
            View btn = (View) ctaBtnObj;
            float pillR = LiquidGlassNavBarHelper.dpf(ctx, 26f);
            GradientDrawable orangePill = new GradientDrawable();
            orangePill.setShape(GradientDrawable.RECTANGLE);
            orangePill.setCornerRadius(pillR);
            orangePill.setColor(BRAND_ORANGE);
            btn.setBackground(orangePill);
            if (Build.VERSION.SDK_INT >= 21) {
                btn.setBackgroundTintList(ColorStateList.valueOf(BRAND_ORANGE));
            }
            if (btn instanceof TextView) {
                ((TextView) btn).setTextColor(0xFF080808);
            }
        }

        // Style bookmark icon button next to primary CTA into circular frosted glass pill
        for (int i = 0; i < ctaLayout.getChildCount(); i++) {
            View child = ctaLayout.getChildAt(i);
            if (child instanceof ImageButton || (child instanceof ImageView && child != ctaBtnObj)) {
                GradientDrawable circle = new GradientDrawable();
                circle.setShape(GradientDrawable.OVAL);
                circle.setColor(0x8814161C);
                circle.setStroke(LiquidGlassNavBarHelper.dp(ctx, 1f), 0x38FFFFFF);
                child.setBackground(circle);
            }
        }
    }

    private static void styleSeasonNavPills(Context ctx, View root) {
        List<TextView> visibleBtns = new ArrayList<TextView>();
        collectVisibleSeasonTextViews(root, visibleBtns);
        if (visibleBtns.isEmpty()) return;

        boolean single = (visibleBtns.size() == 1);
        for (TextView tv : visibleBtns) {
            tv.setSingleLine(true);
            tv.setMaxLines(1);
            tv.setEllipsize(null);
            tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13.5f);
            tv.setTextColor(0xFFF2F4F8);
            tv.setGravity(android.view.Gravity.CENTER);
            tv.setCompoundDrawablePadding(LiquidGlassNavBarHelper.dp(ctx, 6f));
            tv.setMinHeight(0);
            tv.setMinimumHeight(0);
            tv.setMinWidth(0);
            tv.setMinimumWidth(0);
            tv.setPadding(
                    LiquidGlassNavBarHelper.dp(ctx, 18f),
                    LiquidGlassNavBarHelper.dp(ctx, 9f),
                    LiquidGlassNavBarHelper.dp(ctx, 14f),
                    LiquidGlassNavBarHelper.dp(ctx, 9f)
            );
            tv.setBackground(createShowGlassCard(ctx, 22f, 0x5C1A1F2B, 0x6C121620, 0x30FFFFFF));
            setRoundedOutline(tv, 22f);

            ViewGroup.LayoutParams raw = tv.getLayoutParams();
            if (raw != null) {
                boolean changed = false;
                if (raw.width != ViewGroup.LayoutParams.WRAP_CONTENT) {
                    raw.width = ViewGroup.LayoutParams.WRAP_CONTENT;
                    changed = true;
                }
                if (raw.height != ViewGroup.LayoutParams.WRAP_CONTENT) {
                    raw.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                    changed = true;
                }
                if (single && raw instanceof FrameLayout.LayoutParams) {
                    ((FrameLayout.LayoutParams) raw).gravity = android.view.Gravity.CENTER;
                    changed = true;
                } else if (single && raw instanceof android.widget.LinearLayout.LayoutParams) {
                    ((android.widget.LinearLayout.LayoutParams) raw).gravity = android.view.Gravity.CENTER;
                    changed = true;
                } else if (single && raw instanceof android.widget.RelativeLayout.LayoutParams) {
                    ((android.widget.RelativeLayout.LayoutParams) raw).addRule(android.widget.RelativeLayout.CENTER_IN_PARENT);
                    changed = true;
                }
                if (changed) {
                    tv.setLayoutParams(raw);
                }
            }
            // If parent inside rr0/d is a LinearLayout or FrameLayout with fixed height, relax it
            if (tv.getParent() instanceof ViewGroup) {
                ViewGroup p = (ViewGroup) tv.getParent();
                p.setBackgroundColor(Color.TRANSPARENT);
                p.setMinimumHeight(0);
                if (single && p instanceof android.widget.LinearLayout) {
                    ((android.widget.LinearLayout) p).setGravity(android.view.Gravity.CENTER);
                }
                ViewGroup.LayoutParams plp = p.getLayoutParams();
                if (plp != null && plp.height > 0) {
                    plp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                    p.setLayoutParams(plp);
                }
            }
        }
        // Collapse outer height to WRAP_CONTENT so no empty space remains around the pill
        ViewGroup.LayoutParams rlp = root.getLayoutParams();
        if (rlp != null && rlp.height > 0) {
            rlp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            root.setLayoutParams(rlp);
        }
    }

    private static void collectVisibleSeasonTextViews(View root, List<TextView> out) {
        if (root == null || root.getVisibility() != View.VISIBLE) return;
        if (root instanceof TextView) {
            CharSequence cs = ((TextView) root).getText();
            if (cs != null && cs.toString().trim().length() > 0) {
                out.add((TextView) root);
            }
            return;
        }
        if (root instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) root;
            for (int i = 0; i < vg.getChildCount(); i++) {
                collectVisibleSeasonTextViews(vg.getChildAt(i), out);
            }
        }
    }

    private static void styleTopBarGlassButtons(Context ctx, ViewGroup root, float collapseProgress) {
        List<View> toolbars = new ArrayList<View>();
        collectByClassName(root, "Toolbar", toolbars);
        int scrimAlpha = Math.round(Math.max(0f, (collapseProgress - 0.16f) / 0.60f) * 230f);
        if (scrimAlpha > 230) scrimAlpha = 230;
        int tbColor = Color.argb(scrimAlpha, 11, 13, 20);
        for (View tb : toolbars) {
            tb.setBackgroundColor(tbColor);
            if (tb instanceof ViewGroup) {
                styleToolbarIconsRecursive(ctx, (ViewGroup) tb);
            }
        }
    }

    private static void styleToolbarIconsRecursive(Context ctx, ViewGroup vg) {
        for (int i = 0; i < vg.getChildCount(); i++) {
            View c = vg.getChildAt(i);
            if (c.getVisibility() != View.VISIBLE) continue;

            String cls = c.getClass().getName();
            if (cls.contains("ActionMenuView")) {
                styleToolbarIconsRecursive(ctx, (ViewGroup) c);
                continue;
            }
            boolean isActionIcon = (c instanceof ImageButton)
                    || cls.contains("MediaRouteButton")
                    || cls.contains("OverflowMenuButton")
                    || cls.contains("ActionMenuItemView")
                    || (c instanceof ImageView && c.isClickable());

            if (isActionIcon) {
                applyCompactGlassCircle(ctx, c, 36f);
                continue;
            }
            if (c instanceof ViewGroup && !cls.contains("Toolbar")) {
                // Handle menu wrapper views containing a MediaRouteButton / ImageView (e.g., Cast action view)
                ViewGroup sub = (ViewGroup) c;
                boolean hasMediaRoute = false;
                for (int j = 0; j < sub.getChildCount(); j++) {
                    String sCls = sub.getChildAt(j).getClass().getName();
                    if (sCls.contains("MediaRouteButton")) {
                        hasMediaRoute = true;
                        break;
                    }
                }
                if (hasMediaRoute) {
                    applyCompactGlassCircle(ctx, sub, 36f);
                } else {
                    styleToolbarIconsRecursive(ctx, sub);
                }
            }
        }
    }

    private static void updateHeroBlurOnScroll(Activity activity, ShowPageBackdropView backdrop) {
        if (activity == null || backdrop == null) return;
        try {
            Object heroObj = LiquidGlassNavBarHelper.invokeZeroArg(activity, "xg");
            if (!(heroObj instanceof View)) return;
            View hero = (View) heroObj;

            float totalScroll = backdrop.getTotalScrollProgress();
            // Smooth hardware-accelerated RenderEffect blur on Android 12+ (never blurs foreground UI)
            if (Build.VERSION.SDK_INT >= 31) {
                float blurRadius = Math.max(0f, (totalScroll - 0.04f) / 0.96f) * 26f;
                if (blurRadius < 0.6f) {
                    hero.setRenderEffect(null);
                } else {
                    hero.setRenderEffect(RenderEffect.createBlurEffect(blurRadius, blurRadius, Shader.TileMode.CLAMP));
                }
                hero.setAlpha(1f - totalScroll * 0.42f);
            } else {
                // Pre-Android 12 fallback: cross-fade crisp hero into the 3-pass blurred ShowPageBackdropView
                hero.setAlpha(Math.max(0.06f, 1f - totalScroll * 0.94f));
            }
        } catch (Throwable ignored) {}
    }

    private static void applyCompactGlassCircle(final Context ctx, final View v, final float targetSizeDp) {
        final int targetPx = LiquidGlassNavBarHelper.dp(ctx, targetSizeDp);
        int w = v.getWidth();
        int h = v.getHeight();
        if (w <= 0 && v.getLayoutParams() != null && v.getLayoutParams().width > 0) {
            w = v.getLayoutParams().width;
        }
        if (h <= 0 && v.getLayoutParams() != null && v.getLayoutParams().height > 0) {
            h = v.getLayoutParams().height;
        }

        // Compute true visual center from asymmetric Toolbar / ActionMenuView padding so X, Cast & overflow dots stay dead-center
        int padL = v.getPaddingLeft();
        int padR = v.getPaddingRight();
        int padT = v.getPaddingTop();
        int padB = v.getPaddingBottom();

        int maxR = (w > 0 && h > 0)
                ? Math.max(LiquidGlassNavBarHelper.dp(ctx, 12f), Math.min(targetPx, Math.min(w, h)) / 2)
                : targetPx / 2;
        int circleSize = maxR * 2;

        int inL, inR, inT, inB;
        if (w > 0 && h > 0) {
            int cx = padL + Math.max(0, w - padL - padR) / 2;
            int cy = padT + Math.max(0, h - padT - padB) / 2;
            cx = Math.max(maxR, Math.min(w - maxR, cx));
            cy = Math.max(maxR, Math.min(h - maxR, cy));
            inL = cx - maxR;
            inR = w - (cx + maxR);
            inT = cy - maxR;
            inB = h - (cy + maxR);
        } else {
            inL = inR = inT = inB = LiquidGlassNavBarHelper.dp(ctx, 4f);
        }

        String sig = inL + "," + inT + "," + inR + "," + inB + ":" + circleSize;
        if (sig.equals(v.getTag(TAG_GLASS_CIRCLE))) return;
        v.setTag(TAG_GLASS_CIRCLE, sig);

        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(0x70141822);
        circle.setStroke(LiquidGlassNavBarHelper.dp(ctx, 1f), 0x34FFFFFF);
        circle.setSize(circleSize, circleSize);

        InsetDrawable centered = new InsetDrawable(circle, inL, inT, inR, inB);
        v.setBackground(centered);

        // Recompute exact padding-centered insets once laid out so every toolbar circle stays perfectly round & centered
        if (v.getWidth() <= 0 || v.getHeight() <= 0) {
            v.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                @Override
                public void onLayoutChange(View view, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                    int nw = r - l;
                    int nh = b - t;
                    if (nw > 0 && nh > 0) {
                        view.removeOnLayoutChangeListener(this);
                        applyCompactGlassCircle(ctx, view, targetSizeDp);
                    }
                }
            });
        }
    }

    private static void collectByClassName(ViewGroup root, String token, List<View> out) {
        for (int i = 0; i < root.getChildCount(); i++) {
            View c = root.getChildAt(i);
            if (c.getClass().getName().contains(token)) {
                out.add(c);
            }
            if (c instanceof ViewGroup) {
                collectByClassName((ViewGroup) c, token, out);
            }
        }
    }

    private static ShowPageBackdropView findBackdrop(ViewGroup contentGroup) {
        View v = contentGroup.findViewWithTag(TAG_BACKDROP);
        return (v instanceof ShowPageBackdropView) ? (ShowPageBackdropView) v : null;
    }

    private static void tryResolvePosterFromViewModel(final Activity activity, final ShowPageBackdropView backdrop) {
        try {
            Object presenter = LiquidGlassNavBarHelper.invokeZeroArg(activity, "zg");
            if (presenter == null) return;
            Object showVm = LiquidGlassNavBarHelper.invokeZeroArg(presenter, "e");
            if (showVm == null) return;
            Object liveData = LiquidGlassNavBarHelper.invokeZeroArg(showVm, "j");
            if (liveData == null) return;
            Object stateObj = LiquidGlassNavBarHelper.invokeZeroArg(liveData, "d");
            if (stateObj == null) return;
            Object loadedState = LiquidGlassNavBarHelper.invokeZeroArg(stateObj, "b");
            if (loadedState == null) return;
            Object container = LiquidGlassNavBarHelper.getFieldValue(loadedState, "a");
            String url = extractPosterUrl(container);
            if (url != null) {
                backdrop.loadPosterUrl(activity, url);
            }
        } catch (Throwable ignored) {}
    }

    private static String extractPosterUrl(Object contentContainer) {
        if (contentContainer == null) return null;
        try {
            Object images = LiquidGlassNavBarHelper.invokeZeroArg(contentContainer, "getImages");
            if (images == null) return null;

            String wide = pickBestImageUrl(LiquidGlassNavBarHelper.invokeZeroArg(images, "getPostersWide"));
            if (wide != null) return wide;
            String thumb = pickBestImageUrl(LiquidGlassNavBarHelper.invokeZeroArg(images, "getThumbnails"));
            if (thumb != null) return thumb;
            return pickBestImageUrl(LiquidGlassNavBarHelper.invokeZeroArg(images, "getPostersTall"));
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String pickBestImageUrl(Object listObj) {
        if (!(listObj instanceof List)) return null;
        List<?> list = (List<?>) listObj;
        String bestUrl = null;
        int bestWidth = -1;
        for (Object item : list) {
            if (item == null) continue;
            // com.ellation.crunchyroll.api.etp.model.Image exposes getUrl()
            Object urlObj = LiquidGlassNavBarHelper.invokeZeroArg(item, "getUrl");
            if (!(urlObj instanceof String) || ((String) urlObj).isEmpty()) {
                urlObj = LiquidGlassNavBarHelper.invokeZeroArg(item, "getSource");
            }
            if (!(urlObj instanceof String) || ((String) urlObj).isEmpty()) continue;

            Object widthObj = LiquidGlassNavBarHelper.invokeZeroArg(item, "getWidth");
            int w = (widthObj instanceof Integer) ? ((Integer) widthObj).intValue() : 0;
            if (bestUrl == null || (w >= bestWidth && w <= 1200) || (bestWidth > 1200 && w < bestWidth)) {
                bestUrl = (String) urlObj;
                bestWidth = w;
            }
        }
        return bestUrl;
    }



    /**
     * Full-screen Ambient Blurred Backdrop behind ShowPageActivity.
     * Renders ONLY a velvety 3-pass blurred color-matched atmosphere so Crunchyroll's single hero
     * poster stands cleanly at the top and fades seamlessly behind glass cards (no duplicate art,
     * no giant printed title banners, no harsh flat black void).
     */
    private static class ShowPageBackdropView extends View {
        private Bitmap blurredPoster;
        private String loadedUrl;

        private float appBarProgress = 0f;
        private int listScrollPx = 0;

        private final Paint blurPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint darkOverlayPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint gradientScrimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF drawRect = new RectF();
        private final RectF fullRect = new RectF();

        ShowPageBackdropView(Context ctx) {
            super(ctx);
        }

        void setAppBarScroll(float progress) {
            this.appBarProgress = progress;
            postInvalidateOnAnimation();
        }

        void setListScrollPx(int scrollPx) {
            this.listScrollPx = scrollPx;
            postInvalidateOnAnimation();
        }

        float getTotalScrollProgress() {
            int h = Math.max(1, getHeight());
            float extraListFactor = Math.min(0.45f, listScrollPx / (float) h);
            return Math.min(1f, Math.max(0f, appBarProgress * 0.90f + extraListFactor));
        }

        void loadPosterUrl(Context ctx, final String url) {
            if (url == null || url.equals(loadedUrl)) return;
            loadedUrl = url;

            synchronized (BLUR_CACHE) {
                Bitmap cached = BLUR_CACHE.get(url);
                if (cached != null && !cached.isRecycled()) {
                    blurredPoster = cached;
                    invalidate();
                    return;
                }
            }

            final Context appCtx = ctx.getApplicationContext();
            IO_EXECUTOR.execute(new Runnable() {
                @Override
                public void run() {
                    Bitmap raw = fetchPosterBitmap(appCtx, url);
                    if (raw == null) return;

                    // Downsample & run 3-pass stack blur for silky ambient bokeh (zero readable text or faces)
                    int blurW = Math.min(136, Math.max(96, raw.getWidth() / 4));
                    int blurH = Math.max(96, Math.round(blurW * ((float) raw.getHeight() / Math.max(1, raw.getWidth()))));
                    Bitmap blurred = Bitmap.createScaledBitmap(raw, blurW, blurH, true);
                    LiquidGlassNavBarHelper.fastStackBlur(blurred, 24);
                    LiquidGlassNavBarHelper.fastStackBlur(blurred, 24);
                    LiquidGlassNavBarHelper.fastStackBlur(blurred, 24);

                    synchronized (BLUR_CACHE) {
                        BLUR_CACHE.put(url, blurred);
                    }
                    final Bitmap fBlurred = blurred;
                    MAIN_HANDLER.post(new Runnable() {
                        @Override
                        public void run() {
                            blurredPoster = fBlurred;
                            invalidate();
                        }
                    });
                }
            });
        }

        private Bitmap fetchPosterBitmap(Context appCtx, String urlStr) {
            try {
                Class<?> glideCls = Class.forName("com.bumptech.glide.Glide");
                Object reqMgr = glideCls.getMethod("with", Context.class).invoke(null, appCtx);
                Object reqBuilder = reqMgr.getClass().getMethod("asBitmap").invoke(reqMgr);
                Object loaded = reqBuilder.getClass().getMethod("load", String.class).invoke(reqBuilder, urlStr);
                Object futureTarget = loaded.getClass().getMethod("submit").invoke(loaded);
                Object res = futureTarget.getClass().getMethod("get").invoke(futureTarget);
                if (res instanceof Bitmap) return (Bitmap) res;
            } catch (Throwable ignored) {}

            HttpURLConnection conn = null;
            InputStream is = null;
            try {
                conn = (HttpURLConnection) new URL(urlStr).openConnection();
                conn.setConnectTimeout(6000);
                conn.setReadTimeout(8000);
                conn.connect();
                is = conn.getInputStream();
                return BitmapFactory.decodeStream(is);
            } catch (Throwable ignored) {
                return null;
            } finally {
                try { if (is != null) is.close(); } catch (Throwable ignored) {}
                if (conn != null) conn.disconnect();
            }
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            fullRect.set(0f, 0f, w, h);
            gradientScrimPaint.setShader(new LinearGradient(
                    0f, 0f, 0f, Math.max(1, h),
                    new int[] { 0x200B0D14, 0x460B0D14, 0x6C0B0D14, 0x8C0B0D14 },
                    new float[] { 0f, 0.30f, 0.62f, 1f },
                    Shader.TileMode.CLAMP
            ));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            canvas.drawColor(0xFF000000 | AMBIENT_BASE_RGB);
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            float extraListFactor = Math.min(0.45f, listScrollPx / (float) Math.max(1, h));
            float totalScroll = Math.min(1f, Math.max(0f, appBarProgress * 0.85f + extraListFactor));

            if (blurredPoster != null && !blurredPoster.isRecycled()) {
                float imgAspect = blurredPoster.getWidth() / (float) Math.max(1, blurredPoster.getHeight());
                float viewAspect = w / (float) h;
                float drawW;
                float drawH;
                if (imgAspect > viewAspect) {
                    drawH = h * 1.16f;
                    drawW = drawH * imgAspect;
                } else {
                    drawW = w * 1.16f;
                    drawH = drawW / Math.max(0.1f, imgAspect);
                    if (drawH < h * 1.16f) {
                        drawH = h * 1.16f;
                        drawW = drawH * imgAspect;
                    }
                }
                float left = (w - drawW) * 0.5f;
                float baseTop = (h - drawH) * 0.30f;
                float parallaxOffset = -totalScroll * LiquidGlassNavBarHelper.dpf(getContext(), 22f);
                float top = Math.min(0f, Math.max(h - drawH, baseTop + parallaxOffset));
                drawRect.set(left, top, left + drawW, top + drawH);

                blurPaint.setAlpha(242);
                canvas.drawBitmap(blurredPoster, null, drawRect, blurPaint);
            }

            int extraDarkAlpha = Math.round((0.08f + totalScroll * 0.28f) * 255f);
            darkOverlayPaint.setColor(Color.argb(extraDarkAlpha, 11, 13, 20));
            canvas.drawRect(fullRect, darkOverlayPaint);
            canvas.drawRect(fullRect, gradientScrimPaint);
        }
    }
}
