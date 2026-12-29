package com.reandroid.wallpaper.chroma;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.view.MotionEvent;

import com.reandroid.plugin.VkPass;
import com.reandroid.plugin.VkPassFrame;
import com.reandroid.plugin.VkPassRendererDelegate;
import com.reandroid.plugin.VkPassScene;
import com.reandroid.utils.AssetLoader;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Chroma 的 Vulkan 渲染器 —— 壁纸与预览共用。
 *
 * <p>通用 pass 渲染器已经覆盖了这套需求：一个三角形带、两张纹理、每帧几个 push constant。
 * 顶点仍然按 GLES 的 NDC 生成，y 翻转交给 {@link #CLIP_CORRECTION}。
 */
final class ChromaVkDelegate extends VkPassRendererDelegate {

    private static final String VERTEX_BUFFER = "chroma_vertices";
    private static final String TEXTURE_SWATH = "chroma_swath";
    private static final String TEXTURE_NOISE = "chroma_noise";

    private static final int TESSELATION_FACTOR = 10;
    private static final int VERTEX_COUNT = TESSELATION_FACTOR * 2;
    private static final int FLOATS_PER_VERTEX = 2;
    private static final int STRIDE_BYTES = FLOATS_PER_VERTEX * 4;
    private static final int VERTICES_BYTES = VERTEX_COUNT * STRIDE_BYTES;

    /** mat4 uClip + vec4 uTouch + vec4 uTime。 */
    private static final int PUSH_BYTES = (16 + 4 + 4) * 4;

    private final ChromaScene mScene = new ChromaScene();
    private final float[] mPush = new float[24];
    private final float[] mTouch = new float[4];
    private final ByteBuffer mVertices;

    private VkPassScene mVkScene;
    private VkPass mPass;
    private String mLoadedColor;
    private boolean mNoiseUploaded;
    private int mWidth;
    private int mHeight;

    ChromaVkDelegate(Context context, SharedPreferences prefs) {
        super(context);
        mScene.setPluginPrefs(prefs);

        mVertices = ByteBuffer.allocateDirect(VERTICES_BYTES).order(ByteOrder.nativeOrder());
        for (int i = 0; i < TESSELATION_FACTOR; i++) {
            float x = 2.0f * i / (TESSELATION_FACTOR - 1.0f) - 1.0f;
            mVertices.putFloat(x).putFloat(-1.0f);
            mVertices.putFloat(x).putFloat(1.0f);
        }
        mVertices.position(0);

        System.arraycopy(CLIP_CORRECTION, 0, mPush, 0, 16);
    }

    @Override
    public String logTag() {
        return "ChromaVK";
    }

    @Override
    public Object getScene() {
        return mScene;
    }

    @Override
    public void ensureScene(int width, int height) {
        if (width <= 0 || height <= 0) {
            return;
        }
        mWidth = width;
        mHeight = height;
        mScene.setViewport(width, height);
    }

    @Override
    public void onPluginPrefsChanged(SharedPreferences prefs) {
        mScene.setPluginPrefs(prefs);
    }

    @Override
    public void onTouchEvent(MotionEvent event) {
        mScene.onTouchEvent(event);
    }

    @Override
    protected void buildScene(VkPassScene scene) {
        mVkScene = scene;
        mNoiseUploaded = false;
        mLoadedColor = null;
        scene.setClearColor(0.0f, 0.0f, 0.0f, 1.0f);
        scene.createBuffer(VERTEX_BUFFER, STRIDE_BYTES, VERTEX_COUNT, true);
        scene.createTexture(TEXTURE_SWATH, VkPassScene.FILTER_LINEAR, VkPassScene.ADDRESS_REPEAT);
        scene.createTexture(TEXTURE_NOISE, VkPassScene.FILTER_LINEAR, VkPassScene.ADDRESS_REPEAT);

        mPass = scene.add(new VkPass(
                        "chroma/shaders/Vulkan/chroma_vk.vert.spv",
                        "chroma/shaders/Vulkan/chroma_vk.frag.spv",
                        new int[] {FLOATS_PER_VERTEX},
                        STRIDE_BYTES,
                        VkPass.TOPOLOGY_TRIANGLE_STRIP,
                        VkPass.BLEND_NONE))
                .buffer(VERTEX_BUFFER, VERTEX_COUNT)
                .pushConstants(PUSH_BYTES)
                .texture(0, TEXTURE_SWATH)
                .texture(1, TEXTURE_NOISE);
    }

    @Override
    public void syncTexturesIfNeeded() {
        if (mVkScene == null) {
            return;
        }
        if (!mNoiseUploaded) {
            uploadTexture(TEXTURE_NOISE, "chroma/drawable/noise.jpg");
            mNoiseUploaded = true;
        }
        String color = mScene.color();
        if (mLoadedColor == null || !mLoadedColor.equals(color)) {
            uploadTexture(TEXTURE_SWATH, ChromaScene.assetPath(color));
            mLoadedColor = color;
        }
    }

    private void uploadTexture(String name, String assetPath) {
        Bitmap bitmap;
        try {
            bitmap = AssetLoader.decodeBitmap(context, assetPath);
        } catch (RuntimeException e) {
            return;
        }
        if (bitmap == null) {
            return;
        }
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        int[] argb = new int[width * height];
        bitmap.getPixels(argb, 0, width, 0, 0, width, height);
        bitmap.recycle();
        mVkScene.setTexture(name, argb, width, height);
    }

    @Override
    protected void updateFrame(VkPassFrame frame, long timeMs) {
        if (mPass == null) {
            return;
        }
        ChromaScene scene = mScene;
        if (mWidth <= 0 || mHeight <= 0) {
            frame.setVertexCount(mPass, 0);
            return;
        }

        scene.update(timeMs);

        mVertices.position(0);
        frame.upload(VERTEX_BUFFER, mVertices, VERTICES_BYTES);
        frame.setVertexCount(mPass, VERTEX_COUNT);

        scene.getTouch(mTouch);
        mPush[16] = mTouch[0];
        mPush[17] = mTouch[1];
        mPush[18] = mTouch[2];
        mPush[19] = mTouch[3];
        mPush[20] = scene.frameTime();
        frame.pushConstants(mPass, mPush);
    }

    /** GL NDC → Vulkan 裁剪空间（y 翻转、z 到 0..1）。与其它 VK 壁纸保持一致。 */
    private static final float[] CLIP_CORRECTION = {
        1, 0, 0, 0, 0, -1, 0, 0, 0, 0, 0.5f, 0, 0, 0, 0.5f, 1,
    };
}
