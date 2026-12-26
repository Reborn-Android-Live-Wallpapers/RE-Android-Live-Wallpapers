package com.reandroid.wallpaper.flow;

import android.content.Context;
import android.opengl.GLES30;
import android.view.MotionEvent;

import com.reandroid.gles.GLESScene;
import com.reandroid.utils.AssetLoader;
import com.reandroid.utils.GLTextureUtils;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Random;

/**
 * Flow 的 GLES 渲染：全屏背景贴图 + 透视视口里的 ripple 光带网格 + 触摸粒子。
 *
 * <p>所有布局/动画都在 {@link FlowScene} 里算好，这里只负责把矩阵和缓冲区喂给 GL。
 * 渲染顺序照参考实现 TML：背景 → viewport3D 内的光带 → 触摸粒子。
 */
public class FlowGL extends GLESScene {

    /** x, y, u, v。 */
    private static final int RIBBON_FLOATS_PER_VERTEX = 4;

    private static final int RIBBON_STRIDE_BYTES = RIBBON_FLOATS_PER_VERTEX * 4;

    /** x, y, u, v, alpha。 */
    private static final int PARTICLE_FLOATS_PER_VERTEX = 5;

    private static final int PARTICLE_STRIDE_BYTES = PARTICLE_FLOATS_PER_VERTEX * 4;

    private static final int TEXTURE_BG = 0;

    private static final int TEXTURE_PARTICLE = 1 + FlowScene.RIBBON_TEXTURES.length;

    private static final String SHADER_BG_VS = "flow/shaders/GLES/flow_bg_vs.glsl";

    private static final String SHADER_BG_FS = "flow/shaders/GLES/flow_bg_fs.glsl";

    private static final String SHADER_RIPPLE_VS = "flow/shaders/GLES/flow_ripple_vs.glsl";

    private static final String SHADER_RIPPLE_FS = "flow/shaders/GLES/flow_ripple_fs.glsl";

    private static final String SHADER_PARTICLE_VS = "flow/shaders/GLES/flow_particle_vs.glsl";

    private static final String SHADER_PARTICLE_FS = "flow/shaders/GLES/flow_particle_fs.glsl";

    private final Context mContext;

    private final FlowScene mScene = new FlowScene(new Random());

    private final float[] mTempMvp = new float[16];

    private final FloatBuffer mBackgroundBuffer;

    private final FloatBuffer mParticleBuffer;

    private final int[] mPlaneBufferOffsets = new int[8];

    private final int[] mPlaneVertexCounts = new int[8];

    private final int[] mTextures = new int[FlowScene.RIBBON_TEXTURES.length + 2];

    private FloatBuffer mRibbonBuffer;

    private int mSceneWidth;

    private int mSceneHeight;

    private int mBackgroundProgram;

    private int mRippleProgram;

    private int mParticleProgram;

    private int mBgPosLoc;

    private int mBgUvLoc;

    private int mBgTexLoc;

    private int mRippleMvpLoc;

    private int mRippleClockLoc;

    private int mRippleLagLoc;

    private int mRippleColorLoc;

    private int mRipplePosLoc;

    private int mRippleUvLoc;

    private int mRippleTexLoc;

    private int mParticlePosLoc;

    private int mParticleUvLoc;

    private int mParticleAlphaLoc;

    private int mParticleViewportLoc;

    private int mParticleTexLoc;

    public FlowGL(int width, int height, Context context) {
        super(width, height);
        mContext = context;
        float[] background = {
            -1f, 1f, 0f, 0f, -1f, -1f, 0f, 1f, 1f, -1f, 1f, 1f, -1f, 1f, 0f, 0f, 1f, -1f, 1f, 1f,
            1f, 1f, 1f, 0f,
        };
        mBackgroundBuffer = createFloatBuffer(background);
        mParticleBuffer = ByteBuffer.allocateDirect(
                        FlowScene.MAX_PARTICLES * 6 * PARTICLE_FLOATS_PER_VERTEX * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
        mScene.resize(width, height);
        mSceneWidth = width;
        mSceneHeight = height;
        buildRibbonGeometry();
    }

    @Override
    protected void onCreate() {}

    public FlowScene scene() {
        return mScene;
    }

    @Override
    public void start() {
        mScene.start();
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
                mScene.touchMove(event.getX(), event.getY());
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
        initGLIfNeeded();
        ensureSceneSize();
        mScene.update(timeMs);

        GLES30.glClearColor(0.55f, 0.73f, 0.68f, 1f);
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT);
        if (mBackgroundProgram == 0 || mRippleProgram == 0 || mParticleProgram == 0) {
            return;
        }

        GLES30.glDisable(GLES30.GL_DEPTH_TEST);
        GLES30.glDisable(GLES30.GL_CULL_FACE);
        drawBackground();
        drawRibbons();
        drawParticles();
    }

    private void ensureSceneSize() {
        if (mWidth == mSceneWidth && mHeight == mSceneHeight) {
            return;
        }
        mSceneWidth = mWidth;
        mSceneHeight = mHeight;
        mScene.resize(mWidth, mHeight);
        buildRibbonGeometry();
    }

    /** 每个光带是 2 列 × (subdivideY+1) 行的三角带，顶点按同一块 direct buffer 顺序排。 */
    private void buildRibbonGeometry() {
        int planeCount = mScene.planeCount();
        int totalFloats = 0;
        for (int i = 0; i < planeCount; i++) {
            FlowScene.Plane plane = mScene.plane(i);
            int vertices = 2 * (plane.subdivideY + 1);
            mPlaneBufferOffsets[i] = totalFloats;
            mPlaneVertexCounts[i] = vertices;
            totalFloats += vertices * RIBBON_FLOATS_PER_VERTEX;
        }
        FloatBuffer buffer = ByteBuffer.allocateDirect(totalFloats * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
        for (int i = 0; i < planeCount; i++) {
            FlowScene.Plane plane = mScene.plane(i);
            float halfWidth = plane.width * 0.5f;
            float halfHeight = plane.height * 0.5f;
            // TAT plane3D 以平面中心为局部原点、局部 y 向上，局部 +x 对应贴图右
            // （贴图左边缘 u=1、右边缘 u=0）。
            for (int row = 0; row <= plane.subdivideY; row++) {
                float v = row / (float) plane.subdivideY;
                float y = halfHeight * (1f - 2f * v);
                buffer.put(-halfWidth).put(y).put(1f).put(v);
                buffer.put(halfWidth).put(y).put(0f).put(v);
            }
        }
        buffer.position(0);
        mRibbonBuffer = buffer;
    }

    private void drawBackground() {
        GLES30.glDisable(GLES30.GL_BLEND);
        GLES30.glUseProgram(mBackgroundProgram);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, mTextures[TEXTURE_BG]);
        GLES30.glUniform1i(mBgTexLoc, 0);

        mBackgroundBuffer.position(0);
        GLES30.glEnableVertexAttribArray(mBgPosLoc);
        GLES30.glVertexAttribPointer(mBgPosLoc, 2, GLES30.GL_FLOAT, false, 16, mBackgroundBuffer);
        mBackgroundBuffer.position(2);
        GLES30.glEnableVertexAttribArray(mBgUvLoc);
        GLES30.glVertexAttribPointer(mBgUvLoc, 2, GLES30.GL_FLOAT, false, 16, mBackgroundBuffer);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6);
        GLES30.glDisableVertexAttribArray(mBgPosLoc);
        GLES30.glDisableVertexAttribArray(mBgUvLoc);
    }

    private void drawRibbons() {
        GLES30.glEnable(GLES30.GL_BLEND);
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA);
        GLES30.glUseProgram(mRippleProgram);
        GLES30.glUniform1f(mRippleClockLoc, mScene.clock());
        GLES30.glUniform1f(mRippleLagLoc, mScene.shaderLag());
        GLES30.glUniform1i(mRippleTexLoc, 0);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glEnableVertexAttribArray(mRipplePosLoc);
        GLES30.glEnableVertexAttribArray(mRippleUvLoc);

        float[] projection = mScene.projection();
        int planeCount = mScene.planeCount();
        for (int i = 0; i < planeCount; i++) {
            FlowScene.Plane plane = mScene.plane(i);
            multiplyMM(mTempMvp, projection, mScene.modelMatrix(i));
            GLES30.glUniformMatrix4fv(mRippleMvpLoc, 1, false, mTempMvp, 0);
            GLES30.glUniform3f(mRippleColorLoc, plane.rippleR, plane.rippleG, plane.rippleB);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, mTextures[1 + plane.textureIndex]);

            int offset = mPlaneBufferOffsets[i];
            mRibbonBuffer.position(offset);
            GLES30.glVertexAttribPointer(
                    mRipplePosLoc, 2, GLES30.GL_FLOAT, false, RIBBON_STRIDE_BYTES, mRibbonBuffer);
            mRibbonBuffer.position(offset + 2);
            GLES30.glVertexAttribPointer(
                    mRippleUvLoc, 2, GLES30.GL_FLOAT, false, RIBBON_STRIDE_BYTES, mRibbonBuffer);
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, mPlaneVertexCounts[i]);
        }
        GLES30.glDisableVertexAttribArray(mRipplePosLoc);
        GLES30.glDisableVertexAttribArray(mRippleUvLoc);
    }

    private void drawParticles() {
        int count = mScene.particleCount();
        if (count == 0) {
            return;
        }
        mParticleBuffer.clear();
        for (int i = 0; i < count; i++) {
            float alpha = mScene.particleAlpha(i);
            float size = mScene.particleSize(i);
            if (alpha <= 0f || size <= 0f) {
                continue;
            }
            float x = mScene.particleX(i);
            float y = mScene.particleY(i);
            float half = size * 0.5f;
            if (x + half < 0f || x - half > mWidth || y + half < 0f || y - half > mHeight) {
                continue;
            }
            putParticleQuad(x - half, y - half, x + half, y + half, alpha);
        }
        int vertexCount = mParticleBuffer.position() / PARTICLE_FLOATS_PER_VERTEX;
        mParticleBuffer.position(0);
        if (vertexCount == 0) {
            return;
        }

        GLES30.glEnable(GLES30.GL_BLEND);
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE);
        GLES30.glUseProgram(mParticleProgram);
        GLES30.glUniform2f(mParticleViewportLoc, mWidth, mHeight);
        GLES30.glUniform1i(mParticleTexLoc, 0);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, mTextures[TEXTURE_PARTICLE]);

        mParticleBuffer.position(0);
        GLES30.glEnableVertexAttribArray(mParticlePosLoc);
        GLES30.glVertexAttribPointer(
                mParticlePosLoc, 2, GLES30.GL_FLOAT, false, PARTICLE_STRIDE_BYTES, mParticleBuffer);
        mParticleBuffer.position(2);
        GLES30.glEnableVertexAttribArray(mParticleUvLoc);
        GLES30.glVertexAttribPointer(
                mParticleUvLoc, 2, GLES30.GL_FLOAT, false, PARTICLE_STRIDE_BYTES, mParticleBuffer);
        mParticleBuffer.position(4);
        GLES30.glEnableVertexAttribArray(mParticleAlphaLoc);
        GLES30.glVertexAttribPointer(
                mParticleAlphaLoc,
                1,
                GLES30.GL_FLOAT,
                false,
                PARTICLE_STRIDE_BYTES,
                mParticleBuffer);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, vertexCount);
        GLES30.glDisableVertexAttribArray(mParticlePosLoc);
        GLES30.glDisableVertexAttribArray(mParticleUvLoc);
        GLES30.glDisableVertexAttribArray(mParticleAlphaLoc);
    }

    private void putParticleQuad(float x0, float y0, float x1, float y1, float alpha) {
        putParticleVertex(x0, y0, 0f, 0f, alpha);
        putParticleVertex(x1, y0, 1f, 0f, alpha);
        putParticleVertex(x1, y1, 1f, 1f, alpha);
        putParticleVertex(x0, y0, 0f, 0f, alpha);
        putParticleVertex(x1, y1, 1f, 1f, alpha);
        putParticleVertex(x0, y1, 0f, 1f, alpha);
    }

    private void putParticleVertex(float x, float y, float u, float v, float alpha) {
        mParticleBuffer.put(x).put(y).put(u).put(v).put(alpha);
    }

    /** 列主序 4×4 相乘，不分配临时数组。 */
    private static void multiplyMM(float[] out, float[] a, float[] b) {
        for (int col = 0; col < 4; col++) {
            int bCol = col * 4;
            for (int row = 0; row < 4; row++) {
                out[bCol + row] = a[row] * b[bCol]
                        + a[4 + row] * b[bCol + 1]
                        + a[8 + row] * b[bCol + 2]
                        + a[12 + row] * b[bCol + 3];
            }
        }
    }

    private void initGLIfNeeded() {
        if (mBackgroundProgram != 0 || mContext == null) {
            return;
        }
        mBackgroundProgram = createProgram(
                AssetLoader.readText(mContext, SHADER_BG_VS),
                AssetLoader.readText(mContext, SHADER_BG_FS));
        mRippleProgram = createProgram(
                AssetLoader.readText(mContext, SHADER_RIPPLE_VS),
                AssetLoader.readText(mContext, SHADER_RIPPLE_FS));
        mParticleProgram = createProgram(
                AssetLoader.readText(mContext, SHADER_PARTICLE_VS),
                AssetLoader.readText(mContext, SHADER_PARTICLE_FS));
        if (mBackgroundProgram == 0 || mRippleProgram == 0 || mParticleProgram == 0) {
            return;
        }

        mBgPosLoc = GLES30.glGetAttribLocation(mBackgroundProgram, "aPos");
        mBgUvLoc = GLES30.glGetAttribLocation(mBackgroundProgram, "aUV");
        mBgTexLoc = GLES30.glGetUniformLocation(mBackgroundProgram, "uTex");

        mRipplePosLoc = GLES30.glGetAttribLocation(mRippleProgram, "aPos");
        mRippleUvLoc = GLES30.glGetAttribLocation(mRippleProgram, "aUV");
        mRippleMvpLoc = GLES30.glGetUniformLocation(mRippleProgram, "uMVP");
        mRippleClockLoc = GLES30.glGetUniformLocation(mRippleProgram, "uClock");
        mRippleLagLoc = GLES30.glGetUniformLocation(mRippleProgram, "uLag");
        mRippleColorLoc = GLES30.glGetUniformLocation(mRippleProgram, "uRipple");
        mRippleTexLoc = GLES30.glGetUniformLocation(mRippleProgram, "uTex");

        mParticlePosLoc = GLES30.glGetAttribLocation(mParticleProgram, "aPos");
        mParticleUvLoc = GLES30.glGetAttribLocation(mParticleProgram, "aUV");
        mParticleAlphaLoc = GLES30.glGetAttribLocation(mParticleProgram, "aAlpha");
        mParticleViewportLoc = GLES30.glGetUniformLocation(mParticleProgram, "uViewport");
        mParticleTexLoc = GLES30.glGetUniformLocation(mParticleProgram, "uTex");

        mTextures[TEXTURE_BG] = GLTextureUtils.loadTextureFromAsset(
                mContext, FlowScene.BACKGROUND_TEXTURE, true, false);
        for (int i = 0; i < FlowScene.RIBBON_TEXTURES.length; i++) {
            mTextures[1 + i] = GLTextureUtils.loadTextureFromAsset(
                    mContext, FlowScene.RIBBON_TEXTURES[i], true, false);
        }
        mTextures[TEXTURE_PARTICLE] = GLTextureUtils.loadTextureFromAsset(
                mContext, FlowScene.PARTICLE_TEXTURE, true, false);
    }
}
