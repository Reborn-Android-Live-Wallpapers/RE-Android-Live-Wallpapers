package com.reandroid.wallpaper.connection;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** ConnectionScene 的布局、状态机、动画与触摸逻辑（纯 JVM）。 */
public class ConnectionSceneTest {

    private static final float EPS = 1e-3f;

    private static void advance(ConnectionScene scene, int steps) {
        for (int i = 0; i < steps; i++) {
            scene.update(0.05f);
        }
    }

    @Test
    public void layoutAdaptsToAspectRatio() {
        int[][] sizes = {
            {480, 800},
            {1080, 1920},
            {1080, 2340},
            {1080, 2400},
            {2400, 1080},
            {2520, 1080},
            {1600, 1200},
        };
        ConnectionScene scene = new ConnectionScene();
        for (int[] size : sizes) {
            int w = size[0];
            int h = size[1];
            scene.resize(w, h);
            boolean landscape = w > h;
            float dw = landscape ? 800f : 480f;
            float dh = dw * h / w;
            float scale = w / dw;
            float mult = landscape ? 2.56f : 2.5f;
            assertEquals("orientation " + w + "x" + h, landscape, scene.isLandscape());
            assertEquals(dw, scene.designWidth(), 1e-3f);
            assertEquals(dh, scene.designHeight(), 1e-2f);
            assertEquals(scale, scene.scale(), 1e-4f);
            assertEquals(mult * dw, scene.canvasWidth(), 1e-2f);
            assertEquals(dh, scene.canvasHeight(), 1e-2f);
            // 像素尺寸铺满：全景画布宽 = 2.5W / 2.56W，高 = H。
            assertEquals(mult * w, scene.canvasWidth() * scene.scale(), 0.05f);
            assertEquals(h, scene.canvasHeight() * scene.scale(), 0.05f);
        }
    }

    @Test
    public void ringCentersStayInsideCanvasForEveryAspectRatio() {
        int[][] sizes = {
            {480, 800},
            {1080, 1920},
            {1080, 2340},
            {1080, 2400},
            {2400, 1080},
            {2520, 1080},
            {1600, 1200},
        };
        ConnectionScene scene = new ConnectionScene();
        for (int[] size : sizes) {
            int w = size[0];
            int h = size[1];
            scene.resize(w, h);
            for (int step = 0; step <= 300; step++) {
                for (int i = 0; i < ConnectionScene.RING_COUNT; i++) {
                    float cx = scene.ringCenterX(i);
                    float cy = scene.ringCenterY(i);
                    String label = w + "x" + h + " ring" + i + " step" + step;
                    assertTrue(label + " x=" + cx, cx >= 0f && cx <= scene.canvasWidth());
                    assertTrue(label + " y=" + cy, cy >= 0f && cy <= scene.canvasHeight());
                }
                advance(scene, 1);
            }
        }
    }

    @Test
    public void everyRingIsReachableByScrolling() {
        int[][] sizes = {{480, 800}, {1080, 2400}, {2400, 1080}, {2520, 1080}};
        ConnectionScene scene = new ConnectionScene();
        for (int[] size : sizes) {
            int w = size[0];
            int h = size[1];
            scene.resize(w, h);
            advance(scene, 60);
            float dw = scene.designWidth();
            for (int i = 0; i < ConnectionScene.RING_COUNT; i++) {
                float cx = scene.ringCenterX(i);
                float offset = (cx - dw * 0.5f) / (1.5f * dw);
                offset = Math.max(0f, Math.min(1f, offset));
                scene.setOffset(offset);
                float screenX = (cx + scene.containerX()) * scene.scale();
                assertTrue(
                        w + "x" + h + " ring" + i + " x=" + screenX,
                        screenX >= -0.01f && screenX <= w + 0.01f);
            }
            scene.setOffset(0f);
        }
    }

    @Test
    public void backgroundCoversScreenAtEveryScrollOffset() {
        int[][] sizes = {{480, 800}, {1080, 2400}, {2400, 1080}, {2520, 1080}};
        float[] offsets = {0f, 0.25f, 0.5f, 0.75f, 1f};
        ConnectionScene scene = new ConnectionScene();
        for (int[] size : sizes) {
            int w = size[0];
            int h = size[1];
            scene.resize(w, h);
            float canvasPx = scene.canvasWidth() * scene.scale();
            for (float offset : offsets) {
                scene.setOffset(offset);
                float left = scene.containerX() * scene.scale();
                assertTrue(left <= 0.01f);
                assertTrue(left + canvasPx >= w - 0.01f);
            }
        }
        scene.setOffset(-0.5f);
        assertEquals(0f, scene.scrollOffset(), 1e-4f);
        scene.setOffset(1.5f);
        assertEquals(1f, -scene.scrollOffset() / scene.designWidth(), 1e-4f);
    }

    @Test
    public void scrollParallaxMatchesOriginalRatio() {
        ConnectionScene scene = new ConnectionScene();
        scene.resize(480, 800);
        scene.setOffset(0.5f);
        assertEquals(-240f, scene.scrollOffset(), EPS);
        assertEquals(-360f, scene.containerX(), EPS);
        scene.resize(1080, 2400);
        scene.setOffset(0.5f);
        assertEquals(-240f, scene.scrollOffset(), EPS);
        assertEquals(-360f, scene.containerX(), EPS);
        float screenShiftPx = scene.containerX() * scene.scale();
        assertEquals(-810f, screenShiftPx, 0.01f);
    }

    @Test
    public void decorRingsFollowNormalizedKeyValues() {
        ConnectionScene scene = new ConnectionScene();
        scene.resize(480, 800);
        assertEquals(50f, scene.decorRingX(0), EPS);
        assertEquals(50f, scene.decorRingY(0), EPS);
        assertEquals(1120f, scene.decorRingX(1), EPS);
        assertEquals(750f, scene.decorRingY(1), EPS);
        assertEquals(-100f, scene.decorRingX(2), EPS);
        assertEquals(1500f, scene.decorRingX(6), EPS);
        assertEquals(248f, scene.decorRingSize(0), EPS);
        assertEquals(0.5f, scene.decorRingAlpha(0), EPS);
        assertEquals(ConnectionScene.DECOR_CIRCLE_01, scene.decorRingImage(0));
        assertEquals(ConnectionScene.DECOR_CIRCLE_02, scene.decorRingImage(2));
        assertEquals(ConnectionScene.DECOR_CIRCLE_02, scene.decorRingImage(6));

        // 8 秒周期：4 秒时落在第 4 个关键帧，8 秒时回到起点。
        advance(scene, 80);
        assertEquals(60f, scene.decorRingX(0), 0.01f);
        assertEquals(70f, scene.decorRingY(0), 0.01f);
        advance(scene, 80);
        assertEquals(50f, scene.decorRingX(0), 0.01f);
        assertEquals(50f, scene.decorRingY(0), 0.01f);

        // 高屏按 P_H/800 纵向铺开，横向保持原设计单位。
        scene.resize(1080, 2400);
        assertEquals(50f, scene.decorRingX(0), EPS);
        assertEquals(50f * scene.canvasHeight() / 800f, scene.decorRingY(0), 0.01f);
        assertEquals(248f * scene.scale(), 248f * 1080f / 480f, 0.01f);

        // 横屏 #6/#7 用另一组 keyValues，纵向按 P_H/800 归一。
        ConnectionScene landscape = new ConnectionScene();
        landscape.resize(2400, 1080);
        assertEquals(1500f, landscape.decorRingX(5), EPS);
        assertEquals(0f, landscape.decorRingY(5), EPS);
        assertEquals(1800f, landscape.decorRingX(6), EPS);
        assertEquals(500f * landscape.canvasHeight() / 800f, landscape.decorRingY(6), 0.01f);
    }

    @Test
    public void initialStateIsNone() {
        ConnectionScene scene = new ConnectionScene();
        assertEquals(ConnectionScene.WIFI_NONE, scene.wifiLevel());
        assertEquals(0f, scene.backgroundOpacity(ConnectionScene.BG_FREE), EPS);
        assertEquals(0f, scene.backgroundOpacity(ConnectionScene.BG_SECURE), EPS);
        assertEquals(1f, scene.backgroundOpacity(ConnectionScene.BG_NONE), EPS);

        for (int i = 0; i < ConnectionScene.RING_COUNT; i++) {
            assertEquals(scene.ringFrames(i) - 1, scene.ringFrameA(i));
            assertEquals(1f, scene.ringOpacityA(i), EPS);
            assertEquals(0f, scene.ringOpacityB(i), EPS);
            assertEquals(1f, scene.ringFlash(i), EPS);
        }
        assertEquals(ConnectionScene.ITEM_02, scene.ringItemA(1));
        assertEquals(ConnectionScene.ITEM_03, scene.ringItemB(1));
        assertEquals(8, scene.ringFrames(1));
        assertEquals(0f, scene.circleOffset(), EPS);
        assertEquals(-100f, scene.touchX(), EPS);
        assertEquals(-100f, scene.touchY(), EPS);

        float[] color = new float[3];
        scene.decorRingColor(0, color);
        assertEquals(1f, color[0], EPS);
        assertEquals(1f, color[1], EPS);
        assertEquals(1f, color[2], EPS);
        scene.decorRingColor(5, color);
        assertEquals(0x26 / 255f, color[0], EPS);
        assertEquals(0x8E / 255f, color[1], EPS);
        assertEquals(0x9E / 255f, color[2], EPS);
    }

    @Test
    public void backgroundCrossfadesOver900msWithEaseIn() {
        ConnectionScene scene = new ConnectionScene();
        scene.setWifiLevel(ConnectionScene.WIFI_FREE);
        advance(scene, 9); // 0.45s = 半程，ease-in 后进度 0.25
        assertEquals(0.25f, scene.backgroundOpacity(ConnectionScene.BG_FREE), 2e-3f);
        assertEquals(0.75f, scene.backgroundOpacity(ConnectionScene.BG_NONE), 2e-3f);
        assertEquals(0f, scene.backgroundOpacity(ConnectionScene.BG_SECURE), EPS);
        advance(scene, 9); // 满 0.9s
        assertEquals(1f, scene.backgroundOpacity(ConnectionScene.BG_FREE), EPS);
        assertEquals(0f, scene.backgroundOpacity(ConnectionScene.BG_NONE), EPS);
        assertEquals(0f, scene.backgroundOpacity(ConnectionScene.BG_SECURE), EPS);

        // 同一个等级重复上报（10 秒轮询）不重启过渡。
        scene.setWifiLevel(ConnectionScene.WIFI_FREE);
        advance(scene, 9);
        assertEquals(1f, scene.backgroundOpacity(ConnectionScene.BG_FREE), EPS);

        scene.setWifiLevel(ConnectionScene.WIFI_SECURE);
        advance(scene, 9);
        assertEquals(0.25f, scene.backgroundOpacity(ConnectionScene.BG_SECURE), 2e-3f);
        assertEquals(0.75f, scene.backgroundOpacity(ConnectionScene.BG_FREE), 2e-3f);
        advance(scene, 9);
        assertEquals(1f, scene.backgroundOpacity(ConnectionScene.BG_SECURE), EPS);
        assertEquals(0f, scene.backgroundOpacity(ConnectionScene.BG_FREE), EPS);

        scene.setWifiLevel(ConnectionScene.WIFI_NONE);
        advance(scene, 18);
        assertEquals(1f, scene.backgroundOpacity(ConnectionScene.BG_NONE), EPS);
        assertEquals(0f, scene.backgroundOpacity(ConnectionScene.BG_SECURE), EPS);
        assertEquals(0f, scene.backgroundOpacity(ConnectionScene.BG_FREE), EPS);

        // 越界等级被钳制到 0..2。
        scene.setWifiLevel(99);
        assertEquals(ConnectionScene.WIFI_FREE, scene.wifiLevel());
        advance(scene, 18);
        assertEquals(1f, scene.backgroundOpacity(ConnectionScene.BG_FREE), EPS);
        scene.setWifiLevel(-5);
        assertEquals(ConnectionScene.WIFI_NONE, scene.wifiLevel());
    }

    @Test
    public void decorRingColorsFollowWifiState() {
        ConnectionScene scene = new ConnectionScene();
        float[] color = new float[3];
        // 首次上报 state 0：初始白色圆环 0.2s 内染成青绿。
        scene.setWifiLevel(ConnectionScene.WIFI_NONE);
        advance(scene, 4);
        for (int i = 0; i < ConnectionScene.DECOR_COUNT; i++) {
            scene.decorRingColor(i, color);
            assertEquals(0x26 / 255f, color[0], EPS);
            assertEquals(0x8E / 255f, color[1], EPS);
            assertEquals(0x9E / 255f, color[2], EPS);
        }

        scene.setWifiLevel(ConnectionScene.WIFI_SECURE);
        advance(scene, 2); // 0.1s：线性走到一半
        scene.decorRingColor(0, color);
        assertEquals((0x26 / 255f + 0xFB / 255f) * 0.5f, color[0], 2e-3f);
        advance(scene, 2);
        for (int i = 0; i < ConnectionScene.DECOR_COUNT; i++) {
            scene.decorRingColor(i, color);
            assertEquals(0xFB / 255f, color[0], EPS);
            assertEquals(0x9F / 255f, color[1], EPS);
            assertEquals(0x5B / 255f, color[2], EPS);
        }

        scene.setWifiLevel(ConnectionScene.WIFI_FREE);
        advance(scene, 4);
        scene.decorRingColor(3, color);
        assertEquals(0x26 / 255f, color[0], EPS);
        assertEquals(0x8E / 255f, color[1], EPS);
        assertEquals(0x9E / 255f, color[2], EPS);
    }

    @Test
    public void interactiveRingsAnimateFramesAndOpacityByState() {
        ConnectionScene scene = new ConnectionScene();
        int lastFrame = scene.ringFrames(0) - 1;

        // state 2：帧快速切到 1（0.2s），A 保持显示，B 隐藏。
        scene.setWifiLevel(ConnectionScene.WIFI_FREE);
        advance(scene, 4);
        assertEquals(1, scene.ringFrameA(0));
        assertEquals(1f, scene.ringOpacityA(0), EPS);
        assertEquals(0f, scene.ringOpacityB(0), EPS);

        // state 1：A 用 0.5s 淡出到 0、帧用 1s 到 0；B 用 1s 淡入到 1。
        scene.setWifiLevel(ConnectionScene.WIFI_SECURE);
        advance(scene, 10); // 0.5s
        assertEquals(1, scene.ringFrameA(0)); // 1 -> 0 ease-in 半程只有 25%
        assertEquals(0f, scene.ringOpacityA(0), EPS);
        assertEquals(0.25f, scene.ringOpacityB(0), 2e-3f);
        advance(scene, 10); // 1.0s
        assertEquals(0, scene.ringFrameA(0));
        assertEquals(1f, scene.ringOpacityB(0), EPS);

        // state 0：A 用 0.5s 回到 1、帧用 1s 回到末帧；B 用 1s 淡出到 0。
        scene.setWifiLevel(ConnectionScene.WIFI_NONE);
        advance(scene, 10);
        assertEquals(Math.round(lastFrame * 0.25f), scene.ringFrameA(0));
        assertEquals(1f, scene.ringOpacityA(0), EPS);
        assertEquals(0.75f, scene.ringOpacityB(0), 2e-3f);
        advance(scene, 10);
        assertEquals(lastFrame, scene.ringFrameA(0));
        assertEquals(0f, scene.ringOpacityB(0), EPS);

        // 每个圆环各自按自己的帧数收尾。
        assertEquals(6, scene.ringFrames(6) - 1);
        assertEquals(6, scene.ringFrameA(6));
        assertEquals(6, scene.ringFrames(4) - 1);
    }

    @Test
    public void dtIsClampedAndAnimationsFollowRealTime() {
        ConnectionScene scene = new ConnectionScene();
        scene.setWifiLevel(ConnectionScene.WIFI_FREE);
        scene.update(5f); // 被钳到 0.1s
        float expected = (0.1f / 0.9f) * (0.1f / 0.9f);
        assertEquals(expected, scene.backgroundOpacity(ConnectionScene.BG_FREE), 2e-3f);
        float before = scene.backgroundOpacity(ConnectionScene.BG_FREE);
        scene.update(-1f);
        scene.update(0f);
        assertEquals(before, scene.backgroundOpacity(ConnectionScene.BG_FREE), 1e-6f);
        advance(scene, 16); // 再 0.8s → 满 0.9s
        assertEquals(1f, scene.backgroundOpacity(ConnectionScene.BG_FREE), EPS);
    }

    @Test
    public void touchFlashUsesScrollAndScale() {
        ConnectionScene scene = new ConnectionScene();
        scene.resize(1080, 2400);
        scene.setOffset(1f);
        float scale = scene.scale();
        int ring = 8;
        float screenX = (scene.ringCenterX(ring) + scene.containerX()) * scale;
        float screenY = scene.ringCenterY(ring) * scale;
        scene.touchDown(screenX, screenY);
        advance(scene, 7); // 0.35s：脉冲中点压到 0.9
        assertEquals(0.9f, scene.ringFlash(ring), 0.005f);
        assertEquals(1f, scene.ringFlash(0), EPS);
        advance(scene, 8); // 满 0.7s 后回到 1
        assertEquals(1f, scene.ringFlash(ring), EPS);

        scene.touchUp();
        assertEquals(-100f, scene.touchX(), EPS);
        assertEquals(-100f, scene.touchY(), EPS);
    }

    @Test
    public void draggingIntoRingTriggersFlash() {
        ConnectionScene scene = new ConnectionScene();
        scene.resize(480, 800);
        scene.setOffset(1f);
        scene.touchDown(0f, 0f);
        scene.update(0.2f);
        for (int i = 0; i < ConnectionScene.RING_COUNT; i++) {
            assertEquals(1f, scene.ringFlash(i), EPS);
        }
        int ring = 7;
        float screenX = scene.ringCenterX(ring) + scene.containerX();
        float screenY = scene.ringCenterY(ring);
        scene.touchMove(screenX, screenY, 5000L);
        scene.update(0.1f);
        assertTrue(scene.ringFlash(ring) < 0.99f);
        assertEquals(1f, scene.ringFlash(8), EPS);
    }

    @Test
    public void swipeTriggersWobbleAnimation() {
        ConnectionScene scene = new ConnectionScene();
        scene.resize(480, 800);
        scene.touchDown(100f, 400f);
        scene.touchMove(150f, 400f, 500L);
        assertFalse(scene.isSwipeActive());
        assertEquals(0f, scene.circleOffset(), EPS);

        scene.touchMove(201f, 400f, 600L);
        assertTrue(scene.isSwipeActive());
        assertEquals(6f, scene.circleOffset(), 0.05f); // (sin0 + 0.2) * 30

        advance(scene, 30); // 1.5s：ease-in 半程，degree=90，amplitude=22.5
        assertEquals(27f, scene.circleOffset(), 0.2f);
        advance(scene, 31); // 满 3s：回到 0
        assertFalse(scene.isSwipeActive());
        assertEquals(0f, scene.circleOffset(), EPS);

        // 左滑：degree 取负，offset 在 1.5s 时为 (sin(-90)+0.2)*22.5。
        scene.touchDown(300f, 400f);
        scene.touchMove(199f, 400f, 200L);
        assertTrue(scene.isSwipeActive());
        advance(scene, 30);
        assertEquals(-18f, scene.circleOffset(), 0.2f);
        advance(scene, 31);
        assertEquals(0f, scene.circleOffset(), EPS);

        // 超过 1 秒的手势不触发滑动。
        ConnectionScene slow = new ConnectionScene();
        slow.resize(480, 800);
        slow.touchDown(100f, 400f);
        slow.touchMove(300f, 400f, 1200L);
        assertFalse(slow.isSwipeActive());
        assertEquals(0f, slow.circleOffset(), EPS);
    }

    @Test
    public void floatingSwingUses15SecondCycle() {
        ConnectionScene scene = new ConnectionScene();
        scene.resize(480, 800);
        float baseX = scene.ringCenterX(0);
        // 15s 周期：3.75s 时 degreeRight=90°、degreeLeft=-90°。
        advance(scene, 75); // 3.75s
        // ring0 用 xL 与 yR：xL=cos(-90)+0.2=0.2，yR=sin(90)+0.2=1.2。
        assertEquals(0.1875f * 480f + 40f * 0.2f, scene.ringCenterX(0), 0.05f);
        assertEquals(0.3125f * 800f + 40f * 1.2f, scene.ringCenterY(0), 0.05f);
        assertTrue(baseX != scene.ringCenterX(0));
        advance(scene, 225); // 满 15s 回到起点
        assertEquals(baseX, scene.ringCenterX(0), 0.05f);
    }
}
