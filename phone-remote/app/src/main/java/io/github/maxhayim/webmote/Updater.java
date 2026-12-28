package io.github.maxhayim.webmote;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.PowerManager;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * New versions of the home screen and this app, from De Wet's GitHub page (7-PUBLISH puts them there), so he can fix
 * the TV from anywhere. It looks once an hour. A download counts only if it is one of these two apps, is newer, matches
 * its checksum and is signed with the key this app is signed with; the address is fixed here and nobody on the network
 * can change it. With KeyHelper running it installs by itself while the screen is off; otherwise the TV asks for OK.
 */
final class Updater {
    static final String TAG = "Updater", REPO = "https://github.com/Thelaw247/family-tv/releases/";
    static final String[] APPS = {"com.gathin.tvhome", "com.dewetluus.tvremote"};   // this one last: it ends itself
    /** De Wet's switch from far away: "look": "on" or "off". Obeyed once each time the file changes, so the house can still choose. */
    private static final String SWITCH = "https://raw.githubusercontent.com/Thelaw247/family-tv/main/switch.json";
    private static final long SWITCH_MS = 300_000;
    private static final long FIRST_MS = 90_000, EVERY_MS = 3_600_000, SETTLE_MS = 60_000;
    private static final int MOST_BYTES = 60 << 20;
    private static final String DONE = "com.dewetluus.tvremote.INSTALLED";

    private final RemoteService service;
    private final Keys keys;
    private final HandlerThread thread = new HandlerThread("updater");
    private Handler handler;
    private JSONObject found;
    /** What the page says: "" nothing new, "ready", or a sentence about what is happening. */
    private volatile String state = "";

    Updater(RemoteService service, Keys keys) {
        this.service = service;
        this.keys = keys;
    }

    void start() {
        thread.start();
        handler = new Handler(thread.getLooper());
        handler.postDelayed(hourly, FIRST_MS);
        handler.postDelayed(farSwitch, 20_000);
        IntentFilter own = new IntentFilter(DONE);
        if (Build.VERSION.SDK_INT >= 33) service.registerReceiver(installed, own, null, handler, Context.RECEIVER_NOT_EXPORTED);
        else service.registerReceiver(installed, own, service.getPackageName() + ".UPDATES", handler);
        service.registerReceiver(screenOff, new IntentFilter(Intent.ACTION_SCREEN_OFF), null, handler);
        service.registerReceiver(screenOn, new IntentFilter(Intent.ACTION_SCREEN_ON), null, handler);
    }

    void stop() {
        try {
            service.unregisterReceiver(installed);
            service.unregisterReceiver(screenOff);
            service.unregisterReceiver(screenOn);
        } catch (IllegalArgumentException e) {
            // Never registered.
        }
        thread.quitSafely();
    }

    String state() {
        return state;
    }

    /** Someone asked on the phone: look now, and install what there is. */
    void now() {
        state = "Looking for an update…";
        handler.post(() -> {
            if (check()) apply(true);
            else if (state.startsWith("Looking")) state = "";
        });
    }

    private final Runnable hourly = new Runnable() {
        @Override
        public void run() {
            if (check()) quietly.run();
            handler.removeCallbacks(this);
            handler.postDelayed(this, EVERY_MS);
        }
    };

    private final Runnable quietly = this::quiet;

    /** By itself only while nobody is watching, and only if it won't have to ask. */
    private void quiet() {
        PowerManager p = service.getSystemService(PowerManager.class);
        if (found != null && p != null && !p.isInteractive() && keys.ready()) apply(false);
    }

    private final BroadcastReceiver screenOff = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            handler.removeCallbacks(quietly);
            handler.postDelayed(quietly, SETTLE_MS);
        }
    };

    private final Runnable farSwitch = new Runnable() {
        @Override
        public void run() {
            readSwitch();
            handler.removeCallbacks(this);
            handler.postDelayed(this, SWITCH_MS);
        }
    };

    private final BroadcastReceiver screenOn = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            handler.removeCallbacks(farSwitch);
            handler.postDelayed(farSwitch, 8_000);   // the Wi-Fi is back by then
        }
    };

    private void readSwitch() {
        try {
            String text = new String(fetch(SWITCH, 1 << 12), "UTF-8").trim(), look = new JSONObject(text).getString("look");
            android.content.SharedPreferences kept = service.getSharedPreferences("webmote", Context.MODE_PRIVATE);
            String last = kept.getString("switch", null);
            Boolean change = switched(last, text, look);
            if (!text.equals(last)) kept.edit().putString("switch", text).apply();
            if (change == null) return;
            Log.i(TAG, "switched " + look + " from afar");
            service.jarvis(change);
        } catch (IOException | JSONException | RuntimeException e) {
            // No network, or the file is being edited: next time.
        }
    }

    /** true or false to switch on or off, null to leave it. The first time the file is seen only "off" counts. */
    static Boolean switched(String last, String text, String look) {
        if (text.equals(last)) return null;
        if (look.equals("off")) return false;
        return look.equals("on") && last != null ? true : null;
    }

    // ---- looking ----------------------------------------------------------------------------------------------

    private boolean check() {
        try {
            JSONObject news = new JSONObject(new String(fetch(REPO + "latest/download/update.json", 1 << 16), "UTF-8"));
            boolean newer = false;
            for (String pkg : APPS) newer |= next(news, pkg) != null;
            found = newer ? news : null;
            state = newer ? "ready" : "";
            Log.i(TAG, newer ? "update " + news.optString("tag") : "up to date");
            return newer;
        } catch (IOException | JSONException | RuntimeException e) {
            Log.i(TAG, "no news: " + e.getClass().getSimpleName() + " " + e.getMessage());
            if (state.startsWith("Looking")) state = "Couldn't reach the updates. Try again later.";
            return false;
        }
    }

    /** The entry for an app when it is newer than the one on this TV, else null. */
    private JSONObject next(JSONObject news, String pkg) throws JSONException {
        JSONArray apps = news.getJSONArray("apps");
        for (int i = 0; i < apps.length(); i++) {
            JSONObject a = apps.getJSONObject(i);
            if (pkg.equals(a.getString("pkg")) && a.getLong("code") > version(pkg)) return a;
        }
        return null;
    }

    private long version(String pkg) {
        try {
            return service.getPackageManager().getPackageInfo(pkg, 0).getLongVersionCode();
        } catch (PackageManager.NameNotFoundException e) {
            return Long.MAX_VALUE;   // taken off this TV on purpose: don't bring it back
        }
    }

    private static HttpURLConnection open(String address) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
        c.setConnectTimeout(15_000);
        c.setReadTimeout(30_000);
        c.setRequestProperty("User-Agent", "family-tv");
        if (c.getResponseCode() != 200) {
            int code = c.getResponseCode();
            c.disconnect();
            throw new IOException("answer " + code);
        }
        return c;
    }

    private static byte[] fetch(String address, int most) throws IOException {
        HttpURLConnection c = open(address);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n; (n = in.read(buf)) > 0; ) {
                b.write(buf, 0, n);
                if (b.size() > most) throw new IOException("too big");
            }
            return b.toByteArray();
        } finally {
            c.disconnect();
        }
    }

    // ---- installing -------------------------------------------------------------------------------------------

    /** {@code asked}: someone is there to press OK, if the TV needs it. */
    private void apply(boolean asked) {
        JSONObject news = found;
        if (news == null) return;
        for (String pkg : APPS) {
            try {
                JSONObject a = next(news, pkg);
                if (a == null) continue;
                state = "Updating the TV…";
                File apk = download(news.getString("tag"), a);
                verify(apk, pkg, a.getLong("code"));
                if (keys.ready()) {
                    String said = keys.install(apk);
                    Log.i(TAG, pkg + " " + said);
                    if (!said.startsWith("Success")) throw new IOException(said);
                    if (pkg.equals(APPS[0]) && asked) service.goHome();
                } else if (asked) {
                    ask(apk);   // one at a time: the next one follows from `installed`
                    state = "Press OK on the TV to install it.";
                    return;
                } else {
                    state = "ready";
                    return;
                }
            } catch (IOException | JSONException | GeneralSecurityException | RuntimeException e) {
                Log.w(TAG, pkg, e);
                state = "The update didn't go in (" + e.getMessage() + ").";
                return;
            }
        }
        found = null;
        state = "";
    }

    private File download(String tag, JSONObject a) throws IOException, JSONException, GeneralSecurityException {
        String name = a.getString("file");
        // Only plain names: the address can't be led anywhere else.
        if (!tag.matches("[A-Za-z0-9._-]{1,40}") || !name.matches("[A-Za-z0-9_-]{1,40}\\.apk")) throw new IOException("bad name");
        File out = new File(service.getCacheDir(), "update.apk");
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        HttpURLConnection c = open(REPO + "download/" + tag + "/" + name);
        try (InputStream in = c.getInputStream(); FileOutputStream to = new FileOutputStream(out)) {
            byte[] buf = new byte[1 << 16];
            long sum = 0;
            for (int n; (n = in.read(buf)) > 0; ) {
                to.write(buf, 0, n);
                sha.update(buf, 0, n);
                if ((sum += n) > MOST_BYTES) throw new IOException("too big");
            }
        } finally {
            c.disconnect();
        }
        if (!Auth.hex(sha.digest()).equalsIgnoreCase(a.getString("sha256"))) throw new IOException("damaged download");
        return out;
    }

    /** The right app, the promised version, and signed with this app's own key. */
    private void verify(File apk, String pkg, long code) throws IOException, PackageCheck {
        PackageManager pm = service.getPackageManager();
        PackageInfo i = pm.getPackageArchiveInfo(apk.getPath(), PackageManager.GET_SIGNING_CERTIFICATES);
        if (i == null || !pkg.equals(i.packageName) || i.getLongVersionCode() != code) throw new IOException("not the app it says");
        try {
            PackageInfo me = pm.getPackageInfo(service.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);
            Set<Signature> mine = new HashSet<>(Arrays.asList(me.signingInfo.getApkContentsSigners()));
            if (i.signingInfo == null || !mine.equals(new HashSet<>(Arrays.asList(i.signingInfo.getApkContentsSigners()))))
                throw new PackageCheck("not signed with De Wet's key");
        } catch (PackageManager.NameNotFoundException e) {
            throw new IOException(e);
        }
    }

    private static final class PackageCheck extends GeneralSecurityException {
        PackageCheck(String why) {
            super(why);
        }
    }

    /** Android's own installer, which asks on the TV. */
    private void ask(File apk) throws IOException {
        PackageInstaller installer = service.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        p.setSize(apk.length());
        int id = installer.createSession(p);
        try (PackageInstaller.Session s = installer.openSession(id)) {
            try (InputStream in = new FileInputStream(apk); OutputStream to = s.openWrite("apk", 0, apk.length())) {
                byte[] buf = new byte[1 << 16];
                for (int n; (n = in.read(buf)) > 0; ) to.write(buf, 0, n);
                s.fsync(to);
            }
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            s.commit(PendingIntent.getBroadcast(service, id, new Intent(DONE).setPackage(service.getPackageName()), flags).getIntentSender());
        }
    }

    private final BroadcastReceiver installed = new BroadcastReceiver() {
        @Override
        @SuppressWarnings("deprecation")
        public void onReceive(Context c, Intent i) {
            int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent question = i.getParcelableExtra(Intent.EXTRA_INTENT);
                if (question != null) service.startActivity(question.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } else if (status == PackageInstaller.STATUS_SUCCESS) {
                apply(true);   // the other app, if it has one too
                if (found == null) service.goHome();
            } else {
                Log.w(TAG, "installer: " + i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
                state = "The update wasn't installed. Try again.";
            }
        }
    };
}
