package com.reandroid.wallpaper.chroma;

import android.content.SharedPreferences;
import android.view.MotionEvent;

/**
 * Chroma 的纯逻辑层：颜色、速度与触摸位置。
 *
 * <p>原版的 {@code u_Time} 是"每画一帧加一"的整数，速度实际由帧率决定。这里改成按真实
 * 时间累计的虚拟帧数：默认按 25 fps 换算，与原版 40 ms 节流的默认观感一致，同时不受
 * 设备帧率影响。暂停或掉帧造成的长间隔不计入，恢复后不会跳一大段。
 */
final class ChromaScene {

    static final String KEY_COLOR = "chroma_color";
    static final String KEY_SPEED = "chroma_speed";

    static final String COLOR_CHROMA = "chroma";
    static final String COLOR_HOLO = "holo";
    static final String COLOR_BW = "bw";

    private static final String ASSET_DIR = "chroma/drawable/";
    private static final int MAX_TOUCHES = 4;
    /** 原版默认 40 ms 一帧；虚拟时间按这个帧率换算。 */
    private static final float REFERENCE_FPS = 25.0f;
    /** 超过这个间隔视为暂停/掉帧，不把空档算进动画。 */
    private static final long MAX_STEP_MS = 1000L;

    private final float[] mTouchX = {-1.0f, -1.0f, -1.0f, -1.0f};

    private String mColor = COLOR_CHROMA;
    private int mSpeedPercent = 100;

    private int mWidth;
    private int mHeight;

    private long mLastTimeMs = -1L;
    private float mFrameTime;

    void setViewport(int width, int height) {
        synchronized (this) {
            mWidth = width;
            mHeight = height;
        }
    }

    void setPluginPrefs(SharedPreferences prefs) {
        if (prefs == null) {
            return;
        }
        String color = prefs.getString(KEY_COLOR, COLOR_CHROMA);
        int speed = prefs.getInt(KEY_SPEED, 100);
        synchronized (this) {
            mColor = normalizeColor(color);
            mSpeedPercent = clamp(speed, 25, 200);
        }
    }

    /** 推进虚拟帧数；每帧在渲染线程调用。 */
    void update(long timeMs) {
        synchronized (this) {
            if (mLastTimeMs >= 0L) {
                long delta = timeMs - mLastTimeMs;
                if (delta > 0L && delta <= MAX_STEP_MS) {
                    float fps = REFERENCE_FPS * mSpeedPercent / 100.0f;
                    mFrameTime += delta * fps / 1000.0f;
                }
            }
            mLastTimeMs = timeMs;
        }
    }

    float frameTime() {
        synchronized (this) {
            return mFrameTime;
        }
    }

    void getTouch(float[] out) {
        synchronized (this) {
            System.arraycopy(mTouchX, 0, out, 0, MAX_TOUCHES);
        }
    }

    String color() {
        synchronized (this) {
            return mColor;
        }
    }

    String colorAssetPath() {
        return assetPath(color());
    }

    static String assetPath(String color) {
        switch (normalizeColor(color)) {
            case COLOR_HOLO:
                return ASSET_DIR + "swath_holoblue.png";
            case COLOR_BW:
                return ASSET_DIR + "swath_bw.png";
            case COLOR_CHROMA:
            default:
                return ASSET_DIR + "swath_chroma.png";
        }
    }

    void onTouchEvent(MotionEvent event) {
        if (event == null) {
            return;
        }
        synchronized (this) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                clearTouch();
                return;
            }
            int count = Math.min(event.getPointerCount(), MAX_TOUCHES);
            int width = mWidth > 0 ? mWidth : 1;
            for (int i = 0; i < MAX_TOUCHES; i++) {
                mTouchX[i] = i < count ? event.getX(i) / width : -1.0f;
            }
        }
    }

    private void clearTouch() {
        for (int i = 0; i < MAX_TOUCHES; i++) {
            mTouchX[i] = -1.0f;
        }
    }

    private static String normalizeColor(String color) {
        switch (color == null ? "" : color) {
            case COLOR_HOLO:
                return COLOR_HOLO;
            case COLOR_BW:
                return COLOR_BW;
            case COLOR_CHROMA:
            default:
                return COLOR_CHROMA;
        }
    }

    private static int clamp(int value, int min, int max) {
        if (value < min) return min;
        if (value > max) return max;
        return value;
    }
}
