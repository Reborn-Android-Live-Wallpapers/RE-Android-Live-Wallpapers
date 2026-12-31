package com.reandroid.wallpaper.fluorescence;

import android.content.Context;
import android.content.SharedPreferences;

import com.reandroid.plugin.VkPass;
import com.reandroid.plugin.VkPassFrame;
import com.reandroid.plugin.VkPassRendererDelegate;
import com.reandroid.plugin.VkPassScene;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Fluorescence 的 Vulkan 渲染器 —— 壁纸与预览共用。 */
final class FluorescenceVkDelegate extends VkPassRendererDelegate {

    private static final int FLOATS_PER_VERTEX = FluorescenceScene.FLOATS_PER_VERTEX;
    private static final int STRIDE_BYTES = FLOATS_PER_VERTEX * 4;
    private static final int MAX_VERTICES =
            FluorescenceScene.MAX_DOTS * FluorescenceScene.VERTICES_PER_QUAD;
    private static final int[] ATTRIBS = {2, 2, 4, 1, 1};

    private static final String VS_ASSET = "fluorescence/shaders/Vulkan/fluorescence_vk.vert.spv";
    private static final String FS_ASSET = "fluorescence/shaders/Vulkan/fluorescence_vk.frag.spv";
    private static final String BUF_VERTICES = "fluorescence_buf";
    private static final String[] TEXTURE_NAMES = {
        "fluorescence_tex_0", "fluorescence_tex_1", "fluorescence_tex_2", "fluorescence_tex_3",
    };

    private final Object mLock = new Object();
    private SharedPreferences mPendingPrefs;
    private volatile FluorescenceScene mScene;
    private VkPassScene mPassScene;
    private VkPass mPass;
    private ByteBuffer mVertexBytes;
    private int mWidth;
    private int mHeight;
    private boolean mHasLastFrame;
    private long mLastFrameMs;

    FluorescenceVkDelegate(Context context, SharedPreferences prefs) {
        super(context);
        mPendingPrefs = prefs;
    }

    @Override
    public String logTag() {
        return "FluorescenceVK";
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
        if (width <= 0 || height <= 0) {
            return;
        }
        synchronized (mLock) {
            mWidth = width;
            mHeight = height;
            if (mScene == null) {
                mScene = new FluorescenceScene();
                if (mPendingPrefs != null) {
                    mScene.applyPrefs(mPendingPrefs);
                }
            }
            mScene.resize(width, height);
        }
    }

    @Override
    public void onPluginPrefsChanged(SharedPreferences prefs) {
        mPendingPrefs = prefs;
        synchronized (mLock) {
            if (mScene != null) {
                mScene.applyPrefs(prefs);
            }
        }
    }

    @Override
    public void onPreviewChanged(boolean preview) {}

    @Override
    public void onVisibilityChanged(boolean visible) {
        synchronized (mLock) {
            mHasLastFrame = false;
        }
    }

    @Override
    public void destroyRenderer() {
        synchronized (mLock) {
            mPassScene = null;
            mPass = null;
        }
        super.destroyRenderer();
    }

    @Override
    protected void buildScene(VkPassScene scene) {
        mPassScene = scene;
        scene.setClearColor(0f, 0f, 0f, 1f);
        for (int i = 0; i < FluorescenceTextures.COUNT; i++) {
            scene.createTexture(TEXTURE_NAMES[i]);
            int[] pixels = FluorescenceTextures.generate(i);
            scene.setTexture(
                    TEXTURE_NAMES[i], pixels, FluorescenceTextures.SIZE, FluorescenceTextures.SIZE);
        }
        mVertexBytes = ByteBuffer.allocateDirect(MAX_VERTICES * STRIDE_BYTES)
                .order(ByteOrder.nativeOrder());
        scene.createBuffer(BUF_VERTICES, STRIDE_BYTES, MAX_VERTICES, true);
        mPass = scene.add(new VkPass(
                        VS_ASSET,
                        FS_ASSET,
                        ATTRIBS,
                        STRIDE_BYTES,
                        VkPass.TOPOLOGY_TRIANGLE_LIST,
                        VkPass.BLEND_ADDITIVE))
                .buffer(BUF_VERTICES, 0);
        for (int i = 0; i < TEXTURE_NAMES.length; i++) {
            mPass.texture(i, TEXTURE_NAMES[i]);
        }
    }

    @Override
    protected void updateFrame(VkPassFrame frame, long timeMs) {
        synchronized (mLock) {
            FluorescenceScene scene = mScene;
            if (scene == null
                    || mWidth <= 0
                    || mHeight <= 0
                    || mPass == null
                    || mPassScene == null) {
                if (mPass != null) {
                    frame.setVertexCount(mPass, 0);
                }
                return;
            }
            float dt = 0f;
            if (mHasLastFrame) {
                long deltaMs = timeMs - mLastFrameMs;
                if (deltaMs > 0L) {
                    dt = deltaMs / 1000f;
                }
            }
            mHasLastFrame = true;
            mLastFrameMs = timeMs;
            scene.update(dt);
            int floats = scene.buildVertices();
            int vertices = floats / FLOATS_PER_VERTEX;
            frame.setVertexCount(mPass, vertices);
            if (vertices > 0) {
                mVertexBytes.clear();
                float[] data = scene.vertexData();
                for (int i = 0; i < floats; i++) {
                    mVertexBytes.putFloat(data[i]);
                }
                mVertexBytes.position(0);
                frame.upload(BUF_VERTICES, mVertexBytes, floats * 4);
            }
        }
    }
}
