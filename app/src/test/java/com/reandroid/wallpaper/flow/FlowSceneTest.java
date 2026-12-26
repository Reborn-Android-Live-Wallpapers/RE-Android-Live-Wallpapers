package com.reandroid.wallpaper.flow;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Random;

/** Flow 场景的纯逻辑测试：时钟、xLag、3D 布局/现代宽高比适配、触摸粒子。 */
public class FlowSceneTest {

    private static FlowScene newScene() {
        return new FlowScene(new Random(1234L));
    }

    // ==================== 时间循环 ====================

    @Test
    public void clockAdvancesLinearlyAndWrapsAt600Seconds() {
        FlowScene scene = newScene();
        scene.resize(480, 800);
        scene.update(0L);

        for (int i = 0; i < 20; i++) {
            scene.update((i + 1) * 50L);
        }
        assertEquals(62.8f / 600f, scene.clock(), 1e-4f);

        // 到 300 秒应为半程
        for (int i = 20; i < 6000; i++) {
            scene.update((i + 1) * 50L);
        }
        assertEquals(31.4f, scene.clock(), 1e-3f);

        // 到 605 秒：600 秒整处已回绕，多出的 5 秒对应 0.5233
        for (int i = 6000; i < 12100; i++) {
            scene.update((i + 1) * 50L);
        }
        assertEquals(62.8f * 5f / 600f, scene.clock(), 0.02f);
        assertTrue(scene.clock() >= 0f && scene.clock() < FlowScene.CLOCK_MAX);
    }

    @Test
    public void clockClampsLargeFrameGap() {
        FlowScene scene = newScene();
        scene.update(0L);
        scene.update(10_000L);
        assertEquals(
                FlowScene.CLOCK_MAX * FlowScene.MAX_DT / FlowScene.CLOCK_PERIOD_SECONDS,
                scene.clock(),
                1e-5f);
    }

    // ==================== xLag 一阶低通 ====================

    @Test
    public void xLagMatches33msDiscreteFilter() {
        FlowScene scene = newScene();
        scene.setOffset(0f);
        // 构造时 xLag 初值为 0.5（参考实现 m_xLag.xml）；start() 才会对齐到 xOffset。
        scene.update(0L);
        scene.update(33L);
        assertEquals(0.5f * 0.95f, scene.xLag(), 1e-4f);
        assertEquals(-0.5f * 0.95f, scene.shaderLag(), 1e-4f);

        scene.update(66L);
        assertEquals(0.5f * 0.95f * 0.95f, scene.xLag(), 1e-4f);

        // 一步 66ms 与两步 33ms 等价
        FlowScene twoStep = newScene();
        twoStep.setOffset(0f);
        twoStep.update(0L);
        twoStep.update(66L);
        assertEquals(twoStep.xLag(), scene.xLag(), 1e-4f);
    }

    @Test
    public void startSeedsXLagToCurrentOffset() {
        FlowScene scene = newScene();
        scene.setOffset(0.7f);
        scene.start();
        assertEquals(0.7f, scene.xLag(), 1e-5f);
        assertEquals(0f, scene.shaderLag(), 1e-5f);

        scene.setOffset(0.2f);
        assertEquals(-0.5f, scene.shaderLag(), 1e-5f);
        scene.update(0L);
        scene.update(33L);
        assertEquals(0.7f + (0.2f - 0.7f) * 0.05f, scene.xLag(), 1e-4f);
        assertEquals(0.2f - scene.xLag(), scene.shaderLag(), 1e-5f);
    }

    @Test
    public void xLagConvergesToOffset() {
        FlowScene scene = newScene();
        scene.setOffset(0f);
        scene.start();
        scene.setOffset(1f);
        scene.update(0L);
        for (int i = 1; i <= 300; i++) {
            scene.update(i * 33L);
        }
        assertEquals(1f, scene.xLag(), 1e-3f);
        assertEquals(0f, scene.shaderLag(), 1e-3f);

        // 长时间跨度也按真实 dt 推进，而不是固定 33ms 步长
        FlowScene fast = newScene();
        fast.setOffset(0f);
        fast.setOffset(1f);
        fast.update(0L);
        for (int i = 1; i <= 100; i++) {
            fast.update(i * 100L);
        }
        assertEquals(1f, fast.xLag(), 1e-3f);
    }

    // ==================== 现代宽高比适配与平面布局 ====================

    private static void assertLayout(
            FlowScene scene,
            int width,
            int height,
            boolean landscape,
            float expectDw,
            float expectDh,
            float expectKy,
            float expectScale) {
        scene.resize(width, height);
        assertEquals(landscape ? 8 : 4, scene.planeCount());
        assertEquals(expectDw, scene.designWidth(), 1e-4f);
        assertEquals(expectDh, scene.designHeight(), 1e-3f);
        assertEquals(expectKy, scene.kY(), 1e-4f);
        assertEquals(expectScale, scene.scalePx(), 1e-4f);
        assertEquals(width, Math.round(scene.designWidth() * scene.scalePx()));

        for (int i = 0; i < scene.planeCount(); i++) {
            FlowScene.Plane plane = scene.plane(i);
            float[] matrix = scene.modelMatrix(i);
            // 局部原点的世界坐标：水平/深度不变，纵向乘 kY
            assertEquals(plane.outerTx + plane.tx, matrix[12], 1e-3f);
            assertEquals((337f + plane.outerTy + plane.ty) * expectKy, matrix[13], 1e-2f);
            assertEquals(-800f + plane.outerTz + plane.tz, matrix[14], 1e-3f);
            assertEquals((float) Math.cos(plane.rz), matrix[0], 1e-4f);
            assertEquals((float) Math.sin(plane.rz) * expectKy, matrix[1], 1e-4f);
            assertTrue("高度应覆盖纵向", plane.height * expectKy > 0f);
        }
    }

    @Test
    public void layoutAdaptsToModernAspectRatios() {
        FlowScene scene = newScene();

        assertLayout(scene, 480, 800, false, 480f, 800f, 1f, 1f);
        assertLayout(scene, 1080, 1920, false, 480f, 853.3333f, 1.0666667f, 2.25f);
        assertLayout(scene, 1080, 2400, false, 480f, 1066.6667f, 1.3333334f, 2.25f);
        assertLayout(scene, 2400, 1080, true, 800f, 360f, 0.75f, 3f);
        assertLayout(scene, 2520, 1080, true, 800f, 342.85715f, 0.71428573f, 3.15f);
        assertLayout(scene, 1536, 2048, false, 480f, 640f, 0.8f, 3.2f);
    }

    @Test
    public void orientationUsesWidthGreaterThanHeight() {
        FlowScene scene = newScene();
        scene.resize(1080, 2400);
        scene.setOffset(0f);
        assertEquals(4, scene.planeCount());
        scene.resize(2400, 1080);
        assertEquals(8, scene.planeCount());
        // 横竖屏切换后模型矩阵立刻按新方向重建
        assertEquals(0.75f, scene.kY(), 1e-4f);
    }

    @Test
    public void offsetTranslatesAllPlanesHorizontallyByDesignWidth() {
        FlowScene scene = newScene();
        scene.resize(480, 800);
        scene.setOffset(0f);
        float baseX = scene.modelMatrix(0)[12];
        assertEquals(20f + 165f, baseX, 1e-3f);

        scene.setOffset(0.25f);
        assertEquals(baseX - 0.25f * 480f, scene.modelMatrix(0)[12], 1e-3f);
        // 纵向与深度不受横向滚动影响
        assertEquals((337f - 75f), scene.modelMatrix(0)[13], 1e-3f);
        assertEquals(-800f - 120f, scene.modelMatrix(0)[14], 1e-3f);

        scene.resize(2400, 1080);
        scene.setOffset(0.5f);
        assertEquals(-0.5f * 800f - 35f - 85f, scene.modelMatrix(0)[12], 1e-3f);
    }

    @Test
    public void modernPortraitKeepsOriginalRibbonProjection() {
        FlowScene scene = newScene();
        scene.resize(480, 800);
        FlowScene.Plane plane = scene.plane(0);
        float[][] base = {
            projectVertex(scene, 0, 0f, 0f), projectVertex(scene, 0, plane.width, plane.height)
        };

        scene.resize(1080, 2400);
        assertArrayEquals(base[0], projectVertex(scene, 0, 0f, 0f), 1e-5f);
        assertArrayEquals(base[1], projectVertex(scene, 0, plane.width, plane.height), 1e-5f);
    }

    private static float[] projectVertex(FlowScene scene, int plane, float x, float y) {
        float[] model = scene.modelMatrix(plane);
        float worldX = model[0] * x + model[4] * y + model[12];
        float worldY = model[1] * x + model[5] * y + model[13];
        float worldZ = model[2] * x + model[6] * y + model[14];
        float[] p = scene.projection();
        float w = clipW(p, worldX, worldY, worldZ);
        return new float[] {
            clipX(p, worldX, worldY, worldZ) / w, clipY(p, worldX, worldY, worldZ) / w
        };
    }

    @Test
    public void planeTransformsMatchReferenceTml() {
        FlowScene scene = newScene();
        scene.resize(480, 800);
        scene.setOffset(0f);

        // 竖屏 P2：外层 (20,-180,50) + 平面 (525,40,0) → 原点 (545,197,-750)
        float[] p2 = scene.modelMatrix(1);
        assertEquals(545f, p2[12], 1e-3f);
        assertEquals(197f, p2[13], 1e-3f);
        assertEquals(-750f, p2[14], 1e-3f);
        // 竖屏 P1 的 rz=0.5：局部 y 轴在屏幕上是 (-sin, cos)
        float[] p1 = scene.modelMatrix(0);
        assertEquals(-(float) Math.sin(0.5f), p1[4], 1e-4f);
        assertEquals((float) Math.cos(0.5f), p1[5], 1e-4f);

        scene.resize(2400, 1080);
        // 横屏 P6：small_plane_trans (320,-130,200) + 平面 (525,70,0)
        float[] p6 = scene.modelMatrix(5);
        assertEquals(845f, p6[12], 1e-3f);
        assertEquals(277f * 0.75f, p6[13], 1e-3f);
        assertEquals(-600f, p6[14], 1e-3f);
        // 横屏 P2 额外带 rx=-0.05
        float[] lp2 = scene.modelMatrix(1);
        assertEquals((float) Math.sin(-0.05f), lp2[6], 1e-4f);
    }

    @Test
    public void rippleColorsMapHexBytesToObjectColor() {
        FlowScene scene = newScene();
        scene.resize(480, 800);
        FlowScene.Plane p1 = scene.plane(0);
        assertEquals(84f / 255f, p1.rippleR, 1e-5f);
        assertEquals(17f / 255f, p1.rippleG, 1e-5f);
        assertEquals(137f / 255f, p1.rippleB, 1e-5f);
        assertEquals(350f, p1.width, 1e-5f);
        assertEquals(745f, p1.height, 1e-5f);
        assertEquals(40, p1.subdivideY);

        scene.resize(2400, 1080);
        FlowScene.Plane thin1 = scene.plane(1);
        assertEquals(172f / 255f, thin1.rippleR, 1e-5f);
        assertEquals(16f / 255f, thin1.rippleG, 1e-5f);
        assertEquals(136f / 255f, thin1.rippleB, 1e-5f);
        FlowScene.Plane thin2 = scene.plane(4);
        assertEquals(238f / 255f, thin2.rippleR, 1e-5f);
        FlowScene.Plane stretch = scene.plane(6);
        assertEquals(101f / 255f, stretch.rippleR, 1e-5f);
    }

    @Test
    public void projectionMapsDesignRectAndKeepsDepthPerspective() {
        FlowScene scene = newScene();
        scene.resize(480, 800);
        float[] p = scene.projection();

        // (0,0,0) 是视口左下角 → NDC (-1, -1)，(480,800,0) 是右上角 → (1, 1)
        assertEquals(-1f, clipX(p, 0f, 0f, 0f) / clipW(p, 0f, 0f, 0f), 1e-5f);
        assertEquals(-1f, clipY(p, 0f, 0f, 0f) / clipW(p, 0f, 0f, 0f), 1e-5f);
        assertEquals(1f, clipX(p, 480f, 800f, 0f) / clipW(p, 480f, 800f, 0f), 1e-5f);
        assertEquals(1f, clipY(p, 480f, 800f, 0f) / clipW(p, 480f, 800f, 0f), 1e-5f);

        // 屏幕中心在任意深度都映射到 NDC 中心
        assertEquals(0f, clipX(p, 240f, 400f, -800f) / clipW(p, 240f, 400f, -800f), 1e-5f);
        assertEquals(0f, clipY(p, 240f, 400f, -800f) / clipW(p, 240f, 400f, -800f), 1e-5f);

        // z=-800 处的平面相对 z=0 按 d0/(d0+800) 缩小
        float d0 = 400f / (float) Math.tan(FlowScene.FIELD_OF_VIEW * 0.5f);
        float scale = d0 / (d0 + 800f);
        float ndcX = clipX(p, 0f, 400f, -800f) / clipW(p, 0f, 400f, -800f);
        assertEquals(-scale, ndcX, 1e-4f);
    }

    private static float clipX(float[] p, float x, float y, float z) {
        return p[0] * x + p[4] * y + p[8] * z + p[12];
    }

    private static float clipY(float[] p, float x, float y, float z) {
        return p[1] * x + p[5] * y + p[9] * z + p[13];
    }

    private static float clipW(float[] p, float x, float y, float z) {
        return p[3] * x + p[7] * y + p[11] * z + p[15];
    }

    // ==================== 触摸粒子 ====================

    @Test
    public void particleAppearanceCurves() {
        assertEquals(0f, FlowScene.particleSizeScale(0f), 1e-6f);
        assertEquals(0.5f, FlowScene.particleSizeScale(0.05f), 1e-6f);
        assertEquals(1f, FlowScene.particleSizeScale(0.1f), 1e-6f);
        assertEquals(1f, FlowScene.particleSizeScale(5f), 1e-6f);

        assertEquals(0f, FlowScene.particleAlphaFor(0f, 1.1f), 1e-6f);
        assertEquals(0.125f, FlowScene.particleAlphaFor(0.05f, 1.1f), 1e-6f);
        assertEquals(0.25f, FlowScene.particleAlphaFor(0.1f, 1.1f), 1e-6f);
        assertEquals(0.25f, FlowScene.particleAlphaFor(0.5f, 1.1f), 1e-6f);
        // 最后 0.2s 线性淡出
        assertEquals(0.125f, FlowScene.particleAlphaFor(1.0f, 1.1f), 1e-6f);
        assertEquals(0f, FlowScene.particleAlphaFor(1.1f, 1.1f), 1e-6f);
    }

    @Test
    public void particlesSpawnOnlyWhileTouchingAndScaleWithWidth() {
        FlowScene scene = newScene();
        scene.resize(1080, 2400);
        scene.update(0L);
        scene.update(100L);
        assertEquals(0, scene.particleCount());

        scene.touchDown(500f, 1000f);
        scene.update(200L); // dt=0.1s → 105*0.1 = 10.5，生成 10 个
        assertEquals(10, scene.particleCount());
        float scale = scene.scalePx();
        assertEquals(2.25f, scale, 1e-4f);
        for (int i = 0; i < scene.particleCount(); i++) {
            assertEquals(500f, scene.particleX(i), 1e-4f);
            assertEquals(1000f, scene.particleY(i), 1e-4f);
            assertEquals(0f, scene.particleAge(i), 1e-5f);
            float speed = (float) Math.hypot(scene.particleVx(i), scene.particleVy(i));
            assertTrue("speed=" + speed, speed >= 10f * scale - 1e-3f);
            assertTrue("speed=" + speed, speed <= 70f * scale + 1e-3f);
            float life = scene.particleLife(i);
            assertTrue("life=" + life, life >= 0.98f - 1e-4f);
            assertTrue("life=" + life, life <= 1.22f + 1e-4f);
        }

        // 再走 50ms：老粒子年龄 0.05，尺寸/透明度处于 sizein/fadein 中点
        scene.update(250L);
        assertEquals(0.05f, scene.particleAge(0), 1e-4f);
        assertEquals(36f, scene.particleSize(0), 1e-2f); // 32 * 2.25 * 0.5
        assertEquals(0.125f, scene.particleAlpha(0), 1e-4f);
        assertTrue(scene.particleCount() > 10);
    }

    @Test
    public void releaseStopsSpawningAndParticlesExpire() {
        FlowScene scene = newScene();
        scene.resize(1080, 2400);
        scene.update(0L);
        scene.touchDown(300f, 600f);
        scene.update(100L);
        int spawned = scene.particleCount();
        assertEquals(10, spawned);

        scene.touchUp();
        assertFalse(scene.touchActive());
        assertEquals(-100f, scene.touchX(), 1e-5f);
        assertEquals(-100f, scene.touchY(), 1e-5f);

        // 0.5 秒内粒子还在，但不能再有新粒子
        for (int i = 1; i <= 10; i++) {
            scene.update(100L + i * 50L);
        }
        assertEquals(spawned, scene.particleCount());

        // 再走 2 秒全部寿终
        long now = 600L;
        for (int i = 0; i < 40; i++) {
            now += 50L;
            scene.update(now);
        }
        assertEquals(0, scene.particleCount());
    }

    @Test
    public void draggingMovesEmitterPosition() {
        FlowScene scene = newScene();
        scene.resize(1080, 2400);
        scene.update(0L);
        scene.touchDown(100f, 200f);
        scene.update(100L);
        scene.touchMove(300f, 400f);
        scene.update(200L);
        assertTrue(scene.particleCount() > 10);
        int last = scene.particleCount() - 1;
        assertEquals(300f, scene.particleX(last), 1e-4f);
        assertEquals(400f, scene.particleY(last), 1e-4f);
    }

    @Test
    public void particleMotionIsRadialAfterSpawn() {
        FlowScene scene = newScene();
        scene.resize(1080, 2400);
        scene.update(0L);
        scene.touchDown(540f, 1200f);
        scene.update(100L);
        scene.update(200L);
        int index = scene.particleCount() - 1;
        float x0 = scene.particleX(index);
        float y0 = scene.particleY(index);
        float expectX = x0 + scene.particleVx(index) * 0.1f;
        float expectY = y0 + scene.particleVy(index) * 0.1f;
        scene.update(300L);
        // swap-remove 可能改变下标，找一个年龄约 0.1s 且位置对上的粒子
        boolean found = false;
        for (int i = 0; i < scene.particleCount(); i++) {
            if (Math.abs(scene.particleAge(i) - 0.1f) < 1e-4f
                    && Math.abs(scene.particleX(i) - expectX) < 1e-2f
                    && Math.abs(scene.particleY(i) - expectY) < 1e-2f) {
                found = true;
                break;
            }
        }
        assertTrue("应能找到刚走了 0.1s 的粒子", found);
    }
}
