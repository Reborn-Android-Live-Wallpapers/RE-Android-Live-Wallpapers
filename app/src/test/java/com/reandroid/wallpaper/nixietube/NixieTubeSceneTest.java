package com.reandroid.wallpaper.nixietube;

import static org.junit.Assert.assertArrayEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.SharedPreferences;

import org.junit.Test;

import java.util.Calendar;

public class NixieTubeSceneTest {
    @Test
    public void defaultsToTwentyFourHours() {
        NixieTubeScene scene = new NixieTubeScene();
        scene.update(localTime(0));
        assertDisplay(scene, 0, 0);
        scene.update(localTime(23));
        assertDisplay(scene, 2, 3);
    }

    @Test
    public void twelveHourClockShowsTwelveAtMidnightAndNoon() {
        NixieTubeScene scene = new NixieTubeScene();
        setTimeFormat(scene, "12");
        scene.update(localTime(0));
        assertDisplay(scene, 1, 2);
        scene.update(localTime(12));
        assertDisplay(scene, 1, 2);
    }

    @Test
    public void clockUpdatesWithoutWaitingForTheNextSecond() {
        NixieTubeScene scene = new NixieTubeScene();
        long afternoon = localTime(13);
        scene.update(afternoon);
        assertDisplay(scene, 1, 3);

        setTimeFormat(scene, "12");
        scene.update(afternoon);
        assertDisplay(scene, 0, 1);

        setTimeFormat(scene, "24");
        scene.update(afternoon);
        assertDisplay(scene, 1, 3);
    }

    private static void assertDisplay(NixieTubeScene scene, int hourTens, int hourOnes) {
        int colon = NixieTubeGL.FRAME_COLON;
        assertArrayEquals(
                new int[] {hourTens, hourOnes, colon, 3, 4, colon, 5, 6}, scene.getDisplayValues());
    }

    private static void setTimeFormat(NixieTubeScene scene, String timeFormat) {
        SharedPreferences prefs = mock(SharedPreferences.class);
        when(prefs.getString("nixie_time_format", "24")).thenReturn(timeFormat);
        when(prefs.getBoolean("nixie_audio_enabled", true)).thenReturn(false);
        scene.setPluginPrefs(prefs);
    }

    private static long localTime(int hour) {
        Calendar calendar = Calendar.getInstance();
        calendar.clear();
        calendar.set(2025, Calendar.FEBRUARY, 10, hour, 34, 56);
        return calendar.getTimeInMillis();
    }
}
