package com.xingmu.tv.ui;

import android.content.Context;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.ImageView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.MultiTransformation;
import com.bumptech.glide.load.resource.bitmap.CenterCrop;
import com.bumptech.glide.load.resource.bitmap.RoundedCorners;
import com.bumptech.glide.request.RequestOptions;
import com.xingmu.tv.R;

import java.util.Locale;

public final class Ui {

    private Ui() {
    }

    public static int dp(Context ctx, float value) {
        return Math.round(value * ctx.getResources().getDisplayMetrics().density);
    }

    /** D-pad focus treatment: 150 ms scale, cancelled on blur and when recycled. */
    public static void focusScale(final View view, final float focusedScale) {
        view.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                v.animate().cancel();
                v.animate()
                        .scaleX(hasFocus ? focusedScale : 1f)
                        .scaleY(hasFocus ? focusedScale : 1f)
                        .setDuration(140)
                        .setInterpolator(new DecelerateInterpolator())
                        .start();
            }
        });
    }

    /** Subtle page switch transition: fade in while sliding a few dp from the right. */
    public static void pageEnter(View view) {
        if (view == null) return;
        view.animate().cancel();
        view.setAlpha(0f);
        view.setTranslationX(dp(view.getContext(), 22));
        view.animate()
                .alpha(1f)
                .translationX(0f)
                .setDuration(200)
                .setInterpolator(new DecelerateInterpolator())
                .start();
    }

    public static void fadeIn(View view, long duration) {
        if (view == null) return;
        view.animate().cancel();
        view.setAlpha(0f);
        view.animate()
                .alpha(1f)
                .setDuration(duration)
                .setInterpolator(new DecelerateInterpolator())
                .start();
    }

    /** Fade in with a small upward rise, used for content sections appearing after loading. */
    public static void riseIn(View view, float offsetDp, long duration) {
        if (view == null) return;
        view.animate().cancel();
        view.setAlpha(0f);
        view.setTranslationY(dp(view.getContext(), offsetDp));
        view.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(duration)
                .setInterpolator(new DecelerateInterpolator())
                .start();
    }

    public static void loadPoster(ImageView view, String url, int radiusPx) {
        Context ctx = view.getContext().getApplicationContext();
        if (url == null || url.trim().isEmpty()) {
            Glide.with(ctx).clear(view);
            view.setImageResource(R.drawable.bg_poster_placeholder);
            return;
        }
        RequestOptions options = new RequestOptions()
                .placeholder(R.drawable.bg_poster_placeholder)
                .error(R.drawable.bg_poster_placeholder)
                .dontAnimate();
        if (radiusPx > 0) {
            options = options.transform(new MultiTransformation<>(
                    new CenterCrop(), new RoundedCorners(radiusPx)));
        } else {
            options = options.centerCrop();
        }
        Glide.with(ctx)
                .load(url)
                .apply(options)
                .into(view);
    }

    /**
     * Ambient full-bleed backdrop: decodes the poster at a tiny size and lets the ImageView
     * upscale it, producing a soft blurred wash of the poster's colours without extra libraries.
     */
    public static void loadAmbientBackdrop(ImageView view, String url) {
        Context ctx = view.getContext().getApplicationContext();
        if (url == null || url.trim().isEmpty()) {
            Glide.with(ctx).clear(view);
            view.setImageDrawable(null);
            return;
        }
        Glide.with(ctx)
                .load(url)
                .apply(new RequestOptions().centerCrop().dontAnimate()
                        .override(24, 36)
                        .placeholder(R.color.bg_secondary).error(R.color.bg_secondary))
                .into(view);
    }

    public static void loadBackdrop(ImageView view, String url) {
        Context ctx = view.getContext().getApplicationContext();
        if (url == null || url.trim().isEmpty()) {
            Glide.with(ctx).clear(view);
            view.setImageDrawable(null);
            return;
        }
        Glide.with(ctx)
                .load(url)
                .apply(new RequestOptions().centerCrop().dontAnimate()
                        .placeholder(R.color.bg_secondary).error(R.color.bg_secondary))
                .into(view);
    }

    public static String formatTime(long ms) {
        if (ms < 0) ms = 0;
        long totalSec = ms / 1000L;
        long h = totalSec / 3600L;
        long m = (totalSec % 3600L) / 60L;
        long s = totalSec % 60L;
        if (h > 0) return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
        return String.format(Locale.US, "%02d:%02d", m, s);
    }

    public static String joinNonEmpty(String sep, String... parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p == null) continue;
            String t = p.trim();
            if (t.isEmpty()) continue;
            if (sb.length() > 0) sb.append(sep);
            sb.append(t);
        }
        return sb.toString();
    }

    public static String videoMeta(String year, String area, String typeName, String remarks) {
        return joinNonEmpty(" · ", year, area, typeName, remarks);
    }

    public static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
