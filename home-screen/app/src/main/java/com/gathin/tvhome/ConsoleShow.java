package com.gathin.tvhome;

/**
 * The console's show as numbers: what every part of it looks like t seconds in. The same timeline as the preview De Wet
 * signed off (orb-preview.html). Plain Java, so it can be compared with it.
 */
final class ConsoleShow {
    static final float OPEN = 3.27f, CLOSE = 2.7f;

    /** front: how far the infection has got (0 the orb, 1 everywhere); act: how much it squirms. */
    float front = -1f, act, wind, green, emblem, drip, button;
    boolean flash;

    void open(float t) {
        float charge = part(t, 0f, 0.2f), x = part(t, 0.15f, 2.25f);
        front = x > 0f ? 0.02f + 1.3f * x * (0.5f + 0.5f * x) : -1f;
        act = 1f - smooth(part(t, 2.27f, 0.9f));
        wind = charge < 1f ? charge * charge : 1f - part(t, 0.2f, 1f);
        green = smooth(part(t, 0f, 0.4f));
        emblem = part(t, 0.72f, 1.15f);
        drip = part(t, 2.02f, 0.5f);
        button = part(t, 2.52f, 0.6f);
        flash = false;
    }

    void close(float t) {
        button = 1f - part(t, 0f, 0.28f);
        drip = 1f - part(t, 0.28f, 0.32f);
        emblem = 1f - part(t, 0.3f, 0.5f);
        float x = part(t, 0.35f, 1.65f), suck = part(t, 1.1f, 0.95f);
        front = 1.2f - 1.3f * (x * x * (3f - 2f * x) * 0.6f + x * 0.4f);
        act = 1f;
        wind = suck < 1f ? -0.8f * suck * suck : -0.8f * (1f - part(t, 2.05f, 0.5f));
        green = 1f - smooth(part(t, 1.55f, 0.45f));
        flash = t >= 2.02f;
    }

    void end(boolean on) {
        front = on ? 1.3f : -1f;
        act = wind = 0f;
        green = emblem = drip = button = on ? 1f : 0f;
    }

    /** How far through a part that starts at `from` and lasts `length` seconds, 0 to 1. */
    static float part(float t, float from, float length) {
        return Math.max(0f, Math.min(1f, (t - from) / length));
    }

    static float smooth(float p) {
        return p * p * (3f - 2f * p);
    }

    /** Fast, then settling. */
    static float out(float p) {
        float q = 1f - p;
        return 1f - q * q * q;
    }

    /** Settles after going a little past. */
    static float back(float p) {
        float q = p - 1f;
        return 1f + 2.4f * q * q * q + 1.4f * q * q;
    }
}
