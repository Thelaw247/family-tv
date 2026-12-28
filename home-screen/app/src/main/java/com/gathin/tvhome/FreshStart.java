package com.gathin.tvhome;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

import java.util.regex.Pattern;

/**
 * Whether a tile opens its app afresh instead of where it was left. The same apps that the phone remote (its CloseRule)
 * closes once they are left: anything installed, and the streaming apps that came with the TV.
 */
final class FreshStart {
    private static final Pattern KNOWN = Pattern.compile("netflix|amazonvideo|youtube|disney|com\\.cbs\\.|bellmedia|crave"
            + "|spotify|plex|cbc|tubi|twitch|apple\\.atve|paramount|hulu|hbo|wbd|kodi|vlc|crunchyroll|dazn|sportsnet|tsn");
    private static final Pattern NEVER = Pattern.compile("^(android|com\\.android\\..*|com\\.mediatek\\..*|com\\.express.*"
            + "|com\\.google\\.android\\.(gms|gsf|katniss|tts|tvlauncher|apps\\.(mediashell|tv\\..*)|marvin\\..*|inputmethod\\..*)"
            + "|com\\.gathin\\..*|com\\.dewetluus\\..*)$");

    private FreshStart() {
    }

    static boolean wanted(Context c, String pkg) {
        if (pkg == null || NEVER.matcher(pkg).matches()) return false;
        try {
            ApplicationInfo a = c.getPackageManager().getApplicationInfo(pkg, 0);
            boolean system = (a.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
            return !system || KNOWN.matcher(pkg).find();
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }
}
