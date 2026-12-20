package com.reandroid.wallpaper.spark;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.util.Log;

import com.reandroid.plugin.VkPass;
import com.reandroid.plugin.VkPassFrame;
import com.reandroid.plugin.VkPassRendererDelegate;
import com.reandroid.plugin.VkPassScene;
import com.reandroid.utils.AssetLoader;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Sparks 的 VK 渲染器 —— 壁纸与预览共用。
 *
 * 时间线、布局与矩阵全部沿用 {@link SparkScene}，这里只重做 {@link SparkGL} 的绘制：
 * pass 顺序与 GLES 相同（洋红背景 → 11 条 ripple 流光 → 4×4 爆炸星芒），混合也一一对应。
 * 每条流光平面的 31 行条带顶点在构建期展开成 180 个三角形列表顶点，顶点着色器里做与
 * GLES 相同的正弦横摆；逐平面的参数（MVP、系数、图集 UV 矩形）走 push constant。
 *
 * 三张贴图在 GLES 里都是线性过滤、CLAMP_TO_EDGE、直通 alpha 解码，这里保持同样的
 * 采样方式与像素，不补预乘，片元着色器与混合因子与 GLES 相同。
 */
public final class SparkVkDelegate extends VkPassRendererDelegate {

    private static final String TAG = "SparkVK";

    /** x, y, u, v，与 GLES 的 aPos / aUV 顺序一致。 */
    private static final int FLOATS_PER_VERTEX = 4;

    private static final int VERTEX_BYTES = FLOATS_PER_VERTEX * 4;

    private static final int[] ATTRIBS = {2, 2};

    private static final int VERTICES_PER_QUAD = 6;

    /** 30 段条带展开成三角形列表：每段 2 个三角形、6 个顶点。 */
    private static final int RIPPLE_VERTICES = SparkScene.SUBDIVIDE_Y * 6;

    /** push constant：mat4 + vec4 objectColor + vec4 uvRect + float clock。 */
    private static final int RIPPLE_PUSH_FLOATS = 16 + 4 + 4 + 1;

    private static final int RIPPLE_PUSH_BYTES = RIPPLE_PUSH_FLOATS * 4;

    /** push constant：mat4 + vec4 uvRect + vec4 color。 */
    private static final int SPRITE_PUSH_FLOATS = 16 + 4 + 4;

    private static final int SPRITE_PUSH_BYTES = SPRITE_PUSH_FLOATS * 4;

    private static final String RIPPLE_VERT = "shaders/spark_vk_ripple.vert.spv";
    private static final String RIPPLE_FRAG = "shaders/spark_vk_ripple.frag.spv";
    private static final String SPRITE_VERT = "shaders/spark_vk_sprite.vert.spv";
    private static final String SPRITE_FRAG = "shaders/spark_vk_sprite.frag.spv";

    private static final String TEX_BG = "spark_bg";
    private static final String TEX_EXPLOSION = "spark_explosion";
    private static final String TEX_LINE = "spark_line";

    private static final String ASSET_BG = "spark/drawable/bg2.png";
    private static final String ASSET_EXPLOSION = "spark/drawable/explosion_big.png";
    private static final String ASSET_LINE = "spark/drawable/line_sheet.png";

    private static final String BUF_BG = "spark_bg_quad";
    private static final String BUF_PLANE = "spark_plane";
    private static final String BUF_EXPLOSION = "spark_explosion_quad";

    /**
     * GLES 的 glBlendFunc(SRC_ALPHA, ONE_MINUS_SRC_ALPHA) 对颜色与 alpha 同时生效，
     * 与 VkPass.BLEND_ALPHA 默认的 alpha 因子不同，这里显式给出四个因子。
     */
    private static final int[] BLEND_PLANE = {
        VkPass.FACTOR_SRC_ALPHA,
        VkPass.FACTOR_ONE_MINUS_SRC_ALPHA,
        VkPass.FACTOR_SRC_ALPHA,
        VkPass.FACTOR_ONE_MINUS_SRC_ALPHA,
    };

    /** GLES 的 glBlendFunc(SRC_ALPHA, ONE)：白色星芒按 alpha 叠加。 */
    private static final int[] BLEND_EXPLOSION = {
        VkPass.FACTOR_SRC_ALPHA, VkPass.FACTOR_ONE, VkPass.FACTOR_SRC_ALPHA, VkPass.FACTOR_ONE,
    };

    /** 桌面滚动、尺寸变化可能来自主线程，与渲染线程的 updateFrame 共用场景。 */
    private final Object mLock = new Object();

    private volatile SparkScene mScene;

    private int mWidth;
    private int mHeight;
    private float mOffset;

    private VkPass mBgPass;
    private final VkPass[] mPlanePasses = new VkPass[SparkScene.PLANE_COUNT];
    private VkPass mExplosionPass;

    private ByteBuffer mBgBuffer;
    private ByteBuffer mPlaneBuffer;
    private ByteBuffer mExplosionBuffer;

    private final float[] mSpritePush = new float[SPRITE_PUSH_FLOATS];
    private final float[] mRipplePush = new float[RIPPLE_PUSH_FLOATS];
    private final float[] mUvRect = new float[4];

    public SparkVkDelegate(Context context, SharedPreferences prefs) {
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
            boolean resized = mScene == null || width != mWidth || height != mHeight;
            mWidth = width;
            mHeight = height;
            if (mScene == null) {
                mScene = new SparkScene();
                mScene.setOffset(mOffset);
            }
            if (resized) {
                mScene.resize(width, height);
            }
        }
    }

    @Override
    public void onSceneOffset(float xOffset) {
        synchronized (mLock) {
            mOffset = xOffset;
            if (mScene != null) mScene.setOffset(xOffset);
        }
    }

    @Override
    protected void buildScene(VkPassScene scene) {
        // 与 SparkGL 每帧 glClearColor 的颜色一致。
        scene.setClearColor(0.478f, 0.071f, 0.251f, 1f);

        // 默认采样器即线性过滤 + CLAMP_TO_EDGE，与 GLES 的 loadTextureFromAsset(..., true, false) 相同。
        scene.createTexture(TEX_BG);
        scene.createTexture(TEX_EXPLOSION);
        scene.createTexture(TEX_LINE);
        uploadTexture(scene, TEX_BG, ASSET_BG);
        uploadTexture(scene, TEX_EXPLOSION, ASSET_EXPLOSION);
        uploadTexture(scene, TEX_LINE, ASSET_LINE);

        scene.createBuffer(BUF_BG, VERTEX_BYTES, VERTICES_PER_QUAD, true);
        scene.createBuffer(BUF_PLANE, VERTEX_BYTES, RIPPLE_VERTICES, true);
        scene.createBuffer(BUF_EXPLOSION, VERTEX_BYTES, VERTICES_PER_QUAD, true);

        mBgBuffer = allocate(VERTICES_PER_QUAD);
        mPlaneBuffer = allocate(RIPPLE_VERTICES);
        mExplosionBuffer = allocate(VERTICES_PER_QUAD);
        writePlaneMesh(mPlaneBuffer);
        writeExplosionMesh(mExplosionBuffer);

        mBgPass = scene.add(new VkPass(
                        SPRITE_VERT,
                        SPRITE_FRAG,
                        ATTRIBS,
                        VERTEX_BYTES,
                        VkPass.TOPOLOGY_TRIANGLE_LIST,
                        VkPass.BLEND_NONE)
                .buffer(BUF_BG, 0)
                .pushConstants(SPRITE_PUSH_BYTES));
        mBgPass.texture(0, TEX_BG);

        // 11 条流光共用同一份局部网格，逐平面只换 push constant。
        for (int i = 0; i < SparkScene.PLANE_COUNT; i++) {
            VkPass pass = scene.add(new VkPass(
                            RIPPLE_VERT,
                            RIPPLE_FRAG,
                            ATTRIBS,
                            VERTEX_BYTES,
                            VkPass.TOPOLOGY_TRIANGLE_LIST,
                            VkPass.BLEND_ALPHA)
                    .buffer(BUF_PLANE, 0)
                    .pushConstants(RIPPLE_PUSH_BYTES)
                    .blendFactors(BLEND_PLANE[0], BLEND_PLANE[1], BLEND_PLANE[2], BLEND_PLANE[3]));
            pass.texture(0, TEX_LINE);
            mPlanePasses[i] = pass;
        }

        mExplosionPass = scene.add(new VkPass(
                        SPRITE_VERT,
                        SPRITE_FRAG,
                        ATTRIBS,
                        VERTEX_BYTES,
                        VkPass.TOPOLOGY_TRIANGLE_LIST,
                        VkPass.BLEND_ADDITIVE)
                .buffer(BUF_EXPLOSION, 0)
                .pushConstants(SPRITE_PUSH_BYTES)
                .blendFactors(
                        BLEND_EXPLOSION[0],
                        BLEND_EXPLOSION[1],
                        BLEND_EXPLOSION[2],
                        BLEND_EXPLOSION[3]));
        mExplosionPass.texture(0, TEX_EXPLOSION);
    }

    @Override
    protected void updateFrame(VkPassFrame frame, long timeMs) {
        synchronized (mLock) {
            if (mScene == null || mWidth <= 0 || mHeight <= 0) {
                zeroAllPasses(frame);
                return;
            }
            mScene.update(timeMs);
            drawBackground(frame);
            drawPlanes(frame);
            drawExplosion(frame);
        }
    }

    private void drawBackground(VkPassFrame frame) {
        float width = mScene.backgroundWidth();
        float height = mScene.backgroundHeight();
        mBgBuffer.clear();
        putVertex(mBgBuffer, 0f, 0f, 0f, 0f);
        putVertex(mBgBuffer, width, 0f, 1f, 0f);
        putVertex(mBgBuffer, width, height, 1f, 1f);
        putVertex(mBgBuffer, 0f, 0f, 0f, 0f);
        putVertex(mBgBuffer, width, height, 1f, 1f);
        putVertex(mBgBuffer, 0f, height, 0f, 1f);
        frame.upload(BUF_BG, mBgBuffer, VERTICES_PER_QUAD * VERTEX_BYTES);

        mScene.writeBackgroundMvp(mSpritePush);
        // uUvRect = (0, 0, 1, 1)，uColor = (1, 1, 1, 1)
        mSpritePush[16] = 0f;
        mSpritePush[17] = 0f;
        mSpritePush[18] = 1f;
        mSpritePush[19] = 1f;
        mSpritePush[20] = 1f;
        mSpritePush[21] = 1f;
        mSpritePush[22] = 1f;
        mSpritePush[23] = 1f;
        frame.pushConstants(mBgPass, mSpritePush);
        frame.setVertexCount(mBgPass, VERTICES_PER_QUAD);
    }

    private void drawPlanes(VkPassFrame frame) {
        frame.upload(BUF_PLANE, mPlaneBuffer, RIPPLE_VERTICES * VERTEX_BYTES);
        float clock = mScene.clock();
        for (int i = 0; i < SparkScene.PLANE_COUNT; i++) {
            SparkScene.Plane plane = mScene.plane(i);
            float[] mvp = mScene.planeMvp(i);
            System.arraycopy(mvp, 0, mRipplePush, 0, 16);
            // 与着色器一致：mat4、objectColor、uvRect、clock（clock 放最后避免对齐填充）。
            mRipplePush[16] = plane.colorR;
            mRipplePush[17] = plane.colorG;
            mRipplePush[18] = plane.colorB;
            mRipplePush[19] = 1f;
            mScene.planeUvRect(i, mUvRect);
            mRipplePush[20] = mUvRect[0];
            mRipplePush[21] = mUvRect[1];
            mRipplePush[22] = mUvRect[2];
            mRipplePush[23] = mUvRect[3];
            mRipplePush[24] = clock;
            VkPass pass = mPlanePasses[i];
            frame.pushConstants(pass, mRipplePush);
            frame.setVertexCount(pass, RIPPLE_VERTICES);
        }
    }

    private void drawExplosion(VkPassFrame frame) {
        float opacity = mScene.explosionOpacity();
        if (!mScene.explosionActive() || opacity <= 0f) {
            frame.setVertexCount(mExplosionPass, 0);
            return;
        }
        frame.upload(BUF_EXPLOSION, mExplosionBuffer, VERTICES_PER_QUAD * VERTEX_BYTES);

        mScene.writeExplosionMvp(mSpritePush);
        SparkScene.explosionUvRect(mScene.explosionFrame(), mUvRect);
        mSpritePush[16] = mUvRect[0];
        mSpritePush[17] = mUvRect[1];
        mSpritePush[18] = mUvRect[2];
        mSpritePush[19] = mUvRect[3];
        mSpritePush[20] = 1f;
        mSpritePush[21] = 1f;
        mSpritePush[22] = 1f;
        mSpritePush[23] = opacity;
        frame.pushConstants(mExplosionPass, mSpritePush);
        frame.setVertexCount(mExplosionPass, VERTICES_PER_QUAD);
    }

    private void zeroAllPasses(VkPassFrame frame) {
        frame.setVertexCount(mBgPass, 0);
        for (int i = 0; i < mPlanePasses.length; i++) {
            frame.setVertexCount(mPlanePasses[i], 0);
        }
        frame.setVertexCount(mExplosionPass, 0);
    }

    /**
     * 与 SparkGL.buildPlaneMesh 相同的 31 行竖条网格（局部 [-25, 25] × [-400, 400]）。
     *
     * GLES 用 GL_TRIANGLE_STRIP 按 L0, R0, L1, R1 ... 顺序画；这里按同样的顶点顺序
     * 展开成三角形列表：每段生成 (L0, R0, L1) 与 (R0, L1, R1) 两个三角形。
     */
    private static void writePlaneMesh(ByteBuffer buffer) {
        buffer.clear();
        float halfWidth = SparkScene.PLANE_WIDTH * 0.5f;
        float halfHeight = SparkScene.PLANE_HEIGHT * 0.5f;
        float stepY = SparkScene.PLANE_HEIGHT / SparkScene.SUBDIVIDE_Y;
        for (int row = 0; row < SparkScene.SUBDIVIDE_Y; row++) {
            float y0 = -halfHeight + row * stepY;
            float y1 = -halfHeight + (row + 1) * stepY;
            float v0 = row / (float) SparkScene.SUBDIVIDE_Y;
            float v1 = (row + 1) / (float) SparkScene.SUBDIVIDE_Y;
            putVertex(buffer, -halfWidth, y0, 0f, v0);
            putVertex(buffer, halfWidth, y0, 1f, v0);
            putVertex(buffer, -halfWidth, y1, 0f, v1);
            putVertex(buffer, halfWidth, y0, 1f, v0);
            putVertex(buffer, -halfWidth, y1, 0f, v1);
            putVertex(buffer, halfWidth, y1, 1f, v1);
        }
        buffer.position(0);
    }

    /** 与 SparkGL.buildExplosionMesh 相同的 204×204 四边形，UV 0..1。 */
    private static void writeExplosionMesh(ByteBuffer buffer) {
        float size = SparkScene.EXPLOSION_SIZE;
        buffer.clear();
        putVertex(buffer, 0f, 0f, 0f, 0f);
        putVertex(buffer, size, 0f, 1f, 0f);
        putVertex(buffer, size, size, 1f, 1f);
        putVertex(buffer, 0f, 0f, 0f, 0f);
        putVertex(buffer, size, size, 1f, 1f);
        putVertex(buffer, 0f, size, 0f, 1f);
        buffer.position(0);
    }

    private static void putVertex(ByteBuffer buffer, float x, float y, float u, float v) {
        buffer.putFloat(x);
        buffer.putFloat(y);
        buffer.putFloat(u);
        buffer.putFloat(v);
    }

    private static ByteBuffer allocate(int vertexCount) {
        return ByteBuffer.allocateDirect(vertexCount * VERTEX_BYTES).order(ByteOrder.nativeOrder());
    }

    /**
     * GLES 的 AssetLoader.decodeBitmap 用 inPremultiplied=false 解出直通 alpha，
     * VK 上传接口同样直通，所以这里不补预乘，保持与 GLES 相同的采样与混合数学。
     */
    private void uploadTexture(VkPassScene scene, String name, String asset) {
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
        scene.setTexture(name, pixels, width, height);
    }
}
