package com.reandroid.wallpaper.fluorescence;

import android.content.Context;
import android.content.SharedPreferences;
import android.opengl.GLES30;

import com.reandroid.gles.GLESScene;
import com.reandroid.utils.AssetLoader;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/** Fluorescence 的 GLES 3.0 渲染器：每帧一批提交全部发光点，叠加混合到黑底。 */
public class FluorescenceGL extends GLESScene {

    private static final String VS_PATH = "fluorescence/shaders/GLES/fluorescence_dot_vs.glsl";
    private static final String FS_PATH = "fluorescence/shaders/GLES/fluorescence_dot_fs.glsl";

    private static final int STRIDE_BYTES = FluorescenceScene.FLOATS_PER_VERTEX * 4;

    private final Context mContext;
    private final FluorescenceScene mScene = new FluorescenceScene();
    private final FloatBuffer mVertexBuffer;

    private int mProgram;
    private int mPosLoc;
    private int mUvLoc;
    private int mColorLoc;
    private int mAlphaLoc;
    private int mTexIndexLoc;
    private final int[] mTexLoc = new int[FluorescenceTextures.COUNT];
    private final int[] mTextures = new int[FluorescenceTextures.COUNT];

    private boolean mGlReady;
    private boolean mHasLastFrame;
    private long mLastFrameMs;

    public FluorescenceGL(int width, int height, Context context) {
        super(width, height);
        mContext = context.getApplicationContext();
        mScene.resize(width, height);
        int capacity = FluorescenceScene.MAX_DOTS
                * FluorescenceScene.VERTICES_PER_QUAD
                * FluorescenceScene.FLOATS_PER_VERTEX;
        mVertexBuffer = ByteBuffer.allocateDirect(capacity * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
    }

    /** 插件设置注入（引擎按方法名反射调用）。 */
    public void setPluginPrefs(SharedPreferences prefs) {
        mScene.setPluginPrefs(prefs);
    }

    @Override
    protected void onCreate() {}

    @Override
    public void start() {
        mHasLastFrame = false;
    }

    @Override
    public void stop() {
        mHasLastFrame = false;
    }

    @Override
    public void resize(int width, int height) {
        super.resize(width, height);
        mScene.resize(width, height);
    }

    @Override
    public void release() {
        if (mProgram != 0) {
            try {
                GLES30.glDeleteProgram(mProgram);
            } catch (RuntimeException ignored) {
                // EGL 上下文可能已销毁
            }
            mProgram = 0;
        }
        boolean hasTexture = false;
        for (int id : mTextures) {
            if (id != 0) {
                hasTexture = true;
                break;
            }
        }
        if (hasTexture) {
            try {
                GLES30.glDeleteTextures(mTextures.length, mTextures, 0);
            } catch (RuntimeException ignored) {
                // 同上
            }
            for (int i = 0; i < mTextures.length; i++) {
                mTextures[i] = 0;
            }
        }
        mGlReady = false;
    }

    @Override
    public void drawFrame(long timeMs) {
        float dt = 0f;
        if (mHasLastFrame) {
            long deltaMs = timeMs - mLastFrameMs;
            if (deltaMs > 0L) {
                dt = deltaMs / 1000f;
            }
        }
        mHasLastFrame = true;
        mLastFrameMs = timeMs;
        mScene.update(dt);

        initGLIfNeeded();
        GLES30.glViewport(0, 0, mWidth, mHeight);
        GLES30.glDisable(GLES30.GL_DEPTH_TEST);
        GLES30.glDisable(GLES30.GL_CULL_FACE);
        GLES30.glClearColor(0f, 0f, 0f, 1f);
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT);
        if (!mGlReady) {
            return;
        }

        int floats = mScene.buildVertices();
        if (floats == 0) {
            return;
        }
        mVertexBuffer.clear();
        mVertexBuffer.put(mScene.vertexData(), 0, floats);
        mVertexBuffer.position(0);

        GLES30.glEnable(GLES30.GL_BLEND);
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE);
        GLES30.glUseProgram(mProgram);
        for (int i = 0; i < FluorescenceTextures.COUNT; i++) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + i);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, mTextures[i]);
            GLES30.glUniform1i(mTexLoc[i], i);
        }

        GLES30.glEnableVertexAttribArray(mPosLoc);
        mVertexBuffer.position(0);
        GLES30.glVertexAttribPointer(
                mPosLoc, 2, GLES30.GL_FLOAT, false, STRIDE_BYTES, mVertexBuffer);
        GLES30.glEnableVertexAttribArray(mUvLoc);
        mVertexBuffer.position(2);
        GLES30.glVertexAttribPointer(
                mUvLoc, 2, GLES30.GL_FLOAT, false, STRIDE_BYTES, mVertexBuffer);
        GLES30.glEnableVertexAttribArray(mColorLoc);
        mVertexBuffer.position(4);
        GLES30.glVertexAttribPointer(
                mColorLoc, 4, GLES30.GL_FLOAT, false, STRIDE_BYTES, mVertexBuffer);
        GLES30.glEnableVertexAttribArray(mAlphaLoc);
        mVertexBuffer.position(8);
        GLES30.glVertexAttribPointer(
                mAlphaLoc, 1, GLES30.GL_FLOAT, false, STRIDE_BYTES, mVertexBuffer);
        GLES30.glEnableVertexAttribArray(mTexIndexLoc);
        mVertexBuffer.position(9);
        GLES30.glVertexAttribPointer(
                mTexIndexLoc, 1, GLES30.GL_FLOAT, false, STRIDE_BYTES, mVertexBuffer);

        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, floats / FluorescenceScene.FLOATS_PER_VERTEX);

        GLES30.glDisableVertexAttribArray(mPosLoc);
        GLES30.glDisableVertexAttribArray(mUvLoc);
        GLES30.glDisableVertexAttribArray(mColorLoc);
        GLES30.glDisableVertexAttribArray(mAlphaLoc);
        GLES30.glDisableVertexAttribArray(mTexIndexLoc);
        GLES30.glDisable(GLES30.GL_BLEND);
    }

    private void initGLIfNeeded() {
        if (mGlReady || mContext == null) {
            return;
        }
        String vs = AssetLoader.readText(mContext, VS_PATH);
        String fs = AssetLoader.readText(mContext, FS_PATH);
        mProgram = createProgram(vs, fs);
        if (mProgram == 0) {
            return;
        }
        mPosLoc = GLES30.glGetAttribLocation(mProgram, "aPosition");
        mUvLoc = GLES30.glGetAttribLocation(mProgram, "aUV");
        mColorLoc = GLES30.glGetAttribLocation(mProgram, "aColor");
        mAlphaLoc = GLES30.glGetAttribLocation(mProgram, "aAlpha");
        mTexIndexLoc = GLES30.glGetAttribLocation(mProgram, "aTexIndex");
        mTexLoc[0] = GLES30.glGetUniformLocation(mProgram, "uTex0");
        mTexLoc[1] = GLES30.glGetUniformLocation(mProgram, "uTex1");
        mTexLoc[2] = GLES30.glGetUniformLocation(mProgram, "uTex2");
        mTexLoc[3] = GLES30.glGetUniformLocation(mProgram, "uTex3");
        createTextures();
        mGlReady = true;
    }

    private void createTextures() {
        GLES30.glGenTextures(FluorescenceTextures.COUNT, mTextures, 0);
        int size = FluorescenceTextures.SIZE;
        ByteBuffer pixels =
                ByteBuffer.allocateDirect(size * size * 4).order(ByteOrder.nativeOrder());
        for (int i = 0; i < FluorescenceTextures.COUNT; i++) {
            int[] argb = FluorescenceTextures.generate(i);
            pixels.clear();
            for (int c : argb) {
                pixels.put((byte) ((c >> 16) & 0xFF));
                pixels.put((byte) ((c >> 8) & 0xFF));
                pixels.put((byte) (c & 0xFF));
                pixels.put((byte) ((c >>> 24) & 0xFF));
            }
            pixels.position(0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, mTextures[i]);
            GLES30.glTexParameteri(
                    GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR);
            GLES30.glTexParameteri(
                    GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
            GLES30.glTexParameteri(
                    GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
            GLES30.glTexParameteri(
                    GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
            GLES30.glTexImage2D(
                    GLES30.GL_TEXTURE_2D,
                    0,
                    GLES30.GL_RGBA,
                    size,
                    size,
                    0,
                    GLES30.GL_RGBA,
                    GLES30.GL_UNSIGNED_BYTE,
                    pixels);
        }
    }
}
