package com.reandroid.wallpaper.layersoflight;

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
import com.reandroid.utils.Mat4;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Layers of Light 的 VK 渲染器 —— 壁纸与预览共用。
 *
 * <p>场景逻辑与 GLES 版是同一份 {@link LayersOfLightScene}：构图、视差、动画相位和触摸
 * 粒子都在那边，这里只负责把每帧的四边形按 GLES 的绘制顺序写进顶点缓冲。
 *
 * <p>GLES 侧按纹理切换分批提交，但有 6 张贴图且顺序固定（背景 → 彩虹带 → 四组光束 →
 * 触摸粒子）。这里一个 pass 绑定全部 6 张（0..5 正好对应 {@code TEXTURE_*} 编号），
 * 顶点里带贴图下标，片元按下标选图，所以单个 pass 里的叠加顺序与 GLES 逐次
 * {@code glDrawArrays} 完全一致。
 *
 * <p>贴图是直通 alpha 素材（GLES 以未预乘方式解码），片元输出 rgb 原样、alpha 乘顶点
 * 不透明度，再走 {@code SRC_ALPHA / ONE_MINUS_SRC_ALPHA} 混合，四个因子都显式给全。
 */
final class LayersOfLightVkDelegate extends VkPassRendererDelegate {

    private static final String TAG = "LayersOfLightVK";

    /** 顶点缓冲容量。GLES 的 256 只是单批上限，满批 flush 后继续画；VK 单 pass 必须一次装下整帧。 */
    private static final int MAX_QUADS = 512;

    private static final int VERTICES_PER_QUAD = 6;

    private static final int MAX_VERTICES = MAX_QUADS * VERTICES_PER_QUAD;

    /** 顶点属性：x, y, u, v, alpha, 贴图下标。 */
    private static final int FLOATS_PER_VERTEX = 6;

    private static final int STRIDE_BYTES = FLOATS_PER_VERTEX * 4;

    private static final int[] ATTRS = {2, 2, 1, 1};

    /** 只有 mat4 投影。 */
    private static final int PUSH_BYTES = 16 * 4;

    private static final String VERT_SHADER =
            "layersoflight/shaders/Vulkan/layersoflight_vk.vert.spv";
    private static final String FRAG_SHADER =
            "layersoflight/shaders/Vulkan/layersoflight_vk.frag.spv";

    private static final String BUFFER_NAME = "layersoflight_vertices";

    /** 纹理名与 {@code LayersOfLightScene.TEXTURE_*} 编号一一对应。 */
    private static final String[] TEXTURE_NAMES = {
        "bg", "rainbow1", "rainbow2", "rays1", "rays2", "lightning",
    };

    private static final String[] TEXTURE_ASSETS = {
        "layersoflight/drawable/bg.png",
        "layersoflight/drawable/rainbow.png",
        "layersoflight/drawable/rainbow2.png",
        "layersoflight/drawable/rays1.png",
        "layersoflight/drawable/rays2.png",
        "layersoflight/drawable/lightning.png",
    };

    /** 场景与顶点缓冲会被主线程（触摸/滚动/尺寸）和渲染线程同时读写。 */
    private final Object mLock = new Object();

    private LayersOfLightScene mScene;
    private VkPassScene mPassScene;
    private VkPass mPass;
    private ByteBuffer mVertices;
    private int mVertexCount;

    private boolean mTexturesUploaded;

    private int mWidth;
    private int mHeight;

    private final float[] mProj = new float[16];
    private final float[] mVkMvp = new float[16];

    LayersOfLightVkDelegate(Context context, SharedPreferences prefs) {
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
                mScene = new LayersOfLightScene();
            }
            // 与 LayersOfLightGL 相同的投影：y=0 在顶部
            Mat4.orthoM(mProj, 0.0f, width, height, 0.0f, -1.0f, 1.0f);
            // GL clip → Vulkan clip：y 取反，z 从 [-w, w] 映射到 [0, w]。
            Mat4.multiplyMM(mVkMvp, CLIP_CORRECTION, mProj);
            mScene.resize(width, height);
        }
    }

    /** 桌面滚动量，GLES 的 LayersOfLightGL.setOffset 只看 xOffset。 */
    @Override
    public void onSceneOffset(float xOffset) {
        applyOffset(xOffset);
    }

    @Override
    public void onSceneOffset(float xOffset, int xPixels) {
        applyOffset(xOffset);
    }

    private void applyOffset(float xOffset) {
        synchronized (mLock) {
            if (mScene == null) return;
            mScene.setOffset(xOffset);
        }
    }

    @Override
    public void onTouchEvent(MotionEvent event) {
        if (event == null) return;
        synchronized (mLock) {
            if (mScene == null) return;
            float x = event.getX();
            float y = event.getY();
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    mScene.onTouchDown(x, y);
                    break;
                case MotionEvent.ACTION_MOVE:
                    mScene.onTouchMove(x, y);
                    break;
                case MotionEvent.ACTION_UP:
                    mScene.onTouchUp(x, y);
                    break;
                case MotionEvent.ACTION_CANCEL:
                    mScene.onTouchCancel();
                    break;
                default:
                    break;
            }
        }
    }

    /**
     * native 销毁后句柄就是野指针，在基类动手之前把场景引用清掉，
     * 避免设置回调拿旧句柄去调用。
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
        mPassScene = scene;
        // native 渲染器可能被销毁后重建：新场景里的纹理是空的，必须重新上传。
        mTexturesUploaded = false;
        // 与 GLES 每帧 glClearColor 的颜色一致；背景四边形不透明，实际看不见清屏色。
        scene.setClearColor(0.925f, 0.729f, 0.580f, 1.0f);

        scene.createBuffer(BUFFER_NAME, STRIDE_BYTES, MAX_VERTICES, true);
        mVertices = ByteBuffer.allocateDirect(STRIDE_BYTES * MAX_VERTICES)
                .order(ByteOrder.nativeOrder());

        for (String name : TEXTURE_NAMES) {
            // 默认就是 LINEAR + CLAMP_TO_EDGE，与 GLES 的 loadTextureFromAsset 一致。
            scene.createTexture(name);
        }

        mPass = new VkPass(
                        VERT_SHADER,
                        FRAG_SHADER,
                        ATTRS,
                        STRIDE_BYTES,
                        VkPass.TOPOLOGY_TRIANGLE_LIST,
                        VkPass.BLEND_ALPHA)
                .buffer(BUFFER_NAME, 0)
                .pushConstants(PUSH_BYTES)
                .blendFactors(
                        VkPass.FACTOR_SRC_ALPHA, VkPass.FACTOR_ONE_MINUS_SRC_ALPHA,
                        VkPass.FACTOR_SRC_ALPHA, VkPass.FACTOR_ONE_MINUS_SRC_ALPHA);
        for (int i = 0; i < TEXTURE_NAMES.length; i++) {
            mPass.texture(i, TEXTURE_NAMES[i]);
        }
        scene.add(mPass);
    }

    @Override
    protected void updateFrame(VkPassFrame frame, long timeMs) {
        synchronized (mLock) {
            if (mScene == null || mWidth <= 0 || mHeight <= 0 || mPass == null) {
                if (mPass != null) frame.setVertexCount(mPass, 0);
                return;
            }
            ensureTextures();

            // 与 GLES 同一条时间线：宿主/预览都用 System.currentTimeMillis() 喂 drawFrame，
            // 基类传进来的是 uptimeMillis，这里换成墙钟时间。
            mScene.update(System.currentTimeMillis());

            mVertices.clear();
            mVertexCount = 0;

            drawBackground();
            drawRainbows();
            drawRays();
            drawParticles();

            if (mVertexCount == 0) {
                frame.setVertexCount(mPass, 0);
                return;
            }
            frame.upload(BUFFER_NAME, mVertices, mVertexCount * STRIDE_BYTES);
            frame.pushConstants(mPass, mVkMvp);
            frame.setVertexCount(mPass, mVertexCount);
        }
    }

    private void drawBackground() {
        float x = mScene.backgroundX();
        float y = mScene.backgroundY();
        float width = mScene.backgroundWidth();
        float height = mScene.backgroundHeight();
        addQuad(x, y, x + width, y + height, 0f, 0f, 1f, 1f, 1f, LayersOfLightScene.TEXTURE_BG);
    }

    private void drawRainbows() {
        float width = mScene.rainbowWidth();
        float height = mScene.rainbowHeight();
        for (int index = 0; index < LayersOfLightScene.RAINBOW_COUNT; index++) {
            int texture = index == 0
                    ? LayersOfLightScene.TEXTURE_RAINBOW1
                    : LayersOfLightScene.TEXTURE_RAINBOW2;
            float x = mScene.rainbowX(index);
            int copies = mScene.rainbowCopyCount(index);
            for (int copy = 0; copy < copies; copy++) {
                float left = x + copy * width;
                addQuad(
                        left,
                        0f,
                        left + width,
                        height,
                        0f,
                        0f,
                        1f,
                        1f,
                        LayersOfLightScene.RAINBOW_ALPHA,
                        texture);
            }
        }
    }

    private void drawRays() {
        float tileWidth = mScene.rayTileWidth();
        float tileHeight = mScene.rayTileHeight();
        int count = mScene.rayTileCount();
        for (int order = 0; order < LayersOfLightScene.RAY_LAYER_COUNT; order++) {
            int layer = LayersOfLightScene.rayDrawOrder(order);
            int texture = LayersOfLightScene.rayTexture(layer);
            float y = mScene.rayY(layer);
            for (int tile = 0; tile < count; tile++) {
                float x = mScene.rayTileX(layer, tile);
                addQuad(
                        x,
                        y,
                        x + tileWidth,
                        y + tileHeight,
                        0f,
                        0f,
                        1f,
                        1f,
                        LayersOfLightScene.RAY_ALPHA,
                        texture);
            }
        }
    }

    private void drawParticles() {
        int count = mScene.particleCount();
        if (count <= 0) {
            return;
        }
        float halfWidth = mScene.particleWidth() * 0.5f;
        float halfHeight = mScene.particleHeight() * 0.5f;
        for (int i = 0; i < count; i++) {
            float alpha = mScene.particleAlpha(i);
            if (alpha <= 0f) {
                continue;
            }
            float x = mScene.particleX(i);
            float y = mScene.particleY(i);
            addQuad(
                    x - halfWidth,
                    y - halfHeight,
                    x + halfWidth,
                    y + halfHeight,
                    0f,
                    0f,
                    1f,
                    1f,
                    alpha,
                    LayersOfLightScene.TEXTURE_LIGHTNING);
        }
    }

    /** 六个顶点写一个四边形，顺序与 LayersOfLightGL.addQuad 相同。 */
    private void addQuad(
            float x0,
            float y0,
            float x1,
            float y1,
            float u0,
            float v0,
            float u1,
            float v1,
            float alpha,
            int texture) {
        if (mVertexCount + VERTICES_PER_QUAD > MAX_VERTICES) {
            return;
        }
        putVertex(x0, y0, u0, v0, alpha, texture);
        putVertex(x1, y0, u1, v0, alpha, texture);
        putVertex(x1, y1, u1, v1, alpha, texture);
        putVertex(x0, y0, u0, v0, alpha, texture);
        putVertex(x1, y1, u1, v1, alpha, texture);
        putVertex(x0, y1, u0, v1, alpha, texture);
        mVertexCount += VERTICES_PER_QUAD;
    }

    private void putVertex(float x, float y, float u, float v, float alpha, int texture) {
        mVertices.putFloat(x);
        mVertices.putFloat(y);
        mVertices.putFloat(u);
        mVertices.putFloat(v);
        mVertices.putFloat(alpha);
        mVertices.putFloat(texture);
    }

    private void ensureTextures() {
        if (mTexturesUploaded || mPassScene == null) return;
        mTexturesUploaded = true;
        for (int i = 0; i < TEXTURE_NAMES.length; i++) {
            uploadTexture(TEXTURE_NAMES[i], TEXTURE_ASSETS[i]);
        }
    }

    /**
     * GLES 用 {@code inPremultiplied = false} 解码后直接上传；这里同样上传直通 alpha，
     * 预乘与否的差异由片元输出和混合因子对齐。
     */
    private void uploadTexture(String name, String asset) {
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

    /**
     * GL clip → Vulkan clip：y 取反，z 从 [-w, w] 映射到 [0, w]。
     * 与其他 VK delegate 使用同一份矩阵。
     */
    private static final float[] CLIP_CORRECTION = {
        1, 0, 0, 0, 0, -1, 0, 0, 0, 0, 0.5f, 0, 0, 0, 0.5f, 1,
    };
}
