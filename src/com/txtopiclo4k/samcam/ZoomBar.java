package com.txtopiclo4k.samcam;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import java.util.Locale;

public class ZoomBar extends View {
    public interface Listener {
        void onZoom(float zoom, boolean fromUser);
    }

    public static final float MAX_ZOOM = 50f;
    private static final float MIN_ZOOM = 1f;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF trackRect = new RectF();
    private final RectF pillRect = new RectF();
    private final float density;

    private float zoom = 1f;
    private Listener listener;
    private boolean dragging;

    public ZoomBar(Context c) {
        this(c, null);
    }

    public ZoomBar(Context c, AttributeSet a) {
        super(c, a);
        density = c.getResources().getDisplayMetrics().density;
        textPaint.setColor(Color.WHITE);
        textPaint.setTextSize(12f * c.getResources().getDisplayMetrics().scaledDensity);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setFakeBoldText(true);
        setClickable(true);
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public float getZoom() {
        return zoom;
    }

    public void setZoom(float z) {
        zoom = clamp(z);
        invalidate();
    }

    public static float clamp(float z) {
        if (z < MIN_ZOOM) return MIN_ZOOM;
        if (z > MAX_ZOOM) return MAX_ZOOM;
        return z;
    }

    private float progressToZoom(float t) {
        t = Math.max(0f, Math.min(1f, t));
        return (float) Math.pow(MAX_ZOOM, t);
    }

    private float zoomToProgress(float z) {
        return (float) (Math.log(clamp(z)) / Math.log(MAX_ZOOM));
    }

    private float pad() {
        return 22f * density;
    }

    private float trackY() {
        return getHeight() - 15f * density;
    }

    private float thumbX() {
        float p = zoomToProgress(zoom);
        return pad() + p * (getWidth() - 2f * pad());
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        int h = (int) (58f * density);
        int hm = MeasureSpec.getMode(hSpec);
        if (hm == MeasureSpec.EXACTLY) h = MeasureSpec.getSize(hSpec);
        setMeasuredDimension(w, h);
    }

    public static String formatZoom(float z) {
        if (Math.abs(z - Math.round(z)) < 0.04f) return Math.round(z) + "x";
        if (z < 10f) return String.format(Locale.US, "%.1fx", z);
        return Math.round(z) + "x";
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float left = pad();
        float right = getWidth() - pad();
        if (right <= left) return;
        float ty = trackY();
        float th = 4f * density;
        trackRect.set(left, ty - th / 2f, right, ty + th / 2f);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x55FFFFFF);
        canvas.drawRoundRect(trackRect, th, th, paint);

        float tx = thumbX();
        trackRect.set(left, ty - th / 2f, tx, ty + th / 2f);
        paint.setColor(0xFF4C9AFF);
        canvas.drawRoundRect(trackRect, th, th, paint);

        float tr = dragging ? 11f * density : 9.5f * density;
        paint.setColor(0x33000000);
        canvas.drawCircle(tx, ty + 1.5f * density, tr + 1.5f * density, paint);
        paint.setColor(Color.WHITE);
        canvas.drawCircle(tx, ty, tr, paint);

        String label = formatZoom(zoom);
        float textW = textPaint.measureText(label);
        float pillW = textW + 18f * density;
        float pillH = 22f * density;
        float pillCy = Math.max(pillH / 2f + 1f * density, ty - 30f * density);
        float px = Math.max(pillW / 2f + 2f * density, Math.min(getWidth() - pillW / 2f - 2f * density, tx));
        pillRect.set(px - pillW / 2f, pillCy - pillH / 2f, px + pillW / 2f, pillCy + pillH / 2f);
        paint.setColor(0xCC0D0F12);
        canvas.drawRoundRect(pillRect, pillH / 2f, pillH / 2f, paint);
        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float baseline = pillCy - (fm.ascent + fm.descent) / 2f;
        canvas.drawText(label, px, baseline, textPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!isEnabled()) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                dragging = true;
                updateFromTouch(e.getX());
                return true;
            case MotionEvent.ACTION_MOVE:
                if (dragging) updateFromTouch(e.getX());
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (dragging) {
                    updateFromTouch(e.getX());
                    dragging = false;
                    invalidate();
                    performClick();
                }
                return true;
        }
        return super.onTouchEvent(e);
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }

    private void updateFromTouch(float x) {
        float left = pad();
        float right = getWidth() - pad();
        if (right <= left) return;
        float t = (x - left) / (right - left);
        float z = progressToZoom(t);
        zoom = z;
        invalidate();
        if (listener != null) listener.onZoom(zoom, true);
    }
}
