package com.reandroid.plugin;

/** Recognizes two distinct acceleration peaks from a deliberate shake. */
final class RotationShakeDetector {
    private static final float TRIGGER_SQUARED = 1.75f * 1.75f;
    private static final float RELEASE_SQUARED = 1.3f * 1.3f;
    private static final long MIN_PEAK_GAP_MS = 65L;
    private static final long MAX_PEAK_GAP_MS = 600L;
    private static final long COOLDOWN_MS = 1_200L;

    private boolean mArmed = true;
    private long mFirstPeakMs = -1L;
    private long mNextShakeMs;

    /** Times come from the monotonic sensor clock. Magnitude is expressed in g². */
    boolean onSample(float magnitudeSquared, long eventTimeMs) {
        if (magnitudeSquared <= RELEASE_SQUARED) {
            mArmed = true;
            return false;
        }
        if (!mArmed || magnitudeSquared < TRIGGER_SQUARED || eventTimeMs < mNextShakeMs) {
            return false;
        }
        mArmed = false;
        long gap = eventTimeMs - mFirstPeakMs;
        if (mFirstPeakMs < 0L || gap > MAX_PEAK_GAP_MS) {
            mFirstPeakMs = eventTimeMs;
            return false;
        }
        if (gap < MIN_PEAK_GAP_MS) return false;
        mFirstPeakMs = -1L;
        mNextShakeMs = eventTimeMs + COOLDOWN_MS;
        return true;
    }

    void resetGesture() {
        mArmed = true;
        mFirstPeakMs = -1L;
    }
}
