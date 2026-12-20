package com.reandroid.wallpaper.layersoflight;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Random;

/** Layers of Light 纯逻辑单测：循环相位、无缝平铺、各宽高比覆盖与触摸粒子。 */
public class LayersOfLightSceneTest {

    private static final int[][] SIZES = {
        {480, 800},
        {1080, 1920},
        {1080, 2340},
        {1080, 2400},
        {2400, 1080},
        {2520, 1080},
        {1024, 768},
    };

    private static final float[] OFFSETS = {0f, 0.25f, 0.5f, 0.75f, 1f};

    private static LayersOfLightScene scene(int width, int height) {
        LayersOfLightScene scene = new LayersOfLightScene(new Random(42L));
        scene.resize(width, height);
        return scene;
    }

    private static long advance(LayersOfLightScene scene, long nowMs, long durationMs) {
        long end = nowMs + durationMs;
        while (nowMs < end) {
            long step = Math.min(100L, end - nowMs);
            nowMs += step;
            scene.update(nowMs);
        }
        return nowMs;
    }

    @Test
    public void cyclePhaseWrapsWithinZeroToOne() {
        assertEquals(0f, LayersOfLightScene.cyclePhase(0f, 13f), 1e-6f);
        assertEquals(0.5f, LayersOfLightScene.cyclePhase(6.5f, 13f), 1e-6f);
        assertEquals(0f, LayersOfLightScene.cyclePhase(13f, 13f), 1e-6f);
        assertEquals(0.25f, LayersOfLightScene.cyclePhase(16.25f, 13f), 1e-6f);
        assertEquals(0.75f, LayersOfLightScene.cyclePhase(-3.25f, 13f), 1e-6f);
        assertEquals(0f, LayersOfLightScene.cyclePhase(5f, 0f), 1e-6f);
    }

    @Test
    public void rainbowPhasesUse13And12SecondLoops() {
        LayersOfLightScene scene = scene(480, 800);
        scene.update(0L);
        assertEquals(0f, scene.rainbowPhase(0), 1e-4f);
        assertEquals(0f, scene.rainbowPhase(1), 1e-4f);

        long now = advance(scene, 0L, 6500L);
        assertEquals(6.5f / 13f, scene.rainbowPhase(0), 2e-3f);
        assertEquals(6.5f / 12f, scene.rainbowPhase(1), 2e-3f);

        now = advance(scene, now, 6500L);
        assertEquals(0f, scene.rainbowPhase(0), 3e-3f);
        assertEquals(1f / 12f, scene.rainbowPhase(1), 3e-3f);

        now = advance(scene, now, 11000L); // total 24s
        assertEquals(11f / 13f, scene.rainbowPhase(0), 3e-3f);
        assertEquals(0f, scene.rainbowPhase(1), 3e-3f);
    }

    @Test
    public void rayPhasesUseTmlDurations() {
        float[] periods = {72f, 74f, 65f, 83f};
        for (int layer = 0; layer < LayersOfLightScene.RAY_LAYER_COUNT; layer++) {
            LayersOfLightScene scene = scene(1080, 2400);
            scene.update(0L);
            assertEquals(periods[layer], LayersOfLightScene.rayPeriod(layer), 1e-4f);
            assertEquals(0f, scene.rayPhase(layer), 1e-4f);

            long halfPeriodMs = (long) (periods[layer] * 500f);
            long now = advance(scene, 0L, halfPeriodMs);
            assertEquals("layer " + layer, 0.5f, scene.rayPhase(layer), 3e-3f);

            now = advance(scene, now, halfPeriodMs);
            assertEquals("layer " + layer, 0f, scene.rayPhase(layer), 3e-3f);

            advance(scene, now, (long) (periods[layer] * 250f));
            assertEquals("layer " + layer, 0.25f, scene.rayPhase(layer), 3e-3f);
        }
    }

    @Test
    public void rayAnimationDirectionsMatchTml() {
        LayersOfLightScene scene = scene(480, 800);
        scene.update(0L);
        float tile = scene.rayTileWidth();
        assertEquals(2.78f * 800f, tile, 0.05f);

        assertEquals(0f, scene.rayAnimatedX(LayersOfLightScene.RAY_RAYS1), 0.01f);
        assertEquals(-tile, scene.rayAnimatedX(LayersOfLightScene.RAY_RAYS2), 0.01f);
        assertEquals(-tile, scene.rayAnimatedX(LayersOfLightScene.RAY_RAYS1R), 0.01f);
        assertEquals(0f, scene.rayAnimatedX(LayersOfLightScene.RAY_RAYS2R), 0.01f);

        boolean[] forward = {true, false, false, true};
        for (int layer = 0; layer < LayersOfLightScene.RAY_LAYER_COUNT; layer++) {
            LayersOfLightScene quarter = scene(480, 800);
            quarter.update(0L);
            long quarterMs = (long) (LayersOfLightScene.rayPeriod(layer) * 250f);
            advance(quarter, 0L, quarterMs);
            float expected = forward[layer] ? -tile * 0.25f : -tile * 0.75f;
            assertEquals("layer " + layer, expected, quarter.rayAnimatedX(layer), tile * 0.02f);
            assertEquals(0.25f, quarter.rayPhase(layer), 3e-3f);
        }
    }

    @Test
    public void parallaxAndOrientationUseScreenWidth() {
        LayersOfLightScene scene = scene(1000, 1200);
        assertFalse(scene.isLandscape());
        scene.setOffset(0.4f);
        assertEquals(-400f, scene.scrollOffset(), 0.01f);
        assertEquals(-600f, scene.backgroundX(), 0.01f);
        assertEquals(-200f, scene.rainbowContainerX(), 0.01f);
        assertEquals(-400f, scene.rayParallaxX(LayersOfLightScene.RAY_RAYS1), 0.01f);
        assertEquals(-400f, scene.rayParallaxX(LayersOfLightScene.RAY_RAYS2), 0.01f);
        assertEquals(-200f, scene.rayParallaxX(LayersOfLightScene.RAY_RAYS1R), 0.01f);
        assertEquals(-200f, scene.rayParallaxX(LayersOfLightScene.RAY_RAYS2R), 0.01f);

        scene.resize(2400, 1080);
        assertTrue(scene.isLandscape());
        assertEquals(-960f, scene.scrollOffset(), 0.01f);
        assertEquals(-960f, scene.rayParallaxX(LayersOfLightScene.RAY_RAYS1), 0.01f);

        LayersOfLightScene square = scene(1080, 1080);
        assertFalse("square is not landscape", square.isLandscape());
        square.resize(1081, 1080);
        assertTrue(square.isLandscape());
    }

    @Test
    public void backgroundCoversEveryScreenAtEveryScrollOffset() {
        for (int[] size : SIZES) {
            int width = size[0];
            int height = size[1];
            for (float offset : OFFSETS) {
                LayersOfLightScene scene = scene(width, height);
                scene.setOffset(offset);
                assertEquals(width * 2.5f, scene.backgroundWidth(), 0.05f);
                assertEquals(
                        Math.max(height * 1.35f, width * 4.27f), scene.backgroundHeight(), 0.1f);
                assertEquals(-height * 0.18f, scene.backgroundY(), 0.05f);
                float x = scene.backgroundX();
                assertTrue("bg left " + width + "x" + height + "@" + offset, x <= 0.001f);
                assertTrue(
                        "bg right " + width + "x" + height + "@" + offset,
                        x + scene.backgroundWidth() >= width - 0.05f);
                assertTrue("bg top", scene.backgroundY() <= 0.001f);
                assertTrue(
                        "bg bottom " + width + "x" + height + "@" + offset,
                        scene.backgroundY() + scene.backgroundHeight() >= height - 0.05f);
            }
        }
    }

    @Test
    public void rainbowStripsUseScreenHeightAndCoverEveryAspectRatio() {
        for (int[] size : SIZES) {
            int width = size[0];
            int height = size[1];
            for (float offset : OFFSETS) {
                LayersOfLightScene scene = scene(width, height);
                scene.setOffset(offset);
                scene.update(0L);
                assertRainbowLayout(scene, width, height);
                long now = advance(scene, 0L, 6500L);
                assertRainbowLayout(scene, width, height);
                advance(scene, now, 6500L);
                assertRainbowLayout(scene, width, height);
            }
        }
    }

    private static void assertRainbowLayout(LayersOfLightScene scene, int width, int height) {
        assertEquals(height * 5.56f, scene.rainbowWidth(), 0.1f);
        assertEquals(height * 2.78f, scene.rainbowOffset(), 0.1f);
        assertEquals(height, scene.rainbowHeight(), 0.01f);
        for (int i = 0; i < LayersOfLightScene.RAINBOW_COUNT; i++) {
            float x = scene.rainbowX(i);
            int copies = scene.rainbowCopyCount(i);
            assertTrue("rainbow " + i + " starts left of screen", x <= 0.01f);
            assertTrue(copies >= 1);
            assertTrue(
                    "rainbow " + i + " covers right edge " + width + "x" + height,
                    x + copies * scene.rainbowWidth() >= width - 0.01f);
        }
    }

    @Test
    public void rayTilesCoverEveryScreenAndStaySeamless() {
        for (int[] size : SIZES) {
            int width = size[0];
            int height = size[1];
            for (float offset : OFFSETS) {
                LayersOfLightScene scene = scene(width, height);
                scene.setOffset(offset);
                scene.update(0L);
                assertRayLayout(scene, width, height);
                long now = advance(scene, 0L, 17000L);
                assertRayLayout(scene, width, height);
                advance(scene, now, 23000L);
                assertRayLayout(scene, width, height);
            }
        }
    }

    private static void assertRayLayout(LayersOfLightScene scene, int width, int height) {
        float tileWidth = scene.rayTileWidth();
        float tileHeight = scene.rayTileHeight();
        assertEquals(2.78f * height, tileWidth, 0.1f);
        assertEquals(height, tileHeight, 0.01f);
        int count = scene.rayTileCount();
        assertTrue(count >= 2);
        for (int layer = 0; layer < LayersOfLightScene.RAY_LAYER_COUNT; layer++) {
            float origin = scene.rayOriginX(layer);
            assertTrue(
                    "origin range layer " + layer + ": " + origin + " tile " + tileWidth,
                    origin >= -tileWidth - 0.01f && origin <= 0.01f);
            assertEquals(tileWidth, scene.rayTileX(layer, 1) - scene.rayTileX(layer, 0), 0.01f);
            float first = scene.rayTileX(layer, 0);
            float last = scene.rayTileX(layer, count - 1) + tileWidth;
            assertTrue("left cover layer " + layer, first <= 0.01f);
            assertTrue(
                    "right cover " + width + "x" + height + " layer " + layer + " last " + last,
                    last >= width - 0.01f);
            float y = scene.rayY(layer);
            assertTrue("top cover layer " + layer, y <= 0.01f);
            assertTrue(
                    "bottom cover " + width + "x" + height + " layer " + layer,
                    y + tileHeight >= height - 0.01f);
        }
    }

    @Test
    public void rayTilesAreContinuousAcrossLoopBoundaries() {
        for (int layer = 0; layer < LayersOfLightScene.RAY_LAYER_COUNT; layer++) {
            LayersOfLightScene scene = scene(1080, 2400);
            scene.setOffset(0.37f);
            scene.update(0L);
            float tile = scene.rayTileWidth();
            float period = LayersOfLightScene.rayPeriod(layer);
            float startOrigin = scene.rayOriginX(layer);

            long periodMs = (long) (period * 1000f);
            long now = advance(scene, 0L, periodMs - 100L);
            float beforeWrap = scene.rayOriginX(layer);
            advance(scene, now, 100L);
            float afterWrap = scene.rayOriginX(layer);

            assertEquals("layer " + layer + " wraps to same phase", startOrigin, afterWrap, 1.5f);
            float expectedStep = tile * 0.1f / period;
            float actualStep = Math.abs(afterWrap - beforeWrap);
            assertEquals(
                    "layer " + layer + " no jump at loop boundary",
                    expectedStep,
                    actualStep,
                    expectedStep * 0.2f + 1.5f);
            boolean forward =
                    layer == LayersOfLightScene.RAY_RAYS1 || layer == LayersOfLightScene.RAY_RAYS2R;
            if (forward) {
                assertTrue("forward layer moves left", afterWrap <= beforeWrap + 0.5f);
            } else {
                assertTrue("reverse layer moves right", afterWrap >= beforeWrap - 0.5f);
            }
        }
    }

    @Test
    public void touchParticlesSpawnAtThirtyPerSecondAndFadeInOut() {
        LayersOfLightScene scene = scene(480, 800);
        scene.update(0L);
        scene.onTouchDown(100f, 200f);
        assertTrue(scene.isTouchActive());
        assertEquals(100f, scene.touchX(), 1e-4f);
        assertEquals(200f, scene.touchY(), 1e-4f);

        scene.update(100L); // dt 0.1s -> 3 particles at age 0
        assertEquals(3, scene.particleCount());
        for (int i = 0; i < 3; i++) {
            assertEquals(100f, scene.particleX(i), 0.01f);
            assertEquals(200f, scene.particleY(i), 0.01f);
            assertEquals(0f, scene.particleAge(i), 1e-5f);
            assertEquals(0f, scene.particleAlpha(i), 1e-5f);
        }

        scene.update(200L); // first batch age 0.1
        assertEquals(6, scene.particleCount());
        assertEquals(0.1f, scene.particleAge(0), 1e-4f);
        assertEquals(0.1f / 0.3f * 0.5f, scene.particleAlpha(0), 0.002f);

        scene.update(300L); // first batch age 0.2
        assertEquals(9, scene.particleCount());
        assertEquals(0.2f / 0.3f * 0.5f, scene.particleAlpha(0), 0.002f);

        scene.update(400L); // first batch age 0.3
        assertEquals(12, scene.particleCount());
        assertEquals(0.2f / 0.3f * 0.5f, scene.particleAlpha(0), 0.002f);

        scene.update(500L); // first batch age 0.4
        assertEquals(15, scene.particleCount());
        assertEquals(0.1f / 0.3f * 0.5f, scene.particleAlpha(0), 0.002f);

        scene.update(600L); // oldest 3 expire, 3 spawn -> steady 15
        assertEquals(15, scene.particleCount());

        long now = advance(scene, 600L, 400L); // 1.0s active
        assertTrue(
                "steady particle count " + scene.particleCount(),
                scene.particleCount() >= 14 && scene.particleCount() <= 16);

        scene.onTouchUp(120f, 210f);
        assertFalse(scene.isTouchActive());
        assertEquals(120f, scene.touchX(), 1e-4f);
        assertEquals(210f, scene.touchY(), 1e-4f);
        int countAtRelease = scene.particleCount();
        advance(scene, now, 100L);
        assertTrue("no spawn after release", scene.particleCount() <= countAtRelease);

        scene.onTouchMove(130f, 220f);
        assertTrue(scene.isTouchActive());
        scene.onTouchUp(130f, 220f);
        long releasedAt = now + 100L;
        advance(scene, releasedAt, 600L);
        assertEquals(0, scene.particleCount());
    }

    @Test
    public void particleScaleAndVelocityFollowScreenWidth() {
        LayersOfLightScene portrait = scene(480, 800);
        assertEquals(1f, portrait.spriteScale(), 1e-4f);
        assertEquals(306f, portrait.particleWidth(), 0.01f);
        assertEquals(559f, portrait.particleHeight(), 0.01f);

        LayersOfLightScene tall = scene(1080, 2400);
        assertEquals(2.25f, tall.spriteScale(), 1e-4f);
        assertEquals(306f * 2.25f, tall.particleWidth(), 0.01f);
        assertEquals(559f * 2.25f, tall.particleHeight(), 0.01f);

        LayersOfLightScene landscape = scene(2400, 1080);
        assertEquals(3f, landscape.spriteScale(), 1e-4f);
        assertEquals(306f * 3f, landscape.particleWidth(), 0.01f);
        assertEquals(559f * 3f, landscape.particleHeight(), 0.01f);

        float portraitMax = maxDisplacementAfter100ms(scene(480, 800));
        float landscapeMax = maxDisplacementAfter100ms(scene(2400, 1080));
        assertTrue(portraitMax > 0f);
        assertEquals(
                "speed scales with sprite scale",
                portraitMax * 3f,
                landscapeMax,
                portraitMax * 0.01f + 0.01f);
        assertTrue("speed capped by 20*scale", landscapeMax <= 20f * 3f * 0.1f + 0.01f);
    }

    private static float maxDisplacementAfter100ms(LayersOfLightScene scene) {
        scene.update(0L);
        scene.onTouchDown(500f, 500f);
        scene.update(100L); // spawn at rest
        scene.update(200L); // one 0.1s step of motion
        float max = 0f;
        for (int i = 0; i < scene.particleCount(); i++) {
            float dx = scene.particleX(i) - 500f;
            float dy = scene.particleY(i) - 500f;
            max = Math.max(max, (float) Math.sqrt(dx * dx + dy * dy));
        }
        return max;
    }

    @Test
    public void touchCancelStopsEmitterButLetsParticlesFade() {
        LayersOfLightScene scene = scene(480, 800);
        scene.update(0L);
        scene.onTouchDown(50f, 60f);
        scene.update(100L);
        assertEquals(3, scene.particleCount());
        scene.onTouchCancel();
        assertFalse(scene.isTouchActive());
        advance(scene, 100L, 100L);
        assertTrue(scene.particleCount() <= 3);
        advance(scene, 200L, 500L);
        assertEquals(0, scene.particleCount());
    }
}
