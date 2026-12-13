package com.reandroid.wallpaper.mushroom;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.opengl.GLES30;
import android.opengl.GLUtils;
import android.opengl.Matrix;
import android.util.Log;

import com.reandroid.gles.GLESScene;
import com.reandroid.utils.AssetLoader;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * OpenGL ES 3.2 renderer for the mushroom diorama.
 *
 * <p>Geometry is the Assimp-converted OBJ set (already Y-up); the butterflies
 * are the original MD2 files, converted from Z-up at load time. One textured
 * Blinn-Phong-ish program draws everything solid; water, the light shaft and
 * the lens flare are additive passes on top.
 */
public class MushroomGL extends GLESScene {

    private static final String TAG = "MushroomGL";

    private static final String MODEL_BG = "mushroom/data/mushroom_bg.obj";
    private static final String MODEL_GRASS = "mushroom/data/mushroom_grass.obj";
    private static final String MODEL_FLOOR = "mushroom/data/mushroom_floor.obj";
    private static final String MODEL_LIGHT = "mushroom/data/mushroom_light.obj";
    private static final String MODEL_CLUSTER = "mushroom/data/mushroom_cluster.obj";
    private static final String MODEL_WATER = "mushroom/data/mushroom_water.obj";

    private static final String TEX_BG = "mushroom/drawable/mushroom_bg.jpg";
    private static final String TEX_GRASS = "mushroom/drawable/mushroom_grass.png";
    private static final String TEX_FLOOR = "mushroom/drawable/mushroom_floor.jpg";
    private static final String TEX_LIGHT = "mushroom/drawable/mushroom_light.png";
    private static final String TEX_CLUSTER = "mushroom/drawable/mushroom_cluster.jpg";
    private static final String TEX_WATER = "mushroom/drawable/mushroom_water.png";

    private static final String[] TEX_BUTTERFLY = {
            "mushroom/drawable/mushroom_butterfly_blue.jpg",
            "mushroom/drawable/mushroom_butterfly_blue.jpg",
            "mushroom/drawable/mushroom_butterfly_middle.jpg",
            "mushroom/drawable/mushroom_butterfly_yellow.jpg",
            "mushroom/drawable/mushroom_butterfly_yellow.jpg",
            "mushroom/drawable/mushroom_butterfly_middle.jpg",
    };
    private static final String[] MD2_PATHS = {
            "mushroom/data/mushroom_blue_left.md2",
            "mushroom/data/mushroom_blue_right.md2",
            "mushroom/data/mushroom_blue_middle.md2",
            "mushroom/data/mushroom_yellow_left.md2",
            "mushroom/data/mushroom_yellow_right.md2",
            "mushroom/data/mushroom_yellow_middle.md2",
    };

    private static final String[] TEX_LENS = {
            "mushroom/drawable/mushroom_lens_01.jpg",
            "mushroom/drawable/mushroom_lens_02.jpg",
            "mushroom/drawable/mushroom_lens_03.jpg",
            "mushroom/drawable/mushroom_lens_04.jpg",
    };

    private static final float[] LIGHT_TRANSLATION = {-0.4f, 0.4f, 0.0f};
    private static final float[] BG_TRANSLATION = {0.0f, 0.2f, 0.0f};
    private static final int DEFAULT_BUTTERFLIES = 2;
    private static final int MAX_BUTTERFLIES = 6;
    /**
     * The painted backdrop was authored for 16:9; tall screens reveal its top rim.
     * Scale it uniformly so the texture is not stretched, and so the 2x landscape
     * camera stays inside the cylinder instead of looking at its outer wall.
     */
    private static final float BG_SCALE = 2.0f;
    private static final float FLIP_OBJ_V = 1.0f;
    private static final float FLIP_MD2_V = 0.0f;

    private static final float NEAR = 0.1f;
    private static final float FAR = 100.0f;

    private final Context mContext;
    private final MushroomScene mScene = new MushroomScene();

    private int mMeshProgram;
    private int mFlareProgram;
    private int mGrassProgram;

    private int mGrassVp;
    private int mGrassTime;
    private int mGrassPlane;
    private int mGrassLocalLoc;
    private int mGrassRootLoc;
    private int mGrassYawLoc;
    private int mGrassHeightLoc;
    private int mGrassWidthLoc;
    private int mGrassBendLoc;
    private int mGrassPhaseLoc;
    private int mGrassBaseColorLoc;
    private int mGrassTipColorLoc;
    private ProceduralGrass mProceduralGrass;
    private volatile boolean mProceduralGrassEnabled;

    private int mMeshMvp;
    private int mMeshModel;
    private int mMeshTex;
    private int mMeshLightPos;
    private int mMeshCameraPos;
    private int mMeshAmbient;
    private int mMeshDiffuse;
    private int mMeshSpecular;
    private int mMeshUnlit;
    private int mMeshTwoSided;
    private int mMeshFlipV;
    private int mMeshOpacity;
    private int mMeshAlphaTest;

    private int mFlareCenter;
    private int mFlareSize;
    private int mFlareTex;
    private int mFlareColor;

    private int mPositionLoc;
    private int mNormalLoc;
    private int mUvLoc;

    private int mFlarePosLoc;
    private int mFlareUvLoc;

    private ObjMesh mBg;
    private ObjMesh mGrass;
    private ObjMesh mFloor;
    private ObjMesh mLight;
    private ObjMesh mCluster;
    private ObjMesh mWater;
    private Md2Mesh[] mButterflies;

    private int mTexBg;
    private int mTexGrass;
    private int mTexFloor;
    private int mTexLight;
    private int mTexCluster;
    private int mTexWater;
    private int[] mTexButterflies;
    private int[] mTexLens;

    private int mFlareQuad;

    private final float[] mProjection = new float[16];
    private final float[] mView = new float[16];
    private final float[] mViewProjection = new float[16];
    private final float[] mModel = new float[16];
    private final float[] mMvp = new float[16];
    private final float[] mCamera = new float[3];
    private final float[] mLightWorld = new float[3];

    private boolean mInitialized;
    private boolean mFailed;
    private long mStartTimeMs = -1L;
    /** Number of visible butterflies; each one is the left/right/middle MD2 trio. */
    private volatile int mButterflyCount = DEFAULT_BUTTERFLIES;

    public void setPluginPrefs(SharedPreferences prefs) {
        if (prefs == null) return;
        mScene.setAutoOrbit(prefs.getBoolean("mushroom_auto_orbit", true));
        mProceduralGrassEnabled = prefs.getBoolean("mushroom_procedural_grass", false);
        int count = prefs.getInt("mushroom_butterflies", DEFAULT_BUTTERFLIES);
        if (count < 0) count = 0;
        if (count > MAX_BUTTERFLIES) count = MAX_BUTTERFLIES;
        mButterflyCount = count;
    }

    public MushroomGL(int width, int height, Context context) {
        super(width, height);
        mContext = context.getApplicationContext();
        mScene.setViewport(width, height);
    }

    @Override
    protected void onCreate() {
        if (mInitialized || mFailed || mResources == null) return;

        mMeshProgram = createProgram(MESH_VERTEX_SHADER, MESH_FRAGMENT_SHADER);
        mFlareProgram = createProgram(FLARE_VERTEX_SHADER, FLARE_FRAGMENT_SHADER);
        mGrassProgram = createProgram(GRASS_VERTEX_SHADER, GRASS_FRAGMENT_SHADER);
        if (mMeshProgram == 0 || mFlareProgram == 0 || mGrassProgram == 0) {
            mFailed = true;
            return;
        }

        mMeshMvp = GLES30.glGetUniformLocation(mMeshProgram, "uMvp");
        mMeshModel = GLES30.glGetUniformLocation(mMeshProgram, "uModel");
        mMeshTex = GLES30.glGetUniformLocation(mMeshProgram, "uTex");
        mMeshLightPos = GLES30.glGetUniformLocation(mMeshProgram, "uLightPos");
        mMeshCameraPos = GLES30.glGetUniformLocation(mMeshProgram, "uCameraPos");
        mMeshAmbient = GLES30.glGetUniformLocation(mMeshProgram, "uAmbient");
        mMeshDiffuse = GLES30.glGetUniformLocation(mMeshProgram, "uDiffuse");
        mMeshSpecular = GLES30.glGetUniformLocation(mMeshProgram, "uSpecular");
        mMeshUnlit = GLES30.glGetUniformLocation(mMeshProgram, "uUnlit");
        mMeshTwoSided = GLES30.glGetUniformLocation(mMeshProgram, "uTwoSided");
        mMeshFlipV = GLES30.glGetUniformLocation(mMeshProgram, "uFlipV");
        mMeshOpacity = GLES30.glGetUniformLocation(mMeshProgram, "uOpacity");
        mMeshAlphaTest = GLES30.glGetUniformLocation(mMeshProgram, "uAlphaTest");

        mPositionLoc = GLES30.glGetAttribLocation(mMeshProgram, "aPosition");
        mNormalLoc = GLES30.glGetAttribLocation(mMeshProgram, "aNormal");
        mUvLoc = GLES30.glGetAttribLocation(mMeshProgram, "aUv");

        mFlareCenter = GLES30.glGetUniformLocation(mFlareProgram, "uCenter");
        mFlareSize = GLES30.glGetUniformLocation(mFlareProgram, "uSize");
        mFlareTex = GLES30.glGetUniformLocation(mFlareProgram, "uTex");
        mFlareColor = GLES30.glGetUniformLocation(mFlareProgram, "uColor");
        mFlarePosLoc = GLES30.glGetAttribLocation(mFlareProgram, "aPosition");
        mFlareUvLoc = GLES30.glGetAttribLocation(mFlareProgram, "aUv");

        mGrassVp = GLES30.glGetUniformLocation(mGrassProgram, "uVp");
        mGrassTime = GLES30.glGetUniformLocation(mGrassProgram, "uTime");
        mGrassPlane = GLES30.glGetUniformLocation(mGrassProgram, "uPlane");
        mGrassLocalLoc = GLES30.glGetAttribLocation(mGrassProgram, "aLocal");
        mGrassRootLoc = GLES30.glGetAttribLocation(mGrassProgram, "aRoot");
        mGrassYawLoc = GLES30.glGetAttribLocation(mGrassProgram, "aYaw");
        mGrassHeightLoc = GLES30.glGetAttribLocation(mGrassProgram, "aHeight");
        mGrassWidthLoc = GLES30.glGetAttribLocation(mGrassProgram, "aWidth");
        mGrassBendLoc = GLES30.glGetAttribLocation(mGrassProgram, "aBend");
        mGrassPhaseLoc = GLES30.glGetAttribLocation(mGrassProgram, "aPhase");
        mGrassBaseColorLoc = GLES30.glGetAttribLocation(mGrassProgram, "aBaseColor");
        mGrassTipColorLoc = GLES30.glGetAttribLocation(mGrassProgram, "aTipColor");

        try {
            mBg = ObjMesh.load(mContext, MODEL_BG);
            mGrass = ObjMesh.load(mContext, MODEL_GRASS);
            mFloor = ObjMesh.load(mContext, MODEL_FLOOR);
            mLight = ObjMesh.load(mContext, MODEL_LIGHT);
            mCluster = ObjMesh.load(mContext, MODEL_CLUSTER);
            mWater = ObjMesh.load(mContext, MODEL_WATER);
            mProceduralGrass = ProceduralGrass.create(mContext);

            mButterflies = new Md2Mesh[MD2_PATHS.length];
            mTexButterflies = new int[MD2_PATHS.length];
            for (int i = 0; i < MD2_PATHS.length; i++) {
                mButterflies[i] = Md2Mesh.load(mContext, MD2_PATHS[i]);
            }

            mTexBg = loadTexture(TEX_BG, GLES30.GL_REPEAT);
            mTexGrass = loadTexture(TEX_GRASS, GLES30.GL_REPEAT);
            mTexFloor = loadTexture(TEX_FLOOR, GLES30.GL_REPEAT);
            mTexLight = loadTexture(TEX_LIGHT, GLES30.GL_CLAMP_TO_EDGE);
            mTexCluster = loadTexture(TEX_CLUSTER, GLES30.GL_CLAMP_TO_EDGE);
            mTexWater = loadTexture(TEX_WATER, GLES30.GL_CLAMP_TO_EDGE);
            for (int i = 0; i < MD2_PATHS.length; i++) {
                mTexButterflies[i] = loadTexture(
                        TEX_BUTTERFLY[i], GLES30.GL_CLAMP_TO_EDGE);
            }
            mTexLens = new int[TEX_LENS.length];
            for (int i = 0; i < TEX_LENS.length; i++) {
                mTexLens[i] = loadTexture(TEX_LENS[i], GLES30.GL_CLAMP_TO_EDGE);
            }

            createFlareQuad();
            computeLightWorldPosition();

            GLES30.glEnable(GLES30.GL_DEPTH_TEST);
            GLES30.glDepthFunc(GLES30.GL_LEQUAL);
            GLES30.glEnable(GLES30.GL_CULL_FACE);
            GLES30.glCullFace(GLES30.GL_BACK);
            mInitialized = true;
        } catch (Exception e) {
            Log.e(TAG, "Failed to build the mushroom scene", e);
            mFailed = true;
        }
    }

    private void computeLightWorldPosition() {
        mLightWorld[0] = mLight.centerX + LIGHT_TRANSLATION[0];
        mLightWorld[1] = mLight.centerY + LIGHT_TRANSLATION[1];
        mLightWorld[2] = mLight.centerZ + LIGHT_TRANSLATION[2];
    }

    private int loadTexture(String path, int wrap) {
        Bitmap bitmap = AssetLoader.decodeBitmap(mContext, path);
        if (bitmap == null) {
            Log.e(TAG, "Texture missing: " + path);
            return 0;
        }
        int[] textures = new int[1];
        GLES30.glGenTextures(1, textures, 0);
        int id = textures[0];
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id);
        GLES30.glTexParameteri(
                GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER,
                GLES30.GL_LINEAR_MIPMAP_LINEAR);
        GLES30.glTexParameteri(
                GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, wrap);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, wrap);
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1);
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bitmap, 0);
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D);
        bitmap.recycle();
        return id;
    }

    private void createFlareQuad() {
        float[] data = {
                -1f, -1f, 0f, 0f,
                1f, -1f, 1f, 0f,
                -1f, 1f, 0f, 1f,
                1f, 1f, 1f, 1f,
        };
        FloatBuffer buffer = ByteBuffer.allocateDirect(data.length * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
        buffer.put(data).position(0);
        int[] ids = new int[1];
        GLES30.glGenBuffers(1, ids, 0);
        mFlareQuad = ids[0];
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, mFlareQuad);
        GLES30.glBufferData(
                GLES30.GL_ARRAY_BUFFER, data.length * 4, buffer, GLES30.GL_STATIC_DRAW);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0);
    }

    @Override
    public void drawFrame(long timeMs) {
        if (!mInitialized) return;
        mScene.update(timeMs);

        boolean landscape = mWidth > mHeight;
        mScene.cameraPosition(landscape, mCamera);

        GLES30.glViewport(0, 0, mWidth, mHeight);
        GLES30.glClearColor(0.055f, 0.075f, 0.035f, 1.0f);
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT | GLES30.GL_DEPTH_BUFFER_BIT);

        float aspect = mHeight == 0 ? 1.0f : (float) mWidth / (float) mHeight;
        // jPCT's setFOV() is horizontal. Android's perspectiveM() wants a
        // vertical angle, so derive it from the screen aspect.
        float verticalFov = (float) Math.toDegrees(
                2.0 * Math.atan(Math.tan(MushroomScene.FOV_X_RAD * 0.5) / aspect));
        Matrix.perspectiveM(mProjection, 0, verticalFov, aspect, NEAR, FAR);
        Matrix.setLookAtM(
                mView, 0,
                mCamera[0], mCamera[1], mCamera[2],
                mScene.lookAtX(), mScene.lookAtY(), mScene.lookAtZ(),
                0.0f, 1.0f, 0.0f);
        Matrix.multiplyMM(mViewProjection, 0, mProjection, 0, mView, 0);

        GLES30.glEnable(GLES30.GL_DEPTH_TEST);
        GLES30.glDepthMask(true);
        GLES30.glDisable(GLES30.GL_BLEND);
        GLES30.glUseProgram(mMeshProgram);
        GLES30.glUniform3f(mMeshLightPos, mLightWorld[0], mLightWorld[1], mLightWorld[2]);
        GLES30.glUniform3f(mMeshCameraPos, mCamera[0], mCamera[1], mCamera[2]);
        GLES30.glUniform1f(mMeshFlipV, FLIP_OBJ_V);

        // Backdrop: unlit so its baked colours stay exactly as painted.
        Matrix.setIdentityM(mModel, 0);
        Matrix.translateM(mModel, 0, BG_TRANSLATION[0], BG_TRANSLATION[1], BG_TRANSLATION[2]);
        Matrix.scaleM(mModel, 0, BG_SCALE, BG_SCALE, BG_SCALE);
        drawMesh(mBg, mTexBg, mModel, true, false, 0.0f, 1.0f, 0.0f, 0.0f, 0.0f, FLIP_OBJ_V);
        Matrix.setIdentityM(mModel, 0);
        drawMesh(mFloor, mTexFloor, mModel, false, true, 0.0f, 1.0f, 0.55f, 0.65f, 0.18f, FLIP_OBJ_V);
        drawMesh(mCluster, mTexCluster, mModel, false, false, 0.0f, 1.0f, 0.55f, 0.7f, 0.22f, FLIP_OBJ_V);
        if (mProceduralGrassEnabled && mProceduralGrass != null) {
            drawProceduralGrass(timeMs);
            GLES30.glUseProgram(mMeshProgram);
        } else {
            // Grass is an alpha-cutout card set: discard transparent texels but still write depth.
            drawMesh(mGrass, mTexGrass, mModel, false, true, 0.35f, 1.0f, 0.5f, 0.65f, 0.0f, FLIP_OBJ_V);
        }

        // Butterflies interpolate their two neighbouring MD2 frames each draw.
        GLES30.glUniform1f(mMeshFlipV, FLIP_MD2_V);
        float sequence = mScene.sequence();
        int butterflyCount = mButterflyCount;
        for (int i = 0; i < butterflyCount; i++) {
            // The first two copies are the original blue/yellow pair and share the
            // scene clock. Extras alternate colours and are phase-shifted so they
            // do not stack on the same point of the loop.
            int set = i & 1;
            float butterflySequence = sequence;
            if (i >= 2) {
                butterflySequence += 0.37f * (i - 1);
                butterflySequence -= (float) Math.floor(butterflySequence);
            }
            for (int part = 0; part < 3; part++) {
                int index = set * 3 + part;
                mButterflies[index].update(butterflySequence);
                drawMd2(mButterflies[index], mTexButterflies[index], 0.25f);
            }
        }

        // Additive water and light shaft.
        GLES30.glEnable(GLES30.GL_BLEND);
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE);
        GLES30.glDepthMask(false);

        Matrix.setIdentityM(mModel, 0);
        Matrix.rotateM(mModel, 0, (float) Math.toDegrees(mScene.waterAngle()), 0f, 1f, 0f);
        GLES30.glUniform1f(mMeshFlipV, FLIP_OBJ_V);
        drawMesh(mWater, mTexWater, mModel, true, false, 0.0f, 1.0f, 0.0f, 0.0f, 0.0f, FLIP_OBJ_V);

        Matrix.setIdentityM(mModel, 0);
        Matrix.translateM(mModel, 0, LIGHT_TRANSLATION[0], LIGHT_TRANSLATION[1], LIGHT_TRANSLATION[2]);
        drawMesh(mLight, mTexLight, mModel, true, false, 0.0f, 1.0f, 0.0f, 0.0f, 0.0f, FLIP_OBJ_V);

        GLES30.glDepthMask(true);
        GLES30.glDisable(GLES30.GL_BLEND);

        drawLensFlare();

        GLES30.glDisable(GLES30.GL_DEPTH_TEST);
        GLES30.glUseProgram(0);
    }

    private void drawMesh(ObjMesh mesh, int texture, float[] model,
                          boolean unlit, boolean twoSided,
                          float alphaTest, float opacity,
                          float ambient, float diffuse, float specular,
                          float flipV) {
        Matrix.multiplyMM(mMvp, 0, mViewProjection, 0, model, 0);
        GLES30.glUniformMatrix4fv(mMeshMvp, 1, false, mMvp, 0);
        GLES30.glUniformMatrix4fv(mMeshModel, 1, false, model, 0);
        GLES30.glUniform1f(mMeshUnlit, unlit ? 1.0f : 0.0f);
        GLES30.glUniform1f(mMeshTwoSided, twoSided ? 1.0f : 0.0f);
        GLES30.glUniform1f(mMeshOpacity, opacity);
        GLES30.glUniform1f(mMeshAlphaTest, alphaTest);
        GLES30.glUniform1f(mMeshAmbient, ambient);
        GLES30.glUniform1f(mMeshDiffuse, diffuse);
        GLES30.glUniform1f(mMeshSpecular, specular);
        GLES30.glUniform1f(mMeshFlipV, flipV);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture);
        GLES30.glUniform1i(mMeshTex, 0);

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, mesh.vbo);
        int stride = 8 * 4;
        GLES30.glEnableVertexAttribArray(mPositionLoc);
        GLES30.glVertexAttribPointer(mPositionLoc, 3, GLES30.GL_FLOAT, false, stride, 0);
        GLES30.glEnableVertexAttribArray(mNormalLoc);
        GLES30.glVertexAttribPointer(mNormalLoc, 3, GLES30.GL_FLOAT, false, stride, 12);
        GLES30.glEnableVertexAttribArray(mUvLoc);
        GLES30.glVertexAttribPointer(mUvLoc, 2, GLES30.GL_FLOAT, false, stride, 24);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, mesh.vertexCount);
        GLES30.glDisableVertexAttribArray(mPositionLoc);
        GLES30.glDisableVertexAttribArray(mNormalLoc);
        GLES30.glDisableVertexAttribArray(mUvLoc);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0);
    }

    private void drawMd2(Md2Mesh mesh, int texture, float alphaTest) {
        Matrix.setIdentityM(mModel, 0);
        Matrix.multiplyMM(mMvp, 0, mViewProjection, 0, mModel, 0);
        GLES30.glUniformMatrix4fv(mMeshMvp, 1, false, mMvp, 0);
        GLES30.glUniformMatrix4fv(mMeshModel, 1, false, mModel, 0);
        GLES30.glUniform1f(mMeshUnlit, 1.0f);
        GLES30.glUniform1f(mMeshTwoSided, 1.0f);
        GLES30.glUniform1f(mMeshOpacity, 1.0f);
        GLES30.glUniform1f(mMeshAlphaTest, alphaTest);
        GLES30.glUniform1f(mMeshFlipV, FLIP_MD2_V);

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture);
        GLES30.glUniform1i(mMeshTex, 0);

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, mesh.vbo);
        int stride = 8 * 4;
        GLES30.glEnableVertexAttribArray(mPositionLoc);
        GLES30.glVertexAttribPointer(mPositionLoc, 3, GLES30.GL_FLOAT, false, stride, 0);
        GLES30.glEnableVertexAttribArray(mNormalLoc);
        GLES30.glVertexAttribPointer(mNormalLoc, 3, GLES30.GL_FLOAT, false, stride, 12);
        GLES30.glEnableVertexAttribArray(mUvLoc);
        GLES30.glVertexAttribPointer(mUvLoc, 2, GLES30.GL_FLOAT, false, stride, 24);
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, mesh.ibo);
        GLES30.glDrawElements(
                GLES30.GL_TRIANGLES, mesh.indexCount, GLES30.GL_UNSIGNED_SHORT, 0);
        GLES30.glDisableVertexAttribArray(mPositionLoc);
        GLES30.glDisableVertexAttribArray(mNormalLoc);
        GLES30.glDisableVertexAttribArray(mUvLoc);
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0);
    }

    private void drawProceduralGrass(long timeMs) {
        if (mStartTimeMs < 0L) mStartTimeMs = timeMs;
        GLES30.glUseProgram(mGrassProgram);
        GLES30.glUniformMatrix4fv(mGrassVp, 1, false, mViewProjection, 0);
        // Keep the shader clock relative; an epoch-millisecond float loses the
        // per-frame increments long before the blades get a chance to move.
        GLES30.glUniform1f(mGrassTime, (timeMs - mStartTimeMs) * 0.001f);

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, mProceduralGrass.baseVbo);
        GLES30.glEnableVertexAttribArray(mGrassLocalLoc);
        GLES30.glVertexAttribPointer(mGrassLocalLoc, 2, GLES30.GL_FLOAT, false, 8, 0);
        GLES30.glVertexAttribDivisor(mGrassLocalLoc, 0);

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, mProceduralGrass.instanceVbo);
        int stride = ProceduralGrass.FLOATS_PER_INSTANCE * 4;
        grassInstanceAttrib(mGrassRootLoc, 3, 0, stride);
        grassInstanceAttrib(mGrassYawLoc, 1, 12, stride);
        grassInstanceAttrib(mGrassHeightLoc, 1, 16, stride);
        grassInstanceAttrib(mGrassWidthLoc, 1, 20, stride);
        grassInstanceAttrib(mGrassBendLoc, 1, 24, stride);
        grassInstanceAttrib(mGrassPhaseLoc, 1, 28, stride);
        grassInstanceAttrib(mGrassBaseColorLoc, 3, 32, stride);
        grassInstanceAttrib(mGrassTipColorLoc, 3, 44, stride);

        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, mProceduralGrass.ibo);
        // Blades are two crossed single-sided planes; both sides have to render.
        GLES30.glDisable(GLES30.GL_CULL_FACE);
        GLES30.glUniform1f(mGrassPlane, 0.0f);
        GLES30.glDrawElementsInstanced(
                GLES30.GL_TRIANGLES, 18, GLES30.GL_UNSIGNED_SHORT, 0,
                mProceduralGrass.instanceCount);
        GLES30.glUniform1f(mGrassPlane, 1.0f);
        GLES30.glDrawElementsInstanced(
                GLES30.GL_TRIANGLES, 18, GLES30.GL_UNSIGNED_SHORT, 0,
                mProceduralGrass.instanceCount);
        GLES30.glEnable(GLES30.GL_CULL_FACE);

        GLES30.glDisableVertexAttribArray(mGrassLocalLoc);
        GLES30.glDisableVertexAttribArray(mGrassRootLoc);
        GLES30.glDisableVertexAttribArray(mGrassYawLoc);
        GLES30.glDisableVertexAttribArray(mGrassHeightLoc);
        GLES30.glDisableVertexAttribArray(mGrassWidthLoc);
        GLES30.glDisableVertexAttribArray(mGrassBendLoc);
        GLES30.glDisableVertexAttribArray(mGrassPhaseLoc);
        GLES30.glDisableVertexAttribArray(mGrassBaseColorLoc);
        GLES30.glDisableVertexAttribArray(mGrassTipColorLoc);
        GLES30.glVertexAttribDivisor(mGrassRootLoc, 0);
        GLES30.glVertexAttribDivisor(mGrassYawLoc, 0);
        GLES30.glVertexAttribDivisor(mGrassHeightLoc, 0);
        GLES30.glVertexAttribDivisor(mGrassWidthLoc, 0);
        GLES30.glVertexAttribDivisor(mGrassBendLoc, 0);
        GLES30.glVertexAttribDivisor(mGrassPhaseLoc, 0);
        GLES30.glVertexAttribDivisor(mGrassBaseColorLoc, 0);
        GLES30.glVertexAttribDivisor(mGrassTipColorLoc, 0);
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0);
    }

    private void grassInstanceAttrib(int location, int size, int offset, int stride) {
        GLES30.glEnableVertexAttribArray(location);
        GLES30.glVertexAttribPointer(
                location, size, GLES30.GL_FLOAT, false, stride, offset);
        GLES30.glVertexAttribDivisor(location, 1);
    }

    private void drawLensFlare() {
        float lightNdcX;
        float lightNdcY;
        float clipX = mViewProjection[0] * mLightWorld[0]
                + mViewProjection[4] * mLightWorld[1]
                + mViewProjection[8] * mLightWorld[2]
                + mViewProjection[12];
        float clipY = mViewProjection[1] * mLightWorld[0]
                + mViewProjection[5] * mLightWorld[1]
                + mViewProjection[9] * mLightWorld[2]
                + mViewProjection[13];
        float clipW = mViewProjection[3] * mLightWorld[0]
                + mViewProjection[7] * mLightWorld[1]
                + mViewProjection[11] * mLightWorld[2]
                + mViewProjection[15];
        if (clipW <= 0.0f) return;
        lightNdcX = clipX / clipW;
        lightNdcY = clipY / clipW;
        if (lightNdcX < -1.6f || lightNdcX > 1.6f || lightNdcY < -1.6f || lightNdcY > 1.6f) {
            return;
        }

        GLES30.glDisable(GLES30.GL_DEPTH_TEST);
        GLES30.glEnable(GLES30.GL_BLEND);
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE);

        GLES30.glUseProgram(mFlareProgram);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glUniform1i(mFlareTex, 0);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, mFlareQuad);
        GLES30.glEnableVertexAttribArray(mFlarePosLoc);
        GLES30.glVertexAttribPointer(mFlarePosLoc, 2, GLES30.GL_FLOAT, false, 16, 0);
        GLES30.glEnableVertexAttribArray(mFlareUvLoc);
        GLES30.glVertexAttribPointer(mFlareUvLoc, 2, GLES30.GL_FLOAT, false, 16, 8);

        float aspect = mHeight == 0 ? 1.0f : (float) mWidth / (float) mHeight;
        float[] t = {0.0f, 0.22f, 0.45f, 0.68f, 0.9f, 1.15f, 1.4f};
        float[] scale = {1.0f, 2.0f, 3.0f, 8.0f, 2.0f, 4.0f, 5.5f};
        int[] texIndex = {0, 1, 0, 2, 0, 3, 0};
        for (int i = 0; i < t.length; i++) {
            float cx = lightNdcX * (1.0f - t[i]);
            float cy = lightNdcY * (1.0f - t[i]);
            float sizeX = 0.035f * scale[i];
            float sizeY = sizeX * aspect;
            float alpha = i == 0 ? 0.85f : (0.32f / (1.0f + i * 0.35f));
            GLES30.glUniform2f(mFlareCenter, cx, cy);
            GLES30.glUniform2f(mFlareSize, sizeX, sizeY);
            GLES30.glUniform4f(mFlareColor, 1.0f, 0.96f, 0.82f, alpha);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, mTexLens[texIndex[i]]);
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4);
        }

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0);
        GLES30.glDisableVertexAttribArray(mFlarePosLoc);
        GLES30.glDisableVertexAttribArray(mFlareUvLoc);
        GLES30.glDisable(GLES30.GL_BLEND);
        GLES30.glEnable(GLES30.GL_DEPTH_TEST);
    }

    @Override
    public void resize(int width, int height) {
        super.resize(width, height);
        mScene.setViewport(width, height);
    }

    @Override
    public void onTouchEvent(android.view.MotionEvent event) {
        mScene.onTouchEvent(event);
    }

    @Override
    public void release() {
        if (!mInitialized) return;
        mInitialized = false;
        if (mBg != null) mBg.release();
        if (mGrass != null) mGrass.release();
        if (mFloor != null) mFloor.release();
        if (mLight != null) mLight.release();
        if (mCluster != null) mCluster.release();
        if (mWater != null) mWater.release();
        if (mProceduralGrass != null) mProceduralGrass.release();
        if (mButterflies != null) {
            for (Md2Mesh mesh : mButterflies) {
                if (mesh != null) mesh.release();
            }
        }
        int[] textures = {
                mTexBg, mTexGrass, mTexFloor, mTexLight, mTexCluster, mTexWater,
        };
        GLES30.glDeleteTextures(textures.length, textures, 0);
        if (mTexButterflies != null) {
            GLES30.glDeleteTextures(mTexButterflies.length, mTexButterflies, 0);
        }
        if (mTexLens != null) {
            GLES30.glDeleteTextures(mTexLens.length, mTexLens, 0);
        }
        if (mFlareQuad != 0) {
            GLES30.glDeleteBuffers(1, new int[] {mFlareQuad}, 0);
        }
        if (mMeshProgram != 0) GLES30.glDeleteProgram(mMeshProgram);
        if (mFlareProgram != 0) GLES30.glDeleteProgram(mFlareProgram);
        if (mGrassProgram != 0) GLES30.glDeleteProgram(mGrassProgram);
    }

    private static final String MESH_VERTEX_SHADER =
            "#version 300 es\n"
                    + "in vec3 aPosition;\n"
                    + "in vec3 aNormal;\n"
                    + "in vec2 aUv;\n"
                    + "uniform mat4 uMvp;\n"
                    + "uniform mat4 uModel;\n"
                    + "uniform float uFlipV;\n"
                    + "out vec3 vNormal;\n"
                    + "out vec3 vWorldPos;\n"
                    + "out vec2 vUv;\n"
                    + "void main() {\n"
                    + "  vec4 world = uModel * vec4(aPosition, 1.0);\n"
                    + "  vWorldPos = world.xyz;\n"
                    + "  vNormal = mat3(uModel) * aNormal;\n"
                    + "  vUv = vec2(aUv.x, uFlipV > 0.5 ? 1.0 - aUv.y : aUv.y);\n"
                    + "  gl_Position = uMvp * vec4(aPosition, 1.0);\n"
                    + "}\n";

    private static final String MESH_FRAGMENT_SHADER =
            "#version 300 es\n"
                    + "precision mediump float;\n"
                    + "in vec3 vNormal;\n"
                    + "in vec3 vWorldPos;\n"
                    + "in vec2 vUv;\n"
                    + "uniform sampler2D uTex;\n"
                    + "uniform vec3 uLightPos;\n"
                    + "uniform vec3 uCameraPos;\n"
                    + "uniform float uAmbient;\n"
                    + "uniform float uDiffuse;\n"
                    + "uniform float uSpecular;\n"
                    + "uniform float uUnlit;\n"
                    + "uniform float uTwoSided;\n"
                    + "uniform float uOpacity;\n"
                    + "uniform float uAlphaTest;\n"
                    + "out vec4 fragColor;\n"
                    + "void main() {\n"
                    + "  vec4 texel = texture(uTex, vUv);\n"
                    + "  if (uAlphaTest > 0.0 && texel.a < uAlphaTest) discard;\n"
                    + "  vec3 color;\n"
                    + "  if (uUnlit > 0.5) {\n"
                    + "    color = texel.rgb;\n"
                    + "  } else {\n"
                    + "    vec3 n = normalize(vNormal);\n"
                    + "    vec3 l = normalize(uLightPos - vWorldPos);\n"
                    + "    float ndl = dot(n, l);\n"
                    + "    if (uTwoSided > 0.5) ndl = abs(ndl);\n"
                    + "    ndl = max(ndl, 0.0);\n"
                    + "    vec3 v = normalize(uCameraPos - vWorldPos);\n"
                    + "    vec3 h = normalize(l + v);\n"
                    + "    float spec = pow(max(dot(n, h), 0.0), 28.0) * uSpecular;\n"
                    + "    color = texel.rgb * (uAmbient + uDiffuse * ndl) + vec3(spec);\n"
                    + "  }\n"
                    + "  fragColor = vec4(color, texel.a * uOpacity);\n"
                    + "}\n";

    private static final String FLARE_VERTEX_SHADER =
            "#version 300 es\n"
                    + "in vec2 aPosition;\n"
                    + "in vec2 aUv;\n"
                    + "uniform vec2 uCenter;\n"
                    + "uniform vec2 uSize;\n"
                    + "out vec2 vUv;\n"
                    + "void main() {\n"
                    + "  vUv = aUv;\n"
                    + "  vec2 p = uCenter + aPosition * uSize;\n"
                    + "  gl_Position = vec4(p, 0.0, 1.0);\n"
                    + "}\n";

    private static final String FLARE_FRAGMENT_SHADER =
            "#version 300 es\n"
                    + "precision mediump float;\n"
                    + "in vec2 vUv;\n"
                    + "uniform sampler2D uTex;\n"
                    + "uniform vec4 uColor;\n"
                    + "out vec4 fragColor;\n"
                    + "void main() {\n"
                    + "  vec4 t = texture(uTex, vUv);\n"
                    + "  fragColor = vec4(t.rgb * uColor.rgb, t.a * uColor.a);\n"
                    + "}\n";

    private static final String GRASS_VERTEX_SHADER =
            "#version 300 es\n"
                    + "in vec2 aLocal;\n"
                    + "in vec3 aRoot;\n"
                    + "in float aYaw;\n"
                    + "in float aHeight;\n"
                    + "in float aWidth;\n"
                    + "in float aBend;\n"
                    + "in float aPhase;\n"
                    + "in vec3 aBaseColor;\n"
                    + "in vec3 aTipColor;\n"
                    + "uniform mat4 uVp;\n"
                    + "uniform float uTime;\n"
                    + "uniform float uPlane;\n"
                    + "out vec3 vColor;\n"
                    + "void main() {\n"
                    + "  float t = aLocal.y;\n"
                    + "  float side = aLocal.x;\n"
                    + "  float c = cos(aYaw);\n"
                    + "  float s = sin(aYaw);\n"
                    + "  vec3 bendDir = vec3(c, 0.0, s);\n"
                    + "  vec3 widthDir = uPlane > 0.5 ? bendDir : vec3(-s, 0.0, c);\n"
                    + "  vec3 ctrl = aRoot + vec3(0.0, aHeight * 0.55, 0.0)\n"
                    + "      + bendDir * aBend * 0.65;\n"
                    + "  vec3 tip = aRoot + vec3(0.0, aHeight, 0.0) + bendDir * aBend;\n"
                    + "  float omt = 1.0 - t;\n"
                    + "  vec3 center = omt * omt * aRoot + 2.0 * omt * t * ctrl + t * t * tip;\n"
                    + "  float halfWidth = aWidth * (1.0 - 0.85 * t) * 0.5;\n"
                    + "  vec3 p = center + widthDir * (side * halfWidth);\n"
                    + "  vec2 root = aRoot.xz;\n"
                    + "  float spatial = dot(root, vec2(0.62, 0.48));\n"
                    + "  float rnd = fract(sin(aPhase * 12.9898) * 43758.5453);\n"
                    + "  float gustA = smoothstep(0.25, 0.9,\n"
                    + "      0.5 + 0.5 * sin(uTime * 0.13 + spatial * 0.37 + rnd * 2.0));\n"
                    + "  float gustB = smoothstep(0.40, 1.0,\n"
                    + "      0.5 + 0.5 * sin(uTime * 0.07 - spatial * 0.22 + 1.7));\n"
                    + "  float gust = 0.55 + 0.55 * gustA + 0.25 * gustB;\n"
                    + "  float tip2 = t * t;\n"
                    + "  float wave1 = sin(uTime * 1.35 + spatial * 0.85 + aPhase * 0.9);\n"
                    + "  float wave2 = sin(uTime * 0.61 - spatial * 0.42 + aPhase * 1.7);\n"
                    + "  float wave3 = sin(uTime * 2.17 + spatial * 1.70 + rnd * 4.0);\n"
                    + "  float sway = (wave1 * 0.045 + wave2 * 0.030 + wave3 * 0.012)\n"
                    + "      * tip2 * gust * (0.70 + 0.30 * rnd);\n"
                    + "  float lean = (0.5 + 0.5 * sin(uTime * 0.09 + spatial * 0.18))\n"
                    + "      * 0.030 * tip2;\n"
                    + "  vec2 wobble = vec2(sin(uTime * 0.19 + spatial * 0.23),\n"
                    + "                     cos(uTime * 0.23 - spatial * 0.17));\n"
                    + "  vec2 windDir = normalize(vec2(0.90, 0.45) + 0.35 * wobble);\n"
                    + "  p.xz += windDir * (sway + lean);\n"
                    + "  vec3 color = mix(aBaseColor, aTipColor, t);\n"
                    + "  vec3 n = normalize(vec3(sin(aPhase) * 0.35, 1.0, cos(aPhase) * 0.35));\n"
                    + "  vec3 l = normalize(vec3(0.35, 0.9, 0.25));\n"
                    + "  float ndl = 0.5 + 0.5 * dot(n, l);\n"
                    + "  float ao = mix(0.62, 1.0, smoothstep(0.0, 0.25, t));\n"
                    + "  vColor = color * (0.72 + 0.32 * ndl) * ao;\n"
                    + "  vColor += vec3(0.020, 0.035, 0.008) * smoothstep(0.72, 1.0, t);\n"
                    + "  gl_Position = uVp * vec4(p, 1.0);\n"
                    + "}\n";

    private static final String GRASS_FRAGMENT_SHADER =
            "#version 300 es\n"
                    + "precision mediump float;\n"
                    + "in vec3 vColor;\n"
                    + "out vec4 fragColor;\n"
                    + "void main() {\n"
                    + "  fragColor = vec4(vColor, 1.0);\n"
                    + "}\n";
}
