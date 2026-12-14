package com.sifat.sboost;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import java.util.ArrayList;
import java.util.List;

/**
 * Extreme-UI canvas widgets (v0.1.7): animated ring gauges, FPS
 * speedometer arc, scrolling history graphs, animated battery wave
 * and hero shine sweep. All lightweight: animations run only while
 * attached/visible, graph history is capped.
 */
public final class FxViews {
    private FxViews() {}

    static final int ACCENT = Color.rgb(245, 181, 68);
    static final int GOLD = Color.rgb(232, 201, 122);
    static final int GREEN = Color.rgb(62, 207, 142);
    static final int RED = Color.rgb(255, 107, 107);
    static final int TRACK = Color.rgb(42, 50, 64);
    static final int TEXT = Color.rgb(242, 244, 248);
    static final int MUTED = Color.rgb(154, 164, 178);

    private static float dp(Context c, float v) {
        return v * c.getResources().getDisplayMetrics().density;
    }

    /** Animated ring gauge with % in the middle. */
    public static class RingGauge extends View {
        private float shown = 0f;
        private int target = 0;
        private int color = ACCENT;
        private ValueAnimator anim;
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);

        public RingGauge(Context c) {
            super(c);
            track.setStyle(Paint.Style.STROKE);
            track.setStrokeCap(Paint.Cap.ROUND);
            track.setColor(TRACK);
            arc.setStyle(Paint.Style.STROKE);
            arc.setStrokeCap(Paint.Cap.ROUND);
            label.setColor(TEXT);
            label.setFakeBoldText(true);
            label.setTextAlign(Paint.Align.CENTER);
        }

        public void setPercent(int pct, int color) {
            this.color = color;
            pct = Math.max(0, Math.min(100, pct));
            // deadband: ignore <2% wobble so the gauge stays stable
            if (Math.abs(pct - target) < 2 && anim == null) {
                this.color = color; invalidate(); return;
            }
            if (pct == target && anim == null) { shown = pct; invalidate(); return; }
            target = pct;
            if (anim != null) anim.cancel();
            anim = ValueAnimator.ofFloat(shown, pct);
            anim.setDuration(650);
            anim.setInterpolator(new DecelerateInterpolator());
            anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(ValueAnimator a) {
                    shown = (Float) a.getAnimatedValue();
                    invalidate();
                }
            });
            anim.start();
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            float r = Math.min(w, h) / 2f - dp(getContext(), 7);
            float cx = w / 2f, cy = h / 2f;
            float sw = dp(getContext(), 9);
            track.setStrokeWidth(sw);
            arc.setStrokeWidth(sw);
            arc.setShader(new LinearGradient(cx - r, cy - r, cx + r, cy + r,
                    new int[]{GOLD, color}, null, Shader.TileMode.CLAMP));
            RectF oval = new RectF(cx - r, cy - r, cx + r, cy + r);
            cv.drawArc(oval, -90, 360, false, track);
            cv.drawArc(oval, -90, shown * 3.6f, false, arc);
            label.setTextSize(dp(getContext(), 19));
            Paint.FontMetrics fm = label.getFontMetrics();
            cv.drawText(Math.round(shown) + "%", cx,
                    cy - (fm.ascent + fm.descent) / 2f, label);
        }

        @Override protected void onDetachedFromWindow() {
            if (anim != null) anim.cancel();
            super.onDetachedFromWindow();
        }
    }

    /** FPS speedometer: 0-120 arc, color zones, animated needle value. */
    public static class FpsGauge extends View {
        private float shown = 0f;
        private int target = -1;
        private ValueAnimator anim;
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint small = new Paint(Paint.ANTI_ALIAS_FLAG);

        public FpsGauge(Context c) {
            super(c);
            track.setStyle(Paint.Style.STROKE);
            track.setStrokeCap(Paint.Cap.ROUND);
            track.setColor(TRACK);
            arc.setStyle(Paint.Style.STROKE);
            arc.setStrokeCap(Paint.Cap.ROUND);
            label.setFakeBoldText(true);
            label.setTextAlign(Paint.Align.CENTER);
            small.setColor(MUTED);
            small.setTextAlign(Paint.Align.CENTER);
        }

        public void setFps(int fps) {
            int t = fps < 0 ? 0 : Math.min(120, fps);
            if (t == target) return;
            target = t;
            if (anim != null) anim.cancel();
            anim = ValueAnimator.ofFloat(shown, t);
            anim.setDuration(550);
            anim.setInterpolator(new DecelerateInterpolator());
            anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(ValueAnimator a) {
                    shown = (Float) a.getAnimatedValue();
                    invalidate();
                }
            });
            anim.start();
        }

        private int zoneColor(float fps) {
            if (fps >= 90) return GREEN;
            if (fps >= 55) return ACCENT;
            if (fps >= 28) return Color.rgb(255, 159, 67);
            return RED;
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            float r = Math.min(w / 2f, h) - dp(getContext(), 12);
            float cx = w / 2f, cy = h - dp(getContext(), 14);
            float sw = dp(getContext(), 13);
            track.setStrokeWidth(sw);
            arc.setStrokeWidth(sw);
            RectF oval = new RectF(cx - r, cy - r, cx + r, cy + r);
            cv.drawArc(oval, 180, 180, false, track);
            int col = zoneColor(shown);
            arc.setShader(new LinearGradient(cx - r, cy, cx + r, cy,
                    new int[]{RED, ACCENT, GREEN}, null, Shader.TileMode.CLAMP));
            cv.drawArc(oval, 180, shown / 120f * 180f, false, arc);
            // tick marks every 30 FPS
            Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG);
            tick.setColor(MUTED);
            tick.setStrokeWidth(dp(getContext(), 2));
            tick.setStrokeCap(Paint.Cap.ROUND);
            for (int v = 0; v <= 120; v += 30) {
                double ta = Math.toRadians(180 + v / 120f * 180f);
                float r1 = r - dp(getContext(), 22);
                float r2 = r - dp(getContext(), 30);
                cv.drawLine(cx + (float) Math.cos(ta) * r1,
                        cy + (float) Math.sin(ta) * r1,
                        cx + (float) Math.cos(ta) * r2,
                        cy + (float) Math.sin(ta) * r2, tick);
            }
            // needle stops well short of the centre labels
            double ang = Math.toRadians(180 + shown / 120f * 180f);
            Paint needle = new Paint(Paint.ANTI_ALIAS_FLAG);
            needle.setColor(col);
            needle.setStrokeWidth(dp(getContext(), 3));
            needle.setStrokeCap(Paint.Cap.ROUND);
            float needleLen = r - dp(getContext(), 34);
            cv.drawLine(cx, cy,
                    cx + (float) Math.cos(ang) * needleLen,
                    cy + (float) Math.sin(ang) * needleLen,
                    needle);
            cv.drawCircle(cx, cy, dp(getContext(), 5), needle);
            // value + unit stacked above the hub, clear of the needle
            label.setTextSize(dp(getContext(), 32));
            label.setShader(new LinearGradient(cx - r / 2, cy - r / 2,
                    cx + r / 2, cy, new int[]{TEXT, GOLD}, null,
                    Shader.TileMode.CLAMP));
            cv.drawText(target <= 0 && shown < 0.5f ? "—"
                    : String.valueOf(Math.round(shown)),
                    cx, cy - dp(getContext(), 30), label);
            small.setTextSize(dp(getContext(), 11));
            cv.drawText("FPS", cx, cy - dp(getContext(), 14), small);
            small.setTextAlign(Paint.Align.LEFT);
            cv.drawText("0", cx - r, cy + dp(getContext(), 12), small);
            small.setTextAlign(Paint.Align.RIGHT);
            cv.drawText("120", cx + r, cy + dp(getContext(), 12), small);
            small.setTextAlign(Paint.Align.CENTER);
        }

        @Override protected void onDetachedFromWindow() {
            if (anim != null) anim.cancel();
            super.onDetachedFromWindow();
        }
    }

    /** Scrolling history line chart with gradient fill. Cap 60 points. */
    public static class HistoryGraph extends View {
        private final List<Float> points = new ArrayList<>();
        private float maxVal = 100f;
        private int color = ACCENT;
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);

        public HistoryGraph(Context c) {
            super(c);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeCap(Paint.Cap.ROUND);
            line.setStrokeJoin(Paint.Join.ROUND);
            fill.setStyle(Paint.Style.FILL);
            grid.setColor(Color.argb(40, 154, 164, 178));
            grid.setStrokeWidth(1f);
        }

        public void configure(float maxVal, int color) {
            this.maxVal = maxVal;
            this.color = color;
        }

        public void push(float v) {
            if (v < 0) v = 0;
            points.add(Math.min(v, maxVal));
            while (points.size() > 60) points.remove(0);
            invalidate();
        }

        public int pointCount() { return points.size(); }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            float pad = dp(getContext(), 4);
            for (int i = 1; i <= 3; i++) {
                float y = h * i / 4f;
                cv.drawLine(pad, y, w - pad, y, grid);
            }
            if (points.size() < 2) return;
            Path path = new Path();
            float stepX = (w - pad * 2) / 59f;
            float startX = w - pad - stepX * (points.size() - 1);
            for (int i = 0; i < points.size(); i++) {
                float x = startX + stepX * i;
                float y = h - pad - (points.get(i) / maxVal) * (h - pad * 2);
                if (i == 0) path.moveTo(x, y);
                else path.lineTo(x, y);
            }
            Path area = new Path(path);
            area.lineTo(w - pad, h - pad);
            area.lineTo(startX, h - pad);
            area.close();
            fill.setShader(new LinearGradient(0, 0, 0, h,
                    new int[]{Color.argb(120, Color.red(color),
                            Color.green(color), Color.blue(color)),
                            Color.argb(0, Color.red(color),
                                    Color.green(color), Color.blue(color))},
                    null, Shader.TileMode.CLAMP));
            cv.drawPath(area, fill);
            line.setColor(color);
            line.setStrokeWidth(dp(getContext(), 2.2f));
            cv.drawPath(path, line);
            // last point glow dot
            float lx = w - pad;
            float ly = h - pad - (points.get(points.size() - 1) / maxVal)
                    * (h - pad * 2);
            Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
            dot.setColor(color);
            cv.drawCircle(lx, ly, dp(getContext(), 3.5f), dot);
        }
    }

    /** Animated battery fill with sine wave surface. */
    public static class BatteryWave extends View {
        private int pct = 0;
        private float phase = 0f;
        private ValueAnimator anim;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);

        public BatteryWave(Context c) {
            super(c);
            fill.setStyle(Paint.Style.FILL);
            border.setStyle(Paint.Style.STROKE);
            border.setColor(TRACK);
        }

        public void setPercent(int p) {
            pct = Math.max(0, Math.min(100, p));
            invalidate();
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (anim == null) {
                anim = ValueAnimator.ofFloat(0f, (float) (Math.PI * 2));
                anim.setDuration(2200);
                anim.setRepeatCount(ValueAnimator.INFINITE);
                anim.setInterpolator(new android.view.animation.LinearInterpolator());
                anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                    @Override public void onAnimationUpdate(ValueAnimator a) {
                        phase = (Float) a.getAnimatedValue();
                        if (getVisibility() == VISIBLE) invalidate();
                    }
                });
            }
            anim.start();
        }

        @Override protected void onDetachedFromWindow() {
            if (anim != null) anim.cancel();
            super.onDetachedFromWindow();
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            float r = h / 2f;
            RectF outer = new RectF(1, 1, w - 1, h - 1);
            Path clip = new Path();
            clip.addRoundRect(outer, r, r, Path.Direction.CW);
            cv.save();
            cv.clipPath(clip);
            cv.drawColor(Color.rgb(30, 37, 50));
            float levelX = w * pct / 100f;
            int col = pct <= 20 ? RED : pct <= 45 ? ACCENT : GREEN;
            fill.setShader(new LinearGradient(0, 0, w, 0,
                    new int[]{Color.argb(200, Color.red(col),
                            Color.green(col), Color.blue(col)), col},
                    null, Shader.TileMode.CLAMP));
            Path wave = new Path();
            wave.moveTo(0, h);
            wave.lineTo(0, 0);
            float amp = dp(getContext(), 2.5f);
            for (float y = 0; y <= h; y += 4) {
                float x = levelX + (float) Math.sin(phase + y / h * 6.28f) * amp;
                wave.lineTo(x, y);
            }
            wave.lineTo(0, h);
            wave.close();
            cv.drawPath(wave, fill);
            // shine stripe
            Paint shine = new Paint(Paint.ANTI_ALIAS_FLAG);
            shine.setColor(Color.argb(46, 255, 255, 255));
            cv.drawRect(0, 0, w, h * 0.42f, shine);
            cv.restore();
            border.setStrokeWidth(dp(getContext(), 1));
            cv.drawRoundRect(outer, r, r, border);
        }
    }

    /** Diagonal shine sweep overlay for the hero header. */
    public static class ShineView extends View {
        private float t = -0.4f;
        private ValueAnimator anim;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        public ShineView(Context c) {
            super(c);
            setClickable(false);
        }

        // HOTFIX v0.1.8: this overlay sits in a WRAP_CONTENT FrameLayout
        // with MATCH_PARENT layout params. A plain View measured with a
        // MATCH_PARENT spec reports the FULL parent size, so the hero
        // frame inflated to screen height and pushed the scroll content
        // and bottom navigation off-screen (blank dashboard on device).
        // Measure as 0x0 so the hero card alone decides the frame size;
        // FrameLayout still stretches MATCH_PARENT children to the frame
        // bounds at layout time, so the shine covers the hero exactly.
        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            setMeasuredDimension(0, 0);
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (anim == null) {
                anim = ValueAnimator.ofFloat(-0.4f, 1.4f);
                anim.setDuration(2600);
                anim.setStartDelay(900);
                anim.setRepeatCount(ValueAnimator.INFINITE);
                anim.setRepeatMode(ValueAnimator.RESTART);
                anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                    @Override public void onAnimationUpdate(ValueAnimator a) {
                        t = (Float) a.getAnimatedValue();
                        if (getVisibility() == VISIBLE) invalidate();
                    }
                });
            }
            anim.start();
        }

        @Override protected void onDetachedFromWindow() {
            if (anim != null) anim.cancel();
            super.onDetachedFromWindow();
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            float cx = w * t;
            float band = w * 0.22f;
            paint.setShader(new LinearGradient(cx - band, 0, cx + band, h,
                    new int[]{Color.TRANSPARENT,
                            Color.argb(34, 255, 226, 160),
                            Color.TRANSPARENT},
                    null, Shader.TileMode.CLAMP));
            Path clip = new Path();
            float r = dp(getContext(), 24);
            clip.addRoundRect(new RectF(0, 0, w, h), r, r, Path.Direction.CW);
            cv.save();
            cv.clipPath(clip);
            cv.drawRect(0, 0, w, h, paint);
            cv.restore();
        }
    }

    /**
     * Animated section icon (v0.1.9): canvas-drawn glyph per type with
     * a light looping phase animation. Pauses when detached/hidden so
     * a 4GB phone never pays for off-screen motion.
     * Types: bolt, network, thermal, display, ram, storage, game.
     */
    public static class AnimatedIcon extends View {
        private final String type;
        private float phase = 0f;
        private ValueAnimator anim;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint p2 = new Paint(Paint.ANTI_ALIAS_FLAG);

        public AnimatedIcon(Context c, String type) {
            super(c);
            this.type = type;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p2.setStyle(Paint.Style.FILL);
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (anim == null) {
                anim = ValueAnimator.ofFloat(0f, (float) (Math.PI * 2));
                anim.setDuration(2400);
                anim.setRepeatCount(ValueAnimator.INFINITE);
                anim.setInterpolator(
                        new android.view.animation.LinearInterpolator());
                anim.addUpdateListener(
                        new ValueAnimator.AnimatorUpdateListener() {
                    @Override public void onAnimationUpdate(ValueAnimator a) {
                        phase = (Float) a.getAnimatedValue();
                        if (getVisibility() == VISIBLE) invalidate();
                    }
                });
            }
            if (ValueAnimator.areAnimatorsEnabled()) anim.start();
        }

        @Override protected void onDetachedFromWindow() {
            if (anim != null) anim.cancel();
            super.onDetachedFromWindow();
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            float cx = w / 2f, cy = h / 2f;
            float u = Math.min(w, h) / 24f; // 24-unit grid
            float pulse = 0.85f + 0.15f * (float) Math.sin(phase);
            p.setColor(ACCENT);
            p.setStrokeWidth(1.9f * u);
            p2.setColor(ACCENT);
            Path path = new Path();
            switch (type) {
                case "bolt": {
                    float s = u * pulse;
                    path.moveTo(cx + 1.5f * s, cy - 9 * s);
                    path.lineTo(cx - 4.5f * s, cy + 1 * s);
                    path.lineTo(cx - 0.5f * s, cy + 1 * s);
                    path.lineTo(cx - 1.5f * s, cy + 9 * s);
                    path.lineTo(cx + 4.5f * s, cy - 1 * s);
                    path.lineTo(cx + 0.5f * s, cy - 1 * s);
                    path.close();
                    p2.setAlpha(200 + (int) (55 * Math.sin(phase)));
                    cv.drawPath(path, p2);
                    break;
                }
                case "network": {
                    cv.drawCircle(cx, cy + 6 * u, 1.8f * u, p2);
                    for (int i = 0; i < 3; i++) {
                        float r = (4.5f + i * 3.4f) * u;
                        float a = 0.35f + 0.65f * (float) Math.max(0,
                                Math.sin(phase - i * 0.9f));
                        p.setAlpha((int) (255 * a));
                        RectF oval = new RectF(cx - r, cy + 6 * u - r,
                                cx + r, cy + 6 * u + r);
                        cv.drawArc(oval, -140, 100, false, p);
                    }
                    p.setAlpha(255);
                    break;
                }
                case "thermal": {
                    float flick = (float) Math.sin(phase * 2) * 0.8f * u;
                    path.moveTo(cx, cy - 9 * u);
                    path.cubicTo(cx + 5 * u + flick, cy - 3 * u,
                            cx + 6 * u, cy + 2 * u, cx + 4 * u, cy + 6 * u);
                    path.cubicTo(cx + 2 * u, cy + 9 * u,
                            cx - 2 * u, cy + 9 * u, cx - 4 * u, cy + 6 * u);
                    path.cubicTo(cx - 6 * u, cy + 2 * u,
                            cx - 4 * u - flick, cy - 3 * u, cx, cy - 9 * u);
                    p2.setColor(Color.rgb(255, 159, 67));
                    p2.setAlpha(215);
                    cv.drawPath(path, p2);
                    p2.setColor(ACCENT);
                    cv.drawCircle(cx, cy + 4.5f * u, 2.2f * u * pulse, p2);
                    break;
                }
                case "display": {
                    RectF rect = new RectF(cx - 8 * u, cy - 6 * u,
                            cx + 8 * u, cy + 5 * u);
                    cv.drawRoundRect(rect, 2 * u, 2 * u, p);
                    float sx = cx - 8 * u + ((phase / (float) (Math.PI * 2))
                            * 16 * u);
                    p2.setAlpha(140);
                    cv.drawRect(sx, cy - 6 * u, sx + 2.4f * u,
                            cy + 5 * u, p2);
                    p2.setAlpha(255);
                    cv.drawLine(cx - 4 * u, cy + 8.5f * u,
                            cx + 4 * u, cy + 8.5f * u, p);
                    break;
                }
                case "ram": {
                    RectF chip = new RectF(cx - 5.5f * u, cy - 5.5f * u,
                            cx + 5.5f * u, cy + 5.5f * u);
                    cv.drawRoundRect(chip, 1.6f * u, 1.6f * u, p);
                    cv.drawCircle(cx, cy, 2.4f * u * pulse, p2);
                    for (int i = -1; i <= 1; i++) {
                        float off = i * 3.6f * u;
                        cv.drawLine(cx + off, cy - 5.5f * u,
                                cx + off, cy - 8.5f * u, p);
                        cv.drawLine(cx + off, cy + 5.5f * u,
                                cx + off, cy + 8.5f * u, p);
                        cv.drawLine(cx - 5.5f * u, cy + off,
                                cx - 8.5f * u, cy + off, p);
                        cv.drawLine(cx + 5.5f * u, cy + off,
                                cx + 8.5f * u, cy + off, p);
                    }
                    break;
                }
                case "storage": {
                    for (int i = 0; i < 3; i++) {
                        float y = cy - 6 * u + i * 5.2f * u
                                + (float) Math.sin(phase + i) * 0.5f * u;
                        RectF layer = new RectF(cx - 8 * u, y,
                                cx + 8 * u, y + 3.6f * u);
                        p.setAlpha(255 - i * 55);
                        cv.drawRoundRect(layer, 1.8f * u, 1.8f * u, p);
                    }
                    p.setAlpha(255);
                    break;
                }
                case "game": {
                    RectF pad = new RectF(cx - 9 * u, cy - 5 * u,
                            cx + 9 * u, cy + 6 * u);
                    cv.drawRoundRect(pad, 5 * u, 5 * u, p);
                    cv.drawLine(cx - 5.5f * u, cy - 1 * u,
                            cx - 5.5f * u, cy + 2 * u, p);
                    cv.drawLine(cx - 7 * u, cy + 0.5f * u,
                            cx - 4 * u, cy + 0.5f * u, p);
                    p2.setAlpha(170 + (int) (85 * Math.sin(phase)));
                    cv.drawCircle(cx + 4.5f * u, cy - 1.5f * u, 1.5f * u, p2);
                    cv.drawCircle(cx + 7 * u, cy + 1 * u, 1.5f * u, p2);
                    p2.setAlpha(255);
                    break;
                }
                default: {
                    cv.drawCircle(cx, cy, 6 * u * pulse, p);
                    cv.drawCircle(cx, cy, 2 * u, p2);
                }
            }
        }
    }
}
