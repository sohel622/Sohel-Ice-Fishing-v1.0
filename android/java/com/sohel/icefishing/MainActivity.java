package com.sohel.icefishing;

import android.app.Activity;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Random;

/**
 * Sohel Ice Fishing - free-coin wheel game.
 * One activity, one custom View: everything is drawn with Android Canvas.
 * Game rules live in the C++ core (libicefishing.so) behind the native methods below.
 */
public class MainActivity extends Activity {

    static {
        System.loadLibrary("icefishing");
    }

    // ---- native core (src/ice_core.cpp + src/jni_bridge.cpp) -------------
    public native void nativeNew(long seed);
    public native void nativeFree();
    public native long nativeBalance();
    public native long nativeTotalBet();
    public native int nativeBet(int spot, long amount);
    public native int nativeUndo();
    public native int nativeCanUndo();
    public native int nativeCanDouble();
    public native int nativeDouble();
    public native int nativeAllBonuses(long chip);
    public native int nativeCanRefill();
    public native int nativeRefill();
    public native long[] nativeBets();
    public native int[] nativeWheel();
    public native int[] nativeHistory();
    public native int nativeBadgeSegment();
    public native int nativeBadgeMultiplier();
    public native long[] nativeSpin();
    public native long[] nativeSpinAt(int segment);
    public native String nativeSave();
    public native int nativeLoad(String text);

    private SharedPreferences prefs;
    private GameView gameView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        hideSystemBars();

        prefs = getSharedPreferences("sohel_ice_fishing", MODE_PRIVATE);

        long seed = prefs.getLong("seed", 0L);
        if (seed == 0L) {
            seed = System.nanoTime() | 1L;
            prefs.edit().putLong("seed", seed).apply();
        }
        nativeNew(seed);
        String saved = prefs.getString("state", null);
        if (saved != null) {
            nativeLoad(saved);
        }

        gameView = new GameView();
        setContentView(gameView);
    }

    private void hideSystemBars() {
        View d = getWindow().getDecorView();
        d.setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemBars();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (gameView != null) gameView.saveNow();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        nativeFree();
    }

    // ======================================================================
    //  The game view: draws the whole screen and handles touches
    // ======================================================================
    class GameView extends View {

        static final int PHASE_BET = 0;
        static final int PHASE_SPIN = 1;
        static final int PHASE_RESULT = 2;

        static final float BET_SECONDS = 10f;
        static final float SPIN_SECONDS = 5f;
        static final float RESULT_SECONDS = 2.6f;

        final long[] CHIPS = {10, 50, 100, 500};

        static final int SND_CLICK = 0;
        static final int SND_BET = 1;
        static final int SND_TICK = 2;
        static final int SND_BEEP = 3;
        static final int SND_WIN = 4;
        static final int SND_BIGWIN = 5;
        static final int SND_LOSE = 6;

        final int[] SEG_COLOR = {0xFFF2F9FF, 0xFFA9D6F0, 0xFF2E86D8, 0xFFF29318, 0xFFD53A3A};
        final String[] TYPE_NAME = {"WHITE 1:1", "LIGHT BLUE 1:1", "BLUE FISH", "ORANGE FISH", "RED FISH"};

        // ---- virtual layout (u = device px per virtual unit) -------------
        float u = 1f;
        float VW = 360f;
        float VH = 800f;

        float cx, wheelCy, wheelR;
        RectF rWhite, rLight, rAll, rUndo, rDouble, rSpin, rSound, rRefill;
        final RectF[] rFish = new RectF[3];
        final RectF[] rChip = new RectF[4];

        // ---- core mirror ------------------------------------------------
        long balance = 10000;
        long[] bets = new long[5];
        int[] wheel = new int[54];
        int[] history = new int[0];
        long totalBet = 0;
        int badgeSeg = -1;
        int badgeMul = 1;

        // ---- ui state ---------------------------------------------------
        int phase = PHASE_BET;
        long phaseStartNanos = System.nanoTime();
        int lastBeepSec = -1;

        int chipIdx = 0;
        boolean soundOn = true;

        float wheelRot = 0f;
        float spinFrom = 0f, spinTo = 0f;
        long spinStartNanos = 0L;
        long[] spinRes = null;
        int tickSeg = -1;
        long lastTickNanos = 0L;

        Bitmap wheelBmp;
        Bitmap[] fishBmp = new Bitmap[3];
        Bitmap iceBmp;

        short[][] sounds;
        final Handler handler = new Handler(Looper.getMainLooper());
        final Random rnd = new Random();

        String flashMsg = "";
        long flashUntil = 0L;

        final ArrayList<Particle> particles = new ArrayList<>();
        long lastFrameNanos = 0L;

        // paints reused every frame
        final Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint ptTxt = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paint ptStroke = new Paint(Paint.ANTI_ALIAS_FLAG);

        class Particle {
            float x, y, vx, vy, rot, vr, size, life;
            long born;
            int kind;          // 0 = ice cube, 1 = fish
            Bitmap bmp;
        }

        GameView() {
            super(MainActivity.this);
            setFocusable(true);
            soundOn = prefs.getBoolean("sound", true);
            chipIdx = prefs.getInt("chip", 0);
            if (chipIdx < 0 || chipIdx > 3) chipIdx = 0;

            fishBmp[0] = loadBitmap("blue_fish.png");
            fishBmp[1] = loadBitmap("orange_fish.png");
            fishBmp[2] = loadBitmap("red_fish.png");
            iceBmp = loadBitmap("ice_cube.png");

            wheel = nativeWheel();
            buildSounds();
            refresh();
        }

        Bitmap loadBitmap(String name) {
            try (InputStream is = getContext().getAssets().open(name)) {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inScaled = false;
                return BitmapFactory.decodeStream(is, null, o);
            } catch (Exception e) {
                return null;
            }
        }

        // ---------------------------------------------------------------
        //  layout
        // ---------------------------------------------------------------
        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            u = Math.min(w / 360f, h / 800f);
            VW = w / u;
            VH = h / u;
            computeLayout();
            buildWheelBitmap();
        }

        void computeLayout() {
            float m = 12f;
            float cw = VW - 2f * m;

            cx = VW / 2f;
            wheelCy = 0.2725f * VH;
            wheelR = Math.min(VW * 0.46f, 0.180f * VH);

            // two 1:1 buttons
            float top11 = 0.548f * VH;
            float h11 = 0.082f * VH;
            float w11 = (cw - 10f) / 2f;
            rWhite = new RectF(m, top11, m + w11, top11 + h11);
            rLight = new RectF(m + w11 + 10f, top11, VW - m, top11 + h11);

            // three fish cards
            float topF = 0.640f * VH;
            float hF = 0.115f * VH;
            float wF = (cw - 16f) / 3f;
            for (int i = 0; i < 3; i++) {
                float x = m + i * (wF + 8f);
                rFish[i] = new RectF(x, topF, x + wF, topF + hF);
            }

            // all bonuses
            rAll = new RectF(m, 0.765f * VH, VW - m, 0.820f * VH);

            // chips
            float chipCy = 0.852f * VH;
            float chipD = Math.min(46f, (cw - 30f) / 4f);
            for (int i = 0; i < 4; i++) {
                float ccx = m + cw * (i + 0.5f) / 4f;
                rChip[i] = new RectF(ccx - chipD / 2f, chipCy - chipD / 2f,
                        ccx + chipD / 2f, chipCy + chipD / 2f);
            }

            // action row
            float aTop = 0.885f * VH;
            float aH = 0.055f * VH;
            rSound = new RectF(VW - m - 56f, aTop, VW - m, aTop + aH);
            rUndo = new RectF(m, aTop, m + 62f, aTop + aH);
            rDouble = new RectF(rUndo.right + 6f, aTop, rUndo.right + 6f + 80f, aTop + aH);
            rSpin = new RectF(rDouble.right + 6f, aTop, rSound.left - 6f, aTop + aH);

            // bottom row
            rRefill = new RectF(VW - m - 104f, 0.947f * VH, VW - m, 0.992f * VH);
        }

        // ---------------------------------------------------------------
        //  core mirror
        // ---------------------------------------------------------------
        void refresh() {
            balance = nativeBalance();
            bets = nativeBets();
            history = nativeHistory();
            totalBet = nativeTotalBet();
            int bs = nativeBadgeSegment();
            int bm = nativeBadgeMultiplier();
            if (bs != badgeSeg || bm != badgeMul) {
                badgeSeg = bs;
                badgeMul = bm;
                if (wheelR > 0) buildWheelBitmap();
            }
        }

        void saveNow() {
            SharedPreferences.Editor e = prefs.edit();
            e.putString("state", nativeSave());
            e.putBoolean("sound", soundOn);
            e.putInt("chip", chipIdx);
            e.apply();
        }

        void flash(String msg) {
            flashMsg = msg;
            flashUntil = System.nanoTime() + 1500000000L;
        }

        // ---------------------------------------------------------------
        //  wheel bitmap (wedges + fish + badge), rebuilt when the badge changes
        // ---------------------------------------------------------------
        void buildWheelBitmap() {
            if (wheelR <= 0f) return;
            int S = Math.max(64, (int) Math.ceil(wheelR * 2f * u));
            Bitmap bmp = wheelBmp;
            if (bmp == null || bmp.isRecycled() || bmp.getWidth() != S) {
                bmp = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
            } else {
                bmp.eraseColor(0);
            }
            Canvas c = new Canvas(bmp);
            float k = S / (2f * wheelR);
            c.scale(k, k);
            c.translate(wheelR, wheelR);   // origin = wheel centre, virtual units

            float R = wheelR;
            float segDeg = 360f / 54f;
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

            // rim base
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFFCFE6F5);
            c.drawCircle(0f, 0f, R, p);

            RectF oval = new RectF(-R * 0.94f, -R * 0.94f, R * 0.94f, R * 0.94f);
            for (int i = 0; i < 54; i++) {
                float start = -90f + i * segDeg - segDeg / 2f;
                p.setColor(SEG_COLOR[wheel[i]]);
                c.drawArc(oval, start, segDeg, true, p);
            }

            // separators
            Paint lp = new Paint(Paint.ANTI_ALIAS_FLAG);
            lp.setStyle(Paint.Style.STROKE);
            lp.setStrokeWidth(R * 0.006f);
            lp.setColor(0x55FFFFFF);
            for (int i = 0; i < 54; i++) {
                double a = Math.toRadians(-90f + i * segDeg - segDeg / 2f);
                c.drawLine(0f, 0f, (float) Math.cos(a) * R * 0.94f,
                        (float) Math.sin(a) * R * 0.94f, lp);
            }

            // fish pictures on the fish wedges
            Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            for (int i = 0; i < 54; i++) {
                int t = wheel[i];
                if (t < 2) continue;
                Bitmap f = fishBmp[t - 2];
                if (f == null) continue;
                c.save();
                c.rotate(-90f + i * segDeg);
                RectF dst = new RectF(R * 0.42f, -R * 0.19f, R * 0.80f, R * 0.19f);
                c.drawBitmap(f, null, dst, bmpPaint);
                c.restore();
            }

            // badge (multiplier) on one fish wedge
            if (badgeSeg >= 0 && badgeMul > 1) {
                float start = -90f + badgeSeg * segDeg - segDeg / 2f;
                Paint gp = new Paint(Paint.ANTI_ALIAS_FLAG);
                gp.setColor(0x66FFD54A);
                c.drawArc(oval, start, segDeg, true, gp);

                c.save();
                c.rotate(-90f + badgeSeg * segDeg);
                float bx = R * 0.855f;
                Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG);
                bp.setColor(0xFFFFC107);
                c.drawCircle(bx, 0f, R * 0.075f, bp);
                bp.setStyle(Paint.Style.STROKE);
                bp.setStrokeWidth(R * 0.012f);
                bp.setColor(0xFF7A4E00);
                c.drawCircle(bx, 0f, R * 0.075f, bp);

                Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
                tp.setColor(0xFF2A1B00);
                tp.setTypeface(Typeface.DEFAULT_BOLD);
                tp.setTextAlign(Paint.Align.CENTER);
                tp.setTextSize(R * 0.085f);
                c.drawText("x" + badgeMul, bx, R * 0.030f, tp);
                c.restore();
            }

            // rim rings + rivets
            Paint rp = new Paint(Paint.ANTI_ALIAS_FLAG);
            rp.setStyle(Paint.Style.STROKE);
            rp.setStrokeWidth(R * 0.012f);
            rp.setColor(0xFFFFFFFF);
            c.drawCircle(0f, 0f, R * 0.965f, rp);
            rp.setColor(0xFF8FB6D0);
            rp.setStrokeWidth(R * 0.02f);
            c.drawCircle(0f, 0f, R * 0.995f, rp);
            rp.setStyle(Paint.Style.FILL);
            for (int i = 0; i < 54; i++) {
                double a = Math.toRadians(-90f + i * segDeg);
                c.drawCircle((float) Math.cos(a) * R * 0.975f,
                        (float) Math.sin(a) * R * 0.975f, R * 0.008f, rp);
            }

            wheelBmp = bmp;
        }

        // ---------------------------------------------------------------
        //  sounds (PCM tones generated in code)
        // ---------------------------------------------------------------
        void buildSounds() {
            sounds = new short[7][];
            sounds[SND_CLICK] = tone(900, 40, 0.30, 45);
            sounds[SND_BET] = tone(640, 75, 0.40, 28);
            sounds[SND_TICK] = tone(1500, 22, 0.30, 60);
            sounds[SND_BEEP] = tone(760, 90, 0.35, 14);
            sounds[SND_WIN] = seq(new double[]{523, 659, 784}, 110, 0.40);
            sounds[SND_BIGWIN] = seq(new double[]{523, 659, 784, 1046, 1318, 1568}, 105, 0.45);
            sounds[SND_LOSE] = sweep(330, 170, 230, 0.30);
        }

        short[] tone(double freq, double ms, double vol, double decay) {
            int sr = 22050;
            int n = (int) (sr * ms / 1000.0);
            short[] out = new short[n];
            for (int i = 0; i < n; i++) {
                double t = i / (double) sr;
                double env = Math.exp(-decay * t);
                double fade = Math.min(1.0, (n - i) / (sr * 0.01));
                out[i] = (short) (Math.sin(2 * Math.PI * freq * t) * env * fade * vol * 30000);
            }
            return out;
        }

        short[] seq(double[] freqs, double msEach, double vol) {
            int sr = 22050;
            int each = (int) (sr * msEach / 1000.0);
            short[] out = new short[each * freqs.length];
            for (int f = 0; f < freqs.length; f++) {
                for (int i = 0; i < each; i++) {
                    double t = i / (double) sr;
                    double env = Math.exp(-6.0 * t);
                    out[f * each + i] = (short) (Math.sin(2 * Math.PI * freqs[f] * t) * env * vol * 30000);
                }
            }
            return out;
        }

        short[] sweep(double f0, double f1, double ms, double vol) {
            int sr = 22050;
            int n = (int) (sr * ms / 1000.0);
            short[] out = new short[n];
            double ph = 0;
            for (int i = 0; i < n; i++) {
                double t = i / (double) n;
                double f = f0 + (f1 - f0) * t;
                ph += 2 * Math.PI * f / sr;
                double env = 1.0 - t;
                out[i] = (short) (Math.sin(ph) * env * vol * 30000);
            }
            return out;
        }

        void sfx(int id) {
            if (!soundOn) return;
            try {
                final short[] data = sounds[id];
                final AudioTrack t = new AudioTrack(AudioManager.STREAM_MUSIC, 22050,
                        AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT,
                        data.length * 2, AudioTrack.MODE_STATIC);
                t.write(data, 0, data.length);
                t.play();
                handler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            t.stop();
                        } catch (Exception ignored) {
                        }
                        t.release();
                    }
                }, (long) (data.length / 22.05) + 200L);
            } catch (Exception ignored) {
                // no audio output: the game still works silently
            }
        }

        // ---------------------------------------------------------------
        //  round flow
        // ---------------------------------------------------------------
        void startSpin(long now) {
            if (phase != PHASE_BET) return;
            spinRes = nativeSpin();
            int seg = (int) spinRes[0];

            float segDeg = 360f / 54f;
            float jitter = (rnd.nextFloat() * 2f - 1f) * segDeg * 0.30f;
            float target = ((-seg * segDeg + jitter) % 360f + 360f) % 360f;
            float cur = ((wheelRot % 360f) + 360f) % 360f;
            float delta = target - cur;
            if (delta < 0) delta += 360f;
            float turns = 5f + rnd.nextFloat() * 2f;

            spinFrom = wheelRot;
            spinTo = wheelRot + turns * 360f + delta;
            spinStartNanos = now;
            phaseStartNanos = now;
            phase = PHASE_SPIN;
            tickSeg = segAtPointer(wheelRot);
        }

        void endSpin(long now) {
            wheelRot = ((spinTo % 360f) + 360f) % 360f;
            phase = PHASE_RESULT;
            phaseStartNanos = now;
            refresh();

            long won = spinRes[3];
            int type = (int) spinRes[1];
            if (won > 0) {
                if (type >= 2) {
                    spawnCelebration(type);
                    sfx(SND_BIGWIN);
                } else {
                    sfx(SND_WIN);
                }
            } else {
                sfx(SND_LOSE);
            }
            saveNow();
        }

        int segAtPointer(float rot) {
            float r = ((rot % 360f) + 360f) % 360f;
            float a = (360f - r) % 360f;
            int i = (int) Math.floor(a / (360f / 54f));
            if (i < 0) i = 0;
            if (i > 53) i = 53;
            return i;
        }

        void update(long now) {
            if (phase == PHASE_BET) {
                float elapsed = (now - phaseStartNanos) / 1e9f;
                float remain = BET_SECONDS - elapsed;
                if (remain <= 0f) {
                    startSpin(now);
                    return;
                }
                int sec = (int) Math.ceil(remain);
                if (sec != lastBeepSec) {
                    lastBeepSec = sec;
                    sfx(sec <= 3 ? SND_BEEP : SND_TICK);
                }
            } else if (phase == PHASE_SPIN) {
                float p = (now - spinStartNanos) / 1e9f / SPIN_SECONDS;
                if (p > 1f) p = 1f;
                float e = 1f - (float) Math.pow(1f - p, 3);
                float rot = spinFrom + (spinTo - spinFrom) * e;
                if (p > 0.88f) {
                    float q = (p - 0.88f) / 0.12f;
                    rot += (float) (Math.sin(q * Math.PI * 2.0) * 1.5f * (1f - q));
                }
                wheelRot = rot;
                int s = segAtPointer(rot);
                if (s != tickSeg) {
                    tickSeg = s;
                    if (now - lastTickNanos > 55000000L) {
                        lastTickNanos = now;
                        sfx(SND_TICK);
                    }
                }
                if (p >= 1f) endSpin(now);
            } else {
                float elapsed = (now - phaseStartNanos) / 1e9f;
                if (elapsed >= RESULT_SECONDS) {
                    phase = PHASE_BET;
                    phaseStartNanos = now;
                    lastBeepSec = -1;
                    refresh();
                }
            }
            updateParticles(now);
        }

        // ---------------------------------------------------------------
        //  celebration particles
        // ---------------------------------------------------------------
        void spawnCelebration(int type) {
            particles.clear();
            long now = System.nanoTime();
            for (int i = 0; i < 12; i++) {
                Particle p = new Particle();
                p.kind = 1;
                p.bmp = fishBmp[type - 2];
                p.x = 30f + rnd.nextFloat() * (VW - 60f);
                p.y = VH * 0.82f;
                p.vx = (rnd.nextFloat() - 0.5f) * 280f;
                p.vy = -(320f + rnd.nextFloat() * 280f);
                p.size = 26f + rnd.nextFloat() * 22f;
                p.rot = rnd.nextFloat() * 360f;
                p.vr = (rnd.nextFloat() - 0.5f) * 240f;
                p.born = now;
                p.life = 2.2f;
                particles.add(p);
            }
            for (int i = 0; i < 28; i++) {
                Particle p = new Particle();
                p.kind = 0;
                p.bmp = iceBmp;
                p.x = rnd.nextFloat() * VW;
                p.y = -20f - rnd.nextFloat() * 220f;
                p.vx = (rnd.nextFloat() - 0.5f) * 40f;
                p.vy = 120f + rnd.nextFloat() * 220f;
                p.size = 14f + rnd.nextFloat() * 18f;
                p.rot = rnd.nextFloat() * 360f;
                p.vr = (rnd.nextFloat() - 0.5f) * 180f;
                p.born = now;
                p.life = 2.4f;
                particles.add(p);
            }
        }

        void updateParticles(long now) {
            if (particles.isEmpty()) {
                lastFrameNanos = now;
                return;
            }
            float dt = lastFrameNanos == 0L ? 0f : (now - lastFrameNanos) / 1e9f;
            if (dt > 0.05f) dt = 0.05f;
            lastFrameNanos = now;
            for (int i = particles.size() - 1; i >= 0; i--) {
                Particle p = particles.get(i);
                float age = (now - p.born) / 1e9f;
                if (age > p.life) {
                    particles.remove(i);
                    continue;
                }
                p.vy += 900f * dt;
                p.x += p.vx * dt;
                p.y += p.vy * dt;
                p.rot += p.vr * dt;
            }
        }

        // ---------------------------------------------------------------
        //  touch
        // ---------------------------------------------------------------
        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (e.getAction() == MotionEvent.ACTION_DOWN) {
                handleTap(e.getX() / u, e.getY() / u);
                invalidate();
            }
            return true;
        }

        void handleTap(float x, float y) {
            if (rChip[0] == null) return;

            for (int i = 0; i < 4; i++) {
                if (rChip[i].contains(x, y)) {
                    chipIdx = i;
                    sfx(SND_CLICK);
                    saveNow();
                    return;
                }
            }
            if (rSound.contains(x, y)) {
                soundOn = !soundOn;
                sfx(SND_CLICK);
                saveNow();
                return;
            }
            if (rUndo.contains(x, y)) {
                if (nativeUndo() == 1) {
                    sfx(SND_CLICK);
                    refresh();
                    saveNow();
                } else {
                    flash("Nothing to undo");
                }
                return;
            }
            if (rDouble.contains(x, y)) {
                if (nativeDouble() == 1) {
                    sfx(SND_BET);
                    refresh();
                    saveNow();
                } else {
                    flash("Not enough coins to double");
                }
                return;
            }
            if (rSpin.contains(x, y)) {
                if (phase == PHASE_BET) startSpin(System.nanoTime());
                return;
            }
            if (rRefill.contains(x, y)) {
                if (nativeRefill() == 1) {
                    sfx(SND_WIN);
                    refresh();
                    saveNow();
                } else {
                    flash("Refill needs balance below 100");
                }
                return;
            }

            if (phase != PHASE_BET) {
                flash("Wait for the next round");
                return;
            }

            long chip = CHIPS[chipIdx];
            if (rWhite.contains(x, y)) {
                placeBet(0, chip);
            } else if (rLight.contains(x, y)) {
                placeBet(1, chip);
            } else if (rFish[0].contains(x, y)) {
                placeBet(2, chip);
            } else if (rFish[1].contains(x, y)) {
                placeBet(3, chip);
            } else if (rFish[2].contains(x, y)) {
                placeBet(4, chip);
            } else if (rAll.contains(x, y)) {
                if (nativeAllBonuses(chip) == 1) {
                    sfx(SND_BET);
                    refresh();
                    saveNow();
                } else {
                    flash("Not enough coins");
                }
            }
        }

        void placeBet(int spot, long chip) {
            if (nativeBet(spot, chip) == 1) {
                sfx(SND_BET);
                refresh();
                saveNow();
            } else {
                flash("Not enough coins");
            }
        }

        // ---------------------------------------------------------------
        //  drawing
        // ---------------------------------------------------------------
        @Override
        protected void onDraw(Canvas canvas) {
            long now = System.nanoTime();
            update(now);

            canvas.save();
            canvas.scale(u, u);

            drawBackground(canvas);
            drawHeader(canvas, now);
            drawWheel(canvas);
            drawBanner(canvas, now);
            drawHistory(canvas);
            drawBetArea(canvas);
            drawBottom(canvas);
            drawParticles(canvas, now);
            drawFlash(canvas, now);

            canvas.restore();

            if (phase == PHASE_SPIN) {
                postInvalidateOnAnimation();
            } else {
                postInvalidateDelayed(33L);
            }
        }

        void drawBackground(Canvas canvas) {
            Paint p = new Paint();
            p.setShader(new LinearGradient(0f, 0f, 0f, VH, 0xFF0A2A46, 0xFF0E3B5C,
                    Shader.TileMode.CLAMP));
            canvas.drawRect(0f, 0f, VW, VH, p);

            p.setShader(null);
            p.setColor(0x22BFE9FF);
            canvas.drawCircle(VW * 0.1f, VH * 0.14f, VW * 0.22f, p);
            canvas.drawCircle(VW * 0.95f, VH * 0.42f, VW * 0.20f, p);
            canvas.drawCircle(VW * 0.05f, VH * 0.72f, VW * 0.16f, p);
        }

        void drawHeader(Canvas canvas, long now) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(19f);
            p.setColor(0xFFFFFFFF);
            p.setShadowLayer(5f, 0f, 2f, 0xFF04203A);
            canvas.drawText("SOHEL ICE FISHING", VW / 2f, 0.038f * VH, p);

            p.setShadowLayer(0f, 0f, 0f, 0);
            p.setTypeface(Typeface.DEFAULT);
            p.setTextSize(9.5f);
            p.setColor(0xFF9FD8F5);
            canvas.drawText("FREE COINS ONLY - NO REAL MONEY", VW / 2f, 0.056f * VH, p);

            drawTimerRing(canvas, now);
        }

        void drawTimerRing(Canvas canvas, long now) {
            float rx = VW - 38f;
            float ry = 42f;
            float rr = 24f;

            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0x99061E33);
            canvas.drawCircle(rx, ry, rr, p);

            float frac = 0f;
            String label = "";
            if (phase == PHASE_BET) {
                float remain = BET_SECONDS - (now - phaseStartNanos) / 1e9f;
                frac = Math.max(0f, Math.min(1f, remain / BET_SECONDS));
                label = String.valueOf(Math.max(0, (int) Math.ceil(remain)));
            } else if (phase == PHASE_SPIN) {
                float pp = (now - spinStartNanos) / 1e9f / SPIN_SECONDS;
                frac = 1f - Math.max(0f, Math.min(1f, pp));
            }

            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(5.5f);
            p.setColor(0x33FFFFFF);
            canvas.drawCircle(rx, ry, rr - 3f, p);

            if (frac > 0f) {
                p.setColor(frac > 0.3f ? 0xFF3ED67A : 0xFFF2B01E);
                RectF o = new RectF(rx - rr + 3f, ry - rr + 3f, rx + rr - 3f, ry + rr - 3f);
                canvas.drawArc(o, -90f, 360f * frac, false, p);
            }

            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFFFFFFFF);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(19f);
            canvas.drawText(label, rx, ry + 6.5f, p);
        }

        void drawWheel(Canvas canvas) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

            // glow
            p.setColor(0x33BFE9FF);
            canvas.drawCircle(cx, wheelCy, wheelR * 1.05f, p);

            if (wheelBmp != null) {
                canvas.save();
                canvas.rotate(wheelRot, cx, wheelCy);
                RectF dst = new RectF(cx - wheelR, wheelCy - wheelR, cx + wheelR, wheelCy + wheelR);
                canvas.drawBitmap(wheelBmp, null, dst, null);
                canvas.restore();
            }

            // hub
            float hubR = wheelR * 0.24f;
            p.setShader(new RadialGradient(cx, wheelCy - hubR * 0.3f, hubR * 1.4f,
                    0xFFFFFFFF, 0xFF9FC8E4, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, wheelCy, hubR, p);
            p.setShader(null);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(hubR * 0.08f);
            p.setColor(0xFF7FB2D6);
            canvas.drawCircle(cx, wheelCy, hubR, p);
            p.setStyle(Paint.Style.FILL);

            p.setColor(0xFF14405F);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(hubR * 0.40f);
            canvas.drawText("SOHEL", cx, wheelCy - hubR * 0.05f, p);
            p.setTextSize(hubR * 0.24f);
            p.setColor(0xFF2F6C96);
            canvas.drawText("ICE FISHING", cx, wheelCy + hubR * 0.38f, p);

            // pointer
            float top = wheelCy - wheelR;
            Path path = new Path();
            path.moveTo(cx, top + wheelR * 0.10f);
            path.lineTo(cx - wheelR * 0.085f, top - wheelR * 0.10f);
            path.lineTo(cx + wheelR * 0.085f, top - wheelR * 0.10f);
            path.close();

            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFFFFFFFF);
            canvas.drawPath(path, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(wheelR * 0.02f);
            p.setColor(0xFF16405F);
            canvas.drawPath(path, p);

            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFFE8F6FF);
            canvas.drawCircle(cx, top - wheelR * 0.12f, wheelR * 0.05f, p);
        }

        void drawBanner(Canvas canvas, long now) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Typeface.DEFAULT_BOLD);

            if (phase == PHASE_BET) {
                float remain = BET_SECONDS - (now - phaseStartNanos) / 1e9f;
                p.setTextSize(16f);
                p.setColor(0xFFFFFFFF);
                p.setShadowLayer(4f, 0f, 2f, 0xFF04203A);
                canvas.drawText("PLACE YOUR BETS   " + Math.max(0, (int) Math.ceil(remain)) + "s",
                        VW / 2f, 0.480f * VH, p);
                p.setShadowLayer(0f, 0f, 0f, 0);
                p.setTypeface(Typeface.DEFAULT);
                p.setTextSize(9.5f);
                p.setColor(0xFFB9E2F7);
                if (badgeSeg >= 0 && badgeMul > 1) {
                    String fish = TYPE_NAME[wheel[badgeSeg]];
                    canvas.drawText("BADGE ON THE WHEEL:  " + fish + "  x" + badgeMul,
                            VW / 2f, 0.503f * VH, p);
                } else {
                    canvas.drawText("TAP A CARD TO BET  •  SPIN NOW TO SKIP THE TIMER",
                            VW / 2f, 0.503f * VH, p);
                }
            } else if (phase == PHASE_SPIN) {
                p.setTextSize(16f);
                p.setColor(0xFFFFFFFF);
                p.setShadowLayer(4f, 0f, 2f, 0xFF04203A);
                canvas.drawText("SPINNING ...", VW / 2f, 0.480f * VH, p);
                p.setShadowLayer(0f, 0f, 0f, 0);
                p.setTypeface(Typeface.DEFAULT);
                p.setTextSize(9.5f);
                p.setColor(0xFFB9E2F7);
                canvas.drawText("THE WHEEL DECIDES", VW / 2f, 0.503f * VH, p);
            } else if (spinRes != null) {
                int type = (int) spinRes[1];
                long won = spinRes[3];
                long bet = spinRes[2];
                int bmul = (int) spinRes[5];

                p.setTextSize(17f);
                p.setColor(0xFFFFFFFF);
                p.setShadowLayer(4f, 0f, 2f, 0xFF04203A);
                String head = TYPE_NAME[type];
                if (bmul > 1) head = head + "  x" + bmul + " BADGE!";
                canvas.drawText(head, VW / 2f, 0.480f * VH, p);

                p.setShadowLayer(0f, 0f, 0f, 0);
                p.setTextSize(12f);
                if (won > 0) {
                    p.setColor(0xFFFFD54A);
                    canvas.drawText("YOU WON " + won + " COINS", VW / 2f, 0.503f * VH, p);
                } else {
                    p.setColor(0xFFB9E2F7);
                    canvas.drawText(bet > 0 ? "NO WIN THIS ROUND" : "NO BET PLACED",
                            VW / 2f, 0.503f * VH, p);
                }
            }
        }

        void drawHistory(Canvas canvas) {
            float cellW = Math.min(22f, (VW - 24f) / 14f);
            float gap = 2f;
            float totalW = 14f * (cellW + gap);
            float x0 = (VW - totalW) / 2f;
            float cy = 0.527f * VH;

            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

            for (int i = 0; i < 14; i++) {
                RectF r = new RectF(x0 + i * (cellW + gap), cy - cellW / 2f,
                        x0 + i * (cellW + gap) + cellW, cy + cellW / 2f);
                if (i < history.length) {
                    int t = wheel[history[i]];
                    p.setColor(SEG_COLOR[t]);
                    canvas.drawRoundRect(r, 4f, 4f, p);
                    if (t >= 2 && fishBmp[t - 2] != null) {
                        float s = cellW * 0.82f;
                        RectF d = new RectF(r.centerX() - s / 2f, r.centerY() - s / 2f,
                                r.centerX() + s / 2f, r.centerY() + s / 2f);
                        canvas.drawBitmap(fishBmp[t - 2], null, d, bp);
                    }
                } else {
                    p.setColor(0x330B2C48);
                    canvas.drawRoundRect(r, 4f, 4f, p);
                }
            }
        }

        void drawBetArea(Canvas canvas) {
            // ---- two 1:1 buttons ----
            drawSimpleButton(canvas, rWhite, "WHITE  1:1", "pays 2x", 0xFFF4FAFF, 0xFFC9DDEB,
                    0xFF1B3B55, bets[0]);
            drawSimpleButton(canvas, rLight, "LIGHT BLUE  1:1", "pays 2x", 0xFFA9D6F0,
                    0xFF6FA9CE, 0xFF0E2B42, bets[1]);

            // ---- three fish cards ----
            drawFishCard(canvas, rFish[0], 0, "BLUE FISH", "5x", 0xFF2E86D8, 0xFF16538F, bets[2]);
            drawFishCard(canvas, rFish[1], 1, "ORANGE FISH", "15x", 0xFFF29318, 0xFF9C5A05, bets[3]);
            drawFishCard(canvas, rFish[2], 2, "RED FISH", "50x", 0xFFD53A3A, 0xFF8A1B1B, bets[4]);

            // ---- all bonuses ----
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setShader(new LinearGradient(rAll.left, rAll.top, rAll.right, rAll.bottom,
                    0xFFB87333, 0xFF7A4520, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(rAll, 12f, 12f, p);
            p.setShader(null);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2f);
            p.setColor(0xFFE9B36A);
            canvas.drawRoundRect(rAll, 12f, 12f, p);
            p.setStyle(Paint.Style.FILL);

            p.setColor(0xFFFFFFFF);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(13f);
            canvas.drawText("ALL BONUSES", rAll.centerX(), rAll.centerY() - 2f, p);
            p.setTypeface(Typeface.DEFAULT);
            p.setTextSize(8.5f);
            p.setColor(0xFFF6DCB4);
            canvas.drawText("splits the chip over the 3 fish", rAll.centerX(),
                    rAll.centerY() + 11f, p);
            drawBetBadge(canvas, rAll, bets[2] + bets[3] + bets[4]);
        }

        void drawSimpleButton(Canvas canvas, RectF r, String label, String sub,
                              int fill, int border, int textColor, long betAmount) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(fill);
            canvas.drawRoundRect(r, 12f, 12f, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2f);
            p.setColor(border);
            canvas.drawRoundRect(r, 12f, 12f, p);
            p.setStyle(Paint.Style.FILL);

            p.setColor(textColor);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(11.5f);
            canvas.drawText(label, r.centerX(), r.centerY() - 1f, p);
            p.setTypeface(Typeface.DEFAULT);
            p.setTextSize(8.5f);
            p.setColor(textColor);
            p.setAlpha(150);
            canvas.drawText(sub, r.centerX(), r.centerY() + 12f, p);

            drawBetBadge(canvas, r, betAmount);
        }

        void drawFishCard(Canvas canvas, RectF r, int fishIdx, String name, String pay,
                          int fill, int border, long betAmount) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(fill);
            canvas.drawRoundRect(r, 12f, 12f, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2.5f);
            p.setColor(border);
            canvas.drawRoundRect(r, 12f, 12f, p);
            p.setStyle(Paint.Style.FILL);

            p.setColor(0xFFFFFFFF);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(10.5f);
            canvas.drawText(name, r.centerX(), r.top + 15f, p);

            if (fishBmp[fishIdx] != null) {
                float s = r.height() * 0.50f;
                RectF d = new RectF(r.centerX() - s / 2f, r.top + 17f,
                        r.centerX() + s / 2f, r.top + 17f + s);
                Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
                canvas.drawBitmap(fishBmp[fishIdx], null, d, bp);
            }

            p.setColor(0xFFFFFFFF);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(15f);
            canvas.drawText(pay, r.centerX(), r.bottom - 7f, p);

            drawBetBadge(canvas, r, betAmount);
        }

        void drawBetBadge(Canvas canvas, RectF r, long amount) {
            if (amount <= 0) return;
            String s = String.valueOf(amount);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(10f);
            p.setTextAlign(Paint.Align.CENTER);
            float w = p.measureText(s) + 12f;
            float h = 17f;
            RectF b = new RectF(r.right - w - 4f, r.bottom - 4f - h, r.right - 4f, r.bottom - 4f);
            p.setColor(0xFFFFD54A);
            canvas.drawRoundRect(b, 8f, 8f, p);
            p.setColor(0xFF1B2A38);
            canvas.drawText(s, b.centerX(), b.centerY() + 3.5f, p);
        }

        void drawBottom(Canvas canvas) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

            // ---- chips ----
            for (int i = 0; i < 4; i++) {
                RectF r = rChip[i];
                boolean sel = (i == chipIdx);
                p.setColor(sel ? 0xFFFFD54A : 0xFF12405F);
                canvas.drawCircle(r.centerX(), r.centerY(), r.width() / 2f, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(sel ? 3f : 1.5f);
                p.setColor(sel ? 0xFFFFFFFF : 0xFF6FA9CE);
                canvas.drawCircle(r.centerX(), r.centerY(), r.width() / 2f, p);
                p.setStyle(Paint.Style.FILL);

                p.setTextAlign(Paint.Align.CENTER);
                p.setTypeface(Typeface.DEFAULT_BOLD);
                p.setTextSize(i == 3 ? 11.5f : 13f);
                p.setColor(sel ? 0xFF20303F : 0xFFCFE9FA);
                canvas.drawText(String.valueOf(CHIPS[i]), r.centerX(), r.centerY() + 4.5f, p);
            }

            // ---- action row ----
            drawActionButton(canvas, rUndo, "UNDO", nativeCanUndo() == 1 && phase == PHASE_BET);
            drawActionButton(canvas, rDouble, "DOUBLE x2", nativeCanDouble() == 1 && phase == PHASE_BET);

            // SPIN NOW (big)
            boolean spinOn = (phase == PHASE_BET);
            p.setColor(spinOn ? 0xFF2FB7A0 : 0xFF1E5A55);
            canvas.drawRoundRect(rSpin, 12f, 12f, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2f);
            p.setColor(spinOn ? 0xFF7FF0DC : 0xFF3A7C74);
            canvas.drawRoundRect(rSpin, 12f, 12f, p);
            p.setStyle(Paint.Style.FILL);
            p.setColor(spinOn ? 0xFFFFFFFF : 0xFF7FA9A4);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(14f);
            canvas.drawText(spinOn ? "SPIN NOW" : "SPINNING", rSpin.centerX(),
                    rSpin.centerY() + 5f, p);

            // SOUND toggle
            p.setColor(0xFF12405F);
            canvas.drawRoundRect(rSound, 12f, 12f, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.5f);
            p.setColor(0xFF6FA9CE);
            canvas.drawRoundRect(rSound, 12f, 12f, p);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFFCFE9FA);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Typeface.DEFAULT);
            p.setTextSize(8f);
            canvas.drawText("SOUND", rSound.centerX(), rSound.centerY() - 3f, p);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(11f);
            p.setColor(soundOn ? 0xFF3ED67A : 0xFFF28B82);
            canvas.drawText(soundOn ? "ON" : "OFF", rSound.centerX(), rSound.centerY() + 10f, p);

            // ---- bottom row: balance / total bet / refill ----
            p.setTextAlign(Paint.Align.LEFT);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(12.5f);
            p.setColor(0xFFFFFFFF);
            float by = rRefill.centerY() + 4f;
            canvas.drawText("Balance " + balance, 12f, by, p);

            p.setColor(0xFFFFD54A);
            canvas.drawText("Bet " + totalBet, 12f + 128f, by, p);

            boolean canRefill = nativeCanRefill() == 1;
            p.setColor(canRefill ? 0xFF2E86D8 : 0xFF1A3B54);
            canvas.drawRoundRect(rRefill, 10f, 10f, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.5f);
            p.setColor(canRefill ? 0xFF9FD8F5 : 0xFF2F5670);
            canvas.drawRoundRect(rRefill, 10f, 10f, p);
            p.setStyle(Paint.Style.FILL);

            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(10f);
            p.setColor(canRefill ? 0xFFFFFFFF : 0xFF5E86A3);
            canvas.drawText("REFILL +10,000", rRefill.centerX(), rRefill.centerY() + 3.5f, p);
        }

        void drawActionButton(Canvas canvas, RectF r, String label, boolean enabled) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(enabled ? 0xFF1B5C8A : 0xFF123A55);
            canvas.drawRoundRect(r, 12f, 12f, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.5f);
            p.setColor(enabled ? 0xFF7FC6EC : 0xFF2A5670);
            canvas.drawRoundRect(r, 12f, 12f, p);
            p.setStyle(Paint.Style.FILL);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(11f);
            p.setColor(enabled ? 0xFFFFFFFF : 0xFF5E86A3);
            canvas.drawText(label, r.centerX(), r.centerY() + 4f, p);
        }

        void drawParticles(Canvas canvas, long now) {
            if (particles.isEmpty()) return;
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            for (int i = 0; i < particles.size(); i++) {
                Particle q = particles.get(i);
                if (q.bmp == null) continue;
                float age = (now - q.born) / 1e9f;
                float a = Math.max(0f, Math.min(1f, 1f - age / q.life));
                p.setAlpha((int) (255 * a));
                canvas.save();
                canvas.rotate(q.rot, q.x, q.y);
                RectF d = new RectF(q.x - q.size / 2f, q.y - q.size / 2f,
                        q.x + q.size / 2f, q.y + q.size / 2f);
                canvas.drawBitmap(q.bmp, null, d, p);
                canvas.restore();
            }
        }

        void drawFlash(Canvas canvas, long now) {
            if (now >= flashUntil || flashMsg.isEmpty()) return;
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(13f);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            float w = p.measureText(flashMsg) + 30f;
            RectF r = new RectF(VW / 2f - w / 2f, VH * 0.50f - 20f,
                    VW / 2f + w / 2f, VH * 0.50f + 20f);
            p.setColor(0xCC0B2438);
            canvas.drawRoundRect(r, 12f, 12f, p);
            p.setColor(0xFFFFFFFF);
            canvas.drawText(flashMsg, VW / 2f, VH * 0.50f + 4.5f, p);
        }
    }
}
