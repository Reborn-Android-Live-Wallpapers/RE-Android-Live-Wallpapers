package com.reandroid.plugin;

import android.app.WallpaperManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.opengl.EGL14;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.service.wallpaper.WallpaperService;
import android.util.Log;
import android.view.MotionEvent;
import android.view.SurfaceHolder;

import com.reandroid.settings.WallpaperSettings;
import com.reandroid.utils.AssetLoader;
import com.reandroid.vulkan.FrameRateManager;
import com.reandroid.wallpaper.BuildConfig;

import org.json.JSONObject;

import java.util.ArrayDeque;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Single-entry WallpaperService that dispatches to the currently selected plugin.
 * Replaces the ~30 individual service declarations in the manifest.
 */
public class ProxyWallpaperService extends WallpaperService {

    private static final String TAG = "ProxyWallpaper";
    private static final String PREFS_NAME = "proxy_wallpaper";
    private static final String KEY_PLUGIN_ID = "current_plugin_id";
    private static final String EXTERNAL_REMOVAL_FALLBACK = "grass";

    /** Set the active wallpaper plugin. Call this from the app UI before applying. */
    public static void setActivePlugin(Context context, String pluginId) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_PLUGIN_ID, pluginId)
                .apply();
    }

    public static String getActivePlugin(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_PLUGIN_ID, null);
    }

    public static void replaceRemovedWallpaper(Context context, String id) {
        if (id.equals(getActivePlugin(context))) {
            String fallback = null;
            for (String available : PluginResources.listWallpaperIds(context)) {
                JSONObject info = PluginResources.loadInfo(context, available);
                if (info == null
                        || info.optBoolean("hidden", false)
                        || info.optString("plugin").isEmpty()) continue;
                if (EXTERNAL_REMOVAL_FALLBACK.equals(available)) {
                    fallback = available;
                    break;
                }
                if (fallback == null) fallback = available;
            }
            setActivePlugin(context, fallback);
        }
    }

    @Override
    public Engine onCreateEngine() {
        return new ProxyEngine();
    }

    private class ProxyEngine extends Engine {

        private WallpaperPlugin mPlugin;
        private WallpaperEngine mEngine;
        private RenderThread mRenderThread;
        /** VK engine's own render thread, awaited before the surface is torn down. */
        private Thread mVkRenderThread;

        private boolean mVkReleasePending;
        private boolean mSurfaceCreated;
        private final Handler mMainHandler = new Handler(Looper.getMainLooper());
        private volatile boolean mVisible;
        private String mCurrentPluginId;
        /** 用户在设置页选中的插件 id；轮播模式下它固定是 rotation，子壁纸另由 mCurrentPluginId 记录。 */
        private String mConfiguredPluginId;

        private int mLastFormat;
        private int mLastWidth;
        private int mLastHeight;
        private final Object mLock = new Object();
        private final FrameRateManager mFrameRate = new FrameRateManager(TAG);

        private static final long ROTATION_CHECK_INTERVAL_MS = 5_000L;

        private final RotationShakeDetector mShakeDetector = new RotationShakeDetector();
        private SensorManager mShakeSensorManager;
        private final SensorEventListener mRotationShakeListener = new SensorEventListener() {
            @Override
            public void onSensorChanged(SensorEvent event) {
                if (mShakeSensorManager == null) return;
                float x = event.values[0];
                float y = event.values[1];
                float z = event.values[2];
                float gravity = SensorManager.GRAVITY_EARTH;
                if (mShakeDetector.onSample(
                        (x * x + y * y + z * z) / (gravity * gravity),
                        event.timestamp / 1_000_000L)) {
                    switchRotationOnShake();
                }
            }

            @Override
            public void onAccuracyChanged(Sensor sensor, int accuracy) {}
        };

        private final Runnable mRotationTick = new Runnable() {
            @Override
            public void run() {
                checkRotation();
            }
        };

        private final SharedPreferences.OnSharedPreferenceChangeListener mRotationPrefsListener =
                (prefs, key) -> mMainHandler.post(() -> {
                    if (!RotationPlaylist.KEY_SHAKE.equals(key) && mEngine != null) checkRotation();
                    updateRotationShakeListener();
                });

        /**
         * 平台报过不可见、但之后仍有回调（偏移 / surface / 触摸 / 指令）在驱动我们。
         *
         * <p>MIUI 的可见性事件是成串来的：实测打开一次应用，0.56 秒内回调 26 次，
         * 甚至出现同一毫秒内 true/false 成对。只要最后一个事件是 false 而壁纸其实
         * 正在显示，渲染循环就会永久停在 {@code mLock.wait()} 上 —— 表现就是
         * "壁纸卡住，进一次应用再退出来才动"。而其它回调说明系统正在用我们，那就该画。
         */
        private volatile boolean mDriven;
        /** 停泊的上限：就算没有任何事件，也会醒来重新判断一次，不会无限期卡住。 */
        private static final long PARK_TIMEOUT_MS = 2000L;

        private static final long SURFACE_STOP_TIMEOUT_MS = 500L;
        private static final long RENDER_RETRY_DELAY_MS = 1000L;

        @Override
        public void onCreate(SurfaceHolder surfaceHolder) {
            super.onCreate(surfaceHolder);
            setTouchEventsEnabled(true);
            getSharedPreferences(RotationPlaylist.PREFS_NAME, MODE_PRIVATE)
                    .registerOnSharedPreferenceChangeListener(mRotationPrefsListener);
            /*
             * 不在这里建引擎：此刻框架还没发 surfaceCreated，还没有可用的 surface，
             * 引擎拿不到 surface 就建不起 EGL。等 onSurfaceCreated —— 那才是"surface 可用"
             * 的权威信号（AOSP 的壁纸也在这一步建 EGL）。
             */
        }

        private void createEngine(String pluginId) {
            if (pluginId == null) {
                Log.e(TAG, "No plugin configured");
                return;
            }
            Log.d(TAG, "createEngine pluginId=" + pluginId);
            mCurrentPluginId = pluginId;

            try {
                mPlugin = loadPlugin(pluginId);
                if (mPlugin == null) {
                    Log.e(TAG, "Failed to load plugin: " + pluginId);
                    mCurrentPluginId = null;
                    return;
                }
                Context context = AssetLoader.forWallpaper(ProxyWallpaperService.this, pluginId);
                PluginHostImpl host = new PluginHostImpl(context, pluginId);
                mEngine = mPlugin.createEngine(context, host);
                if (mEngine == null) {
                    destroyEngine();
                } else {
                    mEngine.onCreate(getSurfaceHolder());
                    mEngine.setPreview(isPreview());
                    // 画布当前的 frame 才是权威，拿不到再退回上次记录的尺寸
                    int initW = mLastWidth, initH = mLastHeight;
                    boolean fromFrame = false;
                    android.graphics.Rect frame = getSurfaceHolder().getSurfaceFrame();
                    if (frame.width() > 0 && frame.height() > 0) {
                        initW = frame.width();
                        initH = frame.height();
                        fromFrame = true;
                    }
                    Log.d(
                            TAG,
                            "createEngine onSurfaceChanged: " + initW + "x" + initH + " (fromFrame="
                                    + fromFrame + ")");
                    if (initW > 0 && initH > 0) {
                        mEngine.onSurfaceChanged(getSurfaceHolder(), mLastFormat, initW, initH);
                    } else {
                        // 引擎自己有兜底（BasePluginEngine 会用保存的 holder 补发），别静默跳过
                        Log.w(TAG, "createEngine: 拿不到有效的画布尺寸，交给引擎自愈");
                    }
                }
            } catch (Exception | LinkageError e) {
                Log.e(TAG, "Plugin init failed", e);
                destroyEngine();
            }
        }

        private void destroyEngine() {
            mMainHandler.removeCallbacks(mRotationTick);
            stopRotationShakeListener();
            WallpaperEngine engine = mEngine;
            WallpaperPlugin plugin = mPlugin;
            mEngine = null;
            mPlugin = null;
            mCurrentPluginId = null;
            mConfiguredPluginId = null;
            if (mRenderThread != null) {
                if (!mRenderThread.stopRequested) {
                    mRenderThread.stopRequested = true;
                    mRenderThread.interrupt();
                    watchRenderStop(mRenderThread);
                }
                return;
            }
            if (engine instanceof BaseVKPluginEngine) {
                mVkReleasePending = true;
                mVkRenderThread = ((BaseVKPluginEngine) engine)
                        .destroyAsync(() -> mMainHandler.post(() -> {
                            releasePlugin(engine, plugin);
                            mVkRenderThread = null;
                            mVkReleasePending = false;
                            createEngineIfReady();
                        }));
                watchRenderStop(mVkRenderThread);
                return;
            }
            releaseEngine(engine, plugin);
        }

        private void releaseEngine(WallpaperEngine engine, WallpaperPlugin plugin) {
            if (engine != null) {
                try {
                    engine.onDestroy();
                } catch (Exception e) {
                    Log.e(TAG, "Plugin onDestroy crashed", e);
                }
                try {
                    engine.release();
                } catch (Exception e) {
                    Log.e(TAG, "Engine release failed", e);
                }
            }
            releasePlugin(engine, plugin);
        }

        private void releasePlugin(WallpaperEngine engine, WallpaperPlugin plugin) {
            try {
                if (plugin != null) plugin.release();
            } catch (Exception e) {
                Log.e(TAG, "Plugin release failed", e);
            } finally {
                if (engine != null) WallpaperSettings.clearSharedPreferences(engine);
            }
        }

        private void watchRenderStop(Thread thread) {
            if (thread != null) {
                mMainHandler.postDelayed(
                        () -> {
                            if (thread.isAlive()) Log.w(TAG, thread.getName() + " has not stopped");
                        },
                        PARK_TIMEOUT_MS);
            }
        }

        private void awaitSurfaceRendererStop(Thread thread) {
            if (thread != null) {
                try {
                    thread.join(SURFACE_STOP_TIMEOUT_MS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                if (thread.isAlive()) Log.w(TAG, "Surface destroyed while renderer is stopping");
            }
        }

        private void createEngineIfReady() {
            // Wait for the previous renderer to detach from the surface before reusing it.
            if (!mSurfaceCreated || mRenderThread != null || mVkReleasePending || mEngine != null) {
                return;
            }
            String activeId = getActivePlugin(ProxyWallpaperService.this);
            if (activeId == null) return;
            if (BuildConfig.USE_WALLPAPER_DEX
                    && PluginResources.loadInfo(ProxyWallpaperService.this, activeId) == null) {
                return;
            }
            mConfiguredPluginId = activeId;
            createEngine(resolveEnginePluginId(activeId));
            if (mEngine != null && mVisible) mEngine.onVisibilityChanged(true);
            ensureRenderThread();
            scheduleRotationTick();
            updateRotationShakeListener();
        }

        private String resolveEnginePluginId(String activeId) {
            if (!RotationPlaylist.PLUGIN_ID.equals(activeId)) return activeId;
            String child = RotationPlaylist.syncNow(
                    ProxyWallpaperService.this, System.currentTimeMillis());
            return child != null ? child : activeId;
        }

        private void scheduleRotationTick() {
            mMainHandler.removeCallbacks(mRotationTick);
            if (!mSurfaceCreated) return;
            if (!RotationPlaylist.PLUGIN_ID.equals(getActivePlugin(ProxyWallpaperService.this))) {
                return;
            }
            mMainHandler.postDelayed(mRotationTick, ROTATION_CHECK_INTERVAL_MS);
        }

        private void checkRotation() {
            if (!mSurfaceCreated) return;
            String activeId = getActivePlugin(ProxyWallpaperService.this);
            if (!RotationPlaylist.PLUGIN_ID.equals(activeId)) return;
            // 等上一轮引擎真正在销毁（GLES 渲染线程已请求停止 / VK 正在异步释放）时跳过本次；
            // 正常运行中的 GLES 壁纸 mRenderThread 一直非空，不能据此跳过轮播。
            if (mVkReleasePending || (mRenderThread != null && mRenderThread.stopRequested)) {
                scheduleRotationTick();
                return;
            }
            if (mEngine == null) {
                createEngineIfReady();
                return;
            }
            // MIUI 一类 ROM 会把可见性误报成 false；渲染仍在被驱动的画面也该继续按时轮播。
            if (!mVisible && !mDriven && !isPreview()) {
                scheduleRotationTick();
                return;
            }
            long now = System.currentTimeMillis();
            String desired = RotationPlaylist.syncNow(ProxyWallpaperService.this, now);
            String target = desired != null ? desired : RotationPlaylist.PLUGIN_ID;
            if (!target.equals(mCurrentPluginId)) {
                switchRotationChild(target);
                return;
            }
            scheduleRotationTick();
        }

        private void switchRotationChild(String target) {
            Log.i(TAG, "Rotation switch: " + mCurrentPluginId + " -> " + target);
            destroyEngine();
            createEngineIfReady();
        }

        private void updateRotationShakeListener() {
            if (!mSurfaceCreated
                    || !mVisible
                    || isPreview()
                    || mEngine == null
                    || !RotationPlaylist.PLUGIN_ID.equals(mConfiguredPluginId)) {
                stopRotationShakeListener();
                return;
            }
            SharedPreferences prefs =
                    getSharedPreferences(RotationPlaylist.PREFS_NAME, MODE_PRIVATE);
            if (!RotationPlaylist.isShakeEnabled(prefs)
                    || RotationPlaylist.selectedWallpapers(ProxyWallpaperService.this, prefs)
                                    .size()
                            < 2) {
                stopRotationShakeListener();
                return;
            }
            if (mShakeSensorManager != null) return;
            SensorManager manager = getSystemService(SensorManager.class);
            Sensor sensor =
                    manager != null ? manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) : null;
            if (sensor != null
                    && manager.registerListener(
                            mRotationShakeListener,
                            sensor,
                            SensorManager.SENSOR_DELAY_GAME,
                            mMainHandler)) {
                mShakeSensorManager = manager;
            }
        }

        private void stopRotationShakeListener() {
            if (mShakeSensorManager == null) return;
            mShakeSensorManager.unregisterListener(mRotationShakeListener);
            mShakeSensorManager = null;
            // Keep the cooldown across renderer replacements so a shake cannot skip two items.
            mShakeDetector.resetGesture();
        }

        private void switchRotationOnShake() {
            if (!RotationPlaylist.PLUGIN_ID.equals(getActivePlugin(ProxyWallpaperService.this))) {
                stopRotationShakeListener();
                return;
            }
            String target = RotationPlaylist.advanceOnShake(
                    ProxyWallpaperService.this, mCurrentPluginId, System.currentTimeMillis());
            if (target != null) switchRotationChild(target);
        }

        private void onRenderThreadFinished(RenderThread thread) {
            stopRotationShakeListener();
            mRenderThread = null;
            mEngine = null;
            mPlugin = null;
            mCurrentPluginId = null;
            thread.discardCallbacks();
            releaseEngine(thread.engine, thread.plugin);
            if (thread.stopRequested) {
                createEngineIfReady();
            } else if (mSurfaceCreated) {
                mMainHandler.postDelayed(this::createEngineIfReady, RENDER_RETRY_DELAY_MS);
            }
        }

        @Override
        public void onDestroy() {
            mSurfaceCreated = false;
            mMainHandler.removeCallbacks(mRotationTick);
            getSharedPreferences(RotationPlaylist.PREFS_NAME, MODE_PRIVATE)
                    .unregisterOnSharedPreferenceChangeListener(mRotationPrefsListener);
            destroyEngine();
            super.onDestroy();
        }

        @Override
        public void onVisibilityChanged(boolean visible) {
            Log.d(TAG, "onVisibilityChanged visible=" + visible + " engine=" + (mEngine != null));
            mVisible = visible;
            if (!visible) {
                // 一次"权威的隐藏"清掉驱动标记，下次重新累积。
                mDriven = false;
            }
            if (visible) {
                // Detect plugin ID change (user switched to a different wallpaper
                // via settings while this engine was running): recreate the engine.
                String activeId = getActivePlugin(ProxyWallpaperService.this);
                if (mEngine != null && !Objects.equals(activeId, mConfiguredPluginId)) {
                    Log.i(TAG, "Plugin changed: " + mConfiguredPluginId + " -> " + activeId);
                    destroyEngine();
                }
                if (mEngine == null) {
                    createEngineIfReady();
                    return;
                }
                if (RotationPlaylist.PLUGIN_ID.equals(activeId)) {
                    mMainHandler.post(this::checkRotation);
                }
            }
            forwardCallback(engine -> engine.onVisibilityChanged(visible));
            if (visible) ensureRenderThread();
            updateRotationShakeListener();
        }

        @Override
        public void onSurfaceCreated(SurfaceHolder holder) {
            super.onSurfaceCreated(holder);
            /*
             * 引擎在这里建。两种情况都靠这一步：
             *   - surface 销毁后重建（旋转、多窗口）：onSurfaceDestroyed 把 mEngine 置空了
             *   - 服务刚起：Engine.onCreate 时还没有 surface，故意不建（见那里）
             * 框架此刻已经保证 surface 可用，所以引擎能在 onCreate 里直接把 EGL 建起来。
             */
            mDriven = true;
            mSurfaceCreated = true;
            createEngineIfReady();
        }

        private void forwardCallback(Consumer<WallpaperEngine> action) {
            forwardCallback(new EngineCallback(action, null));
        }

        private void forwardCallback(EngineCallback callback) {
            RenderThread renderer = mRenderThread;
            if (mEngine == null) {
                callback.discard();
            } else if (renderer != null) {
                renderer.enqueue(callback);
            } else {
                callback.deliver(mEngine);
            }
        }

        @Override
        public void onSurfaceChanged(SurfaceHolder holder, int format, int width, int height) {
            Log.d(
                    TAG,
                    "ProxyEngine.onSurfaceChanged: " + width + "x" + height + " engine="
                            + (mEngine != null));
            mLastFormat = format;
            mLastWidth = width;
            mLastHeight = height;
            // 系统在给我们配 surface，等于说这块画面在用（见 mDriven）。
            mDriven = true;
            boolean preview = isPreview();
            forwardCallback(engine -> {
                engine.setPreview(preview);
                engine.onSurfaceChanged(holder, format, width, height);
            });
        }

        @Override
        public void onSurfaceDestroyed(SurfaceHolder holder) {
            mSurfaceCreated = false;
            destroyEngine();
            awaitSurfaceRendererStop(mRenderThread != null ? mRenderThread : mVkRenderThread);
            super.onSurfaceDestroyed(holder);
        }

        @Override
        public void onOffsetsChanged(
                float xOffset,
                float yOffset,
                float xOffsetStep,
                float yOffsetStep,
                int xPixelOffset,
                int yPixelOffset) {
            // 桌面在滚动就是在用它 —— 顺带把可能停泊住的渲染循环叫醒（见 mDriven）。
            mDriven = true;
            forwardCallback(engine -> engine.onOffsetsChanged(
                    xOffset, yOffset, xOffsetStep, yOffsetStep, xPixelOffset, yPixelOffset));
        }

        @Override
        public void onTouchEvent(MotionEvent event) {
            // 摸得到就说明它在屏幕上（见 mDriven）。
            mDriven = true;
            if (mEngine == null) return;
            if (mRenderThread == null) {
                forwardCallback(engine -> engine.onTouchEvent(event));
                return;
            }
            MotionEvent copy = MotionEvent.obtain(event);
            forwardCallback(new EngineCallback(engine -> engine.onTouchEvent(copy), copy::recycle));
        }

        @Override
        public Bundle onCommand(
                String action, int x, int y, int z, Bundle extras, boolean resultRequested) {
            /*
             * 桌面上的点击是从这条路进来的（预览才走 onTouchEvent —— 见各壁纸里"仅在预览模式接管，
             * 桌面继续走 onCommand"的注释），所以它和另外四个回调一样能证明"这块画面在用"，
             * 也就要一并把可能停泊住的渲染循环叫醒。少了这一步，平台误报不可见时点一下壁纸
             * 要等 PARK_TIMEOUT_MS 才见效果。
             *
             * 只认交互类命令：平台还会发内部命令（冻结之类），那些不能当"在用"。
             * 这三个常量由 WallpaperManager 暴露，平台侧一共就这三个。
             */
            if (WallpaperManager.COMMAND_TAP.equals(action)
                    || WallpaperManager.COMMAND_SECONDARY_TAP.equals(action)
                    || WallpaperManager.COMMAND_DROP.equals(action)) {
                mDriven = true;
            }
            Bundle args = extras == null || mRenderThread == null ? extras : new Bundle(extras);
            forwardCallback(engine -> engine.onCommand(action, x, y, z, args));
            return null;
        }

        private void ensureRenderThread() {
            if (mRenderThread != null || mEngine == null) return;
            /*
             * 引擎自带渲染线程时，宿主这条循环没事可做 —— 它的 drawFrame 是空实现，
             * 起起来只会空转（VK 插件就是如此：它有自己的 GalaxyVKThread 之类）。
             * 生命周期事件照旧转发给它，它自己会起停。
             */
            if (mEngine.isSelfDriven()) {
                Log.d(TAG, "引擎自带渲染线程，宿主不驱动");
                return;
            }
            mRenderThread = new RenderThread(mEngine, mPlugin);
            mRenderThread.start();
        }

        private final class RenderThread extends Thread {
            private final WallpaperEngine engine;
            private final WallpaperPlugin plugin;
            // Only queue operations and parking use mLock. Plugin code can block in EGL.
            private final ArrayDeque<EngineCallback> callbacks = new ArrayDeque<>();
            private volatile boolean stopRequested;

            RenderThread(WallpaperEngine engine, WallpaperPlugin plugin) {
                super("ProxyEngineRenderer");
                this.engine = engine;
                this.plugin = plugin;
            }

            void enqueue(EngineCallback callback) {
                synchronized (mLock) {
                    callbacks.addLast(callback);
                    mLock.notifyAll();
                }
            }

            private void deliverCallbacks() {
                while (!stopRequested) {
                    EngineCallback callback;
                    synchronized (mLock) {
                        callback = callbacks.pollFirst();
                    }
                    if (callback == null) return;
                    if (stopRequested) {
                        callback.discard();
                    } else {
                        callback.deliver(engine);
                    }
                }
            }

            // Called on the main thread after the worker stops consuming the queue.
            void discardCallbacks() {
                for (EngineCallback callback : callbacks) callback.discard();
                callbacks.clear();
            }

            @Override
            public void run() {
                try {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY);
                    render();
                } catch (RuntimeException e) {
                    Log.e(TAG, "Render thread crashed", e);
                } finally {
                    try {
                        EGL14.eglReleaseThread();
                    } finally {
                        mMainHandler.post(() -> onRenderThreadFinished(this));
                    }
                }
            }

            private void render() {
                int frameCount = 0;
                int lastFrameRateHint = 0;
                boolean rendering = false;
                while (!stopRequested) {
                    deliverCallbacks();
                    if (stopRequested) break;
                    if (mVisible || mDriven) {
                        if (!rendering) {
                            rendering = true;
                            Log.d(TAG, "渲染恢复: visible=" + mVisible + " driven=" + mDriven);
                        }
                        long frameStart = System.currentTimeMillis();
                        mFrameRate.syncPerfSettingsIfNeeded(frameStart);
                        // 目标帧率变了才重新告诉系统（每秒最多一次，不是每帧）
                        int hintFps = mFrameRate.getTargetFps();
                        if (hintFps != lastFrameRateHint) {
                            lastFrameRateHint = hintFps;
                            SurfaceHolder sh = getSurfaceHolder();
                            FrameRateManager.applySurfaceFrameRateHint(
                                    sh != null ? sh.getSurface() : null, hintFps);
                        }
                        if (!stopRequested) {
                            try {
                                engine.drawFrame(frameStart);
                                if (++frameCount == 60) {
                                    Log.d(TAG, "Rendered 60 frames OK");
                                    frameCount = 0;
                                }
                            } catch (Exception e) {
                                // 单帧异常不应杀死渲染线程，否则壁纸会永久冻结。
                                Log.e(TAG, "drawFrame crashed", e);
                            }
                        }
                        long frameCost = System.currentTimeMillis() - frameStart;
                        mFrameRate.recordFrameCost(frameCost);
                        long sleepMs = mFrameRate.pacingSleepMs(frameCost);
                        try {
                            Thread.sleep(sleepMs);
                        } catch (InterruptedException ignored) {
                        }
                    } else {
                        if (rendering) {
                            rendering = false;
                            Log.d(TAG, "渲染停泊: 平台报不可见且无其它回调");
                        }
                        synchronized (mLock) {
                            try {
                                if (!stopRequested
                                        && !mVisible
                                        && !mDriven
                                        && callbacks.isEmpty()) {
                                    mLock.wait(PARK_TIMEOUT_MS);
                                }
                            } catch (InterruptedException ignored) {
                            }
                        }
                    }
                }
            }
        }

        private WallpaperPlugin loadPlugin(String pluginId) throws Exception {
            // Read info.json for plugin class name
            String className = null;
            String pluginVk = null;
            JSONObject json = PluginResources.loadInfo(ProxyWallpaperService.this, pluginId);
            if (json != null) {
                className = json.optString("plugin", null);
                pluginVk = json.optString("pluginVk", null);
            }

            // Check for Vulkan renderer preference, but only where Vulkan can actually run
            if (pluginVk != null) {
                SharedPreferences prefs =
                        getSharedPreferences("plugin_" + pluginId, Context.MODE_PRIVATE);
                if (prefs.getBoolean("use_vulkan", false) && VulkanSupport.isSupported()) {
                    className = pluginVk;
                }
            }

            if (className == null) {
                // Fallback naming convention
                String capId = pluginId.substring(0, 1).toUpperCase() + pluginId.substring(1);
                className = "com.reandroid.wallpaper." + pluginId + "." + capId + "Plugin";
            }

            Class<?> clazz = PluginClasses.load(ProxyWallpaperService.this, pluginId, className);
            return (WallpaperPlugin) clazz.getDeclaredConstructor().newInstance();
        }
    }

    private static final class EngineCallback {
        private final Consumer<WallpaperEngine> action;
        private final Runnable cleanup;

        EngineCallback(Consumer<WallpaperEngine> action, Runnable cleanup) {
            this.action = action;
            this.cleanup = cleanup;
        }

        void deliver(WallpaperEngine engine) {
            try {
                action.accept(engine);
            } catch (Exception e) {
                Log.e(TAG, "Plugin callback crashed", e);
            } finally {
                discard();
            }
        }

        void discard() {
            if (cleanup != null) cleanup.run();
        }
    }

    private static class PluginHostImpl implements WallpaperPluginHost {
        private final Context mContext;
        private final String mPluginId;

        PluginHostImpl(Context context, String pluginId) {
            mContext = context.getApplicationContext();
            mPluginId = pluginId;
        }

        @Override
        public SharedPreferences getSharedPreferences() {
            return getSharedPreferences(mPluginId);
        }

        @Override
        public SharedPreferences getSharedPreferences(String pluginId) {
            return mContext.getSharedPreferences("plugin_" + pluginId, Context.MODE_PRIVATE);
        }

        @Override
        public Context getContext() {
            return mContext;
        }
    }
}
