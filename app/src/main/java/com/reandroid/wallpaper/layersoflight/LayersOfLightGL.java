package com.reandroid.wallpaper.layersoflight;

import android.content.Context;
import android.opengl.GLES30;
import android.view.MotionEvent;

import com.reandroid.gles.GLESScene;
import com.reandroid.utils.AssetLoader;
import com.reandroid.utils.GLTextureUtils;
import com.reandroid.utils.Mat4;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Layers of Light 的 GLES 渲染：纯 2D 贴图四边形，按 TML 顺序叠放背景、彩虹带、
 * 四组光束和触摸粒子。
 *
 * 所有四边形都直接在屏幕像素坐标里生成，由正交矩阵映射；同纹理的四边形先攒在
 * 顶点缓冲里，切换纹理时一次提交。每帧不分配对象。
 */
public class LayersOfLightGL extends GLESScene {

    private static final int MAX_QUADS = 256;
    private static final int VERTICES_PER_QUAD = 6;
    /** x, y, u, v, alpha。 */
    private static final int FLOATS_PER_VERTEX = 5;

    private static final int STRIDE_BYTES = FLOATS_PER_VERTEX * 4;

    private static final String VERTEX_SHADER =
            "layersoflight/shaders/GLES/layersoflight_sprite_vs.glsl";
    private static final String FRAGMENT_SHADER =
            "layersoflight/shaders/GLES/layersoflight_sprite_fs.glsl";

    private static final String[] TEXTURE_PATHS = {
        "layersoflight/drawable/bg.png",
        "layersoflight/drawable/rainbow.png",
        "layersoflight/drawable/rainbow2.png",
        "layersoflight/drawable/rays1.png",
        "layersoflight/drawable/rays2.png",
        "layersoflight/drawable/lightning.png",
    };

    private final Context mContext;
    private final LayersOfLightScene mScene;
    private final float[] mProj = new float[16];
    private final FloatBuffer mVertexBuffer;
    private final int[] mTextures = new int[LayersOfLightScene.TEXTURE_COUNT];

    private int mProgram;
    private int mPosLoc;
    private int mUvLoc;
    private int mAlphaLoc;
    private int mMvpLoc;
    private int mTexLoc;
    private int mCurrentTexture;
    private int mVertexCount;
    private boolean mInitialized;

    public LayersOfLightGL(int width, int height, Context context) {
        super(width, height);
        mContext = context;
        mScene = new LayersOfLightScene();
        mScene.resize(width, height);
        mVertexBuffer = ByteBuffer.allocateDirect(
                        MAX_QUADS * VERTICES_PER_QUAD * FLOATS_PER_VERTEX * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
        Mat4.orthoM(mProj, 0.0f, width, height, 0.0f, -1.0f, 1.0f);
    }

    public LayersOfLightScene scene() {
        return mScene;
    }

    @Override
    protected void onCreate() {}

    @Override
    public void resize(int width, int height) {
        super.resize(width, height);
        mScene.resize(width, height);
        Mat4.orthoM(mProj, 0.0f, width, height, 0.0f, -1.0f, 1.0f);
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

    @Override
    public void release() {
        if (mProgram != 0) {
            GLES30.glDeleteProgram(mProgram);
            mProgram = 0;
        }
        GLES30.glDeleteTextures(mTextures.length, mTextures, 0);
        for (int i = 0; i < mTextures.length; i++) {
            mTextures[i] = 0;
        }
        mInitialized = false;
        mCurrentTexture = 0;
        mVertexCount = 0;
    }

    @Override
    public void drawFrame(long timeMs) {
        initGLIfNeeded();
        if (!mInitialized) {
            return;
        }
        mScene.update(timeMs);

        GLES30.glViewport(0, 0, mWidth, mHeight);
        GLES30.glDisable(GLES30.GL_DEPTH_TEST);
        GLES30.glDisable(GLES30.GL_CULL_FACE);
        GLES30.glEnable(GLES30.GL_BLEND);
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA);
        GLES30.glClearColor(0.925f, 0.729f, 0.580f, 1.0f);
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT);

        GLES30.glUseProgram(mProgram);
        GLES30.glUniformMatrix4fv(mMvpLoc, 1, false, mProj, 0);
        GLES30.glUniform1i(mTexLoc, 0);
        GLES30.glEnableVertexAttribArray(mPosLoc);
        GLES30.glEnableVertexAttribArray(mUvLoc);
        GLES30.glEnableVertexAttribArray(mAlphaLoc);

        mVertexCount = 0;
        mCurrentTexture = 0;
        mVertexBuffer.position(0);

        drawBackground();
        drawRainbows();
        drawRays();
        drawParticles();
        flush();

        GLES30.glDisableVertexAttribArray(mPosLoc);
        GLES30.glDisableVertexAttribArray(mUvLoc);
        GLES30.glDisableVertexAttribArray(mAlphaLoc);
        mCurrentTexture = 0;
    }

    private void drawBackground() {
        setTexture(mTextures[LayersOfLightScene.TEXTURE_BG]);
        float x = mScene.backgroundX();
        float y = mScene.backgroundY();
        float width = mScene.backgroundWidth();
        float height = mScene.backgroundHeight();
        addQuad(x, y, x + width, y + height, 0f, 0f, 1f, 1f, 1f);
    }

    private void drawRainbows() {
        float width = mScene.rainbowWidth();
        float height = mScene.rainbowHeight();
        for (int index = 0; index < LayersOfLightScene.RAINBOW_COUNT; index++) {
            int textureId = index == 0
                    ? LayersOfLightScene.TEXTURE_RAINBOW1
                    : LayersOfLightScene.TEXTURE_RAINBOW2;
            setTexture(mTextures[textureId]);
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
                        LayersOfLightScene.RAINBOW_ALPHA);
            }
        }
    }

    private void drawRays() {
        float tileWidth = mScene.rayTileWidth();
        float tileHeight = mScene.rayTileHeight();
        int count = mScene.rayTileCount();
        for (int order = 0; order < LayersOfLightScene.RAY_LAYER_COUNT; order++) {
            int layer = LayersOfLightScene.rayDrawOrder(order);
            setTexture(mTextures[LayersOfLightScene.rayTexture(layer)]);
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
                        LayersOfLightScene.RAY_ALPHA);
            }
        }
    }

    private void drawParticles() {
        int count = mScene.particleCount();
        if (count <= 0) {
            return;
        }
        setTexture(mTextures[LayersOfLightScene.TEXTURE_LIGHTNING]);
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
                    alpha);
        }
    }

    private void setTexture(int texture) {
        if (texture == mCurrentTexture) {
            return;
        }
        flush();
        mCurrentTexture = texture;
    }

    private void flush() {
        if (mVertexCount == 0) {
            return;
        }
        if (mCurrentTexture != 0) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, mCurrentTexture);
            mVertexBuffer.position(0);
            GLES30.glVertexAttribPointer(
                    mPosLoc, 2, GLES30.GL_FLOAT, false, STRIDE_BYTES, mVertexBuffer);
            mVertexBuffer.position(2);
            GLES30.glVertexAttribPointer(
                    mUvLoc, 2, GLES30.GL_FLOAT, false, STRIDE_BYTES, mVertexBuffer);
            mVertexBuffer.position(4);
            GLES30.glVertexAttribPointer(
                    mAlphaLoc, 1, GLES30.GL_FLOAT, false, STRIDE_BYTES, mVertexBuffer);
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, mVertexCount);
        }
        mVertexCount = 0;
        mVertexBuffer.position(0);
    }

    private void addQuad(
            float x0,
            float y0,
            float x1,
            float y1,
            float u0,
            float v0,
            float u1,
            float v1,
            float alpha) {
        if (mVertexCount + VERTICES_PER_QUAD > MAX_QUADS * VERTICES_PER_QUAD) {
            flush();
        }
        putVertex(x0, y0, u0, v0, alpha);
        putVertex(x1, y0, u1, v0, alpha);
        putVertex(x1, y1, u1, v1, alpha);
        putVertex(x0, y0, u0, v0, alpha);
        putVertex(x1, y1, u1, v1, alpha);
        putVertex(x0, y1, u0, v1, alpha);
        mVertexCount += VERTICES_PER_QUAD;
    }

    private void putVertex(float x, float y, float u, float v, float alpha) {
        mVertexBuffer.put(x);
        mVertexBuffer.put(y);
        mVertexBuffer.put(u);
        mVertexBuffer.put(v);
        mVertexBuffer.put(alpha);
    }

    private void initGLIfNeeded() {
        if (mInitialized || mContext == null) {
            return;
        }
        mProgram = createProgram(
                AssetLoader.readText(mContext, VERTEX_SHADER),
                AssetLoader.readText(mContext, FRAGMENT_SHADER));
        if (mProgram == 0) {
            return;
        }
        mPosLoc = GLES30.glGetAttribLocation(mProgram, "aPosition");
        mUvLoc = GLES30.glGetAttribLocation(mProgram, "aTexCoord");
        mAlphaLoc = GLES30.glGetAttribLocation(mProgram, "aAlpha");
        mMvpLoc = GLES30.glGetUniformLocation(mProgram, "uMatrix");
        mTexLoc = GLES30.glGetUniformLocation(mProgram, "uTexture");
        for (int i = 0; i < TEXTURE_PATHS.length; i++) {
            mTextures[i] =
                    GLTextureUtils.loadTextureFromAsset(mContext, TEXTURE_PATHS[i], true, false);
        }
        mInitialized = true;
    }
}
