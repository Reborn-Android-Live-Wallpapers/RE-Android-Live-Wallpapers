package com.reandroid.wallpaper.mushroom;

import android.view.MotionEvent;

/**
 * The moving parts of the mushroom diorama: camera orbit, water spin and the
 * butterfly animation clock.
 *
 * <p>Camera constants are the original engine's: the camera sits at (1, 1, 3.7)
 * in a Y-up frame and looks at (0, 1.1, 0). The original engine uses Y-down, so
 * its (1, -1, -3.7) becomes (1, 1, 3.7) here. Landscape doubles the camera
 * offset instead of changing the field of view.
 *
 * <p>Touch behaves like the original: a horizontal drag nudges the orbit and
 * leaves a decaying kick behind; when the kick dies out the camera keeps
 * drifting slowly in the direction of the last drag. There is no pause.
 */
public final class MushroomScene {

    /** Horizontal field of view in radians (original camera.setFOV(0.5f)). */
    public static final float FOV_X_RAD = 0.5f;

    private static final float CAM_X = 1.0f;
    private static final float CAM_Y = 1.0f;
    private static final float CAM_Z = 3.7f;
    private static final float LOOK_X = 0.0f;
    private static final float LOOK_Y = 1.1f;
    private static final float LOOK_Z = 0.0f;

    private static final float KICK_LIMIT = 0.10471976f; // 6 degrees
    private static final float KICK_DECAY = 0.95f;
    private static final float KICK_STOP = 0.002f;
    private static final float IDLE_ORBIT_SPEED = 0.12f;   // rad/s
    private static final float WATER_SPEED = 0.6f;         // rad/s
    private static final float ANIMATION_SPEED = 0.18f;    // 1/s

    private float mOrbit;
    private float mKick;
    private int mOrbitDirection = 1;
    private volatile boolean mAutoOrbit = true;
    private float mWaterAngle;
    private float mSequence;
    private long mLastTime = -1L;

    private float mLastTouchX;
    private boolean mTracking;

    public void setViewport(int width, int height) {
        // The renderer derives landscape from the same pair; kept for symmetry
        // with the other scenes' lifecycle calls.
    }

    /** Turns the slow idle camera orbit on or off; touch drag still works either way. */
    public void setAutoOrbit(boolean enabled) {
        mAutoOrbit = enabled;
    }

    public void update(long timeMs) {
        if (mLastTime < 0L) {
            mLastTime = timeMs;
            return;
        }
        float dt = (timeMs - mLastTime) / 1000.0f;
        mLastTime = timeMs;
        if (dt <= 0.0f) return;
        if (dt > 0.1f) dt = 0.1f;

        mSequence += ANIMATION_SPEED * dt;
        if (mSequence >= 1.0f) mSequence -= (float) Math.floor(mSequence);
        mWaterAngle += WATER_SPEED * dt;
        if (mWaterAngle > (float) (Math.PI * 2.0)) {
            mWaterAngle -= (float) (Math.PI * 2.0);
        }

        if (mKick != 0.0f) {
            mOrbit += mKick;
            mOrbitDirection = mKick > 0.0f ? 1 : -1;
            mKick *= (float) Math.pow(KICK_DECAY, dt * 60.0f);
            if (Math.abs(mKick) <= KICK_STOP) mKick = 0.0f;
        } else if (mAutoOrbit) {
            mOrbit += mOrbitDirection * IDLE_ORBIT_SPEED * dt;
        }
        if (mOrbit > (float) (Math.PI * 2.0)) {
            mOrbit -= (float) (Math.PI * 2.0);
        } else if (mOrbit < 0.0f) {
            mOrbit += (float) (Math.PI * 2.0);
        }
    }

    public void onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mLastTouchX = event.getX();
                mTracking = true;
                break;
            case MotionEvent.ACTION_MOVE:
                if (!mTracking) {
                    mLastTouchX = event.getX();
                    mTracking = true;
                    break;
                }
                float dx = event.getX() - mLastTouchX;
                mLastTouchX = event.getX();
                mKick = clamp(dx * 0.01f, -KICK_LIMIT, KICK_LIMIT);
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                mTracking = false;
                break;
            default:
                break;
        }
    }

    private static float clamp(float v, float min, float max) {
        return v < min ? min : (v > max ? max : v);
    }

    public float sequence() {
        return mSequence;
    }

    public float waterAngle() {
        return mWaterAngle;
    }

    /** Writes {x, y, z} for the camera. */
    public void cameraPosition(boolean landscape, float[] out) {
        float scale = landscape ? 2.0f : 1.0f;
        float sin = (float) Math.sin(mOrbit);
        float cos = (float) Math.cos(mOrbit);
        out[0] = (CAM_X * cos + CAM_Z * sin) * scale;
        out[1] = CAM_Y * scale;
        out[2] = (-CAM_X * sin + CAM_Z * cos) * scale;
    }

    public float lookAtX() { return LOOK_X; }
    public float lookAtY() { return LOOK_Y; }
    public float lookAtZ() { return LOOK_Z; }
}
