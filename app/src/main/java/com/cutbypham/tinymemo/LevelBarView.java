package com.cutbypham.tinymemo;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

public class LevelBarView extends View {

    private static final int BAR_COUNT = 24;
    private final float[] levels = new float[BAR_COUNT];
    private final RectF rect = new RectF();
    private final Paint activePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint idlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public LevelBarView(Context context) {
        this(context, null);
    }

    public LevelBarView(Context context, AttributeSet attrs) {
        super(context, attrs);
        activePaint.setColor(0xFFE5484D);
        idlePaint.setColor(0xFF262626);
        reset();
    }

    public void pushLevel(float amplitude) {
        for (int i = 0; i < BAR_COUNT - 1; i++) {
            levels[i] = levels[i + 1];
        }
        float clamped = Math.max(0f, Math.min(1f, amplitude));
        float boosted = (float) Math.pow(clamped, 0.55);
        levels[BAR_COUNT - 1] = Math.max(0.08f, Math.min(1f, boosted));
        invalidate();
    }

    public void reset() {
        for (int i = 0; i < BAR_COUNT; i++) {
            levels[i] = 0.08f;
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) {
            return;
        }
        float density = getResources().getDisplayMetrics().density;
        float gap = 4f * density;
        float barWidth = (w - gap * (BAR_COUNT - 1)) / BAR_COUNT;
        float radius = barWidth / 2f;
        float minBarH = 3f * density;

        for (int i = 0; i < BAR_COUNT; i++) {
            float level = levels[i];
            float barH = Math.max(minBarH, h * level);
            float left = i * (barWidth + gap);
            float top = (h - barH) / 2f;
            rect.set(left, top, left + barWidth, top + barH);
            canvas.drawRoundRect(rect, radius, radius, level > 0.12f ? activePaint : idlePaint);
        }
    }
}
