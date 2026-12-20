package com.reandroid.wallpaper.spark;

import android.content.Context;
import android.opengl.GLES30;

import com.reandroid.gles.GLESScene;
import com.reandroid.utils.AssetLoader;
import com.reandroid.utils.GLTextureUtils;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Sparks 的 GLES 渲染：洋红渐变背景 + 透视视口里的 11 条 ripple 流光 + 4×4 爆炸星芒。
 *
 * <p>所有时间线、布局与矩阵都在 {@link SparkScene} 里算好，这里只负责把矩阵/UV/参数喂给 GL。
 * 渲染顺序照参考实现 TML：背景 → viewport3D 内的流光 → 爆炸。原版触摸粒子在 TML 中被注释、
 * Java 事件也没有绑定，因此没有触摸效果。
 */
public class SparkGL extends GLESScene {

    /** x, y, u, v。 */
    private static final int FLOATS_PER_VERTEX = 4;

    private static final int STRIDE_BYTES = FLOATS_PER_VERTEX * 4;

    private static final int VERTICES_PER_QUAD = 6;

    private static final int PLANE_ROWS = SparkScene.SUBDIVIDE_Y + 1;

    private static final int PLANE_VERTEX_COUNT = 2 * PLANE_ROWS;

    private static final int TEX_BG = 0;

    private static final int TEX_EXPLOSION = 1;

    private static final int TEX_LINE = 2;

    private static final String[] TEXTURE_PATHS = {
        "spark/drawable/bg2.png",
        "spark/drawable/explosion_big.png",
        "spark/drawable/line_sheet.png",
    };

    private static final String SHADER_SPRITE_VS = "spark/shaders/GLES/spark_sprite_vs.glsl";

    private static final String SHADER_SPRITE_FS = "spark/shaders/GLES/spark_sprite_fs.glsl";

    private static final String SHADER_RIPPLE_VS = "spark/shaders/GLES/spark_ripple_vs.glsl";

    private static final String SHADER_RIPPLE_FS = "spark/shaders/GLES/spark_ripple_fs.glsl";

    private final Context mContext;

    private final SparkScene mScene = new SparkScene();

    private final float[] mBackgroundMvp = new float[16];

    private final float[] mExplosionMvp = new float[16];

    private final float[] mUvRect = new float[4];

    private final FloatBuffer mPlaneBuffer;

    private final FloatBuffer mExplosionBuffer;

    private FloatBuffer mBackgroundBuffer;

    private final int[] mTextures = new int[TEXTURE_PATHS.length];

    private int mSceneWidth = -1;

    private int mSceneHeight = -1;

    private int mSpriteProgram;

    private int mRippleProgram;

    private int mSpritePosLoc;

    private int mSpriteUvLoc;

    private int mSpriteMvpLoc;

    private int mSpriteUvRectLoc;

    private int mSpriteColorLoc;

    private int mSpriteTexLoc;

    private int mRipplePosLoc;

    private int mRippleUvLoc;

    private int mRippleMvpLoc;

    private int mRippleClockLoc;

    private int mRippleColorLoc;

    private int mRippleUvRectLoc;

    private int mRippleTexLoc;

    public SparkGL(int width, int height, Context context) {
        super(width, height);
        mContext = context;
        mPlaneBuffer = buildPlaneMesh();
        mExplosionBuffer = buildExplosionMesh();
        mScene.resize(width, height);
        mSceneWidth = width;
        mSceneHeight = height;
        mBackgroundBuffer = buildBackgroundMesh(mScene);
    }

    @Override
    protected void onCreate() {}

    public SparkScene scene() {
        return mScene;
    }

    @Override
    public void setOffset(float xOffset, float yOffset, int xPixels, int yPixels) {
        mScene.setOffset(xOffset);
    }

    @Override
    public void release() {
        if (mSpriteProgram != 0) {
            GLES30.glDeleteProgram(mSpriteProgram);
            mSpriteProgram = 0;
        }
        if (mRippleProgram != 0) {
            GLES30.glDeleteProgram(mRippleProgram);
            mRippleProgram = 0;
        }
        for (int i = 0; i < mTextures.length; i++) {
            if (mTextures[i] != 0) {
                GLES30.glDeleteTextures(1, mTextures, i);
                mTextures[i] = 0;
            }
        }
    }

    @Override
    public void drawFrame(long timeMs) {
        initGLIfNeeded();
        ensureSceneSize();
        mScene.update(timeMs);

        GLES30.glClearColor(0.478f, 0.071f, 0.251f, 1f);
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT);
        if (mSpriteProgram == 0 || mRippleProgram == 0) {
            return;
        }

        GLES30.glDisable(GLES30.GL_DEPTH_TEST);
        GLES30.glDisable(GLES30.GL_CULL_FACE);

        drawBackground();
        drawPlanes();
        drawExplosion();
    }

    private void ensureSceneSize() {
        if (mWidth == mSceneWidth && mHeight == mSceneHeight) {
            return;
        }
        mSceneWidth = mWidth;
        mSceneHeight = mHeight;
        mScene.resize(mWidth, mHeight);
        mBackgroundBuffer = buildBackgroundMesh(mScene);
    }

    private static FloatBuffer buildPlaneMesh() {
        FloatBuffer buffer = ByteBuffer.allocateDirect(PLANE_VERTEX_COUNT * FLOATS_PER_VERTEX * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
        float halfWidth = SparkScene.PLANE_WIDTH * 0.5f;
        float halfHeight = SparkScene.PLANE_HEIGHT * 0.5f;
        float stepY = SparkScene.PLANE_HEIGHT / SparkScene.SUBDIVIDE_Y;
        for (int row = 0; row < PLANE_ROWS; row++) {
            float y = -halfHeight + row * stepY;
            float v = row / (float) SparkScene.SUBDIVIDE_Y;
            buffer.put(-halfWidth).put(y).put(0f).put(v);
            buffer.put(halfWidth).put(y).put(1f).put(v);
        }
        buffer.position(0);
        return buffer;
    }

    private static FloatBuffer buildExplosionMesh() {
        float size = SparkScene.EXPLOSION_SIZE;
        float[] data = {
            0f, 0f, 0f, 0f, size, 0f, 1f, 0f, size, size, 1f, 1f, 0f, 0f, 0f, 0f, size, size, 1f,
            1f, 0f, size, 0f, 1f,
        };
        FloatBuffer buffer = ByteBuffer.allocateDirect(data.length * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
        buffer.put(data);
        buffer.position(0);
        return buffer;
    }

    private static FloatBuffer buildBackgroundMesh(SparkScene scene) {
        float width = scene.backgroundWidth();
        float height = scene.backgroundHeight();
        float[] data = {
            0f, 0f, 0f, 0f, width, 0f, 1f, 0f, width, height, 1f, 1f, 0f, 0f, 0f, 0f, width, height,
            1f, 1f, 0f, height, 0f, 1f,
        };
        FloatBuffer buffer = ByteBuffer.allocateDirect(data.length * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
        buffer.put(data);
        buffer.position(0);
        return buffer;
    }

    private void drawBackground() {
        GLES30.glDisable(GLES30.GL_BLEND);
        GLES30.glUseProgram(mSpriteProgram);
        mScene.writeBackgroundMvp(mBackgroundMvp);
        GLES30.glUniformMatrix4fv(mSpriteMvpLoc, 1, false, mBackgroundMvp, 0);
        GLES30.glUniform4f(mSpriteUvRectLoc, 0f, 0f, 1f, 1f);
        GLES30.glUniform4f(mSpriteColorLoc, 1f, 1f, 1f, 1f);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, mTextures[TEX_BG]);
        GLES30.glUniform1i(mSpriteTexLoc, 0);

        GLES30.glEnableVertexAttribArray(mSpritePosLoc);
        GLES30.glEnableVertexAttribArray(mSpriteUvLoc);
        mBackgroundBuffer.position(0);
        GLES30.glVertexAttribPointer(
                mSpritePosLoc, 2, GLES30.GL_FLOAT, false, STRIDE_BYTES, mBackgroundBuffer);
        mBackgroundBuffer.position(2);
        GLES30.glVertexAttribPointer(
                mSpriteUvLoc, 2, GLES30.GL_FLOAT, false, STRIDE_BYTES, mBackgroundBuffer);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, VERTICES_PER_QUAD);
        GLES30.glDisableVertexAttribArray(mSpritePosLoc);
        GLES30.glDisableVertexAttribArray(mSpriteUvLoc);
    }

    private void drawPlanes() {
        GLES30.glEnable(GLES30.GL_BLEND);
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA);
        GLES30.glUseProgram(mRippleProgram);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, mTextures[TEX_LINE]);
        GLES30.glUniform1i(mRippleTexLoc, 0);
        GLES30.glUniform1f(mRippleClockLoc, mScene.clock());

        GLES30.glEnableVertexAttribArray(mRipplePosLoc);
        GLES30.glEnableVertexAttribArray(mRippleUvLoc);
        mPlaneBuffer.position(0);
        GLES30.glVertexAttribPointer(
                mRipplePosLoc, 2, GLES30.GL_FLOAT, false, STRIDE_BYTES, mPlaneBuffer);
        mPlaneBuffer.position(2);
        GLES30.glVertexAttribPointer(
                mRippleUvLoc, 2, GLES30.GL_FLOAT, false, STRIDE_BYTES, mPlaneBuffer);

        for (int i = 0; i < SparkScene.PLANE_COUNT; i++) {
            SparkScene.Plane plane = mScene.plane(i);
            GLES30.glUniformMatrix4fv(mRippleMvpLoc, 1, false, mScene.planeMvp(i), 0);
            GLES30.glUniform4f(mRippleColorLoc, plane.colorR, plane.colorG, plane.colorB, 1f);
            mScene.planeUvRect(i, mUvRect);
            GLES30.glUniform4f(mRippleUvRectLoc, mUvRect[0], mUvRect[1], mUvRect[2], mUvRect[3]);
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, PLANE_VERTEX_COUNT);
        }

        GLES30.glDisableVertexAttribArray(mRipplePosLoc);
        GLES30.glDisableVertexAttribArray(mRippleUvLoc);
    }

    private void drawExplosion() {
        float opacity = mScene.explosionOpacity();
        if (!mScene.explosionActive() || opacity <= 0f) {
            return;
        }
        GLES30.glEnable(GLES30.GL_BLEND);
        // rendering="a"：白色星芒按 alpha 叠加（SRC_ALPHA * 白色 + 背景）。
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE);
        GLES30.glUseProgram(mSpriteProgram);
        mScene.writeExplosionMvp(mExplosionMvp);
        GLES30.glUniformMatrix4fv(mSpriteMvpLoc, 1, false, mExplosionMvp, 0);
        SparkScene.explosionUvRect(mScene.explosionFrame(), mUvRect);
        GLES30.glUniform4f(mSpriteUvRectLoc, mUvRect[0], mUvRect[1], mUvRect[2], mUvRect[3]);
        GLES30.glUniform4f(mSpriteColorLoc, 1f, 1f, 1f, opacity);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, mTextures[TEX_EXPLOSION]);
        GLES30.glUniform1i(mSpriteTexLoc, 0);

        GLES30.glEnableVertexAttribArray(mSpritePosLoc);
        GLES30.glEnableVertexAttribArray(mSpriteUvLoc);
        mExplosionBuffer.position(0);
        GLES30.glVertexAttribPointer(
                mSpritePosLoc, 2, GLES30.GL_FLOAT, false, STRIDE_BYTES, mExplosionBuffer);
        mExplosionBuffer.position(2);
        GLES30.glVertexAttribPointer(
                mSpriteUvLoc, 2, GLES30.GL_FLOAT, false, STRIDE_BYTES, mExplosionBuffer);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, VERTICES_PER_QUAD);
        GLES30.glDisableVertexAttribArray(mSpritePosLoc);
        GLES30.glDisableVertexAttribArray(mSpriteUvLoc);
    }

    private void initGLIfNeeded() {
        if (mSpriteProgram != 0 || mContext == null) {
            return;
        }
        String spriteVs = AssetLoader.readText(mContext, SHADER_SPRITE_VS);
        String spriteFs = AssetLoader.readText(mContext, SHADER_SPRITE_FS);
        String rippleVs = AssetLoader.readText(mContext, SHADER_RIPPLE_VS);
        String rippleFs = AssetLoader.readText(mContext, SHADER_RIPPLE_FS);

        mRippleProgram = createProgram(rippleVs, rippleFs);
        mSpriteProgram = createProgram(spriteVs, spriteFs);
        if (mSpriteProgram == 0 || mRippleProgram == 0) {
            if (mSpriteProgram != 0) {
                GLES30.glDeleteProgram(mSpriteProgram);
                mSpriteProgram = 0;
            }
            if (mRippleProgram != 0) {
                GLES30.glDeleteProgram(mRippleProgram);
                mRippleProgram = 0;
            }
            return;
        }

        mSpritePosLoc = GLES30.glGetAttribLocation(mSpriteProgram, "aPos");
        mSpriteUvLoc = GLES30.glGetAttribLocation(mSpriteProgram, "aUV");
        mSpriteMvpLoc = GLES30.glGetUniformLocation(mSpriteProgram, "uMVP");
        mSpriteUvRectLoc = GLES30.glGetUniformLocation(mSpriteProgram, "uUvRect");
        mSpriteColorLoc = GLES30.glGetUniformLocation(mSpriteProgram, "uColor");
        mSpriteTexLoc = GLES30.glGetUniformLocation(mSpriteProgram, "uTex");

        mRipplePosLoc = GLES30.glGetAttribLocation(mRippleProgram, "aPos");
        mRippleUvLoc = GLES30.glGetAttribLocation(mRippleProgram, "aUV");
        mRippleMvpLoc = GLES30.glGetUniformLocation(mRippleProgram, "uMVP");
        mRippleClockLoc = GLES30.glGetUniformLocation(mRippleProgram, "uClock");
        mRippleColorLoc = GLES30.glGetUniformLocation(mRippleProgram, "uObjectColor");
        mRippleUvRectLoc = GLES30.glGetUniformLocation(mRippleProgram, "uUvRect");
        mRippleTexLoc = GLES30.glGetUniformLocation(mRippleProgram, "uTex");

        for (int i = 0; i < TEXTURE_PATHS.length; i++) {
            mTextures[i] =
                    GLTextureUtils.loadTextureFromAsset(mContext, TEXTURE_PATHS[i], true, false);
        }
    }
}
