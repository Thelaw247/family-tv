package com.gathin.tvhome;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RectF;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.media.AudioRecordingConfiguration;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.util.Log;
import android.view.Choreographer;
import android.view.View;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

/**
 * The Jarvis orb on Home. Its layers are pictures of the orb in De Wet's Jarvis hub, turned and faded here at that
 * orb's own speeds, so nothing is redrawn but a dozen textures. It rests, and while the Google Assistant is used over
 * Home it listens, thinks and speaks (OrbBrain). It reads only whether a microphone or a speech player is active,
 * which Android tells every app: it needs no permission and never hears anything, so the light while "speaking"
 * follows a made-up voice, not the real loudness.
 */
public class OrbView extends View implements Choreographer.FrameCallback {
    private static final String TAG = "TvOrb";
    private static final int SPHERE = 0, GLOW = 1, BEAM = 2, CORE = 3, ARCS_A = 4, ARCS_B = 5, OUTER = 6, DOTS = 7,
            TICKS = 8, HASH = 9, MOTES = 10, MARK = 11, COUNT = 12;
    private static final int[] ART = {R.drawable.orb_sphere, R.drawable.orb_glow, R.drawable.orb_beam,
            R.drawable.orb_core, R.drawable.orb_arcs_a, R.drawable.orb_arcs_b, R.drawable.orb_outer,
            R.drawable.orb_dots, R.drawable.orb_ticks, R.drawable.orb_hash, R.drawable.orb_motes, R.drawable.orb_mark};
    /** Each picture's width as a part of the view's. */
    private static final float[] SPAN = {0.7362f, 0.9652f, 0.9681f, 0.3681f, 0.3971f, 0.5507f, 0.5884f, 0.6580f, 0.7304f, 0.5710f, 0.9304f, 0.2957f};
    /** MediaRecorder.AudioSource.HOTWORD (a system constant): always-on listening for "Hey Google" is not a question. */
    private static final int SOURCE_HOTWORD = 1999;

    private final Bitmap[] art = new Bitmap[COUNT];
    private final float[] alpha = new float[COUNT];
    private final float[] angle = new float[COUNT];
    private final float[] extra = new float[COUNT];
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF box = new RectF();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final OrbBrain brain = new OrbBrain();
    private final AudioManager audio;

    private boolean loading, running;
    private int shown = -1;
    private long lastFrame, wokeAt = -10_000, nightCheckedAt;
    private float seconds, level;
    private boolean night, skip;
    private long awakeUntil;
    /** Sound players other than beeps already going when the question started: music, not the answer. */
    private int playersBefore, playersNow;

    public OrbView(Context context, AttributeSet attrs) {
        super(context, attrs);
        audio = context.getSystemService(AudioManager.class);
        setFocusable(false);
    }

    // ---- the games console (ConsoleMode) --------------------------------------------------------------------

    private float wind, green, emblem;
    private ColorMatrixColorFilter tint;
    private Bitmap ownEmblem;
    private boolean solidEmblem;
    private Path pad, buttons;
    private PathMeasure trace;
    private final Path traced = new Path();
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);

    /** The owner's own picture for the middle of the orb, or null for the drawn controller. */
    void emblem(Bitmap own) {
        ownEmblem = own;
        solidEmblem = own != null && own.getWidth() > 2 && own.getHeight() > 2 && !clear(own, 1, 1)
                && !clear(own, own.getWidth() - 2, 1) && !clear(own, 1, own.getHeight() - 2)
                && !clear(own, own.getWidth() - 2, own.getHeight() - 2);
    }

    private static boolean clear(Bitmap b, int x, int y) {
        return b.getPixel(x, y) >>> 24 <= 200;
    }

    /** The light as it wakes, once more. */
    void flash() {
        wokeAt = SystemClock.uptimeMillis();
        awakeUntil = wokeAt + 12_000;
    }

    /** wind: how hard it is spun up, 1 forwards to -1 back; green: from clay to green; emblem: from the word to the emblem. */
    void console(float wind, float green, float emblem) {
        this.wind = wind;
        this.emblem = emblem;
        if (green != this.green) {
            this.green = green;
            tint = green <= 0f ? null : new ColorMatrixColorFilter(new ColorMatrix(greener(green)));
        }
    }

    /** The clay light turned green by an amount: red becomes green, and green and blue make a little red. */
    static float[] greener(float g) {
        float k = 1f - g;
        return new float[]{
                k, 0.35f * g, 0.35f * g, 0, 0,
                g, k, 0, 0, 0,
                0, 0, k + 0.6f * g, 0, 0,
                0, 0, 0, 1, 0};
    }

    private void drawEmblem(Canvas canvas) {
        float cx = getWidth() / 2f, cy = getHeight() / 2f, half = getWidth() * SPAN[CORE] * 0.5f;
        float in = ConsoleShow.out(ConsoleShow.part(emblem, 0f, 0.7f));
        if (ownEmblem != null) {
            // The picture opens from its middle, a little large, and settles as the light passes.
            // One with its own background fills the circle; a cut-out sits inside it.
            float unit = getWidth() / 690f, size = (solidEmblem ? 104f : 84f) * unit * (1.35f - 0.35f * in);
            float ratio = ownEmblem.getWidth() / (float) Math.max(1, ownEmblem.getHeight());
            boolean across = solidEmblem ? ratio < 1f : ratio >= 1f;
            float w = across ? size : size * ratio, h = across ? size / ratio : size;
            canvas.save();
            traced.rewind();
            traced.addCircle(cx, cy, (solidEmblem ? 104f : 114f) * unit * in, Path.Direction.CW);
            canvas.clipPath(traced);
            box.set(cx - w, cy - h, cx + w, cy + h);
            paint.setColorFilter(null);
            paint.setAlpha(Math.round(255 * in));
            canvas.drawBitmap(ownEmblem, null, box, paint);
            canvas.restore();
            return;
        }
        if (pad == null) makePad();
        float scale = half * 1.25f / 100f;
        canvas.save();
        canvas.translate(cx - 50f * scale, cy - 43f * scale);
        canvas.scale(scale, scale);
        // A line of light draws the outline, then the controller fills in behind it.
        float drawn = ConsoleShow.part(emblem, 0f, 0.62f), fill = ConsoleShow.part(emblem, 0.55f, 0.45f);
        ink.setStyle(Paint.Style.FILL);
        ink.setColor(Math.round(60 * fill) << 24 | 0x4DFF88);
        canvas.drawPath(pad, ink);
        ink.setColor(Math.round(255 * fill) << 24 | 0xD8FFE4);
        canvas.drawPath(buttons, ink);
        traced.rewind();
        trace.getSegment(0f, trace.getLength() * ConsoleShow.smooth(drawn), traced, true);
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeCap(Paint.Cap.ROUND);
        ink.setStrokeWidth(7f);
        ink.setColor(0x404DFF88);
        canvas.drawPath(traced, ink);
        ink.setStrokeWidth(2.6f);
        ink.setColor(0xFFD8FFE4);
        canvas.drawPath(traced, ink);
        canvas.restore();
    }

    /** A plain games controller, 100 units wide. */
    private void makePad() {
        pad = new Path();
        pad.moveTo(50f, 20f);
        pad.lineTo(72f, 20f);
        pad.cubicTo(81f, 20f, 86f, 26f, 88f, 35f);
        pad.lineTo(94f, 58f);
        pad.cubicTo(96f, 68f, 85f, 73f, 78f, 65f);
        pad.lineTo(69f, 55f);
        pad.lineTo(31f, 55f);
        pad.lineTo(22f, 65f);
        pad.cubicTo(15f, 73f, 4f, 68f, 6f, 58f);
        pad.lineTo(12f, 35f);
        pad.cubicTo(14f, 26f, 19f, 20f, 28f, 20f);
        pad.close();
        trace = new PathMeasure(pad, false);
        buttons = new Path();
        buttons.addRoundRect(24f, 34.5f, 40f, 39.5f, 1.5f, 1.5f, Path.Direction.CW);
        buttons.addRoundRect(29.5f, 29f, 34.5f, 45f, 1.5f, 1.5f, Path.Direction.CW);
        buttons.addCircle(63f, 41f, 3.6f, Path.Direction.CW);
        buttons.addCircle(73f, 33f, 3.6f, Path.Direction.CW);
    }

    // ---- what the Assistant is doing ------------------------------------------------------------------------

    private final AudioManager.AudioRecordingCallback micWatch = new AudioManager.AudioRecordingCallback() {
        @Override
        public void onRecordingConfigChanged(List<AudioRecordingConfiguration> configs) {
            readMic(configs);
        }
    };

    private final AudioManager.AudioPlaybackCallback voiceWatch = new AudioManager.AudioPlaybackCallback() {
        @Override
        public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> configs) {
            readVoice(configs);
        }
    };

    private void readMic(List<AudioRecordingConfiguration> configs) {
        boolean open = false;
        for (AudioRecordingConfiguration c : configs) if (c.getClientAudioSource() != SOURCE_HOTWORD) open = true;
        if (open && brain.state() != OrbBrain.LISTENING) playersBefore = playersNow;
        brain.mic(open, SystemClock.uptimeMillis());
    }

    private void readVoice(List<AudioPlaybackConfiguration> configs) {
        int players = 0;
        boolean speech = false;
        for (AudioPlaybackConfiguration c : configs) {
            AudioAttributes a = c.getAudioAttributes();
            if (a.getUsage() == AudioAttributes.USAGE_ASSISTANCE_SONIFICATION
                    || a.getContentType() == AudioAttributes.CONTENT_TYPE_SONIFICATION) continue;
            players++;
            if (a.getUsage() == AudioAttributes.USAGE_ASSISTANT
                    || a.getContentType() == AudioAttributes.CONTENT_TYPE_SPEECH) speech = true;
        }
        playersNow = players;
        brain.voice(speech || players > playersBefore, SystemClock.uptimeMillis());
    }

    // ---- on screen or not -----------------------------------------------------------------------------------

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        load();
        update(getWindowVisibility() == VISIBLE);
    }

    @Override
    protected void onDetachedFromWindow() {
        update(false);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        update(visibility == VISIBLE && isAttachedToWindow());
    }

    private void update(boolean on) {
        if (on == running) return;
        running = on;
        if (on) {
            brain.reset(SystemClock.uptimeMillis());
            nightCheckedAt = 0;
            lastFrame = 0;
            if (audio != null) {
                playersBefore = Integer.MAX_VALUE;   // whatever plays already is not an answer
                audio.registerAudioPlaybackCallback(voiceWatch, handler);
                audio.registerAudioRecordingCallback(micWatch, handler);
                readVoice(audio.getActivePlaybackConfigurations());
                playersBefore = playersNow;
                readMic(audio.getActiveRecordingConfigurations());
            }
            Choreographer.getInstance().postFrameCallback(this);
        } else {
            Choreographer.getInstance().removeFrameCallback(this);
            if (audio != null) {
                audio.unregisterAudioPlaybackCallback(voiceWatch);
                audio.unregisterAudioRecordingCallback(micWatch);
            }
        }
    }

    private void load() {
        if (loading) return;
        loading = true;
        new Thread(() -> {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inScaled = false;
            Bitmap[] read = new Bitmap[COUNT];
            for (int i = 0; i < COUNT; i++) read[i] = BitmapFactory.decodeResource(getResources(), ART[i], o);
            handler.post(() -> {
                System.arraycopy(read, 0, art, 0, COUNT);
                invalidate();
            });
        }, "orb-art").start();
    }

    // ---- motion ---------------------------------------------------------------------------------------------

    @Override
    public void doFrame(long nanos) {
        if (!running) return;
        Choreographer.getInstance().postFrameCallback(this);
        long now = SystemClock.uptimeMillis();
        brain.tick(now);
        int state = brain.state();
        if (state != shown) {
            Log.i(TAG, OrbBrain.NAMES[state]);
            if (state == OrbBrain.LISTENING) wokeAt = now;
            shown = state;
            skip = false;
        }
        // At rest everything turns slowly: every second frame is enough, and leaves the TV's chip alone.
        if (state == OrbBrain.REST && now - wokeAt > 1_000 && wind == 0f && (emblem <= 0f || emblem >= 1f)) {
            skip = !skip;
            if (skip) return;
        }
        if (now - nightCheckedAt > 60_000 || nightCheckedAt == 0) {
            nightCheckedAt = now;
            night = isNight();
        }
        float dt = lastFrame == 0 ? 1f : Math.min(0.1f, (now - lastFrame) / 1000f);
        boolean still = !ValueAnimator.areAnimatorsEnabled();
        lastFrame = now;
        step(state, night && now > awakeUntil, still ? 1f : dt, still);
        invalidate();
    }

    /** One step of the orb's motion; the numbers are the hub's (ui/components/orb/orb.js and orb.css). */
    private void step(int state, boolean asleep, float dt, boolean still) {
        seconds += dt;
        boolean listening = state == OrbBrain.LISTENING, thinking = state == OrbBrain.THINKING;
        boolean speaking = state == OrbBrain.SPEAKING, standby = state == OrbBrain.REST && asleep && green < 0.1f && wind == 0f;
        float want = speaking ? voiceLike(seconds) : listening ? 0.45f + 0.15f * wave(seconds, 0.9f) : 0f;
        level += (want - level) * ease(dt, want > level ? 0.05f : 0.18f);

        fade(SPHERE, standby ? 1f : 0f, dt);
        fade(GLOW, standby ? 0f : thinking ? 0.55f + 0.25f * wave(seconds, 0.8f) : listening || speaking ? 0.42f
                : 0.44f + 0.06f * wave(seconds, 0.12f), dt);
        // With the console on the orb keeps a low, slow light of its own.
        float idleBeam = Math.max(Math.abs(wind), green * (0.42f + 0.16f * wave(seconds, 0.22f)));
        fade(BEAM, speaking ? 0.55f + 0.45f * level : listening ? 0.6f + 0.35f * level : idleBeam, dt);
        fade(CORE, standby ? 0f : 1f, dt);
        for (int i = ARCS_A; i <= TICKS; i++) fade(i, standby ? 0f : 1f, dt);
        fade(HASH, standby ? 0f : speaking ? 0.45f + 0.55f * level : thinking ? 0.6f : listening ? 0.8f : 0.45f, dt);
        fade(MOTES, 0.55f + 0.35f * wave(seconds, 0.18f), dt);
        alpha[MARK] = Math.max(0f, 1f - 2.5f * emblem);
        if (still) return;

        boolean busy = thinking || speaking;
        spin(ARCS_A, 20f, 520f * wind + (busy ? 30f : 0f), dt);
        spin(ARCS_B, -12f, -380f * wind - (busy ? 18f : 0f), dt);
        spin(OUTER, 6f, 260f * wind - (speaking ? 20f + 200f * level : 0f), dt);
        spin(DOTS, -8f, -200f * wind + (speaking ? -(12f + 120f * level) : thinking ? 40f : 0f), dt);
        spin(SPHERE, 5f, 0f, dt);
    }

    private void spin(int layer, float base, float want, float dt) {
        extra[layer] += (want - extra[layer]) * ease(dt, 0.35f);
        angle[layer] = (angle[layer] + (base + extra[layer]) * dt) % 360f;
    }

    private void fade(int layer, float want, float dt) {
        alpha[layer] += (want - alpha[layer]) * ease(dt, want > alpha[layer] ? 0.1f : 0.35f);
    }

    /** The share of the way to go in dt seconds, for a time constant in seconds. */
    private static float ease(float dt, float time) {
        return 1f - (float) Math.exp(-dt / time);
    }

    /** 0..1, slowly up and down. */
    private static float wave(float t, float perSecond) {
        return 0.5f + 0.5f * (float) Math.sin(t * perSecond * 2 * Math.PI);
    }

    /** A loudness that moves the way speech does: syllables, inside phrases, with short breaths. */
    private static float voiceLike(float t) {
        float syllable = (float) Math.abs(Math.sin(t * 9.7f) * 0.7f + Math.sin(t * 15.3f + 1.1f) * 0.3f);
        float phrase = 0.65f + 0.35f * (float) Math.sin(t * 1.9f) * (float) Math.sin(t * 0.83f + 0.6f);
        return Math.max(0.08f, Math.min(1f, syllable * phrase * 1.25f));
    }

    private boolean isNight() {
        ZoneId zone = ZoneId.systemDefault();
        int[] sun = WallpaperMood.sun(LocalDate.now(zone), getResources().getString(R.string.latitude),
                getResources().getString(R.string.longitude), zone);
        LocalTime time = LocalTime.now(zone);
        return WallpaperMood.NIGHT.equals(
                WallpaperMood.timeOfDay(time.getHour() * 60 + time.getMinute(), sun[0], sun[1]));
    }

    // ---- drawing --------------------------------------------------------------------------------------------

    @Override
    protected void onDraw(Canvas canvas) {
        long woke = SystemClock.uptimeMillis() - wokeAt;
        float rings = (0.86f + 0.14f * alpha[CORE]) * (1f - 0.1f * Math.abs(wind));   // the rings close in a little around the sleeping sphere
        for (int i = 0; i < COUNT; i++) {
            float size = i == SPHERE || i == MARK || i == MOTES || i == CORE ? 1f : rings;
            if (i == DOTS && woke < 250) size *= 1f - 0.07f * (float) Math.sin(Math.PI * woke / 250f);
            layer(canvas, i, alpha[i], size);
        }
        if (emblem > 0f) drawEmblem(canvas);
        // The flash as it wakes: the beam once more, swelling as it goes.
        if (woke < 420) {
            float p = woke / 420f;
            layer(canvas, BEAM, p < 0.18f ? p / 0.18f : 1f - (p - 0.18f) / 0.82f, 0.98f + 0.09f * p);
        }
    }

    private void layer(Canvas canvas, int i, float a, float size) {
        Bitmap picture = art[i];
        if (picture == null || a < 0.004f) return;
        float cx = getWidth() / 2f, cy = getHeight() / 2f, half = getWidth() * SPAN[i] * size / 2f;
        box.set(cx - half, cy - half, cx + half, cy + half);
        paint.setAlpha(Math.round(255 * Math.min(1f, a)));
        paint.setColorFilter(i <= BEAM || i == TICKS ? tint : null);
        if (angle[i] == 0f) {
            canvas.drawBitmap(picture, null, box, paint);
        } else {
            canvas.save();
            canvas.rotate(angle[i], cx, cy);
            canvas.drawBitmap(picture, null, box, paint);
            canvas.restore();
        }
    }
}
