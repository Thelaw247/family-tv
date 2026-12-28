package io.github.maxhayim.webmote;

import android.accessibilityservice.AccessibilityService;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/** One line of words at the bottom of the TV for a few seconds. It takes no focus and no keys. */
final class Notice {
    private final AccessibilityService service;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable hide = this::remove;
    private LinearLayout card; // main thread only
    private TextView words;

    Notice(AccessibilityService service) {
        this.service = service;
    }

    void show(String text, long ms) {
        main.post(() -> {
            if (card == null) add();
            words.setText(text);
            main.removeCallbacks(hide);
            main.postDelayed(hide, ms);
        });
    }

    void hide() {
        main.post(hide);
    }

    private void add() {
        card = new LinearLayout(service);
        card.setPadding(px(28), px(16), px(28), px(17));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF2241F1A);
        bg.setCornerRadius(px(28));
        bg.setStroke(px(1), 0xFFF0A27A);
        card.setBackground(bg);
        words = new TextView(service);
        words.setTextSize(19);
        words.setTextColor(0xFFF3EADB);
        card.addView(words);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.y = px(40);
        service.getSystemService(WindowManager.class).addView(card, lp);
    }

    private void remove() {
        main.removeCallbacks(hide);
        if (card == null) return;
        service.getSystemService(WindowManager.class).removeView(card);
        card = null;
        words = null;
    }

    private int px(int dp) {
        return Math.round(dp * service.getResources().getDisplayMetrics().density);
    }
}
