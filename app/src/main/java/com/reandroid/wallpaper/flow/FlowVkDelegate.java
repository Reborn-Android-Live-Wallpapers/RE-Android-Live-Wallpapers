package com.reandroid.wallpaper.flow;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.util.Log;
import android.view.MotionEvent;

import com.reandroid.plugin.VkPass;
import com.reandroid.plugin.VkPassFrame;
import com.reandroid.plugin.VkPassRendererDelegate;
import com.reandroid.plugin.VkPassScene;
import com.reandroid.utils.AssetLoader;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Random;

/**
 * Flow 的 VK 渲染器 —— 壁纸与预览共用。
 *
 * <p>所有布局、时钟、滚动滞后与触摸粒子仍在 {@link FlowScene} 里算，这里只把每帧的
 * 顶点与 push constant 喂给通用 pass 渲染器，绘制顺序与 GLES 版一致：
 * 全屏背景 → 光带平面（按场景下标）→ 触摸粒子。
 *
 * <p>光带平面在 GLES 里是一次 glDrawArrays 一个 draw、每片换一次贴图；通用 pass 的
 * 贴图绑定是静态的，所以竖屏 4 片与横屏 8 片各声明成一组 pass（共用 8 个顶点缓冲），
 * 每帧只把当前朝向那组设上顶点数，另一组设 0。旋转后不需要重建 native 渲染器。
 *
 * <p>混合与 GLES 的 glBlendFunc 相同：背景不混合；光带是
 * {@code SRC_ALPHA / ONE_MINUS_SRC_ALPHA}（RGBA 四个因子都给全）；粒子在着色器里
 * 输出预乘颜色，按 {@code ONE / ONE} 叠加。
 */
final class FlowVkDelegate extends VkPassRendererDelegate {

    private static final String TAG = "FlowVK";

    /** 背景顶点：x, y, u, v。 */
    private static final int BG_FLOATS = 4;

    private static final int BG_STRIDE = BG_FLOATS * 4;

    private static final int BG_VERTEX_COUNT = 6;

    /** 光带顶点：x, y, u, v。 */
    private static final int RIBBON_FLOATS = 4;

    private static final int RIBBON_STRIDE = RIBBON_FLOATS * 4;

    /** 粒子顶点：x, y, u, v, alpha。 */
    private static final int PARTICLE_FLOATS = 5;

    private static final int PARTICLE_STRIDE = PARTICLE_FLOATS * 4;

    private static final int VERTICES_PER_QUAD = 6;

    private static final int MAX_PARTICLES = FlowScene.MAX_PARTICLES;

    private static final int PARTICLE_MAX_VERTICES = MAX_PARTICLES * VERTICES_PER_QUAD;

    private static final int[] BG_ATTRS = {2, 2};

    private static final int[] RIBBON_ATTRS = {2, 2};

    private static final int[] PARTICLE_ATTRS = {2, 2, 1};

    /** 光带 push constant：mat4 + clock + lag + ripple RGB，21 个 float。 */
    private static final int RIPPLE_PUSH_FLOATS = 21;

    private static final int RIPPLE_PUSH_BYTES = RIPPLE_PUSH_FLOATS * 4;

    /** 粒子 push constant：viewport。 */
    private static final int PARTICLE_PUSH_FLOATS = 2;

    private static final int PARTICLE_PUSH_BYTES = PARTICLE_PUSH_FLOATS * 4;

    private static final String BG_VERT = "flow/shaders/Vulkan/flow_vk_bg.vert.spv";
    private static final String BG_FRAG = "flow/shaders/Vulkan/flow_vk_bg.frag.spv";
    private static final String RIPPLE_VERT = "flow/shaders/Vulkan/flow_vk_ripple.vert.spv";
    private static final String RIPPLE_FRAG = "flow/shaders/Vulkan/flow_vk_ripple.frag.spv";
    private static final String PARTICLE_VERT = "flow/shaders/Vulkan/flow_vk_particle.vert.spv";
    private static final String PARTICLE_FRAG = "flow/shaders/Vulkan/flow_vk_particle.frag.spv";

    private static final String BUF_BG = "flow_buf_bg";
    private static final String BUF_PARTICLE = "flow_buf_particle";

    private static final String TEX_BG = "flow_tex_bg";
    private static final String TEX_PARTICLE = "flow_tex_particle";

    private static final int RIBBON_TEXTURE_COUNT = FlowScene.RIBBON_TEXTURES.length;

    private static final String[] TEXTURE_NAMES = new String[RIBBON_TEXTURE_COUNT + 2];

    private static final String[] TEXTURE_ASSETS = new String[RIBBON_TEXTURE_COUNT + 2];

    static {
        TEXTURE_NAMES[0] = TEX_BG;
        TEXTURE_ASSETS[0] = FlowScene.BACKGROUND_TEXTURE;
        for (int i = 0; i < RIBBON_TEXTURE_COUNT; i++) {
            TEXTURE_NAMES[1 + i] = ribbonTextureName(i);
            TEXTURE_ASSETS[1 + i] = FlowScene.RIBBON_TEXTURES[i];
        }
        TEXTURE_NAMES[1 + RIBBON_TEXTURE_COUNT] = TEX_PARTICLE;
        TEXTURE_ASSETS[1 + RIBBON_TEXTURE_COUNT] = FlowScene.PARTICLE_TEXTURE;
    }

    /** 竖屏/横屏各平面绑定的贴图下标，直接问 FlowScene 取得，避免重复抄平面表。 */
    private static final int[] PORTRAIT_PLANE_TEXTURES = probePlaneTextures(false);

    private static final int[] LANDSCAPE_PLANE_TEXTURES = probePlaneTextures(true);

    private static final int MAX_PLANES =
            Math.max(PORTRAIT_PLANE_TEXTURES.length, LANDSCAPE_PLANE_TEXTURES.length);

    private static final int MAX_RIBBON_VERTICES = probeMaxRibbonVertices();

    /** GLES 背景四边形，顶点与 uv 原样照搬。 */
    private static final float[] BACKGROUND_VERTICES = {
        -1f, 1f, 0f, 0f, -1f, -1f, 0f, 1f, 1f, -1f, 1f, 1f, -1f, 1f, 0f, 0f, 1f, -1f, 1f, 1f, 1f,
        1f, 1f, 0f,
    };

    /**
     * GL clip → Vulkan clip：y 取反，z 从 [-w, w] 映射到 [0, w]。
     * 与其他 VK delegate 使用同一份矩阵。
     */
    private static final float[] CLIP_CORRECTION = {
        1, 0, 0, 0, 0, -1, 0, 0, 0, 0, 0.5f, 0, 0, 0, 0.5f, 1,
    };

    /** 场景、顶点缓冲与尺寸会被主线程（触摸/滚动/resize）和渲染线程同时读写。 */
    private final Object mLock = new Object();

    private final float[] mTempMvp = new float[16];

    private final float[] mClipMvp = new float[16];

    private final float[] mRipplePush = new float[RIPPLE_PUSH_FLOATS];

    private final float[] mParticlePush = new float[PARTICLE_PUSH_FLOATS];

    private final ByteBuffer mBgBuffer = allocate(BG_STRIDE, BG_VERTEX_COUNT);

    private final ByteBuffer[] mRibbonBuffers = new ByteBuffer[MAX_PLANES];

    private final ByteBuffer mParticleBuffer = allocate(PARTICLE_STRIDE, PARTICLE_MAX_VERTICES);

    private final int[] mRibbonVertexCounts = new int[MAX_PLANES];

    private volatile FlowScene mScene;

    private VkPassScene mPassScene;

    private VkPass mBgPass;

    private final VkPass[] mPortraitPasses = new VkPass[PORTRAIT_PLANE_TEXTURES.length];

    private final VkPass[] mLandscapePasses = new VkPass[LANDSCAPE_PLANE_TEXTURES.length];

    private VkPass mParticlePass;

    private boolean mTexturesUploaded;

    private int mWidth;

    private int mHeight;

    private int mSceneWidth;

    private int mSceneHeight;

    FlowVkDelegate(Context context, SharedPreferences prefs) {
        super(context);
        for (int i = 0; i < mRibbonBuffers.length; i++) {
            mRibbonBuffers[i] = allocate(RIBBON_STRIDE, MAX_RIBBON_VERTICES);
        }
        for (float value : BACKGROUND_VERTICES) {
            mBgBuffer.putFloat(value);
        }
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
            boolean created = false;
            if (mScene == null) {
                mScene = new FlowScene(new Random());
                created = true;
            }
            if (created || width != mSceneWidth || height != mSceneHeight) {
                mSceneWidth = width;
                mSceneHeight = height;
                mScene.resize(width, height);
                buildRibbonGeometryLocked();
            }
            if (created) {
                mScene.start();
            }
        }
    }

    /** 可见性恢复时与 GLES 的 start() 对齐滚动滞后，避免开局被拉偏。 */
    @Override
    public void onVisibilityChanged(boolean visible) {
        if (!visible) return;
        synchronized (mLock) {
            if (mScene != null) mScene.start();
        }
    }

    @Override
    public void onSceneOffset(float xOffset) {
        synchronized (mLock) {
            if (mScene != null) mScene.setOffset(xOffset);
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
                    mScene.touchMove(event.getX(), event.getY());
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
     * native 销毁后句柄就是野指针，在基类动手之前把场景描述引用清掉，
     * 避免纹理上传路径碰到旧句柄。
     */
    @Override
    public void destroyRenderer() {
        synchronized (mLock) {
            mPassScene = null;
        }
        super.destroyRenderer();
    }

    @Override
    protected void buildScene(VkPassScene scene) {
        synchronized (mLock) {
            mPassScene = scene;
            // native 渲染器可能被销毁后重建：新场景里的纹理是空的，必须重新上传。
            mTexturesUploaded = false;
            // 与 GLES 每帧 glClearColor 的颜色一致；背景四边形不透明，实际看不见清屏色。
            scene.setClearColor(0.55f, 0.73f, 0.68f, 1.0f);

            for (String name : TEXTURE_NAMES) {
                // 与 GLES 的 GLTextureUtils.loadTextureFromAsset(..., true, false) 一致：
                // 双线性过滤 + clamp_to_edge，无 mipmap。
                scene.createTexture(
                        name, VkPassScene.FILTER_LINEAR, VkPassScene.ADDRESS_CLAMP_TO_EDGE);
            }

            scene.createBuffer(BUF_BG, BG_STRIDE, BG_VERTEX_COUNT, true);
            for (int i = 0; i < MAX_PLANES; i++) {
                scene.createBuffer(ribbonBufferName(i), RIBBON_STRIDE, MAX_RIBBON_VERTICES, true);
            }
            scene.createBuffer(BUF_PARTICLE, PARTICLE_STRIDE, PARTICLE_MAX_VERTICES, true);

            mBgPass = scene.add(new VkPass(
                            BG_VERT,
                            BG_FRAG,
                            BG_ATTRS,
                            BG_STRIDE,
                            VkPass.TOPOLOGY_TRIANGLE_LIST,
                            VkPass.BLEND_NONE)
                    .buffer(BUF_BG, 0));
            mBgPass.texture(0, TEX_BG);

            for (int i = 0; i < mPortraitPasses.length; i++) {
                mPortraitPasses[i] = addRibbonPass(scene, i, PORTRAIT_PLANE_TEXTURES[i]);
            }
            for (int i = 0; i < mLandscapePasses.length; i++) {
                mLandscapePasses[i] = addRibbonPass(scene, i, LANDSCAPE_PLANE_TEXTURES[i]);
            }

            mParticlePass = scene.add(new VkPass(
                            PARTICLE_VERT,
                            PARTICLE_FRAG,
                            PARTICLE_ATTRS,
                            PARTICLE_STRIDE,
                            VkPass.TOPOLOGY_TRIANGLE_LIST,
                            VkPass.BLEND_ADDITIVE)
                    .buffer(BUF_PARTICLE, 0)
                    .pushConstants(PARTICLE_PUSH_BYTES)
                    .blendFactors(
                            VkPass.FACTOR_ONE, VkPass.FACTOR_ONE,
                            VkPass.FACTOR_ONE, VkPass.FACTOR_ONE));
            mParticlePass.texture(0, TEX_PARTICLE);
        }
    }

    private static VkPass addRibbonPass(VkPassScene scene, int bufferIndex, int textureIndex) {
        VkPass pass = new VkPass(
                        RIPPLE_VERT,
                        RIPPLE_FRAG,
                        RIBBON_ATTRS,
                        RIBBON_STRIDE,
                        VkPass.TOPOLOGY_TRIANGLE_STRIP,
                        VkPass.BLEND_ALPHA)
                .buffer(ribbonBufferName(bufferIndex), 0)
                .pushConstants(RIPPLE_PUSH_BYTES)
                .blendFactors(
                        VkPass.FACTOR_SRC_ALPHA, VkPass.FACTOR_ONE_MINUS_SRC_ALPHA,
                        VkPass.FACTOR_SRC_ALPHA, VkPass.FACTOR_ONE_MINUS_SRC_ALPHA);
        pass.texture(0, ribbonTextureName(textureIndex));
        scene.add(pass);
        return pass;
    }

    @Override
    protected void updateFrame(VkPassFrame frame, long timeMs) {
        synchronized (mLock) {
            if (mBgPass == null) return;
            if (mScene == null || mWidth <= 0 || mHeight <= 0) {
                zeroAllPasses(frame);
                return;
            }
            ensureTexturesLocked();

            /*
             * 与 GLES 壁纸/预览同一条时间线：两边都用 System.currentTimeMillis()。
             * 通用 VK 基类传进来的是 uptimeMillis，不能直接拿来推进场景时钟。
             */
            mScene.update(System.currentTimeMillis());

            drawBackground(frame);
            drawRibbons(frame);
            drawParticles(frame);
        }
    }

    private void drawBackground(VkPassFrame frame) {
        frame.upload(BUF_BG, mBgBuffer, BG_VERTEX_COUNT * BG_STRIDE);
        frame.setVertexCount(mBgPass, BG_VERTEX_COUNT);
    }

    private void drawRibbons(VkPassFrame frame) {
        boolean landscape = mScene.planeCount() == mLandscapePasses.length;
        VkPass[] active = landscape ? mLandscapePasses : mPortraitPasses;
        VkPass[] inactive = landscape ? mPortraitPasses : mLandscapePasses;
        int planeCount = mScene.planeCount();
        float clock = mScene.clock();
        float lag = mScene.shaderLag();
        float[] projection = mScene.projection();
        for (int i = 0; i < planeCount; i++) {
            FlowScene.Plane plane = mScene.plane(i);
            multiplyMM(mTempMvp, projection, mScene.modelMatrix(i));
            multiplyMM(mClipMvp, CLIP_CORRECTION, mTempMvp);
            System.arraycopy(mClipMvp, 0, mRipplePush, 0, 16);
            mRipplePush[16] = clock;
            mRipplePush[17] = lag;
            mRipplePush[18] = plane.rippleR;
            mRipplePush[19] = plane.rippleG;
            mRipplePush[20] = plane.rippleB;

            int vertexCount = mRibbonVertexCounts[i];
            frame.upload(ribbonBufferName(i), mRibbonBuffers[i], vertexCount * RIBBON_STRIDE);
            frame.pushConstants(active[i], mRipplePush);
            frame.setVertexCount(active[i], vertexCount);
        }
        for (VkPass pass : inactive) {
            frame.setVertexCount(pass, 0);
        }
    }

    private void drawParticles(VkPassFrame frame) {
        int count = mScene.particleCount();
        if (count == 0) {
            frame.setVertexCount(mParticlePass, 0);
            return;
        }
        mParticleBuffer.clear();
        int vertices = 0;
        for (int i = 0; i < count; i++) {
            float alpha = mScene.particleAlpha(i);
            float size = mScene.particleSize(i);
            if (alpha <= 0f || size <= 0f) {
                continue;
            }
            float x = mScene.particleX(i);
            float y = mScene.particleY(i);
            float half = size * 0.5f;
            if (x + half < 0f || x - half > mWidth || y + half < 0f || y - half > mHeight) {
                continue;
            }
            putParticleQuad(x - half, y - half, x + half, y + half, alpha);
            vertices += VERTICES_PER_QUAD;
        }
        frame.setVertexCount(mParticlePass, vertices);
        if (vertices == 0) {
            return;
        }
        mParticlePush[0] = mWidth;
        mParticlePush[1] = mHeight;
        frame.pushConstants(mParticlePass, mParticlePush);
        frame.upload(BUF_PARTICLE, mParticleBuffer, vertices * PARTICLE_STRIDE);
    }

    private void putParticleQuad(float x0, float y0, float x1, float y1, float alpha) {
        putParticleVertex(x0, y0, 0f, 0f, alpha);
        putParticleVertex(x1, y0, 1f, 0f, alpha);
        putParticleVertex(x1, y1, 1f, 1f, alpha);
        putParticleVertex(x0, y0, 0f, 0f, alpha);
        putParticleVertex(x1, y1, 1f, 1f, alpha);
        putParticleVertex(x0, y1, 0f, 1f, alpha);
    }

    private void putParticleVertex(float x, float y, float u, float v, float alpha) {
        mParticleBuffer.putFloat(x).putFloat(y).putFloat(u).putFloat(v).putFloat(alpha);
    }

    /** 与 FlowGL.buildRibbonGeometry 相同：每个平面一条 2 列 × (subdivideY+1) 行的三角带。 */
    private void buildRibbonGeometryLocked() {
        int planeCount = mScene.planeCount();
        for (int i = 0; i < planeCount; i++) {
            FlowScene.Plane plane = mScene.plane(i);
            ByteBuffer buffer = mRibbonBuffers[i];
            buffer.clear();
            float halfWidth = plane.width * 0.5f;
            float halfHeight = plane.height * 0.5f;
            // 与 FlowGL.buildRibbonGeometry 一致：局部原点在平面中心、y 向上、
            // 贴图左边缘对应局部 +x（u=1）。
            for (int row = 0; row <= plane.subdivideY; row++) {
                float v = row / (float) plane.subdivideY;
                float y = halfHeight * (1f - 2f * v);
                buffer.putFloat(-halfWidth).putFloat(y).putFloat(1f).putFloat(v);
                buffer.putFloat(halfWidth).putFloat(y).putFloat(0f).putFloat(v);
            }
            mRibbonVertexCounts[i] = 2 * (plane.subdivideY + 1);
        }
    }

    /** 列主序 4×4 相乘，不分配临时数组。 */
    private static void multiplyMM(float[] out, float[] a, float[] b) {
        for (int col = 0; col < 4; col++) {
            int bCol = col * 4;
            for (int row = 0; row < 4; row++) {
                out[bCol + row] = a[row] * b[bCol]
                        + a[4 + row] * b[bCol + 1]
                        + a[8 + row] * b[bCol + 2]
                        + a[12 + row] * b[bCol + 3];
            }
        }
    }

    private void zeroAllPasses(VkPassFrame frame) {
        frame.setVertexCount(mBgPass, 0);
        for (VkPass pass : mPortraitPasses) {
            if (pass != null) frame.setVertexCount(pass, 0);
        }
        for (VkPass pass : mLandscapePasses) {
            if (pass != null) frame.setVertexCount(pass, 0);
        }
        if (mParticlePass != null) frame.setVertexCount(mParticlePass, 0);
    }

    private void ensureTexturesLocked() {
        if (mTexturesUploaded || mPassScene == null) return;
        mTexturesUploaded = true;
        for (int i = 0; i < TEXTURE_NAMES.length; i++) {
            uploadTextureLocked(TEXTURE_NAMES[i], TEXTURE_ASSETS[i]);
        }
    }

    /**
     * GLES 侧用 {@code inPremultiplied = false} 解码后直接上传直通 alpha，这里同样不预乘；
     * 粒子贴图由片元着色器自己预乘后再按 ONE / ONE 叠加。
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
        mPassScene.setTexture(name, pixels, width, height);
    }

    private static String ribbonBufferName(int index) {
        return "flow_buf_ribbon" + index;
    }

    private static String ribbonTextureName(int index) {
        return "flow_tex_ribbon" + index;
    }

    private static ByteBuffer allocate(int strideBytes, int vertexCount) {
        return ByteBuffer.allocateDirect(strideBytes * vertexCount).order(ByteOrder.nativeOrder());
    }

    private static int[] probePlaneTextures(boolean landscape) {
        FlowScene probe = new FlowScene(new Random());
        if (landscape) {
            probe.resize((int) FlowScene.LANDSCAPE_DW, (int) FlowScene.LANDSCAPE_BASE_H);
        } else {
            probe.resize((int) FlowScene.PORTRAIT_DW, (int) FlowScene.PORTRAIT_BASE_H);
        }
        int[] indices = new int[probe.planeCount()];
        for (int i = 0; i < indices.length; i++) {
            indices[i] = probe.plane(i).textureIndex;
        }
        return indices;
    }

    private static int probeMaxRibbonVertices() {
        FlowScene probe = new FlowScene(new Random());
        int max = 0;
        for (int orientation = 0; orientation < 2; orientation++) {
            if (orientation == 0) {
                probe.resize((int) FlowScene.PORTRAIT_DW, (int) FlowScene.PORTRAIT_BASE_H);
            } else {
                probe.resize((int) FlowScene.LANDSCAPE_DW, (int) FlowScene.LANDSCAPE_BASE_H);
            }
            for (int i = 0; i < probe.planeCount(); i++) {
                int vertices = 2 * (probe.plane(i).subdivideY + 1);
                if (vertices > max) max = vertices;
            }
        }
        return max;
    }
}
