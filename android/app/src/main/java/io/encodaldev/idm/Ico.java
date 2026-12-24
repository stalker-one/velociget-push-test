package io.encodaldev.idm;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.widget.TextView;

/** Clean line icons for the player (drawn, not emoji, so they look the same on every phone). */
class Ico extends TextView {
    static final int PLAY = 1, PAUSE = 2, BACK10 = 3, FWD10 = 4, VOL = 5, MUTE = 6, LOCK = 7, UNLOCK = 8, FULL = 9, CC = 10, LIST = 11, PREV = 12, NEXT = 13, PIP = 14, TRACKS = 15,
            DOWNLOAD = 16, FOLDER = 17, GLOBE = 18, YT = 19, COG = 20, BACK = 21, MORE = 22, CHECK = 23, REFRESH = 24, CLOSE = 25, SEARCH = 26, SHARE = 27, TRASH = 28, INFO = 29, SPEED = 30, MOVIE = 31, PICTURE = 32, UPDATE = 40, SORT = 34, GRID = 35, SLIDE = 36, RESTORE = 37, SELECT = 38, HEADSET = 39, CLOUD = 40, MOON = 41, SHUFFLE = 42, LOOP = 43, TIMER = 44, ABREP = 45, EQ = 46, FX = 47, CAMERA = 48, ASPECT = 49, ROTATE = 50, HOME = 51, BIN = 52, DOC = 53, APK = 54, NOTE = 55, DLIST = 56;
    private int kind;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    Ico(Context c, int kind) {
        super(c);
        this.kind = kind;
        p.setColor(0xFFFFFFFF);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
    }

    private float dpx(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    Ico color(int c) {
        p.setColor(c);
        invalidate();
        return this;
    }

    void setKind(int k) {
        if (k != kind) { kind = k; invalidate(); }
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), s = Math.min(Math.min(w, h), dpx(24)) * 0.46f, cx = w / 2, cy = h / 2;
        p.setStrokeWidth(Math.max(2f, s * 0.14f));
        p.setStyle(Paint.Style.STROKE);
        switch (kind) {
            case PLAY: case PREV: case NEXT: {
                p.setStyle(Paint.Style.FILL);
                path.reset();
                if (kind == PLAY) {
                    path.moveTo(cx - s * .5f, cy - s * .7f); path.lineTo(cx + s * .7f, cy); path.lineTo(cx - s * .5f, cy + s * .7f);
                } else if (kind == NEXT) {
                    path.moveTo(cx - s * .6f, cy - s * .6f); path.lineTo(cx + s * .3f, cy); path.lineTo(cx - s * .6f, cy + s * .6f);
                    c.drawRect(cx + s * .4f, cy - s * .6f, cx + s * .62f, cy + s * .6f, p);
                } else {
                    path.moveTo(cx + s * .6f, cy - s * .6f); path.lineTo(cx - s * .3f, cy); path.lineTo(cx + s * .6f, cy + s * .6f);
                    c.drawRect(cx - s * .62f, cy - s * .6f, cx - s * .4f, cy + s * .6f, p);
                }
                path.close();
                c.drawPath(path, p);
                break;
            }
            case PAUSE:
                p.setStyle(Paint.Style.FILL);
                c.drawRoundRect(new RectF(cx - s * .6f, cy - s * .7f, cx - s * .15f, cy + s * .7f), 4, 4, p);
                c.drawRoundRect(new RectF(cx + s * .15f, cy - s * .7f, cx + s * .6f, cy + s * .7f), 4, 4, p);
                break;
            case BACK10: case FWD10: {
                boolean f = kind == FWD10;
                RectF r = new RectF(cx - s * .85f, cy - s * .85f + s * .1f, cx + s * .85f, cy + s * .85f + s * .1f);
                c.drawArc(r, f ? -60 : -120, f ? 300 : -300, false, p);
                path.reset();
                float ax = cx + (f ? 1 : -1) * s * .43f, ay = cy + s * .1f - s * .8f;
                path.moveTo(ax, ay - s * .3f); path.lineTo(ax + (f ? 1 : -1) * s * .35f, ay + s * .05f); path.lineTo(ax - (f ? 1 : -1) * s * .05f, ay + s * .3f);
                p.setStyle(Paint.Style.FILL);
                c.drawPath(path, p);
                p.setStyle(Paint.Style.FILL);
                p.setTextSize(s * .8f);
                p.setTextAlign(Paint.Align.CENTER);
                c.drawText("10", cx, cy + s * .42f, p);
                break;
            }
            case VOL: case MUTE: {
                p.setStyle(Paint.Style.FILL);
                path.reset();
                path.moveTo(cx - s * .9f, cy - s * .3f); path.lineTo(cx - s * .45f, cy - s * .3f); path.lineTo(cx, cy - s * .75f);
                path.lineTo(cx, cy + s * .75f); path.lineTo(cx - s * .45f, cy + s * .3f); path.lineTo(cx - s * .9f, cy + s * .3f);
                path.close();
                c.drawPath(path, p);
                p.setStyle(Paint.Style.STROKE);
                if (kind == VOL) {
                    c.drawArc(new RectF(cx - s * .3f, cy - s * .45f, cx + s * .35f, cy + s * .45f), -50, 100, false, p);
                    c.drawArc(new RectF(cx - s * .3f, cy - s * .85f, cx + s * .75f, cy + s * .85f), -50, 100, false, p);
                } else {
                    c.drawLine(cx + s * .25f, cy - s * .4f, cx + s * .95f, cy + s * .4f, p);
                    c.drawLine(cx + s * .95f, cy - s * .4f, cx + s * .25f, cy + s * .4f, p);
                }
                break;
            }
            case LOCK: case UNLOCK: {
                // padlock: rounded body with a keyhole cut out, and a shackle that is closed (lock) or lifted open (unlock)
                int sc = c.saveLayer(null, null);
                p.setStyle(Paint.Style.FILL);
                c.drawRoundRect(new RectF(cx - s * .72f, cy - s * .08f, cx + s * .72f, cy + s * .9f), s * .2f, s * .2f, p);
                android.graphics.Xfermode old = p.getXfermode();
                p.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR));
                c.drawCircle(cx, cy + s * .3f, s * .13f, p);
                c.drawRect(cx - s * .05f, cy + s * .3f, cx + s * .05f, cy + s * .6f, p);
                p.setXfermode(old);
                c.restoreToCount(sc);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeCap(Paint.Cap.ROUND);
                float r = s * .42f, top = cy - s * .42f;
                path.reset();
                if (kind == LOCK) {
                    path.moveTo(cx - r, cy - s * .1f); path.lineTo(cx - r, top);
                    path.arcTo(new RectF(cx - r, top - r, cx + r, top + r), 180, 180);
                    path.lineTo(cx + r, cy - s * .1f);
                } else {
                    path.moveTo(cx - r, cy - s * .1f); path.lineTo(cx - r, top);
                    path.arcTo(new RectF(cx - r, top - r, cx + r, top + r), 180, 180);
                    path.lineTo(cx + r, top - s * .02f);
                }
                c.drawPath(path, p);
                p.setStrokeCap(Paint.Cap.BUTT);
                break;
            }
            case FULL: {
                float a = s * .85f, l = s * .45f;
                for (int sx = -1; sx <= 1; sx += 2) for (int sy = -1; sy <= 1; sy += 2) {
                    c.drawLine(cx + sx * a, cy + sy * a, cx + sx * (a - l), cy + sy * a, p);
                    c.drawLine(cx + sx * a, cy + sy * a, cx + sx * a, cy + sy * (a - l), p);
                }
                break;
            }
            case CC: {
                c.drawRoundRect(new RectF(cx - s * .95f, cy - s * .7f, cx + s * .95f, cy + s * .7f), s * .25f, s * .25f, p);
                p.setStyle(Paint.Style.FILL);
                p.setTextSize(s * .9f);
                p.setTextAlign(Paint.Align.CENTER);
                p.setFakeBoldText(true);
                c.drawText("CC", cx, cy + s * .3f, p);
                p.setFakeBoldText(false);
                break;
            }
            case LIST:
                for (int i = -1; i <= 1; i++) {
                    c.drawLine(cx - s * .2f, cy + i * s * .55f, cx + s * .9f, cy + i * s * .55f, p);
                    p.setStyle(Paint.Style.FILL);
                    c.drawCircle(cx - s * .75f, cy + i * s * .55f, s * .1f, p);
                    p.setStyle(Paint.Style.STROKE);
                }
                break;
            case PIP:
                c.drawRoundRect(new RectF(cx - s * .95f, cy - s * .7f, cx + s * .95f, cy + s * .7f), s * .2f, s * .2f, p);
                p.setStyle(Paint.Style.FILL);
                c.drawRoundRect(new RectF(cx + s * .1f, cy + s * .05f, cx + s * .8f, cy + s * .55f), s * .1f, s * .1f, p);
                break;
            case TRACKS:
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(cx - s * .4f, cy + s * .45f, s * .3f, p);
                p.setStyle(Paint.Style.STROKE);
                c.drawLine(cx - s * .1f, cy + s * .45f, cx - s * .1f, cy - s * .8f, p);
                c.drawLine(cx - s * .1f, cy - s * .8f, cx + s * .7f, cy - s * .5f, p);
                break;
            case DOWNLOAD:
                c.drawLine(cx, cy - s * .85f, cx, cy + s * .35f, p);
                path.reset();
                path.moveTo(cx - s * .5f, cy - s * .15f); path.lineTo(cx, cy + s * .4f); path.lineTo(cx + s * .5f, cy - s * .15f);
                c.drawPath(path, p);
                path.reset();
                path.moveTo(cx - s * .9f, cy + s * .35f); path.lineTo(cx - s * .9f, cy + s * .85f); path.lineTo(cx + s * .9f, cy + s * .85f); path.lineTo(cx + s * .9f, cy + s * .35f);
                c.drawPath(path, p);
                break;
            case FOLDER:
                path.reset();
                path.moveTo(cx - s * .95f, cy - s * .55f); path.lineTo(cx - s * .35f, cy - s * .55f); path.lineTo(cx - s * .1f, cy - s * .3f);
                path.lineTo(cx + s * .95f, cy - s * .3f); path.lineTo(cx + s * .95f, cy + s * .7f); path.lineTo(cx - s * .95f, cy + s * .7f);
                path.close();
                c.drawPath(path, p);
                break;
            case GLOBE:
                c.drawCircle(cx, cy, s * .9f, p);
                c.drawLine(cx - s * .9f, cy, cx + s * .9f, cy, p);
                c.drawOval(new RectF(cx - s * .4f, cy - s * .9f, cx + s * .4f, cy + s * .9f), p);
                break;
            case YT:
                c.drawRoundRect(new RectF(cx - s * 1.0f, cy - s * .7f, cx + s * 1.0f, cy + s * .7f), s * .35f, s * .35f, p);
                p.setStyle(Paint.Style.FILL);
                path.reset();
                path.moveTo(cx - s * .25f, cy - s * .32f); path.lineTo(cx + s * .38f, cy); path.lineTo(cx - s * .25f, cy + s * .32f);
                path.close();
                c.drawPath(path, p);
                break;
            case COG: {
                c.drawCircle(cx, cy, s * .32f, p);
                for (int i = 0; i < 8; i++) {
                    double a = Math.PI / 4 * i;
                    c.drawLine(cx + (float) Math.cos(a) * s * .62f, cy + (float) Math.sin(a) * s * .62f, cx + (float) Math.cos(a) * s * .95f, cy + (float) Math.sin(a) * s * .95f, p);
                }
                c.drawCircle(cx, cy, s * .66f, p);
                break;
            }
            case BACK:
                path.reset();
                path.moveTo(cx + s * .25f, cy - s * .8f); path.lineTo(cx - s * .5f, cy); path.lineTo(cx + s * .25f, cy + s * .8f);
                c.drawPath(path, p);
                break;
            case MORE:
                p.setStyle(Paint.Style.FILL);
                for (int i = -1; i <= 1; i++) c.drawCircle(cx, cy + i * s * .6f, s * .13f, p);
                break;
            case CHECK:
                path.reset();
                path.moveTo(cx - s * .8f, cy); path.lineTo(cx - s * .2f, cy + s * .6f); path.lineTo(cx + s * .85f, cy - s * .55f);
                c.drawPath(path, p);
                break;
            case REFRESH: {
                // two chasing arcs with solid arrowheads (sync look)
                float r = s * .72f;
                RectF rc = new RectF(cx - r, cy - r, cx + r, cy + r);
                Paint.Style old = p.getStyle();
                for (int k = 0; k < 2; k++) {
                    float st = 25 + k * 180, sw = 125;
                    c.drawArc(rc, st, sw, false, p);
                    double a = Math.toRadians(st + sw);
                    float px = cx + (float) Math.cos(a) * r, py = cy + (float) Math.sin(a) * r;
                    float tx = (float) -Math.sin(a), ty = (float) Math.cos(a);   // clockwise tangent
                    float nx = (float) Math.cos(a), ny = (float) Math.sin(a);    // radial
                    float hl = s * .55f, hw = s * .42f;
                    path.reset();
                    path.moveTo(px + tx * hl, py + ty * hl);
                    path.lineTo(px + nx * hw, py + ny * hw);
                    path.lineTo(px - nx * hw, py - ny * hw);
                    path.close();
                    p.setStyle(Paint.Style.FILL_AND_STROKE);
                    c.drawPath(path, p);
                    p.setStyle(old);
                }
                break;
            }
            case CLOSE:
                c.drawLine(cx - s * .7f, cy - s * .7f, cx + s * .7f, cy + s * .7f, p);
                c.drawLine(cx + s * .7f, cy - s * .7f, cx - s * .7f, cy + s * .7f, p);
                break;
            case SEARCH:
                c.drawCircle(cx - s * .15f, cy - s * .15f, s * .6f, p);
                c.drawLine(cx + s * .3f, cy + s * .3f, cx + s * .85f, cy + s * .85f, p);
                break;
            case SHARE:
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(cx - s * .6f, cy, s * .24f, p);
                c.drawCircle(cx + s * .6f, cy - s * .6f, s * .24f, p);
                c.drawCircle(cx + s * .6f, cy + s * .6f, s * .24f, p);
                p.setStyle(Paint.Style.STROKE);
                c.drawLine(cx - s * .6f, cy, cx + s * .6f, cy - s * .6f, p);
                c.drawLine(cx - s * .6f, cy, cx + s * .6f, cy + s * .6f, p);
                break;
            case TRASH: case BIN: {
                // bin with a lid and a handle, tapered body and two slats; the recycle bin also shows an up arrow
                c.drawLine(cx - s * .9f, cy - s * .55f, cx + s * .9f, cy - s * .55f, p);
                path.reset();
                path.moveTo(cx - s * .3f, cy - s * .55f); path.lineTo(cx - s * .3f, cy - s * .85f); path.lineTo(cx + s * .3f, cy - s * .85f); path.lineTo(cx + s * .3f, cy - s * .55f);
                c.drawPath(path, p);
                path.reset();
                path.moveTo(cx - s * .65f, cy - s * .55f); path.lineTo(cx - s * .55f, cy + s * .8f);
                path.quadTo(cx - s * .53f, cy + s * .95f, cx - s * .38f, cy + s * .95f);
                path.lineTo(cx + s * .38f, cy + s * .95f);
                path.quadTo(cx + s * .53f, cy + s * .95f, cx + s * .55f, cy + s * .8f);
                path.lineTo(cx + s * .65f, cy - s * .55f);
                c.drawPath(path, p);
                if (kind == TRASH) {
                    c.drawLine(cx - s * .2f, cy - s * .2f, cx - s * .2f, cy + s * .6f, p);
                    c.drawLine(cx + s * .2f, cy - s * .2f, cx + s * .2f, cy + s * .6f, p);
                } else {
                    c.drawLine(cx, cy + s * .6f, cx, cy - s * .15f, p);
                    path.reset();
                    path.moveTo(cx - s * .25f, cy + s * .08f); path.lineTo(cx, cy - s * .18f); path.lineTo(cx + s * .25f, cy + s * .08f);
                    c.drawPath(path, p);
                }
                break;
            }
            case DLIST: {
                // "my downloads": a stack of two videos with a play button
                android.graphics.RectF back = new android.graphics.RectF(cx - s * .55f, cy - s * .95f, cx + s * .95f, cy - s * .55f);
                c.drawLine(cx - s * .55f, cy - s * .8f, cx + s * .95f, cy - s * .8f, p);
                c.drawLine(cx - s * .3f, cy - s * .95f, cx + s * .7f, cy - s * .95f, p);
                android.graphics.RectF fr = new android.graphics.RectF(cx - s * .95f, cy - s * .5f, cx + s * .95f, cy + s * .9f);
                c.drawRoundRect(fr, s * .22f, s * .22f, p);
                path.reset();
                path.moveTo(cx - s * .22f, cy - s * .05f); path.lineTo(cx + s * .38f, cy + s * .2f); path.lineTo(cx - s * .22f, cy + s * .45f); path.close();
                c.drawPath(path, p);
                break;
            }
            case HOME:
                path.reset();
                path.moveTo(cx - s * .95f, cy + s * .05f); path.lineTo(cx, cy - s * .8f); path.lineTo(cx + s * .95f, cy + s * .05f);
                c.drawPath(path, p);
                path.reset();
                path.moveTo(cx - s * .65f, cy - s * .15f); path.lineTo(cx - s * .65f, cy + s * .8f); path.lineTo(cx + s * .65f, cy + s * .8f); path.lineTo(cx + s * .65f, cy - s * .15f);
                c.drawPath(path, p);
                break;
            case DOC:
                path.reset();
                path.moveTo(cx - s * .6f, cy - s * .9f); path.lineTo(cx + s * .2f, cy - s * .9f); path.lineTo(cx + s * .65f, cy - s * .45f);
                path.lineTo(cx + s * .65f, cy + s * .9f); path.lineTo(cx - s * .6f, cy + s * .9f); path.close();
                c.drawPath(path, p);
                c.drawLine(cx - s * .3f, cy + s * .05f, cx + s * .35f, cy + s * .05f, p);
                c.drawLine(cx - s * .3f, cy + s * .45f, cx + s * .35f, cy + s * .45f, p);
                break;
            case APK:
                c.drawArc(new RectF(cx - s * .7f, cy - s * .55f, cx + s * .7f, cy + s * .85f), 180, 180, false, p);
                c.drawLine(cx - s * .7f, cy + s * .15f, cx + s * .7f, cy + s * .15f, p);
                c.drawLine(cx - s * .45f, cy - s * .5f, cx - s * .65f, cy - s * .85f, p);
                c.drawLine(cx + s * .45f, cy - s * .5f, cx + s * .65f, cy - s * .85f, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(cx - s * .28f, cy - s * .15f, s * .08f, p);
                c.drawCircle(cx + s * .28f, cy - s * .15f, s * .08f, p);
                break;
            case NOTE:
                c.drawLine(cx + s * .35f, cy - s * .8f, cx + s * .35f, cy + s * .45f, p);
                c.drawLine(cx + s * .35f, cy - s * .8f, cx - s * .5f, cy - s * .55f, p);
                c.drawLine(cx - s * .5f, cy - s * .55f, cx - s * .5f, cy + s * .6f, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(cx - s * .7f, cy + s * .6f, s * .3f, p);
                c.drawCircle(cx + s * .15f, cy + s * .5f, s * .3f, p);
                break;
            case INFO:
                c.drawCircle(cx, cy, s * .9f, p);
                c.drawLine(cx, cy - s * .05f, cx, cy + s * .45f, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(cx, cy - s * .4f, s * .09f, p);
                break;
            case SPEED:
                c.drawArc(new RectF(cx - s * .9f, cy - s * .9f, cx + s * .9f, cy + s * .9f), 150, 240, false, p);
                c.drawLine(cx, cy + s * .1f, cx + s * .5f, cy - s * .45f, p);
                break;
            case MOVIE:
                c.drawRoundRect(new RectF(cx - s * .9f, cy - s * .7f, cx + s * .9f, cy + s * .7f), s * .2f, s * .2f, p);
                p.setStyle(Paint.Style.FILL);
                path.reset();
                path.moveTo(cx - s * .2f, cy - s * .35f); path.lineTo(cx + s * .35f, cy); path.lineTo(cx - s * .2f, cy + s * .35f);
                path.close();
                c.drawPath(path, p);
                break;
            case PICTURE:
                c.drawRoundRect(new RectF(cx - s * .9f, cy - s * .7f, cx + s * .9f, cy + s * .7f), s * .2f, s * .2f, p);
                path.reset();
                path.moveTo(cx - s * .8f, cy + s * .5f); path.lineTo(cx - s * .2f, cy - s * .1f); path.lineTo(cx + s * .2f, cy + s * .3f); path.lineTo(cx + s * .45f, cy + s * .05f); path.lineTo(cx + s * .8f, cy + s * .45f);
                c.drawPath(path, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(cx + s * .45f, cy - s * .3f, s * .12f, p);
                break;
            case SORT:
                c.drawLine(cx - s * .8f, cy - s * .55f, cx + s * .8f, cy - s * .55f, p);
                c.drawLine(cx - s * .8f, cy, cx + s * .5f, cy, p);
                c.drawLine(cx - s * .8f, cy + s * .55f, cx + s * .2f, cy + s * .55f, p);
                break;
            case GRID:
                for (int gx = -1; gx <= 1; gx += 2) for (int gy = -1; gy <= 1; gy += 2)
                    c.drawRoundRect(new RectF(cx + gx * s * .45f - s * .35f, cy + gy * s * .45f - s * .35f, cx + gx * s * .45f + s * .35f, cy + gy * s * .45f + s * .35f), s * .1f, s * .1f, p);
                break;
            case SLIDE:
                c.drawRoundRect(new RectF(cx - s * .9f, cy - s * .7f, cx + s * .9f, cy + s * .7f), s * .2f, s * .2f, p);
                c.drawLine(cx - s * .15f, cy - s * .3f, cx + s * .3f, cy, p);
                c.drawLine(cx + s * .3f, cy, cx - s * .15f, cy + s * .3f, p);
                break;
            case RESTORE: {
                // the usual "restore" picture: a circular arrow going back, with clock hands inside
                float r = s * .82f, ccy = cy + s * .02f;
                c.drawArc(new RectF(cx - r, ccy - r, cx + r, ccy + r), 210, 300, false, p);
                double th = Math.toRadians(210);
                float px = (float) (cx + r * Math.cos(th)), py = (float) (ccy + r * Math.sin(th));
                float dx = (float) Math.sin(th), dy = (float) -Math.cos(th);   // direction of travel, counter-clockwise
                float nx = -dy, ny = dx;
                float tx = px + dx * s * .38f, ty = py + dy * s * .38f;
                path.reset();
                path.moveTo(tx - dx * s * .5f + nx * s * .42f, ty - dy * s * .5f + ny * s * .42f);
                path.lineTo(tx, ty);
                path.lineTo(tx - dx * s * .5f - nx * s * .42f, ty - dy * s * .5f - ny * s * .42f);
                c.drawPath(path, p);
                path.reset();
                path.moveTo(cx, ccy - s * .42f); path.lineTo(cx, ccy); path.lineTo(cx + s * .32f, ccy + s * .22f);
                c.drawPath(path, p);
                break;
            }
            case SELECT:
                c.drawRoundRect(new RectF(cx - s * .8f, cy - s * .8f, cx + s * .8f, cy + s * .8f), s * .25f, s * .25f, p);
                path.reset();
                path.moveTo(cx - s * .4f, cy); path.lineTo(cx - s * .1f, cy + s * .35f); path.lineTo(cx + s * .45f, cy - s * .3f);
                c.drawPath(path, p);
                break;
            case HEADSET:
                c.drawArc(new RectF(cx - s * .8f, cy - s * .9f, cx + s * .8f, cy + s * .7f), 180, 180, false, p);
                c.drawRoundRect(new RectF(cx - s * .95f, cy - s * .1f, cx - s * .5f, cy + s * .75f), s * .2f, s * .2f, p);
                c.drawRoundRect(new RectF(cx + s * .5f, cy - s * .1f, cx + s * .95f, cy + s * .75f), s * .2f, s * .2f, p);
                break;
            case CLOUD:
                path.reset();
                path.moveTo(cx - s * .55f, cy + s * .35f);
                path.cubicTo(cx - s * 1.15f, cy + s * .35f, cx - s * 1.15f, cy - s * .45f, cx - s * .5f, cy - s * .4f);
                path.cubicTo(cx - s * .45f, cy - s * 1.05f, cx + s * .55f, cy - s * 1.05f, cx + s * .65f, cy - s * .3f);
                path.cubicTo(cx + s * 1.25f, cy - s * .3f, cx + s * 1.2f, cy + s * .35f, cx + s * .6f, cy + s * .35f);
                c.drawPath(path, p);
                c.drawLine(cx, cy - s * .15f, cx, cy + s * .8f, p);
                path.reset();
                path.moveTo(cx - s * .35f, cy + s * .5f); path.lineTo(cx, cy + s * .85f); path.lineTo(cx + s * .35f, cy + s * .5f);
                c.drawPath(path, p);
                break;
            case MOON:
                path.reset();
                path.moveTo(cx + s * .35f, cy - s * .85f);
                path.cubicTo(cx - s * .9f, cy - s * .7f, cx - s * .95f, cy + s * .85f, cx + s * .6f, cy + s * .75f);
                path.cubicTo(cx + s * .0f, cy + s * .35f, cx + s * .0f, cy - s * .35f, cx + s * .35f, cy - s * .85f);
                c.drawPath(path, p);
                break;
            case SHUFFLE:
                path.reset();
                path.moveTo(cx - s * .9f, cy - s * .55f); path.lineTo(cx - s * .3f, cy - s * .55f); path.lineTo(cx + s * .4f, cy + s * .55f); path.lineTo(cx + s * .8f, cy + s * .55f);
                c.drawPath(path, p);
                path.reset();
                path.moveTo(cx - s * .9f, cy + s * .55f); path.lineTo(cx - s * .3f, cy + s * .55f); path.lineTo(cx + s * .4f, cy - s * .55f); path.lineTo(cx + s * .8f, cy - s * .55f);
                c.drawPath(path, p);
                break;
            case LOOP:
                c.drawRoundRect(new RectF(cx - s * .85f, cy - s * .5f, cx + s * .85f, cy + s * .5f), s * .4f, s * .4f, p);
                path.reset();
                path.moveTo(cx + s * .45f, cy - s * .85f); path.lineTo(cx + s * .85f, cy - s * .5f); path.lineTo(cx + s * .45f, cy - s * .15f);
                c.drawPath(path, p);
                break;
            case TIMER:
                c.drawCircle(cx, cy + s * .1f, s * .75f, p);
                c.drawLine(cx, cy + s * .1f, cx, cy - s * .35f, p);
                c.drawLine(cx - s * .25f, cy - s * .9f, cx + s * .25f, cy - s * .9f, p);
                break;
            case ABREP:
                c.drawLine(cx - s * .85f, cy - s * .7f, cx - s * .85f, cy + s * .7f, p);
                c.drawLine(cx + s * .85f, cy - s * .7f, cx + s * .85f, cy + s * .7f, p);
                c.drawLine(cx - s * .85f, cy, cx + s * .85f, cy, p);
                path.reset();
                path.moveTo(cx + s * .45f, cy - s * .3f); path.lineTo(cx + s * .85f, cy); path.lineTo(cx + s * .45f, cy + s * .3f);
                c.drawPath(path, p);
                break;
            case EQ:
                for (int i = -1; i <= 1; i++) {
                    c.drawLine(cx + i * s * .6f, cy - s * .85f, cx + i * s * .6f, cy + s * .85f, p);
                }
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(cx - s * .6f, cy - s * .2f, s * .18f, p);
                c.drawCircle(cx, cy + s * .35f, s * .18f, p);
                c.drawCircle(cx + s * .6f, cy - s * .35f, s * .18f, p);
                p.setStyle(Paint.Style.STROKE);
                break;
            case FX:
                for (int i = -2; i <= 2; i++) {
                    float hh = (i == 0 ? .8f : Math.abs(i) == 1 ? .5f : .25f) * s;
                    c.drawLine(cx + i * s * .35f, cy - hh, cx + i * s * .35f, cy + hh, p);
                }
                break;
            case CAMERA:
                c.drawRoundRect(new RectF(cx - s * .9f, cy - s * .5f, cx + s * .9f, cy + s * .7f), s * .2f, s * .2f, p);
                c.drawLine(cx - s * .35f, cy - s * .5f, cx - s * .2f, cy - s * .8f, p);
                c.drawLine(cx - s * .2f, cy - s * .8f, cx + s * .2f, cy - s * .8f, p);
                c.drawLine(cx + s * .2f, cy - s * .8f, cx + s * .35f, cy - s * .5f, p);
                c.drawCircle(cx, cy + s * .1f, s * .35f, p);
                break;
            case ASPECT:
                c.drawRoundRect(new RectF(cx - s * .9f, cy - s * .6f, cx + s * .9f, cy + s * .6f), s * .15f, s * .15f, p);
                c.drawLine(cx - s * .5f, cy, cx + s * .5f, cy, p);
                path.reset();
                path.moveTo(cx - s * .25f, cy - s * .25f); path.lineTo(cx - s * .5f, cy); path.lineTo(cx - s * .25f, cy + s * .25f);
                c.drawPath(path, p);
                path.reset();
                path.moveTo(cx + s * .25f, cy - s * .25f); path.lineTo(cx + s * .5f, cy); path.lineTo(cx + s * .25f, cy + s * .25f);
                c.drawPath(path, p);
                break;
            case ROTATE: {
                // a tilted screen inside two curved arrows chasing each other
                p.setStrokeCap(Paint.Cap.ROUND);
                c.save();
                c.rotate(-18, cx, cy);
                c.drawRoundRect(new RectF(cx - s * .38f, cy - s * .58f, cx + s * .38f, cy + s * .58f), s * .12f, s * .12f, p);
                c.drawLine(cx - s * .1f, cy + s * .4f, cx + s * .1f, cy + s * .4f, p);
                c.restore();
                RectF ring = new RectF(cx - s * .95f, cy - s * .95f, cx + s * .95f, cy + s * .95f);
                c.drawArc(ring, 215, 80, false, p);
                c.drawArc(ring, 35, 80, false, p);
                // arrow heads at the end of each arc
                for (int k = 0; k < 2; k++) {
                    double a = Math.toRadians(k == 0 ? 295 : 115);
                    float ex = cx + (float) Math.cos(a) * s * .95f, ey = cy + (float) Math.sin(a) * s * .95f;
                    double t = a + Math.PI / 2; // direction of travel
                    float tx = (float) Math.cos(t), ty = (float) Math.sin(t), nx = (float) Math.cos(a), ny = (float) Math.sin(a);
                    path.reset();
                    path.moveTo(ex - tx * s * .05f + nx * s * .26f, ey - ty * s * .05f + ny * s * .26f);
                    path.lineTo(ex + tx * s * .28f, ey + ty * s * .28f);
                    path.lineTo(ex - tx * s * .05f - nx * s * .26f, ey - ty * s * .05f - ny * s * .26f);
                    c.drawPath(path, p);
                }
                p.setStrokeCap(Paint.Cap.BUTT);
                break;
            }
            default:
                break;
        }
    }
}
