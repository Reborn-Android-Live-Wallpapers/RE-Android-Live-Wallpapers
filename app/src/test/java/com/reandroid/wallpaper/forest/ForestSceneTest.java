package com.reandroid.wallpaper.forest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ForestSceneTest {

    private static int ballsWithIndexAtMost(int threshold) {
        int count = 0;
        for (int i = 0; i < ForestScene.MAX_BALLS; i++) {
            if (ForestScene.BALL_INDEX[i] <= threshold) count++;
        }
        return count;
    }

    private static int renderedBalls(ForestScene scene) {
        int count = 0;
        for (ForestScene.Ball b : scene.mBalls) {
            if (b.renderAlpha > 0.001f) count++;
        }
        return count;
    }

    @Test
    public void ballTableMatchesOriginal() {
        assertEquals(64, ForestScene.MAX_BALLS);
        assertEquals(12, countGroup(0));
        assertEquals(18, countGroup(1));
        assertEquals(16, countGroup(2));
        assertEquals(18, countGroup(3));

        // TML 的 x/y 是 41x41 dockLayout 左上角，光球中心加半个布局边长
        ForestScene scene = new ForestScene();
        assertEquals((40f + 20.5f) / 79f, scene.mBalls[0].u, 0.0001f);
        assertEquals((9f + 20.5f) / 800f, scene.mBalls[0].v, 0.0001f);
    }

    private static int countGroup(int group) {
        int count = 0;
        for (int i = 0; i < ForestScene.MAX_BALLS; i++) {
            if (ForestScene.BALL_GROUP[i] == group) count++;
        }
        return count;
    }

    @Test
    public void batteryLevelControlsVisibleBalls() {
        ForestScene scene = new ForestScene();
        scene.init(480, 800);
        scene.setBatteryLevel(100);
        scene.update(0);
        assertEquals(64, renderedBalls(scene));

        scene.setBatteryLevel(50);
        scene.update(1000);
        // 阈值 = 46 * 50 / 100 = 23，index <= 23 的光球留下；其余进入 2 秒淡出
        int staying = 0;
        int hiding = 0;
        for (ForestScene.Ball b : scene.mBalls) {
            if (b.state == ForestScene.BALL_VISIBLE) staying++;
            else if (b.state == ForestScene.BALL_HIDING) hiding++;
        }
        assertEquals(ballsWithIndexAtMost(23), staying);
        assertEquals(64 - ballsWithIndexAtMost(23), hiding);
        assertTrue(renderedBalls(scene) == 64);

        scene.update(3001);
        // 隐藏的光球 2 秒后完全消失
        int visibleAfterHide = 0;
        for (ForestScene.Ball b : scene.mBalls) {
            if (b.index > 23) {
                assertEquals(0f, b.renderAlpha, 0.0001f);
                assertEquals(ForestScene.BALL_HIDDEN, b.state);
            } else if (b.renderAlpha > 0.001f) {
                visibleAfterHide++;
            }
        }
        assertEquals(ballsWithIndexAtMost(23), visibleAfterHide);

        scene.setBatteryLevel(100);
        scene.update(4000);
        assertEquals(64, renderedBalls(scene));
    }

    @Test
    public void visibleBallPulsesBetweenLowAndFullAlpha() {
        ForestScene scene = new ForestScene();
        scene.init(480, 800);
        scene.setBatteryLevel(100);
        scene.update(0);
        ForestScene.Ball first = null;
        for (ForestScene.Ball b : scene.mBalls) {
            if (b.index == 1) {
                first = b;
                break;
            }
        }
        assertTrue(first != null);
        assertEquals(0.2f, first.renderAlpha, 0.01f);
        scene.update(1050);
        assertTrue(first.renderAlpha > 0.9f);
        scene.update(2100);
        assertEquals(0.2f, first.renderAlpha, 0.05f);
    }

    @Test
    public void disablingBatteryLinkShowsAllBalls() {
        ForestScene scene = new ForestScene();
        scene.init(480, 800);
        scene.setBatteryLevel(10);
        scene.mBatteryBallsEnabled = true;
        scene.update(0);
        scene.update(3000);
        assertEquals(ballsWithIndexAtMost(4), renderedBalls(scene));

        scene.mBatteryBallsEnabled = false;
        scene.update(4000);
        assertEquals(64, renderedBalls(scene));
        for (ForestScene.Ball b : scene.mBalls) {
            assertEquals(ForestScene.BALL_VISIBLE, b.state);
        }
    }

    @Test
    public void touchingStemEmitsOriginalFluffParticles() {
        ForestScene scene = new ForestScene();
        scene.init(480, 800);
        scene.update(0);
        scene.onTouchEvent(ForestScene.ACTION_DOWN, 20f, 100f);
        int active = 0;
        for (ForestScene.FluffParticle p : scene.mFluffParticles) {
            if (p.active == 1) active++;
        }
        assertEquals(5, active);

        long now = 1000L;
        scene.update(now);
        for (int i = 0; i < 30; i++) {
            now += 20L;
            scene.update(now);
        }
        int visible = 0;
        boolean movedUp = false;
        for (ForestScene.FluffParticle p : scene.mFluffParticles) {
            if (p.active == 1 && p.drawAlpha > 0.001f && p.drawSize > 0f) {
                visible++;
                if (p.y > 205f) movedUp = true;
            }
        }
        assertTrue(visible >= 5);
        assertTrue(movedUp);

        // 寿命最长 1750ms，走完 2.5s 后全部消失
        for (int i = 0; i < 80; i++) {
            now += 50L;
            scene.update(now);
        }
        for (ForestScene.FluffParticle p : scene.mFluffParticles) {
            assertEquals(0, p.active);
        }
    }

    @Test
    public void classicParticleStyleStillWorks() {
        ForestScene scene = new ForestScene();
        scene.init(480, 800);
        scene.mClassicParticles = true;
        scene.update(0);
        scene.onTouchEvent(ForestScene.ACTION_DOWN, 20f, 100f);
        int classic = 0;
        for (ForestScene.Particle p : scene.mParticles) {
            if (p.active == 1) classic++;
        }
        assertEquals(5, classic);
        for (ForestScene.FluffParticle p : scene.mFluffParticles) {
            assertEquals(0, p.active);
        }
    }
}
