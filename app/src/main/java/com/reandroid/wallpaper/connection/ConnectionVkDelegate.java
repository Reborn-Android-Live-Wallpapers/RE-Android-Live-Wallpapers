package com.reandroid.wallpaper.connection;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.MotionEvent;

import com.reandroid.plugin.VkPass;
import com.reandroid.plugin.VkPassFrame;
import com.reandroid.plugin.VkPassRendererDelegate;
import com.reandroid.plugin.VkPassScene;
import com.reandroid.utils.AssetLoader;
import com.reandroid.utils.Mat4;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Connection 的 VK 渲染器 —— 壁纸与预览共用。
 *
 * <p>场景逻辑与 GLES 版是同一份 {@link ConnectionScene}：构图、Wi-Fi 三态过渡、圆环帧动画、
 * 摆动与触摸命中都在那边，这里只负责把每帧的精灵四边形写成顶点。绘制顺序与
 * {@link ConnectionGL} 相同，按贴图组分成两个 pass：背景 + 装饰圆环（5 张贴图）→
 * 交互圆环（6 张贴图）。每个 pass 一次绑定它这一组的全部贴图，顶点里的贴图下标在片元
 * 着色器里选 —— 11 张贴图超过单个 pass 的 8 张上限，而通用 pass 的绑定在声明之后是静态的。
 *
 * <p>贴图按直通 alpha 采样，片元把贴图颜色乘顶点色（含整体透明度）后，用
 * {@code SRC_ALPHA / ONE_MINUS_SRC_ALPHA} 混合（颜色与 alpha 通道都如此），与 GLES 的
 * {@code glBlendFunc} 一致。
 */
final class ConnectionVkDelegate extends VkPassRendererDelegate {

    private static final String TAG = "ConnectionVK";

    /** 与 ConnectionGL 相同的四边形上限。 */
    private static final int MAX_QUADS = 64;

    private static final int VERTICES_PER_QUAD = 6;

    private static final int MAX_VERTICES = MAX_QUADS * VERTICES_PER_QUAD;

    /** x, y, u, v, r, g, b, a, 贴图下标。 */
    private static final int FLOATS_PER_VERTEX = 9;

    private static final int STRIDE_BYTES = FLOATS_PER_VERTEX * 4;

    /** 只有 mat4 uMvp。 */
    private static final int PUSH_FLOATS = 16;

    private static final int PUSH_BYTES = PUSH_FLOATS * 4;

    private static final int[] ATTRS = {2, 2, 4, 1};

    private static final String VERT_SHADER = "connection/shaders/Vulkan/connection_vk.vert.spv";
    private static final String BACKGROUND_FRAG =
            "connection/shaders/Vulkan/connection_vk_background.frag.spv";
    private static final String RING_FRAG = "connection/shaders/Vulkan/connection_vk_ring.frag.spv";

    private static final String BUF_BG_DECOR = "connection_bg_decor";
    private static final String BUF_RINGS = "connection_rings";

    /** 与 GLES 的 TEX_* 编号一致；前 5 张属于第一个 pass，后 6 张属于圆环 pass。 */
    private static final int TEX_BG_FREE = 0;

    private static final int TEX_BG_SECURE = 1;
    private static final int TEX_BG_NONE = 2;
    private static final int TEX_CIRCLE01 = 3;
    private static final int TEX_CIRCLE02 = 4;
    private static final int TEX_ITEM_FIRST = 5;
    private static final int TEXTURE_COUNT = 11;

    private static final int BG_DECOR_TEXTURE_COUNT = 5;
    private static final int RING_TEXTURE_COUNT = 6;

    private static final String[] TEXTURE_NAMES = {
        "connection_bg_free",
        "connection_bg_secure",
        "connection_bg_none",
        "connection_circle01",
        "connection_circle02",
        "connection_item01",
        "connection_item02",
        "connection_item03",
        "connection_item04",
        "connection_item05",
        "connection_item06",
    };

    private static final String[] TEXTURE_ASSETS = {
        "connection/drawable/bg_free.png",
        "connection/drawable/bg_secure.png",
        "connection/drawable/bg_none.png",
        "connection/drawable/bg_circle01.png",
        "connection/drawable/bg_circle02.png",
        "connection/drawable/item01.png",
        "connection/drawable/item02.png",
        "connection/drawable/item03.png",
        "connection/drawable/item04.png",
        "connection/drawable/item05.png",
        "connection/drawable/item06.png",
    };

    /** 与 ConnectionEngine 相同的 Wi-Fi 轮询间隔。 */
    private static final long WIFI_POLL_INTERVAL_MS = 10000L;

    /** 场景、顶点缓冲与尺寸会被主线程（触摸/滚动/尺寸）和渲染线程同时读写。 */
    private final Object mLock = new Object();

    private final ByteBuffer mBgDecorVertices = allocateVertices(MAX_VERTICES);
    private final ByteBuffer mRingVertices = allocateVertices(MAX_VERTICES);
    private final float[] mProj = new float[16];
    private final float[] mVkMvp = new float[16];
    private final float[] mPush = new float[PUSH_FLOATS];
    private final float[] mTint = new float[3];

    private volatile ConnectionScene mScene;
    private VkPassScene mVkScene;
    private VkPass mBgDecorPass;
    private VkPass mRingPass;

    private boolean mTexturesUploaded;

    private int mWidth;
    private int mHeight;
    private int mSceneWidth = -1;
    private int mSceneHeight = -1;
    private float mOffsetX;
    private boolean mPreview;

    private boolean mHasLastFrame;
    private long mLastFrameMs;

    /** 与 ConnectionEngine 一样：初始与重新可见时各轮询一次，之后每 10 秒一次。 */
    private volatile boolean mWifiPollPending = true;

    private long mLastWifiPollMs;

    ConnectionVkDelegate(Context context, SharedPreferences prefs) {
        super(context);
    }

    @Override
    public String logTag() {
        return TAG;
    }

    @Override
    public Object getScene() {
        return mScene;
    }

    @Override
    public boolean isReady() {
        return mScene != null;
    }

    @Override
    public void ensureScene(int width, int height) {
        if (width <= 0 || height <= 0) return;
        synchronized (mLock) {
            mWidth = width;
            mHeight = height;
            if (mScene == null) {
                mScene = new ConnectionScene();
                mScene.setOffset(mOffsetX);
            }
            if (width == mSceneWidth && height == mSceneHeight) return;
            mSceneWidth = width;
            mSceneHeight = height;
            mScene.resize(width, height);
            // 与 ConnectionGL 相同的投影：y=0 在顶部。
            Mat4.orthoM(mProj, 0f, width, height, 0f, -1f, 1f);
            // GL clip → Vulkan clip：y 取反，z 从 [-w, w] 映射到 [0, w]。
            Mat4.multiplyMM(mVkMvp, CLIP_CORRECTION, mProj);
        }
    }

    @Override
    public void onPreviewChanged(boolean preview) {
        synchronized (mLock) {
            mPreview = preview;
        }
    }

    @Override
    public void onVisibilityChanged(boolean visible) {
        synchronized (mLock) {
            // 与 ConnectionGL 的 stop()/start() 一致：恢复绘制时重新计帧间隔。
            mHasLastFrame = false;
            if (visible) {
                mWifiPollPending = true;
            }
        }
    }

    /** 桌面滚动比例；ConnectionGL.setOffset 只把 xOffset 转给场景。 */
    @Override
    public void onSceneOffset(float xOffset) {
        synchronized (mLock) {
            mOffsetX = xOffset;
            if (mScene != null) {
                mScene.setOffset(xOffset);
            }
        }
    }

    @Override
    public void onTouchEvent(MotionEvent event) {
        if (event == null) return;
        synchronized (mLock) {
            if (mScene == null) return;
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    mScene.touchDown(event.getX(), event.getY());
                    break;
                case MotionEvent.ACTION_MOVE:
                    mScene.touchMove(
                            event.getX(), event.getY(), event.getEventTime() - event.getDownTime());
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    mScene.touchUp();
                    break;
                default:
                    break;
            }
        }
    }

    /**
     * native 销毁后句柄就是野指针（{@code asRenderer} 是裸 cast），
     * 在基类动手之前把场景引用清掉，避免纹理上传拿到旧句柄。
     */
    @Override
    public void destroyRenderer() {
        synchronized (mLock) {
            mVkScene = null;
            mTexturesUploaded = false;
        }
        super.destroyRenderer();
    }

    @Override
    protected void buildScene(VkPassScene scene) {
        synchronized (mLock) {
            mVkScene = scene;
            // native 渲染器可能被销毁后重建：新场景里的纹理是空的，必须重新上传。
            mTexturesUploaded = false;
        }
        // 与 GLES 每帧 glClearColor(0, 0, 0, 1) 一致。
        scene.setClearColor(0f, 0f, 0f, 1f);
        // 默认采样器即 GL_LINEAR + CLAMP_TO_EDGE，与 loadTextureFromAsset(linear, false) 一致。
        for (String name : TEXTURE_NAMES) {
            scene.createTexture(name);
        }
        scene.createBuffer(BUF_BG_DECOR, STRIDE_BYTES, MAX_VERTICES, true);
        scene.createBuffer(BUF_RINGS, STRIDE_BYTES, MAX_VERTICES, true);

        mBgDecorPass = new VkPass(
                        VERT_SHADER,
                        BACKGROUND_FRAG,
                        ATTRS,
                        STRIDE_BYTES,
                        VkPass.TOPOLOGY_TRIANGLE_LIST,
                        VkPass.BLEND_ALPHA)
                .buffer(BUF_BG_DECOR, 0)
                .pushConstants(PUSH_BYTES)
                // 精确对应 GLES 的 glBlendFunc(SRC_ALPHA, ONE_MINUS_SRC_ALPHA)：
                // 颜色与 alpha 两个通道都用 SRC_ALPHA。
                .blendFactors(
                        VkPass.FACTOR_SRC_ALPHA,
                        VkPass.FACTOR_ONE_MINUS_SRC_ALPHA,
                        VkPass.FACTOR_SRC_ALPHA,
                        VkPass.FACTOR_ONE_MINUS_SRC_ALPHA);
        for (int i = 0; i < BG_DECOR_TEXTURE_COUNT; i++) {
            mBgDecorPass.texture(i, TEXTURE_NAMES[i]);
        }
        scene.add(mBgDecorPass);

        mRingPass = new VkPass(
                        VERT_SHADER,
                        RING_FRAG,
                        ATTRS,
                        STRIDE_BYTES,
                        VkPass.TOPOLOGY_TRIANGLE_LIST,
                        VkPass.BLEND_ALPHA)
                .buffer(BUF_RINGS, 0)
                .pushConstants(PUSH_BYTES)
                .blendFactors(
                        VkPass.FACTOR_SRC_ALPHA,
                        VkPass.FACTOR_ONE_MINUS_SRC_ALPHA,
                        VkPass.FACTOR_SRC_ALPHA,
                        VkPass.FACTOR_ONE_MINUS_SRC_ALPHA);
        for (int i = 0; i < RING_TEXTURE_COUNT; i++) {
            mRingPass.texture(i, TEXTURE_NAMES[TEX_ITEM_FIRST + i]);
        }
        scene.add(mRingPass);
    }

    @Override
    protected void updateFrame(VkPassFrame frame, long timeMs) {
        synchronized (mLock) {
            if (mScene == null || mWidth <= 0 || mHeight <= 0) {
                zeroAllPasses(frame);
                return;
            }
            ensureTexturesLocked();
            // 与 ConnectionEngine.drawFrame 相同：先轮询 Wi-Fi，再推进场景。
            pollWifiIfDueLocked();

            float dt = 0f;
            if (mHasLastFrame) {
                long deltaMs = timeMs - mLastFrameMs;
                if (deltaMs > 0L) {
                    dt = deltaMs / 1000f;
                }
            }
            mHasLastFrame = true;
            mLastFrameMs = timeMs;
            mScene.update(dt);

            System.arraycopy(mVkMvp, 0, mPush, 0, 16);
            drawBackgroundsAndDecor(frame);
            drawInteractiveRings(frame);
        }
    }

    private void zeroAllPasses(VkPassFrame frame) {
        frame.setVertexCount(mBgDecorPass, 0);
        frame.setVertexCount(mRingPass, 0);
    }

    // ─────────────────────────── 顶点写入 ───────────────────────────

    /** 绘制顺序与 ConnectionGL.drawBackgrounds → drawDecorRings 一致。 */
    private void drawBackgroundsAndDecor(VkPassFrame frame) {
        ByteBuffer out = mBgDecorVertices;
        out.clear();
        int vertexCount = 0;

        float scale = mScene.scale();
        float left = mScene.containerX() * scale;
        float right = left + mScene.canvasWidth() * scale;
        float bottom = mHeight;
        for (int i = 0; i < ConnectionScene.BG_COUNT; i++) {
            float alpha = mScene.backgroundOpacity(i);
            if (alpha <= 0.0001f) {
                continue;
            }
            vertexCount = addQuad(
                    out,
                    vertexCount,
                    left,
                    0f,
                    right,
                    bottom,
                    0f,
                    0f,
                    1f,
                    1f,
                    1f,
                    1f,
                    1f,
                    alpha,
                    TEX_BG_FREE + i);
        }

        float containerPx = mScene.containerX() * scale;
        for (int i = 0; i < ConnectionScene.DECOR_COUNT; i++) {
            float alpha = mScene.decorRingAlpha(i);
            if (alpha <= 0.0001f) {
                continue;
            }
            float cx = containerPx + mScene.decorRingX(i) * scale;
            float cy = mScene.decorRingY(i) * scale;
            float half = mScene.decorRingSize(i) * scale * 0.5f;
            mScene.decorRingColor(i, mTint);
            int image = mScene.decorRingImage(i);
            int texture = image == ConnectionScene.DECOR_CIRCLE_01 ? TEX_CIRCLE01 : TEX_CIRCLE02;
            vertexCount = addQuad(
                    out,
                    vertexCount,
                    cx - half,
                    cy - half,
                    cx + half,
                    cy + half,
                    0f,
                    0f,
                    1f,
                    1f,
                    mTint[0],
                    mTint[1],
                    mTint[2],
                    alpha,
                    texture);
        }

        if (vertexCount > 0) {
            frame.upload(BUF_BG_DECOR, out, vertexCount * STRIDE_BYTES);
        }
        frame.pushConstants(mBgDecorPass, mPush);
        frame.setVertexCount(mBgDecorPass, vertexCount);
    }

    /** 绘制顺序与 ConnectionGL.drawInteractiveRings 一致：逐环先 A 后 B。 */
    private void drawInteractiveRings(VkPassFrame frame) {
        ByteBuffer out = mRingVertices;
        out.clear();
        int vertexCount = 0;

        float scale = mScene.scale();
        float containerPx = mScene.containerX() * scale;
        for (int i = 0; i < ConnectionScene.RING_COUNT; i++) {
            float cx = containerPx + mScene.ringCenterX(i) * scale;
            float cy = mScene.ringCenterY(i) * scale;
            float half = mScene.ringSize(i) * scale * 0.5f;
            float flash = mScene.ringFlash(i);
            int frames = mScene.ringFrames(i);
            float frameStep = 1f / frames;

            float alphaA = mScene.ringOpacityA(i) * flash;
            if (alphaA > 0.0001f) {
                int frameIndex = mScene.ringFrameA(i);
                float v0 = frameIndex * frameStep;
                float v1 = (frameIndex + 1) * frameStep;
                // 场景的 item 编号 0..5 与圆环 pass 的 binding 0..5（item01..06）一致。
                vertexCount = addQuad(
                        out,
                        vertexCount,
                        cx - half,
                        cy - half,
                        cx + half,
                        cy + half,
                        0f,
                        v0,
                        1f,
                        v1,
                        1f,
                        flash,
                        flash,
                        alphaA,
                        mScene.ringItemA(i));
            }

            float alphaB = mScene.ringOpacityB(i) * flash;
            if (alphaB > 0.0001f) {
                vertexCount = addQuad(
                        out,
                        vertexCount,
                        cx - half,
                        cy - half,
                        cx + half,
                        cy + half,
                        0f,
                        0f,
                        1f,
                        frameStep,
                        1f,
                        flash,
                        flash,
                        alphaB,
                        mScene.ringItemB(i));
            }
        }

        if (vertexCount > 0) {
            frame.upload(BUF_RINGS, out, vertexCount * STRIDE_BYTES);
        }
        frame.pushConstants(mRingPass, mPush);
        frame.setVertexCount(mRingPass, vertexCount);
    }

    /**
     * 六个顶点写一个四边形，顺序与 ConnectionGL.addQuad 相同。
     * 容量按 GLES 相同的 64 个四边形给足，这里的越界检查只是防御。
     */
    private static int addQuad(
            ByteBuffer out,
            int vertexCount,
            float x0,
            float y0,
            float x1,
            float y1,
            float u0,
            float v0,
            float u1,
            float v1,
            float r,
            float g,
            float b,
            float a,
            int texture) {
        if (vertexCount + VERTICES_PER_QUAD > MAX_VERTICES) return vertexCount;
        putVertex(out, x0, y0, u0, v0, r, g, b, a, texture);
        putVertex(out, x1, y0, u1, v0, r, g, b, a, texture);
        putVertex(out, x1, y1, u1, v1, r, g, b, a, texture);
        putVertex(out, x0, y0, u0, v0, r, g, b, a, texture);
        putVertex(out, x1, y1, u1, v1, r, g, b, a, texture);
        putVertex(out, x0, y1, u0, v1, r, g, b, a, texture);
        return vertexCount + VERTICES_PER_QUAD;
    }

    private static void putVertex(
            ByteBuffer out,
            float x,
            float y,
            float u,
            float v,
            float r,
            float g,
            float b,
            float a,
            int texture) {
        out.putFloat(x)
                .putFloat(y)
                .putFloat(u)
                .putFloat(v)
                .putFloat(r)
                .putFloat(g)
                .putFloat(b)
                .putFloat(a)
                .putFloat(texture);
    }

    // ─────────────────────────── 资源 ───────────────────────────

    private static ByteBuffer allocateVertices(int vertexCount) {
        return ByteBuffer.allocateDirect(vertexCount * STRIDE_BYTES).order(ByteOrder.nativeOrder());
    }

    private void ensureTexturesLocked() {
        if (mTexturesUploaded || mVkScene == null) return;
        mTexturesUploaded = true;
        for (int i = 0; i < TEXTURE_COUNT; i++) {
            uploadTextureLocked(TEXTURE_NAMES[i], TEXTURE_ASSETS[i]);
        }
    }

    /**
     * GLES 用 {@code loadTextureFromAsset(..., linear=true, repeat=false)} 以直通 alpha 上传；
     * VK 的像素上传同样不预乘，采样后乘顶点色再做 SRC_ALPHA 混合。
     */
    private void uploadTextureLocked(String name, String asset) {
        Bitmap bitmap;
        try {
            bitmap = AssetLoader.decodeBitmap(context, asset);
        } catch (RuntimeException e) {
            Log.e(TAG, "decode failed: " + asset, e);
            return;
        }
        if (bitmap == null) return;

        Bitmap argb = bitmap.getConfig() == Bitmap.Config.ARGB_8888
                ? bitmap
                : bitmap.copy(Bitmap.Config.ARGB_8888, false);
        if (argb != bitmap) bitmap.recycle();
        if (argb == null) return;

        int width = argb.getWidth();
        int height = argb.getHeight();
        int[] pixels = new int[width * height];
        argb.getPixels(pixels, 0, width, 0, 0, width, height);
        argb.recycle();
        mVkScene.setTexture(name, pixels, width, height);
    }

    // ─────────────────────────── Wi-Fi ───────────────────────────

    /** 与 ConnectionEngine.pollWifiIfDue 相同的节拍；应用内预览不轮询，停在场景默认状态。 */
    private void pollWifiIfDueLocked() {
        if (mPreview || mScene == null) {
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (!mWifiPollPending && now - mLastWifiPollMs < WIFI_POLL_INTERVAL_MS) {
            return;
        }
        mWifiPollPending = false;
        mLastWifiPollMs = now;
        mScene.setWifiLevel(readWifiLevel());
    }

    @SuppressWarnings("deprecation")
    private int readWifiLevel() {
        try {
            Context appContext = context.getApplicationContext();
            if (appContext == null) {
                appContext = context;
            }
            WifiManager wifi = (WifiManager) appContext.getSystemService(Context.WIFI_SERVICE);
            if (wifi == null || !wifi.isWifiEnabled()) {
                return ConnectionScene.WIFI_NONE;
            }
            WifiInfo info = wifi.getConnectionInfo();
            if (info == null) {
                return ConnectionScene.WIFI_NONE;
            }
            int level = WifiManager.calculateSignalLevel(info.getRssi(), 3);
            if (level <= 0) {
                return ConnectionScene.WIFI_NONE;
            }
            if (level >= 2) {
                return ConnectionScene.WIFI_FREE;
            }
            return ConnectionScene.WIFI_SECURE;
        } catch (SecurityException e) {
            Log.w(TAG, "Wi-Fi state not accessible, falling back to none", e);
            return ConnectionScene.WIFI_NONE;
        } catch (RuntimeException e) {
            Log.w(TAG, "Failed to read Wi-Fi state, falling back to none", e);
            return ConnectionScene.WIFI_NONE;
        }
    }

    /**
     * GL clip → Vulkan clip：y 取反，z 从 [-w, w] 映射到 [0, w]。
     * 与其他 VK delegate 使用同一份矩阵。
     */
    private static final float[] CLIP_CORRECTION = {
        1, 0, 0, 0, 0, -1, 0, 0, 0, 0, 0.5f, 0, 0, 0, 0.5f, 1,
    };
}
