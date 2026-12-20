package com.reandroid.wallpaper.fluorescence;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class FluorescenceSceneTest {

    @Test
    public void defaultsMatchLayout() {
        FluorescenceScene scene = new FluorescenceScene();
        assertEquals(50, scene.activeCount());
        assertEquals(0, scene.currentColorScheme());
        assertEquals(0, scene.currentPattern());
        assertEquals(1f, scene.aspect(), 0.0001f);
    }

    @Test
    public void amountClampsAndInitializesDots() {
        FluorescenceScene scene = new FluorescenceScene();
        scene.setAmount(10);
        assertEquals(10, scene.activeCount());
        scene.setAmount(999);
        assertEquals(FluorescenceScene.MAX_DOTS, scene.activeCount());
        for (FluorescenceScene.Dot dot : scene.mDots) {
            assertTrue(dot.maxLife > 0f);
        }
    }

    @Test
    public void colorAndPatternSettingsApply() {
        FluorescenceScene scene = new FluorescenceScene();
        scene.setAmount(20);
        scene.setColorScheme(2);
        scene.setPattern(4);
        assertEquals(2, scene.currentColorScheme());
        assertEquals(4, scene.currentPattern());
        for (int i = 0; i < 20; i++) {
            FluorescenceScene.Dot dot = scene.mDots[i];
            assertTrue(dot.type >= 0 && dot.type < FluorescenceTextures.COUNT);
            assertTrue(dot.color[0] > dot.color[2]);
        }
        scene.setColorScheme(-5);
        scene.setPattern(99);
        assertEquals(0, scene.currentColorScheme());
        assertEquals(4, scene.currentPattern());
    }

    @Test
    public void updateAdvancesLifeAndBuildsVertexBatch() {
        FluorescenceScene scene = new FluorescenceScene();
        float lifeBefore = scene.mDots[0].life;
        scene.update(0.05f);
        assertTrue(scene.mDots[0].life < lifeBefore);
        assertTrue(scene.mDots[0].alpha > 0f);

        int floats = scene.buildVertices();
        assertEquals(
                50 * FluorescenceScene.VERTICES_PER_QUAD * FluorescenceScene.FLOATS_PER_VERTEX,
                floats);
        assertEquals(floats, scene.vertexFloatCount());
        assertEquals(scene.mDots[0].type, scene.vertexData()[9], 0.0001f);
    }

    @Test
    public void patternOneUsesCardinalDirections() {
        FluorescenceScene scene = new FluorescenceScene();
        scene.setAmount(10);
        scene.setPattern(1);
        scene.update(0.05f);
        for (int i = 0; i < 10; i++) {
            FluorescenceScene.Dot dot = scene.mDots[i];
            boolean cardinal = (Math.abs(dot.vx) == 0.1f && dot.vy == 0f)
                    || (dot.vx == 0f && Math.abs(dot.vy) == 0.1f)
                    || (dot.vx == 0.05f && dot.vy == 0.05f);
            assertTrue(cardinal);
        }
    }

    @Test
    public void textureEdgesFadeToZero() {
        int size = FluorescenceTextures.SIZE;
        for (int shape = 0; shape < FluorescenceTextures.COUNT; shape++) {
            int[] pixels = FluorescenceTextures.generate(shape);
            for (int i = 0; i < size; i++) {
                assertTrue((pixels[i] >>> 24) == 0);
                assertTrue((pixels[(size - 1) * size + i] >>> 24) == 0);
                assertTrue((pixels[i * size] >>> 24) == 0);
                assertTrue((pixels[i * size + size - 1] >>> 24) == 0);
            }
            assertTrue((pixels[(size / 2) * size + size / 2] >>> 24) > 200);
        }
    }

    @Test
    public void resizeUpdatesAspectOnly() {
        FluorescenceScene scene = new FluorescenceScene();
        scene.resize(100, 200);
        assertEquals(0.5f, scene.aspect(), 0.0001f);
        float x = scene.mDots[0].x;
        scene.resize(200, 200);
        assertEquals(1f, scene.aspect(), 0.0001f);
        assertEquals(x, scene.mDots[0].x, 0.0001f);
    }
}
