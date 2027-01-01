package com.xingmu.tv.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.util.LruCache;
import android.view.View;
import android.view.ViewTreeObserver;

import com.xingmu.tv.R;

/**
 * Draws a soft warm "bloom" halo around whichever view currently holds D-pad focus.
 *
 * <p>The halo is rendered once per size into a small cached bitmap (software shadow blur),
 * then composited with hardware-accelerated canvas, so it stays flat on old boxes and costs
 * nothing while focus does not move. The view is not focusable and never consumes touches.</p>
 */
public class GlowOverlay extends View implements ViewTreeObserver.OnGlobalFocusChangeListener,
        ViewTreeObserver.OnPreDrawListener, ViewTreeObserver.OnScrollChangedListener {

    public static final String TAG = "xingmu_glow_overlay";

    private final int halo;
    private final int blur;
    private final float cardRadius;
    private final int glowColor;
    private final Paint bitmapPaint = new Paint();
    private final RectF tmp = new RectF();
    private final int[] targetLoc = new int[2];
    private final int[] selfLoc = new int[2];
    private final LruCache<String, Bitmap> cache;

    private View target;
    private int lastLeft = Integer.MIN_VALUE;
    private int lastTop = Integer.MIN_VALUE;
    private int lastW = -1;
    private int lastH = -1;

    public GlowOverlay(Context context) {
        super(context);
        halo = context.getResources().getDimensionPixelSize(R.dimen.glow_halo);
        blur = Math.max(2, Math.round(halo * 0.5f));
        cardRadius = context.getResources().getDimension(R.dimen.card_radius);
        glowColor = context.getResources().getColor(R.color.glow);
        final int maxBytes = 6 * 1024 * 1024;
        cache = new LruCache<String, Bitmap>(maxBytes) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return value.getByteCount();
            }
        };
        setWillNotDraw(false);
        setFocusable(false);
        setFocusableInTouchMode(false);
        setClickable(false);
        setLongClickable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setTag(TAG);
    }

    public void bind(ViewTreeObserver observer) {
        observer.addOnGlobalFocusChangeListener(this);
        observer.addOnPreDrawListener(this);
        observer.addOnScrollChangedListener(this);
    }

    @Override
    public void onGlobalFocusChanged(View oldFocus, View newFocus) {
        setTarget(newFocus);
    }

    public void setTarget(View view) {
        if (view == this) view = null;
        // Text inputs draw their own focus state; a halo ring around them reads as a misaligned frame.
        if (view instanceof android.widget.EditText) view = null;
        if (view != null && (!view.isShown() || view.getWidth() <= 0 || view.getHeight() <= 0)) {
            view = null;
        }
        if (target == view) {
            invalidate();
            return;
        }
        target = view;
        invalidate();
    }

    @Override
    public void onScrollChanged() {
        invalidate();
    }

    @Override
    public boolean onPreDraw() {
        if (target == null) return true;
        if (!target.isShown() || target.getWidth() <= 0 || target.getHeight() <= 0) {
            // keep quiet; target may be temporarily hidden by an animation
            return true;
        }
        if (computeRect()) {
            invalidate();
        }
        return true;
    }

    /** Returns true when the focused view moved or resized since the last draw. */
    private boolean computeRect() {
        if (target == null) return false;
        target.getLocationInWindow(targetLoc);
        getLocationInWindow(selfLoc);
        int left = targetLoc[0] - selfLoc[0];
        int top = targetLoc[1] - selfLoc[1];
        int w = target.getWidth();
        int h = target.getHeight();
        boolean changed = left != lastLeft || top != lastTop || w != lastW || h != lastH;
        lastLeft = left;
        lastTop = top;
        lastW = w;
        lastH = h;
        return changed;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (target == null) return;
        computeRect();
        if (lastW <= 0 || lastH <= 0) return;
        float radius = Math.min(lastH / 2f, Math.min(cardRadius, lastW / 2f));
        Bitmap glow = glowFor(lastW, lastH, radius);
        if (glow != null) {
            canvas.drawBitmap(glow, lastLeft - halo, lastTop - halo, bitmapPaint);
        }
    }

    private Bitmap glowFor(int w, int h, float radius) {
        int quantW = Math.max(8, w);
        int quantH = Math.max(8, h);
        int quantR = Math.round(radius);
        String key = quantW + "x" + quantH + ":" + quantR;
        Bitmap cached = cache.get(key);
        if (cached != null && !cached.isRecycled()) return cached;

        int bw = quantW + halo * 2;
        int bh = quantH + halo * 2;
        Bitmap bmp;
        try {
            bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        } catch (OutOfMemoryError e) {
            return null;
        }
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(glowColor);
        p.setShadowLayer(blur, 0, 0, glowColor);

        float inset = halo * 0.25f;
        float rr = Math.max(0f, quantR - inset);
        tmp.set(halo + inset, halo + inset, halo + quantW - inset, halo + quantH - inset);
        c.drawRoundRect(tmp, rr, rr, p);

        // Punch out the interior so only the outer halo remains.
        Paint clear = new Paint(Paint.ANTI_ALIAS_FLAG);
        clear.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
        float cut = 2f;
        tmp.set(halo + inset + cut, halo + inset + cut,
                halo + quantW - inset - cut, halo + quantH - inset - cut);
        float innerR = Math.max(0f, quantR - inset - cut);
        c.drawRoundRect(tmp, innerR, innerR, clear);

        cache.put(key, bmp);
        return bmp;
    }
}
