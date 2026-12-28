package io.github.maxhayim.webmote;

import android.accessibilityservice.AccessibilityService;
import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import java.time.LocalDate;
import java.util.Collections;
import java.util.List;

/** The two house rules: ten minutes of YouTube Shorts a day, and no app left running once it is closed. */
final class HouseRules {
    static final String TAG = "HouseRules", YOUTUBE = "com.google.android.youtube.tv";
    private static final long LOOK_MS = 2_000, SAVE_MS = 10_000;

    private final AccessibilityService service;
    private final SharedPreferences kept;
    private final Notice notice;
    private final CloseRule closing = new CloseRule();
    private final HandlerThread thread = new HandlerThread("house-rules");
    private Handler handler;
    private volatile ShortsRule shorts;
    private boolean youtube, looking;
    private long saved, lastStop;
    private int stops;
    private String lastClip = "";

    HouseRules(AccessibilityService service) {
        this.service = service;
        notice = new Notice(service);
        kept = service.getSharedPreferences("house", Context.MODE_PRIVATE);
        shorts = new ShortsRule(kept.getLong("day", LocalDate.now().toEpochDay()), kept.getLong("used", 0));
    }

    void start() {
        thread.start();
        handler = new Handler(thread.getLooper());
    }

    void stop() {
        thread.quitSafely();
        notice.hide();
    }

    /** Minutes of Shorts so far today, for the phone's page. */
    int shortsMinutes() {
        ShortsRule s = shorts;
        return LocalDate.now().toEpochDay() > s.day() ? 0 : (int) (s.usedMs() / 60_000);
    }

    /** A window of {@code pkg} came up. */
    void front(String pkg) {
        if (handler == null) return;
        handler.post(() -> {
            boolean place = isHome(pkg) || isApp(pkg);
            if (!place) return;
            closing.front(pkg, true, closes(service, pkg), SystemClock.elapsedRealtime());
            boolean now = pkg.equals(YOUTUBE);
            if (youtube && !now) {
                shorts.left();
                save(true);
            }
            youtube = now;
            if (!looking) {
                looking = true;
                handler.post(look);
            }
        });
    }

    /** Switched off: nothing is counted or closed until the next app comes up with the rules on again. */
    void rest() {
        if (handler == null) return;
        handler.post(() -> {
            handler.removeCallbacks(look);
            if (youtube) shorts.left();
            save(true);
            youtube = looking = false;
        });
    }

    private final Runnable look = this::look;

    private void look() {
        for (String pkg : closing.take(SystemClock.elapsedRealtime())) close(pkg);
        if (youtube) watch();
        looking = youtube || closing.waiting();
        if (looking) handler.postDelayed(look, LOOK_MS);
    }

    // ---- Shorts ----------------------------------------------------------------------------------------------

    private void watch() {
        boolean playing = false;
        long length = -1;
        String title = "";
        for (MediaController c : sessions()) {
            if (!YOUTUBE.equals(c.getPackageName())) continue;
            PlaybackState state = c.getPlaybackState();
            MediaMetadata data = c.getMetadata();
            playing = state != null && state.getState() == PlaybackState.STATE_PLAYING;
            if (data != null) {
                length = data.getLong(MediaMetadata.METADATA_KEY_DURATION);
                title = String.valueOf(data.getString(MediaMetadata.METADATA_KEY_TITLE));
            }
            break;
        }
        PowerManager power = service.getSystemService(PowerManager.class);
        playing &= power == null || power.isInteractive();
        // The length only, never what was watched.
        String clip = title.hashCode() + "/" + length;
        if (playing && !clip.equals(lastClip)) {
            lastClip = clip;
            Log.i(TAG, "clip of " + length + " ms, shorts today " + shorts.usedMs() / 1000 + " s");
        }
        ShortsRule.Say say = shorts.tick(SystemClock.elapsedRealtime(), LocalDate.now().toEpochDay(), playing, length);
        save(false);
        if (say == ShortsRule.Say.ONE_MINUTE_LEFT) notice.show("One minute of Shorts left today", 8_000);
        else if (say == ShortsRule.Say.STOP) stopShorts();
    }

    /** Out of the Shorts player; Home if it is still playing after two tries. Longer videos carry on as usual. */
    private void stopShorts() {
        long now = SystemClock.elapsedRealtime();
        if (now - lastStop > 60_000) stops = 0;
        if (now - lastStop < 3_500) return;
        lastStop = now;
        stops++;
        Log.i(TAG, "shorts are used up, try " + stops);
        notice.show("That's today's 10 minutes of Shorts. They're back tomorrow.", 9_000);
        service.performGlobalAction(stops <= 2 ? AccessibilityService.GLOBAL_ACTION_BACK : AccessibilityService.GLOBAL_ACTION_HOME);
    }

    private void save(boolean now) {
        long t = SystemClock.elapsedRealtime();
        if (!now && t - saved < SAVE_MS) return;
        saved = t;
        kept.edit().putLong("day", shorts.day()).putLong("used", shorts.usedMs()).apply();
    }

    private List<MediaController> sessions() {
        MediaSessionManager m = service.getSystemService(MediaSessionManager.class);
        try {
            return m == null ? Collections.emptyList() : m.getActiveSessions(new ComponentName(service, Ears.class));
        } catch (SecurityException e) {
            Log.w(TAG, "no notification access, so Shorts can't be counted");
            return Collections.emptyList();
        }
    }

    // ---- closing apps ----------------------------------------------------------------------------------------

    static boolean closes(Context c, String pkg) {
        try {
            ApplicationInfo a = c.getPackageManager().getApplicationInfo(pkg, 0);
            boolean system = (a.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
            return CloseRule.closes(pkg, system);
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private boolean isHome(String pkg) {
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        for (ResolveInfo r : service.getPackageManager().queryIntentActivities(home, 0))
            if (r.activityInfo.packageName.equals(pkg) && !pkg.equals("com.android.tv.settings")) return true;
        return pkg.equals("com.mediatek.wwtv.tvcenter"); // the TV's inputs
    }

    private boolean isApp(String pkg) {
        return service.getPackageManager().getLeanbackLaunchIntentForPackage(pkg) != null && closes(service, pkg);
    }

    /** Every app that may be closed, once Home has taken the screen. */
    void closeAll() {
        if (handler == null) return;
        handler.postDelayed(() -> {
            Intent apps = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
            for (ResolveInfo r : service.getPackageManager().queryIntentActivities(apps, 0))
                if (closes(service, r.activityInfo.packageName)) close(r.activityInfo.packageName);
        }, 1_500);
    }

    private void close(String pkg) {
        for (MediaController c : sessions()) {
            if (!pkg.equals(c.getPackageName())) continue;
            PlaybackState s = c.getPlaybackState();
            if (s != null && s.getState() == PlaybackState.STATE_PLAYING) c.getTransportControls().stop();
        }
        // Android only closes what is off the screen this way, so a wrong guess can't shut an app someone is watching.
        service.getSystemService(ActivityManager.class).killBackgroundProcesses(pkg);
        Log.i(TAG, "closed " + pkg);
    }
}
