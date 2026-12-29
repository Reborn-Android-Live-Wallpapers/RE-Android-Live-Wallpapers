package com.reandroid.wallpaper.fall;

import android.content.Context;
import android.content.SharedPreferences;
import android.opengl.Matrix;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.MotionEvent;

import com.reandroid.plugin.VkBloom;
import com.reandroid.plugin.VkPass;
import com.reandroid.plugin.VkPassFrame;
import com.reandroid.plugin.VkPassRendererDelegate;
import com.reandroid.plugin.VkPassScene;
import com.reandroid.settings.WallpaperSettings;
import com.reandroid.utils.MathUtils;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Fall 的 VK 渲染器 —— 壁纸与预览共用这一份。
 *
 * <p>原来写了两遍（{@code FallVKPluginEngine} 喂壁纸、{@code FallVKSurfaceView} 喂预览）。
 * 触摸手势（滑动波纹）是 fall 特有的，跟着内容一起搬到这边。
 */
final class FallVkDelegate extends VkPassRendererDelegate {

    private static final long SETTINGS_SYNC_INTERVAL_MS = 1000L;
    /** {@link #buildAlgaeParams} 的长度。 */
    private static final int ALGAE_PARAM_COUNT = 22;
    /** {@link #buildGlowParams} 的长度。 */
    private static final int GLOW_PARAM_COUNT = 12;

    private static final String SHADERS = "fall/shaders/Vulkan/fallvk_";
    private static final String MESH = "waterMesh";
    private static final String INDICES = "waterIndices";
    private static final String UNIFORMS = "waterUniforms";
    private static final int DROP_LIMIT = 80;
    private static final int UNIFORM_BYTES = 2736;
    // The scene uses a fixed world-space grid independent of the output size.
    private static final int MESH_COLUMNS = FallScene.MESH_RESOLUTION + 2;
    private static final int MESH_ROWS = FallScene.meshYIntervals(MESH_COLUMNS);
    private static final int MAX_VERTICES = (MESH_COLUMNS + 1) * (MESH_ROWS + 1);
    private static final int MAX_INDICES = MESH_COLUMNS * MESH_ROWS * 6;
    private static final float[] CLIP = {1, 0, 0, 0, 0, -1, 0, 0, 0, 0, .5f, 0, 0, 0, .5f, 1};

    private final SharedPreferences mPrefs;
    private final ByteBuffer mVertices = directBuffer(MAX_VERTICES * 5 * Float.BYTES);
    private final ByteBuffer mIndices = directBuffer(MAX_INDICES * Short.BYTES);
    private final ByteBuffer mUniforms = directBuffer(UNIFORM_BYTES);
    private final float[] mProjectionView = new float[16];
    private final float[] mCorrected = new float[16];
    private final float[] mModel = new float[16];
    private final float[] mPush = new float[32];

    private FallScene mScene;
    private VkPassScene mVkScene;
    private VkPass mWater;
    private VkPass mLeaf;
    private VkBloom mBloom;
    private boolean mMeshUploaded;
    private int mLeafTextureCount = 1;
    private boolean mGreenLeavesEnabled;
    private long mLastAtlasSyncCheckMs;
    private int mSurfaceWidth;
    private int mSurfaceHeight;
    /** 预览里把一天压进 30 秒；壁纸路径用真实时间。 */
    private boolean mPreview;
    /** 多指分别计距、各自落点；见 {@link FallTouchTracker}。 */
    private final FallTouchTracker mTouchTracker = new FallTouchTracker();
    /** 每帧复用的蓝藻参数，见 {@link #buildAlgaeParams}。 */
    private final float[] mAlgaeParams = new float[ALGAE_PARAM_COUNT];
    /** 每帧复用的辉光参数，见 {@link #buildGlowParams}。 */
    private final float[] mGlowParams = new float[GLOW_PARAM_COUNT];

    FallVkDelegate(Context context, SharedPreferences prefs) {
        super(context);
        mPrefs = prefs;
    }

    private static ByteBuffer directBuffer(int bytes) {
        return ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder());
    }

    @Override
    public String logTag() {
        return "FallVK";
    }

    @Override
    public Object getScene() {
        return mScene;
    }

    @Override
    public boolean isReady() {
        return mScene != null && super.isReady();
    }

    @Override
    public void ensureScene(int width, int height) {
        if (width <= 0 || height <= 0) return;
        mSurfaceWidth = width;
        mSurfaceHeight = height;
        if (mScene == null) {
            mScene = new FallScene(width, height);
            mScene.setPreview(mPreview);
            mScene.setLeafTextureCount(mLeafTextureCount);
            if (mPrefs != null) mScene.setPluginPrefs(mPrefs);
        } else {
            mScene.resize(width, height);
        }
    }

    @Override
    protected void buildScene(VkPassScene scene) {
        mVkScene = scene;
        mMeshUploaded = false;
        scene.createBuffer(MESH, 5 * Float.BYTES, MAX_VERTICES, false);
        scene.createIndexBuffer(INDICES, MAX_INDICES);
        scene.createUniformBuffer(UNIFORMS, UNIFORM_BYTES);
        scene.createTexture("algae", VkPassScene.FILTER_LINEAR, VkPassScene.ADDRESS_REPEAT);
        mGreenLeavesEnabled = greenLeavesEnabled();
        mLeafTextureCount = FallVkTextures.uploadTextures(context, scene, mGreenLeavesEnabled);
        if (mScene != null) mScene.setLeafTextureCount(mLeafTextureCount);

        mWater = scene.add(new VkPass(SHADERS + "water.vert.spv", SHADERS + "water.frag.spv",
                new int[] {3, 2}, 5 * Float.BYTES, VkPass.TOPOLOGY_TRIANGLE_LIST, VkPass.BLEND_ALPHA))
                .buffer(MESH, 0).indexed(INDICES, 0).uniforms(UNIFORMS).pushConstants(128)
                .blendFactors(VkPass.FACTOR_SRC_ALPHA, VkPass.FACTOR_ZERO,
                        VkPass.FACTOR_ONE, VkPass.FACTOR_ZERO)
                .texture(0, "mask").texture(2, "sky").texture(3, "algae");
        mLeaf = scene.add(new VkPass(SHADERS + "leaf.vert.spv", SHADERS + "leaf.frag.spv",
                new int[0], 0, VkPass.TOPOLOGY_TRIANGLE_STRIP, VkPass.BLEND_ALPHA))
                .uniforms(UNIFORMS).pushConstants(128).texture(0, "leaves").texture(2, "algae");
        mBloom = new VkBloom(scene, SHADERS + "glow", false);
    }

    @Override
    public void destroyRenderer() {
        super.destroyRenderer();
        mVkScene = null;
    }

    /** 绿叶图集切换后要重传（同样每秒查一次设置）。 */
    @Override
    public void syncTexturesIfNeeded() {
        if (mVkScene == null) return;
        long now = SystemClock.uptimeMillis();
        if (now - mLastAtlasSyncCheckMs < SETTINGS_SYNC_INTERVAL_MS) return;
        mLastAtlasSyncCheckMs = now;
        boolean enabled = greenLeavesEnabled();
        if (enabled == mGreenLeavesEnabled) return;
        mLeafTextureCount = FallVkTextures.uploadLeafAtlas(context, mVkScene, enabled);
        mGreenLeavesEnabled = enabled;
        if (mScene != null) mScene.setLeafTextureCount(mLeafTextureCount);
    }

    @Override
    protected void updateFrame(VkPassFrame frame, long now) {
        frame.beginDraws();
        if (mScene == null) return;
        mScene.update(now);
        FallScene.SceneData data = mScene.getSceneData();
        if (mScene.consumeMeshBufferRebuildRequested() || !mMeshUploaded) uploadMesh(frame, data);
        float[] glow = buildGlowParams();
        boolean glowActive = mBloom.update(frame, mScene.isGlowEnabled(), mSurfaceWidth,
                mSurfaceHeight, glow[0], glow[1], glow[2], glow[3], 0, 0, 1);
        uploadUniforms(frame, data, glow, glowActive);

        Matrix.multiplyMM(mProjectionView, 0, data.getProjectionMatrix(), 0, data.getViewMatrix(), 0);
        Matrix.multiplyMM(mCorrected, 0, CLIP, 0, mProjectionView, 0);
        System.arraycopy(mCorrected, 0, mPush, 0, 16);
        mPush[16] = 1;
        mPush[17] = 0;
        mPush[18] = 1;
        mPush[19] = 0;
        mPush[20] = data.getGlHeight();
        mPush[21] = data.getBgScale();
        mPush[22] = data.getMeshScaleX();
        mPush[23] = data.getMeshScaleY();
        mPush[24] = data.getDxMul();
        mPush[25] = data.getXOffset();
        mPush[26] = Float.intBitsToFloat(data.getRotate());
        mPush[27] = mScene.getStarAmount();
        mPush[28] = (now % 30000L) * 0.001f;
        mPush[29] = mSurfaceWidth > 0 ? mSurfaceHeight / (float) mSurfaceWidth : 1f;
        mPush[30] = 0;
        mPush[31] = 0;
        frame.draw(mWater, 0, data.getWaterMeshIndexCount(), mPush);

        float[] tint = mScene.getLeafTintRgb();
        System.arraycopy(tint, 0, mPush, 27, 3);
        mPush[30] = mScene.getLeafTintAmount();
        mPush[31] = mScene.getLeafTintValue();
        float[] leaves = mScene.buildLeafDataForVK();
        for (int base = 0; base < mScene.getVKLeafCount() * 6; base += 6) {
            float altitude = leaves[base + 4];
            float alpha = MathUtils.clamp(1.0f - (altitude - .4f) / .1f, 0, 1);
            if (alpha <= .001f) continue;
            float x = leaves[base] - 2.0f * data.getXOffset();
            float y = leaves[base + 1];
            float scale = leaves[base + 2];
            float angle = leaves[base + 3] * .01745329252f;
            float cos = (float) Math.cos(angle) * scale;
            float sin = (float) Math.sin(angle) * scale;
            mPush[17] = Math.floorMod((int) leaves[base + 5], mLeafTextureCount);
            mPush[18] = 1.0f / mLeafTextureCount;
            if (altitude > 0.0f) {
                float offset = altitude * .2f;
                drawLeaf(frame, x - offset, y - offset, cos, sin, alpha * .15f, true);
            }
            drawLeaf(frame, x, y, cos, sin, alpha, false);
        }
    }

    private void drawLeaf(VkPassFrame frame, float x, float y, float cos, float sin,
            float alpha, boolean shadow) {
        Matrix.setIdentityM(mModel, 0);
        mModel[0] = cos;
        mModel[1] = sin;
        mModel[4] = -sin;
        mModel[5] = cos;
        mModel[12] = x;
        mModel[13] = y;
        Matrix.multiplyMM(mPush, 0, mCorrected, 0, mModel, 0);
        mPush[16] = alpha;
        mPush[19] = shadow ? 1 : 0;
        mPush[20] = x;
        mPush[21] = y;
        mPush[22] = cos * .55f;
        mPush[23] = sin * .55f;
        mPush[24] = -sin * .55f;
        mPush[25] = cos * .55f;
        frame.draw(mLeaf, 0, 4, mPush);
    }

    private void uploadMesh(VkPassFrame frame, FallScene.SceneData data) {
        FloatBuffer out = mVertices.asFloatBuffer();
        float[] vertices = data.getWaterMeshVertices();
        float[] coords = data.getWaterMeshTexCoords();
        int vertexCount = data.getWaterMeshVertexCount();
        for (int i = 0; i < vertexCount; i++) {
            out.put(vertices, i * 3, 3).put(coords, i * 2, 2);
        }
        int indexCount = data.getWaterMeshIndexCount();
        mIndices.asShortBuffer().put(data.getWaterMeshIndices(), 0, indexCount);
        frame.upload(MESH, mVertices, vertexCount * 5 * Float.BYTES);
        frame.upload(INDICES, mIndices, indexCount * Short.BYTES);
        mMeshUploaded = true;
    }

    // std140 offsets of DropBlock, shared by the water and leaf shaders.
    private void uploadUniforms(VkPassFrame frame, FallScene.SceneData data,
            float[] glow, boolean glowActive) {
        int count = Math.min(DROP_LIMIT, data.getActiveDropCount());
        mUniforms.asFloatBuffer().put(data.getDropData(), 0, count * 4);
        mUniforms.putInt(1280, count);
        FloatBuffer floats = mUniforms.asFloatBuffer();
        floats.position(1296 / Float.BYTES);
        floats.put(mScene.getSkyWeights(), 0, 4);
        for (int i = 0; i < count; i++) {
            floats.put(data.getAlgaePower()[i]).put(data.getAlgaeWorld(), i * 2, 2).put(0);
        }
        float[] algae = buildAlgaeParams(data);
        floats.position(2592 / Float.BYTES);
        floats.put(algae, 0, 2).put(algae, 16, 6);
        floats.put(algae[2]).put(algae[3]).put(algae[5]).put(algae[6]).put(algae[4]);
        floats.position(2656 / Float.BYTES);
        floats.put(algae, 7, 3).put(0).put(algae, 10, 3).put(0).put(algae, 13, 3).put(0);
        floats.put(glow, 5, 4).put(glow, 9, 3).put(glowActive ? glow[4] : 0);
        frame.upload(UNIFORMS, mUniforms);
    }

    /**
     * 蓝藻的每帧参数，由 {@link #uploadUniforms} 写入 shader 的 uniform block：
     * {@code [0]} 水面可见度，{@code [1]} 叶子受光可见度，
     * {@code [2..6]} 阈值 / 波带 / 增益 / 噪声尺度 / 亮弧尺度，
     * {@code [7..9]} low、{@code [10..12]} high、{@code [13..15]} 叶子受光色，
     * {@code [16..21]} 世界→网格的度量、坐标尺度与偏移。
     *
     * <p>世界→网格的后三项与 {@code FallGL.drawLeaves} 里那组 uniform 同一套算式，
     * 少一项叶子上的光就和水面那圈错位。
     */
    private float[] buildAlgaeParams(FallScene.SceneData data) {
        float[] out = mAlgaeParams;
        float meshScaleX = data.getMeshScaleX();
        float meshScaleY = data.getMeshScaleY();
        float halfH = Math.max(1e-4f, data.getGlHeight() * 0.5f);
        out[0] = mScene.getAlgaeAmount();
        out[1] = mScene.getLeafAlgaeAmount();
        out[2] = FallScene.ALGAE_THRESHOLD;
        out[3] = FallScene.ALGAE_BAND;
        out[4] = FallScene.ALGAE_GAIN;
        out[5] = FallScene.ALGAE_NOISE_TILE;
        out[6] = FallScene.ALGAE_ARC_SCALE;
        out[7] = FallScene.ALGAE_LOW[0];
        out[8] = FallScene.ALGAE_LOW[1];
        out[9] = FallScene.ALGAE_LOW[2];
        out[10] = FallScene.ALGAE_HIGH[0];
        out[11] = FallScene.ALGAE_HIGH[1];
        out[12] = FallScene.ALGAE_HIGH[2];
        out[13] = FallScene.LEAF_LIGHT_COLOR[0];
        out[14] = FallScene.LEAF_LIGHT_COLOR[1];
        out[15] = FallScene.LEAF_LIGHT_COLOR[2];
        out[16] = meshScaleX * data.getDxMul();
        out[17] = meshScaleY / halfH;
        out[18] = meshScaleX;
        out[19] = meshScaleY / halfH;
        out[20] = (data.getXOffset() * 2.0f + 1.0f) * meshScaleX;
        out[21] = meshScaleY;
        return out;
    }

    /**
     * 辉光的每帧参数：
     * {@code [0..3]} 阈值 / 过渡宽度 / 模糊半径 / 叠加强度（前两个随蓝藻权重混），
     * {@code [4]} 发光体增益（辉光关掉时给 0 —— 不画而不是画暗一点），
     * {@code [5..8]} 发光体位置与两轴半宽，{@code [9..11]} 颜色。
     *
     * <p>纵向半宽按屏幕长宽比折算：UV 是逐轴归一化的，不折算竖屏上画出来是竖椭圆。
     * 与 {@code FallGL.drawWaterQuad} 里那条算式同一份。
     */
    private float[] buildGlowParams() {
        float[] out = mGlowParams;
        float algae = mScene.getAlgaeAmount();
        out[0] = MathUtils.mix(FallScene.GLOW_THRESHOLD, FallScene.GLOW_THRESHOLD_ALGAE, algae);
        out[1] = FallScene.GLOW_SOFT_KNEE;
        out[2] = FallScene.GLOW_RADIUS;
        out[3] = MathUtils.mix(FallScene.GLOW_STRENGTH, FallScene.GLOW_STRENGTH_ALGAE, algae);
        out[4] = mScene.isGlowEnabled() ? mScene.getEmitterWeight() * FallScene.EMITTER_GAIN : 0f;
        out[5] = FallScene.EMITTER_X;
        out[6] = FallScene.EMITTER_Y;
        out[7] = FallScene.EMITTER_HALF_W;
        out[8] = mSurfaceHeight > 0
                ? FallScene.EMITTER_HALF_W
                        * FallScene.EMITTER_ASPECT
                        * mSurfaceWidth
                        / (float) mSurfaceHeight
                : FallScene.EMITTER_HALF_W * FallScene.EMITTER_ASPECT;
        out[9] = FallScene.EMITTER_COLOR[0];
        out[10] = FallScene.EMITTER_COLOR[1];
        out[11] = FallScene.EMITTER_COLOR[2];
        return out;
    }

    /** 与 GLES 同源：直接读插件自己的 prefs。 */
    private boolean greenLeavesEnabled() {
        return mPrefs != null && mPrefs.getBoolean(WallpaperSettings.KEY_FALL_GREEN_LEAVES, false);
    }

    @Override
    public void onPreviewChanged(boolean preview) {
        mPreview = preview;
        if (mScene != null) mScene.setPreview(preview);
    }

    @Override
    public void onPluginPrefsChanged(SharedPreferences prefs) {
        if (mScene != null) mScene.setPluginPrefs(prefs);
    }

    @Override
    public void onSceneOffset(float xOffset) {
        if (mScene != null) mScene.setOffset(xOffset);
    }

    @Override
    public void onSceneTouch(float x, float y) {
        if (mScene != null) mScene.addDrop((int) x, (int) y);
    }

    /**
     * fall 特有的滑动手势：按住拖动能连续落叶子，但每移动 42px 才落一片。
     *
     * <p>覆盖了默认实现（默认只把按下转成 onSceneTouch）—— 两者不能同时生效，否则
     * 一次按下会落两片。
     */
    @Override
    public void onTouchEvent(MotionEvent event) {
        if (event == null || mScene == null) return;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                int index = event.getActionIndex();
                float x = event.getX(index);
                float y = event.getY(index);
                mTouchTracker.down(event.getPointerId(index), x, y, event.getEventTime());
                mScene.addDrop((int) x, (int) y);
                break;
            }
            case MotionEvent.ACTION_MOVE:
                if (!mScene.isSwipeRippleEnabled()) break;
                for (int i = 0; i < event.getPointerCount(); i++) {
                    float power = mTouchTracker.move(
                            event.getPointerId(i),
                            event.getX(i),
                            event.getY(i),
                            event.getEventTime());
                    if (power >= 0f) {
                        mScene.addDrop((int) event.getX(i), (int) event.getY(i));
                    }
                }
                break;
            case MotionEvent.ACTION_POINTER_UP:
                mTouchTracker.up(event.getPointerId(event.getActionIndex()));
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                mTouchTracker.reset();
                break;
            default:
                break;
        }
    }

    /** 系统指令里的 tap 也落一片。 */
    @Override
    public void onCommand(String action, int x, int y, int z, Bundle extras) {
        if (action != null && action.toLowerCase().contains("tap") && mScene != null) {
            mScene.addDrop(x, y);
        }
    }
}
