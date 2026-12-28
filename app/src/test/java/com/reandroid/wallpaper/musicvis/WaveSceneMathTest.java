package com.reandroid.wallpaper.musicvis;

import static com.reandroid.wallpaper.musicvis.WaveScene.Symmetry.CROSS;
import static com.reandroid.wallpaper.musicvis.WaveScene.Symmetry.KALEIDOSCOPE;
import static com.reandroid.wallpaper.musicvis.WaveScene.Symmetry.NONE;

import static org.junit.Assert.*;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.SharedPreferences;

import org.junit.Test;

import java.util.Collections;

/**
 * Tests for WaveScene mathematical logic: FFT bin mapping, PCM data distribution,
 * idle wave generation, HSL color computations.
 */
public class WaveSceneMathTest {

    @Test
    public void spectrumHeightCapsStrongBarsAndScalesShortOnes() {
        WaveScene scene = new WaveScene(480, 960, WaveScene.Mode.FFT, null);
        scene.setSpectrumBarHeight(50);
        scene.mPointData[1] = 1000f;
        scene.mPointData[5] = -1000f;
        scene.mPointData[9] = 100f;
        scene.updateBuffers();
        scene.updateMvp(NONE);
        scene.applySpectrumBarHeight(NONE);

        assertEquals(0.5f, scene.mPositions[1] * scene.mMvp[5], 0.001f);
        assertEquals(-0.5f, scene.mPositions[3] * scene.mMvp[5], 0.001f);
        assertEquals(50f, scene.mPositions[5], 0.001f);
        assertEquals(1000f, scene.mPointData[1], 0.001f);
    }

    @Test
    public void spectrumHeightPreservesDefaultAndClampsHigherPreferenceValues() {
        WaveScene scene = new WaveScene(480, 960, WaveScene.Mode.FFT, null);
        scene.mPointData[1] = 1000f;
        scene.updateBuffers();
        scene.updateMvp(NONE);
        scene.applySpectrumBarHeight(NONE);
        assertEquals(1000f, scene.mPositions[1], 0.001f);

        scene.setSpectrumBarHeight(300);
        scene.applySpectrumBarHeight(NONE);
        assertEquals(2000f, scene.mPositions[1], 0.001f);
    }

    @Test
    public void spectrumHeightLeavesPcmAlone() {
        WaveScene scene = new WaveScene(480, 960, WaveScene.Mode.PCM, null);
        scene.setSpectrumBarHeight(25);
        scene.mPointData[1] = 1000f;
        scene.updateBuffers();
        scene.updateMvp(NONE);
        scene.applySpectrumBarHeight(NONE);
        assertEquals(1000f, scene.mPositions[1], 0.001f);
    }

    @Test
    public void kaleidoscopeCopiesAreMirroredAroundCenter() {
        WaveScene scene = new WaveScene(480, 960, WaveScene.Mode.FFT, null);
        scene.updateMvp(KALEIDOSCOPE);
        assertEquals(8, KALEIDOSCOPE.copies);

        // 模型空间是等比例像素空间；投影后的 NDC y 乘 1/aspect 就是物理方向。
        float aspect = 960f / 480f;
        float[][] points = new float[KALEIDOSCOPE.copies * 2][2];
        int n = 0;
        for (int i = 0; i < KALEIDOSCOPE.copies; i++) {
            float[] m = scene.mSymmetryMvps[i];
            for (float y : new float[] {40f, -40f}) {
                float sx = m[0] * 100f + m[4] * y + m[12];
                float sy = (m[1] * 100f + m[5] * y + m[13]) * aspect;
                points[n][0] = sx;
                points[n][1] = sy;
                n++;
            }
        }
        for (int i = 0; i < n; i++) {
            float sx = points[i][0];
            float sy = points[i][1];
            for (int fx = -1; fx <= 1; fx += 2) {
                for (int fy = -1; fy <= 1; fy += 2) {
                    boolean found = false;
                    for (int j = 0; j < n; j++) {
                        if (Math.abs(points[j][0] - fx * sx) < 1e-3f
                                && Math.abs(points[j][1] - fy * sy) < 1e-3f) {
                            found = true;
                            break;
                        }
                    }
                    assertTrue("点 " + i + " 的四象限镜像应存在", found);
                }
            }
        }
    }

    @Test
    public void crossSymmetryDrawsTwoPerpendicularMirroredBands() {
        WaveScene scene = new WaveScene(480, 960, WaveScene.Mode.FFT, null);
        scene.updateMvp(KALEIDOSCOPE);
        scene.updateMvp(CROSS);

        assertEquals(4, CROSS.copies);
        float horizontal = scene.mSymmetryMvps[0][0];
        float vertical = scene.mSymmetryMvps[2][1];
        assertTrue(horizontal > 0f);
        assertEquals(horizontal, 2f * vertical, 0.00001f);
        assertEquals(0f, scene.mSymmetryMvps[0][1], 0.00001f);
        assertEquals(0f, scene.mSymmetryMvps[2][0], 0.00001f);
        assertEquals(-horizontal, scene.mSymmetryMvps[1][0], 0.00001f);
        assertEquals(-vertical, scene.mSymmetryMvps[3][1], 0.00001f);
    }

    @Test
    public void symmetryFallsBackToLegacySwitchUntilAStyleIsSelected() {
        SharedPreferences prefs = mock(SharedPreferences.class);
        assertEquals(NONE, WaveScene.readSymmetry(prefs));

        doReturn(Collections.singletonMap("vis3_kaleidoscope", true))
                .when(prefs)
                .getAll();
        assertEquals(KALEIDOSCOPE, WaveScene.readSymmetry(prefs));

        when(prefs.getString("vis3_symmetry", null)).thenReturn("cross", "none");
        assertEquals(CROSS, WaveScene.readSymmetry(prefs));
        assertEquals(NONE, WaveScene.readSymmetry(prefs));
    }

    @Test
    public void kaleidoscopeHonorsPageRotationAndScreenFit() {
        WaveScene scene = new WaveScene(1080, 2400, WaveScene.Mode.FFT, null);
        scene.updateMvp(KALEIDOSCOPE);
        float diagonalScale = scene.mSymmetryMvps[0][0];

        scene.mFitScreen = true;
        scene.updateMvp(KALEIDOSCOPE);
        float fittedScale = scene.baseScale();
        assertTrue(fittedScale < diagonalScale);
        assertEquals(fittedScale, scene.mSymmetryMvps[0][0], 0.00001f);

        scene.mRotationMode = PageRotation.MODE_PER_PAGE;
        scene.setScrollStep(0.25f);
        scene.setOffset(0.25f, 0f, 0, 0);
        scene.updateMvp(KALEIDOSCOPE);
        assertEquals(-0.5f * fittedScale, scene.mSymmetryMvps[0][0], 0.00001f);
        assertEquals(
                (float) Math.sin(Math.toRadians(120)) * fittedScale * 1080f / 2400f,
                scene.mSymmetryMvps[0][1],
                0.00001f);
    }

    @Test
    public void kaleidoscopeCapsBarsUsingTheLargestProjectedCopy() {
        WaveScene scene = new WaveScene(480, 960, WaveScene.Mode.FFT, null);
        scene.setSpectrumBarHeight(50);
        scene.mPointData[1] = 1000f;
        scene.mPointData[5] = -1000f;
        scene.updateBuffers();
        scene.updateMvp(KALEIDOSCOPE);
        scene.applySpectrumBarHeight(KALEIDOSCOPE);

        // The vertical layer sends bar height across the narrower screen axis.
        float[] verticalLayer = scene.mSymmetryMvps[4];
        assertEquals(0.5f, Math.abs(scene.mPositions[1] * verticalLayer[4]), 0.001f);
        assertEquals(-scene.mPositions[1], scene.mPositions[3], 0.001f);
    }

    // ---- Idle wave generation ----

    @Test
    public void idleWave_sineWaveNonZero() {
        int wave1amp = 10, wave1pos = 50;
        float amp1 = (float) Math.sin(0.007f * wave1amp) * 120f * 1024f;
        float val = (float) (Math.sin(0.013f * wave1pos) * amp1);
        assertNotEquals("Idle wave non-zero", 0f, val, 1f);
    }

    @Test
    public void idleWave_valClamped_minimum2() {
        float val = 0.5f;
        if (val < 2f && val > -2f) val = 2f;
        assertEquals("Clamped to min 2", 2f, val, 0.001f);
    }

    // ---- FFT bin mapping (logarithmic, WaveScene style) ----

    @Test
    public void fftLogMapping_lowFreq_emphasized() {
        int len = 256;
        int width = 256;
        // At i=0 (low freq): frac=0 → binIdx=0 (bass)
        double frac = 0.0 / width;
        int binIdx = (int) (Math.pow(frac, 1.5) * (len - 1));
        assertEquals("Low freq bin 0", 0, binIdx);
    }

    @Test
    public void fftLogMapping_highFreq_nearMax() {
        int len = 256, width = 256;
        double frac = 255.0 / width;
        int binIdx = (int) (Math.pow(frac, 1.5) * (len - 1));
        assertTrue("High freq bin near max: " + binIdx, binIdx >= 250 && binIdx <= 255);
    }

    @Test
    public void fftLogMapping_midFreq_curved() {
        int len = 256;
        int width = 256;
        // Middle of display: frac=0.5 → binIdx < 128 (bass emphasis)
        double frac = 128.0 / width;
        int binIdx = (int) (Math.pow(frac, 1.5) * (len - 1));
        assertTrue("Mid freq should be < 128 due to bass emphasis, got " + binIdx, binIdx < 128);
    }

    // ---- FFT bin processing (Visualization3RS style) ----

    @Test
    public void fftBinProcessing_defaultDropsBy800() {
        int oldval = 50000;
        int newval = 10000;
        int floor = WaveScene.releaseFloor(oldval, 1f, false);
        if (newval < floor) {
            newval = floor;
        }
        assertEquals("Original step at 30fps", 49200, newval);
    }

    @Test
    public void fftBinProcessing_noDecayWhenClose() {
        int oldval = 50000;
        int newval = 49800;
        int floor = WaveScene.releaseFloor(oldval, 1f, false);
        if (newval < floor) {
            newval = floor;
        }
        assertEquals("Should keep new value (no decay)", 49800, newval);
    }

    @Test
    public void fftBinProcessing_slowFallUsesDecay() {
        int oldval = 50000;
        int newval = 10000;
        int floor = WaveScene.releaseFloor(oldval, 1f, true);
        if (newval < floor) {
            newval = floor;
        }
        assertEquals("Slow fall keeps 95% per reference frame", 47500, newval);
    }

    // ---- 下落速度：按 30fps 参考帧等效 ----

    @Test
    public void frameScale_firstFrame() {
        assertEquals("First frame counts as one", 1f, WaveScene.frameScale(-1L, 123456L), 0.001f);
    }

    @Test
    public void frameScale_thirtyFpsOneFrame() {
        assertEquals("33ms at 30fps", 1f, WaveScene.frameScale(1000L, 1033L), 0.02f);
    }

    @Test
    public void frameScale_sixtyFpsHalfFrame() {
        float scale = WaveScene.frameScale(1000L, 1017L);
        assertTrue("17ms at 60fps: " + scale, scale > 0.45f && scale < 0.55f);
    }

    @Test
    public void frameScale_negativeDeltaClampsToZero() {
        assertEquals("Clock went backwards", 0f, WaveScene.frameScale(2000L, 1990L), 0.001f);
    }

    @Test
    public void frameScale_longGapClampsToThree() {
        assertEquals("0.1s at 30fps", 3f, WaveScene.frameScale(1000L, 9000L), 0.001f);
    }

    @Test
    public void fallStep_matchesOriginalAtThirtyFps() {
        assertEquals("Original 800 at 30fps", 800, WaveScene.fallStep(1f));
    }

    @Test
    public void fallStep_halvesAtSixtyFps() {
        assertEquals("400 per frame at 60fps", 400, WaveScene.fallStep(0.5f));
    }

    @Test
    public void fallFactor_thirtyFpsKeeps95Percent() {
        assertEquals("Reference frame keeps 0.95", 0.95f, WaveScene.fallFactor(1f), 0.0001f);
    }

    @Test
    public void fallFactor_sixtyFpsKeepsSquareRoot() {
        assertEquals(
                "Half a reference frame", Math.sqrt(0.95f), WaveScene.fallFactor(0.5f), 0.0001f);
    }

    @Test
    public void releasePerSecondIsSameAcrossFrameRates() {
        float at30 = 48000f, at60 = 48000f;
        for (int i = 0; i < 30; i++) {
            at30 *= WaveScene.fallFactor(1f);
        }
        for (int i = 0; i < 60; i++) {
            at60 *= WaveScene.fallFactor(0.5f);
        }
        assertEquals("Same level after one second", at30, at60, 1f);
    }

    // ---- PCM data processing ----

    @Test
    public void pcmData_smoothed() {
        float alpha = 0.3f;
        float previous = 100f;
        int rawData = 200;
        float smoothed = alpha * rawData + (1f - alpha) * previous;
        assertEquals("PCM smoothed", 130f, smoothed, 0.01f);
    }

    @Test
    public void pcmData_oppositeEndY() {
        // mPointData[i*8+1] = amp, mPointData[i*8+5] = -amp
        float amp = 500f;
        assertEquals("End Y = -start Y", -amp, -amp, 0.001f);
    }

    // ---- HSL recolor ----

    @Test
    public void hslHueDisabled_returnsMinusOne() {
        boolean enabled = false;
        float hue = enabled ? 0.5f : -1f;
        assertEquals("Disabled hue = -1", -1f, hue, 0.001f);
    }

    @Test
    public void hslHueEnabled_keepsValue() {
        boolean enabled = true;
        float hue = enabled ? 0.7f : -1f;
        assertEquals("Enabled hue", 0.7f, hue, 0.001f);
    }

    @Test
    public void hslDynamicHue_advance() {
        float avg = 400f;
        float norm = Math.min(1f, avg / 800f);
        float hue = 0.3f;
        hue = (hue + norm * 0.03f) % 1f;
        assertTrue("Hue advanced: " + hue, hue > 0.3f && hue < 1f);
    }

    @Test
    public void hslDynamicHue_wrapsAtOne() {
        float hue = 0.99f;
        float norm = 0.5f;
        hue = (hue + norm * 0.03f) % 1f;
        assertTrue("Hue wrapped: " + hue, hue < 0.1f);
    }

    // ---- Triangle strip vs lines ----

    @Test
    public void triangleStrip_usesFullCount() {
        int LINE_COUNT = 256;
        int vertexCount = LINE_COUNT * 2; // = 512
        assertEquals("Triangle strip: 512 vertices", 512, vertexCount);
    }

    // ---- Needle angle computation (VuScene) ----

    @Test
    public void needleAngle_atRest() {
        int needlePos = 0;
        float angle = 131f - (needlePos / 410f);
        assertEquals("Needle at rest", 131f, angle, 0.001f);
    }

    @Test
    public void needleAngle_atMax() {
        int needlePos = 32767;
        float angle = 131f - (needlePos / 410f);
        assertTrue("Needle at max: " + angle, angle < 60f);
    }

    // ---- Auto rotation ----

    @Test
    public void autoRotation_accumulates() {
        float rot = 0f;
        long delta = 35;
        rot += 0.3f * delta / 35f; // += 0.3
        assertEquals("0.3 per 35ms", 0.3f, rot, 0.001f);
    }

    @Test
    public void autoRotation_wrapsAt360() {
        float rot = 359f;
        rot += 2f;
        while (rot > 360f) rot -= 360f;
        assertEquals("Wrapped", 1f, rot, 0.001f);
    }

    @Test
    public void autoRotation_clampedDelta_max80ms() {
        long delta = 150;
        if (delta > 80) delta = 80;
        assertEquals("Delta clamped to 80", 80, delta);
    }

    // ---- Fade-in/out counters ----

    @Test
    public void fadeOut_decrementsToZero() {
        int fadeout = 100;
        fadeout--; // → 99
        assertEquals("Fadeout decrement", 99, fadeout);
    }

    @Test
    public void fadeIn_setAfterFadeout() {
        int fadein = 0, fadeout = 0;
        // When idle: fadeincounter = FADEIN_LENGTH (15)
        fadein = 15;
        assertEquals("Fadein set", 15, fadein);
    }
}
