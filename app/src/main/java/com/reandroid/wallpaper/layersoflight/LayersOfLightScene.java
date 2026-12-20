package com.reandroid.wallpaper.layersoflight;

import java.util.Random;

/**
 * Layers of Light 的场景逻辑：多层视差背景、两条彩虹带、四组无缝光束和触摸粒子。
 *
 * 坐标全部是当前屏幕像素（y 向下），按屏幕宽高比实时推导，不使用固定的 480×800
 * 设计框。方向判断只看 width > height。彩虹带以屏幕高度为基准（宽 5.56H、偏移
 * 2.78H），光束 tile 为 2.78H×H，动画距离正好一张 tile，因此可以按 tile 周期无缝平铺。
 *
 * 动画只按真实帧间隔累加，单帧上限 MAX_DT_S 秒防止暂停恢复时跳变。
 * 触摸粒子池用预分配数组，每帧不分配对象。
 */
public final class LayersOfLightScene {

    // 贴图索引，与 LayersOfLightGL 的纹理数组一一对应。
    public static final int TEXTURE_BG = 0;
    public static final int TEXTURE_RAINBOW1 = 1;
    public static final int TEXTURE_RAINBOW2 = 2;
    public static final int TEXTURE_RAYS1 = 3;
    public static final int TEXTURE_RAYS2 = 4;
    public static final int TEXTURE_LIGHTNING = 5;
    public static final int TEXTURE_COUNT = 6;

    // 背景：宽 2.5W，高 max(1.35H, 4.27W)，y = -0.18H，视差 1.5。
    public static final float BG_WIDTH_FACTOR = 2.5f;
    public static final float BG_MIN_HEIGHT_FACTOR = 1.35f;
    public static final float BG_WIDTH_HEIGHT_FACTOR = 4.27f;
    public static final float BG_Y_FACTOR = -0.18f;
    public static final float BG_PARALLAX = 1.5f;

    // 彩虹带：宽 5.56H，动画偏移 2.78H，视差 0.5。
    public static final int RAINBOW_COUNT = 2;
    public static final float RAINBOW_WIDTH_FACTOR = 5.56f;
    public static final float RAINBOW_OFFSET_FACTOR = 2.78f;
    public static final float RAINBOW_PARALLAX = 0.5f;
    public static final float RAINBOW_ALPHA = 0.2f;
    public static final float RAINBOW1_PERIOD_S = 13f;
    public static final float RAINBOW2_PERIOD_S = 12f;

    // 光束层。四层的名称与 TML 节点对应：rays1/rays2 在近景层，rays1r/rays2r 在远景层。
    public static final int RAY_LAYER_COUNT = 4;
    public static final int RAY_RAYS1 = 0;
    public static final int RAY_RAYS2 = 1;
    public static final int RAY_RAYS1R = 2;
    public static final int RAY_RAYS2R = 3;
    public static final int[] RAY_DRAW_ORDER = {RAY_RAYS1, RAY_RAYS2, RAY_RAYS1R, RAY_RAYS2R};
    public static final float RAY_TILE_WIDTH_FACTOR = 2.78f;
    public static final float RAY_ALPHA = 0.5f;
    public static final float RAYS1_PERIOD_S = 72f;
    public static final float RAYS2_PERIOD_S = 74f;
    public static final float RAYS1R_PERIOD_S = 65f;
    public static final float RAYS2R_PERIOD_S = 83f;

    private static final float[] RAY_PERIODS = {
        RAYS1_PERIOD_S, RAYS2_PERIOD_S, RAYS1R_PERIOD_S, RAYS2R_PERIOD_S
    };
    /** true 表示 x 从 0 移到 -tileW，false 表示从 -tileW 移到 0。 */
    private static final boolean[] RAY_FORWARD = {true, false, false, true};

    private static final float[] RAY_PARALLAX = {1f, 1f, 0.5f, 0.5f};
    private static final int[] RAY_TEXTURES = {
        TEXTURE_RAYS1, TEXTURE_RAYS2, TEXTURE_RAYS1, TEXTURE_RAYS2
    };
    private static final boolean[] RAY_BOTTOM_ALIGNED = {false, true, false, true};

    // 触摸粒子（原 TML state A）。
    public static final float SPAWN_PER_SECOND = 30f;
    public static final float PARTICLE_LIFE_S = 0.5f;
    public static final float PARTICLE_FADE_S = 0.3f;
    public static final float PARTICLE_OPACITY = 0.5f;
    public static final float PARTICLE_VELOCITY = 10f;
    public static final float PARTICLE_VELOCITY_SPREAD = 10f;
    public static final float PARTICLE_WIDTH = 306f;
    public static final float PARTICLE_HEIGHT = 559f;
    public static final int MAX_PARTICLES = 64;
    public static final int PORTRAIT_DESIGN_WIDTH = 480;
    public static final int LANDSCAPE_DESIGN_WIDTH = 800;

    // 原 TML 里 state B/C 的配置保留成常量；当前发射器只使用 state A。
    public static final float TOUCH_B_OPACITY = 0.3f;
    public static final float TOUCH_B_FADEIN_S = 0.3f;
    public static final float TOUCH_B_FADEOUT_S = 3.0f;
    public static final float TOUCH_B_WIDTH = 228f;
    public static final float TOUCH_B_HEIGHT = 420f;
    public static final float TOUCH_C_OPACITY = 0.3f;
    public static final float TOUCH_C_FADEIN_S = 0.3f;
    public static final float TOUCH_C_FADEOUT_S = 0.3f;
    public static final float TOUCH_C_WIDTH = 152f;
    public static final float TOUCH_C_HEIGHT = 280f;

    static final float MAX_DT_S = 0.1f;
    private static final float TWO_PI = (float) (Math.PI * 2.0);

    private final Random mRandom;

    private int mWidth = PORTRAIT_DESIGN_WIDTH;
    private int mHeight = 800;
    private float mOffsetX;
    private float mScrollOffset;
    /** 用 double 累加，长周期（83s）下按 0.1f 步进也不会累积出可见相位漂移。 */
    private double mTimeSeconds;

    private long mLastUpdateMs;
    private boolean mTimeSeeded;

    private boolean mTouchActive;
    private float mTouchX = -100f;
    private float mTouchY = -100f;
    private float mSpawnCarry;
    private int mParticleCount;
    private final float[] mParticleX = new float[MAX_PARTICLES];
    private final float[] mParticleY = new float[MAX_PARTICLES];
    private final float[] mParticleVx = new float[MAX_PARTICLES];
    private final float[] mParticleVy = new float[MAX_PARTICLES];
    private final float[] mParticleAge = new float[MAX_PARTICLES];

    public LayersOfLightScene() {
        this(new Random());
    }

    public LayersOfLightScene(Random random) {
        if (random == null) {
            throw new NullPointerException("random");
        }
        mRandom = random;
    }

    // ---- 尺寸与视差 ----

    public void resize(int width, int height) {
        if (width <= 0 || height <= 0) {
            return;
        }
        mWidth = width;
        mHeight = height;
        mScrollOffset = -mOffsetX * mWidth;
    }

    /**
     * 更新桌面滚动量。rawOffset 限制在 0..1，避免异常回调把背景滚出屏幕范围。
     */
    public void setOffset(float rawOffset) {
        if (Float.isNaN(rawOffset)) {
            return;
        }
        mOffsetX = Math.max(0f, Math.min(1f, rawOffset));
        mScrollOffset = -mOffsetX * mWidth;
    }

    public int width() {
        return mWidth;
    }

    public int height() {
        return mHeight;
    }

    /** 方向判断统一看宽度是否大于高度，不再使用固定像素尺寸。 */
    public boolean isLandscape() {
        return mWidth > mHeight;
    }

    public float offsetX() {
        return mOffsetX;
    }

    public float scrollOffset() {
        return mScrollOffset;
    }

    // ---- 背景 ----

    public float backgroundX() {
        return mScrollOffset * BG_PARALLAX;
    }

    public float backgroundY() {
        return mHeight * BG_Y_FACTOR;
    }

    public float backgroundWidth() {
        return mWidth * BG_WIDTH_FACTOR;
    }

    public float backgroundHeight() {
        return Math.max(mHeight * BG_MIN_HEIGHT_FACTOR, mWidth * BG_WIDTH_HEIGHT_FACTOR);
    }

    // ---- 彩虹带 ----

    public float rainbowWidth() {
        return mHeight * RAINBOW_WIDTH_FACTOR;
    }

    public float rainbowHeight() {
        return mHeight;
    }

    public float rainbowOffset() {
        return mHeight * RAINBOW_OFFSET_FACTOR;
    }

    public float rainbowContainerX() {
        return mScrollOffset * RAINBOW_PARALLAX;
    }

    public float rainbowAnimatedX(int index) {
        float offset = rainbowOffset();
        float phase = rainbowPhase(index);
        return index == 0 ? -offset * phase : -offset * (1f - phase);
    }

    /** 条带 1 从 0 移到 -offset，条带 2 从 -offset 移到 0。 */
    public float rainbowX(int index) {
        return rainbowContainerX() + rainbowAnimatedX(index);
    }

    /** 覆盖当前屏幕需要的并排条带数（原图内容以 2.78H 为周期，可以直接续接）。 */
    public int rainbowCopyCount(int index) {
        float width = rainbowWidth();
        if (width <= 0f) {
            return 1;
        }
        int copies = (int) Math.ceil((mWidth - rainbowX(index)) / width);
        return Math.max(1, copies);
    }

    public float rainbowPhase(int index) {
        return phaseOf(mTimeSeconds, index == 0 ? RAINBOW1_PERIOD_S : RAINBOW2_PERIOD_S);
    }

    // ---- 光束层 ----

    public float rayTileWidth() {
        return mHeight * RAY_TILE_WIDTH_FACTOR;
    }

    public float rayTileHeight() {
        return mHeight;
    }

    public float rayParallaxX(int layer) {
        return mScrollOffset * RAY_PARALLAX[layer];
    }

    public float rayAnimatedX(int layer) {
        float tile = rayTileWidth();
        float phase = rayPhase(layer);
        return RAY_FORWARD[layer] ? -tile * phase : -tile * (1f - phase);
    }

    /** 未取模前的光束层 x（视差 + 循环动画）。 */
    public float rayBaseX(int layer) {
        return rayParallaxX(layer) + rayAnimatedX(layer);
    }

    /**
     * 无缝平铺的起点，落在 [-tileW, 0)。相邻两张 tile 间距正好是 tileW，
     * 动画走完一个周期时起点在取模意义下与周期开始完全重合。
     */
    public float rayOriginX(int layer) {
        float tile = rayTileWidth();
        if (tile <= 0f) {
            return 0f;
        }
        float mod = rayBaseX(layer) % tile;
        if (mod < 0f) {
            mod += tile;
        }
        return mod - tile;
    }

    /** 最坏情况起点为 -tileW，这个数量保证任意起点都能铺满 0..W。 */
    public int rayTileCount() {
        float tile = rayTileWidth();
        if (tile <= 0f) {
            return 1;
        }
        int count = (int) Math.ceil((mWidth + tile) / tile);
        return Math.max(2, count);
    }

    public float rayTileX(int layer, int tileIndex) {
        return rayOriginX(layer) + tileIndex * rayTileWidth();
    }

    /** rays1/rays1r 顶对齐，rays2/rays2r 贴底；tile 高等于屏幕高时两者都是 y=0。 */
    public float rayY(int layer) {
        return RAY_BOTTOM_ALIGNED[layer] ? mHeight - rayTileHeight() : 0f;
    }

    public float rayPhase(int layer) {
        return phaseOf(mTimeSeconds, RAY_PERIODS[layer]);
    }

    public static int rayDrawOrder(int index) {
        return RAY_DRAW_ORDER[index];
    }

    public static float rayPeriod(int layer) {
        return RAY_PERIODS[layer];
    }

    public static float rayParallaxFactor(int layer) {
        return RAY_PARALLAX[layer];
    }

    public static int rayTexture(int layer) {
        return RAY_TEXTURES[layer];
    }

    // ---- 触摸粒子 ----

    public void onTouchDown(float x, float y) {
        mTouchActive = true;
        mTouchX = x;
        mTouchY = y;
        mSpawnCarry = 0f;
    }

    public void onTouchMove(float x, float y) {
        mTouchActive = true;
        mTouchX = x;
        mTouchY = y;
    }

    /** 松手后停止发射，已经喷出的粒子继续按寿命淡出。 */
    public void onTouchUp(float x, float y) {
        mTouchActive = false;
        mTouchX = x;
        mTouchY = y;
        mSpawnCarry = 0f;
    }

    public void onTouchCancel() {
        mTouchActive = false;
        mSpawnCarry = 0f;
    }

    public boolean isTouchActive() {
        return mTouchActive;
    }

    public float touchX() {
        return mTouchX;
    }

    public float touchY() {
        return mTouchY;
    }

    /** 粒子尺寸/速度随屏幕宽度等比缩放：竖屏 W/480，横屏 W/800。 */
    public float spriteScale() {
        float base = isLandscape() ? LANDSCAPE_DESIGN_WIDTH : PORTRAIT_DESIGN_WIDTH;
        return mWidth / base;
    }

    public float particleWidth() {
        return PARTICLE_WIDTH * spriteScale();
    }

    public float particleHeight() {
        return PARTICLE_HEIGHT * spriteScale();
    }

    public int particleCount() {
        return mParticleCount;
    }

    public float particleX(int index) {
        return mParticleX[index];
    }

    public float particleY(int index) {
        return mParticleY[index];
    }

    public float particleAge(int index) {
        return mParticleAge[index];
    }

    /**
     * 粒子透明度：0.3s 淡入、0.3s 淡出，再乘 state A 的 0.5 不透明度。
     * 寿命 0.5s 小于淡入+淡出之和，峰值出现在寿命中点。
     */
    public float particleAlpha(int index) {
        float age = mParticleAge[index];
        float remaining = PARTICLE_LIFE_S - age;
        if (age <= 0f || remaining <= 0f) {
            return 0f;
        }
        float fadeIn = Math.min(1f, age / PARTICLE_FADE_S);
        float fadeOut = Math.min(1f, remaining / PARTICLE_FADE_S);
        return Math.max(0f, Math.min(fadeIn, fadeOut)) * PARTICLE_OPACITY;
    }

    // ---- 时间推进 ----

    /** 把时间归一到 0..1 的循环相位；负值也能落在 [0,1)。 */
    public static float cyclePhase(float timeSeconds, float periodSeconds) {
        return phaseOf(timeSeconds, periodSeconds);
    }

    private static float phaseOf(double timeSeconds, float periodSeconds) {
        if (periodSeconds <= 0f) {
            return 0f;
        }
        double phase = (timeSeconds % periodSeconds) / periodSeconds;
        if (phase < 0.0) {
            phase += 1.0;
        }
        return (float) phase;
    }

    public float timeSeconds() {
        return (float) mTimeSeconds;
    }

    public void update(long nowMs) {
        if (!mTimeSeeded) {
            mTimeSeeded = true;
            mLastUpdateMs = nowMs;
            return;
        }
        long deltaMs = nowMs - mLastUpdateMs;
        mLastUpdateMs = nowMs;
        if (deltaMs <= 0L) {
            return;
        }
        float dt = deltaMs / 1000f;
        if (dt > MAX_DT_S) {
            dt = MAX_DT_S;
        }
        mTimeSeconds += (double) dt;
        advanceParticles(dt);
        if (mTouchActive) {
            mSpawnCarry += SPAWN_PER_SECOND * dt;
            while (mSpawnCarry >= 1f) {
                mSpawnCarry -= 1f;
                if (mParticleCount < MAX_PARTICLES) {
                    spawnParticle();
                }
            }
        } else {
            mSpawnCarry = 0f;
        }
    }

    private void advanceParticles(float dt) {
        for (int i = mParticleCount - 1; i >= 0; i--) {
            float age = mParticleAge[i] + dt;
            if (age >= PARTICLE_LIFE_S) {
                removeParticle(i);
                continue;
            }
            mParticleAge[i] = age;
            mParticleX[i] += mParticleVx[i] * dt;
            mParticleY[i] += mParticleVy[i] * dt;
        }
    }

    private void removeParticle(int index) {
        int last = mParticleCount - 1;
        if (index != last) {
            mParticleX[index] = mParticleX[last];
            mParticleY[index] = mParticleY[last];
            mParticleVx[index] = mParticleVx[last];
            mParticleVy[index] = mParticleVy[last];
            mParticleAge[index] = mParticleAge[last];
        }
        mParticleCount = last;
    }

    private void spawnParticle() {
        int index = mParticleCount++;
        float scale = spriteScale();
        float angle = mRandom.nextFloat() * TWO_PI;
        float speed =
                (PARTICLE_VELOCITY + (mRandom.nextFloat() * 2f - 1f) * PARTICLE_VELOCITY_SPREAD)
                        * scale;
        if (speed < 0f) {
            speed = 0f;
        }
        mParticleX[index] = mTouchX;
        mParticleY[index] = mTouchY;
        mParticleVx[index] = (float) Math.cos(angle) * speed;
        mParticleVy[index] = (float) Math.sin(angle) * speed;
        mParticleAge[index] = 0f;
    }
}
