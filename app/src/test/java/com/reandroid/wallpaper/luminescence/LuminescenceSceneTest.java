package com.reandroid.wallpaper.luminescence;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** LuminescenceScene 的纯逻辑回归：布局归一化、关键帧、触摸动画与着色器 uniform。 */
public class LuminescenceSceneTest {

    private static final float EPS = 1e-3f;

    @Test
    public void portraitLayoutUsesVirtualCanvasAndSquareGrid() {
        LuminescenceScene scene = new LuminescenceScene(480, 800);
        assertFalse(scene.isLandscape());
        assertEquals(960f, scene.virtualWidth(), EPS);
        assertEquals(800f, scene.virtualHeight(), EPS);
        assertEquals(1f, scene.scaleX(), EPS);
        assertEquals(1f, scene.scaleY(), EPS);
        assertEquals(1f, scene.spotScale(), EPS);
        assertEquals(20f, scene.vUnits(), EPS);
        assertEquals(12f, scene.hUnits(), EPS);
        assertEquals(23f, scene.heightDenomX(), EPS);
        assertEquals(39f, scene.heightDenomY(), EPS);

        scene.setOffset(1f);
        assertEquals(-480f, scene.scrollOffset(), EPS);
        assertEquals(-12f, scene.meshScrollShift(), EPS);
    }

    @Test
    public void modernPortraitScalesVirtualCanvasAndGrid() {
        LuminescenceScene scene = new LuminescenceScene(1080, 2400);
        assertFalse(scene.isLandscape());
        assertEquals(2f, scene.wMult(), EPS);
        assertEquals(2160f, scene.virtualWidth(), EPS);
        assertEquals(2400f, scene.virtualHeight(), EPS);
        assertEquals(2.25f, scene.scaleX(), EPS);
        assertEquals(3f, scene.scaleY(), EPS);
        assertEquals(2.25f, scene.spotScale(), EPS);
        assertEquals(700f * 2.25f, scene.touchDiameter(), EPS);
        assertEquals(9f, scene.hUnits(), EPS);
        assertEquals(20f, scene.vUnits(), EPS);
        assertEquals(17f, scene.heightDenomX(), EPS);
        assertEquals(39f, scene.heightDenomY(), EPS);

        scene.setOffset(1f);
        assertEquals(-1080f, scene.scrollOffset(), EPS);
        assertEquals(-9f, scene.meshScrollShift(), EPS);
    }

    @Test
    public void landscapeScalesExtraSpotsAndDynamicGrid() {
        LuminescenceScene scene = new LuminescenceScene(2400, 1080);
        assertTrue(scene.isLandscape());
        assertEquals(1.5f, scene.wMult(), EPS);
        assertEquals(3600f, scene.virtualWidth(), EPS);
        assertEquals(1080f, scene.virtualHeight(), EPS);
        assertEquals(3f, scene.scaleX(), EPS);
        assertEquals(2.25f, scene.scaleY(), EPS);
        assertEquals(3f, scene.spotScale(), EPS);
        assertEquals(700f * 3f, scene.touchDiameter(), EPS);
        assertEquals(12f, scene.vUnits(), EPS);
        assertEquals(12f * 2400f / 1080f, scene.hUnits(), EPS);
        assertEquals(2f * (12f * 2400f / 1080f) - 1f, scene.heightDenomX(), EPS);
        assertEquals(23f, scene.heightDenomY(), EPS);

        scene.setOffset(1f);
        assertEquals(-1200f, scene.scrollOffset(), EPS);
        assertEquals(-12f * 2400f / 1080f, scene.meshScrollShift(), EPS);
    }

    @Test
    public void resolutionVariantsKeepGridCellsSquare() {
        int[][] sizes = {
            {480, 800}, {1080, 1920}, {1080, 2340}, {1080, 2400}, {2400, 1080}, {2520, 1080}
        };
        for (int[] size : sizes) {
            LuminescenceScene scene = new LuminescenceScene(size[0], size[1]);
            float aspect = size[0] / (float) size[1];
            float expectedH = scene.vUnits() * aspect;
            assertEquals("width=" + size[0], expectedH, scene.hUnits(), 1e-3f);
            assertEquals(2f * expectedH - 1f, scene.heightDenomX(), 1e-3f);
            boolean landscape = size[0] > size[1];
            assertEquals(landscape, scene.isLandscape());
        }
    }

    @Test
    public void onlyTenSpotsAreVisibleInPortrait() {
        LuminescenceScene portrait = new LuminescenceScene(1080, 2400);
        for (int i = 0; i < 10; i++) {
            assertTrue(portrait.isSpotVisible(i));
        }
        for (int i = 10; i < portrait.spotCount(); i++) {
            assertFalse(portrait.isSpotVisible(i));
        }

        LuminescenceScene landscape = new LuminescenceScene(2400, 1080);
        for (int i = 0; i < landscape.spotCount(); i++) {
            assertTrue(landscape.isSpotVisible(i));
        }
    }

    @Test
    public void spotPositionsScaleWithVirtualCanvas() {
        LuminescenceScene portrait = new LuminescenceScene(480, 800);
        assertEquals(0f, portrait.spotX(0), EPS);
        assertEquals(0f, portrait.spotY(0), EPS);
        assertEquals(900f, portrait.spotWidth(0), EPS);
        assertEquals(900f, portrait.spotHeight(0), EPS);
        // Spot 4 starts at the first keyframe (100, 750), not at its default 0,0.
        assertEquals(100f, portrait.spotX(3), EPS);
        assertEquals(750f, portrait.spotY(3), EPS);
        assertEquals(600f, portrait.spotWidth(3), EPS);
        // Fixed x axis stays at the declared x; fixed y axis stays at the declared y.
        assertEquals(-400f, portrait.spotX(5), EPS);
        assertEquals(300f, portrait.spotY(6), EPS);

        LuminescenceScene tall = new LuminescenceScene(1080, 2400);
        assertEquals(0f, tall.spotX(0), EPS);
        assertEquals(900f * 2.25f, tall.spotWidth(0), EPS);
        assertEquals(100f * 2.25f, tall.spotX(3), EPS);
        assertEquals(750f * 3f, tall.spotY(3), EPS);
        assertEquals(600f * 2.25f, tall.spotHeight(3), EPS);
        assertEquals(-400f * 2.25f, tall.spotX(5), EPS);
        assertEquals(-100f * 3f, tall.spotY(5), EPS);
        assertEquals(500f * 2.25f, tall.spotX(8), EPS);
        assertEquals(-150f * 3f, tall.spotY(8), EPS);
        assertEquals(650f * 2.25f, tall.spotWidth(8), EPS);

        LuminescenceScene landscape = new LuminescenceScene(2400, 1080);
        assertEquals(600f * 3f, landscape.spotX(10), EPS);
        assertEquals(-300f * 2.25f, landscape.spotY(10), EPS);
        assertEquals(1000f * 3f, landscape.spotWidth(10), EPS);
        assertEquals(950f * 3f, landscape.spotX(12), EPS);
        assertEquals(410f * 2.25f, landscape.spotY(12), EPS);
        assertEquals(1150f * 3f, landscape.spotX(13), EPS);
        assertEquals(20f * 2.25f, landscape.spotY(13), EPS);
    }

    @Test
    public void spotKeyframesLoopWithPerDurationTiming() {
        LuminescenceScene scene = new LuminescenceScene(480, 800);
        scene.update(20f / 3f);
        assertEquals(-400f, scene.spotX(0), 0.02f);
        assertEquals(-350f, scene.spotY(0), 0.02f);
        scene.update(20f / 3f);
        assertEquals(-580f, scene.spotX(0), 0.02f);
        assertEquals(-360f, scene.spotY(0), 0.02f);
        scene.update(20f / 3f);
        assertEquals(0f, scene.spotX(0), 0.02f);
        assertEquals(0f, scene.spotY(0), 0.02f);

        LuminescenceScene twelve = new LuminescenceScene(1080, 2400);
        twelve.update(4f);
        assertEquals(-480f * 2.25f, twelve.spotX(1), 0.1f);
        assertEquals(-230f * 3f, twelve.spotY(1), 0.1f);
        twelve.update(4f);
        assertEquals(-560f * 2.25f, twelve.spotX(1), 0.1f);
        assertEquals(-340f * 3f, twelve.spotY(1), 0.1f);
        twelve.update(4f);
        assertEquals(0f, twelve.spotX(1), 0.1f);
        assertEquals(0f, twelve.spotY(1), 0.1f);

        LuminescenceScene eight = new LuminescenceScene(480, 800);
        eight.update(4f);
        assertEquals(-400f, eight.spotX(5), 0.02f);
        assertEquals(410f, eight.spotY(5), 0.02f);
        assertEquals(300f, eight.spotY(6), EPS);
        eight.update(4f);
        assertEquals(-100f, eight.spotY(5), 0.02f);
    }

    @Test
    public void timeWrapPreservesLoopPhase() {
        LuminescenceScene scene = new LuminescenceScene(480, 800);
        scene.update(240f + 4f);
        assertEquals(-480f, scene.spotX(1), 0.05f);
        assertEquals(-230f, scene.spotY(1), 0.05f);
    }

    @Test
    public void touchColorLoopsOverTenSeconds() {
        LuminescenceScene scene = new LuminescenceScene(480, 800);
        assertColor(scene, 1f, 0.13f, 0.95f, 1f);
        scene.update(2f);
        assertColor(scene, 1f, 0.15f, 1f, 0.64f);
        scene.update(2f);
        assertColor(scene, 1f, 0.12f, 0.82f, 0.99f);
        scene.update(2f);
        assertColor(scene, 1f, 0.65f, 0.04f, 0.69f);
        scene.update(2f);
        assertColor(scene, 1f, 0.56f, 0f, 1f);
        scene.update(2f);
        assertColor(scene, 1f, 0.13f, 0.95f, 1f);
    }

    private static void assertColor(LuminescenceScene scene, float r, float g, float b, float a) {
        assertEquals(r, scene.touchColorComponent(0), 1e-3f);
        assertEquals(g, scene.touchColorComponent(1), 1e-3f);
        assertEquals(b, scene.touchColorComponent(2), 1e-3f);
        assertEquals(a, scene.touchColorComponent(3), 1e-3f);
    }

    @Test
    public void pressDragReleaseAnimateTensionAndOpacity() {
        LuminescenceScene scene = new LuminescenceScene(480, 800);
        assertEquals(0f, scene.touchOpacity(), EPS);
        assertEquals(0f, scene.touchTension(), EPS);
        assertEquals(0f, scene.touchTensionWidth(), EPS);
        assertEquals(0f, scene.reflectOnOff(), EPS);

        scene.onPress(240f, 400f);
        assertEquals(0.9f, scene.touchOpacity(), EPS);
        assertEquals(0.5f, scene.touchTension(), EPS);
        assertEquals(0.5f, scene.touchTensionWidth(), EPS);
        assertEquals(0f, scene.reflectOnOff(), EPS);
        scene.update(0.1f);
        assertEquals(1.5f, scene.touchTension(), EPS);
        assertEquals(1.5f, scene.touchTensionWidth(), EPS);
        scene.update(0.1f);
        assertEquals(1f, scene.touchTension(), EPS);
        assertEquals(1f, scene.touchTensionWidth(), EPS);

        scene.onDrag(300f, 500f);
        assertEquals(0.9f, scene.touchOpacity(), EPS);
        assertEquals(1f, scene.touchTension(), EPS);
        assertEquals(1f, scene.touchTensionWidth(), EPS);
        assertEquals(1f, scene.reflectOnOff(), EPS);
        assertEquals(2.6f, scene.shaderOffsetZ(), EPS);

        scene.onRelease(300f, 500f);
        assertEquals(1f, scene.touchOpacity(), EPS);
        scene.update(0.5f);
        assertEquals(0.5f, scene.touchOpacity(), EPS);
        assertEquals(6f, scene.touchTension(), EPS);
        assertEquals(2f / 3f, scene.touchTensionWidth(), EPS);
        assertEquals(2f / 3f, scene.reflectOnOff(), EPS);
        assertEquals(1.3f * 2f / 3f, scene.shaderOffsetZ(), EPS);

        scene.update(0.5f);
        assertEquals(0f, scene.touchOpacity(), EPS);
        assertEquals(11f, scene.touchTension(), EPS);
        assertEquals(1f / 3f, scene.touchTensionWidth(), EPS);
        assertEquals(1f / 3f, scene.reflectOnOff(), EPS);

        scene.update(0.5f);
        assertEquals(0f, scene.touchOpacity(), EPS);
        assertEquals(16f, scene.touchTension(), EPS);
        assertEquals(0f, scene.touchTensionWidth(), EPS);
        assertEquals(0f, scene.reflectOnOff(), EPS);
        assertEquals(0f, scene.shaderOffsetZ(), EPS);
    }

    @Test
    public void touchSpotIsCenteredOnTouchPointAndScalesWithWidth() {
        LuminescenceScene portrait = new LuminescenceScene(480, 800);
        portrait.onPress(240f, 400f);
        assertEquals(-110f, portrait.touchSpotX(), EPS);
        assertEquals(50f, portrait.touchSpotY(), EPS);
        assertEquals(700f, portrait.touchSpotSize(), EPS);

        LuminescenceScene tall = new LuminescenceScene(1080, 2400);
        tall.onPress(540f, 1200f);
        assertEquals(540f - 700f * 2.25f * 0.5f, tall.touchSpotX(), EPS);
        assertEquals(1200f - 700f * 2.25f * 0.5f, tall.touchSpotY(), EPS);
        assertEquals(700f * 2.25f, tall.touchSpotSize(), EPS);

        LuminescenceScene landscape = new LuminescenceScene(2400, 1080);
        landscape.onPress(1200f, 540f);
        assertEquals(1200f - 700f * 3f * 0.5f, landscape.touchSpotX(), EPS);
        assertEquals(540f - 700f * 3f * 0.5f, landscape.touchSpotY(), EPS);
        assertEquals(700f * 3f, landscape.touchSpotSize(), EPS);

        tall.resetTouch();
        assertEquals(-100f, tall.touchX(), EPS);
        assertEquals(-100f, tall.touchY(), EPS);
        assertEquals(0f, tall.touchOpacity(), EPS);
        assertEquals(0f, tall.touchTension(), EPS);
        assertEquals(0f, tall.touchTensionWidth(), EPS);
        assertEquals(0f, tall.reflectOnOff(), EPS);
    }

    @Test
    public void shaderUniformsUseNormalizedTouchAndDynamicGrid() {
        LuminescenceScene portrait = new LuminescenceScene(1080, 2400);
        portrait.setOffset(0.25f);
        portrait.onPress(540f, 1200f);
        assertEquals(0.25f, portrait.shaderOffsetX(), EPS);
        assertEquals(0f, portrait.shaderOffsetY(), EPS);
        assertEquals(0f, portrait.shaderEffectOn(), EPS);

        portrait.onDrag(540f, 1200f);
        assertEquals(1f, portrait.shaderEffectOn(), EPS);
        assertEquals(0f, portrait.shaderOffsetY(), EPS);

        LuminescenceScene landscape = new LuminescenceScene(2400, 1080);
        landscape.setOffset(0.5f);
        landscape.onPress(1200f, 540f);
        assertEquals(0.5f / 1.57f, landscape.shaderOffsetX(), EPS);
        assertEquals(-0.025f, landscape.shaderOffsetY(), EPS);
        assertEquals(0f, landscape.shaderEffectOn(), EPS);
        landscape.onDrag(1200f, 540f);
        assertEquals(1f, landscape.shaderEffectOn(), EPS);
        assertEquals(2.6f, landscape.shaderOffsetZ(), EPS);
    }

    @Test
    public void resetTouchUsesHiddenCoordinatesInShaderOffsets() {
        LuminescenceScene scene = new LuminescenceScene(1080, 2400);
        scene.setOffset(0.25f);
        scene.onPress(540f, 1200f);
        scene.resetTouch();
        assertEquals(-100f / 1080f - 0.5f + 0.25f, scene.shaderOffsetX(), EPS);
        assertEquals(-100f / 2400f - 0.5f, scene.shaderOffsetY(), EPS);
    }

    @Test
    public void tintAlphaCombinesTouchColorAndOpacity() {
        LuminescenceScene scene = new LuminescenceScene(480, 800);
        scene.onPress(100f, 100f);
        float[] tint = new float[4];
        scene.fillTouchTint(tint);
        assertEquals(1f, tint[0], EPS);
        assertEquals(0.13f, tint[1], EPS);
        assertEquals(0.95f, tint[2], EPS);
        assertEquals(0.9f, tint[3], EPS);
    }
}
