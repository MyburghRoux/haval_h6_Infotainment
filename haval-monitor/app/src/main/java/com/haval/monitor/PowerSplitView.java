package com.haval.monitor;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;

/**
 * A top-down car that visualises the live front/rear torque split. Each axle
 * glows with its share of total torque; the centre shows the split. At a
 * standstill both axles read 0 — it shows an idle state rather than looking
 * broken.
 */
public class PowerSplitView extends View {

    private int frontNm = 0, rearNm = 0;
    private int tick = 0;   // increments each update -> blinking LIVE dot
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;

    public PowerSplitView(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
    }

    public void setTorque(int front, int rear) {
        this.frontNm = front; this.rearNm = rear;
        this.tick++;
        invalidate();
    }

    @Override protected void onDraw(Canvas cv) {
        float W = getWidth(), H = getHeight();
        int total = Math.max(0, frontNm) + Math.max(0, rearNm);
        boolean idle = total <= 0;
        float fFrac = idle ? 0.5f : frontNm / (float) total;
        float rFrac = idle ? 0.5f : rearNm / (float) total;

        // car body centred
        float bodyW = Math.min(W * 0.26f, 150 * d);
        float bodyH = H * 0.78f;
        float cx = W / 2f, cy = H / 2f;
        RectF body = new RectF(cx - bodyW / 2, cy - bodyH / 2, cx + bodyW / 2, cy + bodyH / 2);

        // body fill
        p.setStyle(Paint.Style.FILL);
        p.setShader(new LinearGradient(0, body.top, 0, body.bottom,
                0xFF201015, 0xFF160A0F, Shader.TileMode.CLAMP));
        cv.drawRoundRect(body, 26 * d, 26 * d, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.5f * d); p.setColor(0xFF3A1C24);
        cv.drawRoundRect(body, 26 * d, 26 * d, p);

        // windscreen hint
        p.setStyle(Paint.Style.FILL); p.setColor(0x22FF7D94);
        RectF glass = new RectF(body.left + 10 * d, cy - bodyH * 0.22f,
                body.right - 10 * d, cy - bodyH * 0.04f);
        cv.drawRoundRect(glass, 8 * d, 8 * d, p);

        // axles: front near top, rear near bottom
        float axleY_f = body.top + bodyH * 0.17f;
        float axleY_r = body.bottom - bodyH * 0.17f;
        float wheelOut = bodyW * 0.62f;   // how far wheels sit outside body centre
        drawAxle(cv, cx, axleY_f, wheelOut, fFrac, idle);
        drawAxle(cv, cx, axleY_r, wheelOut, rFrac, idle);

        // centre driveshaft, brighter toward the axle with more torque
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(3 * d);
        p.setShader(new LinearGradient(cx, axleY_f, cx, axleY_r,
                blend(fFrac), blend(rFrac), Shader.TileMode.CLAMP));
        cv.drawLine(cx, axleY_f, cx, axleY_r, p);
        p.setShader(null);

        // labels
        p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        p.setColor(0xFF9A8A8E); p.setTextSize(11 * d);
        cv.drawText("POWER DISTRIBUTION", cx, 16 * d, p);
        // blinking LIVE dot (proves the view is refreshing)
        float tw = p.measureText("POWER DISTRIBUTION");
        p.setColor(((tick & 1) == 0) ? 0xFF35C08A : 0x5535C08A);
        cv.drawCircle(cx + tw / 2 + 10 * d, 12 * d, 3.5f * d, p);

        // front block (left), rear block (right)
        drawReadout(cv, W * 0.16f, cy, "FRONT", frontNm, pct(fFrac, idle), idle);
        drawReadout(cv, W * 0.84f, cy, "REAR", rearNm, pct(rFrac, idle), idle);

        if (idle) {
            p.setColor(0xFF6B5B60); p.setTextSize(10 * d);
            p.setTextAlign(Paint.Align.CENTER);
            cv.drawText("idle · drive to see split", cx, H - 10 * d, p);
        }
    }

    private void drawAxle(Canvas cv, float cx, float y, float out, float frac, boolean idle) {
        // connecting bar
        p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(6 * d); p.setColor(0xFF2A161C);
        cv.drawLine(cx - out, y, cx + out, y, p);
        // glow proportional to torque share
        p.setStrokeWidth(6 * d); p.setColor(blend(frac));
        cv.drawLine(cx - out, y, cx + out, y, p);
        // wheels
        p.setStyle(Paint.Style.FILL);
        float ww = 10 * d, wh = 26 * d;
        p.setColor(idle ? 0xFF3A2228 : glow(frac));
        cv.drawRoundRect(new RectF(cx - out - ww / 2, y - wh / 2, cx - out + ww / 2, y + wh / 2), 4 * d, 4 * d, p);
        cv.drawRoundRect(new RectF(cx + out - ww / 2, y - wh / 2, cx + out + ww / 2, y + wh / 2), 4 * d, 4 * d, p);
    }

    private void drawReadout(Canvas cv, float x, float cy, String label, int nm, int pct, boolean idle) {
        p.setTextAlign(Paint.Align.CENTER);
        p.setColor(0xFF9A8A8E); p.setTextSize(12 * d);
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        cv.drawText(label, x, cy - 26 * d, p);
        p.setColor(idle ? 0xFF6B5B60 : 0xFFFF7D94);
        p.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        p.setTextSize(34 * d);
        cv.drawText(pct + "%", x, cy + 8 * d, p);
        p.setColor(0xFF9A8A8E); p.setTextSize(12 * d);
        p.setTypeface(Typeface.MONOSPACE);
        cv.drawText(nm + " Nm", x, cy + 30 * d, p);
    }

    private static int pct(float frac, boolean idle) { return idle ? 0 : Math.round(frac * 100); }

    // dim -> garnet by share
    private static int blend(float frac) {
        int a = 0xFF3A1C24, b = 0xFFE23C5B;
        return lerp(a, b, Math.min(1f, Math.max(0f, frac)));
    }
    private static int glow(float frac) {
        return lerp(0xFF5A3038, 0xFFFF7D94, Math.min(1f, Math.max(0f, frac)));
    }
    private static int lerp(int a, int b, float t) {
        int ar = (a >> 16) & 0xff, ag = (a >> 8) & 0xff, ab = a & 0xff;
        int br = (b >> 16) & 0xff, bg = (b >> 8) & 0xff, bb = b & 0xff;
        return 0xFF000000
                | (Math.round(ar + (br - ar) * t) << 16)
                | (Math.round(ag + (bg - ag) * t) << 8)
                | Math.round(ab + (bb - ab) * t);
    }
}
