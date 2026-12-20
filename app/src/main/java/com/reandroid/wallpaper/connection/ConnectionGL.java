package com.reandroid.wallpaper.connection;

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
 * Connection 的 GLES 3.0 渲染：一张纹理四边形批处理画出背景、装饰圆环和 9 个交互圆环。
 *
 * 所有位置与动画都在 {@link ConnectionScene} 里按设计单位计算，这里只负责换算成屏幕像素、
 * 按帧切片取 itemXX 竖条的 V 区间并提交顶点。每帧不分配新对象。
 */
public class ConnectionGL extends GLESScene {

    private static final int MAX_QUADS = 64;
    private static final int VERTICES_PER_QUAD = 6;
    /** x, y, u, v, r, g, b, a。 */
    private static final int FLOATS_PER_VERTEX = 8;

    private static final int STRIDE_BYTES = FLOATS_PER_VERTEX * 4;

    private static final int TEX_BG_FREE = 0;
    private static final int TEX_BG_SECURE = 1;
    private static final int TEX_BG_NONE = 2;
    private static final int TEX_CIRCLE01 = 3;
    private static final int TEX_CIRCLE02 = 4;
    private static final int TEX_ITEM_FIRST = 5;
    private static final int TEXTURE_COUNT = 11;

    private static final String[] TEXTURE_PATHS = {
        "connection/drawable/bg_free.png",
        "connection/drawable/bg_secure.png",
        "connection/drawable/bg_none.png",
        "connection/drawable/bg_circle01.png",
        "connection/drawable/bg_circle02.png",
        "connection/drawable/item01.png",
        "connection/drawable/item02.png",
        "connection/drawable/item03.png",
        "connection/drawable/item04.png",
        "connection/drawable/item05.png",
        "connection/drawable/item06.png",
    };

    private static final String VERTEX_SHADER_PATH =
            "connection/shaders/GLES/connection_sprite_vs.glsl";
    private static final String FRAGMENT_SHADER_PATH =
            "connection/shaders/GLES/connection_sprite_fs.glsl";

    private final Context mContext;
    private final ConnectionScene mScene = new ConnectionScene();
    private final float[] mProj = new float[16];
    private final FloatBuffer mVertexBuffer;
    private final int[] mTextures = new int[TEXTURE_COUNT];
    private final float[] mTint = new float[3];

    private int mProgram;
    private int mPosLoc;
    private int mUvLoc;
    private int mColorLoc;
    private int mMvpLoc;
    private int mTexLoc;

    private int mCurrentTexture;
    private int mVertexCount;
    private int mGlWidth = -1;
    private int mGlHeight = -1;

    private boolean mHasLastFrame;
    private long mLastFrameMs;

    public ConnectionGL(int width, int height, Context context) {
        super(width, height);
        mContext = context;
        mVertexBuffer = ByteBuffer.allocateDirect(
                        MAX_QUADS * VERTICES_PER_QUAD * FLOATS_PER_VERTEX * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
        mScene.resize(width, height);
        mGlWidth = width;
        mGlHeight = height;
        Mat4.orthoM(mProj, 0f, Math.max(1, width), Math.max(1, height), 0f, -1f, 1f);
    }

    public ConnectionScene scene() {
        return mScene;
    }

    public void setWifiLevel(int level) {
        mScene.setWifiLevel(level);
    }

    @Override
    public void resize(int width, int height) {
        super.resize(width, height);
        int safeWidth = Math.max(1, width);
        int safeHeight = Math.max(1, height);
        mScene.resize(safeWidth, safeHeight);
        mGlWidth = safeWidth;
        mGlHeight = safeHeight;
        Mat4.orthoM(mProj, 0f, safeWidth, safeHeight, 0f, -1f, 1f);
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
    public void release() {
        boolean hasTexture = false;
        for (int i = 0; i < TEXTURE_COUNT; i++) {
            if (mTextures[i] != 0) {
                hasTexture = true;
                break;
            }
        }
        if (hasTexture) {
            try {
                GLES30.glDeleteTextures(TEXTURE_COUNT, mTextures, 0);
            } catch (RuntimeException ignored) {
                // EGL 上下文可能已销毁，释放失败不影响退出。
            }
            for (int i = 0; i < TEXTURE_COUNT; i++) {
                mTextures[i] = 0;
            }
        }
        if (mProgram != 0) {
            try {
                GLES30.glDeleteProgram(mProgram);
            } catch (RuntimeException ignored) {
                // 同上。
            }
            mProgram = 0;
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
                mScene.touchDown(event.getX(), event.getY());
                break;
            case MotionEvent.ACTION_MOVE:
                mScene.touchMove(
                        event.getX(), event.getY(), event.getEventTime() - event.getDownTime());
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                mScene.touchUp();
                break;
            default:
                break;
        }
    }

    @Override
    public void drawFrame(long timeMs) {
        ensureSceneSize();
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
        if (mProgram == 0) {
            return;
        }

        GLES30.glEnable(GLES30.GL_BLEND);
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA);
        GLES30.glUseProgram(mProgram);
        GLES30.glUniformMatrix4fv(mMvpLoc, 1, false, mProj, 0);
        GLES30.glUniform1i(mTexLoc, 0);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glEnableVertexAttribArray(mPosLoc);
        GLES30.glEnableVertexAttribArray(mUvLoc);
        GLES30.glEnableVertexAttribArray(mColorLoc);

        mVertexBuffer.position(0);
        mVertexCount = 0;
        mCurrentTexture = 0;
        drawBackgrounds();
        drawDecorRings();
        drawInteractiveRings();
        flush();

        GLES30.glDisableVertexAttribArray(mPosLoc);
        GLES30.glDisableVertexAttribArray(mUvLoc);
        GLES30.glDisableVertexAttribArray(mColorLoc);
    }

    private void ensureSceneSize() {
        int safeWidth = Math.max(1, mWidth);
        int safeHeight = Math.max(1, mHeight);
        if (safeWidth == mGlWidth && safeHeight == mGlHeight) {
            return;
        }
        mGlWidth = safeWidth;
        mGlHeight = safeHeight;
        mScene.resize(safeWidth, safeHeight);
        Mat4.orthoM(mProj, 0f, safeWidth, safeHeight, 0f, -1f, 1f);
    }

    private void drawBackgrounds() {
        float scale = mScene.scale();
        float left = mScene.containerX() * scale;
        float right = left + mScene.canvasWidth() * scale;
        float bottom = mHeight;
        for (int i = 0; i < ConnectionScene.BG_COUNT; i++) {
            float alpha = mScene.backgroundOpacity(i);
            if (alpha <= 0.0001f) {
                continue;
            }
            setTexture(mTextures[TEX_BG_FREE + i]);
            addQuad(left, 0f, right, bottom, 0f, 0f, 1f, 1f, 1f, 1f, 1f, alpha);
        }
    }

    private void drawDecorRings() {
        float scale = mScene.scale();
        float containerPx = mScene.containerX() * scale;
        for (int i = 0; i < ConnectionScene.DECOR_COUNT; i++) {
            float alpha = mScene.decorRingAlpha(i);
            if (alpha <= 0.0001f) {
                continue;
            }
            float cx = containerPx + mScene.decorRingX(i) * scale;
            float cy = mScene.decorRingY(i) * scale;
            float half = mScene.decorRingSize(i) * scale * 0.5f;
            mScene.decorRingColor(i, mTint);
            int image = mScene.decorRingImage(i);
            int texture = image == ConnectionScene.DECOR_CIRCLE_01 ? TEX_CIRCLE01 : TEX_CIRCLE02;
            setTexture(mTextures[texture]);
            addQuad(
                    cx - half, cy - half, cx + half, cy + half, 0f, 0f, 1f, 1f, mTint[0], mTint[1],
                    mTint[2], alpha);
        }
    }

    private void drawInteractiveRings() {
        float scale = mScene.scale();
        float containerPx = mScene.containerX() * scale;
        for (int i = 0; i < ConnectionScene.RING_COUNT; i++) {
            float cx = containerPx + mScene.ringCenterX(i) * scale;
            float cy = mScene.ringCenterY(i) * scale;
            float half = mScene.ringSize(i) * scale * 0.5f;
            float flash = mScene.ringFlash(i);
            int frames = mScene.ringFrames(i);
            float frameStep = 1f / frames;

            float alphaA = mScene.ringOpacityA(i) * flash;
            if (alphaA > 0.0001f) {
                int frame = mScene.ringFrameA(i);
                float v0 = frame * frameStep;
                float v1 = (frame + 1) * frameStep;
                setTexture(mTextures[TEX_ITEM_FIRST + mScene.ringItemA(i)]);
                addQuad(
                        cx - half, cy - half, cx + half, cy + half, 0f, v0, 1f, v1, 1f, flash,
                        flash, alphaA);
            }

            float alphaB = mScene.ringOpacityB(i) * flash;
            if (alphaB > 0.0001f) {
                setTexture(mTextures[TEX_ITEM_FIRST + mScene.ringItemB(i)]);
                addQuad(
                        cx - half, cy - half, cx + half, cy + half, 0f, 0f, 1f, frameStep, 1f,
                        flash, flash, alphaB);
            }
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
        if (mVertexCount == 0 || mCurrentTexture == 0) {
            mVertexCount = 0;
            return;
        }
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, mCurrentTexture);
        mVertexBuffer.position(0);
        GLES30.glVertexAttribPointer(
                mPosLoc, 2, GLES30.GL_FLOAT, false, STRIDE_BYTES, mVertexBuffer);
        mVertexBuffer.position(2);
        GLES30.glVertexAttribPointer(
                mUvLoc, 2, GLES30.GL_FLOAT, false, STRIDE_BYTES, mVertexBuffer);
        mVertexBuffer.position(4);
        GLES30.glVertexAttribPointer(
                mColorLoc, 4, GLES30.GL_FLOAT, false, STRIDE_BYTES, mVertexBuffer);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, mVertexCount);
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
            float r,
            float g,
            float b,
            float a) {
        if (mVertexCount + VERTICES_PER_QUAD > MAX_QUADS * VERTICES_PER_QUAD) {
            flush();
        }
        putVertex(x0, y0, u0, v0, r, g, b, a);
        putVertex(x1, y0, u1, v0, r, g, b, a);
        putVertex(x1, y1, u1, v1, r, g, b, a);
        putVertex(x0, y0, u0, v0, r, g, b, a);
        putVertex(x1, y1, u1, v1, r, g, b, a);
        putVertex(x0, y1, u0, v1, r, g, b, a);
        mVertexCount += VERTICES_PER_QUAD;
    }

    private void putVertex(float x, float y, float u, float v, float r, float g, float b, float a) {
        mVertexBuffer.put(x);
        mVertexBuffer.put(y);
        mVertexBuffer.put(u);
        mVertexBuffer.put(v);
        mVertexBuffer.put(r);
        mVertexBuffer.put(g);
        mVertexBuffer.put(b);
        mVertexBuffer.put(a);
    }

    private void initGLIfNeeded() {
        if (mProgram != 0 || mContext == null) {
            return;
        }
        String vertexSource = AssetLoader.readText(mContext, VERTEX_SHADER_PATH);
        String fragmentSource = AssetLoader.readText(mContext, FRAGMENT_SHADER_PATH);
        mProgram = createProgram(vertexSource, fragmentSource);
        if (mProgram == 0) {
            return;
        }
        mPosLoc = GLES30.glGetAttribLocation(mProgram, "aPos");
        mUvLoc = GLES30.glGetAttribLocation(mProgram, "aUV");
        mColorLoc = GLES30.glGetAttribLocation(mProgram, "aColor");
        mMvpLoc = GLES30.glGetUniformLocation(mProgram, "uMVP");
        mTexLoc = GLES30.glGetUniformLocation(mProgram, "uTex");
        for (int i = 0; i < TEXTURE_COUNT; i++) {
            mTextures[i] =
                    GLTextureUtils.loadTextureFromAsset(mContext, TEXTURE_PATHS[i], true, false);
        }
    }
}
