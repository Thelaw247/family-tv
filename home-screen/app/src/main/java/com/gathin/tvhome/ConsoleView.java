package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

/** The black and green scene behind Home while the console is on. TakeoverView spreads it; this holds it afterwards. */
public class ConsoleView extends View {
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF screen = new RectF();
    private Bitmap scene;
    private float shown;

    public ConsoleView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    /** Reads the scene; off the main thread. */
    void load() {
        if (scene != null) return;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inScaled = false;
        Bitmap read = BitmapFactory.decodeResource(getResources(), R.drawable.console_scene, o);
        if (read != null) read.prepareToDraw();
        scene = read;
    }

    void show(float amount) {
        if (amount == shown) return;
        shown = amount;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (shown <= 0f || scene == null) return;
        screen.set(0, 0, getWidth(), getHeight());
        paint.setAlpha(Math.round(255 * Math.min(1f, shown)));
        canvas.drawBitmap(scene, null, screen, paint);
    }
}
