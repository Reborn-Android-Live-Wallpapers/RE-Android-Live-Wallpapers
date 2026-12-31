package com.reandroid.wallpaper.grass;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.view.MotionEvent;

import com.reandroid.plugin.VkBloom;
import com.reandroid.plugin.VkPass;
import com.reandroid.plugin.VkPassFrame;
import com.reandroid.plugin.VkPassRendererDelegate;
import com.reandroid.plugin.VkPassScene;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Arrays;

/**
 * Grass 的 VK 渲染器 —— 壁纸与预览共用这一份。
 *
 * <p>原来写了两遍（{@code GrassVKPluginEngine} 喂壁纸、{@code GrassVKSurfaceView} 喂预览）。
 * 它是唯一需要知道"自己是不是在预览里"的壁纸（场景初始化不同），所以构造时收一个标记。
 */
final class GrassVkDelegate extends VkPassRendererDelegate {

    /** {@link #buildGrassLightParams} 的长度。 */
    private static final int GRASS_LIGHT_PARAM_COUNT = 22;

    static final float BLUR_SIGMA_STEPS = 2.0f;
    private static final String SHADERS = "grass/shaders/Vulkan/grassvk_";
    private static final String GRASS = "grassVertices";
    private static final String INDICES = "grassIndices";
    private static final String SPRITES = "spriteVertices";
    private static final String LIGHT = "grassLight";
    private static final String SUN = "sunParams";
    private static final int GRASS_STRIDE = GrassRenderDataBuilder.FLOATS_PER_GRASS_VERTEX;
    private static final int SPRITE_STRIDE = GrassSpriteRecorder.FLOATS_PER_VERTEX;
    private static final int MAX_GRASS_VERTICES = 50000;
    private static final int MAX_GRASS_INDICES = 150000;
    private static final int MAX_SPRITE_VERTICES = 60000 + 2 * 16384;

    private final SharedPreferences mPrefs;
    private final boolean mPreview;
    private final ByteBuffer mGrassVertices =
            directBuffer(MAX_GRASS_VERTICES * GRASS_STRIDE * Float.BYTES);
    private final ByteBuffer mGrassIndices = directBuffer(MAX_GRASS_INDICES * Short.BYTES);
    private final ByteBuffer mSpriteBytes =
            directBuffer(MAX_SPRITE_VERTICES * SPRITE_STRIDE * Float.BYTES);
    private final FloatBuffer mSpriteVertices = mSpriteBytes.asFloatBuffer();
    private final ByteBuffer mLightUniforms =
            directBuffer((GrassConstants.FIREFLY_LIGHT_MAX + 7) * 16);
    private final ByteBuffer mSunUniforms = directBuffer(20 * Float.BYTES);
    private final VkPass[] mSpritePasses = new VkPass[GrassVkTextures.SPRITE_COUNT];
    private final float[] mSkyPush = new float[8];
    private final float[] mSpritePush = new float[20];
    private final float[] mMoonPush = new float[32];
    private final float[] mSunPush = new float[24];

    private VkPass mSky;
    private VkPass mGrass;
    private VkPass mSun;
    private VkPass mMoon;
    private VkPass mDayMoon;
    private VkBloom mBloom;
    private boolean mIndicesUploaded;

    private GrassScene mScene;

    private int mWidth, mHeight;
    private short[] mCachedIndices = new short[0];
    private final NightStarsLayer mNightStars = new NightStarsLayer();
    private final GrassRenderDataBuilder.StarBatches mStarBatches =
            new GrassRenderDataBuilder.StarBatches();
    /** 光源与逐叶萤火虫遮挡，与 GLES 路径共用同一份逻辑。 */
    private final GrassFireflyLighting mFireflyLighting = new GrassFireflyLighting();
    /** 草叶光照的每帧参数，见 {@link #buildGrassLightParams}。 */
    private final float[] mGrassLightParams = new float[GRASS_LIGHT_PARAM_COUNT];
    /** 辉光的每帧参数，见 {@link #buildGlowParams}。 */
    private final float[] mGlowParams = new float[6];
    /** 程序化太阳的每帧参数，见 {@link #buildSunParams}。 */
    private final float[] mSunParams = new float[19];

    /** 天气状态（预览里按固定间隔轮播，壁纸路径读联网天气）。 */
    private final GrassWeatherIntegration mWeatherIntegration = new GrassWeatherIntegration();
    /** 天气图层几何，与 GLES 共用；这里录成顶点数组交给 native。 */
    private final GrassWeatherRenderer mWeatherRenderer = new GrassWeatherRenderer();

    private final GrassSpriteRecorder mWeatherTone = new GrassSpriteRecorder();
    private final GrassSpriteRecorder mWeatherBack = new GrassSpriteRecorder();
    private final GrassSpriteRecorder mWeatherFront = new GrassSpriteRecorder();

    private boolean mVisible = true;
    private boolean mSceneCreated;

    private static final int SLOT_WEATHER_TONE = 23;
    /** 白色 1x1：天气的闪电闪光直接复用星空那颗白星槽位。 */
    private static final int SLOT_WHITE = 5;

    GrassVkDelegate(Context context, SharedPreferences prefs, boolean preview) {
        super(context);
        mPrefs = prefs;
        mPreview = preview;
    }

    private static ByteBuffer directBuffer(int bytes) {
        return ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder());
    }

    @Override
    public String logTag() {
        return "GrassVK";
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
        mWidth = width;
        mHeight = height;
        if (mScene == null) {
            mScene = new GrassScene(width, height);
            if (mPrefs != null) {
                mScene.setPluginPrefs(mPrefs);
                mNightStars.setPluginPrefs(mPrefs);
                mWeatherIntegration.setPluginPrefs(mPrefs);
                mWeatherRenderer.setPluginPrefs(mPrefs);
            }
            mScene.init(mPreview);
            initWeather();
        } else {
            mScene.resize(width, height);
        }
        mWeatherRenderer.setViewport(mWidth, mHeight);
    }

    /**
     * 天气图层初始化：几何与 GLES 同一份，只是纹理由精灵槽位代替 GL 纹理 id。
     *
     * <p>天气在 VK 上走"录顶点 → native 画"这条路，所以这里没有 GL 上下文可用
     * （{@code setHeadless}）。
     */
    private void initWeather() {
        if (mSceneCreated) {
            return;
        }
        mSceneCreated = true;
        mWeatherRenderer.setHeadless(true);
        mWeatherRenderer.setViewport(mWidth, mHeight);
        mWeatherRenderer.setDensity(context.getResources().getDisplayMetrics().density);
        mWeatherRenderer.loadTextures(
                (path, repeat, mipmap) -> weatherSlotForAsset(path), (r, g, b, a) -> SLOT_WHITE);
        mWeatherRenderer.setToneTexture(SLOT_WEATHER_TONE);
        mWeatherIntegration.onCreate(context);
        if (mVisible) {
            mWeatherIntegration.start(mPreview);
        }
    }

    /** 资产路径 → VK 精灵槽位，与 {@link GrassVkTextures} 一致。 */
    private int weatherSlotForAsset(String assetPath) {
        switch (assetPath) {
            case "grass/drawable/grass_rain_streak.png":
                return 9;
            case "grass/drawable/grass_weather_snow_01.png":
                return 10;
            case "grass/drawable/grass_weather_snow_02.png":
                return 11;
            case "grass/drawable/grass_weather_snow_03.png":
                return 12;
            case "grass/drawable/grass_weather_snow_04.png":
                return 13;
            case "grass/drawable/grass_weather_fog_01.png":
                return 14;
            case "grass/drawable/grass_weather_fog_02.png":
                return 15;
            case "grass/drawable/grass_weather_cloud_01.png":
                return 16;
            case "grass/drawable/grass_weather_cloud_02.png":
                return 17;
            case "grass/drawable/grass_weather_cloud_03.png":
                return 18;
            case "grass/drawable/grass_weather_cloud_04.png":
                return 19;
            case "grass/drawable/grass_weather_lightning_01.png":
                return 20;
            case "grass/drawable/grass_weather_lightning_02.png":
                return 21;
            case "grass/drawable/grass_weather_lightning_03.png":
                return 22;
            default:
                return 0;
        }
    }

    @Override
    public void onVisibilityChanged(boolean visible) {
        mVisible = visible;
        if (!mSceneCreated) {
            return;
        }
        if (visible) {
            mWeatherIntegration.start(mPreview);
        } else {
            mWeatherIntegration.stop();
        }
    }

    @Override
    protected void buildScene(VkPassScene scene) {
        mIndicesUploaded = false;
        scene.createBuffer(GRASS, GRASS_STRIDE * Float.BYTES, MAX_GRASS_VERTICES, true);
        scene.createIndexBuffer(INDICES, MAX_GRASS_INDICES);
        scene.createBuffer(SPRITES, SPRITE_STRIDE * Float.BYTES, MAX_SPRITE_VERTICES, true);
        scene.createUniformBuffer(LIGHT, mLightUniforms.capacity());
        scene.createUniformBuffer(SUN, mSunUniforms.capacity());
        scene.createTexture("aa", VkPassScene.FILTER_NEAREST, VkPassScene.ADDRESS_REPEAT);
        mSky = scene.add(pass(
                        "sky", new int[0], 0, VkPass.TOPOLOGY_TRIANGLE_LIST, VkPass.BLEND_NONE))
                .pushConstants(32);
        for (int i = 0; i < 5; i++) {
            // Linear filtering at the top must never sample the bottom of the sky gradient.
            scene.createTexture("sky" + i);
            mSky.texture(i, "sky" + i);
        }
        mGrass = scene.add(pass(
                        "grass",
                        new int[] {2, 4, 2, 1},
                        GRASS_STRIDE,
                        VkPass.TOPOLOGY_TRIANGLE_LIST,
                        VkPass.BLEND_ALPHA))
                .buffer(GRASS, 0)
                .indexed(INDICES, 0)
                .uniforms(LIGHT)
                .pushConstants(80)
                .texture(0, "aa");
        mSun = scene.add(pass(
                        "sun",
                        new int[0],
                        0,
                        VkPass.TOPOLOGY_TRIANGLE_STRIP,
                        VkPass.BLEND_ADDITIVE))
                .pushConstants(96)
                .uniforms(SUN)
                .blendFactors(
                        VkPass.FACTOR_SRC_ALPHA,
                        VkPass.FACTOR_ONE,
                        VkPass.FACTOR_ONE,
                        VkPass.FACTOR_ZERO)
                .texture(0, "sunLut0")
                .texture(1, "sunLut1")
                .texture(2, "sunLut2");
        for (int i = 0; i < mSpritePasses.length; i++) {
            mSpritePasses[i] = scene.add(spritePass("sprite", i, 80));
        }
        mMoon = scene.add(spritePass("moon", 3, 128));
        mDayMoon = scene.add(spritePass("moon", 3, 128))
                .blendFactors(
                        VkPass.FACTOR_ONE, VkPass.FACTOR_ONE_MINUS_SRC_COLOR,
                        VkPass.FACTOR_ONE, VkPass.FACTOR_ONE_MINUS_SRC_COLOR);
        mBloom = new VkBloom(scene, SHADERS + "glow", true);

        GrassVkTextures.uploadSkyTextures(context, scene);
        GrassVkTextures.uploadAATexture(scene);
        GrassVkTextures.uploadSpriteTextures(context, scene);
        GrassVkTextures.uploadSunTextures(context, scene);
    }

    private static VkPass pass(
            String shader, int[] attributes, int floats, int topology, int blend) {
        return new VkPass(
                SHADERS + shader + ".vert.spv",
                SHADERS + shader + ".frag.spv",
                attributes,
                floats * Float.BYTES,
                topology,
                blend);
    }

    private static VkPass spritePass(String shader, int slot, int pushBytes) {
        return pass(
                        shader,
                        new int[] {2, 2, 1},
                        SPRITE_STRIDE,
                        VkPass.TOPOLOGY_TRIANGLE_LIST,
                        VkPass.BLEND_ALPHA)
                .buffer(SPRITES, 0)
                .pushConstants(pushBytes)
                .texture(0, GrassVkTextures.sprite(slot));
    }

    @Override
    protected void updateFrame(VkPassFrame frame, long now) {
        frame.beginDraws();
        if (mScene == null) return;

        // 天气要先于场景更新：颜色/透明度/粒子都挂在 SceneData 上
        GrassWeatherIntegration.FrameUpdate weatherUpdate =
                mWeatherIntegration.update(now, mPreview);
        if (weatherUpdate.clearSceneWeather) {
            mScene.setWeatherState(null);
        }
        if (weatherUpdate.stateToApply != null) {
            mScene.setWeatherState(weatherUpdate.stateToApply);
        }

        mScene.update(now);
        SceneData sd = mScene.getSceneData();

        if (sd.bladeIndexRebuildNeeded || !mIndicesUploaded) {
            mCachedIndices = mScene.mRenderDataBuilder.buildGrassIndexArray();
            mGrassIndices.asShortBuffer().put(mCachedIndices);
            frame.upload(INDICES, mGrassIndices, mCachedIndices.length * Short.BYTES);
            mIndicesUploaded = true;
        }

        /*
         * 萤火虫批必须建在草叶顶点**之前**：光源与逐叶遮挡都从这一批里取
         * （见 GrassFireflyLighting），而遮挡会进顶点数组。两批都只建一次 ——
         * 传统萤火虫那条路有状态，建两次 flare 计时会走双倍。
         */
        GrassRenderDataBuilder builder = mScene.mRenderDataBuilder;
        final int spriteStride = GrassRenderDataBuilder.FLOATS_PER_SPRITE_VERTEX;
        float[] fireflyBody = builder.buildFireflySpriteVertices(sd);
        int fireflyBodyCount = builder.getFireflyVertexCount();
        float[] fireflyFlare = builder.buildFireflyFlareSpriteVertices(sd);
        int fireflyFlareCount = builder.getFireflyFlareVertexCount();
        mFireflyLighting.update(
                sd,
                fireflyBody,
                fireflyBodyCount * spriteStride,
                fireflyFlare,
                fireflyFlareCount * spriteStride,
                now);

        float[] sky = mScene.mRenderDataBuilder.computeSkyParams(sd);
        float[] verts = mScene.mRenderDataBuilder.buildGrassVertexArray(sd);
        int vertCount = mScene.mRenderDataBuilder.getGrassVertexCount();

        GrassRenderDataBuilder.StarBatches stars = mScene.mRenderDataBuilder.buildStarBatches(
                mNightStars, sd, mWidth, mHeight, mStarBatches);

        /*
         * 天气图层：几何与 GLES 同一份（GrassWeatherRenderer），这里录成顶点批。
         * 三趟的顺序与 GLES 一致：色调在天空之后、云雨雪分草后/草前两趟。
         */
        boolean weatherOn = mWeatherIntegration.isWeatherEnabled();
        mWeatherTone.begin();
        mWeatherRenderer.drawWeatherBackground(sd, weatherOn, null, mWeatherTone);
        mWeatherBack.begin();
        mWeatherRenderer.drawWeatherOverlays(sd, false, weatherOn, null, mWeatherBack);
        mWeatherFront.begin();
        mWeatherRenderer.drawWeatherOverlays(sd, true, weatherOn, null, mWeatherFront);

        float[] glow = buildGlowParams(sd);
        mBloom.update(
                frame,
                sd.glowEnabled,
                mWidth,
                mHeight,
                glow[0],
                glow[1],
                glow[2],
                glow[3],
                BLUR_SIGMA_STEPS,
                glow[4],
                glow[5]);
        System.arraycopy(sky, 0, mSkyPush, 0, 4);
        mSkyPush[4] = sky[5];
        mSkyPush[5] = sky[4];
        frame.draw(mSky, 0, 3, mSkyPush);

        mSpriteVertices.clear();
        System.arraycopy(sd.projectionMatrix, 0, mSpritePush, 0, 16);
        drawWeather(frame, mWeatherTone);
        if (sd.proceduralSunEnabled
                && frame.hasTexture("sunLut0")
                && frame.hasTexture("sunLut1")
                && frame.hasTexture("sunLut2")) {
            drawProceduralSun(frame, sd);
        } else {
            drawSprite(frame, 0, builder.buildSunSpriteVertices(sd), builder.getSunVertexCount());
        }
        drawSprite(frame, 5, stars.white, stars.whiteCount);
        drawSprite(frame, 6, stars.warm, stars.warmCount);
        drawSprite(frame, 7, stars.cool, stars.coolCount);
        drawSprite(frame, 8, stars.yellow, stars.yellowCount);
        drawMoon(frame, sd, builder);
        drawWeather(frame, mWeatherBack);

        if (vertCount > 0 && mCachedIndices.length > 0) {
            mGrassVertices.asFloatBuffer().put(verts, 0, vertCount * GRASS_STRIDE);
            frame.upload(GRASS, mGrassVertices, vertCount * GRASS_STRIDE * Float.BYTES);
            uploadGrassLight(frame, buildGrassLightParams(sd));
            frame.draw(mGrass, 0, mCachedIndices.length, mSpritePush);
        }

        drawSprite(
                frame,
                1,
                builder.buildDandelionSpriteVertices(sd),
                builder.getDandelionVertexCount());
        drawSprite(frame, 2, fireflyBody, fireflyBodyCount);
        drawSprite(frame, 4, fireflyFlare, fireflyFlareCount);
        drawWeather(frame, mWeatherFront);
        frame.upload(SPRITES, mSpriteBytes, mSpriteVertices.position() * Float.BYTES);
    }

    private void drawSprite(VkPassFrame frame, int slot, float[] vertices, int count) {
        int first = mSpriteVertices.position() / SPRITE_STRIDE;
        int written = appendSprites(vertices, count);
        frame.draw(mSpritePasses[slot], first, written, mSpritePush);
    }

    private int appendSprites(float[] vertices, int count) {
        int available = Math.min(count, mSpriteVertices.remaining() / SPRITE_STRIDE);
        int wholeTriangles = available - available % 3;
        if (wholeTriangles > 0) mSpriteVertices.put(vertices, 0, wholeTriangles * SPRITE_STRIDE);
        return wholeTriangles;
    }

    private void drawWeather(VkPassFrame frame, GrassSpriteRecorder recorder) {
        int base = mSpriteVertices.position() / SPRITE_STRIDE;
        int written = appendSprites(recorder.vertices(), recorder.vertexFloats() / SPRITE_STRIDE);
        float[] headers = recorder.headers();
        int limit = recorder.batchCount() * GrassSpriteRecorder.HEADER_FLOATS;
        for (int h = 0; h < limit; h += GrassSpriteRecorder.HEADER_FLOATS) {
            int slot = (int) headers[h];
            int first = (int) headers[h + 1];
            int count = Math.min((int) headers[h + 2], written - first);
            if (count <= 0 || slot < 0 || slot >= mSpritePasses.length) continue;
            System.arraycopy(headers, h + 3, mSpritePush, 16, 4);
            frame.draw(mSpritePasses[slot], base + first, count, mSpritePush);
        }
        Arrays.fill(mSpritePush, 16, 20, 1.0f);
    }

    private void drawMoon(VkPassFrame frame, SceneData sd, GrassRenderDataBuilder builder) {
        float[] vertices = builder.buildMoonSpriteVertices(sd);
        int first = mSpriteVertices.position() / SPRITE_STRIDE;
        int count = appendSprites(vertices, builder.getMoonVertexCount());
        if (count <= 0) return;
        float[] params = builder.buildMoonParams(sd);
        System.arraycopy(sd.projectionMatrix, 0, mMoonPush, 0, 16);
        System.arraycopy(params, 0, mMoonPush, 16, 16);
        frame.draw(params[3] > .5f ? mDayMoon : mMoon, first, count, mMoonPush);
    }

    private void drawProceduralSun(VkPassFrame frame, SceneData sd) {
        float[] params = buildSunParams(sd);
        System.arraycopy(sd.projectionMatrix, 0, mSunPush, 0, 16);
        System.arraycopy(params, 0, mSunPush, 16, 5);
        mSunPush[22] = 320.0f;

        FloatBuffer uniforms = mSunUniforms.asFloatBuffer();
        uniforms.put(params[5]).put(params, 9, 10).put(params[18]);
        uniforms.position(16);
        uniforms.put(params, 6, 3);
        frame.upload(SUN, mSunUniforms);
        frame.draw(mSun, 0, 4, mSunPush);
    }

    // std140 layout of GrassLightBlock in grassvk_grass.frag.
    private void uploadGrassLight(VkPassFrame frame, float[] params) {
        FloatBuffer uniforms = mLightUniforms.asFloatBuffer();
        for (int i = 0; i < GrassConstants.FIREFLY_LIGHT_MAX; i++) {
            uniforms.put(mFireflyLighting.lights, i * 3, 3).put(0);
        }
        uniforms.put(params, 19, 3).put(params[18]);
        uniforms.put(params[16]).put(params[17]).put(0).put(0);
        uniforms.put(params, 0, 4);
        uniforms.put(params[4]).put(params[14]).put(params[15]).put(0);
        uniforms.put(params, 5, 3).put(0);
        uniforms.put(params, 8, 3).put(0);
        uniforms.put(params, 11, 3).put(0);
        frame.upload(LIGHT, mLightUniforms);
    }

    /**
     * 草叶光照的每帧参数，由 {@link #uploadGrassLight} 写入 shader 的 uniform block：
     * {@code [0..4]} 总强度 / 高光门控 / 横截面张角 / 叶根系数 / 叶尖系数，
     * {@code [5..7]} 透射色、{@code [8..10]} 冷影、{@code [11..13]} 迎光边颜色，
     * {@code [14..15]} 迎光边增益 / 阴影增益，
     * {@code [16..18]} 萤火虫增益 / 半径 / 本色还原增益，{@code [19..21]} 萤火虫光色。
     */
    private float[] buildGrassLightParams(SceneData sd) {
        float[] out = mGrassLightParams;
        out[0] = sd.lightStrength;
        out[1] = sd.lightHighlight;
        out[2] = GrassConstants.GRASS_LIGHT_CROSS_ANGLE;
        out[3] = GrassConstants.GRASS_LIGHT_HEIGHT_DIM;
        out[4] = GrassConstants.GRASS_LIGHT_HEIGHT_GAIN;
        out[5] = sd.lightTransmit[0];
        out[6] = sd.lightTransmit[1];
        out[7] = sd.lightTransmit[2];
        out[8] = sd.lightCool[0];
        out[9] = sd.lightCool[1];
        out[10] = sd.lightCool[2];
        out[11] = GrassConstants.GRASS_LIGHT_RIM[0];
        out[12] = GrassConstants.GRASS_LIGHT_RIM[1];
        out[13] = GrassConstants.GRASS_LIGHT_RIM[2];
        out[14] = GrassConstants.GRASS_LIGHT_RIM_GAIN;
        out[15] = GrassConstants.GRASS_LIGHT_SHADOW_GAIN;
        out[16] = sd.fireflyLightEnabled ? GrassConstants.FIREFLY_LIGHT_GAIN : 0.0f;
        out[17] = GrassConstants.FIREFLY_LIGHT_RADIUS;
        out[18] = mFireflyLighting.albedoBoost;
        out[19] = GrassConstants.FIREFLY_LIGHT_TINT[0];
        out[20] = GrassConstants.FIREFLY_LIGHT_TINT[1];
        out[21] = GrassConstants.FIREFLY_LIGHT_TINT[2];
        return out;
    }

    /**
     * 辉光的每帧参数：阈值 / 过渡宽度 / 模糊半径 / 叠加强度 / 黄昏影调强度 / 影调指数。
     *
     * <p>与 GLES 的 {@code GlowRenderer.endScene} + {@code setTone} 一一对应；
     * 影调**每帧都要给**，黄昏过去之后必须回到 0（见 GrassScene.duskTone）。
     */
    private float[] buildGlowParams(SceneData sd) {
        float[] out = mGlowParams;
        out[0] = GrassConstants.GLOW_THRESHOLD;
        out[1] = GrassConstants.GLOW_SOFT_KNEE;
        out[2] = GrassConstants.GLOW_RADIUS;
        out[3] = GrassConstants.GLOW_STRENGTH;
        out[4] = sd.duskTone;
        out[5] = GrassConstants.DUSK_TONE_GAMMA;
        return out;
    }

    /**
     * 程序化太阳的每帧参数，由 {@link #drawProceduralSun} 写入 shader：
     * 分辨率 / 太阳位置 / 时间 / 不透明度 / 本体染色，然后是 {@code GrassConstants} 里
     * 那组观感常量（两个渲染器同一份）。
     */
    private float[] buildSunParams(SceneData sd) {
        float[] p = mSunParams;
        p[0] = mWidth;
        p[1] = mHeight;
        p[2] = sd.sunX;
        p[3] = sd.sunY;
        p[4] = sd.animNowMs * 0.001f;
        p[5] = sd.sunAlpha;
        p[6] = sd.sunTint[0];
        p[7] = sd.sunTint[1];
        p[8] = sd.sunTint[2];
        p[9] = GrassConstants.SUN_CIRCLE_ALPHA;
        p[10] = GrassConstants.SUN_CIRCLE_OFFSET;
        p[11] = GrassConstants.SUN_CIRCLE_OFFSET_RATIO;
        p[12] = GrassConstants.SUN_ANNULUS_ALPHA;
        p[13] = GrassConstants.SUN_RAY_ALPHA;
        p[14] = GrassConstants.SUN_DYNAMIC_RAY_ALPHA;
        p[15] = GrassConstants.SUN_FLARE_BRIGHTNESS;
        p[16] = GrassConstants.SUN_CORE_GAIN;
        p[17] = GrassConstants.SUN_QUALITY;
        p[18] = GrassConstants.SUN_22_OPEN;
        return p;
    }

    @Override
    public void onPluginPrefsChanged(SharedPreferences prefs) {
        if (mScene != null) {
            mScene.setPluginPrefs(prefs);
            mNightStars.setPluginPrefs(prefs);
        }
    }

    @Override
    public void onSceneOffset(float xOffset) {
        if (mScene != null) mScene.setOffset(xOffset);
    }

    @Override
    public void onSceneTouch(float x, float y) {
        // 点击放出一颗粒子（移植自原版 MTK grass addTap）；完整手势走 onTouchEvent。
        if (mScene != null) mScene.onTouchDown(x, y, SystemClock.uptimeMillis());
    }

    /**
     * 完整触摸事件：点击撒粒子与滑动交互都在场景里排队处理。
     *
     * 覆盖默认实现（默认只把按下转成 onSceneTouch）—— 否则一次按下会重复入队。
     */
    @Override
    public void onTouchEvent(MotionEvent event) {
        if (event == null || mScene == null) {
            return;
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mScene.onTouchDown(event.getX(), event.getY(), event.getEventTime());
                break;
            case MotionEvent.ACTION_MOVE:
                mScene.onTouchMove(event.getX(), event.getY(), event.getEventTime());
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                mScene.onTouchUp();
                break;
            default:
                break;
        }
    }
}
