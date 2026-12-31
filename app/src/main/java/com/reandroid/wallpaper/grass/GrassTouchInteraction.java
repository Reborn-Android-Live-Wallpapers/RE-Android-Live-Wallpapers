package com.reandroid.wallpaper.grass;

import static com.reandroid.wallpaper.grass.GrassConstants.TOUCH_BEND_LIMIT;
import static com.reandroid.wallpaper.grass.GrassConstants.TOUCH_BRUSH_ACCEL;
import static com.reandroid.wallpaper.grass.GrassConstants.TOUCH_MAX_SPEED_FRACTION;
import static com.reandroid.wallpaper.grass.GrassConstants.TOUCH_MODE_BRUSH;
import static com.reandroid.wallpaper.grass.GrassConstants.TOUCH_MODE_OFF;
import static com.reandroid.wallpaper.grass.GrassConstants.TOUCH_MODE_PART;
import static com.reandroid.wallpaper.grass.GrassConstants.TOUCH_PUSH_ACCEL;
import static com.reandroid.wallpaper.grass.GrassConstants.TOUCH_RADIUS_FRACTION;
import static com.reandroid.wallpaper.grass.GrassConstants.TOUCH_SLOP_FRACTION;
import static com.reandroid.wallpaper.grass.GrassConstants.TOUCH_SPRING_DAMPING_RATIO;
import static com.reandroid.wallpaper.grass.GrassConstants.TOUCH_SPRING_OMEGA;
import static com.reandroid.wallpaper.grass.GrassConstants.TOUCH_SWIPE_ACCEL;
import static com.reandroid.wallpaper.grass.GrassConstants.TOUCH_VELOCITY_DECAY_TAU_SEC;
import static com.reandroid.wallpaper.grass.GrassConstants.TOUCH_VELOCITY_REF_FRACTION;
import static com.reandroid.wallpaper.grass.GrassConstants.TOUCH_VELOCITY_SMOOTH_TAU_SEC;
import static com.reandroid.wallpaper.grass.GrassConstants.TOUCH_WAKE_ACCEL;
import static com.reandroid.wallpaper.grass.GrassConstants.TOUCH_WAKE_LIFE_SEC;
import static com.reandroid.wallpaper.grass.GrassConstants.TOUCH_WAKE_MAX;
import static com.reandroid.wallpaper.grass.GrassConstants.TOUCH_WAKE_MIN_SPEED_FRACTION;
import static com.reandroid.wallpaper.grass.GrassConstants.TOUCH_WAKE_RADIUS_FRACTION;
import static com.reandroid.wallpaper.grass.GrassConstants.TOUCH_WAKE_SPACING_FRACTION;
import static com.reandroid.wallpaper.grass.GrassConstants.TOUCH_WAKE_VELOCITY_RATIO;
import static com.reandroid.wallpaper.grass.GrassConstants.TOUCH_WAKE_VERTICAL_RATIO;

/**
 * 草地的滑动交互：逐叶弹簧 + 两种输入模式。
 *
 * 点击（没有超过滑动阈值）不进入这里，仍由 {@link GrassScene#addTap} 放粒子；
 * 只有按住滑动才给每片叶的 touchOffset 施加角加速度，再由独立弹簧阻尼回中。
 * 模式来自列表 pref_grass_touch_mode：
 *
 * off：不运行任何触摸物理，叶片的 touchOffset 恒为 0。
 * part：拨开草，指针附近按距离衰减向外推开。
 * brush：风刷，按滑动方向推草，并在路径上留下移动的短命风区。
 *
 * 纯 Java，无 GL / Android 依赖，可 JVM 测试。
 */
final class GrassTouchInteraction {

    private static final int MODE_OFF = 0;
    private static final int MODE_PART = 1;
    private static final int MODE_BRUSH = 2;

    /** 单个风区。半径与寿命都在生成时按屏幕短边定好，之后只随时间衰减。 */
    private static final class Wake {
        float x, y, vx, vy;
        float radius, age, life;
        /** 沿 x 的推草方向：+1 向右，-1 向左。 */
        float dir;
    }

    private final Wake[] mWakes = new Wake[TOUCH_WAKE_MAX];
    private int mWakeCount;

    private int mMode = MODE_OFF;

    private boolean mPointerDown;
    private boolean mDragging;
    private boolean mMovedThisFrame;

    private float mDownX, mDownY;
    private float mPointerX, mPointerY;
    private float mPointerVx, mPointerVy;
    private long mLastEventTimeMs;

    /** 风刷方向。横向位移不足以判断时沿用上一次的方向，默认向右。 */
    private float mLastDragDir = 1.0f;
    private float mWakeTravel;

    GrassTouchInteraction() {
        for (int i = 0; i < mWakes.length; i++) {
            mWakes[i] = new Wake();
        }
    }

    /** 数值化的模式，测试用。 */
    int mode() {
        return mMode;
    }

    int wakeCount() {
        return mWakeCount;
    }

    boolean isDragging() {
        return mDragging;
    }

    /**
     * 切换模式。返回是否真的发生了变化；变化时清空指针/风区并把所有叶片的偏移归零。
     */
    boolean setMode(String value, Blade[] blades) {
        int next;
        if (TOUCH_MODE_PART.equals(value)) {
            next = MODE_PART;
        } else if (TOUCH_MODE_BRUSH.equals(value)) {
            next = MODE_BRUSH;
        } else {
            next = MODE_OFF;
        }
        if (next == mMode) {
            return false;
        }
        mMode = next;
        reset(blades);
        return true;
    }

    /** 清空触摸状态并把所有叶片偏移/速度归零；保留当前模式。 */
    void reset(Blade[] blades) {
        if (blades != null) {
            for (Blade blade : blades) {
                blade.touchOffset = 0.0f;
                blade.touchVel = 0.0f;
            }
        }
        mPointerDown = false;
        mDragging = false;
        mMovedThisFrame = false;
        mPointerVx = 0.0f;
        mPointerVy = 0.0f;
        mWakeCount = 0;
        mWakeTravel = 0.0f;
    }

    void onDown(float x, float y, long timeMs) {
        if (mMode == MODE_OFF) {
            return;
        }
        mPointerDown = true;
        mDragging = false;
        mMovedThisFrame = false;
        mDownX = x;
        mDownY = y;
        mPointerX = x;
        mPointerY = y;
        mPointerVx = 0.0f;
        mPointerVy = 0.0f;
        mLastEventTimeMs = timeMs;
        mWakeTravel = 0.0f;
        mLastDragDir = 1.0f;
    }

    void onMove(float x, float y, long timeMs, float width, float height) {
        if (mMode == MODE_OFF || !mPointerDown) {
            return;
        }
        float shortSide = Math.min(width, height);
        if (shortSide <= 0.0f) {
            return;
        }

        float dxEvent = x - mPointerX;
        float dyEvent = y - mPointerY;

        long deltaMs = timeMs - mLastEventTimeMs;
        float dtSec = deltaMs <= 0L ? 1.0f / 60.0f : Math.min(0.10f, deltaMs / 1000.0f);
        float maxSpeed = shortSide * TOUCH_MAX_SPEED_FRACTION;
        float instantVx = clamp(dxEvent / dtSec, -maxSpeed, maxSpeed);
        float instantVy = clamp(dyEvent / dtSec, -maxSpeed, maxSpeed);
        float alpha = 1.0f - (float) Math.exp(-dtSec / TOUCH_VELOCITY_SMOOTH_TAU_SEC);
        mPointerVx += (instantVx - mPointerVx) * alpha;
        mPointerVy += (instantVy - mPointerVy) * alpha;

        mPointerX = x;
        mPointerY = y;
        mLastEventTimeMs = timeMs;
        mMovedThisFrame = true;

        if (Math.abs(dxEvent) > 0.5f) {
            mLastDragDir = dxEvent > 0.0f ? 1.0f : -1.0f;
        }

        if (!mDragging) {
            float slop = shortSide * TOUCH_SLOP_FRACTION;
            float dx = x - mDownX;
            float dy = y - mDownY;
            if (dx * dx + dy * dy <= slop * slop) {
                return;
            }
            mDragging = true;
            mWakeTravel = 0.0f;
        }

        if (mMode == MODE_BRUSH) {
            float speed = (float) Math.hypot(mPointerVx, mPointerVy);
            if (speed >= shortSide * TOUCH_WAKE_MIN_SPEED_FRACTION) {
                mWakeTravel += (float) Math.hypot(dxEvent, dyEvent);
                float spacing = shortSide * TOUCH_WAKE_SPACING_FRACTION;
                while (mWakeTravel >= spacing) {
                    mWakeTravel -= spacing;
                    spawnWake(x, y, shortSide);
                }
            }
        }
    }

    private void spawnWake(float x, float y, float shortSide) {
        Wake wake;
        if (mWakeCount < TOUCH_WAKE_MAX) {
            wake = mWakes[mWakeCount++];
        } else {
            int oldest = 0;
            for (int i = 1; i < mWakeCount; i++) {
                if (mWakes[i].age > mWakes[oldest].age) {
                    oldest = i;
                }
            }
            wake = mWakes[oldest];
        }
        float maxWakeSpeed = shortSide * TOUCH_MAX_SPEED_FRACTION * TOUCH_WAKE_VELOCITY_RATIO;
        wake.x = x;
        wake.y = y;
        wake.vx = clamp(mPointerVx * TOUCH_WAKE_VELOCITY_RATIO, -maxWakeSpeed, maxWakeSpeed);
        wake.vy = clamp(mPointerVy * TOUCH_WAKE_VERTICAL_RATIO, -maxWakeSpeed, maxWakeSpeed);
        wake.radius = shortSide * TOUCH_WAKE_RADIUS_FRACTION;
        wake.age = 0.0f;
        wake.life = TOUCH_WAKE_LIFE_SEC;
        wake.dir = mLastDragDir;
    }

    void onUp() {
        mPointerDown = false;
        mDragging = false;
        mMovedThisFrame = false;
        mPointerVx = 0.0f;
        mPointerVy = 0.0f;
        mWakeTravel = 0.0f;
    }

    /** 只处理手指触摸，推进一帧（等价于天气源为 null）。 */
    void update(float dt, Blade[] blades, float xDraw, float width, float height) {
        update(dt, blades, xDraw, width, height, null);
    }

    /**
     * 推进一帧：更新风区、衰减指针速度、对每片叶积分弹簧。
     *
     * 天气风锋与手指触摸共用同一个逐叶弹簧：即使触摸模式是 off，只要天气开启了
     * 自动风刷，这里仍会推进风锋带来的偏移和回弹。
     *
     * @param dt    秒，已在调用方限制过范围
     * @param blades 草叶数组
     * @param xDraw 当前页面偏移，只在叶片尚无几何采样点时用来估一个屏幕位置
     * @param weatherWind 天气自动风刷；没有或未激活时传 null
     */
    void update(float dt, Blade[] blades, float xDraw, float width, float height,
                GrassWeatherWind weatherWind) {
        if (blades == null || blades.length == 0 || dt <= 0.0f) {
            mMovedThisFrame = false;
            return;
        }

        boolean touchActive = mMode != MODE_OFF;
        boolean weatherActive = weatherWind != null && weatherWind.hasFronts();
        if (!touchActive && !weatherActive) {
            boolean residual = false;
            for (Blade blade : blades) {
                if (blade.touchOffset != 0.0f || blade.touchVel != 0.0f) {
                    residual = true;
                    break;
                }
            }
            if (!residual) {
                mMovedThisFrame = false;
                return;
            }
        }

        if (touchActive) {
            updateWakes(dt);
            if (!mMovedThisFrame) {
                float decay = (float) Math.exp(-dt / TOUCH_VELOCITY_DECAY_TAU_SEC);
                mPointerVx *= decay;
                mPointerVy *= decay;
            }
            mMovedThisFrame = false;
        } else {
            // 触摸关闭时不应再有手指风区或指针残留；保险起见清掉，避免旧风区继续施力。
            mWakeCount = 0;
            mMovedThisFrame = false;
        }

        float shortSide = Math.min(width, height);
        float radius = shortSide * TOUCH_RADIUS_FRACTION;
        float radiusSq = radius * radius;
        float velocityRef = Math.max(1.0f, shortSide * TOUCH_VELOCITY_REF_FRACTION);
        float vxNorm = clamp(mPointerVx / velocityRef, -1.0f, 1.0f);
        float brushDir = Math.abs(vxNorm) > 0.05f
                ? (mPointerVx >= 0.0f ? 1.0f : -1.0f)
                : mLastDragDir;
        float brushBoost = 0.45f + 0.55f * Math.min(1.0f, Math.abs(vxNorm));

        float omega = TOUCH_SPRING_OMEGA;
        float stiffness = omega * omega;
        float damping = 2.0f * TOUCH_SPRING_DAMPING_RATIO * omega;
        float sampleFallbackSpan = 0.48f;

        for (Blade blade : blades) {
            float bx;
            float by;
            if (blade.touchSampleValid) {
                bx = blade.touchSampleX;
                by = blade.touchSampleY;
            } else {
                bx = blade.xPos + xDraw;
                by = blade.yPos - blade.size * blade.lengthY * sampleFallbackSpan;
            }

            float accel = 0.0f;

            if (touchActive && mDragging && radiusSq > 0.0f) {
                float dx = bx - mPointerX;
                float dy = by - mPointerY;
                float distSq = dx * dx + dy * dy;
                if (distSq < radiusSq) {
                    float dist = (float) Math.sqrt(distSq);
                    float q = 1.0f - dist / radius;
                    float weight = q * q * (3.0f - 2.0f * q);
                    if (mMode == MODE_PART) {
                        float dir = dx >= 0.0f ? 1.0f : -1.0f;
                        accel += dir * TOUCH_PUSH_ACCEL * weight;
                        accel += vxNorm * TOUCH_SWIPE_ACCEL * weight;
                    } else {
                        accel += brushDir * TOUCH_BRUSH_ACCEL * weight * brushBoost;
                    }
                }
            }

            if (touchActive) {
                for (int i = 0; i < mWakeCount; i++) {
                    Wake wake = mWakes[i];
                    float dx = bx - wake.x;
                    float dy = by - wake.y;
                    float distSq = dx * dx + dy * dy;
                    float wakeRadius = wake.radius;
                    if (distSq >= wakeRadius * wakeRadius) {
                        continue;
                    }
                    float dist = (float) Math.sqrt(distSq);
                    float q = 1.0f - dist / wakeRadius;
                    float weight = q * q * (3.0f - 2.0f * q);
                    float lifeFade = 1.0f - wake.age / wake.life;
                    if (lifeFade < 0.0f) {
                        lifeFade = 0.0f;
                    }
                    accel += wake.dir * TOUCH_WAKE_ACCEL * weight * lifeFade;
                }
            }

            if (weatherWind != null) {
                accel += weatherWind.accelAt(bx);
            }

            float offset = blade.touchOffset;
            float velocity = blade.touchVel;
            if (offset == 0.0f && velocity == 0.0f && accel == 0.0f) {
                continue;
            }

            float spring = -stiffness * offset - damping * velocity;
            velocity += (spring + accel) * dt;
            offset += velocity * dt;
            if (offset > TOUCH_BEND_LIMIT) {
                offset = TOUCH_BEND_LIMIT;
                if (velocity > 0.0f) {
                    velocity = 0.0f;
                }
            } else if (offset < -TOUCH_BEND_LIMIT) {
                offset = -TOUCH_BEND_LIMIT;
                if (velocity < 0.0f) {
                    velocity = 0.0f;
                }
            }
            if (Math.abs(offset) < 5.0e-5f && Math.abs(velocity) < 5.0e-4f) {
                offset = 0.0f;
                velocity = 0.0f;
            }
            blade.touchOffset = offset;
            blade.touchVel = velocity;
        }
    }

    private void updateWakes(float dt) {
        for (int i = mWakeCount - 1; i >= 0; i--) {
            Wake wake = mWakes[i];
            wake.age += dt;
            if (wake.age >= wake.life) {
                mWakeCount--;
                mWakes[i] = mWakes[mWakeCount];
                mWakes[mWakeCount] = wake;
                continue;
            }
            wake.x += wake.vx * dt;
            wake.y += wake.vy * dt;
        }
    }

    private static float clamp(float value, float min, float max) {
        return value < min ? min : (value > max ? max : value);
    }
}
