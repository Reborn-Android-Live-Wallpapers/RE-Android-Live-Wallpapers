package com.reandroid.wallpaper.forest;

import android.content.SharedPreferences;

import java.util.Random;

/**
 * Forest 壁纸场景逻辑层。
 * 茎摇摆物理、触摸区域检测、粒子生成与生命周期。
 */
final class ForestScene {

    // ---- constants from original Config ----
    static final float SCREEN_W = 240.0f;
    static final float SCREEN_H = 320.0f;
    static final float STEM_WIDTH = 36.0f;
    static final float STEM_HEIGHT = 320.0f;
    static final int MAX_STEM = 12;
    static final int MAX_PARTICLES = 200;
    static final int MAX_FLUFF_PARTICLES = 96;
    static final int FRAME_A = 320;
    static final int PARTICLE_FRAME = 30;
    static final float PARTICLE_GAP_X = 10.0f;
    static final float PARTICLE_GAP_Y = 10.0f;
    static final float PARTICLE_LANDSCAPE_Y = -30.0f;
    static final float PARTICLE_MOVE_Y = 3.0f;
    static final float PARTICLE_STRIDE_Y = 0.8f;
    static final float PARTICLE_RANDOM = 0.15f;
    static final float PARTICLE_RANDOM_LIMIT = 0.25f;
    static final float LANDSCAPE_Y = 40.0f;

    // ---- TAT 原版（Forest-TAT）的设计值 ----
    static final float TAT_DESIGN_H = 800.0f;
    static final float TAT_SCALE = SCREEN_H / TAT_DESIGN_H;
    static final float BATTERY_BALL_COUNT = 46.0f;
    static final long BALL_PULSE_PERIOD_MS = 2100L;
    static final long BALL_HIDE_MS = 2000L;
    static final float FLUFF_SIZE_IN_MS = 300.0f;
    static final float FLUFF_FADE_IN_MS = 300.0f;
    static final float FLUFF_FADE_OUT_MS = 1000.0f;
    /** 原版 gravity acceleration=40，angle=270（屏幕上方向），换算到 y 轴向上的世界坐标。 */
    static final float FLUFF_ACCEL_Y = 40.0f * TAT_SCALE;

    static final float[] FLUFF_STATE_SIZES = {41.0f, 20.0f, 16.0f, 24.0f};

    // ---- 设置 ----
    static final String PREF_BG_THEME = "forest_bg_theme";
    static final String PREF_OVERLAY_STRENGTH = "forest_overlay_strength";
    static final String PREF_STEM_COUNT = "forest_stem_count";
    static final String PREF_TOUCH_PARTICLES = "forest_touch_particles";
    static final String PREF_DAYNIGHT = "forest_daynight";
    static final String PREF_BATTERY_BALLS = "forest_battery_balls";
    static final String PREF_PARTICLE_STYLE = "forest_particle_style";
    static final String VALUE_BG_WARM = "warm";
    static final String VALUE_BG_NIGHT = "night";
    static final String VALUE_PARTICLE_ORIGINAL = "original";
    static final String VALUE_PARTICLE_CLASSIC = "classic";

    /** 竖屏 12 根 + 横屏 12 根；前 6 个坐标与原版一致，新增的插在中间与两侧。 */
    static final float[] STEM_DEFAULT_X = {
        15.0f, 80.0f, 140.0f, 190.0f, 245.0f, 310.0f,
        47.0f, 110.0f, 165.0f, 217.0f, 277.0f, 345.0f,
        22.4f, 90.0f, 179.0f, 251.0f, 326.0f, 412.0f,
        56.0f, 135.0f, 215.0f, 288.0f, 369.0f, 450.0f
    };
    /** 12 根藤蔓的相位；前 6 个与原版一致。 */
    static final int[] STEM_FRAME = {
        0, 70, 35, 150, 100, 175,
        50, 120, 90, 20, 140, 60
    };

    /** 每根藤蔓使用的纹理（GLES 的 mTexIndex 编号，4..7 为四种藤蔓贴图）。 */
    static final int[] STEM_TEXTURE_INDEX = {
        4, 5, 6, 7, 4, 6,
        5, 7, 4, 6, 5, 7
    };

    /** 每根藤蔓的初始摆动方向（0 向下 / 1 向上），前 6 个与原版一致。 */
    static final int[] STEM_DIRECTION = {1, 0, 0, 1, 1, 1, 0, 1, 0, 1, 0, 1};

    static final float[] PARTICLE_OUT_WEIGHT = {
        0.013f, 0.012f, 0.01f, 0.01f, 0.012f, 0.013f, 0.01f, 0.009f, 0.01f, 0.012f,
        0.012f, 0.01f, 0.01f, 0.013f, 0.012f, 0.009f, 0.01f, 0.01f, 0.013f, 0.01f,
        0.013f, 0.01f, 0.009f, 0.01f, 0.012f, 0.01f, 0.01f, 0.013f, 0.01f, 0.013f,
        0.009f, 0.01f, 0.01f, 0.012f, 0.009f, 0.013f, 0.012f, 0.012f, 0.01f, 0.01f,
        0.01f, 0.012f, 0.01f, 0.01f, 0.01f, 0.012f, 0.009f, 0.01f, 0.012f, 0.013f
    };
    static final float[] PARTICLE_SCALE = {
        1.0f, 0.5f, 0.7f, 0.5f, 1.0f, 0.7f, 0.7f, 0.5f, 1.0f, 0.5f,
        1.0f, 0.7f, 0.7f, 1.0f, 0.5f, 0.7f, 0.5f, 0.7f, 0.7f, 1.0f,
        1.0f, 0.5f, 0.7f, 1.0f, 0.5f, 0.7f, 1.0f, 0.5f, 0.7f, 1.0f,
        1.0f, 0.5f, 0.7f, 1.0f, 0.5f, 0.7f, 1.0f, 0.5f, 0.7f, 0.5f,
        0.7f, 0.5f, 0.7f, 0.7f, 0.5f, 0.5f, 1.0f, 0.5f, 1.0f, 0.5f
    };
    static final float[] PARTICLE_START_Y = {
        80f, 100f, 128f, 164f, 181.2f, 112f, 128.8f, 168f, 180f, 189.6f,
        88f, 100f, 128f, 140f, 169.6f, 116f, 140f, 144f, 168f, 182f,
        96f, 117.2f, 140f, 212f, 224f, 104f, 116f, 132f, 164f, 168f,
        108f, 132f, 138f, 154f, 188f, 94f, 128f, 152f, 164f, 208f,
        112f, 140f, 148.8f, 176.8f, 192f, 108f, 116f, 128f, 160f, 184f
    };

    // ---- TAT 原版星点（挂在四根主藤蔓上的光球） ----
    // 数据来自 v_wallpaper.tml 的 <ball>：x/y 是相对藤蔓贴图左上角的像素坐标，
    // index 决定电量阈值与闪烁起始延迟，size 是贴图宽度（设计像素，800 高）。
    static final int MAX_BALLS = 64;
    /** TML 光球模板里的 dockLayout 边长 41，贴图居中。 */
    static final float BALL_LAYOUT_HALF = 20.5f;
    /** 四根主藤蔓在 TAT 原版里的贴图宽度（A/B/C/D，D 复用 B 的贴图）。 */
    static final int[] BALL_GROUP_WIDTH = {79, 75, 91, 75};

    static final int[] BALL_GROUP = {
        0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1,
        1, 1, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3,
        3, 3, 3, 3, 3, 3, 3, 3
    };
    static final float[] BALL_X = {
        40, 5, 49, 17, 12, 41, 22, 47, 53, 18, 10, 35, 26, -8, 20, -10, 19, -15, 24, 16, -11, 25,
        -9, 30, -24, 0, 26, 22, 5, 26, 29, -13, 19, -11, 17, -11, 19, -7, -7, 18, -5, 13, -3, 23,
        8, 44, 27, -6, 22, -12, 21, -13, 26, 16, -9, 27, -7, 29, -21, -2, 25, 24, 5, 26
    };
    static final float[] BALL_Y = {
        9, 37, 81, 84, 136, 150, 193, 294, 337, 409, 498, 588, 69, 85, 92, 129, 164, 195, 217, 248,
        256, 283, 317, 349, 366, 452, 485, 525, 542, 590, 11, 33, 77, 100, 151, 165, 194, 202, 248,
        299, 330, 369, 380, 448, 583, 684, 69, 82, 93, 127, 162, 196, 217, 245, 259, 281, 319, 350,
        367, 450, 486, 523, 542, 590
    };
    static final int[] BALL_INDEX = {
        45, 22, 9, 15, 34, 28, 5, 20, 30, 4, 13, 41, 42, 12, 39, 17, 35, 2, 33, 6, 23, 26, 11, 1,
        21, 29, 7, 44, 16, 37, 46, 24, 19, 31, 8, 40, 25, 36, 10, 3, 32, 14, 38, 18, 43, 27, 44, 11,
        29, 7, 37, 21, 23, 26, 33, 6, 12, 16, 2, 39, 1, 42, 17, 35
    };
    static final int[] BALL_SIZE = {
        41, 34, 28, 38, 24, 48, 22, 36, 41, 18, 20, 24, 32, 44, 40, 16, 20, 28, 18, 26, 42, 30, 41,
        46, 36, 20, 24, 14, 18, 16, 30, 24, 38, 46, 26, 42, 30, 24, 34, 30, 16, 18, 20, 16, 26, 30,
        44, 32, 20, 28, 40, 16, 42, 41, 18, 46, 26, 30, 20, 36, 14, 24, 16, 18
    };

    static final int BALL_HIDDEN = 0;
    static final int BALL_VISIBLE = 1;
    static final int BALL_HIDING = 2;

    // ---- data types ----
    static final class Stem {
        int texIndex;
        float angle;
        int dir;
        int accelFrame;
        float x;

        Stem(int tex, float a, int d, int frame, float px) {
            texIndex = tex;
            angle = a;
            dir = d;
            accelFrame = frame;
            x = px;
        }
    }

    static final class Particle {
        int active;
        float scale;
        float x, y;
        float moveX, moveY;
        float strideX, strideY;
        float outTime;
        float outWeight;
        int frame;
        float scaleWeight;
    }

    /** TAT 原版触摸星点（emitter 25/s × 200ms = 每根藤蔓 5 颗，带初速度与加速度）。 */
    static final class FluffParticle {
        int active;
        float x, y;
        float vx, vy;
        float ageMs, lifeMs;
        float delayMs;
        float baseSize;
        float drawSize;
        float drawAlpha;
    }

    /** TAT 原版电量光球：亮度随电量阈值出现/消失，显示时脉动闪烁。 */
    static final class Ball {
        int group;
        float u, v;
        int index;
        float size;
        int state;
        long stateStartMs;
        float hideStartAlpha;
        float renderAlpha;
        float offsetX, offsetY;
    }

    // ---- state ----
    private final Random mRandom = new Random();

    int mScreenWidth, mScreenHeight;
    boolean mLandscape;
    float mLandscapeY;
    float mXOffset;
    int mGap = 120;

    final Stem[] mStems = new Stem[MAX_STEM];
    final Particle[] mParticles = new Particle[MAX_PARTICLES];
    final FluffParticle[] mFluffParticles = new FluffParticle[MAX_FLUFF_PARTICLES];
    final Ball[] mBalls = new Ball[MAX_BALLS];
    float[][] mParticlePos;
    int mParticleCount;
    int mParticleStartYCount;
    int mFluffNext;

    int mAccel;
    int mAccelFrame;

    // overlay alpha pulsing
    float mOverlayOutTime;
    float mOverlayWeight = 0.01f;

    // 设置值：背景夜色、光晕倍率、可见藤蔓数、触摸粒子、电量光球、粒子风格
    boolean mNightBackground;
    float mOverlayScale = 1f;
    int mVisibleStemCount = MAX_STEM;
    boolean mTouchParticles = true;
    boolean mDayNightEnabled;
    boolean mBatteryBallsEnabled = true;
    boolean mClassicParticles = false;
    int mBatteryLevel = 100;
    /** 1 = 白天, 0 = 夜晚；仅日夜变换开启时有效。 */
    float mDayFactor = 1f;

    private final ForestDayNight mDayNight = new ForestDayNight();
    private boolean mPreview;

    private long mLastUpdateMs;
    private boolean mHasLastUpdate;

    // touch
    static final int ACTION_DOWN = 0, ACTION_UP = 1, ACTION_MOVE = 2;
    int mActionMode = ACTION_UP;
    int mCurArea, mPreArea;
    float mTouchX, mTouchY;

    /** 读取插件设置；结果只影响绘制与触摸，不重置场景状态。 */
    void applyPrefs(SharedPreferences prefs) {
        if (prefs == null) {
            return;
        }
        Object theme = prefs.getAll().get(PREF_BG_THEME);
        mNightBackground = theme instanceof String && VALUE_BG_NIGHT.equals(theme);
        int overlay = prefInt(prefs, PREF_OVERLAY_STRENGTH, 100);
        mOverlayScale = Math.max(0, Math.min(150, overlay)) / 100f;
        int stems = prefInt(prefs, PREF_STEM_COUNT, MAX_STEM);
        mVisibleStemCount = Math.max(3, Math.min(MAX_STEM, stems));
        mTouchParticles = prefBool(prefs, PREF_TOUCH_PARTICLES, true);
        mDayNightEnabled = prefBool(prefs, PREF_DAYNIGHT, false);
        mBatteryBallsEnabled = prefBool(prefs, PREF_BATTERY_BALLS, true);
        Object style = prefs.getAll().get(PREF_PARTICLE_STYLE);
        mClassicParticles = style instanceof String && VALUE_PARTICLE_CLASSIC.equals(style);
    }

    /** 布尔设置：兼容旧版本把它存成字符串的情况。 */
    private static boolean prefBool(SharedPreferences prefs, String key, boolean def) {
        Object value = prefs.getAll().get(key);
        if (value instanceof Boolean) {
            return (Boolean) value;
        }
        if (value instanceof String) {
            return Boolean.parseBoolean((String) value);
        }
        return def;
    }

    void setPreview(boolean preview) {
        mPreview = preview;
        mDayNight.setPreview(preview);
    }

    void setBatteryLevel(int level) {
        if (level < 0) {
            return;
        }
        mBatteryLevel = Math.min(100, Math.max(0, level));
    }

    private static int prefInt(SharedPreferences prefs, String key, int def) {
        Object value = prefs.getAll().get(key);
        if (value instanceof Number) return ((Number) value).intValue();
        if (value instanceof String) {
            try {
                return Integer.parseInt((String) value);
            } catch (NumberFormatException ignored) {
            }
        }
        return def;
    }

    ForestScene() {
        for (int i = 0; i < MAX_STEM; i++) {
            mStems[i] = new Stem(0, 0, 0, STEM_FRAME[i], 0);
        }
        for (int i = 0; i < MAX_PARTICLES; i++) {
            mParticles[i] = new Particle();
        }
        for (int i = 0; i < MAX_FLUFF_PARTICLES; i++) {
            mFluffParticles[i] = new FluffParticle();
        }
        initBalls();
    }

    private void initBalls() {
        for (int i = 0; i < MAX_BALLS; i++) {
            Ball b = new Ball();
            b.group = BALL_GROUP[i];
            // TML 里 <ball x y> 是 41x41 dockLayout 的左上角，光球贴图在布局里居中，
            // 所以光球中心要加半个布局边长。
            b.u = (BALL_X[i] + BALL_LAYOUT_HALF) / BALL_GROUP_WIDTH[b.group];
            b.v = (BALL_Y[i] + BALL_LAYOUT_HALF) / TAT_DESIGN_H;
            b.index = BALL_INDEX[i];
            b.size = BALL_SIZE[i] * TAT_SCALE;
            b.state = BALL_HIDDEN;
            mBalls[i] = b;
        }
    }

    void init(int width, int height) {
        mScreenWidth = width;
        mScreenHeight = height;

        if (width < height) {
            mLandscape = false;
            mLandscapeY = 0;
            for (int i = 0; i < MAX_STEM; i++) mStems[i].x = STEM_DEFAULT_X[i];
            mGap = 120;
        } else {
            mLandscape = true;
            mLandscapeY = -LANDSCAPE_Y;
            for (int i = 0; i < MAX_STEM; i++) mStems[i].x = STEM_DEFAULT_X[i + MAX_STEM];
            mGap = 160;
        }

        initParticles();
        initStems();
    }

    // ---- per-frame update ----

    void setOffset(float xOffset, boolean isPreview) {
        // Original preview: draw(0.5f) → mXOffset = (0.5-0.5)*mGap = 0
        // Original wallpaper: xOffset=0.5-raw → mXOffset = (xOffset-0.5)*mGap = -raw*mGap
        mXOffset = isPreview ? 0.0f : -xOffset * mGap;
    }

    void onTouchEvent(int action, float x, float y) {
        mTouchX = x;
        mTouchY = y;
        switch (action) {
            case ACTION_DOWN:
                mActionMode = ACTION_DOWN;
                mCurArea = checkPressPoint(x, y);
                mPreArea = mCurArea;
                if (mCurArea != 0) createParticle();
                break;
            case ACTION_MOVE:
                mActionMode = ACTION_MOVE;
                mCurArea = checkPressPoint(x, y);
                mAccel = 1;
                mAccelFrame = 0;
                if (mCurArea != 0 && mCurArea != mPreArea) createParticle();
                mPreArea = mCurArea;
                break;
            case ACTION_UP:
                mActionMode = ACTION_UP;
                mCurArea = 0;
                mPreArea = 0;
                break;
        }
    }

    /** Called by GL each frame. Returns true if stems changed position. */
    boolean update(long nowMs) {
        updateDayNight();
        updateOverlay();
        updateStems();
        float dtMs = computeDeltaMs(nowMs);
        updateParticles();
        updateFluff(dtMs);
        updateBalls(nowMs);
        return true;
    }

    private float computeDeltaMs(long nowMs) {
        if (!mHasLastUpdate) {
            mHasLastUpdate = true;
            mLastUpdateMs = nowMs;
            return 0f;
        }
        long dt = nowMs - mLastUpdateMs;
        mLastUpdateMs = nowMs;
        if (dt <= 0L) return 0f;
        // 卡顿或后台恢复时不让粒子瞬移
        return Math.min(100L, dt);
    }

    /** 竖直方向每个世界单位比水平方向多占的像素倍数（与 GL/VK 的 spriteAspect 一致）。 */
    float spriteAspect() {
        if (mScreenWidth <= 0 || mScreenHeight <= 0) return 1f;
        return (mScreenHeight * SCREEN_W) / ((float) mScreenWidth * SCREEN_H);
    }

    private void updateDayNight() {
        if (!mDayNightEnabled) {
            mDayFactor = 1.0f;
            return;
        }
        // 日夜判定只认墙上时钟。渲染时钟在 GL 下是 currentTimeMillis，在 VK 下
        // 却是 uptimeMillis；拿后者当日历会把时刻算到 1970 年，白天/夜晚就永远不对。
        long wallMs = System.currentTimeMillis();
        long clockMs = mPreview ? mDayNight.compressedClockMs(wallMs) : wallMs;
        mDayNight.update(clockMs);
        mDayFactor = mDayNight.dayFactor();
    }

    private void updateOverlay() {
        mOverlayOutTime += mOverlayWeight;
        if (mOverlayOutTime < 0.0f || mOverlayOutTime > 1.0f) {
            mOverlayWeight *= -1.0f;
        }
    }

    private void updateStems() {
        if (mAccel == 0) {
            mAccelFrame = 0;
        } else {
            mAccelFrame++;
            if (mAccelFrame == 220) {
                mAccel = 0;
                mAccelFrame = 0;
            }
        }

        for (int i = 0; i < MAX_STEM; i++) {
            Stem s = mStems[i];
            if (mAccel != 0) {
                if (s.dir != 0) s.accelFrame += 3;
                else s.accelFrame -= 3;
            }
            float angle = calcAngle(s.accelFrame);
            if (s.dir != 0) {
                if (s.accelFrame >= FRAME_A) {
                    s.dir = 0;
                    angle = 8.0f;
                } else {
                    s.accelFrame++;
                }
            } else {
                if (s.accelFrame <= 0) {
                    s.dir = 1;
                    angle = 0.0f;
                } else {
                    s.accelFrame--;
                }
            }
            s.angle = -4.0f + angle;
        }
    }

    private void updateParticles() {
        for (int i = 0; i < MAX_PARTICLES; i++) {
            Particle p = mParticles[i];
            if (p.active == 1) {
                p.frame--;
                if (p.frame < 0) {
                    p.outTime -= p.outWeight;
                }
                p.moveX += p.strideX;
                p.moveY += p.strideY;
                if (p.scale > p.scaleWeight) {
                    p.scaleWeight += 0.07f;
                }
                if (p.outTime <= 0.0f) {
                    p.outTime = 0.8f;
                    p.active = 0;
                    p.moveX = 0;
                    p.moveY = 0;
                    p.scaleWeight = 0;
                }
            }
        }
    }

    private void updateFluff(float dtMs) {
        for (int i = 0; i < MAX_FLUFF_PARTICLES; i++) {
            FluffParticle p = mFluffParticles[i];
            if (p.active != 1) continue;
            float step = dtMs;
            if (p.delayMs > 0f) {
                if (p.delayMs >= step) {
                    p.delayMs -= step;
                    p.drawAlpha = 0f;
                    p.drawSize = 0f;
                    continue;
                }
                step -= p.delayMs;
                p.delayMs = 0f;
            }
            p.ageMs += step;
            if (p.ageMs >= p.lifeMs) {
                p.active = 0;
                p.drawAlpha = 0f;
                continue;
            }
            float stepSec = step / 1000f;
            p.x += p.vx * stepSec;
            p.y += p.vy * stepSec;
            p.vy += FLUFF_ACCEL_Y * stepSec;
            float grow = Math.min(1f, p.ageMs / FLUFF_SIZE_IN_MS);
            float fadeIn = Math.min(1f, p.ageMs / FLUFF_FADE_IN_MS);
            float remain = p.lifeMs - p.ageMs;
            float fadeOut = Math.min(1f, Math.max(0f, remain / FLUFF_FADE_OUT_MS));
            p.drawSize = p.baseSize * grow;
            p.drawAlpha = Math.min(fadeIn, fadeOut);
        }
    }

    private void updateBalls(long nowMs) {
        float threshold = BATTERY_BALL_COUNT * mBatteryLevel / 100f;
        float aspect = spriteAspect();
        for (int i = 0; i < MAX_BALLS; i++) {
            Ball b = mBalls[i];
            // 电量联动开启时按原版 batteryballs > index / < index 判定（等于阈值时未定义，
            // 这里按 >= 显示）；关闭时回到 TAT 基础表现：光球全显示，不再受电量限制。
            boolean show = !mBatteryBallsEnabled || threshold >= b.index;
            if (b.state == BALL_HIDDEN) {
                if (show) {
                    b.state = BALL_VISIBLE;
                    b.stateStartMs = nowMs;
                    b.renderAlpha = 0.2f;
                    b.offsetX = 0f;
                    b.offsetY = 0f;
                } else {
                    b.renderAlpha = 0f;
                }
            } else if (b.state == BALL_VISIBLE) {
                if (!show) {
                    b.state = BALL_HIDING;
                    b.stateStartMs = nowMs;
                    b.hideStartAlpha = b.renderAlpha;
                } else {
                    long elapsed = nowMs - b.stateStartMs - (b.index / 2);
                    if (elapsed < 0L) elapsed = 0L;
                    long r = elapsed % BALL_PULSE_PERIOD_MS;
                    float t = r / (float) BALL_PULSE_PERIOD_MS;
                    float triangle = 1f - Math.abs(2f * t - 1f);
                    b.renderAlpha = 0.2f + 0.8f * triangle;
                    b.offsetX = 0f;
                    b.offsetY = 0f;
                }
            } else {
                // BALL_HIDING：2 秒内淡出并上浮 ±10 的横向摆动
                if (show) {
                    b.state = BALL_VISIBLE;
                    b.stateStartMs = nowMs;
                    b.offsetX = 0f;
                    b.offsetY = 0f;
                } else {
                    long elapsed = nowMs - b.stateStartMs;
                    if (elapsed >= BALL_HIDE_MS) {
                        b.state = BALL_HIDDEN;
                        b.renderAlpha = 0f;
                        b.offsetX = 0f;
                        b.offsetY = 0f;
                    } else {
                        float progress = Math.max(0f, elapsed / (float) BALL_HIDE_MS);
                        b.renderAlpha = b.hideStartAlpha * (1f - progress);
                        // 屏幕坐标 y=-200 是向上，世界坐标向上为正
                        b.offsetY = 200f * TAT_SCALE * progress;
                        float swayPx = (float) Math.sin(progress * Math.PI * 2.0) * -10f;
                        float tw = BALL_GROUP_WIDTH[b.group];
                        b.offsetX = swayPx / tw * STEM_WIDTH * aspect;
                    }
                }
            }
        }
    }

    // ---- touch ----

    private int checkPressPoint(float x, float y) {
        for (int i = 0; i < mVisibleStemCount; i++) {
            if (mStems[i].x <= x && x <= mStems[i].x + STEM_WIDTH) {
                return i + 1;
            }
        }
        return 0;
    }

    private void createParticle() {
        if (!mTouchParticles) {
            return;
        }
        if (mClassicParticles) {
            createClassicParticle();
        } else {
            triggerFluff(mCurArea - 1);
        }
    }

    private void createClassicParticle() {
        float offsetY = mLandscape ? PARTICLE_LANDSCAPE_Y : 0.0f;
        for (int i = 0; i < 5; i++) {
            if (mParticleCount > MAX_PARTICLES - 5) mParticleCount = 0;
            Particle p = mParticles[mParticleCount];
            p.active = 1;
            p.x = mTouchX;
            p.y = PARTICLE_START_Y[mParticleStartYCount] + offsetY;
            p.moveX = mParticlePos[mParticleCount][0];
            p.moveY = mParticlePos[mParticleCount][1];
            p.strideX = mParticlePos[mParticleCount][2];
            p.strideY = mParticlePos[mParticleCount][3];
            mParticleCount++;
            mParticleStartYCount++;
            if (mParticleStartYCount >= 50) mParticleStartYCount = 0;
        }
    }

    /** TAT 原版：点击藤蔓触发 fluff emitter，25 个/秒持续约 200ms，共 5 颗。 */
    private void triggerFluff(int stemIndex) {
        if (stemIndex < 0 || stemIndex >= MAX_STEM) return;
        Stem stem = mStems[stemIndex];
        float aspect = spriteAspect();
        int tw = tatStemWidth(stem.texIndex);
        float u = 25f / tw;
        float v = mLandscape ? 150f / 480f : 300f / TAT_DESIGN_H;
        float localX = -(1f - u) * STEM_WIDTH * aspect;
        float localY = -v * STEM_HEIGHT;
        double rad = Math.toRadians(stem.angle);
        float cos = (float) Math.cos(rad);
        float sin = (float) Math.sin(rad);
        float spawnX = mXOffset + stem.x + STEM_WIDTH + cos * localX - sin * localY;
        float spawnY = mLandscapeY + STEM_HEIGHT + sin * localX + cos * localY;

        for (int k = 0; k < 5; k++) {
            FluffParticle p = mFluffParticles[mFluffNext];
            mFluffNext = (mFluffNext + 1) % MAX_FLUFF_PARTICLES;
            p.active = 1;
            p.x = spawnX + (mRandom.nextFloat() - 0.5f) * 4f * aspect;
            p.y = spawnY + (mRandom.nextFloat() - 0.5f) * 12f;
            float angleDeg = -70f + (mRandom.nextFloat() - 0.5f) * 20f;
            float speedPx = 80f + (mRandom.nextFloat() - 0.5f) * 30f;
            float speed = speedPx * TAT_SCALE;
            double a = Math.toRadians(angleDeg);
            // 屏幕角度 0° 向右、90° 向下；世界坐标 y 向上，横向按屏幕比例补偿。
            p.vx = (float) Math.cos(a) * speed * aspect;
            p.vy = -(float) Math.sin(a) * speed;
            p.ageMs = 0f;
            p.lifeMs = 1500f + (mRandom.nextFloat() - 0.5f) * 500f;
            p.delayMs = k * 40f;
            int state = mRandom.nextInt(FLUFF_STATE_SIZES.length);
            p.baseSize = FLUFF_STATE_SIZES[state] * TAT_SCALE;
            p.drawSize = 0f;
            p.drawAlpha = 0f;
        }
    }

    private static int tatStemWidth(int textureIndex) {
        switch (textureIndex) {
            case 4:
                return 79; // stem A
            case 5:
                return 75; // stem B
            case 6:
                return 91; // stem C
            case 7:
                return 75; // stem B (D)
            default:
                return 79;
        }
    }

    // ---- initialization ----

    private void initParticles() {
        mParticlePos = new float[MAX_PARTICLES][4];
        for (int i = 0; i < MAX_PARTICLES; i++) {
            mParticlePos[i] = new float[4];
            mParticlePos[i][0] = mRandom.nextFloat();
            mParticlePos[i][2] = mParticlePos[i][0] / PARTICLE_MOVE_Y;
            float r = mRandom.nextFloat();
            if (r < PARTICLE_RANDOM_LIMIT) r += PARTICLE_RANDOM;
            mParticlePos[i][1] = r;
            mParticlePos[i][3] = mParticlePos[i][1] * PARTICLE_STRIDE_Y;
        }

        int j = 0;
        for (int i = 0; i < MAX_PARTICLES; i++) {
            Particle p = mParticles[i];
            p.active = 0;
            p.scale = PARTICLE_SCALE[j];
            p.x = 0;
            p.y = 0;
            p.moveX = 0;
            p.moveY = 0;
            p.strideX = 0;
            p.strideY = 0;
            p.outTime = PARTICLE_STRIDE_Y;
            p.outWeight = PARTICLE_OUT_WEIGHT[j];
            p.frame = PARTICLE_FRAME;
            p.scaleWeight = 0;
            j++;
            if (j >= 50) j = 0;
        }
        mParticleCount = 0;
        mParticleStartYCount = 0;
        mFluffNext = 0;
        for (int i = 0; i < MAX_FLUFF_PARTICLES; i++) {
            mFluffParticles[i].active = 0;
            mFluffParticles[i].drawAlpha = 0f;
        }
    }

    private void initStems() {
        for (int i = 0; i < MAX_STEM; i++) {
            mStems[i] = new Stem(
                    STEM_TEXTURE_INDEX[i], 0, STEM_DIRECTION[i], STEM_FRAME[i], mStems[i].x);
        }
    }

    // ---- bezier curve (exact original) ----

    private static float calcAngle(int frame) {
        int frameH = FRAME_A / 10;
        float t = frame / (float) FRAME_A;
        float mum1 = 1.0f - t;
        float mum13 = mum1 * mum1 * mum1;
        float mu3 = t * t * t;
        // p1=(0,0), p2=(frameH,0), p3=(FRAME_A-frameH,8), p4=(FRAME_A,8)
        float y = 0 * mum13 + 3 * t * mum1 * mum1 * 0 + 3 * t * t * mum1 * 8.0f + 8.0f * mu3;
        return y;
    }
}
