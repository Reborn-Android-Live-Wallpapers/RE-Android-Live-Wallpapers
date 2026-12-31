package com.reandroid.wallpaper.musicvis;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Random;

/**
 * Pure-logic waveform scene for vis2 (PCM / FFT).
 * Keeps data processing, idle/fade, and smoothing with zero GL imports.
 */
public final class WaveScene extends AudioVisualizerScene {

    public enum Mode {
        PCM,
        FFT
    }

    static final int LINE_COUNT = 1024;
    private static final int FADEOUT_LENGTH = 90;
    private static final float FADEOUT_FACTOR = 0.96f;
    private static final int FADEIN_LENGTH = 16;
    private static final float REFERENCE_FPS = 30f;
    private static final int FALL_STEP = 800;

    private final Random random = new Random();
    private final float[] waveform = new float[LINE_COUNT];
    private final float[] peakWaveform = new float[LINE_COUNT];

    private Mode mode = Mode.PCM;
    private int fadeOutCounter = 0;
    private int fadeInCounter = 0;
    private float gain = 1.0f;
    private boolean idleActive = true;

    public WaveScene(Context context) {
        super(context);
        resetBuffers();
    }

    public void loadPreferences(SharedPreferences prefs) {
        if (prefs == null) {
            return;
        }
        String modeName = prefs.getString("wave_scene_mode", Mode.PCM.name());
        try {
            mode = Mode.valueOf(modeName);
        } catch (IllegalArgumentException ignored) {
            mode = Mode.PCM;
        }
        gain = Math.max(0.1f, Math.min(4.0f, prefs.getFloat("wave_scene_gain", 1.0f)));
    }

    public Mode getMode() {
        return mode;
    }

    public void setMode(Mode newMode) {
        if (newMode != null && newMode != mode) {
            mode = newMode;
            fadeInCounter = FADEIN_LENGTH;
        }
    }

    public float[] getWaveform() {
        return waveform;
    }

    public float[] getPeakWaveform() {
        return peakWaveform;
    }

    public void resetBuffers() {
        for (int i = 0; i < LINE_COUNT; i++) {
            waveform[i] = 0f;
            peakWaveform[i] = 0f;
        }
        fadeOutCounter = 0;
        fadeInCounter = 0;
        idleActive = true;
    }

    public void updateAudio(byte[] samples, float deltaSeconds) {
        float fpsScale = deltaSeconds > 0f ? (deltaSeconds * REFERENCE_FPS) : 1f;
        float decay = (float) Math.pow(FADEOUT_FACTOR, fpsScale);
        float maxFall = (FALL_STEP / 10000f) * fpsScale;

        if (samples == null || samples.length == 0) {
            applyIdleDecay(decay, maxFall);
            return;
        }

        idleActive = false;
        fadeOutCounter = FADEOUT_LENGTH;
        if (fadeInCounter > 0) {
            fadeInCounter--;
        }

        float fadeInScale = FADEIN_LENGTH > 0
                ? (FADEIN_LENGTH - fadeInCounter) / (float) FADEIN_LENGTH
                : 1f;

        int length = samples.length;
        for (int i = 0; i < LINE_COUNT; i++) {
            int idx = (i * length) / LINE_COUNT;
            float raw = samples[idx] & 0xFF;
            float normalized = (mode == Mode.PCM)
                    ? ((raw - 128f) / 128f)
                    : (raw / 255f);

            float target = normalized * gain * fadeInScale;
            float next = waveform[i] * decay + target * (1f - decay);
            if (Math.abs(next) < 0.001f) {
                next = 0f;
            }
            waveform[i] = next;

            float absVal = Math.abs(next);
            if (absVal >= peakWaveform[i]) {
                peakWaveform[i] = absVal;
            } else {
                peakWaveform[i] = Math.max(0f, peakWaveform[i] - maxFall);
            }
        }
    }

    private void applyIdleDecay(float decay, float maxFall) {
        if (fadeOutCounter > 0) {
            fadeOutCounter--;
        } else {
            idleActive = true;
        }

        for (int i = 0; i < LINE_COUNT; i++) {
            float gentleNoise = idleActive ? ((random.nextFloat() - 0.5f) * 0.01f) : 0f;
            waveform[i] = waveform[i] * decay + gentleNoise;
            peakWaveform[i] = Math.max(0f, peakWaveform[i] - maxFall);
        }
    }
}
