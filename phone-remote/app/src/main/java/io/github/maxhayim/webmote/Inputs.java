package io.github.maxhayim.webmote;

import android.content.Context;
import android.content.Intent;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.Uri;
import android.provider.Settings;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** The TV's HDMI and AV inputs for the page: their names, whether something is on there, and switching to one. */
final class Inputs {
    /** The Live TV app on MediaTek sets, which shows the inputs; others are found by asking the system. */
    private static final String LIVE_TV = "com.mediatek.wwtv.tvcenter";
    /** Names the console's input ("HW7") before it was ever seen on; the home screen reads it too. */
    private static final String CONSOLE = "jarvis_console_input";

    private Inputs() {
    }

    /** [{id, name, port, on, console}], a device in place of the port it is plugged into. */
    static String json(Context c) {
        TvInputManager tim = c.getSystemService(TvInputManager.class);
        StringBuilder b = new StringBuilder("[");
        if (tim == null) return "[]";
        try {
            List<TvInputInfo> all = tim.getTvInputList();
            Set<String> replaced = new HashSet<>();
            for (TvInputInfo i : all) if (i.isPassthroughInput() && i.getParentId() != null) replaced.add(i.getParentId());
            for (TvInputInfo i : all) {
                if (!i.isPassthroughInput() || replaced.contains(i.getId())) continue;
                TvInputInfo port = i.getParentId() == null ? null : tim.getTvInputInfo(i.getParentId());
                boolean console = console(c, i);
                boolean on = console ? i.getId().equals(consoleOn)
                        : tim.getInputState(i.getId()) == TvInputManager.INPUT_STATE_CONNECTED;
                if (b.length() > 1) b.append(',');
                b.append("{\"id\":").append(Json.quote(i.getId())).append(",\"name\":").append(Json.quote(name(c, i)))
                        .append(",\"port\":").append(Json.quote(port == null ? "" : name(c, port)))
                        .append(",\"on\":").append(on).append(",\"console\":").append(console).append('}');
            }
        } catch (RuntimeException e) {
            return "[]";
        }
        return b.append(']').toString();
    }

    /**
     * The console's input while it is on, else "". The home screen says so (its SignalWatch): this TV keeps calling a
     * port connected long after the console on it went off, so the port's own state is no use.
     */
    static String consoleOn() {
        return consoleOn;
    }

    private static volatile String consoleOn = "";

    /** The home screen's word for it, taken only if the TV has that input. */
    static void consoleIs(Context c, String id) {
        String was = consoleOn;
        consoleOn = id != null && known(c, id) ? id : "";
        if (!consoleOn.isEmpty() && !consoleOn.equals(was)) {
            c.getSharedPreferences("webmote", Context.MODE_PRIVATE).edit().putString("console.port", consoleOn).apply();
        }
    }

    private static boolean console(Context c, TvInputInfo i) {
        if (name(c, i).toLowerCase(Locale.ROOT).contains("xbox")) return true;
        String last = c.getSharedPreferences("webmote", Context.MODE_PRIVATE).getString("console.port", null);
        if (last != null) return i.getId().equals(last);
        String chosen = Settings.Global.getString(c.getContentResolver(), CONSOLE);
        return chosen != null && !chosen.trim().isEmpty() && i.getId().endsWith("/" + chosen.trim());
    }

    private static boolean known(Context c, String id) {
        TvInputManager tim = c.getSystemService(TvInputManager.class);
        if (tim == null) return false;
        try {
            for (TvInputInfo i : tim.getTvInputList()) if (i.isPassthroughInput() && i.getId().equals(id)) return true;
        } catch (RuntimeException e) {
            // Not now.
        }
        return false;
    }

    private static String name(Context c, TvInputInfo i) {
        CharSequence own = i.loadCustomLabel(c);
        if (own == null || own.toString().trim().isEmpty() || own.toString().equals("null")) own = i.loadLabel(c);
        return own == null ? "Input" : own.toString().trim();
    }

    /** Switches to an input the TV has. */
    static boolean open(Context c, String id) {
        TvInputManager tim = c.getSystemService(TvInputManager.class);
        if (tim == null || id == null) return false;
        if (!known(c, id)) return false;
        Uri uri = TvContract.buildChannelUriForPassthroughInput(id);
        Intent view = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, "vnd.android.cursor.item/channel")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        for (String app : new String[]{LIVE_TV, null}) {
            try {
                c.startActivity(new Intent(view).setPackage(app));
                return true;
            } catch (RuntimeException e) {
                // Not that one: any app that shows inputs.
            }
        }
        return false;
    }
}
