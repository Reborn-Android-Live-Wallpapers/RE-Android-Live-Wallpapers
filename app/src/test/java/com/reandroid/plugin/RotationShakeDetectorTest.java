package com.reandroid.plugin;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class RotationShakeDetectorTest {
    private static final float AT_REST = 1f;
    private static final float PEAK = 4f;
    private final RotationShakeDetector mDetector = new RotationShakeDetector();

    @Test
    public void sustainedAccelerationAndIsolatedBumpsDoNotSwitch() {
        assertFalse(mDetector.onSample(AT_REST, 10));
        assertFalse(mDetector.onSample(PEAK, 100));
        assertFalse(mDetector.onSample(PEAK, 200));
        assertFalse(mDetector.onSample(PEAK, 300));
        assertFalse(mDetector.onSample(AT_REST, 340));
        assertFalse(mDetector.onSample(PEAK, 850));
    }

    @Test
    public void twoPeaksSwitchOnceEvenIfTheRendererIsReplaced() {
        assertFalse(mDetector.onSample(PEAK, 100));
        assertFalse(mDetector.onSample(AT_REST, 150));
        assertTrue(mDetector.onSample(PEAK, 230));
        mDetector.resetGesture();
        assertFalse(mDetector.onSample(PEAK, 400));
        assertFalse(mDetector.onSample(AT_REST, 440));
        assertFalse(mDetector.onSample(PEAK, 520));
        assertFalse(mDetector.onSample(AT_REST, 1_550));
        assertFalse(mDetector.onSample(PEAK, 1_600));
        assertFalse(mDetector.onSample(AT_REST, 1_630));
        assertTrue(mDetector.onSample(PEAK, 1_710));
    }

    @Test
    public void resumingRequiresTwoFreshPeaks() {
        assertFalse(mDetector.onSample(PEAK, 100));
        mDetector.resetGesture();
        assertFalse(mDetector.onSample(PEAK, 250));
        assertFalse(mDetector.onSample(AT_REST, 300));
        assertTrue(mDetector.onSample(PEAK, 380));
    }
}
