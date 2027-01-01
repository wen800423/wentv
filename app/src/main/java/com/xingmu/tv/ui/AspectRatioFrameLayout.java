package com.xingmu.tv.ui;

import android.content.Context;
import android.content.res.TypedArray;
import android.util.AttributeSet;
import android.widget.FrameLayout;

import com.xingmu.tv.R;

/**
 * FrameLayout that derives its height from its measured width (width / height = aspectRatio).
 * Used for 2:3 posters so the grid stays proportional at every TV density tier.
 */
public class AspectRatioFrameLayout extends FrameLayout {

    private float aspectRatio = 0f;

    public AspectRatioFrameLayout(Context context) {
        super(context);
    }

    public AspectRatioFrameLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context, attrs);
    }

    public AspectRatioFrameLayout(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context, attrs);
    }

    private void init(Context context, AttributeSet attrs) {
        TypedArray a = context.obtainStyledAttributes(attrs, R.styleable.AspectRatioFrameLayout);
        aspectRatio = a.getFloat(R.styleable.AspectRatioFrameLayout_aspectRatio, 0f);
        a.recycle();
    }

    public void setAspectRatio(float ratio) {
        if (ratio > 0f && aspectRatio != ratio) {
            aspectRatio = ratio;
            requestLayout();
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int widthMode = MeasureSpec.getMode(widthMeasureSpec);
        int heightMode = MeasureSpec.getMode(heightMeasureSpec);
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height = MeasureSpec.getSize(heightMeasureSpec);

        if (aspectRatio > 0f) {
            if (widthMode == MeasureSpec.EXACTLY) {
                height = Math.round(width / aspectRatio);
            } else if (heightMode == MeasureSpec.EXACTLY) {
                width = Math.round(height * aspectRatio);
            } else if (widthMode == MeasureSpec.AT_MOST) {
                height = Math.round(width / aspectRatio);
            } else {
                width = Math.round(height * aspectRatio);
            }
        }
        int wSpec = MeasureSpec.makeMeasureSpec(Math.max(0, width), MeasureSpec.EXACTLY);
        int hSpec = MeasureSpec.makeMeasureSpec(Math.max(0, height), MeasureSpec.EXACTLY);
        super.onMeasure(wSpec, hSpec);
    }
}
