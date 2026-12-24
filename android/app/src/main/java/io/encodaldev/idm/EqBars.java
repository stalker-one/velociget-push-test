package io.encodaldev.idm;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** Little animated equaliser bars that sit in front of the title while something plays. */
public class EqBars extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean on = true;
    private final long t0 = System.nanoTime();

    public EqBars(Context c) { super(c); p.setColor(0xFFFFFFFF); }

    public void setPlaying(boolean b) { on = b; }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), bw = w / 7f, t = (System.nanoTime() - t0) / 1e9f;
        float[] f = {2.1f, 3.3f, 2.7f, 3.9f};
        float[] ph = {0f, 1.3f, 2.4f, 0.7f};
        for (int i = 0; i < 4; i++) {
            float lvl = on ? 0.25f + 0.75f * (0.5f + 0.5f * (float) Math.sin(t * f[i] * 2f + ph[i])) : 0.2f;
            float bh = h * lvl;
            float x = bw * (0.5f + i * 1.75f);
            c.drawRoundRect(new RectF(x, (h - bh) / 2f, x + bw, (h + bh) / 2f), bw / 2f, bw / 2f, p);
        }
        if (isShown() && on) postInvalidateOnAnimation();
    }
}
