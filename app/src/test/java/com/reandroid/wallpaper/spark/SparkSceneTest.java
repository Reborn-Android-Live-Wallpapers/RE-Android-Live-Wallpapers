package com.reandroid.wallpaper.spark;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Sparks 纯逻辑测试：60 秒时间线、爆炸窗口/坐标、现代宽高比 y 缩放与图集帧映射。 */
public class SparkSceneTest {

    private static final float EPS = 1e-3f;

    private static final float PI = SparkScene.CLOCK_MAX;

    private static long advance(SparkScene scene, long nowMs, long durationMs) {
        long end = nowMs + durationMs;
        while (nowMs < end) {
            long step = Math.min(100L, end - nowMs);
            nowMs += step;
            scene.update(nowMs);
        }
        return nowMs;
    }

    private static float[] project(float[] m, float x, float y, float z) {
        float cx = m[0] * x + m[4] * y + m[8] * z + m[12];
        float cy = m[1] * x + m[5] * y + m[9] * z + m[13];
        float cw = m[3] * x + m[7] * y + m[11] * z + m[15];
        return new float[] {cx / cw, cy / cw};
    }

    private static float designY(SparkScene scene, int plane, float localX, float localY) {
        float[] ndc = project(scene.planeMvp(plane), localX, localY, 0f);
        return (1f - ndc[1]) * 0.5f * scene.designHeight();
    }

    // ==================== 60 秒时间线与平面帧值 ====================

    @Test
    public void planeFramesFollowBriefTimeline() {
        // p1 begin 0：起点帧 1，2.8s 结束回到 66。
        assertEquals(1, SparkScene.planeFrameAt(0f, 0));
        assertEquals(34, SparkScene.planeFrameAt(1.4f, 0));
        assertEquals(66, SparkScene.planeFrameAt(2.8f, 0));
        // p2 begin 1.8。
        assertEquals(66, SparkScene.planeFrameAt(0f, 1));
        assertEquals(1, SparkScene.planeFrameAt(1.8f, 1));
        // p5 begin 8 与 11.4：11.4 会重启动画，11.6s 时应是 11.4 后的第 6 帧而不是旧动画。
        assertEquals(6, SparkScene.planeFrameAt(11.6f, 4));
        // 间隙保持 66：p1 在 5s 无动画。
        assertEquals(66, SparkScene.planeFrameAt(5f, 0));
        // p8 begin 3。
        assertEquals(1, SparkScene.planeFrameAt(3f, 7));
        // p10 begin 4 与 8。
        assertEquals(1, SparkScene.planeFrameAt(8f, 9));
        // p4 的 begin 58 跨过 60s 边界，但在周期内 2.8s 结束。
        assertEquals(66, SparkScene.planeFrameAt(58f - 0.01f, 3));
        assertEquals(1, SparkScene.planeFrameAt(58f, 3));
    }

    @Test
    public void overlappingBeginsRestartFromLatest() {
        // p9 begin 26 与 28：28.5s 以 begin=28 计算。
        assertEquals(13, SparkScene.planeFrameAt(28.5f, 8));
        // p11 begin 27 与 29：29.5s 以 begin=29 计算。
        assertEquals(13, SparkScene.planeFrameAt(29.5f, 10));
    }

    @Test
    public void planeFramesRoundLinearlyToOneToSixtySix() {
        for (int i = 0; i < SparkScene.PLANE_COUNT; i++) {
            float begin = SparkScene.PLANE_BEGINS[i][0];
            assertEquals("plane " + i + " start", 1, SparkScene.planeFrameAt(begin, i));
            float end = begin + SparkScene.PLANE_ANIM_DURATION - 0.001f;
            assertEquals("plane " + i + " near end", 66, SparkScene.planeFrameAt(end, i));
            int prev = 0;
            for (int step = 0; step <= 28; step++) {
                float t = begin + step * 0.1f;
                int frame = SparkScene.planeFrameAt(t, i);
                assertTrue("frame range", frame >= 1 && frame <= 66);
                assertTrue("monotonic", frame >= prev);
                prev = frame;
            }
        }
    }

    @Test
    public void clockAdvancesLinearlyAndLoopsAtSixtySeconds() {
        SparkScene scene = new SparkScene();
        scene.resize(480, 800);
        scene.update(0L);
        assertEquals(0f, scene.clock(), 1e-6f);
        assertEquals(1, scene.planeFrame(0));
        assertEquals(66, scene.planeFrame(1));

        long now = advance(scene, 0L, 15000L);
        assertEquals(PI * 15f / 60f, scene.clock(), 5e-4f);
        // p6 begin 13，15s 时 progress=2/2.8，帧号 1+65*(5/7)=47.43 → 47。
        assertEquals(47, scene.planeFrame(5));

        now = advance(scene, now, 15000L);
        assertEquals(PI * 0.5f, scene.clock(), 5e-4f);
        // p5 begin 29，30s 时 progress=1/2.8，帧号 24.2 → 24。
        assertEquals(24, scene.planeFrame(4));

        now = advance(scene, now, 30000L);
        assertEquals(0f, scene.clock(), 5e-3f);
        // 60s 后从头循环：p1 在 0s 再次从帧 1 开始。
        assertEquals(1, scene.planeFrame(0));
        assertEquals(66, scene.planeFrame(1));
    }

    @Test
    public void largeFrameGapIsClamped() {
        SparkScene scene = new SparkScene();
        scene.update(0L);
        scene.update(10_000L);
        assertEquals(PI * SparkScene.MAX_DT / SparkScene.LOOP_SECONDS, scene.clock(), 1e-5f);
    }

    // ==================== 爆炸事件 ====================

    @Test
    public void explosionWindowsPortrait() {
        SparkScene scene = new SparkScene();
        scene.resize(480, 800);
        scene.update(0L);

        advance(scene, 0L, 2200L);
        assertFalse("2.2s 尚未开始", scene.explosionActive());
        assertEquals(0f, scene.explosionOpacity(), 1e-6f);

        long now = advance(scene, 2200L, 100L); // 2.3s：碰撞开始。
        assertTrue("2.3s 开始", scene.explosionActive());
        assertEquals(80f, scene.explosionRz(), EPS);
        assertEquals(420f, scene.explosionTx(), 0.05f);
        assertEquals(120f, scene.explosionTy(), 0.05f);
        assertEquals(1f, scene.explosionOpacity(), EPS);
        assertEquals(0, scene.explosionFrame());

        now = advance(scene, now, 350L); // 2.65s：中点。
        assertEquals(405f, scene.explosionTx(), 0.05f);
        assertEquals(110f, scene.explosionTy(), 0.05f);
        assertEquals(1f, scene.explosionOpacity(), EPS);
        assertEquals(7, scene.explosionFrame()); // floor(15 * 0.5)

        now = advance(scene, now, 175L); // 2.825s：progress=0.75 仍不透明。
        assertEquals(1f, scene.explosionOpacity(), 0.01f);
        assertEquals(11, scene.explosionFrame()); // floor(15 * 0.75) = 11

        now = advance(scene, now, 87L); // 2.912s：末 25% 淡出中。
        assertTrue(scene.explosionActive());
        assertEquals(0.5f, scene.explosionOpacity(), 0.01f);
        assertEquals(13, scene.explosionFrame());

        advance(scene, now, 88L); // 3.0s：窗口结束。
        assertFalse("3.0s 结束", scene.explosionActive());
        assertEquals(0f, scene.explosionOpacity(), 1e-6f);
    }

    @Test
    public void explosionCoordinatesMatchBothOrientations() {
        // 竖屏 12.2s：tx 660→540，ty 510→490。
        SparkScene portrait = new SparkScene();
        portrait.resize(480, 800);
        portrait.update(0L);
        long now = advance(portrait, 0L, 12200L);
        assertTrue(portrait.explosionActive());
        assertEquals(130f, portrait.explosionRz(), EPS);
        assertEquals(660f, portrait.explosionTx(), 0.1f);
        assertEquals(510f, portrait.explosionTy(), 0.1f);
        advance(portrait, now, 350L);
        assertEquals(600f, portrait.explosionTx(), 0.1f);
        assertEquals(500f, portrait.explosionTy(), 0.1f);

        // 横屏 12.2s：tx 655→645，ty 490→480。
        SparkScene landscape = new SparkScene();
        landscape.resize(800, 480);
        landscape.update(0L);
        now = advance(landscape, 0L, 12550L);
        assertTrue(landscape.explosionActive());
        assertEquals(130f, landscape.explosionRz(), EPS);
        assertEquals(650f, landscape.explosionTx(), 0.1f);
        assertEquals(485f, landscape.explosionTy(), 0.1f);

        // 25.4s（横屏）：920→910 / 160→155。
        SparkScene late = new SparkScene();
        late.resize(800, 480);
        late.update(0L);
        advance(late, 0L, 25400L);
        assertTrue(late.explosionActive());
        assertEquals(920f, late.explosionTx(), 0.1f);
        assertEquals(160f, late.explosionTy(), 0.1f);

        // 25.4s（竖屏）：790→770 / 210→210。
        SparkScene latePortrait = new SparkScene();
        latePortrait.resize(480, 800);
        latePortrait.update(0L);
        advance(latePortrait, 0L, 25400L);
        assertTrue(latePortrait.explosionActive());
        assertEquals(790f, latePortrait.explosionTx(), 0.1f);
        assertEquals(210f, latePortrait.explosionTy(), 0.1f);

        // 45.2s（横屏）：825→815 / 490→490。
        SparkScene last = new SparkScene();
        last.resize(800, 480);
        last.update(0L);
        advance(last, 0L, 45200L);
        assertTrue(last.explosionActive());
        assertEquals(130f, last.explosionRz(), EPS);
        assertEquals(825f, last.explosionTx(), 0.1f);
        assertEquals(490f, last.explosionTy(), 0.1f);

        // 45.2s（竖屏）：700→700 / 500→500。
        SparkScene lastPortrait = new SparkScene();
        lastPortrait.resize(480, 800);
        lastPortrait.update(0L);
        advance(lastPortrait, 0L, 45200L);
        assertTrue(lastPortrait.explosionActive());
        assertEquals(700f, lastPortrait.explosionTx(), 0.1f);
        assertEquals(500f, lastPortrait.explosionTy(), 0.1f);
    }

    @Test
    public void explosionBetweenEventsIsInactive() {
        SparkScene scene = new SparkScene();
        scene.update(0L);
        advance(scene, 0L, 5000L);
        assertFalse(scene.explosionActive());
        assertEquals(0f, scene.explosionOpacity(), 1e-6f);
        assertEquals(SparkScene.EXPLOSION_DEFAULT_TX, scene.explosionTx(), EPS);
        assertEquals(SparkScene.EXPLOSION_DEFAULT_TY, scene.explosionTy(), EPS);
        assertEquals(SparkScene.EXPLOSION_DEFAULT_RZ, scene.explosionRz(), EPS);
    }

    // ==================== 现代宽高比与滚动 ====================

    @Test
    public void modernAspectRatiosScaleYButKeepCanvasWidth() {
        int[][] sizes = {
            {480, 800},
            {1080, 1920},
            {1080, 2340},
            {1080, 2400},
            {2400, 1080},
            {2520, 1080},
            {1024, 768},
        };
        for (int[] size : sizes) {
            int w = size[0];
            int h = size[1];
            boolean landscape = w > h;
            float dw = landscape ? 800f : 480f;
            float baseH = landscape ? 480f : 800f;
            float dh = dw * h / w;
            float kY = dh / baseH;

            SparkScene scene = new SparkScene();
            scene.resize(w, h);
            assertEquals(landscape, scene.isLandscape());
            assertEquals(dw, scene.designWidth(), EPS);
            assertEquals(dh, scene.designHeight(), 1e-2f);
            assertEquals(kY, scene.kY(), 1e-4f);
            assertEquals(w / dw, scene.scalePx(), 1e-4f);
            assertEquals(landscape ? 1200f : 960f, scene.virtualWidth(), EPS);
            assertEquals(landscape ? 1200f : 960f, scene.viewportWidth(), EPS);
            assertEquals((landscape ? 900f : 800f) * kY, scene.viewportHeight(), 1e-2f);
            assertEquals(landscape ? -75f * kY : 0f, scene.viewportY(), 1e-3f);
            assertEquals(landscape ? 1200f : 960f, scene.backgroundWidth(), EPS);
            assertEquals((landscape ? 600f : 800f) * kY, scene.backgroundHeight(), 1e-2f);
            assertEquals(800f * kY, scene.planeHeight(), 1e-2f);
            assertEquals(650f * kY, scene.planeTy(1), 1e-2f);

            // 背景与视口覆盖整个屏幕设计高度。
            assertTrue(scene.backgroundHeight() >= scene.designHeight() - EPS);
            assertTrue(scene.viewportY() <= EPS);
            assertTrue(scene.viewportY() + scene.viewportHeight() >= scene.designHeight() - 1e-2f);

            // 滚动：竖屏 -xOffset*480，横屏 -xOffset*400。
            scene.setOffset(0.5f);
            assertEquals(landscape ? -200f : -240f, scene.scrollOffset(), EPS);
            scene.setOffset(1f);
            assertEquals(landscape ? -400f : -480f, scene.scrollOffset(), EPS);
            scene.setOffset(0f);
            assertEquals(0f, scene.scrollOffset(), EPS);
        }
    }

    @Test
    public void portraitVerticalLayoutScalesByKY() {
        SparkScene base = new SparkScene();
        base.resize(480, 800);
        SparkScene modern = new SparkScene();
        modern.resize(1080, 2400);
        float kY = modern.kY();
        assertEquals(4f / 3f, kY, 1e-4f);

        // 同一平面顶点在设计坐标里的纵向位置按 kY 放大。
        for (int plane = 0; plane < SparkScene.PLANE_COUNT; plane++) {
            float baseTop = designY(base, plane, 0f, -400f);
            float baseBottom = designY(base, plane, 0f, 400f);
            float modernTop = designY(modern, plane, 0f, -400f);
            float modernBottom = designY(modern, plane, 0f, 400f);
            assertEquals(plane + " top", baseTop * kY, modernTop, 0.05f);
            assertEquals(plane + " bottom", baseBottom * kY, modernBottom, 0.05f);
            assertTrue(plane + " height", Math.abs(baseBottom - baseTop) > 1f);
            assertTrue(plane + " height", Math.abs(modernBottom - modernTop) > 1f);
        }
    }

    @Test
    public void landscapeVerticalLayoutScalesByKY() {
        SparkScene base = new SparkScene();
        base.resize(800, 480);
        SparkScene modern = new SparkScene();
        modern.resize(2400, 1080);
        float kY = modern.kY();
        assertEquals(0.75f, kY, 1e-4f);
        assertEquals(360f, modern.designHeight(), 1e-2f);

        for (int plane = 0; plane < SparkScene.PLANE_COUNT; plane++) {
            float baseTop = designY(base, plane, 0f, -400f);
            float baseBottom = designY(base, plane, 0f, 400f);
            float modernTop = designY(modern, plane, 0f, -400f);
            float modernBottom = designY(modern, plane, 0f, 400f);
            assertEquals(plane + " top", baseTop * kY, modernTop, 0.05f);
            assertEquals(plane + " bottom", baseBottom * kY, modernBottom, 0.05f);
        }
    }

    @Test
    public void flipMovesPlaneToOppositeVerticalGroup() {
        SparkScene scene = new SparkScene();
        scene.resize(480, 800);
        // p3 (index 2) sy=1 ty=0，p2 (index 1) sy=-1 ty=650。
        float p3Center = designY(scene, 2, 0f, 0f);
        float p2Center = designY(scene, 1, 0f, 0f);
        assertTrue("flipped plane lower", p2Center > p3Center + 200f);
        // sy=-1 交换纹理上下：局部 y=-400（v=0）在屏幕下方。
        float flippedTop = designY(scene, 1, 0f, -400f);
        float flippedBottom = designY(scene, 1, 0f, 400f);
        assertTrue(flippedTop > flippedBottom);

        float normalTop = designY(scene, 2, 0f, -400f);
        float normalBottom = designY(scene, 2, 0f, 400f);
        assertTrue(normalTop < normalBottom);
    }

    @Test
    public void backgroundCoversScreenAtEveryScrollPosition() {
        SparkScene scene = new SparkScene();
        scene.resize(1080, 2400);
        float[] mvp = new float[16];
        float dw = scene.designWidth();
        float dh = scene.designHeight();
        float[] offsets = {0f, 0.25f, 0.5f, 0.75f, 1f};
        for (float offset : offsets) {
            scene.setOffset(offset);
            scene.writeBackgroundMvp(mvp);
            float[] leftTop = project(mvp, 0f, 0f, 0f);
            float[] rightBottom =
                    project(mvp, scene.backgroundWidth(), scene.backgroundHeight(), 0f);
            float leftDesign = (leftTop[0] + 1f) * 0.5f * dw;
            float rightDesign = (rightBottom[0] + 1f) * 0.5f * dw;
            float topDesign = (1f - leftTop[1]) * 0.5f * dh;
            float bottomDesign = (1f - rightBottom[1]) * 0.5f * dh;
            assertTrue("left covers at " + offset, leftDesign <= 1e-2f);
            assertTrue("right covers at " + offset, rightDesign >= dw - 1e-2f);
            assertTrue("top covers at " + offset, topDesign <= 1e-2f);
            assertTrue("bottom covers at " + offset, bottomDesign >= dh - 1e-2f);
        }
    }

    @Test
    public void explosionTransformScalesTyAndRotatesAroundTopLeft() {
        SparkScene scene = new SparkScene();
        scene.resize(1080, 2400);
        scene.update(0L);
        advance(scene, 0L, 2650L); // 2.3s + 0.35s，progress=0.5
        float kY = scene.kY();
        assertEquals(405f, scene.explosionTx(), 0.1f);
        assertEquals(110f * kY, scene.explosionTy(), 0.1f);

        float[] mvp = new float[16];
        scene.writeExplosionMvp(mvp);
        float dw = scene.designWidth();
        float dh = scene.designHeight();
        float c = (float) Math.cos(Math.toRadians(80f));
        float s = (float) Math.sin(Math.toRadians(80f));
        float originX = -15f + scene.explosionTx();
        float originY = -15f * kY + scene.explosionTy();

        float[] topLeft = project(mvp, 0f, 0f, 0f);
        assertEquals(originX, (topLeft[0] + 1f) * 0.5f * dw, 0.05f);
        assertEquals(originY, (1f - topLeft[1]) * 0.5f * dh, 0.05f);

        float[] rotatedCorner = project(mvp, SparkScene.EXPLOSION_SIZE, 0f, 0f);
        assertEquals(
                originX + SparkScene.EXPLOSION_SIZE * c,
                (rotatedCorner[0] + 1f) * 0.5f * dw,
                0.05f);
        assertEquals(
                originY + SparkScene.EXPLOSION_SIZE * s,
                (1f - rotatedCorner[1]) * 0.5f * dh,
                0.05f);
    }

    @Test
    public void planeColorsMatchBriefTable() {
        SparkScene scene = new SparkScene();
        int[] expectedRgb = {
            0x00ff04, 0x55ff06, 0x30ff08, 0xbbff08, 0x99ff06, 0x22ff04, 0x11ff06, 0x77ff08,
            0x103006, 0x30300a, 0x503006,
        };
        float[] expectedTx = {
            -400f, 200f, -200f, 400f, 0f, 500f, 200f, 700f, 200f, -100f, 600f,
        };
        float[] expectedSy = {1f, -1f, 1f, -1f, 1f, -1f, 1f, -1f, -1f, 1f, -1f};
        for (int i = 0; i < SparkScene.PLANE_COUNT; i++) {
            SparkScene.Plane p = scene.plane(i);
            assertEquals("rgb " + i, expectedRgb[i], p.rgb);
            assertEquals("tx " + i, expectedTx[i], p.tx, EPS);
            assertEquals("sy " + i, expectedSy[i], p.sy, EPS);
            assertEquals(
                    "ty " + i,
                    i == 1 || i == 3 || i == 5 || i == 7 || i == 8 || i == 10 ? 650f : 0f,
                    p.ty,
                    EPS);
            assertEquals("g " + i, ((expectedRgb[i] >> 8) & 0xFF) / 255f, p.colorG, 1e-5f);
            assertEquals("r " + i, ((expectedRgb[i] >> 16) & 0xFF) / 255f, p.colorR, 1e-5f);
            assertEquals("b " + i, (expectedRgb[i] & 0xFF) / 255f, p.colorB, 1e-5f);
        }
    }

    // ==================== 图集帧索引映射 ====================

    @Test
    public void lineAtlasIndexMapping() {
        assertEquals(0, SparkScene.lineAtlasColumn(1));
        assertEquals(0, SparkScene.lineAtlasRow(1));
        assertEquals(10, SparkScene.lineAtlasColumn(11));
        assertEquals(0, SparkScene.lineAtlasRow(11));
        assertEquals(0, SparkScene.lineAtlasColumn(12));
        assertEquals(1, SparkScene.lineAtlasRow(12));
        assertEquals(10, SparkScene.lineAtlasColumn(66));
        assertEquals(5, SparkScene.lineAtlasRow(66));

        float[] uv = new float[4];
        for (int frame = 1; frame <= 66; frame++) {
            int col = (frame - 1) % 11;
            int row = (frame - 1) / 11;
            assertEquals(col, SparkScene.lineAtlasColumn(frame));
            assertEquals(row, SparkScene.lineAtlasRow(frame));
            SparkScene.lineFrameUvRect(frame, uv);
            assertEquals(col / 11f, uv[0], 1e-6f);
            assertEquals(row / 6f, uv[1], 1e-6f);
            assertEquals(1f / 11f, uv[2], 1e-6f);
            assertEquals(1f / 6f, uv[3], 1e-6f);
        }
        SparkScene.lineFrameUvRect(66, uv);
        assertEquals(10f / 11f, uv[0], 1e-6f);
        assertEquals(5f / 6f, uv[1], 1e-6f);
        assertEquals(1f, uv[0] + uv[2], 1e-6f);
        assertEquals(1f, uv[1] + uv[3], 1e-6f);
    }

    @Test
    public void explosionAtlasIndexMappingIsColumnMajor() {
        // 列 = n/4，行 = n%4（列优先，不是行优先）。
        assertEquals(0, SparkScene.explosionCellX(0));
        assertEquals(0, SparkScene.explosionCellY(0));
        assertEquals(0, SparkScene.explosionCellX(1));
        assertEquals(210, SparkScene.explosionCellY(1));
        assertEquals(210, SparkScene.explosionCellX(4));
        assertEquals(0, SparkScene.explosionCellY(4));
        assertEquals(630, SparkScene.explosionCellX(15));
        assertEquals(630, SparkScene.explosionCellY(15));

        float[] uv = new float[4];
        for (int frame = 0; frame < 16; frame++) {
            int col = frame / 4;
            int row = frame % 4;
            assertEquals(210 * col, SparkScene.explosionCellX(frame));
            assertEquals(210 * row, SparkScene.explosionCellY(frame));
            SparkScene.explosionUvRect(frame, uv);
            assertEquals(col * 210f / 840f, uv[0], 1e-6f);
            assertEquals(row * 210f / 840f, uv[1], 1e-6f);
            assertEquals(0.25f, uv[2], 1e-6f);
            assertEquals(0.25f, uv[3], 1e-6f);
        }
    }
}
