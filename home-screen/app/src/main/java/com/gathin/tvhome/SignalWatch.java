package com.gathin.tvhome;

import android.content.Context;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.media.tv.TvView;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.ViewGroup;

import java.util.ArrayList;
import java.util.List;

/**
 * Which HDMI port has a picture. The port's own state can't say: on this MediaTek set it turns to "connected" when a
 * console first wakes and stays there with the console off, until the TV restarts. Only the port the TV is tuned to
 * reports a picture coming and going, so while Home is in front it is tuned to the console's port, silent and in a
 * view two pixels wide underneath everything. Ports with a named device on them (the Fire TV) are left alone. If more than one
 * could be the console they take turns, and the one with a picture is remembered.
 */
final class SignalWatch {
    private static final String TAG = ConsoleMode.TAG, KEEP = "console", PORT = "port";
    /**
     * The TV says "picture" 0.3 s after tuning, or as soon as the console sends one, and never without one; it takes
     * about 3 s of its own to say there is none.
     */
    private static final long SETTLE_MS = 4_500, STEADY_MS = 80, LOST_MS = 900, TURN_MS = 15_000, SLOW_TURN_MS = 60_000;

    private final Context context;
    private final TvInputManager inputs;
    private final Runnable changed;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final TvView view;
    private String tuned, on;
    private boolean watching, picture;
    private int turns;

    SignalWatch(Context context, ViewGroup root, TvInputManager inputs, Runnable changed) {
        this.context = context;
        this.inputs = inputs;
        this.changed = changed;
        TvView v = null;
        if (inputs != null) {
            try {
                v = new TvView(context);
                v.setFocusable(false);
                v.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
                v.setCallback(events);
                root.addView(v, 0, new ViewGroup.LayoutParams(2, 2));
            } catch (RuntimeException e) {
                Log.w(TAG, "no signal watch", e);
                v = null;
            }
        }
        view = v;
    }

    /** The port with the console's picture, or null. While Home was away it is what it last was. */
    String on() {
        return on;
    }

    boolean is(android.view.View v) {
        return v == view;
    }

    void start() {
        if (view == null) return;
        watching = true;
        turns = 0;
        next();
    }

    /** Lets go of the port at once: the app about to open may want it. */
    void stop() {
        if (view == null) return;
        watching = false;
        handler.removeCallbacksAndMessages(null);
        release();
    }

    /** The TV's inputs changed: a console may have been plugged in elsewhere. */
    void inputsChanged() {
        if (!watching || on != null) return;
        List<String> could = ports();
        if (tuned == null || !could.contains(tuned) || could.size() > 1 && turns > could.size()) {
            turns = 0;
            handler.removeCallbacks(turn);
            handler.postDelayed(turn, 1_000);
        }
    }

    /** The ports a console could be on, the likeliest first. */
    private List<String> ports() {
        List<String> could = new ArrayList<>();
        try {
            List<TvInputInfo> all = inputs.getTvInputList();
            List<String> taken = new ArrayList<>();
            for (TvInputInfo i : all) if (i.getParentId() != null) taken.add(i.getParentId());
            String last = context.getSharedPreferences(KEEP, Context.MODE_PRIVATE).getString(PORT, null);
            String hint = android.provider.Settings.Global.getString(context.getContentResolver(), ConsoleMode.SETTING);
            for (TvInputInfo i : all) {
                String id = i.getId();
                if (!i.isPassthroughInput() || i.getType() != TvInputInfo.TYPE_HDMI || i.getParentId() != null
                        || taken.contains(id)) continue;
                int state = inputs.getInputState(id);
                boolean likely = id.equals(last) || last == null && hint != null && !hint.trim().isEmpty()
                        && id.endsWith("/" + hint.trim());
                if (likely && state != TvInputManager.INPUT_STATE_DISCONNECTED) could.add(0, id);
                else if (state == TvInputManager.INPUT_STATE_CONNECTED) could.add(id);
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "inputs", e);
        }
        return could;
    }

    private final Runnable turn = this::next;

    private void next() {
        handler.removeCallbacks(turn);
        if (!watching) return;
        List<String> could = ports();
        if (on != null && (tuned == null || tuned.equals(on))) {
            if (tuned == null) tune(on);   // Home is back: is it still there?
            return;
        }
        if (could.isEmpty()) {
            release();
            return;   // until the inputs change
        }
        String to = could.get((could.indexOf(tuned) + 1) % could.size());
        if (!to.equals(tuned)) tune(to);
        if (could.size() > 1) handler.postDelayed(turn, ++turns > could.size() * 2 ? SLOW_TURN_MS : TURN_MS);
    }

    private void tune(String id) {
        handler.removeCallbacks(judge);
        tuned = id;
        picture = false;
        try {
            view.setStreamVolume(0f);
            Log.i(TAG, "watching " + id.substring(id.lastIndexOf('/') + 1));
            view.tune(id, TvContract.buildChannelUriForPassthroughInput(id));
            view.setStreamVolume(0f);
        } catch (RuntimeException e) {
            Log.w(TAG, "tune", e);
        }
        handler.postDelayed(judge, SETTLE_MS + 1_500);   // silence counts as no picture
    }

    private void release() {
        handler.removeCallbacks(judge);
        tuned = null;
        picture = false;
        try {
            view.reset();
        } catch (RuntimeException e) {
            Log.w(TAG, "release", e);
        }
    }

    private void saw(String id, boolean is, String why) {
        if (!watching || !id.equals(tuned)) return;
        if (is == picture) return;
        Log.i(TAG, "signal " + id.substring(id.lastIndexOf('/') + 1) + ": " + why);
        picture = is;
        handler.removeCallbacks(judge);
        handler.postDelayed(judge, is ? STEADY_MS : LOST_MS);
    }

    private final Runnable judge = this::judge;

    private void judge() {
        if (!watching || tuned == null) return;
        String is = picture ? tuned : null;
        if (is != null) {
            handler.removeCallbacks(turn);
            context.getSharedPreferences(KEEP, Context.MODE_PRIVATE).edit().putString(PORT, is).apply();
        }
        boolean same = is == null ? on == null : is.equals(on);
        on = is;
        if (same) return;
        changed.run();
        if (is == null) handler.postDelayed(turn, TURN_MS);
    }

    private final TvView.TvInputCallback events = new TvView.TvInputCallback() {
        @Override
        public void onVideoAvailable(String id) {
            saw(id, true, "picture");
        }

        @Override
        public void onVideoUnavailable(String id, int reason) {
            // Still finding out; the wait that began with the tuning covers it.
            if (reason == TvInputManager.VIDEO_UNAVAILABLE_REASON_TUNING) return;
            if (!picture) Log.i(TAG, "no picture (" + reason + ")");
            saw(id, false, "none (" + reason + ")");
        }

        @Override
        public void onConnectionFailed(String id) {
            lost(id, "failed");
        }

        @Override
        public void onDisconnected(String id) {
            lost(id, "gone");
        }

        private void lost(String id, String why) {
            if (!watching || !id.equals(tuned)) return;
            Log.i(TAG, "signal watch " + why);
            saw(id, false, why);
            tuned = null;
            handler.removeCallbacks(turn);
            handler.postDelayed(turn, 5_000);
        }
    };
}
