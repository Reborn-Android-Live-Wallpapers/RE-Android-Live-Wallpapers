package com.reandroid.wallpaper.luminescence;

import android.content.Context;
import android.opengl.GLES30;
import android.util.Log;
import android.view.MotionEvent;

import com.reandroid.gles.GLESScene;
import com.reandroid.utils.AssetLoader;
import com.reandroid.utils.GLTextureUtils;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;

/**
 * Luminescence 的 OpenGL ES 3 渲染器。
 *
 * <p>背景为纯色底加 16 个径向光斑；矩阵网格用自定义高度场/反射着色器直接输出 NDC，
 * 不套通用的 MVP 投影。所有 GLSL 都在 assets/luminescence/shaders/GLES/ 下。
 */
public class LuminescenceGL extends GLESScene {

    private static final String TAG = "LuminescenceGL";
    private static final float MAX_FRAME_DELTA_SEC = 0.05f;

    private static final String SPRITE_VS = "luminescence/shaders/GLES/luminescence_sprite_vs.glsl";
    private static final String SPRITE_FS = "luminescence/shaders/GLES/luminescence_sprite_fs.glsl";
    private static final String MESH_VS = "luminescence/shaders/GLES/luminescence_mesh_vs.glsl";
    private static final String MESH_FS = "luminescence/shaders/GLES/luminescence_mesh_fs.glsl";

    private static final String[] TEXTURE_PATHS = {
        "luminescence/drawable/backlight_14.png",
        "luminescence/drawable/backlight_13.png",
        "luminescence/drawable/backlight_1.png",
        "luminescence/drawable/rect.png",
        "luminescence/drawable/heightnormalmap_6.png",
        "luminescence/drawable/heightnormalmap_l6.png",
        "luminescence/drawable/reflectmap.png",
    };
    private static final int TEX_BACKLIGHT_14 = LuminescenceScene.TEXTURE_BACKLIGHT_14;
    private static final int TEX_BACKLIGHT_13 = LuminescenceScene.TEXTURE_BACKLIGHT_13;
    private static final int TEX_TOUCH = 2;
    private static final int TEX_RECT = 3;
    private static final int TEX_HEIGHT_PORTRAIT = 4;
    private static final int TEX_HEIGHT_LANDSCAPE = 5;
    private static final int TEX_REFLECT = 6;

    private static final String[] MESH_PATHS = {
        "luminescence/data/grids_portrait.tml",
        "luminescence/data/grids_portrait2.tml",
        "luminescence/data/grids_landscape.tml",
        "luminescence/data/grids_landscape2.tml",
    };
    private static final int MESH_PORTRAIT_TOP = 0;
    private static final int MESH_PORTRAIT_BOTTOM = 1;
    private static final int MESH_LANDSCAPE_TOP = 2;
    private static final int MESH_LANDSCAPE_BOTTOM = 3;

    private static final int VERTEX_STRIDE_FLOATS = 8;
    private static final int VERTEX_STRIDE_BYTES = VERTEX_STRIDE_FLOATS * 4;

    private final Context mContext;
    private final LuminescenceScene mScene;
    private final float[] mColorScratch = new float[4];

    private boolean mGlInitialized;
    private int mSpriteProgram;
    private int mMeshProgram;

    private int mSpriteCornerLoc;
    private int mSpriteViewportLoc;
    private int mSpriteRectLoc;
    private int mSpriteTextureLoc;
    private int mSpriteColorLoc;

    private int mMeshPositionLoc;
    private int mMeshNormalLoc;
    private int mMeshImageCoordLoc;
    private int mMeshHeightmapLoc;
    private int mMeshReflectionLoc;
    private int mMeshImageLoc;
    private int mMeshOffsetXLoc;
    private int mMeshOffsetYLoc;
    private int mMeshOffsetZLoc;
    private int mMeshEffectOnLoc;
    private int mMeshHUnitsLoc;
    private int mMeshVUnitsLoc;
    private int mMeshScrollShiftLoc;

    private final int[] mTextures = new int[TEXTURE_PATHS.length];
    private int mQuadVbo;

    private final LuminescenceMesh[] mMeshes = new LuminescenceMesh[MESH_PATHS.length];
    private final int[] mMeshVbos = new int[MESH_PATHS.length];
    private final int[] mMeshIbos = new int[MESH_PATHS.length];
    private final int[] mMeshIndexCounts = new int[MESH_PATHS.length];
    private final int[] mMeshCopies = new int[MESH_PATHS.length];

    private long mLastFrameTimeMs = -1L;

    public LuminescenceGL(int width, int height, Context context) {
        super(width, height);
        mContext = context.getApplicationContext();
        mScene = new LuminescenceScene(width, height);
    }

    @Override
    protected void onCreate() {}

    @Override
    public void start() {
        mScene.resetTouch();
        mLastFrameTimeMs = -1L;
    }

    @Override
    public void stop() {
        mScene.resetTouch();
        mLastFrameTimeMs = -1L;
    }

    @Override
    public void resize(int width, int height) {
        super.resize(width, height);
        mScene.resize(width, height);
        if (mGlInitialized) {
            ensureMeshBuffers();
        }
    }

    @Override
    public void setOffset(float xOffset, float yOffset, int xPixels, int yPixels) {
        mScene.setOffset(xOffset);
    }

    @Override
    public void onTouchEvent(MotionEvent event) {
        if (event == null) {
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

    private void ensureGl() {
        if (mGlInitialized) {
            return;
        }
        String spriteVs = AssetLoader.readText(mContext, SPRITE_VS);
        String spriteFs = AssetLoader.readText(mContext, SPRITE_FS);
        String meshVs = AssetLoader.readText(mContext, MESH_VS);
        String meshFs = AssetLoader.readText(mContext, MESH_FS);
        mSpriteProgram = createProgram(spriteVs, spriteFs);
        mMeshProgram = createProgram(meshVs, meshFs);
        if (mSpriteProgram == 0 || mMeshProgram == 0) {
            Log.e(TAG, "Shader initialization failed");
            if (mSpriteProgram != 0) {
                GLES30.glDeleteProgram(mSpriteProgram);
                mSpriteProgram = 0;
            }
            if (mMeshProgram != 0) {
                GLES30.glDeleteProgram(mMeshProgram);
                mMeshProgram = 0;
            }
            mGlInitialized = false;
            return;
        }

        mSpriteCornerLoc = GLES30.glGetAttribLocation(mSpriteProgram, "aCorner");
        mSpriteViewportLoc = GLES30.glGetUniformLocation(mSpriteProgram, "uViewport");
        mSpriteRectLoc = GLES30.glGetUniformLocation(mSpriteProgram, "uRect");
        mSpriteTextureLoc = GLES30.glGetUniformLocation(mSpriteProgram, "uTexture");
        mSpriteColorLoc = GLES30.glGetUniformLocation(mSpriteProgram, "uColor");

        mMeshPositionLoc = GLES30.glGetAttribLocation(mMeshProgram, "aPosition");
        mMeshNormalLoc = GLES30.glGetAttribLocation(mMeshProgram, "aNormal");
        mMeshImageCoordLoc = GLES30.glGetAttribLocation(mMeshProgram, "aImageCoord");
        mMeshHeightmapLoc = GLES30.glGetUniformLocation(mMeshProgram, "heightmap");
        mMeshReflectionLoc = GLES30.glGetUniformLocation(mMeshProgram, "reflectionMap");
        mMeshImageLoc = GLES30.glGetUniformLocation(mMeshProgram, "k_Image");
        mMeshOffsetXLoc = GLES30.glGetUniformLocation(mMeshProgram, "offsetX");
        mMeshOffsetYLoc = GLES30.glGetUniformLocation(mMeshProgram, "offsetY");
        mMeshOffsetZLoc = GLES30.glGetUniformLocation(mMeshProgram, "offsetZ");
        mMeshEffectOnLoc = GLES30.glGetUniformLocation(mMeshProgram, "effectOn");
        mMeshHUnitsLoc = GLES30.glGetUniformLocation(mMeshProgram, "uHUnits");
        mMeshVUnitsLoc = GLES30.glGetUniformLocation(mMeshProgram, "uVUnits");
        mMeshScrollShiftLoc = GLES30.glGetUniformLocation(mMeshProgram, "uScrollShift");

        createQuadBuffer();
        loadTextures();
        loadMeshes();
        ensureMeshBuffers();
        mGlInitialized = true;
    }

    private void createQuadBuffer() {
        float[] corners = {0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f};
        FloatBuffer buffer = createFloatBuffer(corners);
        int[] ids = new int[1];
        GLES30.glGenBuffers(1, ids, 0);
        mQuadVbo = ids[0];
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, mQuadVbo);
        GLES30.glBufferData(
                GLES30.GL_ARRAY_BUFFER, corners.length * 4, buffer, GLES30.GL_STATIC_DRAW);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0);
    }

    private void loadTextures() {
        mTextures[TEX_BACKLIGHT_14] = GLTextureUtils.loadTextureFromAsset(
                mContext, TEXTURE_PATHS[TEX_BACKLIGHT_14], true, false);
        mTextures[TEX_BACKLIGHT_13] = GLTextureUtils.loadTextureFromAsset(
                mContext, TEXTURE_PATHS[TEX_BACKLIGHT_13], true, false);
        mTextures[TEX_TOUCH] = GLTextureUtils.loadTextureFromAsset(
                mContext, TEXTURE_PATHS[TEX_TOUCH], true, false);
        mTextures[TEX_RECT] =
                GLTextureUtils.loadTextureFromAsset(mContext, TEXTURE_PATHS[TEX_RECT], true, false);
        mTextures[TEX_HEIGHT_PORTRAIT] = GLTextureUtils.loadTextureFromAsset(
                mContext, TEXTURE_PATHS[TEX_HEIGHT_PORTRAIT], true, GLES30.GL_REPEAT);
        mTextures[TEX_HEIGHT_LANDSCAPE] = GLTextureUtils.loadTextureFromAsset(
                mContext, TEXTURE_PATHS[TEX_HEIGHT_LANDSCAPE], true, GLES30.GL_REPEAT);
        mTextures[TEX_REFLECT] = GLTextureUtils.loadTextureFromAsset(
                mContext, TEXTURE_PATHS[TEX_REFLECT], true, GLES30.GL_REPEAT);
    }

    private void loadMeshes() {
        for (int i = 0; i < MESH_PATHS.length; i++) {
            try {
                mMeshes[i] = LuminescenceMesh.parse(AssetLoader.readText(mContext, MESH_PATHS[i]));
            } catch (RuntimeException e) {
                Log.e(TAG, "Failed to parse mesh " + MESH_PATHS[i], e);
                mMeshes[i] = null;
            }
        }
    }

    private void ensureMeshBuffers() {
        if (mHeight <= 0) {
            return;
        }
        float aspect = mWidth / (float) mHeight;
        int neededPortrait = requiredCopies(
                mMeshes[MESH_PORTRAIT_TOP], LuminescenceScene.V_UNITS_PORTRAIT * aspect);
        int neededLandscape = requiredCopies(
                mMeshes[MESH_LANDSCAPE_TOP], LuminescenceScene.V_UNITS_LANDSCAPE * aspect);
        for (int i = 0; i < mMeshes.length; i++) {
            if (mMeshes[i] == null) {
                continue;
            }
            int needed = i <= MESH_PORTRAIT_BOTTOM ? neededPortrait : neededLandscape;
            if (mMeshVbos[i] != 0 && mMeshCopies[i] >= needed) {
                continue;
            }
            uploadMesh(i, needed);
        }
    }

    private static int requiredCopies(LuminescenceMesh mesh, float hUnits) {
        if (mesh == null || mesh.positionSpanX <= 0f) {
            return 1;
        }
        int copies = (int) Math.ceil((2.0 * hUnits) / mesh.positionSpanX);
        return LuminescenceMesh.clampCopies(copies);
    }

    private void uploadMesh(int index, int copies) {
        int actualCopies = LuminescenceMesh.clampCopies(copies);
        LuminescenceMesh.ExtendedMesh extended =
                LuminescenceMesh.extend(mMeshes[index], actualCopies);
        int[] old = mMeshVbos[index] != 0 ? new int[] {mMeshVbos[index], mMeshIbos[index]} : null;
        if (old != null) {
            GLES30.glDeleteBuffers(2, old, 0);
        }

        FloatBuffer vertexBuffer = ByteBuffer.allocateDirect(extended.interleaved.length * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
        vertexBuffer.put(extended.interleaved);
        vertexBuffer.position(0);
        ShortBuffer indexBuffer = ByteBuffer.allocateDirect(extended.indices.length * 2)
                .order(ByteOrder.nativeOrder())
                .asShortBuffer();
        indexBuffer.put(extended.indices);
        indexBuffer.position(0);

        int[] ids = new int[2];
        GLES30.glGenBuffers(2, ids, 0);
        mMeshVbos[index] = ids[0];
        mMeshIbos[index] = ids[1];
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, mMeshVbos[index]);
        GLES30.glBufferData(
                GLES30.GL_ARRAY_BUFFER,
                extended.interleaved.length * 4,
                vertexBuffer,
                GLES30.GL_STATIC_DRAW);
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, mMeshIbos[index]);
        GLES30.glBufferData(
                GLES30.GL_ELEMENT_ARRAY_BUFFER,
                extended.indices.length * 2,
                indexBuffer,
                GLES30.GL_STATIC_DRAW);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0);
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0);
        mMeshIndexCounts[index] = extended.indices.length;
        mMeshCopies[index] = actualCopies;
    }

    @Override
    public void drawFrame(long timeMs) {
        ensureGl();
        if (!mGlInitialized) {
            return;
        }

        long deltaMs = mLastFrameTimeMs >= 0L ? Math.max(0L, timeMs - mLastFrameTimeMs) : 0L;
        mLastFrameTimeMs = timeMs;
        float dt = Math.min(MAX_FRAME_DELTA_SEC, deltaMs / 1000f);
        mScene.update(dt);

        GLES30.glViewport(0, 0, mWidth, mHeight);
        GLES30.glDepthMask(true);
        GLES30.glClearColor(
                LuminescenceScene.BACKGROUND_R,
                LuminescenceScene.BACKGROUND_G,
                LuminescenceScene.BACKGROUND_B,
                1f);
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT | GLES30.GL_DEPTH_BUFFER_BIT);

        drawSprites();
        drawMeshes();
    }

    private void drawSprites() {
        GLES30.glDisable(GLES30.GL_DEPTH_TEST);
        GLES30.glEnable(GLES30.GL_BLEND);
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA);
        GLES30.glUseProgram(mSpriteProgram);
        GLES30.glUniform2f(mSpriteViewportLoc, mWidth, mHeight);
        GLES30.glUniform1i(mSpriteTextureLoc, 0);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, mQuadVbo);
        GLES30.glEnableVertexAttribArray(mSpriteCornerLoc);
        GLES30.glVertexAttribPointer(mSpriteCornerLoc, 2, GLES30.GL_FLOAT, false, 0, 0);

        float scrollX = mScene.scrollOffset();
        int spotCount = mScene.spotCount();
        for (int i = 0; i < spotCount; i++) {
            if (!mScene.isSpotVisible(i)) {
                continue;
            }
            mScene.fillSpotColor(i, mColorScratch);
            drawSpriteQuad(
                    mTextures[mScene.spotTexture(i)],
                    scrollX + mScene.spotX(i),
                    mScene.spotY(i),
                    mScene.spotWidth(i),
                    mScene.spotHeight(i),
                    mColorScratch[0],
                    mColorScratch[1],
                    mColorScratch[2],
                    mColorScratch[3]);
        }

        if (mScene.touchOpacity() > 0f) {
            mScene.fillTouchTint(mColorScratch);
            drawSpriteQuad(
                    mTextures[TEX_TOUCH],
                    mScene.touchSpotX(),
                    mScene.touchSpotY(),
                    mScene.touchSpotSize(),
                    mScene.touchSpotSize(),
                    mColorScratch[0],
                    mColorScratch[1],
                    mColorScratch[2],
                    mColorScratch[3]);
        }

        GLES30.glDisableVertexAttribArray(mSpriteCornerLoc);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0);
    }

    private void drawSpriteQuad(
            int texture,
            float x,
            float y,
            float width,
            float height,
            float r,
            float g,
            float b,
            float a) {
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture);
        GLES30.glUniform4f(mSpriteRectLoc, x, y, width, height);
        GLES30.glUniform4f(mSpriteColorLoc, r, g, b, a);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4);
    }

    private void drawMeshes() {
        GLES30.glEnable(GLES30.GL_DEPTH_TEST);
        GLES30.glDepthFunc(GLES30.GL_LEQUAL);
        GLES30.glEnable(GLES30.GL_BLEND);
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA);
        GLES30.glUseProgram(mMeshProgram);

        int heightTexture = mScene.isLandscape()
                ? mTextures[TEX_HEIGHT_LANDSCAPE]
                : mTextures[TEX_HEIGHT_PORTRAIT];
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, heightTexture);
        GLES30.glUniform1i(mMeshHeightmapLoc, 0);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, mTextures[TEX_REFLECT]);
        GLES30.glUniform1i(mMeshReflectionLoc, 1);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, mTextures[TEX_RECT]);
        GLES30.glUniform1i(mMeshImageLoc, 2);

        GLES30.glUniform1f(mMeshOffsetXLoc, mScene.shaderOffsetX());
        GLES30.glUniform1f(mMeshOffsetYLoc, mScene.shaderOffsetY());
        GLES30.glUniform1f(mMeshOffsetZLoc, mScene.shaderOffsetZ());
        GLES30.glUniform1f(mMeshEffectOnLoc, mScene.shaderEffectOn());
        GLES30.glUniform1f(mMeshHUnitsLoc, mScene.hUnits());
        GLES30.glUniform1f(mMeshVUnitsLoc, mScene.vUnits());
        GLES30.glUniform1f(mMeshScrollShiftLoc, mScene.meshScrollShift());

        int top = mScene.isLandscape() ? MESH_LANDSCAPE_TOP : MESH_PORTRAIT_TOP;
        int bottom = mScene.isLandscape() ? MESH_LANDSCAPE_BOTTOM : MESH_PORTRAIT_BOTTOM;
        drawMesh(bottom);
        drawMesh(top);

        GLES30.glDisable(GLES30.GL_DEPTH_TEST);
    }

    private void drawMesh(int meshIndex) {
        if (mMeshVbos[meshIndex] == 0 || mMeshIndexCounts[meshIndex] == 0) {
            return;
        }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, mMeshVbos[meshIndex]);
        GLES30.glEnableVertexAttribArray(mMeshPositionLoc);
        GLES30.glVertexAttribPointer(
                mMeshPositionLoc, 3, GLES30.GL_FLOAT, false, VERTEX_STRIDE_BYTES, 0);
        GLES30.glEnableVertexAttribArray(mMeshNormalLoc);
        GLES30.glVertexAttribPointer(
                mMeshNormalLoc, 3, GLES30.GL_FLOAT, false, VERTEX_STRIDE_BYTES, 12);
        GLES30.glEnableVertexAttribArray(mMeshImageCoordLoc);
        GLES30.glVertexAttribPointer(
                mMeshImageCoordLoc, 2, GLES30.GL_FLOAT, false, VERTEX_STRIDE_BYTES, 24);
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, mMeshIbos[meshIndex]);
        GLES30.glDrawElements(
                GLES30.GL_TRIANGLES, mMeshIndexCounts[meshIndex], GLES30.GL_UNSIGNED_SHORT, 0);
        GLES30.glDisableVertexAttribArray(mMeshPositionLoc);
        GLES30.glDisableVertexAttribArray(mMeshNormalLoc);
        GLES30.glDisableVertexAttribArray(mMeshImageCoordLoc);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0);
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0);
    }

    @Override
    public void release() {
        if (mSpriteProgram != 0) {
            GLES30.glDeleteProgram(mSpriteProgram);
            mSpriteProgram = 0;
        }
        if (mMeshProgram != 0) {
            GLES30.glDeleteProgram(mMeshProgram);
            mMeshProgram = 0;
        }
        for (int i = 0; i < mTextures.length; i++) {
            if (mTextures[i] != 0) {
                GLES30.glDeleteTextures(1, new int[] {mTextures[i]}, 0);
                mTextures[i] = 0;
            }
        }
        if (mQuadVbo != 0) {
            GLES30.glDeleteBuffers(1, new int[] {mQuadVbo}, 0);
            mQuadVbo = 0;
        }
        for (int i = 0; i < mMeshes.length; i++) {
            if (mMeshVbos[i] != 0) {
                GLES30.glDeleteBuffers(2, new int[] {mMeshVbos[i], mMeshIbos[i]}, 0);
                mMeshVbos[i] = 0;
                mMeshIbos[i] = 0;
            }
            mMeshIndexCounts[i] = 0;
            mMeshCopies[i] = 0;
            mMeshes[i] = null;
        }
        mGlInitialized = false;
        mLastFrameTimeMs = -1L;
    }
}
