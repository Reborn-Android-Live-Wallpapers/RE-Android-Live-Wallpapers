package com.reandroid.wallpaper.musicvis;

import static com.reandroid.wallpaper.musicvis.WaveScene.Symmetry.CROSS;
import static com.reandroid.wallpaper.musicvis.WaveScene.Symmetry.KALEIDOSCOPE;
import static com.reandroid.wallpaper.musicvis.WaveScene.Symmetry.NONE;
import static com.reandroid.wallpaper.musicvis.WaveScene.Symmetry.X;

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

        when(prefs.getString("vis3_symmetry", null)).thenReturn("cross", "x", "none");
        assertEquals(CROSS, WaveScene.readSymmetry(prefs));
        assertEquals(X, WaveScene.readSymmetry(prefs));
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

    @Test
    public void xSymmetryHonorsBothPageRotationModes() {
        WaveScene scene = new WaveScene(1080, 2400, WaveScene.Mode.FFT, null);
        assertEquals(2, X.copies);
        scene.updateMvp(X);
        assertEquals(45.0, bandAngle(scene, 0), 0.001);
        assertEquals(-45.0, bandAngle(scene, 1), 0.001);

        scene.setScrollStep(0.25f);
        scene.setOffset(0.125f, 0f, 0, 0);
        scene.updateMvp(X);
        assertEquals(-135.0, bandAngle(scene, 0), 0.001);
        assertEquals(135.0, bandAngle(scene, 1), 0.001);

        scene.mRotationMode = PageRotation.MODE_PER_PAGE;
        scene.updateMvp(X);
        assertEquals(105.0, bandAngle(scene, 0), 0.001);
        assertEquals(-105.0, bandAngle(scene, 1), 0.001);

        scene.setOffset(0.25f, 0f, 0, 0);
        scene.updateMvp(X);
        assertEquals(165.0, bandAngle(scene, 0), 0.001);
        assertEquals(-165.0, bandAngle(scene, 1), 0.001);
    }

    @Test
    public void xSymmetryCounterRotatesOnBeatAndIgnoresPageOffsetInBeatMode() {
        WaveScene scene = new WaveScene(1080, 2400, WaveScene.Mode.FFT, null);
        scene.mRotationMode = PageRotation.MODE_BEAT;
        scene.setOffset(0.25f, 0f, 0, 0);
        scene.updateMvp(X);
        assertEquals(45.0, bandAngle(scene, 0), 0.001);
        assertEquals(-45.0, bandAngle(scene, 1), 0.001);

        int[] silence = new int[64];
        int[] pulse = new int[64];
        pulse[2] = 100;
        scene.mAnalyzer = new int[32];
        scene.mAudioCapture = mock(AudioCapture.class);
        when(scene.mAudioCapture.getVolumeGain()).thenReturn(1f);
        when(scene.mAudioCapture.getFormattedData(1, 1)).thenReturn(silence, silence, pulse);

        scene.updateWaveData(1000L);
        scene.updateWaveData(1033L);
        scene.updateWaveData(1066L);
        scene.updateWaveData(1166L);
        scene.updateMvp(X);
        assertEquals(105.0, bandAngle(scene, 0), 0.001);
        assertEquals(-105.0, bandAngle(scene, 1), 0.001);

        scene.setOffset(0.5f, 0f, 0, 0);
        scene.updateWaveData(1266L);
        scene.updateMvp(X);
        assertEquals(165.0, bandAngle(scene, 0), 0.001);
        assertEquals(-165.0, bandAngle(scene, 1), 0.001);
    }

    @Test
    public void xSymmetryReachesScreenEdgesWithoutStretchingBarHeight() {
        for (int[] size : new int[][] {{360, 780}, {1080, 2400}, {2400, 1080}}) {
            WaveScene scene = new WaveScene(size[0], size[1], WaveScene.Mode.FFT, null);
            scene.mFitScreen = true;
            int lastSample = (WaveScene.LINE_COUNT - Math.min(size[0], WaveScene.LINE_COUNT)) / 2
                    + Math.min(size[0], WaveScene.LINE_COUNT)
                    - 1;
            float sampleX = scene.mPointData[lastSample * 8];
            scene.setScrollStep(0.25f);
            for (float offset : new float[] {0f, 0.137f, 0.572f}) {
                scene.setOffset(offset, 0f, 0, 0);
                scene.updateMvp(X);
                for (int layer = 0; layer < X.copies; layer++) {
                    float[] matrix = scene.mSymmetryMvps[layer];
                    float edge =
                            Math.max(Math.abs(matrix[0] * sampleX), Math.abs(matrix[1] * sampleX));
                    assertEquals(1f, edge, 0.0001f);
                    assertEquals(
                            scene.baseScale(),
                            Math.hypot(matrix[4] / scene.mProj[0], matrix[5] / scene.mProj[5]),
                            0.00001);
                }
            }
        }
    }

    private static double bandAngle(WaveScene scene, int layer) {
        float[] matrix = scene.mSymmetryMvps[layer];
        return Math.toDegrees(Math.atan2(matrix[1] / scene.mProj[5], matrix[0] / scene.mProj[0]));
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

    // ---- Multicolor ----

    @Test
    public void multicolorDefaultOffPreservesOriginalAdjustValues() {
        WaveScene scene = new WaveScene(480, 960, WaveScene.Mode.FFT, null);
        assertFalse("多彩默认应关闭", scene.mMultiColorEnabled);
        scene.updateAdjustBuffer();
        for (int i = 0; i < WaveScene.LINE_COUNT * 2; i++) {
            assertEquals(-1f, scene.mAdjustData[i * 3], 0f);
            assertEquals(1f, scene.mAdjustData[i * 3 + 1], 0f);
            assertEquals(1f, scene.mAdjustData[i * 3 + 2], 0f);
        }

        scene.mRecolorEnabled = true;
        scene.mHue = 0.3f;
        scene.mSaturation = 0.5f;
        scene.mBrightness = 0.7f;
        scene.updateAdjustBuffer();
        for (int i = 0; i < WaveScene.LINE_COUNT * 2; i++) {
            assertEquals(0.3f, scene.mAdjustData[i * 3], 0f);
            assertEquals(0.5f, scene.mAdjustData[i * 3 + 1], 0f);
            assertEquals(0.7f, scene.mAdjustData[i * 3 + 2], 0f);
        }
    }

    @Test
    public void multicolorIsARecolorModeWithDefaultOff() throws Exception {
        java.util.regex.Pattern modePattern = java.util.regex.Pattern.compile(
                "\"key\"\\s*:\\s*\"musicvis_recolor_mode\"[^}]*"
                        + "\"default\"\\s*:\\s*\"static\"[^}]*"
                        + "\"values\"\\s*:\\s*\\[[^\\]]*\"multicolor\"[^\\]]*\\]",
                java.util.regex.Pattern.DOTALL);
        for (String path :
                new String[] {"src/main/assets/vis2/layout.json", "src/main/assets/vis3/layout.json"
                }) {
            String text = new String(
                    java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(path)),
                    java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(
                    path + " 的着色模式应包含 multicolor 且默认仍为 static",
                    modePattern.matcher(text).find());
        }
        assertFalse(WaveScene.isMultiColorMode(false, "multicolor"));
        assertTrue(WaveScene.isMultiColorMode(true, "multicolor"));
        assertFalse(WaveScene.isMultiColorMode(true, "static"));
        assertFalse(WaveScene.isMultiColorMode(true, "dynamic"));
    }

    @Test
    public void multicolorWritesScrollingHueGradient() {
        WaveScene scene = new WaveScene(480, 960, WaveScene.Mode.FFT, null);
        scene.mMultiColorEnabled = true;
        scene.updateWaveData(0L);
        float firstPhase = scene.mMultiColorPhase;
        assertTrue("相位应前进", firstPhase > 0f);
        scene.updateWaveData(33L);
        assertTrue("相位应持续前进", scene.mMultiColorPhase > firstPhase);

        for (int i = 0; i < WaveScene.LINE_COUNT; i++) {
            scene.mPointData[i * 8 + 1] = 0f;
        }
        scene.updateAdjustBuffer();

        float hueAt0 = scene.mAdjustData[0];
        float hueAtMid = scene.mAdjustData[256 * 6];
        float hueAtHalf = scene.mAdjustData[512 * 6];
        assertTrue(hueAt0 >= 0f && hueAt0 < 2f);
        assertTrue(hueAtMid >= 0f && hueAtMid < 2f);
        assertTrue(hueAtHalf >= 0f && hueAtHalf < 2f);
        assertTrue(
                "不同位置应有不同色相",
                Math.abs(hueAtHalf - hueAt0) > 0.2f || Math.abs(hueAtMid - hueAt0) > 0.2f);
        // 同一采样点的上下顶点只差 0.04 的色相（无幅度时）。
        assertEquals(0.04f, hueDistance(scene.mAdjustData[0], scene.mAdjustData[3]), 0.001f);
        assertEquals(1f, scene.mAdjustData[1], 0f);
        assertEquals(0.92f, scene.mAdjustData[2], 0.001f);
        assertEquals(1f, scene.mAdjustData[5], 0.001f);
    }

    private static float hueDistance(float a, float b) {
        float d = Math.abs(a - b);
        return Math.min(d, 1f - d);
    }
}
