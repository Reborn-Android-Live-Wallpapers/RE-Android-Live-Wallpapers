package com.reandroid.wallpaper.grass;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Calendar;

public class GrassPreviewClockTest {

    @Test
    public void simulatedMidnightAdvancesTheDate() {
        GrassDayNightSystem sky = new GrassDayNightSystem();
        Calendar calendar = Calendar.getInstance();
        calendar.clear();
        calendar.set(2026, Calendar.DECEMBER, 28);
        long midnight = calendar.getTimeInMillis();
        long cycleStart = midnight - Math.floorMod(midnight, 30_000L);
        long wallTime = cycleStart + 29_984L;
        long nextMidnight = midnight + 86_400_000L;

        assertEquals(nextMidnight - 46_080L, sky.previewClockMs(wallTime, 5_000L));
        assertEquals(nextMidnight + 46_080L, sky.previewClockMs(wallTime + 32L, 5_032L));
        assertEquals(nextMidnight + 86_400_000L + 46_080L,
                sky.previewClockMs(wallTime + 30_032L, 35_032L));
    }
}
