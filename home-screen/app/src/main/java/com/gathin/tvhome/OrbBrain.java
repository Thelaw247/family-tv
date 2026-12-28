package com.gathin.tvhome;

/**
 * What the orb should be doing, from two facts Android tells any app: whether something is recording from the
 * microphone (the Assistant, after the remote's mic button) and whether something new started to talk. No Android
 * classes here, so the rules can be tested on a computer. Times are in milliseconds from any steady clock.
 */
final class OrbBrain {
    static final int REST = 0, LISTENING = 1, THINKING = 2, SPEAKING = 3;
    static final String[] NAMES = {"rest", "listening", "thinking", "speaking"};
    /** A microphone still open after this long is not a person asking something. */
    static final long LISTEN_MAX = 20_000;
    /** No answer after this long: the reply was silent, or opened on another screen. */
    static final long THINK_MAX = 8_000;
    static final long SPEAK_MAX = 60_000;
    /** Speech arrives in pieces; a gap shorter than this is still the same answer. */
    static final long SPEECH_GAP = 600;
    /** Sound this long after a question still counts as its answer. */
    static final long ANSWER_WINDOW = 12_000;

    private int state = REST;
    private long since;
    private boolean mic, voice;
    private long voiceEnded;
    private long asked = Long.MIN_VALUE / 2;

    int state() {
        return state;
    }

    private void go(int next, long now) {
        if (state == next) return;
        state = next;
        since = now;
    }

    void mic(boolean on, long now) {
        if (on == mic) return;
        mic = on;
        if (on) {
            go(LISTENING, now);
        } else if (state == LISTENING) {
            asked = now;
            go(voice ? SPEAKING : THINKING, now);
        }
    }

    void voice(boolean on, long now) {
        if (on == voice) return;
        voice = on;
        if (!on) voiceEnded = now;
        else if (state == THINKING || (state == REST && now - asked < ANSWER_WINDOW)) go(SPEAKING, now);
    }

    /** Call regularly: ends the states that nothing else ends. */
    void tick(long now) {
        long age = now - since;
        if (state == LISTENING && age > LISTEN_MAX) go(REST, now);
        else if (state == THINKING && age > THINK_MAX) go(REST, now);
        else if (state == SPEAKING && ((!voice && now - voiceEnded > SPEECH_GAP) || age > SPEAK_MAX)) go(REST, now);
    }

    void reset(long now) {
        mic = false;
        voice = false;
        asked = Long.MIN_VALUE / 2;
        go(REST, now);
    }
}
