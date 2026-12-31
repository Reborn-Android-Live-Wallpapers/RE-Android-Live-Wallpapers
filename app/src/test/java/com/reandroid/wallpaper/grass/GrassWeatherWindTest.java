package com.reandroid.wallpaper.grass;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.reandroid.weather.WeatherCondition;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class GrassWeatherWindTest {

    private static final float WIDTH = 1080.0f;
    private static final float HEIGHT = 2400.0f;
    private static final float DT = 1.0f / 60.0f;

    private static Blade bladeAt(float sampleX, float sampleY) {
        Blade blade = new Blade();
        blade.size = 8;
        blade.xPos = sampleX - WIDTH * 0.5f;
        blade.yPos = HEIGHT;
        blade.lengthX = 12.0f;
        blade.lengthY = 14.0f;
        blade.hardness = 0.5f;
        blade.touchSampleX = sampleX;
        blade.touchSampleY = sampleY;
        blade.touchSampleValid = true;
        return blade;
    }

    @Test
    public void clearWeatherNeverSpawnsFronts() {
        GrassWeatherWind wind = new GrassWeatherWind(new Random(1L));
        for (int i = 0; i < 60 * 30; i++) {
            wind.update(DT, WeatherCondition.D1_CLEAR, WIDTH, HEIGHT);
        }
        assertEquals(0, wind.totalSpawned());
        assertEquals(0, wind.frontCount());
        assertEquals(0.0f, wind.accelAt(WIDTH * 0.5f), 0.0f);
    }

    @Test
    public void windDirectionHoldsForMinutesLikeLegacyDandelions() {
        GrassWeatherWind wind = new GrassWeatherWind(new Random(2L));
        List<Integer> directions = new ArrayList<>();
        int seen = 0;
        // 8 分钟阵雨，每 0.1 秒推进一步。
        for (int i = 0; i < 60 * 80; i++) {
            wind.update(0.1f, WeatherCondition.D5_RAIN_SHOWERS, WIDTH, HEIGHT);
            if (wind.totalSpawned() != seen) {
                seen = wind.totalSpawned();
                directions.add(wind.lastSpawnDirection());
            }
        }
        assertTrue("8 分钟阵雨应生成很多阵风", directions.size() >= 30);
        int flips = 0;
        for (int i = 1; i < directions.size(); i++) {
            if (!directions.get(i).equals(directions.get(i - 1))) {
                flips++;
            }
        }
        assertTrue("几分钟内应至少换过一次方向", flips >= 1);
        assertTrue("风向不应每阵交替，换向次数应很少：" + flips, flips <= 6);
        assertTrue("大多数阵风应保持同一方向", directions.size() - flips > flips * 4);
        assertEquals("第一阵应从左向右", 1, (int) directions.get(0));
    }

    @Test
    public void clearWeatherClearsActiveFronts() {
        GrassWeatherWind wind = new GrassWeatherWind(new Random(3L));
        for (int i = 0; i < 60 * 5 && wind.frontCount() == 0; i++) {
            wind.update(DT, WeatherCondition.D5_RAIN_SHOWERS, WIDTH, HEIGHT);
        }
        assertTrue("应该已有风锋在场上", wind.frontCount() > 0);
        int existing = wind.totalSpawned();

        wind.update(DT, WeatherCondition.D1_CLEAR, WIDTH, HEIGHT);
        assertEquals(0, wind.frontCount());
        assertEquals(existing, wind.totalSpawned());
        assertEquals(0.0f, wind.accelAt(WIDTH * 0.5f), 0.0f);
    }

    @Test
    public void thunderSpawnsMoreAndStrongerThanCloudy() {
        GrassWeatherWind cloudy = new GrassWeatherWind(new Random(4L));
        float cloudyPeak = 0.0f;
        for (int i = 0; i < 60 * 30; i++) {
            cloudy.update(DT, WeatherCondition.D2_CLOUDY, WIDTH, HEIGHT);
            cloudyPeak = Math.max(cloudyPeak, Math.abs(cloudy.accelAt(WIDTH * 0.5f)));
        }

        GrassWeatherWind thunder = new GrassWeatherWind(new Random(5L));
        float thunderPeak = 0.0f;
        for (int i = 0; i < 60 * 30; i++) {
            thunder.update(DT, WeatherCondition.D6_THUNDERSTORMS, WIDTH, HEIGHT);
            thunderPeak = Math.max(thunderPeak, Math.abs(thunder.accelAt(WIDTH * 0.5f)));
        }

        assertTrue("雷暴生成数量应高于多云", thunder.totalSpawned() > cloudy.totalSpawned());
        assertTrue("雷暴风力应明显强于多云", thunderPeak > cloudyPeak * 1.5f);
    }

    @Test
    public void gustsAreIrregularlySpaced() {
        GrassWeatherWind wind = new GrassWeatherWind(new Random(6L));
        List<Float> spawnTimes = new ArrayList<>();
        int seen = 0;
        float time = 0.0f;
        float step = 0.05f;
        // 20 分钟阵雨，记录每阵风的生成时刻。
        for (int i = 0; i < (int) (60 * 20 / step); i++) {
            wind.update(step, WeatherCondition.D5_RAIN_SHOWERS, WIDTH, HEIGHT);
            time += step;
            if (wind.totalSpawned() != seen) {
                seen = wind.totalSpawned();
                spawnTimes.add(time);
            }
        }
        assertTrue("应生成足够多阵风用于判断间隔", spawnTimes.size() >= 30);
        float minGap = Float.MAX_VALUE;
        float maxGap = 0.0f;
        for (int i = 1; i < spawnTimes.size(); i++) {
            float gap = spawnTimes.get(i) - spawnTimes.get(i - 1);
            if (gap < minGap) minGap = gap;
            if (gap > maxGap) maxGap = gap;
        }
        assertTrue("间隔应有明显长短变化：" + minGap + " ~ " + maxGap, maxGap > minGap * 3.0f);
        assertTrue("应出现短促连发", minGap < 1.5f);
        assertTrue("应出现较长停歇", maxGap > 5.5f);
    }

    @Test
    public void frontsExpireInsteadOfAccumulating() {
        GrassWeatherWind wind = new GrassWeatherWind(new Random(8L));
        int previous = 0;
        boolean sawExpire = false;
        for (int i = 0; i < 60 * 30; i++) {
            wind.update(DT, WeatherCondition.D5_RAIN_SHOWERS, WIDTH, HEIGHT);
            int current = wind.frontCount();
            if (current < previous) {
                sawExpire = true;
            }
            assertTrue(current <= GrassConstants.WEATHER_WIND_MAX_FRONTS);
            previous = current;
        }
        assertTrue("风锋应及时过期而不是一直占着位置", sawExpire);
    }

    @Test
    public void weatherDrivesSpringEvenWhenTouchModeIsOff() {
        GrassTouchInteraction touch = new GrassTouchInteraction();
        GrassWeatherWind wind = new GrassWeatherWind(new Random(7L));
        Blade blade = bladeAt(WIDTH * 0.5f, HEIGHT * 0.85f);
        Blade[] blades = {blade};

        float peak = 0.0f;
        for (int i = 0; i < 60 * 12; i++) {
            wind.update(DT, WeatherCondition.D5_RAIN_SHOWERS, WIDTH, HEIGHT);
            touch.update(DT, blades, 0.0f, WIDTH, HEIGHT, wind);
            peak = Math.max(peak, Math.abs(blade.touchOffset));
        }
        assertTrue("触摸模式关闭时天气风锋也应推弯草叶", peak > 0.005f);

        wind.update(DT, WeatherCondition.D1_CLEAR, WIDTH, HEIGHT);
        for (int i = 0; i < 60 * 6; i++) {
            wind.update(DT, WeatherCondition.D1_CLEAR, WIDTH, HEIGHT);
            touch.update(DT, blades, 0.0f, WIDTH, HEIGHT, wind);
        }
        assertEquals("天气转晴后弹簧应回到原位", 0.0f, blade.touchOffset, 1.0e-4f);
    }
}
