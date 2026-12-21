package com.reandroid.gles;

import android.content.Context;
import android.graphics.Rect;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES30;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.util.Log;
import android.util.Size;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

import com.reandroid.plugin.WallpaperPreview;

public class GLESPreviewView extends SurfaceView
        implements SurfaceHolder.Callback, WallpaperPreview {
    private static final String TAG = "GLESPreviewView";
    private static final boolean DEBUG =
            android.util.Log.isLoggable("GLESPreviewView", android.util.Log.DEBUG);

    public interface SceneFactory {
        GLESScene create(int width, int height);
    }

    private final SceneFactory mFactory;
    private volatile GLESScene mScene;
    private final Object mSceneLock = new Object();
    // Surface callbacks and the renderer completion update these on the UI thread.
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private Thread mThread;
    private SurfaceHolder mSurfaceHolder;
    private boolean mStartPending;
    private boolean mPaused;
    private boolean mReleased;
    private volatile boolean mRunning;
    private volatile Size mSize;
    private EGLDisplay mDisplay;
    private EGLContext mContext;
    private EGLSurface mSurface;

    public GLESPreviewView(Context context, SceneFactory factory) {
        super(context);
        mFactory = factory;
        setFocusable(true);
        setFocusableInTouchMode(true);
        setClickable(true);
        getHolder().addCallback(this);
    }

    /**
     * 获取当前的Scene对象
     */
    public GLESScene getScene() {
        return mScene;
    }

    @Override
    public void setPreviewScroll(float page, int pages) {
        float step = pages > 1 ? 1f / (pages - 1) : 0f;
        float xOffset = step * page;
        synchronized (mSceneLock) {
            GLESScene scene = mScene;
            if (scene == null) return;
            scene.setScrollStep(step);
            int width = Math.max(0, getWidth());
            scene.setOffset(xOffset, 0f, (int) (xOffset * width), 0);
        }
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        if (mReleased) return;
        mSurfaceHolder = holder;
        Rect frame = holder.getSurfaceFrame();
        int width = frame != null ? frame.width() : 0;
        int height = frame != null ? frame.height() : 0;
        if (width <= 0 || height <= 0) {
            width = getWidth();
            height = getHeight();
        }
        mSize = new Size(width > 0 ? width : 256, height > 0 ? height : 256);
        mStartPending = true;
        startPendingRenderer();
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        if (holder == mSurfaceHolder && width > 0 && height > 0) {
            mSize = new Size(width, height);
            startPendingRenderer();
        }
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        mSurfaceHolder = null;
        mStartPending = false;
        requestRendererStop();
        Thread thread = mThread;
        if (thread == null) return;
        try {
            thread.join(1000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (thread.isAlive()) Log.w(TAG, "Render thread did not exit within 1s");
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        synchronized (mSceneLock) {
            if (mScene != null) {
                mScene.onTouchEvent(event);
                return true;
            }
        }
        return super.onTouchEvent(event);
    }

    private void startPendingRenderer() {
        if (!mStartPending || mPaused || mReleased || mThread != null || mSurfaceHolder == null) {
            return;
        }
        Surface surface = mSurfaceHolder.getSurface();
        if (surface == null || !surface.isValid()) return;
        mStartPending = false;
        Size size = mSize;
        if (DEBUG) {
            Log.d(TAG, "startRenderer: " + size);
        }
        mScene = mFactory.create(size.getWidth(), size.getHeight());
        mRunning = true;
        mThread = new Thread(() -> render(surface), "GLESPreviewThread");
        mThread.start();
    }

    @Override
    public void stopRenderer() {
        mPaused = true;
        requestRendererStop();
    }

    @Override
    public void resumeRenderer() {
        if (!mPaused || mReleased) return;
        mPaused = false;
        mStartPending = mSurfaceHolder != null;
        startPendingRenderer();
    }

    @Override
    public void releaseRenderer() {
        mReleased = true;
        mSurfaceHolder = null;
        mStartPending = false;
        requestRendererStop();
    }

    private void requestRendererStop() {
        mRunning = false;
        if (mThread != null) mThread.interrupt();
    }

    private void render(Surface surface) {
        GLESScene scene = mScene;
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
            if (!mRunning || !surface.isValid() || !initEgl(surface) || !mRunning) return;

            Size size = mSize;
            if (scene != null) {
                scene.init(surface, getResources(), true);
                scene.setResources(getResources());
                scene.resize(size.getWidth(), size.getHeight());
                scene.start();
            }

            // 预览跟随全局帧率设置（与桌面引擎一致），每秒重读一次
            long lastFpsCheckMs = 0;
            long targetFrameMs = 33L;
            boolean vsyncPaced = false;
            while (mRunning) {
                long now = System.currentTimeMillis();
                if (now - lastFpsCheckMs >= 1000L) {
                    lastFpsCheckMs = now;
                    com.reandroid.settings.FrameRatePolicy.Decision decision =
                            com.reandroid.settings.WallpaperSettings.resolveFrameRateDecision(30);
                    targetFrameMs = Math.max(1L, 1000L / Math.max(1, decision.fps));
                    vsyncPaced = decision.vsyncPaced;
                }
                try {
                    synchronized (mSceneLock) {
                        if (scene != null) {
                            Size requested = mSize;
                            if (!requested.equals(size)) {
                                scene.resize(requested.getWidth(), requested.getHeight());
                                size = requested;
                            }
                            scene.drawFrame(now);
                        } else {
                            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT);
                        }
                    }
                } catch (Exception e) {
                    // 单帧异常不能杀死渲染线程，否则预览会永久冻结
                    Log.e(TAG, "drawFrame failed", e);
                }
                if (!mRunning) break;
                if (!EGL14.eglSwapBuffers(mDisplay, mSurface)) {
                    int error = EGL14.eglGetError();
                    Log.e(TAG, "eglSwapBuffers failed: 0x" + Integer.toHexString(error));
                    break;
                }
                long frameCost = System.currentTimeMillis() - now;
                long sleepMs = com.reandroid.settings.FrameRatePolicy.pacingSleepMs(
                        targetFrameMs, vsyncPaced, frameCost);
                if (sleepMs > 0L) {
                    try {
                        Thread.sleep(sleepMs);
                    } catch (InterruptedException ignored) {
                    }
                }
            }
        } catch (RuntimeException e) {
            Log.e(TAG, "Preview renderer failed", e);
        } finally {
            finishRenderer(scene);
        }
    }

    private void finishRenderer(GLESScene scene) {
        mRunning = false;
        synchronized (mSceneLock) {
            mScene = null;
        }
        try {
            if (scene != null) {
                try {
                    scene.stop();
                } finally {
                    scene.release();
                }
            }
        } catch (RuntimeException e) {
            Log.e(TAG, "Preview scene release failed", e);
        } finally {
            try {
                destroyEgl();
            } finally {
                mMainHandler.post(() -> {
                    mThread = null;
                    startPendingRenderer();
                });
            }
        }
    }

    private boolean initEgl(Surface surface) {
        mDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        if (mDisplay == EGL14.EGL_NO_DISPLAY) return false;

        int[] version = new int[2];
        if (!EGL14.eglInitialize(mDisplay, version, 0, version, 1)) return false;

        // 优先带深度的配置，没有就退回不带深度的，不能让壁纸直接渲染不出来。
        EGLConfig config = EglSetup.chooseConfig(mDisplay, true);
        if (config == null) config = EglSetup.chooseConfig(mDisplay, false);
        if (config == null) return false;

        mContext = EglSetup.createContext(mDisplay, config);
        if (mContext == EGL14.EGL_NO_CONTEXT) return false;

        int[] surfaceAttribs = {EGL14.EGL_NONE};
        mSurface = EGL14.eglCreateWindowSurface(mDisplay, config, surface, surfaceAttribs, 0);
        if (mSurface == null || mSurface == EGL14.EGL_NO_SURFACE) return false;

        boolean current = EGL14.eglMakeCurrent(mDisplay, mSurface, mSurface, mContext);
        if (current) EglSetup.logDriverVersion(TAG);
        return current;
    }

    private void destroyEgl() {
        if (mDisplay != null && mDisplay != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(
                    mDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            if (mSurface != null && mSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglDestroySurface(mDisplay, mSurface);
            }
            if (mContext != null && mContext != EGL14.EGL_NO_CONTEXT) {
                EGL14.eglDestroyContext(mDisplay, mContext);
            }
        }
        /*
         * 不要再 eglTerminate：EGL_DEFAULT_DISPLAY 是这个进程里所有 EGL 用户共享的，而壁纸引擎
         * 就在同一个进程 —— 预览销毁时 terminate 会把引擎的 context / surface 一起端掉。
         * 自己的 surface 和 context 上面已经销毁，terminate 只剩这个副作用。
         */
        mSurface = null;
        mContext = null;
        mDisplay = null;
    }
}
