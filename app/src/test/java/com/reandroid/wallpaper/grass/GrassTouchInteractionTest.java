package com.reandroid.wallpaper.grass;

import static com.reandroid.wallpaper.grass.GrassConstants.TOUCH_BEND_LIMIT;
import static com.reandroid.wallpaper.grass.GrassConstants.TOUCH_MODE_BRUSH;
import static com.reandroid.wallpaper.grass.GrassConstants.TOUCH_MODE_OFF;
import static com.reandroid.wallpaper.grass.GrassConstants.TOUCH_MODE_PART;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Random;

public class GrassTouchInteractionTest {

    private static final float WIDTH = 1080.0f;
    private static final float HEIGHT = 2400.0f;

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
    public void offModeDoesNothingOnDrag() {
        GrassTouchInteraction touch = new GrassTouchInteraction();
        Blade[] blades = {bladeAt(620.0f, 1200.0f)};
        assertFalse(touch.setMode(TOUCH_MODE_OFF, blades));

        touch.onDown(500.0f, 1200.0f, 0L);
        touch.onMove(800.0f, 1200.0f, 50L, WIDTH, HEIGHT);
        for (int i = 0; i < 10; i++) {
            touch.update(0.016f, blades, 0.0f, WIDTH, HEIGHT);
        }

        assertFalse(touch.isDragging());
        assertEquals(0, touch.wakeCount());
        assertEquals(0.0f, blades[0].touchOffset, 0.0f);
        assertEquals(0.0f, blades[0].touchVel, 0.0f);
    }

    @Test
    public void tapBelowSlopDoesNotBendOrCreateWakes() {
        for (String mode : new String[] {TOUCH_MODE_PART, TOUCH_MODE_BRUSH}) {
            GrassTouchInteraction touch = new GrassTouchInteraction();
            Blade[] blades = {bladeAt(610.0f, 1200.0f), bladeAt(590.0f, 1200.0f)};
            touch.setMode(mode, blades);

            touch.onDown(600.0f, 1200.0f, 0L);
            touch.onMove(605.0f, 1200.0f, 30L, WIDTH, HEIGHT);
            touch.onMove(608.0f, 1202.0f, 60L, WIDTH, HEIGHT);
            for (int i = 0; i < 10; i++) {
                touch.update(0.016f, blades, 0.0f, WIDTH, HEIGHT);
            }

            assertFalse(mode + " 小位移不应进入拖动", touch.isDragging());
            assertEquals(0, touch.wakeCount());
            for (Blade blade : blades) {
                assertEquals(mode + " 小位移不应产生偏移", 0.0f, blade.touchOffset, 0.0f);
            }
        }
    }

    @Test
    public void partModePushesBladesAwayFromPointerAndSpringsBack() {
        GrassTouchInteraction touch = new GrassTouchInteraction();
        Blade rightOfPointer = bladeAt(700.0f, 1200.0f);
        Blade leftOfPointer = bladeAt(420.0f, 1200.0f);
        Blade farAway = bladeAt(900.0f, 500.0f);
        Blade[] blades = {rightOfPointer, leftOfPointer, farAway};
        touch.setMode(TOUCH_MODE_PART, blades);

        touch.onDown(500.0f, 1200.0f, 0L);
        touch.onMove(580.0f, 1200.0f, 40L, WIDTH, HEIGHT);
        for (int i = 0; i < 8; i++) {
            touch.update(0.016f, blades, 0.0f, WIDTH, HEIGHT);
        }

        assertTrue("右侧叶片应被向右推开", rightOfPointer.touchOffset > 0.0f);
        assertTrue("左侧叶片应被向左推开", leftOfPointer.touchOffset < 0.0f);
        assertEquals("影响半径外的叶片不应被推动", 0.0f, farAway.touchOffset, 0.0f);

        float pushed = rightOfPointer.touchOffset;
        touch.onUp();
        for (int i = 0; i < 300; i++) {
            touch.update(0.016f, blades, 0.0f, WIDTH, HEIGHT);
        }
        assertTrue("松手后应回弹", rightOfPointer.touchOffset < pushed);
        assertEquals("弹簧最终应回到原位", 0.0f, rightOfPointer.touchOffset, 1.0e-4f);
    }

    @Test
    public void brushModePushesBothSidesInSwipeDirectionAndLeavesWakes() {
        GrassTouchInteraction touch = new GrassTouchInteraction();
        Blade left = bladeAt(620.0f, 1200.0f);
        Blade right = bladeAt(780.0f, 1200.0f);
        Blade[] blades = {left, right};
        touch.setMode(TOUCH_MODE_BRUSH, blades);

        touch.onDown(500.0f, 1200.0f, 0L);
        touch.onMove(700.0f, 1200.0f, 120L, WIDTH, HEIGHT);
        touch.update(0.016f, blades, 0.0f, WIDTH, HEIGHT);

        assertTrue("风刷应向右推左侧叶片", left.touchOffset > 0.0f);
        assertTrue("风刷应向右推右侧叶片", right.touchOffset > 0.0f);
        assertTrue("拖动应留下风区", touch.wakeCount() > 0);

        touch.onUp();
        for (int i = 0; i < 60; i++) {
            touch.update(0.016f, blades, 0.0f, WIDTH, HEIGHT);
        }
        assertEquals("风区应在寿命结束后清空", 0, touch.wakeCount());
    }

    @Test
    public void bendIsClampedToTouchLimit() {
        GrassTouchInteraction touch = new GrassTouchInteraction();
        Blade blade = bladeAt(700.0f, 1200.0f);
        Blade[] blades = {blade};
        touch.setMode(TOUCH_MODE_PART, blades);

        touch.onDown(500.0f, 1200.0f, 0L);
        for (int i = 1; i <= 120; i++) {
            touch.onMove(500.0f + i * 4.0f, 1200.0f, i * 16L, WIDTH, HEIGHT);
            touch.update(0.016f, blades, 0.0f, WIDTH, HEIGHT);
        }
        assertTrue(Math.abs(blade.touchOffset) <= TOUCH_BEND_LIMIT + 1.0e-4f);
    }

    @Test
    public void switchingModeResetsOffsetsAndWakes() {
        GrassTouchInteraction touch = new GrassTouchInteraction();
        Blade blade = bladeAt(700.0f, 1200.0f);
        Blade[] blades = {blade};
        touch.setMode(TOUCH_MODE_BRUSH, blades);
        touch.onDown(500.0f, 1200.0f, 0L);
        touch.onMove(700.0f, 1200.0f, 120L, WIDTH, HEIGHT);
        touch.update(0.016f, blades, 0.0f, WIDTH, HEIGHT);
        assertTrue(blade.touchOffset != 0.0f);
        assertTrue(touch.wakeCount() > 0);

        assertTrue(touch.setMode(TOUCH_MODE_OFF, blades));
        assertEquals(0.0f, blade.touchOffset, 0.0f);
        assertEquals(0.0f, blade.touchVel, 0.0f);
        assertEquals(0, touch.wakeCount());
        assertFalse(touch.isDragging());
    }

    @Test
    public void bendDirtyCheckIncludesTouchOffset() {
        GrassWindField wind = new GrassWindField();
        wind.init(new Random(7L));
        GrassBladeSystem system =
                new GrassBladeSystem(new Random(11L), wind, (int) WIDTH, (int) HEIGHT, 4);
        system.initBlades();
        assertTrue("第一次没有基准时应判脏", system.checkBendDirty());
        system.markAnglesRendered();
        assertFalse("基准一致时不应判脏", system.checkBendDirty());

        system.getBlades()[0].touchOffset = 0.02f;
        assertTrue("仅触摸偏移变化也要判脏", system.checkBendDirty());
        system.markAnglesRendered();
        assertFalse("记录基准后应恢复干净", system.checkBendDirty());
    }
}
