package com.txtopiclo4k.samcam;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

public class GridOverlay extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean show;

    public GridOverlay(Context c) {
        super(c);
        paint.setColor(0x66FFFFFF);
        paint.setStrokeWidth(Math.max(1f, c.getResources().getDisplayMetrics().density * 0.9f));
        paint.setStyle(Paint.Style.STROKE);
    }

    public void setShow(boolean b) {
        show = b;
        setVisibility(b ? VISIBLE : GONE);
        invalidate();
    }

    public boolean isShow() {
        return show;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!show) return;
        float w = getWidth();
        float h = getHeight();
        for (int i = 1; i <= 2; i++) {
            float x = w * i / 3f;
            float y = h * i / 3f;
            canvas.drawLine(x, 0, x, h, paint);
            canvas.drawLine(0, y, w, y, paint);
        }
    }
}
