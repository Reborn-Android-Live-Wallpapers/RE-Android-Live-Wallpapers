package com.reandroid.vulkan;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.util.Log;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;

import com.reandroid.plugin.VkRendererDelegate;
import com.reandroid.plugin.WallpaperPreview;

/**
 * Vulkan 预览 SurfaceView 共享基类，封装线程管理、Surface 生命周期和帧率诊断。
 * 子类通过模板方法注入壁纸特定的 Scene 创建、纹理上传和渲染调用。
 *
 * @param <T> Scene 类型
 */
public class VKSurfaceView extends SurfaceView
        implements SurfaceHolder.Callback, Runnable, WallpaperPreview {

    private static final long SURFACE_STOP_TIMEOUT_MS = 150L;

    /** 壁纸特有的那部分；本类只管线程、surface 生命周期与配速。 */
    private final VkRendererDelegate mDelegate;

    protected volatile Thread mThread;
    protected volatile boolean mRunning;
    /** 渲染器是否已建 —— createRenderer() 归 delegate，这里只记它成没成功。 */
    protected boolean mRendererCreated;

    protected final Object mSceneLock = new Object();
    protected boolean mNativeSurfaceAlive;
    // Surface callbacks and the retirement completion all update these on the UI thread.
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private SurfaceHolder mSurfaceHolder;
    private boolean mSurfaceChangePending;
    private boolean mRetiring;
    private boolean mPaused;
    private boolean mReleased;
    private Boolean mPendingVisibility;
    protected int mWidth, mHeight;

    /*
     * 惰性建：不能写在字段初始化里 —— getLogTag() 已经转给 mDelegate，而字段初始化发生在
     * 构造器体之前，那时 mDelegate 还是 null。
     */
    private FrameRateManager mFrameRate;

    private FrameRateManager frameRate() {
        if (mFrameRate == null) mFrameRate = new FrameRateManager(getLogTag());
        return mFrameRate;
    }

    // ---- 构造器 ----

    public VKSurfaceView(Context context, VkRendererDelegate delegate) {
        super(context);
        mDelegate = delegate;
        init();
    }

    public VKSurfaceView(Context context, AttributeSet attrs, VkRendererDelegate delegate) {
        super(context, attrs);
        mDelegate = delegate;
        init();
    }

    private void init() {
        mDelegate.onPreviewChanged(true);
        getHolder().addCallback(this);
        setFocusable(true);
        setFocusableInTouchMode(true);
    }

    // ---- SurfaceHolder.Callback ----

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        if (!mReleased) mSurfaceHolder = holder;
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        if (mReleased) return;
        mWidth = width;
        mHeight = height;
        mSurfaceChangePending = true;
        updateSurfaceAndStart();
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        mSurfaceHolder = null;
        mSurfaceChangePending = false;
        Thread renderer = requestRendererStop();
        retireNativeResources(renderer);
        awaitSurfaceRendererStop(renderer);
    }

    private void updateSurfaceAndStart() {
        if (mReleased
                || mPaused
                || mRetiring
                || mSurfaceHolder == null
                || (mThread != null && !mRunning)) return;

        if (mSurfaceChangePending) {
            Surface surface = mSurfaceHolder.getSurface();
            if (surface == null || !surface.isValid() || mWidth <= 0 || mHeight <= 0) return;
            synchronized (mSceneLock) {
                onSceneResize(mWidth, mHeight);
                ensureRenderer();
                if (!mRendererCreated) return;
                if (mNativeSurfaceAlive) {
                    onSurfaceChangedNative(surface);
                } else {
                    onSurfaceCreatedNative(surface);
                    mNativeSurfaceAlive = true;
                }
            }
            mSurfaceChangePending = false;
        }
        startRenderer();
    }

    // ---- 触摸与可见性 ----

    /**
     * 预览路径的触摸转发。
     *
     * <p>场景与 GLES 预览同一套（{@code GLESPreviewView} 也是在这里转给 scene 的），
     * 所以这里不挑手势，整串事件都给 delegate；delegate 自己认识 ACTION_DOWN。
     * 场景还没建时不吃事件，让设置页照常滚动。
     */
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!mRetiring && mRendererCreated && mDelegate.getScene() != null) {
            synchronized (mSceneLock) {
                mDelegate.onTouchEvent(event);
            }
            return true;
        }
        return super.onTouchEvent(event);
    }

    /** 预览被挡住（切到别的页面）时，让场景停掉音频采集这类自己有生命周期的资源。 */
    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (mDelegate != null && !mReleased) {
            updateDelegateVisibility(visibility == VISIBLE);
        }
    }

    private void updateDelegateVisibility(boolean visible) {
        if (mRetiring) {
            mPendingVisibility = visible;
            return;
        }
        try {
            mDelegate.onVisibilityChanged(visible);
        } catch (RuntimeException e) {
            Log.e(getLogTag(), "Failed to update preview visibility", e);
        }
    }

    // ---- 公共生命周期 ----

    @Override
    public void resumeRenderer() {
        mPaused = false;
        updateSurfaceAndStart();
    }

    public void pauseRenderer() {
        stopRenderer();
    }

    @Override
    public void releaseRenderer() {
        if (mReleased) return;
        mReleased = true;
        mSurfaceHolder = null;
        mSurfaceChangePending = false;

        Thread renderer = requestRendererStop();
        updateDelegateVisibility(false);
        retireNativeResources(renderer);
    }

    private void retireNativeResources(Thread renderer) {
        if (mRetiring || !mRendererCreated || (!mNativeSurfaceAlive && !mReleased)) return;

        boolean destroySurface = mNativeSurfaceAlive;
        boolean destroyDevice = mReleased;
        mNativeSurfaceAlive = false;
        if (destroyDevice) mRendererCreated = false;
        mRetiring = true;
        new Thread(
                        () -> finishRetirement(renderer, destroySurface, destroyDevice),
                        getThreadName() + "-release")
                .start();
    }

    private void finishRetirement(Thread renderer, boolean destroySurface, boolean destroyDevice) {
        boolean interrupted = false;
        if (renderer != null) {
            while (renderer.isAlive()) {
                try {
                    renderer.join();
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
        }
        try {
            try {
                if (destroySurface) onSurfaceDestroyedNative();
            } finally {
                if (destroyDevice) destroyRenderer();
            }
        } catch (RuntimeException e) {
            Log.e(getLogTag(), "Failed to release Vulkan preview", e);
        } finally {
            mMainHandler.post(this::onRetirementFinished);
            if (interrupted) Thread.currentThread().interrupt();
        }
    }

    private void onRetirementFinished() {
        mRetiring = false;
        if (mPendingVisibility != null) {
            boolean visible = mPendingVisibility;
            mPendingVisibility = null;
            updateDelegateVisibility(visible);
        }
        if (mReleased) {
            retireNativeResources(mThread);
        } else {
            updateSurfaceAndStart();
        }
    }

    // ---- 渲染线程 ----

    @Override
    public void run() {
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
        } catch (Throwable ignored) {
        }

        try {
            while (mRunning) {
                long frameStart = SystemClock.uptimeMillis();
                frameRate().syncPerfSettingsIfNeeded(frameStart);

                try {
                    if (mRendererCreated && mDelegate.isReady()) {
                        synchronized (mSceneLock) {
                            if (mRunning) {
                                syncTexturesIfNeeded();
                                renderFrame();
                            }
                        }
                    }
                } catch (Exception e) {
                    // 单帧异常不能杀死渲染线程，否则壁纸会永久冻结
                    android.util.Log.e(getLogTag(), "renderFrame failed", e);
                }

                long frameCost = SystemClock.uptimeMillis() - frameStart;
                frameRate().recordFrameCost(frameCost);

                try {
                    Thread.sleep(frameRate().pacingSleepMs(frameCost));
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        } finally {
            // 线程退出时释放槽位，使 startRenderer 可以重新启动（异常/中断退出也能恢复）
            if (mThread == Thread.currentThread()) {
                mRunning = false;
                mThread = null;
                mMainHandler.post(this::updateSurfaceAndStart);
            }
        }
    }

    protected void startRenderer() {
        if (mThread != null || !mNativeSurfaceAlive) return;
        mRunning = true;
        mThread = new Thread(this, getThreadName());
        mThread.start();
    }

    /** public 是为了满足 {@link WallpaperPreview}；pauseRenderer() 本来就公开这一件事。 */
    @Override
    public void stopRenderer() {
        mPaused = true;
        requestRendererStop();
    }

    private Thread requestRendererStop() {
        Thread thread = mThread;
        mRunning = false;
        if (thread != null) thread.interrupt();
        return thread;
    }

    private void awaitSurfaceRendererStop(Thread thread) {
        if (thread != null) {
            try {
                thread.join(SURFACE_STOP_TIMEOUT_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (thread.isAlive()) {
                Log.w(
                        getLogTag(),
                        "Render thread is still stopping after " + SURFACE_STOP_TIMEOUT_MS + "ms");
            }
        }
    }

    // ---- 模板方法：全部转给 delegate ----

    @Override
    public Object getScene() {
        return mReleased ? null : mDelegate.getScene();
    }

    @Override
    public void setPreviewScroll(float page, int pages) {
        if (mReleased) return;
        float step = pages > 1 ? 1f / (pages - 1) : 0f;
        float xOffset = step * page;
        mDelegate.onScrollStep(step);
        mDelegate.onSceneOffset(xOffset, (int) (xOffset * Math.max(0, mWidth)));
    }

    protected void onSceneResize(int width, int height) {
        mDelegate.ensureScene(width, height);
    }

    protected void ensureRenderer() {
        if (mRendererCreated) return;
        mRendererCreated = mDelegate.createRenderer() != 0L;
    }

    protected void destroyRenderer() {
        mDelegate.destroyRenderer();
    }

    protected void onSurfaceCreatedNative(Surface surface) {
        mDelegate.onSurfaceCreated(surface, mWidth, mHeight);
    }

    protected void onSurfaceChangedNative(Surface surface) {
        mDelegate.onSurfaceChanged(surface, mWidth, mHeight);
    }

    protected void onSurfaceDestroyedNative() {
        mDelegate.onSurfaceDestroyed();
    }

    protected void syncTexturesIfNeeded() {
        mDelegate.syncTexturesIfNeeded();
    }

    protected void renderFrame() {
        mDelegate.renderFrame();
    }

    protected String getThreadName() {
        return mDelegate.logTag() + "PreviewThread";
    }

    protected String getLogTag() {
        return mDelegate.logTag();
    }
}
