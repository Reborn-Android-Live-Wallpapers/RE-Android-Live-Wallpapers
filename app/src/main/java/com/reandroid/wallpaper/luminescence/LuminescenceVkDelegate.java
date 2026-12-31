package com.reandroid.wallpaper.luminescence;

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

/**
 * Luminescence 的 VK 渲染器 —— 壁纸与预览共用。
 *
 * <p>逻辑与 GLES 版共用 {@link LuminescenceScene} 与 {@link LuminescenceMesh}；这里只负责
 * 每帧把光斑写成顶点、展开网格并把 uniform 放进 push constant。绘制顺序与
 * {@link LuminescenceGL} 一致：清屏 → 16 个光斑与触摸光斑 → 下/上矩阵网格。
 *
 * <p>通用 pass 层没有索引缓冲且纹理绑定是静态的：网格索引在 CPU 侧展开成三角形列表，
 * 光斑按顶点带贴图下标，在一个 pass 里绑定全部三张光斑贴图，从而保持逐次绘制的顺序。
 */
final class LuminescenceVkDelegate extends VkPassRendererDelegate {

    private static final String TAG = "LuminescenceVK";
    private static final float MAX_FRAME_DELTA_SEC = 0.05f;

    /** 与 LuminescenceGL 的纹理下标一致。 */
    private static final int TEX_BACKLIGHT_14 = LuminescenceScene.TEXTURE_BACKLIGHT_14;

    private static final int TEX_BACKLIGHT_13 = LuminescenceScene.TEXTURE_BACKLIGHT_13;
    private static final int TEX_TOUCH = 2;
    private static final int TEX_RECT = 3;
    private static final int TEX_HEIGHT_PORTRAIT = 4;
    private static final int TEX_HEIGHT_LANDSCAPE = 5;
    private static final int TEX_REFLECT = 6;

    private static final String[] TEXTURE_ASSETS = {
        "luminescence/drawable/backlight_14.png",
        "luminescence/drawable/backlight_13.png",
        "luminescence/drawable/backlight_1.png",
        "luminescence/drawable/rect.png",
        "luminescence/drawable/heightnormalmap_6.png",
        "luminescence/drawable/heightnormalmap_l6.png",
        "luminescence/drawable/reflectmap.png",
    };
    private static final String[] TEXTURE_NAMES = {
        "backlight_14",
        "backlight_13",
        "backlight_1",
        "rect",
        "height_portrait",
        "height_landscape",
        "reflectmap",
    };

    private static final String[] MESH_ASSETS = {
        "luminescence/data/grids_portrait.tml",
        "luminescence/data/grids_portrait2.tml",
        "luminescence/data/grids_landscape.tml",
        "luminescence/data/grids_landscape2.tml",
    };
    private static final int MESH_PORTRAIT_TOP = 0;
    private static final int MESH_PORTRAIT_BOTTOM = 1;
    private static final int MESH_LANDSCAPE_TOP = 2;
    private static final int MESH_LANDSCAPE_BOTTOM = 3;

    private static final String SPRITE_VERT =
            "luminescence/shaders/Vulkan/luminescence_vk_sprite.vert.spv";
    private static final String SPRITE_FRAG =
            "luminescence/shaders/Vulkan/luminescence_vk_sprite.frag.spv";
    private static final String MESH_VERT =
            "luminescence/shaders/Vulkan/luminescence_vk_mesh.vert.spv";
    private static final String MESH_FRAG =
            "luminescence/shaders/Vulkan/luminescence_vk_mesh.frag.spv";

    private static final String SPRITE_BUFFER = "luminescence_sprite";
    private static final String[] MESH_BUFFERS = {
        "luminescence_mesh_portrait_top",
        "luminescence_mesh_portrait_bottom",
        "luminescence_mesh_landscape_top",
        "luminescence_mesh_landscape_bottom",
    };

    /** 精灵顶点：像素坐标(2) + 角点 uv(2) + RGBA(4) + 贴图下标(1)。 */
    private static final int SPRITE_FLOATS = 9;

    private static final int SPRITE_STRIDE_BYTES = SPRITE_FLOATS * 4;
    private static final int[] SPRITE_ATTRIBS = {2, 2, 4, 1};
    private static final int SPRITE_PUSH_BYTES = 2 * 4;

    private static final int VERTICES_PER_QUAD = 6;
    private static final int MAX_SPRITE_QUADS = LuminescenceScene.SPOT_COUNT + 1;
    private static final int MAX_SPRITE_VERTICES = MAX_SPRITE_QUADS * VERTICES_PER_QUAD;

    /** 网格顶点：位置(3) + 法线(3) + 贴图坐标(2)，与 extend 的交错布局一致。 */
    private static final int MESH_FLOATS = 8;

    private static final int MESH_STRIDE_BYTES = MESH_FLOATS * 4;
    private static final int[] MESH_ATTRIBS = {3, 3, 2};
    private static final int MESH_PUSH_FLOATS = 7;
    private static final int MESH_PUSH_BYTES = MESH_PUSH_FLOATS * 4;

    /** 与 LuminescenceMesh.clampCopies 的上限一致；缓冲按最坏情况一次建足。 */
    private static final int MAX_MESH_COPIES = 8;

    private static final int MAX_MESH_VERTICES = LuminescenceMesh.INDEX_COUNT * MAX_MESH_COPIES;

    /** 场景、顶点缓冲会被主线程（触摸/滚动/尺寸）与渲染线程同时访问。 */
    private final Object mLock = new Object();

    private volatile LuminescenceScene mScene;
    private volatile VkPassScene mPassScene;
    private int mWidth;
    private int mHeight;

    private VkPass mSpritePass;
    private final VkPass[] mMeshPasses = new VkPass[4];

    private ByteBuffer mSpriteBuffer;
    private final ByteBuffer[] mMeshBuffers = new ByteBuffer[4];
    private final LuminescenceMesh[] mMeshes = new LuminescenceMesh[4];
    private final int[] mMeshCopies = new int[4];
    private final int[] mMeshVertexCounts = new int[4];
    private final boolean[] mPendingMeshUpload = new boolean[4];

    private long mLastFrameTimeMs = -1L;
    private final float[] mColorScratch = new float[4];
    private final float[] mSpritePush = new float[2];
    private final float[] mMeshPush = new float[MESH_PUSH_FLOATS];

    LuminescenceVkDelegate(Context context, SharedPreferences prefs) {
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
        if (width <= 0 || height <= 0) {
            return;
        }
        synchronized (mLock) {
            mWidth = width;
            mHeight = height;
            if (mScene == null) {
                mScene = new LuminescenceScene(width, height);
            } else {
                mScene.resize(width, height);
            }
        }
    }

    /** 与 GLES 的 start()/stop() 一致：可见性变化时清掉触摸并重置帧间隔。 */
    @Override
    public void onVisibilityChanged(boolean visible) {
        synchronized (mLock) {
            if (mScene != null) {
                mScene.resetTouch();
            }
            mLastFrameTimeMs = -1L;
        }
    }

    @Override
    public void onSceneOffset(float xOffset) {
        synchronized (mLock) {
            if (mScene != null) {
                mScene.setOffset(xOffset);
            }
        }
    }

    @Override
    public void onTouchEvent(MotionEvent event) {
        if (event == null) {
            return;
        }
        synchronized (mLock) {
            if (mScene == null) {
                return;
            }
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    mScene.onPress(event.getX(), event.getY());
                    break;
                case MotionEvent.ACTION_MOVE:
                    mScene.onDrag(event.getX(), event.getY());
                    break;
                case MotionEvent.ACTION_UP:
                    mScene.onRelease(event.getX(), event.getY());
                    break;
                case MotionEvent.ACTION_CANCEL:
                    mScene.onCancel();
                    break;
                default:
                    break;
            }
        }
    }

    /** native 销毁后句柄就是野指针，先把场景引用清掉再交给基类。 */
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
            // 与 GLES 每帧 glClearColor 的颜色一致。
            scene.setClearColor(
                    LuminescenceScene.BACKGROUND_R,
                    LuminescenceScene.BACKGROUND_G,
                    LuminescenceScene.BACKGROUND_B,
                    1f);

            for (int i = 0; i < TEXTURE_NAMES.length; i++) {
                if (i == TEX_HEIGHT_PORTRAIT || i == TEX_HEIGHT_LANDSCAPE || i == TEX_REFLECT) {
                    scene.createTexture(
                            TEXTURE_NAMES[i],
                            VkPassScene.FILTER_LINEAR,
                            VkPassScene.ADDRESS_REPEAT);
                } else {
                    scene.createTexture(TEXTURE_NAMES[i]);
                }
                uploadTexture(scene, TEXTURE_NAMES[i], TEXTURE_ASSETS[i]);
            }

            scene.createBuffer(SPRITE_BUFFER, SPRITE_STRIDE_BYTES, MAX_SPRITE_VERTICES, true);
            mSpriteBuffer = ByteBuffer.allocateDirect(MAX_SPRITE_VERTICES * SPRITE_STRIDE_BYTES)
                    .order(ByteOrder.nativeOrder());
            for (int i = 0; i < MESH_BUFFERS.length; i++) {
                scene.createBuffer(MESH_BUFFERS[i], MESH_STRIDE_BYTES, MAX_MESH_VERTICES, true);
                mMeshBuffers[i] = ByteBuffer.allocateDirect(MAX_MESH_VERTICES * MESH_STRIDE_BYTES)
                        .order(ByteOrder.nativeOrder());
                mMeshes[i] = loadMesh(MESH_ASSETS[i]);
                mMeshCopies[i] = 0;
                mMeshVertexCounts[i] = 0;
                mPendingMeshUpload[i] = false;
            }
            mLastFrameTimeMs = -1L;

            mSpritePass = new VkPass(
                            SPRITE_VERT,
                            SPRITE_FRAG,
                            SPRITE_ATTRIBS,
                            SPRITE_STRIDE_BYTES,
                            VkPass.TOPOLOGY_TRIANGLE_LIST,
                            VkPass.BLEND_ALPHA)
                    .buffer(SPRITE_BUFFER, 0)
                    .pushConstants(SPRITE_PUSH_BYTES)
                    .depthTest(false)
                    .depthWrite(false)
                    .blendFactors(
                            VkPass.FACTOR_SRC_ALPHA,
                            VkPass.FACTOR_ONE_MINUS_SRC_ALPHA,
                            VkPass.FACTOR_SRC_ALPHA,
                            VkPass.FACTOR_ONE_MINUS_SRC_ALPHA);
            mSpritePass.texture(0, TEXTURE_NAMES[TEX_BACKLIGHT_14]);
            mSpritePass.texture(1, TEXTURE_NAMES[TEX_BACKLIGHT_13]);
            mSpritePass.texture(2, TEXTURE_NAMES[TEX_TOUCH]);
            scene.add(mSpritePass);

            // 声明顺序 = GLES 绘制顺序：先下后上；竖屏与横屏各一组，不用的那组顶点数置 0。
            mMeshPasses[MESH_PORTRAIT_BOTTOM] = addMeshPass(
                    scene, MESH_BUFFERS[MESH_PORTRAIT_BOTTOM], TEXTURE_NAMES[TEX_HEIGHT_PORTRAIT]);
            mMeshPasses[MESH_PORTRAIT_TOP] = addMeshPass(
                    scene, MESH_BUFFERS[MESH_PORTRAIT_TOP], TEXTURE_NAMES[TEX_HEIGHT_PORTRAIT]);
            mMeshPasses[MESH_LANDSCAPE_BOTTOM] = addMeshPass(
                    scene,
                    MESH_BUFFERS[MESH_LANDSCAPE_BOTTOM],
                    TEXTURE_NAMES[TEX_HEIGHT_LANDSCAPE]);
            mMeshPasses[MESH_LANDSCAPE_TOP] = addMeshPass(
                    scene, MESH_BUFFERS[MESH_LANDSCAPE_TOP], TEXTURE_NAMES[TEX_HEIGHT_LANDSCAPE]);
        }
    }

    private VkPass addMeshPass(VkPassScene scene, String bufferName, String heightTexture) {
        VkPass pass = new VkPass(
                        MESH_VERT,
                        MESH_FRAG,
                        MESH_ATTRIBS,
                        MESH_STRIDE_BYTES,
                        VkPass.TOPOLOGY_TRIANGLE_LIST,
                        VkPass.BLEND_ALPHA)
                .buffer(bufferName, 0)
                .pushConstants(MESH_PUSH_BYTES)
                .depthTest(true)
                .depthWrite(true)
                .blendFactors(
                        VkPass.FACTOR_SRC_ALPHA,
                        VkPass.FACTOR_ONE_MINUS_SRC_ALPHA,
                        VkPass.FACTOR_SRC_ALPHA,
                        VkPass.FACTOR_ONE_MINUS_SRC_ALPHA);
        // 纹理单元与 GLES 一致：0=heightmap，1=reflectionMap，2=k_Image（rect.png）。
        pass.texture(0, heightTexture);
        pass.texture(1, TEXTURE_NAMES[TEX_REFLECT]);
        pass.texture(2, TEXTURE_NAMES[TEX_RECT]);
        scene.add(pass);
        return pass;
    }

    private LuminescenceMesh loadMesh(String asset) {
        try {
            return LuminescenceMesh.parse(AssetLoader.readText(context, asset));
        } catch (RuntimeException e) {
            Log.e(TAG, "Failed to parse mesh " + asset, e);
            return null;
        }
    }

    private void uploadTexture(VkPassScene scene, String name, String asset) {
        Bitmap bitmap;
        try {
            bitmap = AssetLoader.decodeBitmap(context, asset);
        } catch (RuntimeException e) {
            Log.e(TAG, "decode failed: " + asset, e);
            return;
        }
        if (bitmap == null) {
            return;
        }
        Bitmap argb = bitmap.getConfig() == Bitmap.Config.ARGB_8888
                ? bitmap
                : bitmap.copy(Bitmap.Config.ARGB_8888, false);
        if (argb != bitmap) {
            bitmap.recycle();
        }
        if (argb == null) {
            return;
        }
        int width = argb.getWidth();
        int height = argb.getHeight();
        int[] pixels = new int[width * height];
        argb.getPixels(pixels, 0, width, 0, 0, width, height);
        argb.recycle();
        // 素材是直通 alpha：与 GLES 的 inPremultiplied = false 一致，不做预乘。
        scene.setTexture(name, pixels, width, height);
    }

    @Override
    protected void updateFrame(VkPassFrame frame, long timeMs) {
        synchronized (mLock) {
            LuminescenceScene scene = mScene;
            if (scene == null || mPassScene == null || mWidth <= 0 || mHeight <= 0) {
                zeroAllPasses(frame);
                return;
            }
            long deltaMs = mLastFrameTimeMs >= 0L ? Math.max(0L, timeMs - mLastFrameTimeMs) : 0L;
            mLastFrameTimeMs = timeMs;
            float dt = Math.min(MAX_FRAME_DELTA_SEC, deltaMs / 1000f);
            scene.update(dt);

            ensureMeshBuffers(scene);
            drawSprites(frame, scene);
            drawMeshes(frame, scene);
        }
    }

    private void ensureMeshBuffers(LuminescenceScene scene) {
        float aspect = scene.width() / (float) scene.height();
        int neededPortrait = requiredCopies(
                mMeshes[MESH_PORTRAIT_TOP], LuminescenceScene.V_UNITS_PORTRAIT * aspect);
        int neededLandscape = requiredCopies(
                mMeshes[MESH_LANDSCAPE_TOP], LuminescenceScene.V_UNITS_LANDSCAPE * aspect);
        for (int i = 0; i < mMeshes.length; i++) {
            if (mMeshes[i] == null) {
                continue;
            }
            int needed = i <= MESH_PORTRAIT_BOTTOM ? neededPortrait : neededLandscape;
            if (mMeshCopies[i] > 0 && mMeshCopies[i] >= needed) {
                continue;
            }
            rebuildMesh(i, needed);
        }
    }

    /** 与 LuminescenceGL.requiredCopies 相同：按可见世界宽度决定横向平铺份数。 */
    private static int requiredCopies(LuminescenceMesh mesh, float hUnits) {
        if (mesh == null || mesh.positionSpanX <= 0f) {
            return 1;
        }
        int copies = (int) Math.ceil((2.0 * hUnits) / mesh.positionSpanX);
        return LuminescenceMesh.clampCopies(copies);
    }

    /** 索引网格展开成非索引三角形列表，写进预分配的缓冲；只在份数变化时重建。 */
    private void rebuildMesh(int index, int copies) {
        int actualCopies = LuminescenceMesh.clampCopies(copies);
        LuminescenceMesh.ExtendedMesh extended =
                LuminescenceMesh.extend(mMeshes[index], actualCopies);
        float[] interleaved = extended.interleaved;
        short[] indices = extended.indices;
        ByteBuffer buffer = mMeshBuffers[index];
        buffer.clear();
        for (int i = 0; i < indices.length; i++) {
            int base = (indices[i] & 0xFFFF) * MESH_FLOATS;
            for (int a = 0; a < MESH_FLOATS; a++) {
                buffer.putFloat(interleaved[base + a]);
            }
        }
        mMeshVertexCounts[index] = indices.length;
        mMeshCopies[index] = actualCopies;
        mPendingMeshUpload[index] = true;
    }

    private void drawSprites(VkPassFrame frame, LuminescenceScene scene) {
        ByteBuffer buffer = mSpriteBuffer;
        buffer.clear();
        int vertexCount = 0;
        float scrollX = scene.scrollOffset();
        int spotCount = scene.spotCount();
        for (int i = 0; i < spotCount; i++) {
            if (!scene.isSpotVisible(i)) {
                continue;
            }
            scene.fillSpotColor(i, mColorScratch);
            vertexCount = appendSpriteQuad(
                    buffer,
                    vertexCount,
                    scrollX + scene.spotX(i),
                    scene.spotY(i),
                    scene.spotWidth(i),
                    scene.spotHeight(i),
                    mColorScratch[0],
                    mColorScratch[1],
                    mColorScratch[2],
                    mColorScratch[3],
                    scene.spotTexture(i));
        }

        if (scene.touchOpacity() > 0f) {
            scene.fillTouchTint(mColorScratch);
            vertexCount = appendSpriteQuad(
                    buffer,
                    vertexCount,
                    scene.touchSpotX(),
                    scene.touchSpotY(),
                    scene.touchSpotSize(),
                    scene.touchSpotSize(),
                    mColorScratch[0],
                    mColorScratch[1],
                    mColorScratch[2],
                    mColorScratch[3],
                    TEX_TOUCH);
        }

        mSpritePush[0] = scene.width();
        mSpritePush[1] = scene.height();
        frame.pushConstants(mSpritePass, mSpritePush);
        frame.setVertexCount(mSpritePass, vertexCount);
        if (vertexCount > 0) {
            frame.upload(SPRITE_BUFFER, buffer, vertexCount * SPRITE_STRIDE_BYTES);
        }
    }

    /**
     * 一个精灵四边形的两个三角形，角点顺序与 GLES 的 aCorner 一致：
     * 左上(0,0)、右上(1,0)、左下(0,1)、右下(1,1)。
     */
    private static int appendSpriteQuad(
            ByteBuffer buffer,
            int vertexCount,
            float x,
            float y,
            float width,
            float height,
            float r,
            float g,
            float b,
            float a,
            int texture) {
        if (vertexCount + VERTICES_PER_QUAD > MAX_SPRITE_VERTICES) {
            return vertexCount;
        }
        float x1 = x + width;
        float y1 = y + height;
        vertexCount = putSpriteVertex(buffer, vertexCount, x, y, 0f, 0f, r, g, b, a, texture);
        vertexCount = putSpriteVertex(buffer, vertexCount, x1, y, 1f, 0f, r, g, b, a, texture);
        vertexCount = putSpriteVertex(buffer, vertexCount, x, y1, 0f, 1f, r, g, b, a, texture);
        vertexCount = putSpriteVertex(buffer, vertexCount, x1, y, 1f, 0f, r, g, b, a, texture);
        vertexCount = putSpriteVertex(buffer, vertexCount, x, y1, 0f, 1f, r, g, b, a, texture);
        vertexCount = putSpriteVertex(buffer, vertexCount, x1, y1, 1f, 1f, r, g, b, a, texture);
        return vertexCount;
    }

    private static int putSpriteVertex(
            ByteBuffer buffer,
            int vertexCount,
            float pixelX,
            float pixelY,
            float u,
            float v,
            float r,
            float g,
            float b,
            float a,
            int texture) {
        buffer.putFloat(pixelX);
        buffer.putFloat(pixelY);
        buffer.putFloat(u);
        buffer.putFloat(v);
        buffer.putFloat(r);
        buffer.putFloat(g);
        buffer.putFloat(b);
        buffer.putFloat(a);
        buffer.putFloat(texture);
        return vertexCount + 1;
    }

    private void drawMeshes(VkPassFrame frame, LuminescenceScene scene) {
        for (int i = 0; i < mPendingMeshUpload.length; i++) {
            if (mPendingMeshUpload[i] && mMeshVertexCounts[i] > 0) {
                frame.upload(
                        MESH_BUFFERS[i], mMeshBuffers[i], mMeshVertexCounts[i] * MESH_STRIDE_BYTES);
                mPendingMeshUpload[i] = false;
            }
        }

        mMeshPush[0] = scene.shaderOffsetX();
        mMeshPush[1] = scene.shaderOffsetY();
        mMeshPush[2] = scene.shaderOffsetZ();
        mMeshPush[3] = scene.shaderEffectOn();
        mMeshPush[4] = scene.hUnits();
        mMeshPush[5] = scene.vUnits();
        mMeshPush[6] = scene.meshScrollShift();

        boolean landscape = scene.isLandscape();
        int activeTop = landscape ? MESH_LANDSCAPE_TOP : MESH_PORTRAIT_TOP;
        int activeBottom = landscape ? MESH_LANDSCAPE_BOTTOM : MESH_PORTRAIT_BOTTOM;
        for (int i = 0; i < mMeshPasses.length; i++) {
            VkPass pass = mMeshPasses[i];
            if (pass == null) {
                continue;
            }
            frame.pushConstants(pass, mMeshPush);
            boolean active = i == activeTop || i == activeBottom;
            frame.setVertexCount(pass, active ? mMeshVertexCounts[i] : 0);
        }
    }

    private void zeroAllPasses(VkPassFrame frame) {
        if (mSpritePass != null) {
            frame.setVertexCount(mSpritePass, 0);
        }
        for (VkPass pass : mMeshPasses) {
            if (pass != null) {
                frame.setVertexCount(pass, 0);
            }
        }
    }
}
