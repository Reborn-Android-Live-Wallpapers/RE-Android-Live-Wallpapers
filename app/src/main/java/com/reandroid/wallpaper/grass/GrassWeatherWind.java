package com.reandroid.wallpaper.grass;

import static com.reandroid.wallpaper.grass.GrassConstants.WEATHER_WIND_ACCEL;
import static com.reandroid.wallpaper.grass.GrassConstants.WEATHER_WIND_DIRECTION_MAX_SEC;
import static com.reandroid.wallpaper.grass.GrassConstants.WEATHER_WIND_DIRECTION_MIN_SEC;
import static com.reandroid.wallpaper.grass.GrassConstants.WEATHER_WIND_JITTER_MAX;
import static com.reandroid.wallpaper.grass.GrassConstants.WEATHER_WIND_JITTER_MIN;
import static com.reandroid.wallpaper.grass.GrassConstants.WEATHER_WIND_MAX_FRONTS;
import static com.reandroid.wallpaper.grass.GrassConstants.WEATHER_WIND_RADIUS_FRACTION;

import com.reandroid.weather.WeatherCondition;

import java.util.Random;

/**
 * 天气驱动的自动风刷：按当前天气定时从屏幕一侧扫过一阵风锋。
 *
 * 风锋是一条竖着的推草带：x 随时间横向移动，带内每片叶按与中心的距离平滑衰减获得
 * 同向角加速度；草叶的弹簧与回弹仍由 {@link GrassTouchInteraction} 统一积分。
 * 这样天气只负责“什么时候、从哪边、多强的风刮过来”，不另起一套逐叶状态。
 *
 * 方向像传统蒲公英那样每隔几分钟才换一次，同一方向连续吹多阵风；间隔、强度和
 * 持续时间按天气档位随机取值。晴天不生成，天气切到晴天会立刻清掉还没扫完的风锋。
 * 纯 Java，无 GL / Android 依赖。
 */
final class GrassWeatherWind {

    /** 一个天气档位的风锋参数。 */
    private static final class Profile {
        final float initialDelayMin;
        final float initialDelayMax;
        final float intervalMin;
        final float intervalMax;
        final float durationMin;
        final float durationMax;
        final float strength;
        /** 短促连发的概率（间隔压到基础值的 30%~65%）。 */
        final float burstChance;
        /** 较长停歇的概率（间隔拉长到基础值的 1.6~2.6 倍）。 */
        final float lullChance;

        Profile(
                float initialDelayMin,
                float initialDelayMax,
                float intervalMin,
                float intervalMax,
                float durationMin,
                float durationMax,
                float strength,
                float burstChance,
                float lullChance) {
            this.initialDelayMin = initialDelayMin;
            this.initialDelayMax = initialDelayMax;
            this.intervalMin = intervalMin;
            this.intervalMax = intervalMax;
            this.durationMin = durationMin;
            this.durationMax = durationMax;
            this.strength = strength;
            this.burstChance = burstChance;
            this.lullChance = lullChance;
        }
    }

    private static final float BURST_SCALE_MIN = 0.30f;
    private static final float BURST_SCALE_MAX = 0.65f;
    private static final float LULL_SCALE_MIN = 1.60f;
    private static final float LULL_SCALE_MAX = 2.60f;

    private static final Profile CLOUDY =
            new Profile(0.3f, 0.8f, 3.5f, 9.0f, 1.6f, 2.2f, 0.55f, 0.15f, 0.35f);
    private static final Profile DREARY =
            new Profile(0.3f, 0.8f, 2.5f, 7.0f, 1.4f, 2.0f, 0.80f, 0.20f, 0.30f);
    private static final Profile FOG =
            new Profile(0.5f, 1.2f, 4.0f, 10.0f, 2.0f, 2.6f, 0.40f, 0.10f, 0.40f);
    private static final Profile RAIN =
            new Profile(0.25f, 0.7f, 1.6f, 5.0f, 1.1f, 1.6f, 1.20f, 0.30f, 0.25f);
    private static final Profile THUNDER =
            new Profile(0.2f, 0.6f, 0.9f, 3.2f, 0.85f, 1.25f, 1.70f, 0.40f, 0.20f);
    private static final Profile SNOW =
            new Profile(0.5f, 1.2f, 3.5f, 9.0f, 1.9f, 2.5f, 0.45f, 0.12f, 0.35f);
    private static final Profile ICE =
            new Profile(0.5f, 1.2f, 4.0f, 10.0f, 1.9f, 2.5f, 0.40f, 0.10f, 0.40f);
    private static final Profile SLEET =
            new Profile(0.3f, 0.8f, 2.0f, 6.0f, 1.3f, 1.8f, 0.90f, 0.25f, 0.25f);

    private static final class Front {
        float x;
        float dir;
        float radius;
        float speed;
        float endX;
        float accel;
    }

    private final Random mRandom;
    private final Front[] mFronts = new Front[WEATHER_WIND_MAX_FRONTS];
    private int mFrontCount;

    private WeatherCondition mCondition = WeatherCondition.D1_CLEAR;
    private boolean mHasCondition;
    private float mTimeUntilNextSpawn = -1.0f;
    /** 当前盛行风向：+1 从左向右，-1 从右向左。按分钟级计时切换。 */
    private float mDirection = 1.0f;
    /** 距离下次换向还有多少秒；小于 0 表示尚未排期。 */
    private float mTimeUntilDirectionChange = -1.0f;

    // 测试观测用：累计生成数量与最近一次方向。
    private int mTotalSpawned;
    private int mLastSpawnDirection;

    GrassWeatherWind() {
        this(new Random());
    }

    GrassWeatherWind(Random random) {
        mRandom = random;
        for (int i = 0; i < mFronts.length; i++) {
            mFronts[i] = new Front();
        }
    }

    /** 清掉当前所有风锋与调度状态，模式/尺寸切换或重新开始时用。 */
    void reset() {
        mFrontCount = 0;
        mHasCondition = false;
        mCondition = WeatherCondition.D1_CLEAR;
        mTimeUntilNextSpawn = -1.0f;
        mDirection = 1.0f;
        mTimeUntilDirectionChange = -1.0f;
        mTotalSpawned = 0;
        mLastSpawnDirection = 0;
    }

    /**
     * 每帧推进调度与风锋位置。
     *
     * @param dt        秒
     * @param condition 当前天气；null 按晴天处理
     * @param width     画布宽度（像素）
     * @param height    画布高度（像素）
     */
    void update(float dt, WeatherCondition condition, float width, float height) {
        if (dt <= 0.0f || width <= 0.0f || height <= 0.0f) {
            return;
        }
        WeatherCondition next = condition != null ? condition : WeatherCondition.D1_CLEAR;
        if (!mHasCondition || next != mCondition) {
            mCondition = next;
            mHasCondition = true;
            Profile profile = profileFor(next);
            if (profile == null) {
                // 晴天：停止调度，并让还没扫完的风锋立即消失，草叶由弹簧自己回弹。
                mFrontCount = 0;
                mTimeUntilNextSpawn = -1.0f;
            } else {
                mTimeUntilNextSpawn = randomRange(profile.initialDelayMin, profile.initialDelayMax);
            }
        }

        updateFronts(dt);

        Profile profile = profileFor(mCondition);
        if (profile == null) {
            return;
        }
        // 风向只按分钟级计时切换；晴天（上面已 return）期间暂停计时。
        if (mTimeUntilDirectionChange < 0.0f) {
            mTimeUntilDirectionChange = randomDirectionInterval();
        } else {
            mTimeUntilDirectionChange -= dt;
            if (mTimeUntilDirectionChange <= 0.0f) {
                mDirection = -mDirection;
                mTimeUntilDirectionChange = randomDirectionInterval();
            }
        }
        mTimeUntilNextSpawn -= dt;
        while (mTimeUntilNextSpawn <= 0.0f) {
            if (mFrontCount < WEATHER_WIND_MAX_FRONTS) {
                spawnFront(profile, width, height);
            }
            mTimeUntilNextSpawn += nextSpawnInterval(profile);
        }
    }

    /**
     * 下一阵风的间隔：基础范围拉宽，再随机插入短促连发或较长停歇，避免固定节拍。
     */
    private float nextSpawnInterval(Profile profile) {
        float base = randomRange(profile.intervalMin, profile.intervalMax);
        float roll = mRandom.nextFloat();
        if (roll < profile.burstChance) {
            return base * randomRange(BURST_SCALE_MIN, BURST_SCALE_MAX);
        }
        if (roll > 1.0f - profile.lullChance) {
            return base * randomRange(LULL_SCALE_MIN, LULL_SCALE_MAX);
        }
        return base;
    }

    private void spawnFront(Profile profile, float width, float height) {
        Front front = mFronts[mFrontCount++];
        float shortSide = Math.min(width, height);
        float radius = shortSide * WEATHER_WIND_RADIUS_FRACTION;
        float duration = randomRange(profile.durationMin, profile.durationMax);
        float dir = mDirection;

        front.dir = dir;
        front.radius = radius;
        front.speed = (width + 2.0f * radius) / duration;
        front.x = dir > 0.0f ? -radius : width + radius;
        front.endX = dir > 0.0f ? width + radius : -radius;
        front.accel = WEATHER_WIND_ACCEL
                * profile.strength
                * randomRange(WEATHER_WIND_JITTER_MIN, WEATHER_WIND_JITTER_MAX);

        mTotalSpawned++;
        mLastSpawnDirection = dir > 0.0f ? 1 : -1;
    }

    private void updateFronts(float dt) {
        for (int i = mFrontCount - 1; i >= 0; i--) {
            Front front = mFronts[i];
            front.x += front.dir * front.speed * dt;
            boolean finished = front.dir > 0.0f ? front.x > front.endX : front.x < front.endX;
            if (finished) {
                mFrontCount--;
                mFronts[i] = mFronts[mFrontCount];
                mFronts[mFrontCount] = front;
            }
        }
    }

    /**
     * 给定叶片横向屏幕位置处受到的风锋角加速度（rad/s²，正的向右）。
     *
     * 风锋是一整列，不按叶片高度区分；多个风锋同时在场时线性叠加。
     */
    float accelAt(float bladeX) {
        float accel = 0.0f;
        for (int i = 0; i < mFrontCount; i++) {
            Front front = mFronts[i];
            float dx = Math.abs(bladeX - front.x);
            if (dx >= front.radius) {
                continue;
            }
            float q = 1.0f - dx / front.radius;
            float weight = q * q * (3.0f - 2.0f * q);
            accel += front.dir * front.accel * weight;
        }
        return accel;
    }

    boolean hasFronts() {
        return mFrontCount > 0;
    }

    int frontCount() {
        return mFrontCount;
    }

    int totalSpawned() {
        return mTotalSpawned;
    }

    int lastSpawnDirection() {
        return mLastSpawnDirection;
    }

    private float randomRange(float min, float max) {
        return min + mRandom.nextFloat() * (max - min);
    }

    private float randomDirectionInterval() {
        return randomRange(WEATHER_WIND_DIRECTION_MIN_SEC, WEATHER_WIND_DIRECTION_MAX_SEC);
    }

    private static Profile profileFor(WeatherCondition condition) {
        switch (condition) {
            case D2_CLOUDY:
                return CLOUDY;
            case D3_DREARY:
                return DREARY;
            case D4_FOG:
                return FOG;
            case D5_RAIN_SHOWERS:
                return RAIN;
            case D6_THUNDERSTORMS:
                return THUNDER;
            case D7_FLURRIES_SNOW:
                return SNOW;
            case D8_ICE_COLD:
                return ICE;
            case D9_SLEET:
                return SLEET;
            case D1_CLEAR:
            default:
                return null;
        }
    }
}
