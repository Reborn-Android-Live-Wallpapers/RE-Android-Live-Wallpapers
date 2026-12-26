package com.reandroid.wallpaper.spark;

/**
 * Sparks 的纯逻辑场景：60 秒时间线、11 条流光平面的调度、4 次交叉爆炸、滚动与 3D 布局。
 *
 * <p>参考实现是 480×800 竖屏（虚拟画布 960×800）/ 800×480 横屏（虚拟画布 1200×900，
 * 视口 y=-75）的设计稿；现代屏幕按宽度固定设计基准 DW=480/800、纵向按屏幕比例
 * {@code DH = DW * H / W} 推导，{@code kY = DH / baseH} 缩放变换后的 y 坐标。
 * 虚拟画布宽度仍为 960/1200。
 *
 * <p>3D 视口：世界坐标原点在视口中心、y 向下（与 2D TML 一致），z=0 处 1 设计单位对应
 * 1 设计像素；相机放在 z=+d0，{@code d0 = (VW/2) / tan(fieldOfView/2)}（水平视野固定
 * 0.18 rad）。于是 z=-420 处的平面只轻微缩小（20:9 竖屏约 0.927×），与原版构图一致。
 * 平面网格从局部原点向下延伸 800 个设计单位，先做 sy 翻转，再旋转和平移。
 *
 * <p>本类不碰 GL 与 SharedPreferences，每帧不分配对象。
 */
public final class SparkScene {

    public static final int PLANE_COUNT = 11;

    /** 每条流光沿高度分成 30 段（顶点 2×31）。 */
    public static final int SUBDIVIDE_Y = 30;

    public static final float PORTRAIT_DW = 480f;

    public static final float LANDSCAPE_DW = 800f;

    public static final float PORTRAIT_BASE_H = 800f;

    public static final float LANDSCAPE_BASE_H = 480f;

    public static final float PORTRAIT_CANVAS_WIDTH = 960f;

    public static final float LANDSCAPE_CANVAS_WIDTH = 1200f;

    public static final float PORTRAIT_VIEWPORT_HEIGHT = 800f;

    public static final float LANDSCAPE_VIEWPORT_HEIGHT = 900f;

    public static final float LANDSCAPE_VIEWPORT_Y = -75f;

    public static final float PORTRAIT_BG_HEIGHT = 800f;

    public static final float LANDSCAPE_BG_HEIGHT = 600f;

    public static final float PLANE_WIDTH = 50f;

    /** 未乘 kY 的设计高度：参考实现写死 800。 */
    public static final float PLANE_HEIGHT = 800f;

    /** 平面局部绕 z 轴旋转，单位为弧度（TML 中 plane3D 的 rz="-0.10"）。 */
    public static final float PLANE_RZ = -0.10f;

    /** ripple 顶点着色器的水平位移幅度（设计单位）。 */
    public static final float RIPPLE_AMPLITUDE = 60f;

    /** 一次流光动画 2.8 秒，帧值 1 → 66。 */
    public static final float PLANE_ANIM_DURATION = 2.8f;

    /** 一次流光动画的最大帧号，也是非活动间隙的保持帧。 */
    public static final int LAST_FRAME = 66;

    /** 主循环 60 秒，clock 从 0 线性走到 3.1415926。 */
    public static final float LOOP_SECONDS = 60f;

    public static final float CLOCK_MAX = 3.1415926f;

    /** 爆炸一次 0.7 秒，e_anim 0→15，16 帧。 */
    public static final float EXPLOSION_DURATION = 0.7f;

    public static final int EXPLOSION_FRAMES = 16;

    /** 爆炸图集每格 210×210，整图 840×840，4×4 列优先。 */
    public static final float EXPLOSION_SIZE = 204f;

    public static final int EXPLOSION_TILE = 210;

    public static final int EXPLOSION_ATLAS_SIZE = 840;

    /** e_img opacity keyValues="1,1,0" keyTimes="0,0.75,1"。 */
    public static final float EXPLOSION_HOLD_FRACTION = 0.75f;

    /** e_transform 的 TML 默认值（未触发时）。 */
    public static final float EXPLOSION_DEFAULT_TX = 155f;

    public static final float EXPLOSION_DEFAULT_TY = 40f;

    public static final float EXPLOSION_DEFAULT_RZ = 45f;

    public static final float EXPLOSION_CONTAINER_X = -15f;

    public static final float EXPLOSION_CONTAINER_Y = -15f;

    /** 流光帧图集：11 列 × 6 行，每格 32×512，整图 352×3072。 */
    public static final int ATLAS_COLS = 11;

    public static final int ATLAS_ROWS = 6;

    /** 视口水平视野（弧度）。 */
    public static final float FIELD_OF_VIEW = 0.18f;

    /** 主 transform3D 的位移：tx=-240, ty=-310, tz=-420（ty 乘 kY）。 */
    public static final float CAMERA_TX = -240f;

    public static final float CAMERA_TY = -310f;

    public static final float CAMERA_TZ = -420f;

    /** 单帧 dt 上限（秒），避免暂停恢复时跳变。 */
    public static final float MAX_DT = 0.1f;

    /** 一条流光平面的静态参数。颜色是 ripple 着色器的参数而非画面颜色。 */
    public static final class Plane {
        public final int index;

        public final float tx;

        public final float ty;

        public final float sy;

        public final int rgb;

        /** #RRGGBB 解出的 0..1 分量：r 相位偏移，g 亮度倍率，b 频率因子。 */
        public final float colorR;

        public final float colorG;

        public final float colorB;

        Plane(int index, float tx, float ty, float sy, int rgb) {
            this.index = index;
            this.tx = tx;
            this.ty = ty;
            this.sy = sy;
            this.rgb = rgb;
            this.colorR = ((rgb >> 16) & 0xFF) / 255f;
            this.colorG = ((rgb >> 8) & 0xFF) / 255f;
            this.colorB = (rgb & 0xFF) / 255f;
        }
    }

    private static final Plane[] PLANES = {
        new Plane(0, -400f, 0f, 1f, 0x00ff04),
        new Plane(1, 200f, 650f, -1f, 0x55ff06),
        new Plane(2, -200f, 0f, 1f, 0x30ff08),
        new Plane(3, 400f, 650f, -1f, 0xbbff08),
        new Plane(4, 0f, 0f, 1f, 0x99ff06),
        new Plane(5, 500f, 650f, -1f, 0x22ff04),
        new Plane(6, 200f, 0f, 1f, 0x11ff06),
        new Plane(7, 700f, 650f, -1f, 0x77ff08),
        new Plane(8, 200f, 650f, -1f, 0x103006),
        new Plane(9, -100f, 0f, 1f, 0x30300a),
        new Plane(10, 600f, 650f, -1f, 0x503006),
    };

    /** 11 条平面在 60 秒周期内的动画开始时刻（秒），见 brief 2.5 表。 */
    static final float[][] PLANE_BEGINS = {
        {0f, 10f, 16f, 35f, 45f, 53f},
        {1.8f, 6f, 9f, 17f, 28f, 32f, 40f, 43f, 46f, 49f, 56f},
        {1.0f, 7f, 21f, 26f, 30f, 36f, 52f},
        {4f, 11f, 19f, 27f, 31f, 41f, 47f, 58f},
        {8f, 11.4f, 20f, 24f, 29f, 33f, 39f, 44.3f, 51f, 55f},
        {13f, 18f, 24.7f, 34f, 38f, 44f, 48f, 54f},
        {5f, 14f, 22f, 42f, 50f, 57f},
        {3f, 15f, 23f, 37f, 59f},
        {2f, 10f, 20f, 26f, 28f, 32f, 40f, 50f, 56f, 58f},
        {4f, 8f, 14f, 18f, 22f, 30f, 34f, 38f, 44f, 48f, 52f},
        {6f, 12f, 16f, 24f, 27f, 29f, 36f, 42f, 46f, 54f, 57f, 59f},
    };

    // 爆炸事件：2.3 / 12.2 / 25.4 / 45.2 s，各持续 0.7s。
    static final float[] EXPLOSION_BEGIN = {2.3f, 12.2f, 25.4f, 45.2f};

    static final float[] EXPLOSION_RZ = {80f, 130f, 130f, 130f};

    // 横屏（width==800）分组。
    static final float[] EXPLOSION_TX_LANDSCAPE_FROM = {510f, 655f, 920f, 825f};

    static final float[] EXPLOSION_TX_LANDSCAPE_TO = {500f, 645f, 910f, 815f};

    static final float[] EXPLOSION_TY_LANDSCAPE_FROM = {40f, 490f, 160f, 490f};

    static final float[] EXPLOSION_TY_LANDSCAPE_TO = {50f, 480f, 155f, 490f};

    // 竖屏（width!=800）分组。
    static final float[] EXPLOSION_TX_PORTRAIT_FROM = {420f, 660f, 790f, 700f};

    static final float[] EXPLOSION_TX_PORTRAIT_TO = {390f, 540f, 770f, 700f};

    static final float[] EXPLOSION_TY_PORTRAIT_FROM = {120f, 510f, 210f, 500f};

    static final float[] EXPLOSION_TY_PORTRAIT_TO = {100f, 490f, 210f, 500f};

    private final float[] mProjection = new float[16];

    private final float[][] mBaseMatrices = new float[PLANE_COUNT][16];

    private final float[][] mPlaneMvp = new float[PLANE_COUNT][16];

    private final int[] mPlaneFrames = new int[PLANE_COUNT];

    private boolean mLandscape;

    private float mDesignWidth = PORTRAIT_DW;

    private float mDesignHeight = PORTRAIT_BASE_H;

    private float mKY = 1f;

    private float mScalePx = 1f;

    private float mVirtualWidth = PORTRAIT_CANVAS_WIDTH;

    private float mViewportY;

    private float mViewportWidth = PORTRAIT_CANVAS_WIDTH;

    private float mViewportHeight = PORTRAIT_VIEWPORT_HEIGHT;

    private float mBackgroundWidth = PORTRAIT_CANVAS_WIDTH;

    private float mBackgroundHeight = PORTRAIT_BG_HEIGHT;

    private float mFocal;

    private float mXOffset;

    private float mScrollOffset;

    private double mElapsedSeconds;

    private float mCycleSeconds;

    private float mClock;

    private long mLastTimeMs = -1L;

    private boolean mExplosionActive;

    private int mExplosionFrame;

    private float mExplosionOpacity;

    private float mExplosionTx = EXPLOSION_DEFAULT_TX;

    private float mExplosionTy = EXPLOSION_DEFAULT_TY;

    private float mExplosionRz = EXPLOSION_DEFAULT_RZ;

    public SparkScene() {
        for (int i = 0; i < PLANE_COUNT; i++) {
            mPlaneFrames[i] = LAST_FRAME;
        }
        resize((int) PORTRAIT_DW, (int) PORTRAIT_BASE_H);
    }

    public void resize(int width, int height) {
        if (width <= 0 || height <= 0) {
            return;
        }
        mLandscape = width > height;
        mDesignWidth = mLandscape ? LANDSCAPE_DW : PORTRAIT_DW;
        float baseHeight = mLandscape ? LANDSCAPE_BASE_H : PORTRAIT_BASE_H;
        mDesignHeight = mDesignWidth * (float) height / (float) width;
        mKY = mDesignHeight / baseHeight;
        mScalePx = width / mDesignWidth;

        mVirtualWidth = mLandscape ? LANDSCAPE_CANVAS_WIDTH : PORTRAIT_CANVAS_WIDTH;
        mViewportWidth = mVirtualWidth;
        mViewportHeight = (mLandscape ? LANDSCAPE_VIEWPORT_HEIGHT : PORTRAIT_VIEWPORT_HEIGHT) * mKY;
        mViewportY = (mLandscape ? LANDSCAPE_VIEWPORT_Y : 0f) * mKY;
        mBackgroundWidth = mVirtualWidth;
        mBackgroundHeight = (mLandscape ? LANDSCAPE_BG_HEIGHT : PORTRAIT_BG_HEIGHT) * mKY;
        mFocal = (mVirtualWidth * 0.5f) / (float) Math.tan(FIELD_OF_VIEW * 0.5f);

        mScrollOffset = computeScrollOffset();
        buildBaseMatrices();
        rebuildMatrices();
        recomputeSchedule();
    }

    private float computeScrollOffset() {
        // 竖屏一屏 480，横屏半屏 400（虚拟画布 1200）。
        if (mLandscape) {
            return -mXOffset * (mDesignWidth * 0.5f);
        }
        return -mXOffset * mDesignWidth;
    }

    public void setOffset(float xOffset) {
        mXOffset = xOffset;
        mScrollOffset = computeScrollOffset();
        rebuildMatrices();
    }

    public void update(long timeMs) {
        if (mLastTimeMs < 0L) {
            mLastTimeMs = timeMs;
            recomputeSchedule();
            return;
        }
        float dt = (timeMs - mLastTimeMs) / 1000f;
        mLastTimeMs = timeMs;
        if (dt <= 0f) {
            recomputeSchedule();
            return;
        }
        if (dt > MAX_DT) {
            dt = MAX_DT;
        }
        mElapsedSeconds += dt;
        double cycle = mElapsedSeconds % LOOP_SECONDS;
        if (cycle < 0.0) {
            cycle += LOOP_SECONDS;
        }
        mCycleSeconds = (float) cycle;
        mClock = CLOCK_MAX * mCycleSeconds / LOOP_SECONDS;
        recomputeSchedule();
    }

    private void recomputeSchedule() {
        for (int i = 0; i < PLANE_COUNT; i++) {
            mPlaneFrames[i] = planeFrameAt(mCycleSeconds, i);
        }
        recomputeExplosion(mCycleSeconds);
    }

    private void recomputeExplosion(float cycleSeconds) {
        mExplosionActive = false;
        mExplosionOpacity = 0f;
        mExplosionFrame = 0;
        mExplosionTx = EXPLOSION_DEFAULT_TX;
        mExplosionTy = EXPLOSION_DEFAULT_TY * mKY;
        mExplosionRz = EXPLOSION_DEFAULT_RZ;
        for (int event = 0; event < EXPLOSION_BEGIN.length; event++) {
            float local = cycleSeconds - EXPLOSION_BEGIN[event];
            if (local < 0f || local >= EXPLOSION_DURATION) {
                continue;
            }
            float progress = local / EXPLOSION_DURATION;
            float[] txFrom = mLandscape ? EXPLOSION_TX_LANDSCAPE_FROM : EXPLOSION_TX_PORTRAIT_FROM;
            float[] txTo = mLandscape ? EXPLOSION_TX_LANDSCAPE_TO : EXPLOSION_TX_PORTRAIT_TO;
            float[] tyFrom = mLandscape ? EXPLOSION_TY_LANDSCAPE_FROM : EXPLOSION_TY_PORTRAIT_FROM;
            float[] tyTo = mLandscape ? EXPLOSION_TY_LANDSCAPE_TO : EXPLOSION_TY_PORTRAIT_TO;
            mExplosionActive = true;
            mExplosionTx = lerp(txFrom[event], txTo[event], progress);
            mExplosionTy = lerp(tyFrom[event], tyTo[event], progress) * mKY;
            mExplosionRz = EXPLOSION_RZ[event];
            if (progress <= EXPLOSION_HOLD_FRACTION) {
                mExplosionOpacity = 1f;
            } else {
                mExplosionOpacity = (1f - progress) / (1f - EXPLOSION_HOLD_FRACTION);
                if (mExplosionOpacity < 0f) {
                    mExplosionOpacity = 0f;
                }
            }
            float anim = (EXPLOSION_FRAMES - 1) * progress;
            int frame = (int) Math.floor(anim);
            if (frame < 0) {
                frame = 0;
            } else if (frame >= EXPLOSION_FRAMES) {
                frame = EXPLOSION_FRAMES - 1;
            }
            mExplosionFrame = frame;
            return;
        }
    }

    /** 计算某一平面在 60 秒周期内 cycleSeconds 时刻的帧号（1..66）。 */
    public static int planeFrameAt(float cycleSeconds, int planeIndex) {
        if (planeIndex < 0 || planeIndex >= PLANE_COUNT) {
            return LAST_FRAME;
        }
        float[] begins = PLANE_BEGINS[planeIndex];
        float chosen = -1f;
        for (int i = 0; i < begins.length; i++) {
            float begin = begins[i];
            float local = cycleSeconds - begin;
            if (local >= 0f && local < PLANE_ANIM_DURATION && begin > chosen) {
                chosen = begin;
            }
        }
        if (chosen < 0f) {
            return LAST_FRAME;
        }
        float progress = (cycleSeconds - chosen) / PLANE_ANIM_DURATION;
        float value = 1f + (LAST_FRAME - 1f) * progress;
        int frame = (int) Math.floor(value + 0.5f);
        if (frame < 1) {
            return 1;
        }
        if (frame > LAST_FRAME) {
            return LAST_FRAME;
        }
        return frame;
    }

    // ==================== 帧图集映射 ====================

    /** 流光帧 n（1..66）在 11×6 图集中的列。 */
    public static int lineAtlasColumn(int frame) {
        return (clampLineFrame(frame) - 1) % ATLAS_COLS;
    }

    /** 流光帧 n（1..66）在 11×6 图集中的行。 */
    public static int lineAtlasRow(int frame) {
        return (clampLineFrame(frame) - 1) / ATLAS_COLS;
    }

    /** 写入流光帧 n 的 UV 矩形 [u0, v0, du, dv]。 */
    public static void lineFrameUvRect(int frame, float[] out) {
        int col = lineAtlasColumn(frame);
        int row = lineAtlasRow(frame);
        out[0] = col / (float) ATLAS_COLS;
        out[1] = row / (float) ATLAS_ROWS;
        out[2] = 1f / ATLAS_COLS;
        out[3] = 1f / ATLAS_ROWS;
    }

    /** 爆炸帧 n（0..15）在 840×840 图集中的像素 x（列优先：x=210*floor(n/4)）。 */
    public static int explosionCellX(int frame) {
        return EXPLOSION_TILE * (clampExplosionFrame(frame) / 4);
    }

    /** 爆炸帧 n（0..15）在 840×840 图集中的像素 y（列优先：y=210*floor(n%4)）。 */
    public static int explosionCellY(int frame) {
        return EXPLOSION_TILE * (clampExplosionFrame(frame) % 4);
    }

    /** 写入爆炸帧 n 的 UV 矩形 [u0, v0, du, dv]。 */
    public static void explosionUvRect(int frame, float[] out) {
        out[0] = explosionCellX(frame) / (float) EXPLOSION_ATLAS_SIZE;
        out[1] = explosionCellY(frame) / (float) EXPLOSION_ATLAS_SIZE;
        out[2] = EXPLOSION_TILE / (float) EXPLOSION_ATLAS_SIZE;
        out[3] = EXPLOSION_TILE / (float) EXPLOSION_ATLAS_SIZE;
    }

    private static int clampLineFrame(int frame) {
        if (frame < 1) {
            return 1;
        }
        if (frame > LAST_FRAME) {
            return LAST_FRAME;
        }
        return frame;
    }

    private static int clampExplosionFrame(int frame) {
        if (frame < 0) {
            return 0;
        }
        if (frame >= EXPLOSION_FRAMES) {
            return EXPLOSION_FRAMES - 1;
        }
        return frame;
    }

    // ==================== 矩阵 ====================

    private void buildBaseMatrices() {
        float c = (float) Math.cos(PLANE_RZ);
        float s = (float) Math.sin(PLANE_RZ);
        for (int i = 0; i < PLANE_COUNT; i++) {
            Plane p = PLANES[i];
            float[] m = mBaseMatrices[i];
            for (int j = 0; j < 16; j++) {
                m[j] = 0f;
            }
            // Flip and rotate the plane in its design coordinates before scaling screen y.
            // This also keeps the 3D paths aligned with the 2D flash positions on tall displays.
            m[0] = c;
            m[1] = s * mKY;
            m[4] = -s * p.sy;
            m[5] = c * p.sy * mKY;
            m[10] = 1f;
            m[12] = p.tx + CAMERA_TX;
            m[13] = (p.ty + CAMERA_TY) * mKY;
            m[14] = CAMERA_TZ;
            m[15] = 1f;
        }
    }

    private void buildProjection() {
        for (int i = 0; i < 16; i++) {
            mProjection[i] = 0f;
        }
        // 视口内部中心映射到屏幕设计坐标 (cx, cy)。
        float cx = mScrollOffset + mViewportWidth * 0.5f;
        float cy = mViewportY + mViewportHeight * 0.5f;
        float a = 2f * cx / mDesignWidth - 1f;
        float b = 1f - 2f * cy / mDesignHeight;
        float f = mFocal;
        // 透视投影（水平视野 fov=0.18 rad，相机在 z=+f）：z=-420 处缩放 f/(f+420)。
        mProjection[0] = 2f * f / mDesignWidth;
        mProjection[5] = -2f * f / mDesignHeight;
        mProjection[8] = -a;
        mProjection[9] = -b;
        mProjection[11] = -1f;
        mProjection[12] = a * f;
        mProjection[13] = b * f;
        mProjection[15] = f;
    }

    private void rebuildMatrices() {
        buildProjection();
        for (int i = 0; i < PLANE_COUNT; i++) {
            multiplyMM(mPlaneMvp[i], mProjection, mBaseMatrices[i]);
        }
    }

    /** out = a * b（列主序 4×4）；out 不能与 a、b 共用数组。 */
    private static void multiplyMM(float[] out, float[] a, float[] b) {
        for (int c = 0; c < 4; c++) {
            float b0 = b[c * 4];
            float b1 = b[c * 4 + 1];
            float b2 = b[c * 4 + 2];
            float b3 = b[c * 4 + 3];
            for (int r = 0; r < 4; r++) {
                out[c * 4 + r] = a[r] * b0 + a[4 + r] * b1 + a[8 + r] * b2 + a[12 + r] * b3;
            }
        }
    }

    /**
     * 背景 quad（局部 0..bgW, 0..bgH）的 MVP：先按 scrollOffset 平移，再映射到整屏设计坐标。
     */
    public void writeBackgroundMvp(float[] out) {
        for (int i = 0; i < 16; i++) {
            out[i] = 0f;
        }
        float sx = 2f / mDesignWidth;
        float sy = -2f / mDesignHeight;
        out[0] = sx;
        out[5] = sy;
        out[10] = 1f;
        out[12] = sx * mScrollOffset - 1f;
        out[13] = 1f;
        out[15] = 1f;
    }

    /**
     * 爆炸 quad（局部 0..204, 0..204）的 MVP。
     *
     * <p>根容器 scrollOffset → container(-15, -15*kY) → e_transform(translate tx/ty, rz)。
     * TML transform 未给 cx/cy，旋转中心在图像左上角（局部原点），rz 为角度。
     */
    public void writeExplosionMvp(float[] out) {
        for (int i = 0; i < 16; i++) {
            out[i] = 0f;
        }
        float sx = 2f / mDesignWidth;
        float sy = -2f / mDesignHeight;
        float rad = (float) Math.toRadians(mExplosionRz);
        float c = (float) Math.cos(rad);
        float s = (float) Math.sin(rad);
        float txDesign = mScrollOffset + EXPLOSION_CONTAINER_X + mExplosionTx;
        float tyDesign = EXPLOSION_CONTAINER_Y * mKY + mExplosionTy;
        out[0] = sx * c;
        out[1] = sy * s * mKY;
        out[4] = -sx * s;
        out[5] = sy * c * mKY;
        out[10] = 1f;
        out[12] = sx * txDesign - 1f;
        out[13] = 1f + sy * tyDesign;
        out[15] = 1f;
    }

    private static float lerp(float from, float to, float t) {
        return from + (to - from) * t;
    }

    // ==================== 访问器 ====================

    public boolean isLandscape() {
        return mLandscape;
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

    public float virtualWidth() {
        return mVirtualWidth;
    }

    public float viewportWidth() {
        return mViewportWidth;
    }

    public float viewportHeight() {
        return mViewportHeight;
    }

    public float viewportY() {
        return mViewportY;
    }

    public float backgroundWidth() {
        return mBackgroundWidth;
    }

    public float backgroundHeight() {
        return mBackgroundHeight;
    }

    public float focalLength() {
        return mFocal;
    }

    public float xOffset() {
        return mXOffset;
    }

    /** 根容器 x：竖屏 -xOffset*480，横屏 -xOffset*400。 */
    public float scrollOffset() {
        return mScrollOffset;
    }

    public float clock() {
        return mClock;
    }

    public float cycleSeconds() {
        return mCycleSeconds;
    }

    public int planeCount() {
        return PLANE_COUNT;
    }

    public Plane plane(int index) {
        return PLANES[index];
    }

    public int planeFrame(int index) {
        return mPlaneFrames[index];
    }

    /** 平面当前帧的 UV 矩形（写入 out[0..3]）。 */
    public void planeUvRect(int index, float[] out) {
        lineFrameUvRect(mPlaneFrames[index], out);
    }

    /** 世界 → NDC 的投影矩阵（列主序，16 个 float）。 */
    public float[] projection() {
        return mProjection;
    }

    /** 单个平面含相机变换与投影的最终 MVP（列主序）。 */
    public float[] planeMvp(int index) {
        return mPlaneMvp[index];
    }

    /** 现代适配后的平面高度 800*kY。 */
    public float planeHeight() {
        return PLANE_HEIGHT * mKY;
    }

    /** 现代适配后的平面 ty*kY。 */
    public float planeTy(int index) {
        return PLANES[index].ty * mKY;
    }

    public boolean explosionActive() {
        return mExplosionActive;
    }

    /** 爆炸当前帧号 0..15（列优先 4×4 图集）。 */
    public int explosionFrame() {
        return mExplosionFrame;
    }

    public float explosionOpacity() {
        return mExplosionOpacity;
    }

    /** 爆炸 transform 的 tx（水平设计单位，不乘 kY）。 */
    public float explosionTx() {
        return mExplosionTx;
    }

    /** 爆炸 transform 的 ty（已乘 kY 的设计单位）。 */
    public float explosionTy() {
        return mExplosionTy;
    }

    /** 爆炸 transform 的 rz（角度）。 */
    public float explosionRz() {
        return mExplosionRz;
    }
}
