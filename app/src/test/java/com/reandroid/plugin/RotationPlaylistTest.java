package com.reandroid.plugin;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

public class RotationPlaylistTest {

    @Test
    public void parseIntervalFallsBackToDefault() {
        assertEquals(60, RotationPlaylist.parseIntervalMinutes("60"));
        assertEquals(1, RotationPlaylist.parseIntervalMinutes("1"));
        assertEquals(5, RotationPlaylist.parseIntervalMinutes("5"));
        assertEquals(15, RotationPlaylist.parseIntervalMinutes("15"));
        assertEquals(30, RotationPlaylist.parseIntervalMinutes("30"));
        assertEquals(60, RotationPlaylist.parseIntervalMinutes(null));
        assertEquals(60, RotationPlaylist.parseIntervalMinutes(""));
        assertEquals(60, RotationPlaylist.parseIntervalMinutes("0"));
        assertEquals(60, RotationPlaylist.parseIntervalMinutes("-5"));
        assertEquals(60, RotationPlaylist.parseIntervalMinutes("abc"));
    }

    @Test
    public void nextInListCyclesAndFallsBackToFirst() {
        List<String> ids = Arrays.asList("flow", "spark", "forest");
        assertEquals("spark", RotationPlaylist.nextInList(ids, "flow"));
        assertEquals("forest", RotationPlaylist.nextInList(ids, "spark"));
        assertEquals("flow", RotationPlaylist.nextInList(ids, "forest"));
        assertEquals("flow", RotationPlaylist.nextInList(ids, "missing"));
    }
}
