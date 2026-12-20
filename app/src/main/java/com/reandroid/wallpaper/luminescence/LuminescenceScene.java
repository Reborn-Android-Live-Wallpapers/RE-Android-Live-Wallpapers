package com.reandroid.wallpaper.luminescence;

/**
 * Luminescence 的纯逻辑层：背景光斑关键帧、触摸光斑与张力动画、网格着色器 uniform。
 *
 * <p>不依赖 GL / MotionEvent / SharedPreferences，JVM 单元测试可以直接推进时间与触发触摸。
 * 所有坐标与尺寸按当前屏幕重新推导，不沿用参考实现的固定 480x800 设计像素。
 */
final class LuminescenceScene {

    static final int BACKGROUND_COLOR_ARGB = 0xFF2E2B8F;
    static final float BACKGROUND_R = ((BACKGROUND_COLOR_ARGB >> 16) & 0xFF) / 255f;
    static final float BACKGROUND_G = ((BACKGROUND_COLOR_ARGB >> 8) & 0xFF) / 255f;
    static final float BACKGROUND_B = (BACKGROUND_COLOR_ARGB & 0xFF) / 255f;

    static final int SPOT_COUNT = 16;
    static final int ALWAYS_VISIBLE_SPOTS = 10;

    static final int TEXTURE_BACKLIGHT_14 = 0;
    static final int TEXTURE_BACKLIGHT_13 = 1;

    /** 网格纵向可见世界单位：竖屏沿用原设计的 20，横屏沿用 12。 */
    static final float V_UNITS_PORTRAIT = 20f;

    static final float V_UNITS_LANDSCAPE = 12f;

    /** 原设计基准尺寸。 */
    private static final float BASE_WIDTH_PORTRAIT = 480f;

    private static final float BASE_HEIGHT_PORTRAIT = 800f;
    private static final float BASE_WIDTH_LANDSCAPE = 800f;
    private static final float BASE_HEIGHT_LANDSCAPE = 480f;
    private static final float W_MULT_PORTRAIT = 2.0f;
    private static final float W_MULT_LANDSCAPE = 1.5f;

    private static final float TOUCH_DIAMETER_BASE = 700f;
    private static final float TOUCH_PRESS_OPACITY = 0.9f;
    private static final float TOUCH_RELEASE_SECONDS = 1.0f;
    private static final float PRESS_ANIMATION_SECONDS = 0.2f;
    private static final float RELEASE_ANIMATION_SECONDS = 1.5f;
    private static final float TENSION_DEPTH = 1.3f;
    private static final float TENSION_RELEASE_LENGTH = 16f;

    private static final float TOUCH_VALUE_X_PORTRAIT = 1.0f;
    private static final float TOUCH_VALUE_X_LANDSCAPE = 1.57f;
    private static final float TOUCH_VALUE_Y_PORTRAIT = 0.0f;
    private static final float TOUCH_VALUE_Y_LANDSCAPE = 0.025f;

    private static final float TOUCH_COLOR_PERIOD = 10f;
    /** 8/12/16/20s 与触摸色 10s 的公倍数，避免长时间运行后浮点相位漂移。 */
    private static final float ANIMATION_WRAP_PERIOD = 240f;

    private static final float HIDDEN_TOUCH_COORD = -100f;

    private static final float[] PRESS_KEYS = {0.5f, 1.5f, 1.0f};
    private static final float[] TENSION_RELEASE_KEYS = {1.0f, TENSION_RELEASE_LENGTH};
    private static final float[] ONE_TO_ZERO_KEYS = {1.0f, 0.0f};
    /** 6 个 RGBA 关键帧，10s 循环。 */
    private static final float[] TOUCH_COLOR_KEYS = {
        1.0f, 0.13f, 0.95f, 1.0f,
        1.0f, 0.15f, 1.0f, 0.64f,
        1.0f, 0.12f, 0.82f, 0.99f,
        1.0f, 0.65f, 0.04f, 0.69f,
        1.0f, 0.56f, 0.0f, 1.0f,
        1.0f, 0.13f, 0.95f, 1.0f,
    };

    private static final SpotDef[] SPOTS = {
        spot(
                TEXTURE_BACKLIGHT_14,
                0f,
                0f,
                900f,
                0xFF0AD63D,
                keys(0f, -400f, -580f, 0f),
                20f,
                keys(0f, -350f, -360f, 0f),
                20f),
        spot(
                TEXTURE_BACKLIGHT_14,
                0f,
                0f,
                850f,
                0xFF28FF2B,
                keys(0f, -480f, -560f, 0f),
                12f,
                keys(0f, -230f, -340f, 0f),
                12f),
        spot(
                TEXTURE_BACKLIGHT_14,
                0f,
                0f,
                700f,
                0xFF00FFFC,
                keys(50f, 250f, 500f, 800f, 480f, 230f, 50f),
                16f,
                keys(20f, 70f, 150f, 100f, 20f),
                16f),
        spot(
                TEXTURE_BACKLIGHT_14,
                0f,
                0f,
                600f,
                0xFF00B8FF,
                keys(100f, -300f, -50f, 100f),
                12f,
                keys(750f, 200f, -200f, 750f),
                12f),
        spot(
                TEXTURE_BACKLIGHT_14,
                0f,
                0f,
                800f,
                0xFF00B8FF,
                keys(400f, 800f, 400f),
                16f,
                keys(100f, 400f, 100f),
                16f),
        spot(
                TEXTURE_BACKLIGHT_14,
                -400f,
                0f,
                900f,
                0xFFFF00DF,
                null,
                0f,
                keys(-100f, 410f, -100f),
                8f),
        spot(
                TEXTURE_BACKLIGHT_14,
                0f,
                300f,
                850f,
                0xFF28FF2B,
                keys(240f, 700f, 640f, 420f, 240f),
                12f,
                null,
                0f),
        spot(
                TEXTURE_BACKLIGHT_14,
                0f,
                0f,
                900f,
                0xFFFF00DF,
                keys(500f, 350f, 500f),
                8f,
                keys(-100f, 310f, -100f),
                8f),
        spot(
                TEXTURE_BACKLIGHT_13,
                500f,
                -150f,
                650f,
                0xFFFFFFFF,
                keys(500f, 220f, 380f, 500f),
                12f,
                keys(-150f, 0f, -70f, 0f, -150f),
                12f),
        spot(
                TEXTURE_BACKLIGHT_13,
                0f,
                0f,
                500f,
                0xFFFFFFFF,
                keys(-20f, -220f, 0f, 100f, -20f),
                12f,
                keys(-150f, 200f, 800f, 300f, -150f),
                12f),
        // 以下 6 个只在横屏绘制。
        spot(
                TEXTURE_BACKLIGHT_14,
                0f,
                0f,
                1000f,
                0xFF0AD63D,
                keys(600f, 700f, 880f, 600f),
                20f,
                keys(-300f, -150f, -70f, -120f, -300f),
                20f),
        spot(
                TEXTURE_BACKLIGHT_14,
                0f,
                0f,
                1000f,
                0xFFAA00FF,
                keys(800f, 700f, 680f, 800f),
                20f,
                keys(-250f, -350f, -400f, -300f, -250f),
                20f),
        spot(
                TEXTURE_BACKLIGHT_14,
                950f,
                0f,
                800f,
                0xFFFF00DF,
                null,
                0f,
                keys(410f, -150f, 410f),
                8f),
        spot(
                TEXTURE_BACKLIGHT_14,
                0f,
                0f,
                900f,
                0xFF00FFFC,
                keys(1150f, 1250f, 1400f, 1500f, 1480f, 1230f, 1150f),
                16f,
                keys(20f, 70f, 150f, 100f, 20f),
                16f),
        spot(
                TEXTURE_BACKLIGHT_13,
                0f,
                0f,
                500f,
                0xFFFFFFFF,
                keys(850f, 1000f, 940f, 850f),
                12f,
                keys(-150f, 0f, -70f, 0f, -150f),
                12f),
        spot(
                TEXTURE_BACKLIGHT_14,
                0f,
                0f,
                600f,
                0xFF00B8FF,
                keys(1200f, 1300f, 1250f, 1200f),
                12f,
                keys(170f, 30f, 60f, 170f),
                12f),
    };

    private static final class SpotDef {
        final int texture;
        final float baseX;
        final float baseY;
        final float width;
        final float height;
        final float r;
        final float g;
        final float b;
        final float a;
        final float[] xKeys;
        final float[] yKeys;
        final float xDuration;
        final float yDuration;

        SpotDef(
                int texture,
                float baseX,
                float baseY,
                float width,
                float height,
                int argb,
                float[] xKeys,
                float xDuration,
                float[] yKeys,
                float yDuration) {
            this.texture = texture;
            this.baseX = baseX;
            this.baseY = baseY;
            this.width = width;
            this.height = height;
            this.r = ((argb >> 16) & 0xFF) / 255f;
            this.g = ((argb >> 8) & 0xFF) / 255f;
            this.b = (argb & 0xFF) / 255f;
            this.a = ((argb >>> 24) & 0xFF) / 255f;
            this.xKeys = xKeys;
            this.yKeys = yKeys;
            this.xDuration = xDuration;
            this.yDuration = yDuration;
        }
    }

    private static SpotDef spot(
            int texture,
            float x,
            float y,
            float size,
            int argb,
            float[] xKeys,
            float xDuration,
            float[] yKeys,
            float yDuration) {
        return new SpotDef(texture, x, y, size, size, argb, xKeys, xDuration, yKeys, yDuration);
    }

    private static float[] keys(float... values) {
        return values;
    }

    private static final class Tween {
        float value;
        private float[] keys;
        private float duration;
        private float elapsed;
        private boolean active;

        void snap(float value) {
            this.value = value;
            keys = null;
            duration = 0f;
            elapsed = 0f;
            active = false;
        }

        void start(float[] keys, float duration) {
            this.keys = keys;
            this.duration = duration;
            elapsed = 0f;
            active = duration > 0f && keys.length > 1;
            value = keys[0];
            if (!active) {
                value = keys[keys.length - 1];
            }
        }

        void update(float dt) {
            if (!active) {
                return;
            }
            elapsed += dt;
            if (elapsed >= duration) {
                value = keys[keys.length - 1];
                active = false;
            } else {
                value = evalKeyframes(keys, duration, elapsed);
            }
        }
    }

    private final float[] mSpotX = new float[SPOT_COUNT];
    private final float[] mSpotY = new float[SPOT_COUNT];
    private final float[] mSpotWidth = new float[SPOT_COUNT];
    private final float[] mSpotHeight = new float[SPOT_COUNT];
    private final float[] mTouchColor = new float[4];

    private final Tween mTouchOpacity = new Tween();
    private final Tween mTension = new Tween();
    private final Tween mTensionWidth = new Tween();
    private final Tween mReflect = new Tween();

    private int mWidth = 1;
    private int mHeight = 1;
    private boolean mLandscape;
    private float mBaseWidth = BASE_WIDTH_PORTRAIT;
    private float mBaseHeight = BASE_HEIGHT_PORTRAIT;
    private float mWMult = W_MULT_PORTRAIT;
    private float mVirtualWidth = 1f;
    private float mVirtualHeight = 1f;
    private float mScaleX = 1f;
    private float mScaleY = 1f;
    private float mSpotScale = 1f;
    private float mTouchDiameter = TOUCH_DIAMETER_BASE;
    private float mHUnits = V_UNITS_PORTRAIT;
    private float mVUnits = V_UNITS_PORTRAIT;
    private float mTouchValueX = TOUCH_VALUE_X_PORTRAIT;
    private float mTouchValueY = TOUCH_VALUE_Y_PORTRAIT;

    private float mTime;
    private float mXOffset;
    private float mTouchX = HIDDEN_TOUCH_COORD;
    private float mTouchY = HIDDEN_TOUCH_COORD;

    LuminescenceScene(int width, int height) {
        resize(width, height);
        resetTouch();
        updateSpots();
        updateTouchColor();
    }

    void resize(int width, int height) {
        mWidth = Math.max(1, width);
        mHeight = Math.max(1, height);
        mLandscape = mWidth > mHeight;
        mBaseWidth = mLandscape ? BASE_WIDTH_LANDSCAPE : BASE_WIDTH_PORTRAIT;
        mBaseHeight = mLandscape ? BASE_HEIGHT_LANDSCAPE : BASE_HEIGHT_PORTRAIT;
        mWMult = mLandscape ? W_MULT_LANDSCAPE : W_MULT_PORTRAIT;
        mVirtualWidth = mWidth * mWMult;
        mVirtualHeight = mHeight;
        float virtualBaseWidth = mBaseWidth * mWMult;
        mScaleX = mVirtualWidth / virtualBaseWidth;
        mScaleY = mHeight / mBaseHeight;
        mSpotScale = mWidth / mBaseWidth;
        mTouchDiameter = TOUCH_DIAMETER_BASE * mSpotScale;
        mVUnits = mLandscape ? V_UNITS_LANDSCAPE : V_UNITS_PORTRAIT;
        mHUnits = mVUnits * mWidth / (float) mHeight;
        mTouchValueX = mLandscape ? TOUCH_VALUE_X_LANDSCAPE : TOUCH_VALUE_X_PORTRAIT;
        mTouchValueY = mLandscape ? TOUCH_VALUE_Y_LANDSCAPE : TOUCH_VALUE_Y_PORTRAIT;
        updateSpots();
    }

    void update(float dtSeconds) {
        if (dtSeconds <= 0f) {
            return;
        }
        mTime = (mTime + dtSeconds) % ANIMATION_WRAP_PERIOD;
        mTouchOpacity.update(dtSeconds);
        mTension.update(dtSeconds);
        mTensionWidth.update(dtSeconds);
        mReflect.update(dtSeconds);
        updateSpots();
        updateTouchColor();
    }

    void setOffset(float xOffset) {
        mXOffset = xOffset;
    }

    void onPress(float x, float y) {
        mTouchX = x;
        mTouchY = y;
        mTouchOpacity.snap(TOUCH_PRESS_OPACITY);
        mTension.start(PRESS_KEYS, PRESS_ANIMATION_SECONDS);
        mTensionWidth.start(PRESS_KEYS, PRESS_ANIMATION_SECONDS);
        mReflect.snap(0f);
    }

    void onDrag(float x, float y) {
        mTouchX = x;
        mTouchY = y;
        mTouchOpacity.snap(TOUCH_PRESS_OPACITY);
        mTension.snap(1f);
        mTensionWidth.snap(1f);
        mReflect.snap(1f);
    }

    void onRelease(float x, float y) {
        mTouchX = x;
        mTouchY = y;
        mTouchOpacity.start(ONE_TO_ZERO_KEYS, TOUCH_RELEASE_SECONDS);
        mTension.start(TENSION_RELEASE_KEYS, RELEASE_ANIMATION_SECONDS);
        mTensionWidth.start(ONE_TO_ZERO_KEYS, RELEASE_ANIMATION_SECONDS);
        mReflect.start(ONE_TO_ZERO_KEYS, RELEASE_ANIMATION_SECONDS);
    }

    void onCancel() {
        onRelease(mTouchX, mTouchY);
    }

    void resetTouch() {
        mTouchX = HIDDEN_TOUCH_COORD;
        mTouchY = HIDDEN_TOUCH_COORD;
        mTouchOpacity.snap(0f);
        mTension.snap(0f);
        mTensionWidth.snap(0f);
        mReflect.snap(0f);
    }

    private void updateSpots() {
        for (int i = 0; i < SPOT_COUNT; i++) {
            SpotDef def = SPOTS[i];
            float rawX =
                    def.xKeys != null ? evalKeyframes(def.xKeys, def.xDuration, mTime) : def.baseX;
            float rawY =
                    def.yKeys != null ? evalKeyframes(def.yKeys, def.yDuration, mTime) : def.baseY;
            mSpotX[i] = rawX * mScaleX;
            mSpotY[i] = rawY * mScaleY;
            mSpotWidth[i] = def.width * mSpotScale;
            mSpotHeight[i] = def.height * mSpotScale;
        }
    }

    private void updateTouchColor() {
        for (int i = 0; i < 4; i++) {
            mTouchColor[i] = evalKeyframes(TOUCH_COLOR_KEYS, TOUCH_COLOR_PERIOD, mTime, i, 4);
        }
    }

    static float evalKeyframes(float[] keys, float duration, float time) {
        return evalKeyframes(keys, duration, time, 0, 1);
    }

    /**
     * 线性关键帧循环。keys 均分到 duration，首尾通常相等以保持循环连续。
     * offset/stride 用于从交错的多通道关键帧里取某一通道。
     */
    static float evalKeyframes(float[] keys, float duration, float time, int offset, int stride) {
        int count = keys.length / stride;
        if (count <= 0) {
            return 0f;
        }
        if (count == 1 || duration <= 0f) {
            return keys[offset];
        }
        float t = time % duration;
        if (t < 0f) {
            t += duration;
        }
        float position = t / duration * (count - 1);
        int index = (int) position;
        if (index >= count - 1) {
            return keys[offset + (count - 1) * stride];
        }
        float fraction = position - index;
        float from = keys[offset + index * stride];
        float to = keys[offset + (index + 1) * stride];
        return from + (to - from) * fraction;
    }

    int width() {
        return mWidth;
    }

    int height() {
        return mHeight;
    }

    boolean isLandscape() {
        return mLandscape;
    }

    float virtualWidth() {
        return mVirtualWidth;
    }

    float virtualHeight() {
        return mVirtualHeight;
    }

    float baseWidth() {
        return mBaseWidth;
    }

    float baseHeight() {
        return mBaseHeight;
    }

    float wMult() {
        return mWMult;
    }

    float scaleX() {
        return mScaleX;
    }

    float scaleY() {
        return mScaleY;
    }

    float spotScale() {
        return mSpotScale;
    }

    float xOffset() {
        return mXOffset;
    }

    float scrollOffset() {
        return mXOffset * (mWidth - mVirtualWidth);
    }

    int spotCount() {
        return SPOT_COUNT;
    }

    boolean isSpotVisible(int index) {
        return index < ALWAYS_VISIBLE_SPOTS || mLandscape;
    }

    int spotTexture(int index) {
        return SPOTS[index].texture;
    }

    float spotX(int index) {
        return mSpotX[index];
    }

    float spotY(int index) {
        return mSpotY[index];
    }

    float spotWidth(int index) {
        return mSpotWidth[index];
    }

    float spotHeight(int index) {
        return mSpotHeight[index];
    }

    void fillSpotColor(int index, float[] out) {
        SpotDef def = SPOTS[index];
        out[0] = def.r;
        out[1] = def.g;
        out[2] = def.b;
        out[3] = def.a;
    }

    float touchX() {
        return mTouchX;
    }

    float touchY() {
        return mTouchY;
    }

    float touchDiameter() {
        return mTouchDiameter;
    }

    float touchSpotX() {
        return mTouchX - mTouchDiameter * 0.5f;
    }

    float touchSpotY() {
        return mTouchY - mTouchDiameter * 0.5f;
    }

    float touchSpotSize() {
        return mTouchDiameter;
    }

    float touchOpacity() {
        return mTouchOpacity.value;
    }

    float touchColorComponent(int component) {
        return mTouchColor[component];
    }

    void fillTouchTint(float[] out) {
        out[0] = mTouchColor[0];
        out[1] = mTouchColor[1];
        out[2] = mTouchColor[2];
        out[3] = mTouchColor[3] * mTouchOpacity.value;
    }

    float touchTension() {
        return mTension.value;
    }

    float touchTensionWidth() {
        return mTensionWidth.value;
    }

    float reflectOnOff() {
        return mReflect.value;
    }

    float hUnits() {
        return mHUnits;
    }

    float vUnits() {
        return mVUnits;
    }

    float heightDenomX() {
        return 2f * mHUnits - 1f;
    }

    float heightDenomY() {
        return 2f * mVUnits - 1f;
    }

    /** 网格在顶点着色器里的横向平移（世界单位），占屏幕的同一比例。 */
    float meshScrollShift() {
        return -mHUnits * mXOffset;
    }

    float shaderOffsetX() {
        return mTouchX / mWidth - 0.5f + mXOffset / mTouchValueX;
    }

    float shaderOffsetY() {
        return mTouchY / mHeight - 0.5f - mTouchValueY;
    }

    float shaderOffsetZ() {
        float wave = (float) Math.sin(Math.toRadians(mTension.value * 90.0))
                * TENSION_DEPTH
                * mTensionWidth.value;
        return wave + mTensionWidth.value * TENSION_DEPTH;
    }

    float shaderEffectOn() {
        return mReflect.value;
    }
}
