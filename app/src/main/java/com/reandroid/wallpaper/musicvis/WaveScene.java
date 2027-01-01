package com.reandroid.wallpaper.musicvis;

import android.content.Context;
import android.content.SharedPreferences;

import com.reandroid.utils.Mat4;

import java.util.Random;

/**
 * Pure-logic waveform scene for vis2 (PCM) and vis3 (FFT).
 * Contains ALL data processing, idle/fade, buffer building, and MVP computation.
 * Has ZERO GL imports.
 */
public final class WaveScene extends AudioVisBase {
    public enum Mode {
        PCM,
        FFT
    }

    static final int LINE_COUNT = 1024;
    private static final int FADEOUT_LENGTH = 100;
    private static final float FADEOUT_FACTOR = 0.95f;
    private static final int FADEIN_LENGTH = 15;

    static final float REFERENCE_FPS = 30f;
    static final int FALL_STEP = 800;
    static final float FALL_DECAY = 0.95f;

    private static final String PREF_SPECTRUM_BAR_HEIGHT = "musicvis_spectrum_bar_height";
    private static final int DEFAULT_BAR_HEIGHT = 100;
    private volatile float mSpectrumBarScale = 1f;

    private static final String PREF_SYMMETRY = "vis3_symmetry";
    private static final String LEGACY_PREF_KALEIDOSCOPE = "vis3_kaleidoscope";
    private static final String PREF_MULTICOLOR = "musicvis_multicolor";

    enum Symmetry {
        NONE(0),
        KALEIDOSCOPE(8),
        CROSS(4),
        X(2);

        final int copies;

        Symmetry(int copies) {
            this.copies = copies;
        }

        boolean usesAdditiveBlending() {
            return this == KALEIDOSCOPE || this == CROSS;
        }
    }

    volatile Symmetry mSymmetry = Symmetry.NONE;
    final float[][] mSymmetryMvps = new float[Symmetry.KALEIDOSCOPE.copies][16];
    private final float[] mSymmetryModel = new float[16];

    final Mode mMode;

    final float[] mPointData = new float[LINE_COUNT * 8];
    final float[] mPositions = new float[LINE_COUNT * 2 * 2];
    final float[] mTexCoords = new float[LINE_COUNT * 2 * 2];
    final float[] mAdjustData = new float[LINE_COUNT * 2 * 3];

    final float[] mProj = new float[16];
    final float[] mModel = new float[16];
    final float[] mMvp = new float[16];

    int mIdle = 0;
    int mWaveCounter = 0;
    private float mBeatAngle;
    private volatile float mPageOffset;
    private volatile float mScrollStep = -1f;
    volatile String mRotationMode = PageRotation.MODE_LEGACY;
    boolean mSlowFall;
    volatile boolean mMulticolor;

    private final BeatDetector mBeatDetector = new BeatDetector();
    private final BeatRotation mBeatRotation = new BeatRotation();
    private final float[] mPreviousLowBins = new float[64];
    private boolean mFluxPrimed;
    private long mLastUpdateMs = -1L;

    int fadeoutcounter = 0;
    int fadeincounter = 0;
    int wave1pos = 0, wave1amp = 0;
    int wave2pos = 0, wave2amp = 0;
    int wave3pos = 0, wave3amp = 0;
    int wave4pos = 0, wave4amp = 0;
    final float[] idleWave = new float[8192];
    int lastWaveCounter = 0;

    private static final int IDLE_WAVE = 0;
    private static final int IDLE_SIMULATE = 1;
    private static final int IDLE_FLAT = 2;
    int mIdleMode = IDLE_WAVE;

    private static final int VOICE_COUNT = 14;
    private static final int NOTE_POOL = 12;
    private final Random mSynthRand = new Random();
    private int[] mSynthData;
    private float mPcmFrame = 0f;
    private float mPcmEnergy = 0.9f;
    private float mPcmEnergyTarget = 0.9f;
    private int mPcmEnergyTimer = 0;
    private float mPcmBeatEnv = 0f;
    private int mPcmBeatTimer = 0;
    private float[] mVoicePhase;
    private float[] mVoiceAmp;
    private float[] mVoiceAmpTarget;
    private float[] mVoiceFreq;
    private float mFftFrame = 0f;
    private float mFftEnergy = 0.8f;
    private float mFftEnergyTarget = 0.8f;
    private int mFftEnergyTimer = 0;
    private float mFftBeatEnv = 0f;
    private int mFftBeatTimer = 0;
    private float[] mBinDrift;
    private int mPcmRetuneTimer = 0;
    private int[] mNoteBin;
    private float[] mNoteAmp;
    private float[] mNoteWidth;
    private float[] mNoteDecay;
    private float[] mSynthPhase;

    WaveScene(int width, int height, Mode mode, Context context) {
        super(width, height, context);
        mMode = mode;
        initPointData();
    }

    @Override
    protected int getAudioType() {
        return (mMode == Mode.FFT) ? AudioCapture.TYPE_FFT : AudioCapture.TYPE_PCM;
    }

    @Override
    protected int getAudioCaptureSize() {
        return (mMode == Mode.FFT) ? mFftSize : 1024;
    }

    @Override
    public void start() {
        if (mPluginPrefs != null) {
            readPrefs(mPluginPrefs);
        }

        int type = getAudioType();
        int size = getAudioCaptureSize();
        if (mAudioCapture == null || mAudioCapture.getSize() != size) {
            if (mAudioCapture != null) mAudioCapture.release();
            mAudioCapture = createAudioCapture(type, size);
            int capSize = mAudioCapture.getSize();
            mVizData = new int[capSize];
            mAnalyzer = new int[capSize / 2];
            mPcmSmoothed = new float[capSize];
        }
        mAudioCapture.start();
    }

    @Override
    public void stop() {
        if (mAudioCapture != null) {
            mAudioCapture.stop();
        }
    }

    @Override
    public void setPluginPrefs(SharedPreferences prefs) {
        int oldFftSize = mFftSize;
        super.setPluginPrefs(prefs);
        if (mFftSize != oldFftSize) {
            mFftSizeChanged = true;
        }
    }

    @Override
    protected void readPrefs(SharedPreferences p) {
        super.readPrefs(p);
        String v = p.getString("musicvis_idle_mode", "wave");
        if ("simulate".equals(v)) mIdleMode = IDLE_SIMULATE;
        else if ("flat".equals(v)) mIdleMode = IDLE_FLAT;
        else mIdleMode = IDLE_WAVE;
        int sensitivity = safeParseInt(safeGetString(p, "musicvis_beat_sensitivity", "100"), 100);
        mBeatDetector.setSensitivity(sensitivity / 100f);
        int tweenMs = safeParseInt(safeGetString(p, "musicvis_beat_tween_ms", "200"), (int)
                BeatRotation.DEFAULT_TWEEN_MS);
        mBeatRotation.setTweenMs(tweenMs);
        String mode = p.getString("musicvis_page_rotation_mode", PageRotation.MODE_LEGACY);
        if (PageRotation.MODE_BEAT.equals(mode) && !PageRotation.MODE_BEAT.equals(mRotationMode)) {
            mFluxPrimed = false;
        }
        mRotationMode = mode;
        mSlowFall = p.getBoolean("musicvis_slow_fall", false);
        mMulticolor = p.getBoolean(PREF_MULTICOLOR, false);
        if (mMode == Mode.FFT) {
            setSpectrumBarHeight(safeGetInt(p, PREF_SPECTRUM_BAR_HEIGHT, DEFAULT_BAR_HEIGHT));
            mSymmetry = readSymmetry(p);
        }
    }

    static Symmetry readSymmetry(SharedPreferences prefs) {
        String value = safeGetString(prefs, PREF_SYMMETRY, null);
        if (value == null) {
            return Boolean.TRUE.equals(prefs.getAll().get(LEGACY_PREF_KALEIDOSCOPE))
                    ? Symmetry.KALEIDOSCOPE
                    : Symmetry.NONE;
        }
        switch (value) {
            case "kaleidoscope":
                return Symmetry.KALEIDOSCOPE;
            case "cross":
                return Symmetry.CROSS;
            case "x":
                return Symmetry.X;
            default:
                return Symmetry.NONE;
        }
    }

    void setSpectrumBarHeight(int percent) {
        mSpectrumBarScale = Math.max(25, Math.min(200, percent)) / 100f;
    }

    void setScrollStep(float xStep) {
        mScrollStep = xStep;
    }

    @Override
    public void setOffset(float xOffset, float yOffset, int xPixels, int yPixels) {
        mPageOffset = xOffset;
    }

    void initPointData() {
        int outlen = mPointData.length / 8;
        int half = outlen / 2;
        for (int i = 0; i < outlen; i++) {
            mPointData[i * 8] = i - half;
            mPointData[i * 8 + 2] = 0f;
            mPointData[i * 8 + 3] = 0f;
            mPointData[i * 8 + 4] = i - half;
            mPointData[i * 8 + 6] = 1.0f;
            mPointData[i * 8 + 7] = 0f;
        }
    }

    private float advanceTime(long nowMs) {
        float scale = frameScale(mLastUpdateMs, nowMs);
        mLastUpdateMs = nowMs;
        return scale;
    }

    static float frameScale(long previousMs, long nowMs) {
        if (previousMs < 0L) {
            return 1f;
        }
        float dt = (nowMs - previousMs) / 1000f;
        if (dt < 0f) {
            dt = 0f;
        }
        if (dt > 0.1f) {
            dt = 0.1f;
        }
        return dt * REFERENCE_FPS;
    }

    static float fallFactor(float frameScale) {
        return (float) Math.pow(FALL_DECAY, frameScale);
    }

    static int fallStep(float frameScale) {
        return Math.round(FALL_STEP * frameScale);
    }

    static int releaseFloor(int oldval, float frameScale, boolean slowFall) {
        return slowFall ? (int) (oldval * fallFactor(frameScale)) : oldval - fallStep(frameScale);
    }

    void updateWaveData(long nowMs) {
        float frameScale = advanceTime(nowMs);
        int len = 0;
        if (mAudioCapture != null) {
            if (mMode == Mode.PCM) {
                mVizData = mAudioCapture.getFormattedData(1, 1);
                len = mVizData.length;
            } else {
                mVizData = mAudioCapture.getFormattedData(1, 1);
                len = mVizData.length / 2;
            }
        }

        if (len == 0) {
            if (mIdleMode != IDLE_WAVE) {
                mIdle = 0;
                len = synthesizeData();
                if (len == 0) {
                    updateBeatAngle(nowMs);
                    return;
                }
            } else {
                if (mIdle == 0) mIdle = 1;
                updateBeatAngle(nowMs);
                return;
            }
        }

        if (mMode == Mode.PCM) {
            int outlen = mPointData.length / 8;
            if (len > outlen) len = outlen;
            if (mIdle != 0) mIdle = 0;
