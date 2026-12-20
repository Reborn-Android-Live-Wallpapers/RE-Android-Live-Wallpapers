package com.reandroid.wallpaper.flow;

import java.util.Random;

/**
 * Flow 的纯逻辑场景：时钟、滚动滞后、光带平面的 3D 布局与触摸粒子。
 *
 * <p>参考实现的设计画布是 480×800 竖屏 / 800×480 横屏，光带平面放在一个
 * {@code fieldOfView=0.15 rad} 的透视视口里。现代屏幕按宽度固定设计基准、纵向按屏幕比例
 * 伸缩：竖屏 {@code DW=480}、横屏 {@code DW=800}，{@code DH = DW * H / W}，
 * {@code kY = DH / (横屏 480，竖屏 800)}。平面与相机的纵向坐标/高度乘 {@code kY}，
 * 水平坐标、深度、旋转与宽度保持不变。
 *
 * <p>3D 视口语义：设计坐标原点在视口左上角、y 向下（与 2D TML 一致），z=0 处 1 设计单位
 * 对应 1 设计像素；相机放在 z=+d0，其中 {@code d0 = (DH/2) / tan(fov/2)}，于是
 * {@code z=-800} 的平面只轻微缩小，画面呈长焦透视。平面以局部原点为中心，
 * 变换顺序为平移 → Rz → Rx（参考实现没有缩放）。
 *
 * <p>本类不碰 GL 与 Android API，每帧 {@link #update(long)} 不分配对象。
 */
public final class FlowScene {

    public static final float PORTRAIT_DW = 480f;

    public static final float LANDSCAPE_DW = 800f;

    public static final float PORTRAIT_BASE_H = 800f;

    public static final float LANDSCAPE_BASE_H = 480f;

    public static final float FIELD_OF_VIEW = 0.15f;

    /** 主变换（相机/内容偏移）的纵向与深度平移。 */
    public static final float MAIN_TY = 337f;

    public static final float MAIN_TZ = -800f;

    /** clock 从 0 线性走到 62.8，周期 600 秒。 */
    public static final float CLOCK_MAX = 62.8f;

    public static final float CLOCK_PERIOD_SECONDS = 600f;

    /** xLag 每 33ms 做一次 xLag = xLag*0.95 + xOffset*0.05。 */
    public static final float LAG_STEP_SECONDS = 0.033f;

    public static final float LAG_KEEP = 0.95f;

    /** 单帧 dt 上限（秒），避免卡顿后跳变。 */
    public static final float MAX_DT = 0.1f;

    public static final float SPAWN_PER_SECOND = 105f;

    public static final float PARTICLE_LIFE_SECONDS = 1.1f;

    public static final float PARTICLE_LIFE_SPREAD_SECONDS = 0.12f;

    public static final float PARTICLE_VELOCITY = 40f;

    public static final float PARTICLE_VELOCITY_SPREAD = 30f;

    public static final float PARTICLE_SIZE = 32f;

    public static final float PARTICLE_SIZE_IN_SECONDS = 0.1f;

    public static final float PARTICLE_FADE_IN_SECONDS = 0.1f;

    public static final float PARTICLE_FADE_OUT_SECONDS = 0.2f;

    public static final float PARTICLE_OPACITY = 0.25f;

    public static final int MAX_PARTICLES = 192;

    /** 光带贴图按固定顺序编号，GL 侧按同一下标加载纹理。 */
    public static final String[] RIBBON_TEXTURES = {
        "flow/drawable/flow-item3.png",
        "flow/drawable/flow-item4.png",
        "flow/drawable/flow-item5.png",
        "flow/drawable/flow-item6.png",
        "flow/drawable/flow-item7.png",
        "flow/drawable/flow-stretching.png",
        "flow/drawable/flow-thin1.png",
        "flow/drawable/flow-thin2.png",
    };

    public static final String BACKGROUND_TEXTURE = "flow/drawable/bg_contracted.png";

    public static final String PARTICLE_TEXTURE = "flow/drawable/particle.png";

    private static final int TEX_ITEM3 = 0;

    private static final int TEX_ITEM4 = 1;

    private static final int TEX_ITEM5 = 2;

    private static final int TEX_ITEM6 = 3;

    private static final int TEX_ITEM7 = 4;

    private static final int TEX_STRETCHING = 5;

    private static final int TEX_THIN1 = 6;

    private static final int TEX_THIN2 = 7;

    /** 一个光带平面的静态定义。坐标都是参考实现的设计单位（纵向在 resize 时乘 kY）。 */
    public static final class Plane {
        public final int textureIndex;
        public final float outerTx;
        public final float outerTy;
        public final float outerTz;
        public final float tx;
        public final float ty;
        public final float tz;
        public final float rx;
        public final float rz;
        public final float width;
        /** 未乘 kY 的设计高度。 */
        public final float height;

        public final int subdivideY;
        /** 原 color="#RRGGBB" 解析出来的 r/g/b（0..1），是 ripple 参数不是画面颜色。 */
        public final float rippleR;

        public final float rippleG;
        public final float rippleB;

        Plane(
                int textureIndex,
                float outerTx,
                float outerTy,
                float outerTz,
                float tx,
                float ty,
                float tz,
                float rx,
                float rz,
                float width,
                float height,
                int subdivideY,
                int rgb) {
            this.textureIndex = textureIndex;
            this.outerTx = outerTx;
            this.outerTy = outerTy;
            this.outerTz = outerTz;
            this.tx = tx;
            this.ty = ty;
            this.tz = tz;
            this.rx = rx;
            this.rz = rz;
            this.width = width;
            this.height = height;
            this.subdivideY = subdivideY;
            this.rippleR = ((rgb >> 16) & 0xFF) / 255f;
            this.rippleG = ((rgb >> 8) & 0xFF) / 255f;
            this.rippleB = (rgb & 0xFF) / 255f;
        }
    }

    /** 竖屏 4 个平面，变换链与参数见参考实现 TML 的 Portrait 分支。 */
    private static final Plane[] PORTRAIT_PLANES = {
        new Plane(TEX_ITEM7, 20f, 0f, 0f, 165f, -75f, -120f, 0f, 0.5f, 350f, 745f, 40, 0x541189),
        new Plane(TEX_ITEM4, 20f, -180f, 50f, 525f, 40f, 0f, 0f, 0.5f, 313f, 580f, 38, 0x231188),
        new Plane(
                TEX_STRETCHING, 20f, -180f, 50f, 600f, 30f, 0f, 0f, 0.5f, 352f, 600f, 36, 0x231188),
        new Plane(TEX_ITEM6, 0f, 0f, 0f, 1123f, -107f, -100f, 0f, 0.5f, 473f, 713f, 39, 0x551188),
    };

    /** 横屏 8 个平面（TML Landscape 分支；flow-item1 未被引用，纹理只用了 8 张）。 */
    private static final Plane[] LANDSCAPE_PLANES = {
        new Plane(TEX_ITEM7, -35f, 0f, 0f, -85f, -20f, 150f, 0f, 0.5f, 150f, 650f, 40, 0x551188),
        new Plane(TEX_THIN1, -35f, 0f, 0f, 35f, -350f, 50f, -0.05f, 0.5f, 150f, 550f, 40, 0xac1088),
        new Plane(TEX_ITEM3, -35f, 0f, 0f, 50f, -300f, 150f, 0f, 0.5f, 200f, 400f, 39, 0x551188),
        new Plane(TEX_ITEM6, 0f, 0f, 0f, 500f, -100f, 150f, 0f, 0.5f, 300f, 600f, 39, 0x551188),
        new Plane(TEX_THIN2, 0f, 0f, 0f, 920f, -300f, 150f, 0f, 0.4f, 200f, 600f, 39, 0xee1088),
        new Plane(TEX_ITEM4, 320f, -130f, 200f, 525f, 70f, 0f, 0f, 0.5f, 313f, 580f, 38, 0x231188),
        new Plane(
                TEX_STRETCHING,
                320f,
                -130f,
                200f,
                550f,
                90f,
                0f,
                0f,
                0.5f,
                150f,
                650f,
                36,
                0x651188),
        new Plane(TEX_ITEM5, 0f, 0f, 0f, 1250f, -120f, 150f, 0f, 0.5f, 340f, 808f, 39, 0x551188),
    };

    private final Random mRandom;

    private final float[] mProjection = new float[16];

    private final float[][] mBaseMatrices = new float[8][16];

    private final float[][] mModelMatrices = new float[8][16];

    private Plane[] mPlanes = PORTRAIT_PLANES;

    private float mDesignWidth = PORTRAIT_DW;

    private float mDesignHeight = PORTRAIT_BASE_H;

    private float mKY = 1f;

    private float mScalePx = 1f;

    private float mXOffset;

    private float mXLag = 0.5f;

    private float mClock;

    private float mClockSeconds;

    private long mLastNowMs = -1L;

    private final float[] mParticleX = new float[MAX_PARTICLES];

    private final float[] mParticleY = new float[MAX_PARTICLES];

    private final float[] mParticleVx = new float[MAX_PARTICLES];

    private final float[] mParticleVy = new float[MAX_PARTICLES];

    private final float[] mParticleAge = new float[MAX_PARTICLES];

    private final float[] mParticleLife = new float[MAX_PARTICLES];

    private final float[] mParticleFullSize = new float[MAX_PARTICLES];

    private int mParticleCount;

    private float mSpawnCarry;

    private boolean mTouchActive;

    private float mTouchX = -100f;

    private float mTouchY = -100f;

    public FlowScene(Random random) {
        mRandom = random;
        resize((int) PORTRAIT_DW, (int) PORTRAIT_BASE_H);
    }

    public void resize(int width, int height) {
        if (width <= 0 || height <= 0) {
            return;
        }
        boolean landscape = width > height;
        mDesignWidth = landscape ? LANDSCAPE_DW : PORTRAIT_DW;
        mDesignHeight = mDesignWidth * (float) height / (float) width;
        float baseHeight = landscape ? LANDSCAPE_BASE_H : PORTRAIT_BASE_H;
        mKY = mDesignHeight / baseHeight;
        mScalePx = width / mDesignWidth;
        mPlanes = landscape ? LANDSCAPE_PLANES : PORTRAIT_PLANES;
        buildProjection();
        buildBaseMatrices();
        updateModelMatrices();
    }

    public float designWidth() {
        return mDesignWidth;
    }

    public float designHeight() {
        return mDesignHeight;
    }

    /** 纵向伸缩系数：竖屏 20:9 ≈ 1.333，横屏 20:9 ≈ 0.75。 */
    public float kY() {
        return mKY;
    }

    /** 屏幕像素 / 设计单位。 */
    public float scalePx() {
        return mScalePx;
    }

    public int planeCount() {
        return mPlanes.length;
    }

    public Plane plane(int index) {
        return mPlanes[index];
    }

    public float[] projection() {
        return mProjection;
    }

    public float[] modelMatrix(int index) {
        return mModelMatrices[index];
    }

    public float clock() {
        return mClock;
    }

    public float xOffset() {
        return mXOffset;
    }

    public float xLag() {
        return mXLag;
    }

    /** 给 ripple 着色器的 xLag：当前滚动偏移减去平滑后的值。 */
    public float shaderLag() {
        return mXOffset - mXLag;
    }

    public void start() {
        // 参考实现 Page.Showing 时先把 xLag 对齐到当前 xOffset，避免开局被拉偏 0.5。
        mXLag = mXOffset;
    }

    public void setOffset(float xOffset) {
        mXOffset = xOffset;
        updateModelMatrices();
    }

    public void touchDown(float x, float y) {
        mTouchActive = true;
        mTouchX = x;
        mTouchY = y;
        mSpawnCarry = 0f;
    }

    public void touchMove(float x, float y) {
        if (!mTouchActive) {
            return;
        }
        mTouchX = x;
        mTouchY = y;
    }

    public void touchUp() {
        mTouchActive = false;
        mTouchX = -100f;
        mTouchY = -100f;
        mSpawnCarry = 0f;
    }

    public boolean touchActive() {
        return mTouchActive;
    }

    public float touchX() {
        return mTouchX;
    }

    public float touchY() {
        return mTouchY;
    }

    public void update(long nowMs) {
        if (mLastNowMs < 0L) {
            mLastNowMs = nowMs;
            return;
        }
        float dt = (nowMs - mLastNowMs) / 1000f;
        mLastNowMs = nowMs;
        if (dt <= 0f) {
            return;
        }
        if (dt > MAX_DT) {
            dt = MAX_DT;
        }
        advance(dt);
    }

    private void advance(float dt) {
        mClockSeconds += dt;
        if (mClockSeconds >= CLOCK_PERIOD_SECONDS) {
            mClockSeconds %= CLOCK_PERIOD_SECONDS;
        }
        mClock = mClockSeconds * (CLOCK_MAX / CLOCK_PERIOD_SECONDS);

        // 40 步 33ms 内衰减到 0.95 的离散滤波，换成与帧率无关的一阶低通。
        float alpha = 1f - (float) Math.pow(LAG_KEEP, dt / LAG_STEP_SECONDS);
        mXLag += (mXOffset - mXLag) * alpha;

        advanceParticles(dt);
        updateModelMatrices();
    }

    private void advanceParticles(float dt) {
        for (int i = mParticleCount - 1; i >= 0; i--) {
            mParticleAge[i] += dt;
            if (mParticleAge[i] >= mParticleLife[i]) {
                removeParticle(i);
                continue;
            }
            mParticleX[i] += mParticleVx[i] * dt;
            mParticleY[i] += mParticleVy[i] * dt;
        }
        if (!mTouchActive) {
            return;
        }
        mSpawnCarry += SPAWN_PER_SECOND * dt;
        while (mSpawnCarry >= 1f) {
            mSpawnCarry -= 1f;
            spawnParticle();
        }
    }

    private void spawnParticle() {
        if (mParticleCount >= MAX_PARTICLES) {
            return;
        }
        float angle = mRandom.nextFloat() * (float) (Math.PI * 2.0);
        float speed =
                (PARTICLE_VELOCITY + (mRandom.nextFloat() * 2f - 1f) * PARTICLE_VELOCITY_SPREAD)
                        * mScalePx;
        float life = PARTICLE_LIFE_SECONDS
                + (mRandom.nextFloat() * 2f - 1f) * PARTICLE_LIFE_SPREAD_SECONDS;
        int index = mParticleCount++;
        mParticleX[index] = mTouchX;
        mParticleY[index] = mTouchY;
        mParticleVx[index] = (float) Math.cos(angle) * speed;
        mParticleVy[index] = (float) Math.sin(angle) * speed;
        mParticleAge[index] = 0f;
        mParticleLife[index] = life;
        mParticleFullSize[index] = PARTICLE_SIZE * mScalePx;
    }

    private void removeParticle(int index) {
        int last = --mParticleCount;
        if (index == last) {
            return;
        }
        mParticleX[index] = mParticleX[last];
        mParticleY[index] = mParticleY[last];
        mParticleVx[index] = mParticleVx[last];
        mParticleVy[index] = mParticleVy[last];
        mParticleAge[index] = mParticleAge[last];
        mParticleLife[index] = mParticleLife[last];
        mParticleFullSize[index] = mParticleFullSize[last];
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

    float particleVx(int index) {
        return mParticleVx[index];
    }

    float particleVy(int index) {
        return mParticleVy[index];
    }

    public float particleAge(int index) {
        return mParticleAge[index];
    }

    public float particleLife(int index) {
        return mParticleLife[index];
    }

    public float particleSize(int index) {
        return mParticleFullSize[index] * particleSizeScale(mParticleAge[index]);
    }

    public float particleAlpha(int index) {
        return particleAlphaFor(mParticleAge[index], mParticleLife[index]);
    }

    public static float particleSizeScale(float age) {
        if (age <= 0f) {
            return 0f;
        }
        if (age >= PARTICLE_SIZE_IN_SECONDS) {
            return 1f;
        }
        return age / PARTICLE_SIZE_IN_SECONDS;
    }

    public static float particleAlphaFor(float age, float life) {
        if (age < 0f || age >= life || life <= 0f) {
            return 0f;
        }
        float fadeIn = age < PARTICLE_FADE_IN_SECONDS ? age / PARTICLE_FADE_IN_SECONDS : 1f;
        float remaining = life - age;
        float fadeOut =
                remaining < PARTICLE_FADE_OUT_SECONDS ? remaining / PARTICLE_FADE_OUT_SECONDS : 1f;
        if (fadeOut < 0f) {
            fadeOut = 0f;
        }
        return PARTICLE_OPACITY * fadeIn * fadeOut;
    }

    private void buildProjection() {
        for (int i = 0; i < 16; i++) {
            mProjection[i] = 0f;
        }
        // 相机在 z=+d0：z=0 处 1 设计单位正好是 1 设计像素，z<0 的平面
        // 以视口中心为灭点按 d0/(d0-z) 缩小。
        float d0 = (mDesignHeight * 0.5f) / (float) Math.tan(FIELD_OF_VIEW * 0.5f);
        mProjection[0] = 2f * d0 / mDesignWidth;
        mProjection[5] = -2f * d0 / mDesignHeight;
        mProjection[11] = -1f;
        mProjection[12] = -d0;
        mProjection[13] = d0;
        mProjection[15] = d0;
    }

    private void buildBaseMatrices() {
        for (int i = 0; i < mPlanes.length; i++) {
            Plane p = mPlanes[i];
            float[] m = mBaseMatrices[i];
            for (int j = 0; j < 16; j++) {
                m[j] = 0f;
            }
            float cz = (float) Math.cos(p.rz);
            float sz = (float) Math.sin(p.rz);
            float cx = (float) Math.cos(p.rx);
            float sx = (float) Math.sin(p.rx);
            // Rz * Rx 的列主序旋转部分（y 向下时正 rz 在屏幕上看是顺时针）。
            m[0] = cz;
            m[1] = sz;
            m[4] = -sz * cx;
            m[5] = cz * cx;
            m[6] = sx;
            m[8] = sz * sx;
            m[9] = -cz * sx;
            m[10] = cx;
            // 主平移的 tx=offset 每帧单独加（纯平移只改第 4 列）。
            m[12] = p.outerTx + p.tx;
            m[13] = (MAIN_TY + p.outerTy + p.ty) * mKY;
            m[14] = MAIN_TZ + p.outerTz + p.tz;
            m[15] = 1f;
        }
    }

    private void updateModelMatrices() {
        float offset = -mXOffset * mDesignWidth;
        for (int i = 0; i < mPlanes.length; i++) {
            float[] dst = mModelMatrices[i];
            float[] src = mBaseMatrices[i];
            System.arraycopy(src, 0, dst, 0, 16);
            dst[12] += offset;
        }
    }
}
