package io.github.maxhayim.webmote;

/**
 * The daily allowance for YouTube Shorts. YouTube doesn't say "this is a Short", so clips of up to three minutes (its
 * own limit for Shorts) count, once they have been running back to back for {@link #SETTLE_MS}: a lone advert before
 * a film doesn't. Plain Java with no clock of its own, so it can be tested.
 */
final class ShortsRule {
    static final long LIMIT_MS = 10 * 60_000, WARN_MS = 9 * 60_000, SHORT_MS = 181_000, SETTLE_MS = 40_000;
    private static final long LONGEST_TICK_MS = 5_000;

    enum Say { NOTHING, ONE_MINUTE_LEFT, STOP }

    private long day, used, run, last = -1;
    private boolean warned;

    ShortsRule(long day, long used) {
        this.day = day;
        this.used = Math.max(0, used);
        warned = this.used >= WARN_MS;
    }

    long day() {
        return day;
    }

    long usedMs() {
        return used;
    }

    /**
     * One look at the TV. {@code now} is a clock that only goes forward, {@code today} the date as a day number,
     * {@code playing} whether YouTube is in front and playing, {@code clipMs} how long the clip is (0 or less: unknown).
     */
    Say tick(long now, long today, boolean playing, long clipMs) {
        // Only forwards: a TV that starts with its clock in 1970 doesn't hand out a new day.
        if (today > day) {
            day = today;
            used = 0;
            warned = false;
            run = Math.min(run, 0);
        }
        long passed = last < 0 ? 0 : Math.max(0, Math.min(LONGEST_TICK_MS, now - last));
        last = now;
        if (!playing || clipMs <= 0) return Say.NOTHING;
        if (clipMs > SHORT_MS) {
            run = 0;
            return Say.NOTHING;
        }
        long before = run;
        run += passed;
        if (run < SETTLE_MS) return Say.NOTHING;
        used += before < SETTLE_MS ? run : passed;
        if (used >= LIMIT_MS) return Say.STOP;
        if (used >= WARN_MS && !warned) {
            warned = true;
            return Say.ONE_MINUTE_LEFT;
        }
        return Say.NOTHING;
    }

    /** YouTube was left: the next clip starts a new run. */
    void left() {
        run = 0;
        last = -1;
    }
}
