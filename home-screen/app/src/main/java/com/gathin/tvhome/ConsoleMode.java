package com.gathin.tvhome;

import android.animation.ValueAnimator;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Picture;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.Choreographer;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Home while the games console is on: an HDMI device that calls itself "Xbox" (HDMI-CEC), else whichever HDMI port has
 * a picture and no other named device on it (SignalWatch; the global setting jarvis_console_input, "HW7", only says
 * where to look first).
 * When it wakes, the infection spreads out of the orb over Home (TakeoverView) and the orb makes a button that
 * switches to it; when it goes, Jarvis burns it back out. ConsoleShow has the timeline.
 *
 * <p>The emblem in the orb is a controller drawn by OrbView, or the owner's own picture: console.png in this app's
 * files folder. `am broadcast -a com.gathin.tvhome.CONSOLE_TEST --ez on true` from adb plays it without a console.
 */
final class ConsoleMode {
    static final String SETTING = "jarvis_console_input", NAME = "xbox", TAG = "TvOrb";
    private static final String TEST = "com.gathin.tvhome.CONSOLE_TEST";
    private static final long QUIET_MS = 2_500, GIVE_UP_MS = 6_000, STILL_MS = 900, WARM_MS = 2_500;

    private final Context context;
    private final ViewGroup root;
    private final ConsoleView scene;
    private final TakeoverView takeover;
    private final ConsoleFront front;
    private final OrbView orb;
    private final TextView button;
    private final TvInputManager inputs;
    private final Consumer<Boolean> greenHome;
    private final Runnable backToApps;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ConsoleShow now = new ConsoleShow();

    private boolean ahead, on, shown, busy, plain, green;
    private Boolean test;
    private String inputId, told;
    private final SignalWatch watch;
    private long lastKey, lastFrame, resumedAt;
    private final List<View> hidden = new ArrayList<>();
    private Bitmap picture;
    private long pictureOf;
    private ValueAnimator show;
    private int turn;

    ConsoleMode(Context context, ViewGroup root, TvInputManager inputs, Consumer<String> open, Consumer<Boolean> greenHome,
                Runnable up, Runnable backToApps) {
        this.context = context;
        this.root = root;
        this.inputs = inputs;
        this.greenHome = greenHome;
        this.backToApps = backToApps;
        scene = root.findViewById(R.id.console);
        takeover = root.findViewById(R.id.takeover);
        front = root.findViewById(R.id.consoleFront);
        orb = root.findViewById(R.id.orb);
        button = root.findViewById(R.id.consoleButton);
        watch = new SignalWatch(context, root, inputs, this::look);
        front.label(button.getText(), button.getPaint());
        button.setOnClickListener(v -> {
            if (inputId == null) return;
            watch.stop();
            open.accept(inputId);
        });
        button.setOnKeyListener((v, key, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (key == KeyEvent.KEYCODE_DPAD_UP) up.run();
            else if (key == KeyEvent.KEYCODE_DPAD_DOWN) backToApps.run();
            else return key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT;
            return true;
        });
        // Only adb and the system hold DUMP, so no app on the TV can set this off.
        IntentFilter filter = new IntentFilter(TEST);
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(tester, filter, android.Manifest.permission.DUMP, handler, Context.RECEIVER_EXPORTED);
        } else {
            context.registerReceiver(tester, filter, android.Manifest.permission.DUMP, handler);
        }
    }

    private final BroadcastReceiver tester = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            test = i.hasExtra("on") ? i.getBooleanExtra("on", false) : null;
            // Without the TV's own video in play, which also keeps the TV from taking screenshots.
            if (test != null) watch.stop();
            else if (ahead) watch.start();
            look();
        }
    };

    void destroy() {
        watch.stop();
        context.unregisterReceiver(tester);
        handler.removeCallbacksAndMessages(null);
        if (show != null) show.cancel();
    }

    // ---- is it on? ------------------------------------------------------------------------------------------

    /** The console's input when it is on, else null. */
    private String find() {
        if (inputs == null) return null;
        try {
            for (TvInputInfo info : inputs.getTvInputList()) {
                if (!info.isPassthroughInput() || info.getParentId() == null) continue;
                if (!named(info.loadCustomLabel(context)) && !named(info.loadLabel(context))) continue;
                // The device rather than its port: opening it also wakes it.
                return inputs.getInputState(info.getId()) == TvInputManager.INPUT_STATE_CONNECTED ? info.getId() : null;
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "inputs", e);
        }
        return watch.on();
    }

    static boolean named(CharSequence label) {
        return label != null && label.toString().toLowerCase(Locale.ROOT).contains(NAME);
    }

    /** An input changed: look again once it settles (a console waking flickers between states). */
    void changed() {
        watch.inputsChanged();
        handler.removeCallbacks(look);
        handler.postDelayed(look, 700);
    }

    private final Runnable look = this::look;

    private void look() {
        long wait = resumedAt + STILL_MS - SystemClock.uptimeMillis();
        if (ahead && wait > 0) {   // not before the tiles are up and still
            handler.removeCallbacks(look);
            handler.postDelayed(look, wait);
            return;
        }
        String id = find();
        if (id != null) inputId = id;
        boolean is = test != null ? test : id != null;
        if (is != on) Log.i(TAG, is ? "console on: " + id : "console off");
        on = is;
        tellRemote(is ? inputId : null);
        if (ahead && !busy && on != shown) play(on);
    }

    /** The phone remote (tv-remote) shows the same button; it can't watch the port itself. */
    private void tellRemote(String id) {
        String now = id == null ? "" : id;
        if (now.equals(told)) return;
        told = now;
        context.sendBroadcast(new Intent("com.dewetluus.tvremote.CONSOLE").setPackage("com.dewetluus.tvremote").putExtra("on", now));
    }

    // ---- Home comes and goes --------------------------------------------------------------------------------

    void resume() {
        ahead = true;
        told = null;   // the remote may have restarted meanwhile
        if (test == null) watch.start();
        resumedAt = SystemClock.uptimeMillis();
        handler.removeCallbacks(look);
        handler.postDelayed(look, STILL_MS);
        handler.removeCallbacks(warm);
        handler.postDelayed(warm, WARM_MS);
        if (shown && !busy) glow();
    }

    void pause() {
        ahead = false;
        watch.stop();
        handler.removeCallbacks(look);
        handler.removeCallbacks(warm);
        Choreographer.getInstance().removeFrameCallback(glow);
        if (show != null && show.isRunning()) show.end();
        else if (busy) settle(shown);   // still getting ready
    }

    void keyPressed() {
        lastKey = SystemClock.uptimeMillis();
    }

    boolean visible() {
        return button.getVisibility() == View.VISIBLE;
    }

    void focus() {
        button.requestFocus();
    }

    /** Reads the pictures and starts the chip's part ahead of time, once Home has been still for a moment. */
    private final Runnable warm = this::warm;

    private void warm() {
        if (!ahead || busy || shown) return;
        new Thread(() -> {
            try {
                scene.load();
                takeover.load();
                Bitmap own = ownPicture();
                if (own != null) own.prepareToDraw();   // on the chip already when it is first drawn
            } catch (java.io.IOException | RuntimeException | OutOfMemoryError e) {
                Log.w(TAG, "console art", e);
                return;
            }
            handler.post(() -> {
                if (ahead && !busy && !shown) takeover.warm();
            });
        }, "console-warm").start();
    }

    // ---- getting ready ----------------------------------------------------------------------------------------

    private void play(boolean in) {
        busy = true;
        shown = in;
        plain = false;
        int mine = ++turn;
        Choreographer.getInstance().removeFrameCallback(glow);
        if (!in) {
            button.setActivated(true);   // stays lit though the apps have the focus again
            if (button.isFocused()) backToApps.run();
        }
        new Thread(() -> {
            Bitmap own = null;
            try {
                scene.load();
                takeover.load();
                own = in ? ownPicture() : null;
            } catch (java.io.IOException | RuntimeException | OutOfMemoryError e) {
                Log.w(TAG, "console art", e);
            }
            Bitmap picture = own;
            handler.post(() -> {
                if (mine != turn || !busy) {
                    if (shown) {   // left Home while this was being read: it was put straight to green
                        orb.emblem(picture);
                        scene.invalidate();
                    }
                    return;
                }
                if (in) orb.emblem(picture);
                if (!takeover.loaded()) {
                    withoutChip(mine);
                    return;
                }
                handler.postDelayed(() -> withoutChip(mine), GIVE_UP_MS);
                takeover.open(() -> handler.postDelayed(() -> pictures(mine), in ? 0 : 220), () -> withoutChip(mine));
            });
        }, "console-art").start();
    }

    /** The screen as it is, and as it will be, for the chip to go from one to the other. */
    private void pictures(int mine) {
        if (mine != turn || !busy || show != null && show.isRunning()) return;
        try {
            Bitmap before = capture(), after;
            live(shown);
            try {
                after = capture();
            } finally {
                live(!shown);
            }
            Bitmap warm = shown ? before : after, game = shown ? after : before;
            takeover.pictures(warm, game, () -> run(mine));
        } catch (RuntimeException | OutOfMemoryError e) {
            Log.w(TAG, "console pictures", e);
            withoutChip(mine);
        }
    }

    /** Home in its clay or its green colours: the scene behind it, the top bar and the shelf. */
    private void live(boolean green) {
        if (green == this.green) return;
        this.green = green;
        scene.show(green ? 1f : 0f);
        greenHome.accept(green);
    }

    /** What is on Home now, without the orb and the show itself. Through Picture, as the wallpaper lives on the chip. */
    private Bitmap capture() {
        int w = root.getWidth(), h = root.getHeight();
        Picture picture = new Picture();
        Canvas canvas = picture.beginRecording(w, h);
        if (root.getBackground() != null) root.getBackground().draw(canvas);
        for (int i = 0; i < root.getChildCount(); i++) {
            View v = root.getChildAt(i);
            if (v == orb || v == takeover || v == front || v == button || watch.is(v) || v.getVisibility() != View.VISIBLE || v.getAlpha() <= 0f)
                continue;
            int saved = canvas.save();
            canvas.translate(v.getLeft(), v.getTop());
            canvas.concat(v.getMatrix());
            if (v.getLayerType() != View.LAYER_TYPE_NONE) canvas.saveLayer(null, null);   // it cuts holes in itself
            if (v.getAlpha() < 1f) canvas.saveLayerAlpha(0, 0, v.getWidth(), v.getHeight(), Math.round(255 * v.getAlpha()));
            v.draw(canvas);
            canvas.restoreToCount(saved);
        }
        picture.endRecording();
        return Bitmap.createBitmap(picture, w, h, Bitmap.Config.HARDWARE);
    }

    /** The owner's own picture, brought down in halves so it stays smooth. */
    private synchronized Bitmap ownPicture() {
        File dir = context.getExternalFilesDir(null);
        File file = dir == null ? null : new File(dir, "console.png");
        if (file == null || !file.isFile() || file.length() > 8_000_000) return null;
        if (picture != null && pictureOf == file.lastModified()) return picture;
        Bitmap b = BitmapFactory.decodeFile(file.getPath());
        while (b != null && Math.max(b.getWidth(), b.getHeight()) > 520) {
            b = Bitmap.createScaledBitmap(b, Math.max(1, b.getWidth() / 2), Math.max(1, b.getHeight() / 2), true);
        }
        pictureOf = file.lastModified();
        return picture = b;
    }

    /** If the chip can't do it: the same show with a plain fade in place of the infection. */
    private void withoutChip(int mine) {
        if (mine != turn || !busy || show != null && show.isRunning()) return;
        Log.w(TAG, "console: plain fade");
        plain = true;
        takeover.close();
        run(mine);
    }

    // ---- the show -------------------------------------------------------------------------------------------

    private void run(int mine) {
        if (mine != turn || !busy || show != null && show.isRunning()) return;
        boolean in = shown;
        button.setVisibility(View.INVISIBLE);
        front.begin(takeover, in);
        lastFrame = SystemClock.uptimeMillis();
        float seconds = in ? ConsoleShow.OPEN : ConsoleShow.CLOSE;
        boolean[] flashed = {false};
        show = ValueAnimator.ofFloat(0f, seconds);
        show.setInterpolator(new LinearInterpolator());
        show.setDuration(Math.round(seconds * 1000));
        show.addUpdateListener(a -> {
            if (mine != turn) return;
            float t = (float) a.getAnimatedValue();
            if (t >= seconds) {
                settle(in);
                return;
            }
            long time = SystemClock.uptimeMillis();
            float dt = Math.min(0.1f, (time - lastFrame) / 1000f);
            lastFrame = time;
            if (in) now.open(t);
            else now.close(t);
            if (now.flash && !flashed[0]) {
                flashed[0] = true;
                orb.flash();
            }
            if (plain) scene.show(ConsoleShow.smooth(ConsoleShow.part(now.front, 0f, 1.1f)));
            else takeover.moment(now.front, in ? 1f : -1f, now.act);
            orb.console(now.wind, now.green, now.emblem);
            front.moment(now, dt);
            // Home changes its colours behind the show, once the show hides it.
            if (!plain && hidden.isEmpty() && takeover.covering()) {
                live(in);
                hide();
            }
        });
        Log.i(TAG, in ? "console show" : "console show ends");
        show.start();
    }

    /** While the show covers it, Home isn't drawn at all: the chip has better things to do. */
    private void hide() {
        if (Build.VERSION.SDK_INT < 29) return;
        for (int i = 0; i < root.getChildCount(); i++) {
            View v = root.getChildAt(i);
            if (v == orb || v == takeover || v == front || v == button || watch.is(v) || v.getVisibility() != View.VISIBLE) continue;
            v.setTransitionVisibility(View.INVISIBLE);   // keeps the focus where it is
            hidden.add(v);
        }
        root.invalidate();
    }

    private void unhide() {
        if (hidden.isEmpty()) return;
        for (View v : hidden) v.setTransitionVisibility(View.VISIBLE);
        hidden.clear();
        root.invalidate();
    }

    /** How Home is left: green with its button, or as it was. */
    private void settle(boolean in) {
        turn++;
        busy = false;
        unhide();
        now.end(in);
        live(in);
        scene.show(in ? 1f : 0f);
        orb.console(now.wind, now.green, now.emblem);
        button.setActivated(false);
        button.setVisibility(in ? View.VISIBLE : View.GONE);
        if (in) {
            // Straight to it with one press, unless someone is busy with the remote.
            if (ahead && SystemClock.uptimeMillis() - lastKey > QUIET_MS) button.requestFocus();
            if (!plain && takeover.loaded()) {
                takeover.settle(true);
                glow();
            }
        } else {
            takeover.close();
        }
        handler.postDelayed(front::clear, in ? 120 : 0);   // the real button is under the drawn one by then
        handler.postDelayed(look, 300);   // it may have changed again meanwhile
    }

    private void glow() {
        Choreographer.getInstance().removeFrameCallback(glow);
        Choreographer.getInstance().postFrameCallback(glow);
    }

    /** The light in the veins, for as long as Home is on the screen: every second frame, never stopping. */
    private final Choreographer.FrameCallback glow = new Choreographer.FrameCallback() {
        private boolean skip;

        @Override
        public void doFrame(long nanos) {
            if (!ahead || !shown || busy || plain) return;
            skip = !skip;
            if (!skip) takeover.draw();
            Choreographer.getInstance().postFrameCallback(this);
        }
    };
}
