package com.reandroid.wallpaper.fluorescence;

import android.content.SharedPreferences;

import java.util.Random;

/**
 * Fluorescence 壁纸场景逻辑：漂浮的彩色发光点、生命周期与运动模式。
 *
 * <p>点坐标使用高度归一化空间：y 在 [-1, 1]，x 在 [-aspect, aspect]，x/y 每单位像素数相同，
 * 因此旋转与缩放后仍是正圆。渲染层只负责把 {@link #buildVertices()} 生成的顶点交给 GPU。
 */
final class FluorescenceScene {

    static final int MAX_DOTS = 200;

    static final String PREF_COLOR = "fluorescence_color";
    static final String PREF_SCALE = "fluorescence_scale";
    static final String PREF_SPEED = "fluorescence_speed";
    static final String PREF_AMOUNT = "fluorescence_amount";
    static final String PREF_PATTERN = "fluorescence_pattern";

    /** 顶点布局：位置(2) + UV(2) + 颜色(4) + alpha(1) + 贴图下标(1)。 */
    static final int FLOATS_PER_VERTEX = 10;

    static final int VERTICES_PER_QUAD = 6;

    private static final float[][] BLUE_PALETTE = {
        {0.117f, 0.372f, 0.921f},
        {0.408f, 0.753f, 0.858f},
        {0.46f, 0.137f, 0.519f},
        {0.462f, 0.227f, 0.874f},
        {0.016f, 0.016f, 0.016f},
        {0.141f, 0.224f, 0.926f},
        {0.016f, 0.094f, 0.149f},
        {0.082f, 0.047f, 0.259f},
        {0.2f, 0.2f, 0.2f},
        {0.016f, 0.016f, 0.016f},
        {0.102f, 0.22f, 0.4f},
        {0.133f, 0.067f, 0.196f},
        {0.086f, 0.122f, 0.294f},
        {0.075f, 0.094f, 0.18f},
        {0.102f, 0.18f, 0.376f},
        {0.047f, 0.121f, 0.173f}
    };

    private static final float[][] GREEN_PALETTE = {
        {0.633f, 0.888f, 0.067f},
        {0.42f, 0.812f, 0.106f},
        {0.811f, 0.809f, 0.007f},
        {0.518f, 0.831f, 0.016f},
        {0.365f, 0.906f, 0.035f}
    };

    private static final float[][] ORANGE_PALETTE = {
        {0.882f, 0.419f, 0.125f},
        {0.925f, 0.616f, 0.07f},
        {0.745f, 0.58f, 0.12f},
        {0.914f, 0.663f, 0.063f},
        {0.921f, 0.45f, 0.133f}
    };

    private static final float[][][] PALETTES = {BLUE_PALETTE, GREEN_PALETTE, ORANGE_PALETTE};

    static final class Dot {
        float x, y;
        float vx, vy;
        float size;
        int type;
        final float[] color = new float[3];
        float life;
        float maxLife;
        float rotation;
        float rotationSpeed;
        float alpha;
    }

    private final Random mRandom = new Random();
    final Dot[] mDots = new Dot[MAX_DOTS];
    final float[] mVertexData = new float[MAX_DOTS * VERTICES_PER_QUAD * FLOATS_PER_VERTEX];

    private int mColorScheme;
    private int mPattern;
    private float mScale = 1.0f;
    private float mSpeed = 1.0f;
    private int mActiveCount = 50;
    private float mAspect = 1f;
    private float mTime;
    private int mVertexFloats;

    FluorescenceScene() {
        for (int i = 0; i < MAX_DOTS; i++) {
            mDots[i] = new Dot();
            initDot(mDots[i]);
        }
    }

    /** 插件设置注入（GLESScene / Preview 反射调用）。 */
    public synchronized void setPluginPrefs(SharedPreferences prefs) {
        applyPrefs(prefs);
    }

    synchronized void applyPrefs(SharedPreferences prefs) {
        if (prefs == null) {
            return;
        }
        setColorScheme(prefInt(prefs, PREF_COLOR, 0));
        setScale(0.5f + (prefInt(prefs, PREF_SCALE, 100) - 50) * 0.01f);
        setSpeed(0.5f + (prefInt(prefs, PREF_SPEED, 100) - 50) * 0.01f);
        setAmount(prefInt(prefs, PREF_AMOUNT, 50));
        setPattern(prefInt(prefs, PREF_PATTERN, 0));
    }

    private static int prefInt(SharedPreferences prefs, String key, int def) {
        Object value = prefs.getAll().get(key);
        if (value instanceof Number) {
            return ((Number) value).intValue();
        }
        if (value instanceof String) {
            try {
                return Integer.parseInt((String) value);
            } catch (NumberFormatException ignored) {
            }
        }
        return def;
    }

    synchronized void resize(int width, int height) {
        if (width <= 0 || height <= 0) {
            return;
        }
        mAspect = width / (float) height;
    }

    synchronized float aspect() {
        return mAspect;
    }

    synchronized void setColorScheme(int colorScheme) {
        mColorScheme = Math.max(0, Math.min(PALETTES.length - 1, colorScheme));
        for (int i = 0; i < mActiveCount; i++) {
            setColor(mDots[i]);
        }
    }

    synchronized void setScale(float scale) {
        mScale = Math.max(0.2f, Math.min(3.0f, scale));
    }

    synchronized void setSpeed(float speed) {
        mSpeed = Math.max(0.05f, Math.min(5.0f, speed));
    }

    synchronized void setAmount(int count) {
        int clamped = Math.max(1, Math.min(MAX_DOTS, count));
        if (clamped > mActiveCount) {
            for (int i = mActiveCount; i < clamped; i++) {
                initDot(mDots[i]);
            }
        }
        mActiveCount = clamped;
    }

    synchronized void setPattern(int pattern) {
        mPattern = Math.max(0, Math.min(4, pattern));
    }

    synchronized int activeCount() {
        return mActiveCount;
    }

    synchronized int currentPattern() {
        return mPattern;
    }

    synchronized int currentColorScheme() {
        return mColorScheme;
    }

    synchronized void update(float deltaSeconds) {
        if (deltaSeconds <= 0f) {
            return;
        }
        float dt = Math.min(0.1f, deltaSeconds);
        mTime += dt * mSpeed;
        for (int i = 0; i < mActiveCount; i++) {
            Dot dot = mDots[i];
            dot.life -= dt;
            if (dot.life <= 0f) {
                initDot(dot);
                continue;
            }
            float lifeRatio = dot.life / dot.maxLife;
            if (lifeRatio < 0.2f) {
                dot.alpha = lifeRatio * 5f;
            } else if (lifeRatio > 0.8f) {
                dot.alpha = (1f - lifeRatio) * 5f;
            } else {
                dot.alpha = 1f;
            }

            dot.x += dot.vx * dt * mSpeed;
            dot.y += dot.vy * dt * mSpeed;
            dot.rotation += dot.rotationSpeed * dt;
            updateMotion(dot);

            if (dot.x < -1.5f || dot.x > 1.5f || dot.y < -1.5f || dot.y > 1.5f) {
                initDot(dot);
            }
        }
    }

    private void updateMotion(Dot dot) {
        switch (mPattern) {
            case 0:
                break;
            case 1: {
                float t = (mTime * 0.5f) % 1f;
                if (t < 0.2f) {
                    dot.vx = 0.1f;
                    dot.vy = 0f;
                } else if (t < 0.4f) {
                    dot.vx = 0f;
                    dot.vy = 0.1f;
                } else if (t < 0.6f) {
                    dot.vx = -0.1f;
                    dot.vy = 0f;
                } else if (t < 0.8f) {
                    dot.vx = 0f;
                    dot.vy = -0.1f;
                } else {
                    dot.vx = 0.05f;
                    dot.vy = 0.05f;
                }
                break;
            }
            case 2: {
                float t = (mTime * 0.5f) % 1f;
                if (t < 0.2f) {
                    dot.vx = -0.1f;
                    dot.vy = 0f;
                } else if (t < 0.4f) {
                    dot.vx = 0f;
                    dot.vy = -0.1f;
                } else if (t < 0.6f) {
                    dot.vx = 0.1f;
                    dot.vy = 0f;
                } else if (t < 0.8f) {
                    dot.vx = 0f;
                    dot.vy = 0.1f;
                } else {
                    dot.vx = -0.05f;
                    dot.vy = -0.05f;
                }
                break;
            }
            case 3: {
                // 周期性向中心聚拢 / 向外扩散
                float t = (mTime * 0.5f) % 1f;
                float dx = -dot.x;
                float dy = -dot.y;
                float len = (float) Math.sqrt(dx * dx + dy * dy);
                if (len < 0.0001f) {
                    dx = 1f;
                    dy = 0f;
                } else {
                    dx /= len;
                    dy /= len;
                }
                float dir = t < 0.5f ? 1f : -1f;
                dot.vx = dx * 0.1f * dir;
                dot.vy = dy * 0.1f * dir;
                break;
            }
            case 4:
            default: {
                // 对角方向依次切换
                float t = (mTime * 0.5f) % 1f;
                if (t < 0.25f) {
                    dot.vx = 0.07f;
                    dot.vy = 0.07f;
                } else if (t < 0.5f) {
                    dot.vx = 0.07f;
                    dot.vy = -0.07f;
                } else if (t < 0.75f) {
                    dot.vx = -0.07f;
                    dot.vy = 0.07f;
                } else {
                    dot.vx = -0.07f;
                    dot.vy = -0.07f;
                }
                break;
            }
        }
    }

    private void initDot(Dot dot) {
        dot.x = (mRandom.nextFloat() - 0.5f) * 2f;
        dot.y = (mRandom.nextFloat() - 0.5f) * 2f;
        dot.vx = (mRandom.nextFloat() - 0.5f) * 0.2f;
        dot.vy = (mRandom.nextFloat() - 0.5f) * 0.2f;
        dot.size = 0.03f + mRandom.nextFloat() * 0.07f;
        dot.type = mRandom.nextInt(FluorescenceTextures.COUNT);
        setColor(dot);
        dot.maxLife = 5f + mRandom.nextFloat() * 10f;
        dot.life = dot.maxLife;
        dot.alpha = 0f;
        dot.rotation = mRandom.nextFloat() * 360f;
        dot.rotationSpeed = (mRandom.nextFloat() - 0.5f) * 45f;
    }

    private void setColor(Dot dot) {
        float[][] palette = PALETTES[Math.max(0, Math.min(PALETTES.length - 1, mColorScheme))];
        float[] color = palette[mRandom.nextInt(palette.length)];
        dot.color[0] = color[0];
        dot.color[1] = color[1];
        dot.color[2] = color[2];
    }

    /** 把当前所有可见点展开成三角形顶点（GL 约定 NDC，y 向上）。返回 float 数量。 */
    synchronized int buildVertices() {
        int cursor = 0;
        for (int i = 0; i < mActiveCount; i++) {
            Dot dot = mDots[i];
            if (dot.alpha <= 0.001f) {
                continue;
            }
            float half = dot.size * mScale * 0.5f;
            float rad = (float) Math.toRadians(dot.rotation);
            float cos = (float) Math.cos(rad);
            float sin = (float) Math.sin(rad);
            float invAspect = mAspect > 0f ? 1f / mAspect : 1f;

            float blx = dot.x + rotatedX(-half, -half, cos, sin);
            float bly = dot.y + rotatedY(-half, -half, cos, sin);
            float brx = dot.x + rotatedX(half, -half, cos, sin);
            float bry = dot.y + rotatedY(half, -half, cos, sin);
            float tlx = dot.x + rotatedX(-half, half, cos, sin);
            float tly = dot.y + rotatedY(-half, half, cos, sin);
            float trx = dot.x + rotatedX(half, half, cos, sin);
            float tryy = dot.y + rotatedY(half, half, cos, sin);

            cursor = putVertex(cursor, blx * invAspect, bly, 0f, 1f, dot);
            cursor = putVertex(cursor, brx * invAspect, bry, 1f, 1f, dot);
            cursor = putVertex(cursor, tlx * invAspect, tly, 0f, 0f, dot);
            cursor = putVertex(cursor, brx * invAspect, bry, 1f, 1f, dot);
            cursor = putVertex(cursor, trx * invAspect, tryy, 1f, 0f, dot);
            cursor = putVertex(cursor, tlx * invAspect, tly, 0f, 0f, dot);
        }
        mVertexFloats = cursor;
        return cursor;
    }

    float[] vertexData() {
        return mVertexData;
    }

    synchronized int vertexFloatCount() {
        return mVertexFloats;
    }

    private static float rotatedX(float x, float y, float cos, float sin) {
        return x * cos - y * sin;
    }

    private static float rotatedY(float x, float y, float cos, float sin) {
        return x * sin + y * cos;
    }

    private int putVertex(int cursor, float x, float y, float u, float v, Dot dot) {
        int base = cursor;
        mVertexData[base] = x;
        mVertexData[base + 1] = y;
        mVertexData[base + 2] = u;
        mVertexData[base + 3] = v;
        mVertexData[base + 4] = dot.color[0];
        mVertexData[base + 5] = dot.color[1];
        mVertexData[base + 6] = dot.color[2];
        mVertexData[base + 7] = 1f;
        mVertexData[base + 8] = dot.alpha;
        mVertexData[base + 9] = dot.type;
        return base + FLOATS_PER_VERTEX;
    }
}
