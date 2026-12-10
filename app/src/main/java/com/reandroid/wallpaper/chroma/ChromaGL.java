package com.reandroid.wallpaper.chroma;

import android.content.Context;
import android.content.SharedPreferences;
import android.opengl.GLES30;
import android.view.MotionEvent;

import com.reandroid.gles.GLESScene;
import com.reandroid.utils.AssetLoader;
import com.reandroid.utils.GLTextureUtils;

import java.nio.FloatBuffer;

/**
 * Chroma 的 OpenGL ES 3.2 渲染器。
 *
 * <p>与原版一致：10 段三角形带、上下波浪和暗角都在顶点里算，片元只做遮罩、噪点和触摸。
 * 这样波浪边界保持原版的折线观感，不会被"顺手优化"成逐像素平滑。
 */
public class ChromaGL extends GLESScene {

    private static final int TESSELATION_FACTOR = 10;
    private static final int VERTEX_COUNT = TESSELATION_FACTOR * 2;
    private static final int FLOATS_PER_VERTEX = 2;
    private static final int STRIDE_BYTES = FLOATS_PER_VERTEX * 4;

    private final Context mContext;
    private final ChromaScene mScene = new ChromaScene();

    private int mProgram;
    private int mPositionLoc;
    private int mTimeLoc;
    private int mTouchLoc;
    private int mSwathLoc;
    private int mNoiseLoc;

    private int mVertexBuffer;
    private int mSwathTexture;
    private int mNoiseTexture;
    private String mLoadedColor;
    private boolean mInitialized;

    private final float[] mTouch = new float[4];

    public ChromaGL(int width, int height, Context context) {
        super(width, height);
        mContext = context.getApplicationContext();
        mScene.setViewport(width, height);
    }

    @Override
    protected void onCreate() {
        if (mInitialized || mResources == null) {
            return;
        }
        String vs = AssetLoader.readText(mContext, "chroma/shaders/GLES/chroma_vs.glsl");
        String fs = AssetLoader.readText(mContext, "chroma/shaders/GLES/chroma_fs.glsl");
        mProgram = createProgram(vs, fs);
        if (mProgram == 0) {
            return;
        }

        mPositionLoc = GLES30.glGetAttribLocation(mProgram, "aPosition");
        mTimeLoc = GLES30.glGetUniformLocation(mProgram, "u_Time");
        mTouchLoc = GLES30.glGetUniformLocation(mProgram, "u_Touch");
        mSwathLoc = GLES30.glGetUniformLocation(mProgram, "u_ColorSwath");
        mNoiseLoc = GLES30.glGetUniformLocation(mProgram, "u_Noise");

        createGeometry();
        mNoiseTexture = GLTextureUtils.loadTextureFromAsset(
                mContext, "chroma/drawable/noise.jpg", true, true);
        mLoadedColor = mScene.color();
        mSwathTexture = GLTextureUtils.loadTextureFromAsset(
                mContext, ChromaScene.assetPath(mLoadedColor), true, true);

        mInitialized = true;
    }

    private void createGeometry() {
        float[] vertices = new float[VERTEX_COUNT * FLOATS_PER_VERTEX];
        int index = 0;
        for (int i = 0; i < TESSELATION_FACTOR; i++) {
            float x = 2.0f * i / (TESSELATION_FACTOR - 1.0f) - 1.0f;
            vertices[index++] = x;
            vertices[index++] = -1.0f;
            vertices[index++] = x;
            vertices[index++] = 1.0f;
        }
        FloatBuffer buffer = createFloatBuffer(vertices);

        int[] buffers = new int[1];
        GLES30.glGenBuffers(1, buffers, 0);
        mVertexBuffer = buffers[0];
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, mVertexBuffer);
        GLES30.glBufferData(
                GLES30.GL_ARRAY_BUFFER, vertices.length * 4, buffer, GLES30.GL_STATIC_DRAW);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0);
    }

    @Override
    public void drawFrame(long timeMs) {
        mScene.update(timeMs);

        if (!mInitialized) {
            return;
        }

        String color = mScene.color();
        if (mLoadedColor == null || !mLoadedColor.equals(color)) {
            GLES30.glDeleteTextures(1, new int[] {mSwathTexture}, 0);
            mSwathTexture = GLTextureUtils.loadTextureFromAsset(
                    mContext, ChromaScene.assetPath(color), true, true);
            mLoadedColor = color;
        }

        GLES30.glViewport(0, 0, mWidth, mHeight);
        GLES30.glDisable(GLES30.GL_BLEND);
        GLES30.glEnable(GLES30.GL_DITHER);
        GLES30.glClearColor(0.0f, 0.0f, 0.0f, 1.0f);
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT);

        GLES30.glUseProgram(mProgram);
        GLES30.glUniform1f(mTimeLoc, mScene.frameTime());
        mScene.getTouch(mTouch);
        GLES30.glUniform4f(mTouchLoc, mTouch[0], mTouch[1], mTouch[2], mTouch[3]);

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, mSwathTexture);
        GLES30.glUniform1i(mSwathLoc, 0);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, mNoiseTexture);
        GLES30.glUniform1i(mNoiseLoc, 1);

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, mVertexBuffer);
        GLES30.glEnableVertexAttribArray(mPositionLoc);
        GLES30.glVertexAttribPointer(
                mPositionLoc, FLOATS_PER_VERTEX, GLES30.GL_FLOAT, false, STRIDE_BYTES, 0);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, VERTEX_COUNT);
        GLES30.glDisableVertexAttribArray(mPositionLoc);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0);
    }

    @Override
    public void resize(int width, int height) {
        super.resize(width, height);
        mScene.setViewport(width, height);
    }

    @Override
    public void onTouchEvent(MotionEvent event) {
        mScene.onTouchEvent(event);
    }

    /** 设置页通过反射注入；颜色变化在下一帧换纹理。 */
    public void setPluginPrefs(SharedPreferences prefs) {
        mScene.setPluginPrefs(prefs);
    }

    @Override
    public void release() {
        if (mProgram != 0) {
            GLES30.glDeleteProgram(mProgram);
            mProgram = 0;
        }
        if (mSwathTexture != 0 || mNoiseTexture != 0) {
            GLES30.glDeleteTextures(2, new int[] {mSwathTexture, mNoiseTexture}, 0);
            mSwathTexture = 0;
            mNoiseTexture = 0;
        }
        if (mVertexBuffer != 0) {
            GLES30.glDeleteBuffers(1, new int[] {mVertexBuffer}, 0);
            mVertexBuffer = 0;
        }
        mInitialized = false;
    }
}
