package com.radio.geminifm;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import androidx.core.content.ContextCompat;

import java.util.Random;

/** Bar bunyi yang bergerak perlahan dan tenang semasa radio dimainkan. */
public class WaveformView extends View {

    private static final int BARS = 28;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random random = new Random();
    private final float[] current = new float[BARS];
    private final float[] target = new float[BARS];
    private boolean animating = false;
    private int tick = 0;
    private float density;

    private final Runnable frame = new Runnable() {
        @Override
        public void run() {
            if (!animating) return;
            tick++;
            if (tick % 5 == 1) {
                for (int i = 0; i < BARS; i++) target[i] = 0.15f + random.nextFloat() * 0.85f;
            }
            step();
            invalidate();
            postDelayed(this, 50);
        }
    };

    public WaveformView(Context context) {
        super(context);
        init();
    }

    public WaveformView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        density = getResources().getDisplayMetrics().density;
        paint.setColor(ContextCompat.getColor(getContext(), R.color.accent));
        paint.setStrokeWidth(4f * density);
        paint.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < BARS; i++) {
            current[i] = 0.1f;
            target[i] = 0.1f;
        }
    }

    private void step() {
        for (int i = 0; i < BARS; i++) {
            current[i] += (target[i] - current[i]) * 0.3f;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float slot = Math.min(10f * density, w / BARS);
        float startX = (w - slot * (BARS - 1)) / 2f;
        float cy = h / 2f;
        float minH = 4f * density;

        paint.setAlpha(animating ? 230 : 70);
        for (int i = 0; i < BARS; i++) {
            float bar = Math.max(minH, current[i] * h);
            float x = startX + i * slot;
            canvas.drawLine(x, cy - bar / 2f, x, cy + bar / 2f, paint);
        }
    }

    public void startAnimation() {
        if (animating) return;
        animating = true;
        removeCallbacks(frame);
        post(frame);
    }

    public void stopAnimation() {
        animating = false;
        removeCallbacks(frame);
        for (int i = 0; i < BARS; i++) target[i] = 0.1f;
        for (int i = 0; i < BARS; i++) current[i] = 0.1f;
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(frame);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (animating) {
            removeCallbacks(frame);
            post(frame);
        }
    }
}
