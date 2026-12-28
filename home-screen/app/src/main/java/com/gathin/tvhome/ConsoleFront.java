package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import java.util.Random;

/**
 * In front of everything during the show, in a 1920 by 1080 space: the spores thrown off as it spreads, the embers
 * pulled back into the orb as it burns away, and the drop that opens into the button.
 */
public class ConsoleFront extends View {
    private static final int GREEN = 0xFF4DFF88, PALE = 0xFFD8FFE4, INK = 0xFF04140A;
    private static final float CX = 960, CY = 465, BUTTON_Y = 752;
    private static final int SPECKS = 220, DOT = 64;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), light = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint words = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Path path = new Path();
    private final float[] x0 = new float[SPECKS], y0 = new float[SPECKS], when = new float[SPECKS], size = new float[SPECKS],
            age = new float[SPECKS];
    private boolean placed, opening, playing;
    private float front, drip, button;
    private String label = "";
    private final Bitmap dot = Bitmap.createBitmap(DOT, DOT, Bitmap.Config.ARGB_8888);
    private final RectF at = new RectF();
    /** An ember: a short round-ended line, coloured as it is drawn. The drop with its glow, 34 across the middle of a 136 box. */
    private final Bitmap spark = Bitmap.createBitmap(64, 16, Bitmap.Config.ALPHA_8), drop = Bitmap.createBitmap(136, 136, Bitmap.Config.ARGB_8888);
    private final Rect from = new Rect();

    public ConsoleFront(Context context, AttributeSet attrs) {
        super(context, attrs);
        light.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));
        light.setStrokeCap(Paint.Cap.ROUND);
        light.setFilterBitmap(true);
        // A spore: a bright middle with a soft glow four times as wide.
        Canvas c = new Canvas(dot);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0x332FD15A);
        c.drawCircle(DOT / 2f, DOT / 2f, DOT / 2f, p);
        p.setColor(0xFF78FFA0);
        c.drawCircle(DOT / 2f, DOT / 2f, DOT / 8f, p);
        new Canvas(spark).drawRoundRect(1, 1, 63, 15, 7, 7, p);
        // Blurred once here: a glow worked out anew each frame is slow work for the TV.
        p.setColor(GREEN);
        p.setShadowLayer(30, 0, 0, GREEN);
        new Canvas(drop).drawCircle(68, 68, 34, p);
        for (Bitmap b : new Bitmap[]{dot, spark, drop}) b.prepareToDraw();
    }

    /** The button's own words and lettering, so nothing shifts when the real one takes over. */
    void label(CharSequence text, Paint like) {
        label = text.toString();
        words.setTypeface(like.getTypeface());
        words.setFontVariationSettings(like.getFontVariationSettings());
    }

    void begin(TakeoverView map, boolean opening) {
        this.opening = opening;
        if (!placed) {
            Random random = new Random(7);
            for (int i = 0; i < SPECKS; i++) {
                x0[i] = random.nextFloat() * 1920;
                y0[i] = random.nextFloat() * 1080;
                when[i] = map.when(x0[i] / 1920, y0[i] / 1080);
                size[i] = 0.6f + random.nextFloat();
            }
            placed = true;
        }
        java.util.Arrays.fill(age, -1f);
        playing = true;
    }

    void moment(ConsoleShow s, float dt) {
        front = s.front;
        drip = s.drip;
        button = s.button;
        for (int i = 0; i < SPECKS; i++) {
            boolean hit = opening ? front >= when[i] : front <= when[i];
            age[i] = !hit ? -1f : age[i] < 0f ? 0f : age[i] + dt;
        }
        invalidate();
    }

    void clear() {
        playing = false;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (!playing) return;
        canvas.save();
        canvas.scale(getWidth() / 1920f, getHeight() / 1080f);
        drawButton(canvas);
        if (opening) spores(canvas);
        else embers(canvas);
        canvas.restore();
    }

    private void spores(Canvas canvas) {
        light.setStyle(Paint.Style.FILL);
        for (int i = 0; i < SPECKS; i++) {
            if (age[i] < 0f) continue;
            float u = age[i] / (0.9f * size[i]);
            if (u >= 1f) continue;
            float dx = x0[i] - CX, dy = y0[i] - CY, far = Math.max(1f, (float) Math.hypot(dx, dy));
            float e = ConsoleShow.out(u);
            float x = x0[i] + dx / far * 90 * e * size[i] + (float) Math.sin(age[i] * 6 + x0[i]) * 8;
            float y = y0[i] + dy / far * 90 * e * size[i] - 34 * u * u, r = (1 - u) * 3.6f * size[i] + 0.4f;
            light.setColor(colour(0.8f * (1 - u), 255, 255, 255));
            at.set(x - r * 4, y - r * 4, x + r * 4, y + r * 4);
            canvas.drawBitmap(dot, null, at, light);
        }
    }

    private void embers(Canvas canvas) {
        light.setStyle(Paint.Style.FILL);
        for (int i = 0; i < SPECKS; i++) {
            if (age[i] < 0f) continue;
            float dx = x0[i] - CX, dy = y0[i] - CY, far = Math.max(1f, (float) Math.hypot(dx, dy));
            float u = age[i] / (0.35f + 0.45f * far / 1000f);
            if (u >= 1f) continue;
            double way = Math.atan2(dy, dx);
            float side = size[i] > 1f ? 1f : -0.4f;
            float ax = flightX(u, far, way, side), ay = flightY(u, far, way, side);
            if (Math.hypot(ax - CX, ay - CY) < 116) continue;
            float v = Math.max(0f, u - 0.07f);
            light.setColor(colour(0.25f + 0.75f * u, 255, 150 + (int) (70 * u), 70 + (int) (110 * u)));
            float wide = (1.2f + 2.2f * size[i]) * (1 - 0.45f * u), bx = flightX(v, far, way, side), by = flightY(v, far, way, side);
            float along = (float) Math.hypot(ax - bx, ay - by) + wide;
            canvas.save();
            canvas.translate((ax + bx) / 2, (ay + by) / 2);
            canvas.rotate((float) Math.toDegrees(Math.atan2(ay - by, ax - bx)));
            at.set(-along / 2, -wide / 2 - 0.3f, along / 2, wide / 2 + 0.3f);
            canvas.drawBitmap(spark, null, at, light);
            canvas.restore();
        }
    }

    private static float flightX(float v, float far, double way, float side) {
        float e = v * v * v;
        return CX + (float) Math.cos(way + 0.55 * e * (1 - e) * 4 * side) * (1 - e) * far;
    }

    private static float flightY(float v, float far, double way, float side) {
        float e = v * v * v;
        return CY + (float) Math.sin(way + 0.55 * e * (1 - e) * 4 * side) * (1 - e) * far - 26 * (float) Math.sin(Math.PI * v);
    }

    private static int colour(float a, int r, int g, int b) {
        return Math.round(255 * Math.max(0f, Math.min(1f, a))) << 24 | r << 16 | g << 8 | b;
    }

    /** The orb lets go of a drop, and the drop opens into the button. */
    private void drawButton(Canvas canvas) {
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(GREEN);
        if (drip > 0f && button <= 0f) {
            float u = drip, y = 560 + 192 * u * u * (1.6f - 0.6f * u), r = 14 + 20 * Math.min(1f, u * 1.6f);
            float neck = Math.max(0f, 1 - u * 1.25f);
            canvas.save();
            path.rewind();
            path.addCircle(CX, CY, 114, Path.Direction.CW);
            canvas.clipOutPath(path);
            float tall = r * (1 + 0.6f * u * (1 - u));
            at.set(CX - 2 * r * (1 - 0.12f * u), y - 2 * tall, CX + 2 * r * (1 - 0.12f * u), y + 2 * tall);
            canvas.drawBitmap(drop, null, at, light(255));
            canvas.drawOval(CX - r * (1 - 0.12f * u), y - tall, CX + r * (1 - 0.12f * u), y + tall, fill);
            if (neck > 0f) {
                float a = 46 * neck + 4, b = r * 0.92f, m = 2 + 18 * neck * neck, bottom = Math.max(566, y - r * 0.35f);
                path.rewind();
                path.moveTo(CX - a, 564);
                path.cubicTo(CX - m, 564 + (bottom - 564) * 0.35f, CX - m, bottom - (bottom - 564) * 0.45f, CX - b, bottom);
                path.lineTo(CX + b, bottom);
                path.cubicTo(CX + m, bottom - (bottom - 564) * 0.45f, CX + m, 564 + (bottom - 564) * 0.35f, CX + a, 564);
                path.close();
                canvas.drawPath(path, fill);
            }
            canvas.restore();
        }
        if (button > 0f) {
            float z = ConsoleShow.back(button), w = 68 + 262 * z;
            float h = 68 + 20 * Math.min(1f, z) - 16 * (float) Math.sin(Math.PI * button) * (1 - button);
            canvas.save();
            canvas.translate(CX, BUTTON_Y);
            // The drop's glow, its two halves pulled apart and the middle stretched between them.
            float x = Math.max(0f, w / 2 - h / 2);
            glow(canvas, 0, 68, -x - h, -x, h);
            glow(canvas, 68, 69, -x, x, h);
            glow(canvas, 68, 136, x, x + h, h);
            canvas.drawRoundRect(-w / 2, -h / 2, w / 2, h / 2, h / 2, h / 2, fill);
            fill.setStyle(Paint.Style.STROKE);
            fill.setStrokeWidth(4);
            fill.setColor(PALE);
            fill.setAlpha(Math.round(255 * button));
            canvas.drawRoundRect(-w / 2 + 2, -h / 2 + 2, w / 2 - 2, h / 2 - 2, h / 2, h / 2, fill);
            canvas.clipRect(-w / 2, -h / 2, w / 2, h / 2);
            int in = Math.round(255 * ConsoleShow.part(button, 0.45f, 0.5f));
            words.setColor(INK);
            words.setAlpha(in);
            path.rewind();
            path.moveTo(-112, -16);
            path.lineTo(-84, 0);
            path.lineTo(-112, 16);
            path.close();
            canvas.drawPath(path, words);
            words.setTextSize(38);
            canvas.drawText(label, -62, -(words.ascent() + words.descent()) / 2, words);
            canvas.restore();
        }
    }

    private void glow(Canvas canvas, int left, int right, float x0, float x1, float h) {
        if (x1 - x0 < 0.5f) return;
        from.set(left, 0, right, 136);
        at.set(x0, -h, x1, h);
        canvas.drawBitmap(drop, from, at, light(255));
    }

    private final Paint soft = new Paint(Paint.FILTER_BITMAP_FLAG);

    private Paint light(int alpha) {
        soft.setAlpha(alpha);
        return soft;
    }
}
