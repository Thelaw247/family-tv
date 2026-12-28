package io.github.maxhayim.webmote;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Which apps to close for good after someone leaves them, and when. An app counts as left when Home or another app
 * takes the screen, not when the Assistant or a system panel comes up over it. Plain Java, so it can be tested.
 */
final class CloseRule {
    /** Long enough to press Home by mistake and go back; then again, for apps that start themselves up once more. */
    static final long FIRST_MS = 8_000, AGAIN_MS = 45_000;

    /** Streaming apps that may come with the TV; anything someone installed is closed as well. */
    private static final Pattern KNOWN = Pattern.compile("netflix|amazonvideo|youtube|disney|com\\.cbs\\.|bellmedia|crave"
            + "|spotify|plex|cbc|tubi|twitch|apple\\.atve|paramount|hulu|hbo|wbd|kodi|vlc|crunchyroll|dazn|sportsnet|tsn");
    /** Parts of the TV itself: its store, settings, inputs, casting, voice and home screens. */
    private static final Pattern NEVER = Pattern.compile("^(android|com\\.android\\..*|com\\.mediatek\\..*|com\\.express.*"
            + "|com\\.google\\.android\\.(gms|gsf|katniss|tts|tvlauncher|apps\\.(mediashell|tv\\..*)|marvin\\..*|inputmethod\\..*)"
            + "|com\\.gathin\\..*|com\\.dewetluus\\..*)$");

    static boolean closes(String pkg, boolean cameWithTv) {
        return !NEVER.matcher(pkg).matches() && (!cameWithTv || KNOWN.matcher(pkg).find());
    }

    private final Map<String, long[]> due = new HashMap<>();
    private String current;

    /**
     * {@code pkg} took the screen. {@code place}: Home, or an app of its own, rather than something over the top;
     * {@code closes}: whether it is one to close when it is left.
     */
    void front(String pkg, boolean place, boolean closes, long now) {
        if (!place || pkg.equals(current)) return;
        if (current != null) due.put(current, new long[]{now + FIRST_MS, now + AGAIN_MS});
        due.remove(pkg);
        current = closes ? pkg : null;
    }

    /** The apps to close now. */
    List<String> take(long now) {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, long[]> e : new ArrayList<>(due.entrySet())) {
            long[] at = e.getValue();
            if (at[0] >= 0 && now >= at[0]) {
                at[0] = -1;
                out.add(e.getKey());
            } else if (now >= at[1]) {
                due.remove(e.getKey());
                out.add(e.getKey());
            }
        }
        return out;
    }

    boolean waiting() {
        return !due.isEmpty();
    }
}
