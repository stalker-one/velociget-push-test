package io.encodaldev.idm;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Music screen: cover art (or a big music note) in a circle with dancing bars and sound waves around it. */
public class AudioViz extends View {
    private static final int BARS = 84;
    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] lvl = new float[BARS];
    private final float[] ph = new float[BARS], fr = new float[BARS];
    private Bitmap art;
    private boolean playing = true;
    private long t0 = System.nanoTime();
    private float energy = 0f;
    private final Path note = new Path();

    public AudioViz(Context c) {
        super(c);
        bar.setStrokeCap(Paint.Cap.ROUND);
        ring.setStyle(Paint.Style.STROKE);
        java.util.Random r = new java.util.Random(7);
        for (int i = 0; i < BARS; i++) { ph[i] = r.nextFloat() * 6.28f; fr[i] = 1.6f + r.nextFloat() * 3.2f; }
    }

    public void setArt(Bitmap b) { art = b; invalidate(); }
    public void setPlaying(boolean p) { playing = p; }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        float cx = w / 2f, cy = h * 0.46f, m = Math.min(w, h);
        float t = (System.nanoTime() - t0) / 1e9f;
        // background
        fill.setShader(new RadialGradient(cx, cy, m * 0.9f, new int[]{0xFF2E2A7A, 0xFF12103A, 0xFF05051A}, null, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, fill);
        fill.setShader(null);
        // energy: a soft beat (~2 Hz) with slow drift; calm when paused
        float target = playing ? 0.55f + 0.45f * (float) Math.pow(Math.max(0, Math.sin(t * 6.28f * 1.9f)), 3) : 0.05f;
        energy += (target - energy) * 0.18f;
        float r0 = m * 0.2f;
        // sound waves rippling outwards
        for (int k = 0; k < 3; k++) {
            float f = ((t * 0.35f + k / 3f) % 1f);
            ring.setStrokeWidth(m * 0.006f);
            ring.setColor(Color.argb((int) (90 * (1 - f) * (playing ? 1 : 0.3f)), 34, 211, 238));
            c.drawCircle(cx, cy, r0 * 1.25f + f * m * 0.3f, ring);
        }
        // bars
        float inner = r0 * 1.12f;
        bar.setStrokeWidth(Math.max(3f, (float) (2 * Math.PI * inner / BARS) * 0.5f));
        for (int i = 0; i < BARS; i++) {
            float a = (float) (i * 2 * Math.PI / BARS - Math.PI / 2);
            float want = playing ? (0.5f + 0.5f * (float) Math.sin(t * fr[i] + ph[i])) * (0.35f + 0.65f * energy) : 0.04f;
            lvl[i] += (want - lvl[i]) * 0.35f;
            float len = m * 0.018f + lvl[i] * m * 0.15f;
            float u = i / (float) BARS;
            float mir = Math.abs(u * 2 - 1);                       // blue at the sides, cyan on top/bottom
            bar.setColor(Color.HSVToColor(new float[]{250 - 60 * (1 - mir), 0.65f, 1f}));
            float ca = (float) Math.cos(a), sa = (float) Math.sin(a);
            c.drawLine(cx + ca * inner, cy + sa * inner, cx + ca * (inner + len), cy + sa * (inner + len), bar);
        }
        // cover disc
        float r = r0 * (1f + 0.025f * energy);
        fill.setColor(0xFF1E1B4B);
        c.drawCircle(cx, cy, r + m * 0.008f, fill);
        if (art != null) {
            Path clip = new Path();
            clip.addCircle(cx, cy, r, Path.Direction.CW);
            c.save();
            c.clipPath(clip);
            float s = Math.max(2 * r / art.getWidth(), 2 * r / art.getHeight());
            c.translate(cx - art.getWidth() * s / 2, cy - art.getHeight() * s / 2);
            c.scale(s, s);
            c.drawBitmap(art, 0, 0, null);
            c.restore();
        } else {
            fill.setShader(new LinearGradient(cx - r, cy - r, cx + r, cy + r, 0xFF4F46E5, 0xFF22D3EE, Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, r, fill);
            fill.setShader(null);
            // big music note
            float u = r * 0.5f;
            fill.setColor(Color.WHITE);
            c.drawOval(new RectF(cx - u * 1.0f, cy + u * 0.35f, cx - u * 0.1f + u * 0.2f, cy + u * 1.0f), fill);
            c.drawOval(new RectF(cx + u * 0.35f, cy + u * 0.1f, cx + u * 1.25f, cy + u * 0.75f), fill);
            Paint st = new Paint(Paint.ANTI_ALIAS_FLAG);
            st.setColor(Color.WHITE); st.setStyle(Paint.Style.STROKE); st.setStrokeWidth(u * 0.16f); st.setStrokeCap(Paint.Cap.ROUND);
            c.drawLine(cx - u * 0.1f, cy + u * 0.65f, cx - u * 0.1f, cy - u * 0.95f, st);
            c.drawLine(cx + u * 1.15f, cy + u * 0.42f, cx + u * 1.15f, cy - u * 1.1f, st);
            note.reset();
            note.moveTo(cx - u * 0.1f, cy - u * 0.95f); note.lineTo(cx + u * 1.15f, cy - u * 1.1f);
            c.drawPath(note, st);
        }
        // bottom wave line
        Path wv = new Path();
        float by = h * 0.86f, amp = m * 0.03f * (0.3f + energy);
        wv.moveTo(0, by);
        for (int x = 0; x <= w; x += 8) wv.lineTo(x, by + (float) Math.sin(x * 0.02f + t * 3f) * amp + (float) Math.sin(x * 0.045f - t * 2f) * amp * 0.5f);
        ring.setStrokeWidth(m * 0.008f);
        ring.setColor(0x6622D3EE);
        c.drawPath(wv, ring);
        if (isShown()) postInvalidateOnAnimation();
    }
}
