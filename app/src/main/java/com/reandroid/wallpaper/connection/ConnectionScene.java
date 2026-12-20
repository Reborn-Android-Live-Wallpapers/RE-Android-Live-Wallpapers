package com.reandroid.wallpaper.connection;

/**
 * Connection 壁纸的纯逻辑：现代屏幕布局、Wi-Fi 三态过渡、圆环帧动画、摆动与触摸命中。
 *
 * 坐标使用设计单位：竖屏设计宽 480、横屏设计宽 800，屏幕像素 = 设计单位 × {@link #scale()}。
 * 全景画布宽为屏幕宽的 2.5 倍（竖屏）或 2.56 倍（横屏），高为屏幕高。
 * 不依赖 Android API 或 GL，可直接在 JVM 单测里运行。
 */
public class ConnectionScene {

    public static final int WIFI_NONE = 0;
    public static final int WIFI_SECURE = 1;
    public static final int WIFI_FREE = 2;

    public static final int BG_FREE = 0;
    public static final int BG_SECURE = 1;
    public static final int BG_NONE = 2;
    public static final int BG_COUNT = 3;

    public static final int DECOR_COUNT = 7;
    public static final int RING_COUNT = 9;

    public static final int ITEM_01 = 0;
    public static final int ITEM_02 = 1;
    public static final int ITEM_03 = 2;
    public static final int ITEM_04 = 3;
    public static final int ITEM_05 = 4;
    public static final int ITEM_06 = 5;

    public static final int DECOR_CIRCLE_01 = 0;
    public static final int DECOR_CIRCLE_02 = 1;

    private static final float PORTRAIT_DESIGN_WIDTH = 480f;
    private static final float LANDSCAPE_DESIGN_WIDTH = 800f;
    private static final float PORTRAIT_PANORAMA_MULT = 2.5f;
    private static final float LANDSCAPE_PANORAMA_MULT = 2.56f;
    private static final float ORIGINAL_DECOR_WIDTH_PORTRAIT = 1200f;
    private static final float ORIGINAL_DECOR_WIDTH_LANDSCAPE = 2048f;
    private static final float ORIGINAL_DECOR_HEIGHT = 800f;

    private static final float MAX_DT_SECONDS = 0.1f;
    private static final float BACKGROUND_FADE_SECONDS = 0.9f;
    private static final float DECOR_COLOR_SECONDS = 0.2f;
    private static final float FRAME_FAST_SECONDS = 0.2f;
    private static final float FRAME_SLOW_SECONDS = 1f;
    private static final float OPACITY_HALF_SECONDS = 0.5f;
    private static final float OPACITY_FULL_SECONDS = 1f;
    private static final float FLASH_SECONDS = 0.7f;
    private static final float FLASH_DIP_FACTOR = 0.9f;
    private static final float SWIPE_SECONDS = 3f;
    private static final float SWIPE_AMPLITUDE = 30f;
    private static final float SWIPE_THRESHOLD_DESIGN = 100f;
    private static final long SWIPE_MAX_GESTURE_MS = 1000L;
    private static final double FLOAT_PERIOD_SECONDS = 15.0;

    private static final float TEAL_R = 0x26 / 255f;
    private static final float TEAL_G = 0x8E / 255f;
    private static final float TEAL_B = 0x9E / 255f;
    private static final float ORANGE_R = 0xFB / 255f;
    private static final float ORANGE_G = 0x9F / 255f;
    private static final float ORANGE_B = 0x5B / 255f;

    // 浮动装饰圆环的 tx/ty keyValues（TML 原文；原虚拟画布 1200 或 2048 × 800）。
    private static final float[][] DECOR_TX_PORTRAIT = {
        {50f, 55f, 60f, 60f, 60f, 55f, 50f},
        {1120f, 1130f, 1150f, 1130f, 1120f},
        {-100f, -50f, -20f, -20f, -20f, -50f, -100f},
        {1000f, 980f, 950f, 950f, 980f, 1000f},
        {800f, 825f, 850f, 825f, 800f},
        {700f, 720f, 730f, 740f, 730f, 720f, 700f},
        {1500f, 1525f, 1550f, 1525f, 1500f},
    };

    private static final float[][] DECOR_TX_LANDSCAPE = {
        {50f, 55f, 60f, 60f, 60f, 55f, 50f},
        {1120f, 1130f, 1150f, 1130f, 1120f},
        {-100f, -50f, -20f, -20f, -20f, -50f, -100f},
        {1000f, 980f, 950f, 950f, 980f, 1000f},
        {800f, 825f, 850f, 825f, 800f},
        {1500f, 1525f, 1550f, 1525f, 1500f},
        {1800f, 1750f, 1725f, 1780f, 1800f},
    };

    private static final float[][] DECOR_TY_PORTRAIT = {
        {50f, 60f, 65f, 70f, 65f, 60f, 50f},
        {750f, 800f, 820f, 800f, 750f},
        {320f, 350f, 370f, 380f, 370f, 350f, 320f},
        {-120f, -100f, -90f, -90f, -100f, -120f},
        {900f, 850f, 900f},
        {100f, 110f, 115f, 135f, 115f, 110f, 100f},
        {0f, -50f, 0f},
    };

    private static final float[][] DECOR_TY_LANDSCAPE = {
        {50f, 60f, 65f, 70f, 65f, 60f, 50f},
        {750f, 800f, 820f, 800f, 750f},
        {320f, 350f, 370f, 380f, 370f, 350f, 320f},
        {-120f, -100f, -90f, -90f, -100f, -120f},
        {900f, 850f, 900f},
        {0f, -50f, 0f},
        {500f, 550f, 500f},
    };

    private static final int[] DECOR_IMAGE = {
        DECOR_CIRCLE_01,
        DECOR_CIRCLE_01,
        DECOR_CIRCLE_02,
        DECOR_CIRCLE_02,
        DECOR_CIRCLE_02,
        DECOR_CIRCLE_02,
        DECOR_CIRCLE_02,
    };
    private static final float[] DECOR_SIZE = {248f, 380f, 558f, 558f, 696f, 696f, 696f};
    private static final float[] DECOR_ALPHA = {0.5f, 0.4f, 0.3f, 0.3f, 0.2f, 0.3f, 0.2f};
    private static final float[] DECOR_DURATION = {8f, 8f, 15f, 15f, 15f, 15f, 15f};
    private static final boolean[] DECOR_TEAL_INITIAL = {
        false, false, false, false, false, true, true,
    };

    // 9 个交互圆环的归一化锚点：x 以屏幕宽 W 为单位（落进全景画布），y 为画布高 P_H 的比例。
    private static final float[] RING_ANCHOR_X = {
        0.1875f, 0.625f, 1.875f, 1.25f, 1.375f, 1.0f, 1.625f, 2.1875f, 2.35f,
    };
    private static final float[] RING_ANCHOR_Y = {
        0.3125f, 0.1875f, 0.5f, 0.7125f, 0.1875f, 0.78f, 0.875f, 0.5625f, 0.08f,
    };
    private static final float[] RING_SWING_X = {40f, 40f, 70f, 30f, 20f, 20f, 25f, 5f, 25f};
    private static final float[] RING_SWING_Y = {40f, 40f, 30f, 30f, 20f, 60f, 10f, -25f, 5f};
    private static final boolean[] RING_SWING_X_LEFT = {
        true, false, false, true, true, false, true, false, false,
    };
    private static final boolean[] RING_SWING_Y_RIGHT = {
        true, false, false, false, false, false, false, true, true,
    };
    private static final int[] RING_ITEM_A = {
        ITEM_01, ITEM_02, ITEM_03, ITEM_04, ITEM_05, ITEM_06, ITEM_05, ITEM_02, ITEM_06,
    };
    private static final int[] RING_ITEM_B = {
        ITEM_01, ITEM_03, ITEM_03, ITEM_04, ITEM_05, ITEM_06, ITEM_05, ITEM_02, ITEM_06,
    };
    private static final int[] RING_FRAMES = {9, 8, 8, 8, 7, 9, 7, 8, 9};
    private static final float[] RING_SIZE = {300f, 170f, 300f, 400f, 110f, 380f, 100f, 160f, 250f};

    private int mWidth = 1;
    private int mHeight = 1;
    private boolean mLandscape;
    private float mDesignWidth = PORTRAIT_DESIGN_WIDTH;
    private float mDesignHeight = 800f;
    private float mScale = 1f;
    private float mCanvasWidth = 1200f;
    private float mCanvasHeight = 800f;
    private float mDecorScaleX = 1f;
    private float mDecorScaleY = 1f;
    private float mOffsetX;

    private double mTime;
    private int mWifiLevel = WIFI_NONE;
    private boolean mHasWifiLevel;

    private final float[] mRingBaseX = new float[RING_COUNT];
    private final float[] mRingBaseY = new float[RING_COUNT];

    private final float[] mBgOpacity = {0f, 0f, 1f};
    private final float[] mBgFrom = {0f, 0f, 1f};
    private final float[] mBgTo = {0f, 0f, 1f};
    private final float[] mBgElapsed = {
        BACKGROUND_FADE_SECONDS, BACKGROUND_FADE_SECONDS, BACKGROUND_FADE_SECONDS,
    };
    private final float[] mBgDuration = {
        BACKGROUND_FADE_SECONDS, BACKGROUND_FADE_SECONDS, BACKGROUND_FADE_SECONDS,
    };

    private final float[] mColorR = new float[DECOR_COUNT];
    private final float[] mColorG = new float[DECOR_COUNT];
    private final float[] mColorB = new float[DECOR_COUNT];
    private final float[] mColorFromR = new float[DECOR_COUNT];
    private final float[] mColorFromG = new float[DECOR_COUNT];
    private final float[] mColorFromB = new float[DECOR_COUNT];
    private final float[] mColorToR = new float[DECOR_COUNT];
    private final float[] mColorToG = new float[DECOR_COUNT];
    private final float[] mColorToB = new float[DECOR_COUNT];
    private final float[] mColorElapsed = new float[DECOR_COUNT];

    private final float[] mRingFrameA = new float[RING_COUNT];
    private final float[] mRingFrameFrom = new float[RING_COUNT];
    private final float[] mRingFrameTo = new float[RING_COUNT];
    private final float[] mRingFrameElapsed = new float[RING_COUNT];
    private final float[] mRingFrameDuration = new float[RING_COUNT];

    private final float[] mRingOpacityA = new float[RING_COUNT];
    private final float[] mRingOpacityAFrom = new float[RING_COUNT];
    private final float[] mRingOpacityATo = new float[RING_COUNT];
    private final float[] mRingOpacityAElapsed = new float[RING_COUNT];
    private final float[] mRingOpacityADuration = new float[RING_COUNT];

    private final float[] mRingOpacityB = new float[RING_COUNT];
    private final float[] mRingOpacityBFrom = new float[RING_COUNT];
    private final float[] mRingOpacityBTo = new float[RING_COUNT];
    private final float[] mRingOpacityBElapsed = new float[RING_COUNT];
    private final float[] mRingOpacityBDuration = new float[RING_COUNT];

    private final float[] mRingFlashElapsed = new float[RING_COUNT];
    private final boolean[] mRingFlashActive = new boolean[RING_COUNT];

    private float mXPositionR = 1.2f;
    private float mYPositionR = 0.2f;
    private float mXPositionL = 1.2f;
    private float mYPositionL = 0.2f;
    private float mCircleOffset;
    private boolean mSwipeActive;
    private float mSwipeElapsed;
    private int mSwipeDirection;

    private float mTouchX = -100f;
    private float mTouchY = -100f;
    private float mPressX;
    private boolean mInputPosted;
    private int mEnteredRing = -1;

    public ConnectionScene() {
        for (int i = 0; i < DECOR_COUNT; i++) {
            float r = DECOR_TEAL_INITIAL[i] ? TEAL_R : 1f;
            float g = DECOR_TEAL_INITIAL[i] ? TEAL_G : 1f;
            float b = DECOR_TEAL_INITIAL[i] ? TEAL_B : 1f;
            mColorR[i] = r;
            mColorG[i] = g;
            mColorB[i] = b;
            mColorFromR[i] = r;
            mColorFromG[i] = g;
            mColorFromB[i] = b;
            mColorToR[i] = r;
            mColorToG[i] = g;
            mColorToB[i] = b;
            mColorElapsed[i] = DECOR_COLOR_SECONDS;
        }
        for (int i = 0; i < RING_COUNT; i++) {
            int lastFrame = RING_FRAMES[i] - 1;
            mRingFrameA[i] = lastFrame;
            mRingFrameFrom[i] = lastFrame;
            mRingFrameTo[i] = lastFrame;
            mRingFrameElapsed[i] = FRAME_SLOW_SECONDS;
            mRingFrameDuration[i] = FRAME_SLOW_SECONDS;
            mRingOpacityA[i] = 1f;
            mRingOpacityAFrom[i] = 1f;
            mRingOpacityATo[i] = 1f;
            mRingOpacityAElapsed[i] = OPACITY_FULL_SECONDS;
            mRingOpacityADuration[i] = OPACITY_FULL_SECONDS;
            mRingOpacityB[i] = 0f;
            mRingOpacityBFrom[i] = 0f;
            mRingOpacityBTo[i] = 0f;
            mRingOpacityBElapsed[i] = OPACITY_FULL_SECONDS;
            mRingOpacityBDuration[i] = OPACITY_FULL_SECONDS;
            mRingFlashElapsed[i] = FLASH_SECONDS;
            mRingFlashActive[i] = false;
        }
        resize(480, 800);
        recomputeMotion();
    }

    /** 屏幕尺寸变化时重算方向、设计画布与圆环锚点。 */
    public void resize(int width, int height) {
        mWidth = Math.max(1, width);
        mHeight = Math.max(1, height);
        mLandscape = mWidth > mHeight;
        mDesignWidth = mLandscape ? LANDSCAPE_DESIGN_WIDTH : PORTRAIT_DESIGN_WIDTH;
        mDesignHeight = mDesignWidth * mHeight / mWidth;
        mScale = mWidth / mDesignWidth;
        float panoramaMult = mLandscape ? LANDSCAPE_PANORAMA_MULT : PORTRAIT_PANORAMA_MULT;
        mCanvasWidth = panoramaMult * mDesignWidth;
        mCanvasHeight = mDesignHeight;
        float originalDecorWidth =
                mLandscape ? ORIGINAL_DECOR_WIDTH_LANDSCAPE : ORIGINAL_DECOR_WIDTH_PORTRAIT;
        mDecorScaleX = mCanvasWidth / originalDecorWidth;
        mDecorScaleY = mCanvasHeight / ORIGINAL_DECOR_HEIGHT;
        for (int i = 0; i < RING_COUNT; i++) {
            mRingBaseX[i] = RING_ANCHOR_X[i] * mDesignWidth;
            mRingBaseY[i] = RING_ANCHOR_Y[i] * mCanvasHeight;
        }
    }

    /** 推进全部动画；dt 为真实帧间隔（秒），单帧最多推进 100ms。 */
    public void update(float dtSeconds) {
        if (!(dtSeconds > 0f)) {
            return;
        }
        float dt = Math.min(dtSeconds, MAX_DT_SECONDS);
        mTime += dt;
        for (int i = 0; i < BG_COUNT; i++) {
            advanceAnimator(mBgOpacity, mBgFrom, mBgTo, mBgElapsed, mBgDuration, i, dt, true);
        }
        for (int i = 0; i < DECOR_COUNT; i++) {
            if (mColorElapsed[i] >= DECOR_COLOR_SECONDS) {
                continue;
            }
            mColorElapsed[i] += dt;
            if (mColorElapsed[i] >= DECOR_COLOR_SECONDS) {
                mColorElapsed[i] = DECOR_COLOR_SECONDS;
                mColorR[i] = mColorToR[i];
                mColorG[i] = mColorToG[i];
                mColorB[i] = mColorToB[i];
            } else {
                float t = mColorElapsed[i] / DECOR_COLOR_SECONDS;
                mColorR[i] = mColorFromR[i] + (mColorToR[i] - mColorFromR[i]) * t;
                mColorG[i] = mColorFromG[i] + (mColorToG[i] - mColorFromG[i]) * t;
                mColorB[i] = mColorFromB[i] + (mColorToB[i] - mColorFromB[i]) * t;
            }
        }
        for (int i = 0; i < RING_COUNT; i++) {
            advanceAnimator(
                    mRingFrameA,
                    mRingFrameFrom,
                    mRingFrameTo,
                    mRingFrameElapsed,
                    mRingFrameDuration,
                    i,
                    dt,
                    true);
            advanceAnimator(
                    mRingOpacityA,
                    mRingOpacityAFrom,
                    mRingOpacityATo,
                    mRingOpacityAElapsed,
                    mRingOpacityADuration,
                    i,
                    dt,
                    true);
            advanceAnimator(
                    mRingOpacityB,
                    mRingOpacityBFrom,
                    mRingOpacityBTo,
                    mRingOpacityBElapsed,
                    mRingOpacityBDuration,
                    i,
                    dt,
                    true);
            if (mRingFlashActive[i]) {
                mRingFlashElapsed[i] += dt;
                if (mRingFlashElapsed[i] >= FLASH_SECONDS) {
                    mRingFlashElapsed[i] = FLASH_SECONDS;
                    mRingFlashActive[i] = false;
                }
            }
        }
        if (mSwipeActive) {
            mSwipeElapsed += dt;
            if (mSwipeElapsed >= SWIPE_SECONDS) {
                mSwipeElapsed = SWIPE_SECONDS;
                mSwipeActive = false;
            }
        }
        recomputeMotion();
    }

    /** 设置 Wi-Fi 信号等级（0 弱/关闭、1 中、2 强），重复同一等级不会重启动画。 */
    public void setWifiLevel(int level) {
        int clamped = Math.max(WIFI_NONE, Math.min(WIFI_FREE, level));
        boolean first = !mHasWifiLevel;
        if (!first && clamped == mWifiLevel) {
            return;
        }
        mHasWifiLevel = true;
        mWifiLevel = clamped;

        int activeBg = WIFI_FREE - clamped;
        for (int i = 0; i < BG_COUNT; i++) {
            startAnimation(
                    mBgOpacity,
                    mBgFrom,
                    mBgTo,
                    mBgElapsed,
                    mBgDuration,
                    i,
                    i == activeBg ? 1f : 0f,
                    BACKGROUND_FADE_SECONDS);
        }

        float targetR = clamped == WIFI_SECURE ? ORANGE_R : TEAL_R;
        float targetG = clamped == WIFI_SECURE ? ORANGE_G : TEAL_G;
        float targetB = clamped == WIFI_SECURE ? ORANGE_B : TEAL_B;
        for (int i = 0; i < DECOR_COUNT; i++) {
            mColorFromR[i] = mColorR[i];
            mColorFromG[i] = mColorG[i];
            mColorFromB[i] = mColorB[i];
            mColorToR[i] = targetR;
            mColorToG[i] = targetG;
            mColorToB[i] = targetB;
            mColorElapsed[i] = 0f;
        }

        float frameTarget;
        float frameDuration;
        float opacityATarget;
        float opacityADuration;
        if (clamped == WIFI_FREE) {
            frameTarget = 1f;
            frameDuration = FRAME_FAST_SECONDS;
            opacityATarget = 1f;
            opacityADuration = OPACITY_FULL_SECONDS;
        } else if (clamped == WIFI_SECURE) {
            frameTarget = 0f;
            frameDuration = FRAME_SLOW_SECONDS;
            opacityATarget = 0f;
            opacityADuration = OPACITY_HALF_SECONDS;
        } else {
            frameTarget = 0f;
            frameDuration = FRAME_SLOW_SECONDS;
            opacityATarget = 1f;
            opacityADuration = OPACITY_HALF_SECONDS;
        }
        float opacityBTarget = clamped == WIFI_SECURE ? 1f : 0f;
        for (int i = 0; i < RING_COUNT; i++) {
            float ringFrameTarget = clamped == WIFI_NONE ? RING_FRAMES[i] - 1 : frameTarget;
            startAnimation(
                    mRingFrameA,
                    mRingFrameFrom,
                    mRingFrameTo,
                    mRingFrameElapsed,
                    mRingFrameDuration,
                    i,
                    ringFrameTarget,
                    frameDuration);
            startAnimation(
                    mRingOpacityA,
                    mRingOpacityAFrom,
                    mRingOpacityATo,
                    mRingOpacityAElapsed,
                    mRingOpacityADuration,
                    i,
                    opacityATarget,
                    opacityADuration);
            startAnimation(
                    mRingOpacityB,
                    mRingOpacityBFrom,
                    mRingOpacityBTo,
                    mRingOpacityBElapsed,
                    mRingOpacityBDuration,
                    i,
                    opacityBTarget,
                    OPACITY_FULL_SECONDS);
        }
    }

    /** 桌面横向偏移 0..1；背景与圆环共用 1.5 倍视差容器。 */
    public void setOffset(float xOffset) {
        if (xOffset != xOffset) {
            return;
        }
        mOffsetX = xOffset < 0f ? 0f : (xOffset > 1f ? 1f : xOffset);
    }

    public void touchDown(float screenX, float screenY) {
        float designX = screenX / mScale;
        float designY = screenY / mScale;
        mTouchX = designX;
        mTouchY = designY;
        mPressX = designX;
        mInputPosted = false;
        int hit = hitTest(designX, designY);
        mEnteredRing = hit;
        if (hit >= 0) {
            triggerFlash(hit);
        }
    }

    /** gestureDurationMs 为手势已持续时间（= eventTime - downTime），用于 1 秒内滑动判定。 */
    public void touchMove(float screenX, float screenY, long gestureDurationMs) {
        float designX = screenX / mScale;
        float designY = screenY / mScale;
        mTouchX = designX;
        mTouchY = designY;
        int hit = hitTest(designX, designY);
        if (hit != mEnteredRing) {
            mEnteredRing = hit;
            if (hit >= 0) {
                triggerFlash(hit);
            }
        }
        if (!mInputPosted && gestureDurationMs >= 0L && gestureDurationMs < SWIPE_MAX_GESTURE_MS) {
            float diff = designX - mPressX;
            if (diff > SWIPE_THRESHOLD_DESIGN) {
                mInputPosted = true;
                triggerSwipe(true);
            } else if (diff < -SWIPE_THRESHOLD_DESIGN) {
                mInputPosted = true;
                triggerSwipe(false);
            }
        }
    }

    public void touchUp() {
        mTouchX = -100f;
        mTouchY = -100f;
        mInputPosted = false;
        mEnteredRing = -1;
    }

    public boolean isLandscape() {
        return mLandscape;
    }

    public float designWidth() {
        return mDesignWidth;
    }

    public float designHeight() {
        return mDesignHeight;
    }

    public float scale() {
        return mScale;
    }

    public float canvasWidth() {
        return mCanvasWidth;
    }

    public float canvasHeight() {
        return mCanvasHeight;
    }

    public float scrollOffset() {
        return -mOffsetX * mDesignWidth;
    }

    public float containerX() {
        return scrollOffset() * 1.5f;
    }

    public float backgroundOpacity(int index) {
        return mBgOpacity[index];
    }

    public int wifiLevel() {
        return mWifiLevel;
    }

    public float decorRingX(int index) {
        float[][] keys = mLandscape ? DECOR_TX_LANDSCAPE : DECOR_TX_PORTRAIT;
        return sampleKeys(keys[index], DECOR_DURATION[index]) * mDecorScaleX;
    }

    public float decorRingY(int index) {
        float[][] keys = mLandscape ? DECOR_TY_LANDSCAPE : DECOR_TY_PORTRAIT;
        return sampleKeys(keys[index], DECOR_DURATION[index]) * mDecorScaleY;
    }

    public float decorRingSize(int index) {
        return DECOR_SIZE[index];
    }

    public float decorRingAlpha(int index) {
        return DECOR_ALPHA[index];
    }

    public int decorRingImage(int index) {
        return DECOR_IMAGE[index];
    }

    /** 写入装饰圆环当前 RGB（0..1）到 out[0..2]。 */
    public void decorRingColor(int index, float[] out) {
        out[0] = mColorR[index];
        out[1] = mColorG[index];
        out[2] = mColorB[index];
    }

    public float ringCenterX(int index) {
        float xVar = RING_SWING_X_LEFT[index] ? mXPositionL : mXPositionR;
        return mRingBaseX[index] + RING_SWING_X[index] * xVar + mCircleOffset;
    }

    public float ringCenterY(int index) {
        float yVar = RING_SWING_Y_RIGHT[index] ? mYPositionR : mYPositionL;
        return mRingBaseY[index] + RING_SWING_Y[index] * yVar;
    }

    public float ringSize(int index) {
        return RING_SIZE[index];
    }

    public int ringFrames(int index) {
        return RING_FRAMES[index];
    }

    public int ringFrameA(int index) {
        int frame = Math.round(mRingFrameA[index]);
        if (frame < 0) {
            frame = 0;
        }
        int max = RING_FRAMES[index] - 1;
        return frame > max ? max : frame;
    }

    public int ringItemA(int index) {
        return RING_ITEM_A[index];
    }

    public int ringItemB(int index) {
        return RING_ITEM_B[index];
    }

    public float ringOpacityA(int index) {
        return mRingOpacityA[index];
    }

    public float ringOpacityB(int index) {
        return mRingOpacityB[index];
    }

    /** 触摸高亮脉冲：1 → 0.9 → 1，持续 0.7s。 */
    public float ringFlash(int index) {
        if (!mRingFlashActive[index]) {
            return 1f;
        }
        float u = mRingFlashElapsed[index] / FLASH_SECONDS;
        if (u < 0f) {
            u = 0f;
        } else if (u > 1f) {
            u = 1f;
        }
        if (u < 0.5f) {
            return 1f - (1f - FLASH_DIP_FACTOR) * (u / 0.5f);
        }
        return FLASH_DIP_FACTOR + (1f - FLASH_DIP_FACTOR) * ((u - 0.5f) / 0.5f);
    }

    public float circleOffset() {
        return mCircleOffset;
    }

    public boolean isSwipeActive() {
        return mSwipeActive;
    }

    public float touchX() {
        return mTouchX;
    }

    public float touchY() {
        return mTouchY;
    }

    private void startAnimation(
            float[] value,
            float[] from,
            float[] to,
            float[] elapsed,
            float[] duration,
            int index,
            float target,
            float newDuration) {
        from[index] = value[index];
        to[index] = target;
        elapsed[index] = 0f;
        duration[index] = newDuration;
    }

    private static void advanceAnimator(
            float[] value,
            float[] from,
            float[] to,
            float[] elapsed,
            float[] duration,
            int index,
            float dt,
            boolean easeIn) {
        float dur = duration[index];
        if (elapsed[index] >= dur) {
            return;
        }
        float next = elapsed[index] + dt;
        if (next >= dur) {
            elapsed[index] = dur;
            value[index] = to[index];
            return;
        }
        elapsed[index] = next;
        float t = next / dur;
        if (easeIn) {
            t *= t;
        }
        value[index] = from[index] + (to[index] - from[index]) * t;
    }

    private void recomputeMotion() {
        double cycle = mTime / FLOAT_PERIOD_SECONDS;
        cycle -= Math.floor(cycle);
        double degreeRight = cycle * 360.0;
        double degreeLeft = -degreeRight;
        mXPositionR = (float) (Math.cos(Math.toRadians(degreeRight)) + 0.2);
        mYPositionR = (float) (Math.sin(Math.toRadians(degreeRight)) + 0.2);
        mXPositionL = (float) (Math.cos(Math.toRadians(degreeLeft)) + 0.2);
        mYPositionL = (float) (Math.sin(Math.toRadians(degreeLeft)) + 0.2);

        float degree;
        float amplitude;
        if (mSwipeActive) {
            float u = mSwipeElapsed / SWIPE_SECONDS;
            if (u > 1f) {
                u = 1f;
            }
            float eased = u * u;
            degree = mSwipeDirection * 360f * eased;
            amplitude = SWIPE_AMPLITUDE * (1f - eased);
        } else {
            degree = 0f;
            amplitude = 0f;
        }
        mCircleOffset = (float) ((Math.sin(Math.toRadians(degree)) + 0.2) * amplitude);
    }

    private float sampleKeys(float[] keys, float duration) {
        int segments = keys.length - 1;
        if (segments <= 0) {
            return keys[0];
        }
        double t = mTime / duration;
        t -= Math.floor(t);
        double pos = t * segments;
        int index = (int) pos;
        if (index >= segments) {
            index = segments - 1;
        }
        float frac = (float) (pos - index);
        return keys[index] + (keys[index + 1] - keys[index]) * frac;
    }

    private int hitTest(float designX, float designY) {
        float canvasX = designX - containerX();
        for (int i = RING_COUNT - 1; i >= 0; i--) {
            float dx = canvasX - ringCenterX(i);
            float dy = designY - ringCenterY(i);
            float half = RING_SIZE[i] * 0.5f;
            if (dx * dx + dy * dy <= half * half) {
                return i;
            }
        }
        return -1;
    }

    private void triggerFlash(int ring) {
        mRingFlashActive[ring] = true;
        mRingFlashElapsed[ring] = 0f;
    }

    private void triggerSwipe(boolean right) {
        mSwipeActive = true;
        mSwipeElapsed = 0f;
        mSwipeDirection = right ? 1 : -1;
        recomputeMotion();
    }
}
