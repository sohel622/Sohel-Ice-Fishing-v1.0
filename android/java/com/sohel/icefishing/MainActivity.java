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
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.SoundPool;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Random;

/**
 * Sohel Ice Fishing v1.1 - free-coin wheel game.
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
    public native void nativeReset();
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
    public native int nativeAddWin(long amount);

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

        static final int PHASE_SPLASH = 3;
        static final int PHASE_BET = 0;
        static final int PHASE_SPIN = 1;
        static final int PHASE_RESULT = 2;
        static final int PHASE_BONUS = 4;

        static final float SPLASH_SECONDS = 2f;
        static final float BET_SECONDS = 10f;
        static final float SPIN_SECONDS = 5f;
        static final float RESULT_SECONDS = 3.2f;

        final long[] CHIPS = {10, 50, 100, 500};

        static final int SND_CLICK = 0;
        static final int SND_BET = 1;
        static final int SND_TICK = 2;
        static final int SND_BEEP = 3;
        static final int SND_WIN = 4;
        static final int SND_BIGWIN = 5;
        static final int SND_LOSE = 6;

        // presenter voice clips (res/raw, Bengali, generated with Sarvam TTS)
        static final int V_ROUND = 0;
        static final int V_HURRY = 1;
        static final int V_SPIN = 2;
        static final int V_BLUE = 3;
        static final int V_ORANGE = 4;
        static final int V_RED = 5;
        static final int V_WHITE = 6;
        static final int V_LIGHTBLUE = 7;
        static final int V_NOWIN = 8;
        static final int V_WIN = 9;
        static final int V_BIGWIN = 10;
        static final int V_CHAT1 = 11;
        static final int V_CHAT2 = 12;
        static final int V_CHAT3 = 13;
        static final int V_CHAT4 = 14;
        static final int V_CHAT5 = 15;
        static final int V_CHAT6 = 16;
        static final int V_BONUS = 17;
        static final int V_HELI = 18;
        static final int V_JET = 19;
        static final int V_ROBOT = 20;
        static final int V_BIGFISH = 21;

        final int[] voiceRes = {
                R.raw.voice_round, R.raw.voice_hurry, R.raw.voice_spin,
                R.raw.voice_blue, R.raw.voice_orange, R.raw.voice_red,
                R.raw.voice_white, R.raw.voice_lightblue, R.raw.voice_nowin,
                R.raw.voice_win, R.raw.voice_bigwin,
                R.raw.voice_chat1, R.raw.voice_chat2, R.raw.voice_chat3,
                R.raw.voice_chat4, R.raw.voice_chat5, R.raw.voice_chat6,
                R.raw.voice_bonus, R.raw.voice_heli, R.raw.voice_jet,
                R.raw.voice_robot, R.raw.voice_bigfish
        };
        final float[] voiceLen = {2.2f, 2.7f, 1.4f, 2.6f, 2.3f, 2.0f, 0.6f, 1.0f, 3.1f, 1.2f, 1.5f,
                2.5f, 3.9f, 1.4f, 2.6f, 3.2f, 5.0f, 2.2f, 1.2f, 1.0f, 4.2f, 2.4f};

        final int[] SEG_COLOR = {0xFFF4FAFD, 0xFF8FB6C9, 0xFF2F7FD0, 0xFFE8932A, 0xFFC0392B};
        final String[] TYPE_NAME = {"WHITE 1:1", "LIGHT BLUE 1:1", "LIL' BLUES", "BIG ORANGES", "HUGE REDS"};
        final String[] CARD_L1 = {"LIL'", "BIG", "HUGE"};
        final String[] CARD_L2 = {"BLUES", "ORANGES", "REDS"};

        final String[] FEED_NAMES = {"Rahim", "Sumon", "Tania", "Babu", "Rina", "Jahid", "Mim",
                "Rasel", "Sadia", "Faruk", "MT00009914", "huddyj", "Wally", "boosted", "ba03",
                "Deependra", "Nadia", "Kajol"};

        // ---- virtual layout (u = device px per virtual unit) -------------
        float u = 1f;
        float VW = 360f;
        float VH = 800f;

        float cx, wheelCy, wheelR;
        RectF rPresenter, rWhite, rLight, rAll, rUndo, rDouble, rChipBtn, rMenuBtn, rSpinBtn, rSound;
        RectF rMenuPanel, rMenuPlay, rMenuRefill, rMenuReset, rMenuClose, rHowtoPanel;
        final RectF[] rFish = new RectF[3];

        // ---- core mirror ------------------------------------------------
        long balance = 10000;
        long[] bets = new long[5];
        int[] wheel = new int[54];
        int[] history = new int[0];
        long totalBet = 0;
        int badgeSeg = -1;
        int badgeMul = 1;

        // ---- ui state ---------------------------------------------------
        int phase = PHASE_SPLASH;
        long phaseStartNanos = System.nanoTime();
        int lastBeepSec = -1;
        boolean hurrySaid = false;

        int chipIdx = 0;
        boolean soundOn = true;
        boolean menuOpen = false;
        boolean howtoOpen = false;

        float wheelRot = 0f;
        float spinFrom = 0f, spinTo = 0f;
        long spinStartNanos = 0L;
        long[] spinRes = null;
        int tickSeg = -1;
        long lastTickNanos = 0L;

        Bitmap wheelBmp;
        Bitmap[] fishBmp = new Bitmap[3];
        Bitmap[] cardBmp = new Bitmap[3];
        Bitmap iceBmp;

        short[][] sounds;
        SoundPool voicePool;
        int[] voiceIds = new int[22];
        long talkingUntil = 0L;

        final Handler handler = new Handler(Looper.getMainLooper());
        final Random rnd = new Random();

        String flashMsg = "";
        long flashUntil = 0L;

        // fake "other players" win feed (decoration only, coins - no money)
        long[] feedAmount = new long[6];
        int[] feedMult = new int[6];
        String[] feedName = new String[6];
        long feedTotal = 16492406L;
        long feedCount = 13232L;
        long feedNextAt = 0L;

        // ---- bonus round (underwater fish catch) ----
        static final int BONUS_N = 15;
        final float[] bX = new float[BONUS_N];
        final float[] bY = new float[BONUS_N];
        final float[] bVX = new float[BONUS_N];
        final float[] bVY = new float[BONUS_N];
        final int[] bPrize = new int[BONUS_N];
        final int[] bKind = new int[BONUS_N];   // 0 small, 1 medium, 2 big, 3 heli, 4 jet, 5 robot
        int bonusType = 2;
        long bonusBet = 0;
        boolean bonusPicked = false;
        int bonusPickIdx = -1;
        long bonusWin = 0;
        long bonusEndAt = 0;
        long bonusLastNanos = 0;
        long[] betBeforeSpin = new long[5];
        long nextChatterAt = 0;

        final ArrayList<Particle> particles = new ArrayList<>();
        long lastFrameNanos = 0L;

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
            cardBmp[0] = loadBitmap("card_blue.png");
            cardBmp[1] = loadBitmap("card_orange.png");
            cardBmp[2] = loadBitmap("card_red.png");
            iceBmp = loadBitmap("ice_cube.png");

            wheel = nativeWheel();
            buildSounds();
            buildVoice();
            seedFeed();
            refresh();
            phase = PHASE_SPLASH;
            phaseStartNanos = System.nanoTime();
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
            float m = 8f;

            cx = VW / 2f;
            wheelCy = 0.295f * VH;
            wheelR = Math.min(VW * 0.44f, 0.20f * VH);

            // presenter box (top-left) and timer ring (top-right)
            rPresenter = new RectF(8f, 8f, 104f, 72f);

            // history row: red sound button + 14 dots
            rSound = new RectF(24f - 13f, 405f - 13f, 24f + 13f, 405f + 13f);

            // two 1:1 buttons
            float top11 = 0.525f * VH;
            float h11 = 0.0875f * VH;
            float w11 = (VW - 2f * m - 10f) / 2f;
            rWhite = new RectF(m, top11, m + w11, top11 + h11);
            rLight = new RectF(m + w11 + 10f, top11, VW - m, top11 + h11);

            // three fish cards (artwork aspect 312 x 317)
            float topF = 0.625f * VH;
            float bandH = 0.15625f * VH;
            float wF = (VW - 2f * m - 16f) / 3f;
            float hF = wF * 317f / 312f;
            float yF = topF + (bandH - hF) / 2f;
            for (int i = 0; i < 3; i++) {
                float x = m + i * (wF + 8f);
                rFish[i] = new RectF(x, yF, x + wF, yF + hF);
            }

            // all bonuses
            rAll = new RectF(m, 0.79f * VH, VW - m, 0.79f * VH + 46f);

            // bottom control circles
            float cy2 = 0.886f * VH;
            float cr = 22f;
            rSpinBtn = circle(30f, cy2, cr);
            rUndo = circle(96f, cy2, cr);
            rChipBtn = circle(VW / 2f, cy2, cr);
            rDouble = circle(264f, cy2, cr);
            rMenuBtn = circle(VW - 30f, cy2, cr);

            // menu panel
            float pw = 260f, ph = 240f;
            rMenuPanel = new RectF(VW / 2f - pw / 2f, VH / 2f - ph / 2f,
                    VW / 2f + pw / 2f, VH / 2f + ph / 2f);
            float mt = rMenuPanel.top;
            rMenuPlay = new RectF(rMenuPanel.left + 16f, mt + 46f, rMenuPanel.right - 16f, mt + 90f);
            rMenuRefill = new RectF(rMenuPanel.left + 16f, mt + 98f, rMenuPanel.right - 16f, mt + 142f);
            rMenuReset = new RectF(rMenuPanel.left + 16f, mt + 150f, rMenuPanel.right - 16f, mt + 194f);
            rMenuClose = new RectF(rMenuPanel.left + 16f, mt + 202f, rMenuPanel.right - 16f, mt + 232f);

            rHowtoPanel = new RectF(VW / 2f - 150f, VH / 2f - 150f, VW / 2f + 150f, VH / 2f + 150f);
        }

        RectF circle(float x, float y, float r) {
            return new RectF(x - r, y - r, x + r, y + r);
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
        //  fake win feed (decoration)
        // ---------------------------------------------------------------
        void seedFeed() {
            int[] ms = {2, 5, 15, 50};
            for (int i = 0; i < 6; i++) {
                feedAmount[i] = 1000 + rnd.nextInt(400000);
                feedMult[i] = ms[rnd.nextInt(4)];
                feedName[i] = FEED_NAMES[rnd.nextInt(FEED_NAMES.length)];
            }
            feedNextAt = System.nanoTime() + 2500000000L;
        }

        void updateFeed(long now) {
            if (now < feedNextAt) return;
            feedNextAt = now + 2500000000L + rnd.nextInt(2000000000);
            for (int i = 5; i > 0; i--) {
                feedAmount[i] = feedAmount[i - 1];
                feedMult[i] = feedMult[i - 1];
                feedName[i] = feedName[i - 1];
            }
            int[] ms = {2, 5, 15, 50};
            feedAmount[0] = 1000 + rnd.nextInt(500000);
            feedMult[0] = ms[rnd.nextInt(4)];
            feedName[0] = FEED_NAMES[rnd.nextInt(FEED_NAMES.length)];
            feedTotal += feedAmount[0];
            feedCount += 1 + rnd.nextInt(3);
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

            // ---- snowy outer edge ----
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFFDCEFFA);
            c.drawCircle(0f, 0f, R, p);
            p.setColor(0xFFFFFFFF);
            for (int i = 0; i < 64; i++) {
                double a = Math.toRadians(i * 5.625);
                float rr = R * (0.955f + 0.03f * (float) Math.sin(i * 1.7));
                c.drawCircle((float) Math.cos(a) * rr, (float) Math.sin(a) * rr,
                        R * (0.045f + 0.012f * (float) Math.sin(i * 2.3)), p);
            }

            // ---- steel rim ----
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(R * 0.05f);
            p.setColor(0xFF8FA3B2);
            c.drawCircle(0f, 0f, R * 0.935f, p);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFFC9D8E3);
            for (int i = 0; i < 54; i++) {
                double a = Math.toRadians(i * segDeg);
                c.drawCircle((float) Math.cos(a) * R * 0.935f,
                        (float) Math.sin(a) * R * 0.935f, R * 0.011f, p);
            }

            // ---- wedges ----
            RectF oval = new RectF(-R * 0.905f, -R * 0.905f, R * 0.905f, R * 0.905f);
            for (int i = 0; i < 54; i++) {
                float start = -90f + i * segDeg - segDeg / 2f;
                p.setColor(SEG_COLOR[wheel[i]]);
                c.drawArc(oval, start, segDeg, true, p);
            }

            // thin separators
            Paint lp = new Paint(Paint.ANTI_ALIAS_FLAG);
            lp.setStyle(Paint.Style.STROKE);
            lp.setStrokeWidth(R * 0.005f);
            lp.setColor(0x66FFFFFF);
            for (int i = 0; i < 54; i++) {
                double a = Math.toRadians(-90f + i * segDeg - segDeg / 2f);
                c.drawLine(0f, 0f, (float) Math.cos(a) * R * 0.905f,
                        (float) Math.sin(a) * R * 0.905f, lp);
            }

            // ---- little leaf icons on the plain wedges (like the reference wheel) ----
            for (int i = 0; i < 54; i++) {
                if (wheel[i] > 1) continue;
                c.save();
                c.rotate(-90f + i * segDeg);
                Paint sp = new Paint(Paint.ANTI_ALIAS_FLAG);
                sp.setColor(wheel[i] == 0 ? 0x77A9D6F0 : 0xCCFFFFFF);
                float sx = R * 0.74f;
                float lh = R * 0.030f;
                float lw = R * 0.016f;
                c.save();
                c.translate(sx, 0f);
                c.rotate(-32f);
                c.drawOval(new RectF(-lh, -lw, lh, lw), sp);
                c.restore();
                c.save();
                c.translate(sx, 0f);
                c.rotate(32f);
                c.drawOval(new RectF(-lh, -lw, lh, lw), sp);
                c.restore();
                c.restore();
            }

            // ---- fish picture + name on the fish wedges ----
            Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
            tp.setTypeface(Typeface.DEFAULT_BOLD);
            tp.setTextAlign(Paint.Align.CENTER);
            tp.setColor(0xFFFFFFFF);
            tp.setTextSize(R * 0.062f);
            for (int i = 0; i < 54; i++) {
                int t = wheel[i];
                if (t < 2) continue;
                Bitmap f = fishBmp[t - 2];
                c.save();
                c.rotate(-90f + i * segDeg);
                if (f != null) {
                    RectF dst = new RectF(R * 0.66f, -R * 0.085f, R * 0.90f, R * 0.085f);
                    c.drawBitmap(f, null, dst, bmpPaint);
                }
                // name written along the wedge
                c.save();
                c.rotate(180f);   // read from the outside towards the hub
                c.drawText(TYPE_NAME[t], -R * 0.47f, R * 0.022f, tp);
                c.restore();
                c.restore();
            }

            // ---- badge (multiplier) on one fish wedge ----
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

                Paint bp2 = new Paint(Paint.ANTI_ALIAS_FLAG);
                bp2.setColor(0xFF2A1B00);
                bp2.setTypeface(Typeface.DEFAULT_BOLD);
                bp2.setTextAlign(Paint.Align.CENTER);
                bp2.setTextSize(R * 0.085f);
                c.drawText("x" + badgeMul, bx, R * 0.030f, bp2);
                c.restore();
            }

            // ---- inner rim ring ----
            Paint rp = new Paint(Paint.ANTI_ALIAS_FLAG);
            rp.setStyle(Paint.Style.STROKE);
            rp.setStrokeWidth(R * 0.012f);
            rp.setColor(0xFFFFFFFF);
            c.drawCircle(0f, 0f, R * 0.90f, rp);

            wheelBmp = bmp;
        }

        // ---------------------------------------------------------------
        //  sounds (PCM tones generated in code) + Bengali presenter voice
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

        void buildVoice() {
            try {
                voicePool = new SoundPool.Builder().setMaxStreams(2)
                        .setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_GAME)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build())
                        .build();
                for (int i = 0; i < voiceRes.length; i++) {
                    voiceIds[i] = voicePool.load(getContext(), voiceRes[i], 1);
                }
            } catch (Exception e) {
                voicePool = null;
            }
        }

        void speak(int id) {
            if (!soundOn || voicePool == null) return;
            talkingUntil = System.nanoTime() + (long) (voiceLen[id] * 1000000000f);
            try {
                voicePool.play(voiceIds[id], 1f, 1f, 1, 0, 1f);
            } catch (Exception ignored) {
            }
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
            betBeforeSpin = bets.clone();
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
            speak(V_SPIN);
        }

        void endSpin(long now) {
            wheelRot = ((spinTo % 360f) + 360f) % 360f;
            phase = PHASE_RESULT;
            phaseStartNanos = now;
            refresh();

            long won = spinRes[3];
            int type = (int) spinRes[1];

            if (type == 0) speak(V_WHITE);
            else if (type == 1) speak(V_LIGHTBLUE);
            else if (type == 2) speak(V_BLUE);
            else if (type == 3) speak(V_ORANGE);
            else if (type == 4) speak(V_RED);

            if (won > 0) {
                if (type >= 2) {
                    spawnCelebration(type);
                    sfx(SND_BIGWIN);
                    handler.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            speak(V_BIGWIN);
                        }
                    }, 1400L);
                } else {
                    sfx(SND_WIN);
                }
            } else {
                sfx(SND_LOSE);
            }

            if (type >= 2) {
                startBonus(type, now);   // fish wedge -> underwater bonus round
            }
            saveNow();
        }

        // ---------------------------------------------------------------
        //  bonus round: underwater fish catch
        // ---------------------------------------------------------------
        void startBonus(int type, long now) {
            bonusType = type;
            bonusBet = betBeforeSpin[type];
            bonusPicked = false;
            bonusPickIdx = -1;
            bonusWin = 0;
            bonusLastNanos = now;

            int[] pool = {2, 3, 4, 4, 5, 5, 8, 10, 10, 15, 20, 30, 50, 100, 250};
            for (int i = pool.length - 1; i > 0; i--) {
                int j = rnd.nextInt(i + 1);
                int t = pool[i];
                pool[i] = pool[j];
                pool[j] = t;
            }
            for (int i = 0; i < BONUS_N; i++) {
                bPrize[i] = pool[i];
                bKind[i] = pool[i] >= 250 ? 5 : pool[i] >= 100 ? 4 : pool[i] >= 50 ? 3
                        : pool[i] >= 20 ? 2 : pool[i] >= 8 ? 1 : 0;
                float sz = bonusFishSize(i);
                bX[i] = sz + rnd.nextFloat() * (VW - 2f * sz);
                bY[i] = 0.24f * VH + rnd.nextFloat() * 0.52f * VH;
                float sp = 24f + rnd.nextFloat() * 42f;
                bVX[i] = (rnd.nextBoolean() ? 1f : -1f) * sp;
                bVY[i] = (rnd.nextFloat() - 0.5f) * 18f;
            }
            phase = PHASE_BONUS;
            phaseStartNanos = now;
            speak(V_BONUS);
            sfx(SND_BIGWIN);
        }

        float bonusFishSize(int i) {
            switch (bKind[i]) {
                case 0: return 26f;
                case 1: return 32f;
                case 2: return 42f;
                case 3: return 34f;
                case 4: return 34f;
                default: return 40f;
            }
        }

        void pickBonus(int i) {
            bonusPicked = true;
            bonusPickIdx = i;
            bonusWin = bonusBet * bPrize[i];
            if (bonusWin > 0) nativeAddWin(bonusWin);
            refresh();
            saveNow();
            bonusEndAt = System.nanoTime() + 3600000000L;
            int k = bKind[i];
            if (k == 5) speak(V_ROBOT);
            else if (k == 4) speak(V_JET);
            else if (k == 3) speak(V_HELI);
            else if (k >= 1) speak(V_BIGFISH);
            sfx(k >= 2 ? SND_BIGWIN : SND_WIN);
        }

        void updateBonus(long now) {
            float dt = bonusLastNanos == 0L ? 0f : (now - bonusLastNanos) / 1e9f;
            if (dt > 0.05f) dt = 0.05f;
            bonusLastNanos = now;
            if (!bonusPicked) {
                for (int i = 0; i < BONUS_N; i++) {
                    float sz = bonusFishSize(i);
                    bX[i] += bVX[i] * dt;
                    bY[i] += bVY[i] * dt;
                    if (bX[i] < sz) { bX[i] = sz; bVX[i] = Math.abs(bVX[i]); }
                    if (bX[i] > VW - sz) { bX[i] = VW - sz; bVX[i] = -Math.abs(bVX[i]); }
                    if (bY[i] < 0.22f * VH + sz) { bY[i] = 0.22f * VH + sz; bVY[i] = Math.abs(bVY[i]); }
                    if (bY[i] > 0.84f * VH - sz) { bY[i] = 0.84f * VH - sz; bVY[i] = -Math.abs(bVY[i]); }
                }
            } else if (now >= bonusEndAt) {
                phase = PHASE_RESULT;
                phaseStartNanos = now;
                lastBeepSec = -1;
                hurrySaid = false;
            }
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
            if (phase == PHASE_SPLASH) {
                if ((now - phaseStartNanos) / 1e9f >= SPLASH_SECONDS) {
                    phase = PHASE_BET;
                    phaseStartNanos = now;
                    lastBeepSec = -1;
                    hurrySaid = false;
                    nextChatterAt = now + 4000000000L;
                    speak(V_ROUND);
                }
                return;
            }

            updateFeed(now);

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
                if (remain <= 3.0f && !hurrySaid) {
                    hurrySaid = true;
                    speak(V_HURRY);
                }
                // the presenter keeps talking on her own during betting
                if (now > nextChatterAt && now > talkingUntil) {
                    int[] chat = {V_CHAT1, V_CHAT2, V_CHAT3, V_CHAT4, V_CHAT5, V_CHAT6};
                    speak(chat[rnd.nextInt(chat.length)]);
                    nextChatterAt = now + 5000000000L + (long) (rnd.nextFloat() * 4000000000L);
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
            } else if (phase == PHASE_BONUS) {
                updateBonus(now);
            } else {
                float elapsed = (now - phaseStartNanos) / 1e9f;
                if (elapsed >= RESULT_SECONDS) {
                    phase = PHASE_BET;
                    phaseStartNanos = now;
                    lastBeepSec = -1;
                    hurrySaid = false;
                    nextChatterAt = now + 4000000000L;
                    refresh();
                    speak(V_ROUND);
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
            if (rChipBtn == null) return;

            if (howtoOpen) {
                howtoOpen = false;
                return;
            }
            if (phase == PHASE_BONUS) {
                if (!bonusPicked) {
                    for (int i = 0; i < BONUS_N; i++) {
                        float sz = bonusFishSize(i) * 0.62f;
                        if (Math.abs(x - bX[i]) < sz && Math.abs(y - bY[i]) < sz) {
                            pickBonus(i);
                            return;
                        }
                    }
                }
                return;
            }
            if (menuOpen) {
                if (rMenuPlay.contains(x, y)) {
                    menuOpen = false;
                    howtoOpen = true;
                } else if (rMenuRefill.contains(x, y)) {
                    if (nativeRefill() == 1) {
                        sfx(SND_WIN);
                        refresh();
                        saveNow();
                        menuOpen = false;
                        flash("+10,000 coins added");
                    } else {
                        flash("Refill needs balance below 100");
                    }
                } else if (rMenuReset.contains(x, y)) {
                    nativeReset();
                    refresh();
                    buildWheelBitmap();
                    saveNow();
                    menuOpen = false;
                    phase = PHASE_BET;
                    phaseStartNanos = System.nanoTime();
                    lastBeepSec = -1;
                    hurrySaid = false;
                    flash("Game reset - 10,000 coins");
                } else if (rMenuClose.contains(x, y)) {
                    menuOpen = false;
                } else if (!rMenuPanel.contains(x, y)) {
                    menuOpen = false;
                }
                return;
            }

            if (rMenuBtn.contains(x, y)) {
                menuOpen = true;
                sfx(SND_CLICK);
                return;
            }
            if (rSound.contains(x, y)) {
                soundOn = !soundOn;
                if (!soundOn && voicePool != null) {
                    for (int id : voiceIds) voicePool.stop(id);
                }
                sfx(SND_CLICK);
                saveNow();
                return;
            }
            if (rChipBtn.contains(x, y)) {
                chipIdx = (chipIdx + 1) % 4;
                sfx(SND_CLICK);
                saveNow();
                return;
            }
            if (rSpinBtn.contains(x, y)) {
                if (phase == PHASE_BET) startSpin(System.nanoTime());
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

            if (phase == PHASE_SPLASH) {
                drawSplash(canvas, now);
                canvas.restore();
                postInvalidateDelayed(16L);
                return;
            }
            if (phase == PHASE_BONUS) {
                drawBonus(canvas, now);
                canvas.restore();
                postInvalidateOnAnimation();
                return;
            }

            drawBackground(canvas);
            drawWheel(canvas);
            drawBanner(canvas, now);
            drawPresenter(canvas, now);
            drawTimerRing(canvas, now);
            drawWinFeed(canvas);
            drawHistoryRow(canvas);
            drawBetArea(canvas);
            drawControls(canvas);
            drawBottomText(canvas);
            drawParticles(canvas, now);
            drawFlash(canvas, now);
            drawMenu(canvas);

            canvas.restore();

            if (phase == PHASE_SPIN) {
                postInvalidateOnAnimation();
            } else {
                postInvalidateDelayed(33L);
            }
        }

        void drawBonus(Canvas canvas, long now) {
            Paint p = new Paint();
            p.setShader(new LinearGradient(0f, 0f, 0f, VH, 0xFF1E74A8, 0xFF04213A,
                    Shader.TileMode.CLAMP));
            canvas.drawRect(0f, 0f, VW, VH, p);
            p.setShader(null);

            // light rays from the surface
            p.setColor(0x14FFFFFF);
            for (int i = 0; i < 5; i++) {
                Path ray = new Path();
                float x0 = 20f + i * 72f;
                ray.moveTo(x0, 0f);
                ray.lineTo(x0 + 26f, 0f);
                ray.lineTo(x0 + 95f, VH * 0.78f);
                ray.lineTo(x0 - 5f, VH * 0.78f);
                ray.close();
                canvas.drawPath(ray, p);
            }

            // bubbles
            p.setColor(0x33FFFFFF);
            for (int i = 0; i < 18; i++) {
                float t = ((now / 1e9f) * (18 + i * 3) + i * 41) % (VH * 0.9f);
                float bx2 = 16f + (i * 53 % 330);
                canvas.drawCircle(bx2, VH * 0.92f - t, 1.8f + (i % 3), p);
            }

            // sand
            p.setColor(0xFFD9C48A);
            Path sand = new Path();
            sand.moveTo(0f, VH);
            sand.lineTo(0f, VH * 0.90f);
            sand.quadTo(VW * 0.5f, VH * 0.86f, VW, VH * 0.90f);
            sand.lineTo(VW, VH);
            sand.close();
            canvas.drawPath(sand, p);

            // seaweed
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(3f);
            p.setColor(0xFF2E8B57);
            for (int i = 0; i < 6; i++) {
                float sx = 18f + i * 64f;
                Path weed = new Path();
                weed.moveTo(sx, VH * 0.905f);
                weed.quadTo(sx + 9f * (float) Math.sin(now / 7e8 + i), VH * 0.85f,
                        sx, VH * 0.80f);
                canvas.drawPath(weed, p);
            }
            p.setStyle(Paint.Style.FILL);

            // fish
            Bitmap f = fishBmp[bonusType - 2];
            Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            for (int i = 0; i < BONUS_N; i++) {
                if (bonusPicked && i != bonusPickIdx) continue;
                float sz = bonusFishSize(i);
                canvas.save();
                canvas.translate(bX[i], bY[i]);
                if (bVX[i] < 0) canvas.scale(-1f, 1f);
                if (f != null) {
                    canvas.drawBitmap(f, null, new RectF(-sz, -sz, sz, sz), bp);
                } else {
                    p.setColor(0xFF3E9FE0);
                    canvas.drawCircle(0f, 0f, sz * 0.5f, p);
                }
                canvas.restore();
            }

            // header
            Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
            tp.setTextAlign(Paint.Align.CENTER);
            tp.setTypeface(Typeface.DEFAULT_BOLD);
            tp.setTextSize(20f);
            tp.setColor(0xFFFFFFFF);
            tp.setShadowLayer(5f, 0f, 2f, 0xFF04203A);
            canvas.drawText("BONUS", VW / 2f, 0.115f * VH, tp);
            tp.setTextSize(11f);
            tp.clearShadowLayer();
            tp.setColor(0xFFBEE6FA);
            canvas.drawText(bonusPicked ? "" : "TAP A FISH TO CATCH IT", VW / 2f,
                    0.145f * VH, tp);

            if (!bonusPicked) return;

            int i = bonusPickIdx;
            int k = bKind[i];
            int mult = bPrize[i];

            p.setColor(0xCC041E33);
            canvas.drawRect(0f, 0f, VW, VH, p);

            if (k >= 3) {
                drawVehicle(canvas, k, VW / 2f, 0.34f * VH, 120f, now);
            } else if (f != null) {
                canvas.save();
                canvas.translate(VW / 2f, 0.34f * VH);
                canvas.drawBitmap(f, null, new RectF(-70f, -70f, 70f, 70f), bp);
                canvas.restore();
            }

            tp.setShadowLayer(6f, 0f, 3f, 0xFF04203A);
            tp.setTextSize(46f);
            tp.setColor(0xFFFFD54A);
            canvas.drawText("x" + mult, VW / 2f, 0.55f * VH, tp);

            tp.setTextSize(13f);
            tp.setColor(0xFFEAF7FF);
            canvas.drawText(k == 5 ? "ROBOT" : k == 4 ? "FIGHTER JET" : k == 3 ? "HELICOPTER"
                    : k == 2 ? "BIG FISH" : k == 1 ? "MEDIUM FISH" : "SMALL FISH",
                    VW / 2f, 0.59f * VH, tp);

            tp.setShadowLayer(4f, 0f, 2f, 0xFF04203A);
            tp.setTextSize(20f);
            tp.setColor(0xFFFFFFFF);
            if (bonusWin > 0) {
                canvas.drawText("+" + bonusWin + " COINS", VW / 2f, 0.66f * VH, tp);
            } else {
                tp.setTextSize(13f);
                canvas.drawText("NO BET ON " + TYPE_NAME[bonusType], VW / 2f, 0.66f * VH, tp);
            }
        }

        void drawVehicle(Canvas canvas, int kind, float cx2, float cy2, float s, long now) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            if (kind == 3) {          // helicopter
                p.setColor(0xFFEAF7FF);
                canvas.drawOval(new RectF(cx2 - s * 0.50f, cy2 - s * 0.20f,
                        cx2 + s * 0.30f, cy2 + s * 0.22f), p);
                canvas.drawRect(cx2 + s * 0.26f, cy2 - s * 0.08f, cx2 + s * 0.85f,
                        cy2 + s * 0.04f, p);
                p.setColor(0xFF9FD8F5);
                float spin = (float) Math.abs(Math.sin(now / 9e7));
                canvas.drawRect(cx2 - s * (0.6f + 0.25f * spin), cy2 - s * 0.42f,
                        cx2 + s * (0.4f + 0.25f * spin), cy2 - s * 0.36f, p);
                canvas.drawRect(cx2 - s * 0.03f, cy2 - s * 0.36f, cx2 + s * 0.03f,
                        cy2 - s * 0.20f, p);
                p.setColor(0xFF1B3B55);
                canvas.drawCircle(cx2 + s * 0.05f, cy2 - s * 0.02f, s * 0.10f, p);
                canvas.drawRect(cx2 - s * 0.45f, cy2 + s * 0.24f, cx2 + s * 0.25f,
                        cy2 + s * 0.30f, p);
            } else if (kind == 4) {   // fighter jet
                Path jet = new Path();
                jet.moveTo(cx2, cy2 - s * 0.60f);
                jet.lineTo(cx2 + s * 0.20f, cy2 + s * 0.05f);
                jet.lineTo(cx2 + s * 0.80f, cy2 + s * 0.28f);
                jet.lineTo(cx2 + s * 0.20f, cy2 + s * 0.32f);
                jet.lineTo(cx2 + s * 0.12f, cy2 + s * 0.55f);
                jet.lineTo(cx2 - s * 0.12f, cy2 + s * 0.55f);
                jet.lineTo(cx2 - s * 0.20f, cy2 + s * 0.32f);
                jet.lineTo(cx2 - s * 0.80f, cy2 + s * 0.28f);
                jet.lineTo(cx2 - s * 0.20f, cy2 + s * 0.05f);
                jet.close();
                p.setColor(0xFFEAF7FF);
                canvas.drawPath(jet, p);
                p.setColor(0xFF9FD8F5);
                canvas.drawCircle(cx2, cy2 + s * 0.02f, s * 0.09f, p);
            } else {                   // robot
                p.setColor(0xFFB9D9EC);
                canvas.drawRoundRect(new RectF(cx2 - s * 0.26f, cy2 - s * 0.58f,
                        cx2 + s * 0.26f, cy2 - s * 0.16f), 6f, 6f, p);
                canvas.drawRoundRect(new RectF(cx2 - s * 0.40f, cy2 - s * 0.12f,
                        cx2 + s * 0.40f, cy2 + s * 0.46f), 7f, 7f, p);
                canvas.drawRect(cx2 - s * 0.60f, cy2 - s * 0.08f, cx2 - s * 0.40f,
                        cy2 + s * 0.30f, p);
                canvas.drawRect(cx2 + s * 0.40f, cy2 - s * 0.08f, cx2 + s * 0.60f,
                        cy2 + s * 0.30f, p);
                p.setColor(0xFF0E3A57);
                canvas.drawCircle(cx2 - s * 0.12f, cy2 - s * 0.37f, s * 0.06f, p);
                canvas.drawCircle(cx2 + s * 0.12f, cy2 - s * 0.37f, s * 0.06f, p);
                p.setColor(0xFF9FD8F5);
                canvas.drawRect(cx2 - s * 0.18f, cy2 - s * 0.02f, cx2 + s * 0.18f,
                        cy2 + s * 0.14f, p);
            }
        }

        void drawSplash(Canvas canvas, long now) {
            Paint p = new Paint();
            p.setShader(new LinearGradient(0f, 0f, 0f, VH, 0xFFCDE8F6, 0xFF5E93B0,
                    Shader.TileMode.CLAMP));
            canvas.drawRect(0f, 0f, VW, VH, p);
            p.setShader(null);

            float t = (now - phaseStartNanos) / 1e9f;
            float a = Math.min(1f, t / 0.35f);
            float sc = 0.90f + 0.10f * Math.min(1f, t / 0.45f);

            canvas.save();
            canvas.scale(sc, sc, VW / 2f, VH * 0.46f);

            Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
            tp.setTypeface(Typeface.DEFAULT_BOLD);
            tp.setTextAlign(Paint.Align.CENTER);
            tp.setTextSize(58f);
            tp.setColor(0xFFFFFFFF);
            tp.setAlpha((int) (255 * a));
            tp.setShadowLayer(8f, 0f, 4f, 0xFF1E4A66);
            canvas.drawText("SOHEL", VW / 2f, VH * 0.46f, tp);

            // moving shine across the letters
            float x0 = -120f + (t / SPLASH_SECONDS) * (VW + 240f);
            tp.clearShadowLayer();
            tp.setShader(new LinearGradient(x0, 0f, x0 + 110f, 0f,
                    new int[]{0x00FFFFFF, 0xCCBFF3FF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
            canvas.drawText("SOHEL", VW / 2f, VH * 0.46f, tp);
            canvas.restore();
        }

        void drawBackground(Canvas canvas) {
            Paint p = new Paint();
            p.setShader(new LinearGradient(0f, 0f, 0f, VH, 0xFFCDE8F6, 0xFF6E93A8,
                    Shader.TileMode.CLAMP));
            canvas.drawRect(0f, 0f, VW, VH, p);

            p.setShader(null);
            p.setColor(0x33FFFFFF);
            canvas.drawCircle(VW * 0.08f, VH * 0.16f, VW * 0.26f, p);
            canvas.drawCircle(VW * 0.96f, VH * 0.40f, VW * 0.22f, p);
            canvas.drawCircle(VW * 0.04f, VH * 0.74f, VW * 0.18f, p);
        }

        void drawWheel(Canvas canvas) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

            p.setColor(0x33FFFFFF);
            canvas.drawCircle(cx, wheelCy, wheelR * 1.06f, p);

            if (wheelBmp != null) {
                canvas.save();
                canvas.rotate(wheelRot, cx, wheelCy);
                RectF dst = new RectF(cx - wheelR, wheelCy - wheelR, cx + wheelR, wheelCy + wheelR);
                canvas.drawBitmap(wheelBmp, null, dst, null);
                canvas.restore();
            }

            // hub
            float hubR = wheelR * 0.205f;
            p.setShader(new RadialGradient(cx, wheelCy - hubR * 0.3f, hubR * 1.4f,
                    0xFFFFFFFF, 0xFFA9CFE6, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, wheelCy, hubR, p);
            p.setShader(null);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(hubR * 0.09f);
            p.setColor(0xFF7FAFCC);
            canvas.drawCircle(cx, wheelCy, hubR, p);
            p.setStyle(Paint.Style.FILL);

            p.setColor(0xFF1C5A80);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(hubR * 0.52f);
            canvas.drawText("ICE", cx, wheelCy + hubR * 0.02f, p);
            p.setTextSize(hubR * 0.38f);
            canvas.drawText("FISHING", cx, wheelCy + hubR * 0.52f, p);

            // pointer at the top
            float top = wheelCy - wheelR;
            Path path = new Path();
            path.moveTo(cx, top + wheelR * 0.10f);
            path.lineTo(cx - wheelR * 0.075f, top - wheelR * 0.10f);
            path.lineTo(cx + wheelR * 0.075f, top - wheelR * 0.10f);
            path.close();

            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFFEAF3F8);
            canvas.drawPath(path, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(wheelR * 0.022f);
            p.setColor(0xFF33566E);
            canvas.drawPath(path, p);

            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFFF7FCFF);
            canvas.drawCircle(cx, top - wheelR * 0.12f, wheelR * 0.045f, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(wheelR * 0.015f);
            p.setColor(0xFF33566E);
            canvas.drawCircle(cx, top - wheelR * 0.12f, wheelR * 0.045f, p);
        }

        void drawBanner(Canvas canvas, long now) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Typeface.DEFAULT_BOLD);

            if (phase == PHASE_BET) {
                p.setTextSize(21f);
                p.setColor(0xFFFFFFFF);
                p.setShadowLayer(6f, 0f, 3f, 0xFF0E3348);
                canvas.drawText("PLACE YOUR BETS", VW / 2f, 0.445f * VH, p);

                p.clearShadowLayer();
                p.setTypeface(Typeface.DEFAULT);
                p.setTextSize(10f);
                p.setColor(0xFFEAF7FF);
                if (badgeSeg >= 0 && badgeMul > 1) {
                    canvas.drawText("BADGE: " + TYPE_NAME[wheel[badgeSeg]] + "  x" + badgeMul,
                            VW / 2f, 0.472f * VH, p);
                }
            } else if (phase == PHASE_SPIN) {
                p.setTextSize(21f);
                p.setColor(0xFFFFFFFF);
                p.setShadowLayer(6f, 0f, 3f, 0xFF0E3348);
                canvas.drawText("SPINNING ...", VW / 2f, 0.445f * VH, p);
            } else if (spinRes != null) {
                int type = (int) spinRes[1];
                long won = spinRes[3];
                long bet = spinRes[2];
                int bmul = (int) spinRes[5];

                p.setTextSize(21f);
                p.setColor(0xFFFFFFFF);
                p.setShadowLayer(6f, 0f, 3f, 0xFF0E3348);
                String head = TYPE_NAME[type];
                if (bmul > 1) head = head + "  x" + bmul;
                canvas.drawText(head, VW / 2f, 0.445f * VH, p);

                p.clearShadowLayer();
                p.setTextSize(12.5f);
                if (won > 0) {
                    p.setColor(0xFFFFE082);
                    canvas.drawText("YOU WON " + won + " COINS", VW / 2f, 0.472f * VH, p);
                } else {
                    p.setColor(0xFFEAF7FF);
                    canvas.drawText(bet > 0 ? "NO WIN THIS ROUND" : "NO BET PLACED",
                            VW / 2f, 0.472f * VH, p);
                }
            }
        }

        void drawTimerRing(Canvas canvas, long now) {
            float rx = VW - 40f;
            float ry = 42f;
            float rr = 26f;

            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xAA2C4A5E);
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
            p.setStrokeWidth(7f);
            p.setColor(0x33FFFFFF);
            canvas.drawCircle(rx, ry, rr - 4f, p);

            if (frac > 0f) {
                p.setColor(0xFF3ED67A);
                RectF o = new RectF(rx - rr + 4f, ry - rr + 4f, rx + rr - 4f, ry + rr - 4f);
                canvas.drawArc(o, -90f, 360f * frac, false, p);
            }

            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFFFFFFFF);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(22f);
            canvas.drawText(label, rx, ry + 7.5f, p);
        }

        void drawPresenter(Canvas canvas, long now) {
            RectF r = rPresenter;
            float cxp = r.centerX();
            float cyp = r.centerY();

            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setShader(new LinearGradient(r.left, r.top, r.left, r.bottom,
                    0xFFA9D8F0, 0xFF3E7FA8, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(r, 10f, 10f, p);
            p.setShader(null);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2.5f);
            p.setColor(0xFFEAF7FF);
            canvas.drawRoundRect(r, 10f, 10f, p);
            p.setStyle(Paint.Style.FILL);

            // shoulders
            p.setColor(0xFF2E5F7F);
            canvas.drawRoundRect(new RectF(cxp - 26f, r.bottom - 16f, cxp + 26f, r.bottom + 8f),
                    12f, 12f, p);
            // neck
            p.setColor(0xFFE3B58C);
            canvas.drawRect(cxp - 6f, r.bottom - 26f, cxp + 6f, r.bottom - 13f, p);
            // head
            canvas.drawCircle(cxp, cyp - 1f, 17f, p);
            // fur hat
            p.setColor(0xFF1F4F6E);
            canvas.drawRoundRect(new RectF(cxp - 19f, cyp - 22f, cxp + 19f, cyp - 7f),
                    7f, 7f, p);
            p.setColor(0xFF3C7CA3);
            canvas.drawRoundRect(new RectF(cxp - 19f, cyp - 12f, cxp + 19f, cyp - 5f),
                    4f, 4f, p);
            // eyes
            p.setColor(0xFF17293A);
            canvas.drawCircle(cxp - 6f, cyp - 1f, 2.2f, p);
            canvas.drawCircle(cxp + 6f, cyp - 1f, 2.2f, p);
            // mouth (moves while the presenter speaks)
            p.setColor(0xFF7A2B2B);
            boolean talking = now < talkingUntil;
            if (talking) {
                float open = 2.5f + 4.5f * Math.abs((float) Math.sin(now / 1e9 * 16.0));
                canvas.drawOval(new RectF(cxp - 5.5f, cyp + 5f, cxp + 5.5f, cyp + 5f + open), p);
            } else {
                canvas.drawRoundRect(new RectF(cxp - 5f, cyp + 6f, cxp + 5f, cyp + 9f),
                        1.5f, 1.5f, p);
            }

            // speaking waves
            if (talking) {
                Paint wp = new Paint(Paint.ANTI_ALIAS_FLAG);
                wp.setStyle(Paint.Style.STROKE);
                wp.setStrokeWidth(1.6f);
                wp.setColor(0xCCFFFFFF);
                float t = (now / 1e9f) % 1f;
                for (int i = 0; i < 2; i++) {
                    float rad = 4f + ((t + i * 0.5f) % 1f) * 8f;
                    canvas.drawArc(new RectF(r.right - 26f - rad, r.top + 10f - rad,
                            r.right - 26f + rad, r.top + 10f + rad), -50f, 100f, false, wp);
                }
            }
        }

        void drawWinFeed(Canvas canvas) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setShadowLayer(3f, 0f, 1f, 0xFF123047);
            p.setTextAlign(Paint.Align.LEFT);

            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(9.5f);
            p.setColor(0xFFFFFFFF);
            canvas.drawText(String.format(Locale.US, "%,d", feedCount) + "  WON  "
                    + String.format(Locale.US, "%,d", feedTotal), 10f, 86f, p);

            p.setTextSize(8.5f);
            float y = 100f;
            for (int i = 0; i < 6; i++) {
                String amt = String.format(Locale.US, "%,d", feedAmount[i]);
                p.setTypeface(Typeface.DEFAULT_BOLD);
                p.setColor(0xFFFFD54A);
                canvas.drawText(amt, 10f, y, p);
                float w = p.measureText(amt);

                String mul = feedMult[i] + "x";
                p.setColor(0xFFFFFFFF);
                canvas.drawText(mul, 10f + w + 6f, y, p);
                float w2 = p.measureText(mul);

                p.setTypeface(Typeface.DEFAULT);
                p.setColor(0xFFDCEAF5);
                canvas.drawText(feedName[i], 10f + w + 6f + w2 + 6f, y, p);
                y += 12.5f;
            }
        }

        void drawHistoryRow(Canvas canvas) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

            // red speaker button = sound on/off
            float sx = rSound.centerX();
            float sy = rSound.centerY();
            p.setColor(soundOn ? 0xFFE2574C : 0xFF7A8B96);
            canvas.drawCircle(sx, sy, 13f, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.5f);
            p.setColor(0xFFFFFFFF);
            canvas.drawCircle(sx, sy, 13f, p);
            p.setStyle(Paint.Style.FILL);

            p.setColor(0xFFFFFFFF);
            Path sp = new Path();
            sp.moveTo(sx - 5f, sy - 2.5f);
            sp.lineTo(sx - 1.5f, sy - 2.5f);
            sp.lineTo(sx + 2.5f, sy - 6f);
            sp.lineTo(sx + 2.5f, sy + 6f);
            sp.lineTo(sx - 1.5f, sy + 2.5f);
            sp.lineTo(sx - 5f, sy + 2.5f);
            sp.close();
            canvas.drawPath(sp, p);
            if (soundOn) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(1.3f);
                canvas.drawArc(new RectF(sx + 1f, sy - 5f, sx + 8f, sy + 5f), -55f, 110f, false, p);
                p.setStyle(Paint.Style.FILL);
            }

            // history dots (newest first)
            float x0 = 46f;
            float step = (VW - 8f - x0) / 14f;
            float cy2 = 405f;
            for (int i = 0; i < 14; i++) {
                float dx = x0 + step * (i + 0.5f);
                if (i < history.length) {
                    int t = wheel[history[i]];
                    p.setColor(SEG_COLOR[t]);
                    canvas.drawCircle(dx, cy2, 6f, p);
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(1.2f);
                    p.setColor(0x88FFFFFF);
                    canvas.drawCircle(dx, cy2, 6f, p);
                    p.setStyle(Paint.Style.FILL);
                } else {
                    p.setColor(0x66FFFFFF);
                    canvas.drawCircle(dx, cy2, 5f, p);
                }
            }
        }

        void drawBetArea(Canvas canvas) {
            drawOneToOne(canvas, rWhite, "WHITE", 0xFFF6FBFF, 0xFFC4DBE9, 0xFF1B3B55, bets[0]);
            drawOneToOne(canvas, rLight, "LIGHT BLUE", 0xFFB3D9EE, 0xFF6FA9CE, 0xFF0E2B42, bets[1]);

            drawFishCard(canvas, rFish[0], 0, 0xFF2E86D8, 0xFF16538F, bets[2]);
            drawFishCard(canvas, rFish[1], 1, 0xFFE8932A, 0xFF9C5A05, bets[3]);
            drawFishCard(canvas, rFish[2], 2, 0xFFC0392B, 0xFF7E1E16, bets[4]);

            // ALL BONUSES
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setShader(new LinearGradient(rAll.left, rAll.top, rAll.right, rAll.bottom,
                    0xFFB4713A, 0xFF7A4520, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(rAll, 12f, 12f, p);
            p.setShader(null);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2f);
            p.setColor(0xFFE9B36A);
            canvas.drawRoundRect(rAll, 12f, 12f, p);
            p.setStyle(Paint.Style.FILL);

            // chip icon
            float icx = rAll.left + 44f;
            float icy = rAll.centerY();
            p.setColor(0xFFE9B36A);
            canvas.drawCircle(icx, icy, 9f, p);
            p.setColor(0xFF7A4520);
            canvas.drawCircle(icx, icy, 5f, p);
            p.setColor(0xFFE9B36A);
            canvas.drawCircle(icx, icy, 2f, p);

            p.setColor(0xFFFFFFFF);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(16f);
            canvas.drawText("ALL BONUSES", rAll.centerX() + 10f, rAll.centerY() + 6f, p);

            long fishBet = bets[2] + bets[3] + bets[4];
            if (fishBet > 0) {
                drawBadgePill(canvas, rAll.right - 8f, rAll.centerY(), fishBet);
            }
        }

        void drawOneToOne(Canvas canvas, RectF r, String label, int fill, int border,
                          int textColor, long betAmount) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(fill);
            canvas.drawRoundRect(r, 12f, 12f, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2.5f);
            p.setColor(border);
            canvas.drawRoundRect(r, 12f, 12f, p);
            p.setStyle(Paint.Style.FILL);

            // fish tail icon
            float tcx = r.left + r.width() * 0.30f;
            float tcy = r.centerY() - 4f;
            float s = r.height() * 0.26f;
            Path tail = new Path();
            tail.moveTo(tcx + s * 0.55f, tcy);
            tail.lineTo(tcx - s * 0.55f, tcy - s * 0.85f);
            tail.lineTo(tcx - s * 0.25f, tcy);
            tail.lineTo(tcx - s * 0.55f, tcy + s * 0.85f);
            tail.close();
            p.setColor(textColor);
            p.setAlpha(120);
            canvas.drawPath(tail, p);
            p.setAlpha(255);

            p.setColor(textColor);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(17f);
            canvas.drawText("1:1", r.left + r.width() * 0.72f, r.centerY() - 2f, p);

            p.setTypeface(Typeface.DEFAULT);
            p.setTextSize(8.5f);
            p.setColor(textColor);
            p.setAlpha(170);
            canvas.drawText(label, r.centerX(), r.bottom - 8f, p);
            p.setAlpha(255);

            if (betAmount > 0) {
                drawBadgePill(canvas, r.right - 8f, r.top + 14f, betAmount);
            }
        }

        void drawFishCard(Canvas canvas, RectF r, int fishIdx, int fill, int border,
                          long betAmount) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            Bitmap art = cardBmp[fishIdx];

            if (art != null) {
                // card artwork (LIL' BLUES / BIG ORANGES / HUGE REDS)
                canvas.save();
                Path clip = new Path();
                clip.addRoundRect(r, 12f, 12f, Path.Direction.CW);
                canvas.clipPath(clip);
                Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
                canvas.drawBitmap(art, null, r, bp);
                canvas.restore();

                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2.5f);
                p.setColor(0xFFEAF7FF);
                canvas.drawRoundRect(r, 12f, 12f, p);
                p.setStyle(Paint.Style.FILL);
            } else {
                // fallback when the artwork is missing
                p.setShader(new LinearGradient(r.left, r.top, r.left, r.bottom,
                        fill, border, Shader.TileMode.CLAMP));
                canvas.drawRoundRect(r, 12f, 12f, p);
                p.setShader(null);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2.5f);
                p.setColor(0xFFEAF7FF);
                canvas.drawRoundRect(r, 12f, 12f, p);
                p.setStyle(Paint.Style.FILL);

                Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
                tp.setTypeface(Typeface.DEFAULT_BOLD);
                tp.setTextAlign(Paint.Align.CENTER);
                tp.setColor(0xFFFFFFFF);
                tp.setTextSize(15f);
                canvas.drawText(CARD_L1[fishIdx], r.centerX(), r.top + 44f, tp);
                canvas.drawText(CARD_L2[fishIdx], r.centerX(), r.top + 62f, tp);
            }

            // bet amount sits on the BONUS strip
            if (betAmount > 0) {
                RectF strip = new RectF(r.left + r.width() * 0.16f,
                        r.bottom - r.height() * 0.125f,
                        r.right - r.width() * 0.16f,
                        r.bottom - r.height() * 0.018f);
                p.setColor(0xFFFFD54A);
                canvas.drawRoundRect(strip, 5f, 5f, p);
                p.setColor(0xFF1B2A38);
                p.setTextAlign(Paint.Align.CENTER);
                p.setTypeface(Typeface.DEFAULT_BOLD);
                p.setTextSize(10.5f);
                canvas.drawText("BET " + betAmount, strip.centerX(), strip.centerY() + 4f, p);
            }
        }

        void drawBadgePill(Canvas canvas, float rightX, float cy, long amount) {
            String s = String.valueOf(amount);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(10f);
            p.setTextAlign(Paint.Align.CENTER);
            float w = p.measureText(s) + 12f;
            float h = 16f;
            RectF b = new RectF(rightX - w, cy - h / 2f, rightX, cy + h / 2f);
            p.setColor(0xFFFFD54A);
            canvas.drawRoundRect(b, 8f, 8f, p);
            p.setColor(0xFF1B2A38);
            canvas.drawText(s, b.centerX(), b.centerY() + 3.5f, p);
        }

        void drawControls(Canvas canvas) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

            // SPIN NOW - circular arrow button
            drawCircleButton(canvas, rSpinBtn, phase == PHASE_BET);
            float sx = rSpinBtn.centerX();
            float sy = rSpinBtn.centerY();
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2.6f);
            p.setColor(phase == PHASE_BET ? 0xFFFFFFFF : 0x77FFFFFF);
            canvas.drawArc(new RectF(sx - 9f, sy - 9f, sx + 9f, sy + 9f), -60f, 300f, false, p);
            p.setStyle(Paint.Style.FILL);
            canvas.drawCircle(sx + 5.5f, sy - 8f, 3.2f, p);

            // UNDO
            drawCircleButton(canvas, rUndo, nativeCanUndo() == 1 && phase == PHASE_BET);
            float ux = rUndo.centerX();
            float uy = rUndo.centerY();
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2.4f);
            p.setColor(nativeCanUndo() == 1 && phase == PHASE_BET ? 0xFFFFFFFF : 0x77FFFFFF);
            canvas.drawArc(new RectF(ux - 8f, uy - 8f, ux + 8f, uy + 8f), 30f, 250f, false, p);
            p.setStyle(Paint.Style.FILL);
            canvas.drawCircle(ux - 7f, uy - 2f, 3f, p);

            // chip button (tap to change chip)
            p.setColor(0xFF14405F);
            canvas.drawCircle(rChipBtn.centerX(), rChipBtn.centerY(), 21f, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2.4f);
            p.setColor(0xFFFFD54A);
            canvas.drawCircle(rChipBtn.centerX(), rChipBtn.centerY(), 21f, p);
            canvas.drawCircle(rChipBtn.centerX(), rChipBtn.centerY(), 15f, p);
            p.setStyle(Paint.Style.FILL);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(14f);
            p.setColor(0xFFFFD54A);
            canvas.drawText(String.valueOf(CHIPS[chipIdx]), rChipBtn.centerX(),
                    rChipBtn.centerY() + 5f, p);

            // DOUBLE x2
            drawCircleButton(canvas, rDouble, nativeCanDouble() == 1 && phase == PHASE_BET);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(13f);
            p.setColor(nativeCanDouble() == 1 && phase == PHASE_BET ? 0xFFFFFFFF : 0x77FFFFFF);
            canvas.drawText("x2", rDouble.centerX(), rDouble.centerY() + 4.5f, p);

            // MENU (hamburger)
            drawCircleButton(canvas, rMenuBtn, true);
            p.setColor(0xFFFFFFFF);
            for (int i = -1; i <= 1; i++) {
                canvas.drawRect(rMenuBtn.centerX() - 8f, rMenuBtn.centerY() + i * 5.5f - 1.2f,
                        rMenuBtn.centerX() + 8f, rMenuBtn.centerY() + i * 5.5f + 1.2f, p);
            }

            // labels
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(9f);
            p.setColor(0xFFEAF7FF);
            canvas.drawText("UNDO", 138f, rUndo.centerY() + 3f, p);
            canvas.drawText("DOUBLE", 222f, rDouble.centerY() + 3f, p);
        }

        void drawCircleButton(Canvas canvas, RectF r, boolean enabled) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(enabled ? 0xFF1B5C8A : 0xFF2C5470);
            canvas.drawCircle(r.centerX(), r.centerY(), r.width() / 2f, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2f);
            p.setColor(enabled ? 0xFF9FD8F5 : 0xFF4A7692);
            canvas.drawCircle(r.centerX(), r.centerY(), r.width() / 2f, p);
            p.setStyle(Paint.Style.FILL);
        }

        void drawBottomText(Canvas canvas) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setTextAlign(Paint.Align.LEFT);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(14f);
            p.setColor(0xFFFFFFFF);
            p.setShadowLayer(3f, 0f, 1f, 0xFF123047);
            canvas.drawText("Total Bet  " + totalBet, 10f, 0.94f * VH, p);
            canvas.drawText("Balance  " + balance, 10f, 0.965f * VH, p);
            p.clearShadowLayer();

            p.setTextAlign(Paint.Align.RIGHT);
            p.setTextSize(11f);
            p.setColor(0xFFEAF7FF);
            canvas.drawText("# " + String.format(Locale.US, "%06d", feedCount % 1000000), VW - 10f,
                    0.94f * VH, p);
            p.setTextSize(10f);
            p.setColor(0xFFCFE9FA);
            canvas.drawText("Ice Fishing  " + CHIPS[0] + " - 500,000", VW - 10f, 0.965f * VH, p);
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

        void drawMenu(Canvas canvas) {
            if (howtoOpen) {
                Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
                p.setColor(0xCC061E33);
                canvas.drawRect(0f, 0f, VW, VH, p);

                p.setColor(0xFF0F3A57);
                canvas.drawRoundRect(rHowtoPanel, 14f, 14f, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2f);
                p.setColor(0xFF6FA9CE);
                canvas.drawRoundRect(rHowtoPanel, 14f, 14f, p);
                p.setStyle(Paint.Style.FILL);

                p.setTextAlign(Paint.Align.CENTER);
                p.setTypeface(Typeface.DEFAULT_BOLD);
                p.setTextSize(15f);
                p.setColor(0xFFFFD54A);
                canvas.drawText("HOW TO PLAY", VW / 2f, rHowtoPanel.top + 30f, p);

                String[] lines = {
                        "Tap a card to place the selected chip.",
                        "Tap the chip (bottom centre) to change it:",
                        "10 / 50 / 100 / 500.",
                        "",
                        "WHITE 1:1 and LIGHT BLUE 1:1 pay 2x.",
                        "LIL' BLUES 5x  -  BIG ORANGES 15x  -  HUGE REDS 50x.",
                        "A gold badge (x2 - x10) on a fish segment",
                        "multiplies that fish payout.",
                        "ALL BONUSES splits the chip over the 3 fish.",
                        "UNDO removes the last bet.  x2 doubles every bet.",
                        "",
                        "Free coins only - no real money.",
                        "Refill +10,000 is in this menu when the",
                        "balance is below 100 coins."
                };
                p.setTypeface(Typeface.DEFAULT);
                p.setTextSize(9.5f);
                p.setColor(0xFFEAF7FF);
                p.setTextAlign(Paint.Align.LEFT);
                float y = rHowtoPanel.top + 54f;
                for (String s : lines) {
                    canvas.drawText(s, rHowtoPanel.left + 14f, y, p);
                    y += 13f;
                }
                p.setTextAlign(Paint.Align.CENTER);
                p.setTypeface(Typeface.DEFAULT_BOLD);
                p.setColor(0xFFFFD54A);
                canvas.drawText("TAP ANYWHERE TO CLOSE", VW / 2f, rHowtoPanel.bottom - 14f, p);
                return;
            }

            if (!menuOpen) return;

            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(0xCC061E33);
            canvas.drawRect(0f, 0f, VW, VH, p);

            p.setColor(0xFF0F3A57);
            canvas.drawRoundRect(rMenuPanel, 14f, 14f, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(2f);
            p.setColor(0xFF6FA9CE);
            canvas.drawRoundRect(rMenuPanel, 14f, 14f, p);
            p.setStyle(Paint.Style.FILL);

            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(16f);
            p.setColor(0xFFFFD54A);
            canvas.drawText("MENU", VW / 2f, rMenuPanel.top + 30f, p);

            drawMenuRow(canvas, rMenuPlay, "HOW TO PLAY", true);
            drawMenuRow(canvas, rMenuRefill, "REFILL +10,000", nativeCanRefill() == 1);
            drawMenuRow(canvas, rMenuReset, "RESET GAME", true);
            drawMenuRow(canvas, rMenuClose, "CLOSE", true);
        }

        void drawMenuRow(Canvas canvas, RectF r, String label, boolean enabled) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(enabled ? 0xFF1B5C8A : 0xFF2C5470);
            canvas.drawRoundRect(r, 10f, 10f, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.5f);
            p.setColor(enabled ? 0xFF9FD8F5 : 0xFF4A7692);
            canvas.drawRoundRect(r, 10f, 10f, p);
            p.setStyle(Paint.Style.FILL);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(13f);
            p.setColor(enabled ? 0xFFFFFFFF : 0xFF7C9AB0);
            canvas.drawText(label, r.centerX(), r.centerY() + 4.5f, p);
        }
    }
}
