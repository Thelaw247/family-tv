package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES30;
import android.opengl.GLUtils;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.util.Log;
import android.view.TextureView;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The infection, drawn by the graphics chip. Two baked pictures say when each spot is taken over and where the veins
 * are; everything about a spot that never changes is worked out from them once (takeover_bake.glsl). Each frame is then
 * drawn in two passes: how the goo looks, small (takeover_field.glsl), and the sharp parts, large (takeover_paint.glsl):
 * the screen before and after, the edge between them, the veins. Afterwards it is see-through and only lights the veins
 * (takeover_glow.glsl). How small and how large is timed once on this TV, so that it keeps up with the screen.
 */
public class TakeoverView extends TextureView implements TextureView.SurfaceTextureListener {
    private static final int MAP_W = 960, MAP_H = 540, NOISE = 256;
    private static final float MAP_MAX = 1.1f;
    /** Texture units: the screen before and after, the maps, the first pass's two, the baked two, the veins' light. */
    private static final String[] TEXTURES = {"A", "B", "T", "V", "N", "E", "F", "G", "H", "L"};
    private static final int E = 5, G = 7, L = 9, LIGHTS = 512;
    /** What to try, best first: the surface as a part of the screen, and the first pass as a part of 1920 by 1080. */
    private static final float[][] SIZES = {{1f, 0.3f}, {1f, 0.25f}, {0.8334f, 0.25f}, {0.6667f, 0.25f}, {0.6667f, 0.2f}, {0.5f, 0.2f}};
    /** What this may take of each sixtieth of a second; the orb and the screen itself need the rest. */
    private static final float BUDGET_MS = 9.5f;

    // Read once, off the main thread, and kept while the console is on.
    private FloatBuffer times;
    private ByteBuffer veins, noise;
    private int veinsW, veinsH;
    private String bake, field, paint, glow;

    private HandlerThread thread;
    private Handler gl;
    private Runnable ready, failed;
    /** The chip has a surface and the maps, and can be used again without a new one. */
    private boolean alive;
    private final AtomicBoolean queued = new AtomicBoolean();
    private volatile float front, dir = 1f, act;
    private volatile boolean steady = true, covering;
    private final long started = SystemClock.uptimeMillis();

    // The drawing thread's own.
    private EGLDisplay display = EGL14.EGL_NO_DISPLAY;
    private EGLContext context = EGL14.EGL_NO_CONTEXT;
    private EGLSurface surface = EGL14.EGL_NO_SURFACE;
    private EGLConfig config;
    private int fieldW, fieldH, fieldFrame;
    private Pass fieldPass, paintPass, glowPass;
    private final FloatBuffer lights = ByteBuffer.allocateDirect(LIGHTS * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
    private volatile boolean swapped;
    private static float[] size;   // one of SIZES, timed once

    private static final class Pass {
        int program;
        final int[] at = new int[5];
    }

    public TakeoverView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOpaque(false);
        setSurfaceTextureListener(this);
    }

    // ---- the maps ----------------------------------------------------------------------------------------------

    /** Reads the maps; off the main thread. */
    void load() throws java.io.IOException {
        if (paint != null) return;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inScaled = false;
        o.inPremultiplied = false;
        Bitmap when = BitmapFactory.decodeResource(getResources(), R.drawable.takeover_when, o);
        int[] row = new int[MAP_W * MAP_H];
        when.getPixels(row, 0, MAP_W, 0, 0, MAP_W, MAP_H);
        FloatBuffer t = ByteBuffer.allocateDirect(row.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        for (int p : row) t.put((p >> 8 & 0xFFFF) / 65535f * MAP_MAX);   // red: the high byte, green: the low one
        t.position(0);
        when.recycle();

        Bitmap v = BitmapFactory.decodeResource(getResources(), R.drawable.takeover_veins, o);
        veinsW = v.getWidth();
        veinsH = v.getHeight();
        ByteBuffer bytes = ByteBuffer.allocateDirect(veinsW * veinsH);
        int[] line = new int[veinsW];
        byte[] grey = new byte[veinsW];
        for (int y = 0; y < veinsH; y++) {
            v.getPixels(line, 0, veinsW, 0, y, veinsW, 1);
            for (int x = 0; x < veinsW; x++) grey[x] = (byte) (line[x] >> 8);
            bytes.put(grey);
        }
        bytes.position(0);
        v.recycle();

        times = t;
        veins = bytes;
        noise = noise();
        bake = text(R.raw.takeover_bake);
        glow = text(R.raw.takeover_glow);
        field = text(R.raw.takeover_field);
        paint = text(R.raw.takeover_paint);
    }

    private String text(int id) throws java.io.IOException {
        try (InputStream in = getResources().openRawResource(id)) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
            return new String(b.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    boolean loaded() {
        return paint != null;
    }

    /** When a spot (0 to 1 across and down) is taken over. */
    float when(float x, float y) {
        FloatBuffer t = times;
        if (t == null) return 2f;
        int i = Math.min(MAP_H - 1, (int) (y * MAP_H)) * MAP_W + Math.min(MAP_W - 1, (int) (x * MAP_W));
        return t.get(i);
    }

    /** Smooth noise that repeats without a seam: the preview's, number for number. */
    static ByteBuffer noise() {
        ByteBuffer out = ByteBuffer.allocateDirect(NOISE * NOISE * 2);
        long seed = 11;
        for (int channel = 0; channel < 2; channel++) {
            float[] sum = new float[NOISE * NOISE];
            double strength = 0.5;
            for (int octave = 0, cells = 8; octave < 4; octave++, cells *= 2, strength *= 0.55) {
                float[] grid = new float[cells * cells];
                for (int i = 0; i < grid.length; i++) {
                    seed = seed * 16807 % 2147483647L;
                    grid[i] = (float) (seed / 2147483647.0);
                }
                for (int y = 0; y < NOISE; y++) {
                    for (int x = 0; x < NOISE; x++) {
                        double a = x / (double) NOISE * cells, b = y / (double) NOISE * cells;
                        int i = (int) a, j = (int) b;
                        double u = a - i, w = b - j;
                        u = u * u * (3 - 2 * u);
                        w = w * w * (3 - 2 * w);
                        int i1 = (i + 1) % cells, j1 = (j + 1) % cells;
                        sum[y * NOISE + x] += (float) (strength * ((grid[j * cells + i] * (1 - u) + grid[j * cells + i1] * u) * (1 - w)
                                + (grid[j1 * cells + i] * (1 - u) + grid[j1 * cells + i1] * u) * w));
                    }
                }
            }
            float low = 9, high = -9;
            for (float f : sum) {
                low = Math.min(low, f);
                high = Math.max(high, f);
            }
            for (int i = 0; i < sum.length; i++) out.put(2 * i + channel, (byte) (int) (255 * (sum[i] - low) / (high - low)));
        }
        return out;
    }

    // ---- from the main thread ----------------------------------------------------------------------------------

    /** Calls back on the main thread once the chip is ready to draw, or once it is clear that it won't be. */
    void open(Runnable ready, Runnable failed) {
        this.ready = ready;
        this.failed = failed;
        covering = false;
        setAlpha(1f);
        setVisibility(VISIBLE);
        if (alive) {
            this.ready = null;
            post(ready);
        }
    }

    /** Gets everything ready out of sight, so the show can start the moment it is wanted. */
    void warm() {
        if (alive || !loaded()) return;
        open(() -> setAlpha(0f), () -> { });
    }

    /** The screen before and after, for the show. */
    void pictures(Bitmap before, Bitmap after, Runnable done) {
        Handler h = gl;
        if (h == null) return;
        h.post(() -> {
            if (!guard("pictures", () -> {
                upload(0, before);
                upload(1, after);
            })) return;
            post(done);
        });
    }

    /** One moment of the show. */
    void moment(float front, float dir, float act) {
        this.front = front;
        this.dir = dir;
        this.act = act;
        steady = false;
        if (!isOpaque() && covering) setOpaque(true);   // nothing shows through it now, so nothing needs mixing
        draw();
    }

    /** Over the live screen from now on: the light running in the veins, or nothing. */
    void settle(boolean on) {
        steady = true;
        covering = swapped = false;
        setOpaque(false);
        act = 0f;
        front = on ? 1.3f : -1f;
        draw();
        Handler h = gl;
        if (h != null) h.post(() -> guard("free", () -> {
            upload(0, Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888));
            upload(1, Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888));
        }));
    }

    void draw() {
        Handler h = gl;
        if (h != null && queued.compareAndSet(false, true)) h.post(this::render);
    }

    /** Whether the show is really on the screen yet, so what is behind it can change unseen. */
    boolean covering() {
        return covering;
    }

    void close() {
        settle(false);   // or the last picture would show for a moment next time
        ready = failed = null;
        setAlpha(0f);   // kept, for next time
    }

    // ---- the surface --------------------------------------------------------------------------------------------

    @Override
    public void onSurfaceTextureAvailable(SurfaceTexture texture, int w, int h) {
        if (paint == null) return;
        thread = new HandlerThread("takeover", android.os.Process.THREAD_PRIORITY_DISPLAY);
        thread.start();
        gl = new Handler(thread.getLooper());
        queued.set(false);
        Handler mine = gl;
        mine.post(() -> {
            if (!guard("start", () -> start(texture, w, h))) return;
            Log.i(ConsoleMode.TAG, "takeover ready");
            post(() -> {
                if (gl != mine) return;
                alive = true;
                Runnable r = ready;
                ready = null;
                if (r != null) r.run();
            });
        });
    }

    @Override
    public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
        Handler h = gl;
        HandlerThread t = thread;
        gl = null;
        thread = null;
        alive = false;
        covering = false;
        if (h == null) return true;
        h.post(() -> {
            finish();
            texture.release();
            t.quitSafely();
        });
        return false;   // released above, once nothing draws to it
    }

    @Override
    public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int w, int h) {
    }

    @Override
    public void onSurfaceTextureUpdated(SurfaceTexture texture) {
        if (!steady && swapped) covering = true;
    }

    // ---- the drawing thread ---------------------------------------------------------------------------------------

    private interface Work {
        void run();
    }

    private boolean guard(String what, Work work) {
        try {
            work.run();
            int error = GLES30.glGetError();
            if (error != 0) throw new IllegalStateException("gl error " + error);
            return true;
        } catch (RuntimeException | OutOfMemoryError e) {
            Log.w(ConsoleMode.TAG, "takeover: " + what, e);
            post(() -> {
                Runnable f = failed;
                ready = failed = null;
                if (f != null) f.run();
            });
            return false;
        }
    }

    private void start(SurfaceTexture texture, int w, int h) {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] version = new int[2], count = new int[1];
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) throw new IllegalStateException("egl");
        EGLConfig[] found = new EGLConfig[1];
        int[] want = {EGL14.EGL_RENDERABLE_TYPE, 0x40 /* ES 3 */, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_NONE};
        if (!EGL14.eglChooseConfig(display, want, 0, found, 0, 1, count, 0) || count[0] == 0) throw new IllegalStateException("no config");
        config = found[0];
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT,
                new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE}, 0);
        if (context == EGL14.EGL_NO_CONTEXT) throw new IllegalStateException("no ES 3");
        surface(texture);
        fieldPass = program(field);
        paintPass = program(paint);
        glowPass = program(glow);
        FloatBuffer corners = ByteBuffer.allocateDirect(24).order(ByteOrder.nativeOrder()).asFloatBuffer();
        corners.put(new float[]{-1, -1, 3, -1, -1, 3}).position(0);
        int[] made = new int[TEXTURES.length];
        GLES30.glGenBuffers(1, made, 0);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, made[0]);
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, 24, corners, GLES30.GL_STATIC_DRAW);
        GLES30.glEnableVertexAttribArray(0);
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0);
        GLES30.glGenTextures(made.length, made, 0);
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1);
        for (int i = 0; i < made.length; i++) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + i);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, made[i]);
            int wrap = i == 4 ? GLES30.GL_REPEAT : GLES30.GL_CLAMP_TO_EDGE;
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, wrap);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, wrap);
        }
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + 2);
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_R16F, MAP_W, MAP_H, 0, GLES30.GL_RED, GLES30.GL_FLOAT, times);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + 3);
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_R8, veinsW, veinsH, 0, GLES30.GL_RED, GLES30.GL_UNSIGNED_BYTE, veins);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + 4);
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RG8, NOISE, NOISE, 0, GLES30.GL_RG, GLES30.GL_UNSIGNED_BYTE, noise);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + L);
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_R16F, LIGHTS, 1, 0, GLES30.GL_RED, GLES30.GL_FLOAT, null);

        Pass once = program(bake);
        int[] frame = {frame(0, G, MAP_W, MAP_H, GLES30.GL_RGBA16F, made)};
        pass(once, MAP_W, MAP_H, 0f, 1f, 0f, 0f);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        GLES30.glDeleteFramebuffers(1, frame, 0);
        GLES30.glDeleteProgram(once.program);

        small = made;
        fieldFrame = 0;
        if (size == null) measure();
        sized(size[1]);
        // Each pass once, unseen: a chip finishes preparing a program the first time it is used, and that takes a moment.
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fieldFrame);
        for (float way = -1f; way <= 1f; way += 2f) {
            pass(fieldPass, fieldW, fieldH, 0.6f, way, 0f, 1f);
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        for (float way = -1f; way <= 1f; way += 2f) pass(paintPass, 64, 64, 0.6f, way, 0f, 1f);
        pass(glowPass, 64, 64, 1.3f, 1f, 0f, 0f);
        GLES30.glFinish();
        if (size[0] < 1f) {
            // The surface is made anew at its own size, so there is never a frame of one size shown at another.
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            EGL14.eglDestroySurface(display, surface);
            texture.setDefaultBufferSize(Math.round(w * size[0]), Math.round(h * size[0]));
            surface(texture);
        }
        render();   // see-through until there is something to show
    }

    private int[] small;

    private void surface(SurfaceTexture texture) {
        surface = EGL14.eglCreateWindowSurface(display, config, texture, new int[]{EGL14.EGL_NONE}, 0);
        if (surface == EGL14.EGL_NO_SURFACE || !EGL14.eglMakeCurrent(display, surface, surface, context))
            throw new IllegalStateException("no surface");
    }

    private static Pass program(String source) {
        Pass made = new Pass();
        int p = made.program = GLES30.glCreateProgram();
        attach(p, GLES30.GL_VERTEX_SHADER, "#version 300 es\nin vec2 p;void main(){gl_Position=vec4(p,0.,1.);}");
        attach(p, GLES30.GL_FRAGMENT_SHADER, source);
        GLES30.glBindAttribLocation(p, 0, "p");
        GLES30.glLinkProgram(p);
        int[] ok = new int[1];
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) throw new IllegalStateException(GLES30.glGetProgramInfoLog(p));
        GLES30.glUseProgram(p);
        String[] names = {"front", "dir", "time", "act", "res"};
        for (int i = 0; i < names.length; i++) made.at[i] = GLES30.glGetUniformLocation(p, names[i]);
        for (int i = 0; i < TEXTURES.length; i++) GLES30.glUniform1i(GLES30.glGetUniformLocation(p, TEXTURES[i]), i);
        return made;
    }

    /** Two pictures to draw into, on the texture units from `unit` on; `frame` 0 makes a new one. */
    private static int frame(int frame, int unit, int w, int h, int first, int[] textures) {
        int[] made = {frame};
        if (frame == 0) GLES30.glGenFramebuffers(1, made, 0);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, made[0]);
        int[] to = {GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_COLOR_ATTACHMENT0 + 1};
        for (int i = 0; i < 2; i++) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit + i);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, textures[unit + i]);
            boolean bytes = i == 0 && first == GLES30.GL_RGBA8;
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, bytes ? GLES30.GL_RGBA8 : GLES30.GL_RGBA16F, w, h, 0, GLES30.GL_RGBA,
                    bytes ? GLES30.GL_UNSIGNED_BYTE : GLES30.GL_HALF_FLOAT, null);
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, to[i], GLES30.GL_TEXTURE_2D, textures[unit + i], 0);
        }
        GLES30.glDrawBuffers(2, to, 0);
        if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE)
            throw new IllegalStateException("no small pictures");
        return made[0];
    }

    private void sized(float part) {
        fieldW = Math.round(1920 * part);
        fieldH = Math.round(1080 * part);
        fieldFrame = frame(fieldFrame, E, fieldW, fieldH, GLES30.GL_RGBA8, small);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
    }

    private static void attach(int program, int type, String source) {
        int s = GLES30.glCreateShader(type);
        GLES30.glShaderSource(s, source);
        GLES30.glCompileShader(s);
        int[] ok = new int[1];
        GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) throw new IllegalStateException(GLES30.glGetShaderInfoLog(s));
        GLES30.glAttachShader(program, s);
    }

    private void upload(int unit, Bitmap picture) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit);
        // They come straight from the chip: brought over here, so the home screen never waits for it.
        Bitmap plain = picture.getConfig() == Bitmap.Config.HARDWARE ? picture.copy(Bitmap.Config.ARGB_8888, false) : picture;
        if (plain == null) throw new IllegalStateException("no copy");
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, plain, 0);
        if (plain != picture) plain.recycle();
        picture.recycle();
    }

    /** Times both passes at a busy moment, out of sight, and picks the best this chip can do in time. */
    private void measure() {
        for (int i = 0; i < 2; i++) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + i);
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, 1920, 1080, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null);
        }
        int[] frame = new int[1], colour = new int[1];
        GLES30.glGenFramebuffers(1, frame, 0);
        GLES30.glGenTextures(1, colour, 0);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + TEXTURES.length);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, colour[0]);
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, 1920, 1080, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, frame[0]);
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, colour[0], 0);
        sized(0.25f);
        float first = 0f, second = 0f;
        for (int i = -4; i < 6; i++) {   // the first few wake the chip up
            long a = System.nanoTime();
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fieldFrame);
            pass(fieldPass, fieldW, fieldH, 0.6f, 1f, 3f, 1f);
            GLES30.glFinish();
            long b = System.nanoTime();
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, frame[0]);
            pass(paintPass, 1920, 1080, 0.6f, 1f, 3f, 1f);
            GLES30.glFinish();
            if (i < 0) continue;
            first += (b - a) / 6e6f;
            second += (System.nanoTime() - b) / 6e6f;
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        GLES30.glDeleteFramebuffers(1, frame, 0);
        GLES30.glDeleteTextures(1, colour, 0);
        for (int i = 0; i < 2; i++) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + i);
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, 1, 1, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null);
        }
        for (float[] s : SIZES) {
            size = s;
            if (first * s[1] * s[1] * 16f + second * s[0] * s[0] <= BUDGET_MS) break;
        }
        Log.i(ConsoleMode.TAG, "takeover: goo " + first + " ms, sharp parts " + second + " ms, so " + size[0] + " and " + size[1]);
    }

    private long framesSince, lastSwap, longestAt;
    private int frames, late, longest;

    private void render() {
        queued.set(false);
        if (surface == EGL14.EGL_NO_SURFACE) return;
        boolean steady = this.steady;
        float time = (SystemClock.uptimeMillis() - started) % 3_600_000 / 1000f;
        if (!steady) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fieldFrame);
            pass(fieldPass, fieldW, fieldH, front, dir, time, act);
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        }
        // The surface's real size, whatever anyone asked for, or the picture would sit in a corner.
        int[] w = new int[1], h = new int[1];
        EGL14.eglQuerySurface(display, surface, EGL14.EGL_WIDTH, w, 0);
        EGL14.eglQuerySurface(display, surface, EGL14.EGL_HEIGHT, h, 0);
        if (w[0] <= 0 || h[0] <= 0) return;
        if (!steady) {
            pass(paintPass, w[0], h[0], front, dir, time, act);
        } else if (front <= 0f) {
            GLES30.glClearColor(0f, 0f, 0f, 0f);
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT);
        } else {
            for (int i = 0; i < LIGHTS; i++) lights.put(i, light(i * MAP_MAX / (LIGHTS - 1), front, time));
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + L);
            GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, LIGHTS, 1, GLES30.GL_RED, GLES30.GL_FLOAT, lights);
            pass(glowPass, w[0], h[0], front, dir, time, act);
        }
        EGL14.eglSwapBuffers(display, surface);
        if (!steady) swapped = true;
        count(steady);
    }

    /** How bright the veins are where the map says t: what is left of the first light, and two waves running outwards. */
    static float light(float t, float front, float time) {
        double a = front - t;
        if (a < 0) return 0f;
        double run = Math.pow(0.5 + 0.5 * Math.sin(t * 34 - time * 6), 10), slow = Math.pow(0.5 + 0.5 * Math.sin(t * 15 - time * 1.7), 12);
        return (float) (Math.exp(-a * 3.4) * 0.95 + run * 0.55 * Math.exp(-a * 1.1) + (0.05 + 0.30 * slow) * Math.exp(-t * 2.6));
    }

    /** How smooth it really was, for the log: each show, and the veins now and then. */
    private void count(boolean steady) {
        long now = SystemClock.uptimeMillis();
        int gap = (int) (now - lastSwap);
        lastSwap = now;
        if (frames > 0) {
            if (gap > longest) {
                longest = gap;
                longestAt = now - framesSince;
            }
            if (gap > (steady ? 50 : 25)) late++;
        }
        boolean over = steady ? wasSteady ? frames >= 300 : frames > 0 : wasSteady && frames > 0;
        if (over) {
            Log.i(ConsoleMode.TAG, (wasSteady ? "veins: " : "takeover: ") + frames + " frames in " + (now - framesSince)
                    + " ms, " + late + " late, longest wait " + longest + " ms, " + longestAt + " ms in");
        }
        if (over || steady != wasSteady) frames = late = longest = 0;
        if (frames++ == 0) framesSince = now;
        wasSteady = steady;
    }

    private boolean wasSteady = true;

    private static void pass(Pass p, int w, int h, float front, float dir, float time, float act) {
        GLES30.glUseProgram(p.program);
        GLES30.glViewport(0, 0, w, h);
        GLES30.glUniform1f(p.at[0], front);
        GLES30.glUniform1f(p.at[1], dir);
        GLES30.glUniform1f(p.at[2], time);
        GLES30.glUniform1f(p.at[3], act);
        GLES30.glUniform2f(p.at[4], w, h);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3);
    }

    private void finish() {
        queued.set(false);
        if (display == EGL14.EGL_NO_DISPLAY) return;
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
        if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface);
        if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context);
        EGL14.eglReleaseThread();
        fieldFrame = 0;
        surface = EGL14.EGL_NO_SURFACE;
        context = EGL14.EGL_NO_CONTEXT;
        display = EGL14.EGL_NO_DISPLAY;
    }
}
