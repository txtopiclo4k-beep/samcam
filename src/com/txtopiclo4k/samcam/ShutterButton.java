package com.txtopiclo4k.samcam;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

public class ShutterButton extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private boolean pressed;
    private OnClickListener clickListener;

    public ShutterButton(Context c) {
        this(c, null);
    }

    public ShutterButton(Context c, AttributeSet a) {
        super(c, a);
        density = c.getResources().getDisplayMetrics().density;
        setClickable(true);
    }

    @Override
    public void setOnClickListener(OnClickListener l) {
        clickListener = l;
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int size = (int) (84f * density);
        int w = Math.min(MeasureSpec.getSize(wSpec), size);
        if (MeasureSpec.getMode(wSpec) == MeasureSpec.UNSPECIFIED) w = size;
        setMeasuredDimension(w, size);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        float outer = Math.min(cx, cy) - 4f * density;
        float ring = pressed ? 0.9f : 1f;

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x55101010);
        canvas.drawCircle(cx, cy, outer, paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(4f * density);
        paint.setColor(0xF2FFFFFF);
        canvas.drawCircle(cx, cy, outer - 2f * density, paint);

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x44101010);
        canvas.drawCircle(cx, cy, outer * 0.78f * ring + 2f * density, paint);
        paint.setColor(Color.WHITE);
        canvas.drawCircle(cx, cy, outer * 0.78f * ring, paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1f * density);
        paint.setColor(0x33000000);
        canvas.drawCircle(cx, cy, outer * 0.78f * ring, paint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!isEnabled()) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                pressed = true;
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                boolean in = e.getX() >= 0 && e.getY() >= 0 && e.getX() <= getWidth() && e.getY() <= getHeight();
                if (in != pressed) {
                    pressed = in;
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
                boolean was = pressed;
                pressed = false;
                invalidate();
                if (was) {
                    performClick();
                    if (clickListener != null) clickListener.onClick(this);
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                pressed = false;
                invalidate();
                return true;
        }
        return super.onTouchEvent(e);
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }
}
