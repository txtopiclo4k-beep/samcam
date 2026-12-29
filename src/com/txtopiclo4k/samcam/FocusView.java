package com.txtopiclo4k.samcam;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;

public class FocusView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;
    private float cx = -1;
    private float cy = -1;
    private float radius;
    private int color = Color.WHITE;
    private float alpha = 0f;
    private boolean visible = false;
    private ValueAnimator anim;
    private final Runnable fade = new Runnable() {
        @Override
        public void run() {
            animateAlpha(1f, 0f, 300);
        }
    };

    public FocusView(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2.6f * d);
        paint.setStrokeCap(Paint.Cap.ROUND);
        setVisibility(GONE);
    }

    public void focus(float x, float y) {
        removeCallbacks(fade);
        if (anim != null) anim.cancel();
        cx = x;
        cy = y;
        color = Color.WHITE;
        alpha = 1f;
        visible = true;
        setVisibility(VISIBLE);
        final float from = 68f * d;
        final float to = 30f * d;
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(240);
        anim.setInterpolator(new DecelerateInterpolator());
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                float t = (Float) a.getAnimatedValue();
                radius = from + (to - from) * t;
                invalidate();
            }
        });
        anim.start();
    }

    public void result(boolean success) {
        removeCallbacks(fade);
        if (!visible) return;
        color = success ? 0xFF4BE07C : 0xFFFF5A4F;
        final float r0 = Math.max(radius, 22f * d);
        if (anim != null) anim.cancel();
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(180);
        anim.setInterpolator(new OvershootInterpolator());
        final float base = r0;
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                float t = (Float) a.getAnimatedValue();
                radius = base * (0.86f + 0.14f * t);
                invalidate();
            }
        });
        anim.start();
        postDelayed(fade, 650);
    }

    private void animateAlpha(float from, float to, int dur) {
        if (anim != null) anim.cancel();
        anim = ValueAnimator.ofFloat(from, to);
        anim.setDuration(dur);
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                alpha = (Float) a.getAnimatedValue();
                invalidate();
            }
        });
        anim.addListener(new android.animation.AnimatorListenerAdapter() {
            private boolean cancelled = false;

            @Override
            public void onAnimationCancel(android.animation.Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                if (!cancelled && alpha <= 0.01f) {
                    visible = false;
                    setVisibility(GONE);
                }
            }
        });
        anim.start();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!visible) return;
        paint.setColor(color);
        paint.setAlpha((int) (alpha * 255));
        canvas.drawCircle(cx, cy, radius, paint);
        paint.setStyle(Paint.Style.FILL);
        canvas.drawCircle(cx, cy, 2.4f * d, paint);
        paint.setStyle(Paint.Style.STROKE);
    }
}
