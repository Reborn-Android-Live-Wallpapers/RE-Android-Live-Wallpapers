package com.reandroid.wallpaper.mushroom;

import android.content.Context;
import android.opengl.GLES30;

import com.reandroid.utils.AssetLoader;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;

/**
 * Quake II MD2 reader for the butterflies.
 *
 * <p>The files are plain vertex-keyframe MD2 (no GL commands); every frame is a
 * quantised position for every vertex. Frames are expanded once at load time
 * into Y-up floats, and each draw interpolates two neighbouring frames on the
 * CPU and uploads the small vertex buffer again. A butterfly part has at most
 * 41 vertices, so this is cheaper than keeping 100 frames on the GPU.
 */
final class Md2Mesh {

    private static final int FLOATS_PER_VERTEX = 8; // position 3, normal 3, uv 2
    private static final int IDP2 = 0x32504449; // "IDP2" little endian

    final int vbo;
    final int ibo;
    final int vertexCount;
    final int indexCount;

    private final float[] mFrameData; // [frame][vertex] -> x, y, z
    private final float[] mUvs;
    private final short[] mIndices;
    private final int mFrameCount;
    private final float[] mInterleaved;
    private final float[] mPositions;
    private final float[] mNormals;
    private final FloatBuffer mVertexBuffer;

    private Md2Mesh(int vbo, int ibo, int vertexCount, int indexCount,
                    float[] frameData, float[] uvs, short[] indices,
                    int frameCount, float[] interleaved, FloatBuffer vertexBuffer) {
        this.vbo = vbo;
        this.ibo = ibo;
        this.vertexCount = vertexCount;
        this.indexCount = indexCount;
        this.mFrameData = frameData;
        this.mUvs = uvs;
        this.mIndices = indices;
        this.mFrameCount = frameCount;
        this.mInterleaved = interleaved;
        this.mPositions = new float[vertexCount * 3];
        this.mNormals = new float[vertexCount * 3];
        this.mVertexBuffer = vertexBuffer;
    }

    static Md2Mesh load(Context context, String assetPath) {
        byte[] bytes = AssetLoader.readBytes(context, assetPath);
        ByteBuffer in = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        if (in.getInt(0) != IDP2) {
            throw new IllegalStateException("Not an MD2: " + assetPath);
        }
        int skinWidth = in.getInt(8);
        int skinHeight = in.getInt(12);
        int frameSize = in.getInt(16);
        int numVertices = in.getInt(24);
        int numTexCoords = in.getInt(28);
        int numTriangles = in.getInt(32);
        int numFrames = in.getInt(40);
        int ofsTexCoords = in.getInt(48);
        int ofsTriangles = in.getInt(52);
        int ofsFrames = in.getInt(56);
        if (skinWidth <= 0 || skinHeight <= 0 || numVertices <= 0
                || numFrames <= 0 || frameSize < 40 + numVertices * 4) {
            throw new IllegalStateException("Broken MD2 header: " + assetPath);
        }

        float[] frameData = new float[numFrames * numVertices * 3];
        int p = 0;
        for (int f = 0; f < numFrames; f++) {
            int frameBase = ofsFrames + f * frameSize;
            float sx = in.getFloat(frameBase);
            float sy = in.getFloat(frameBase + 4);
            float sz = in.getFloat(frameBase + 8);
            float tx = in.getFloat(frameBase + 12);
            float ty = in.getFloat(frameBase + 16);
            float tz = in.getFloat(frameBase + 20);
            int vertexBase = frameBase + 40;
            for (int v = 0; v < numVertices; v++) {
                int o = vertexBase + v * 4;
                float x = (in.get(o) & 0xFF) * sx + tx;
                float y = (in.get(o + 1) & 0xFF) * sy + ty;
                float z = (in.get(o + 2) & 0xFF) * sz + tz;
                // 3DS/MD2 are Z-up; the renderer is Y-up.
                frameData[p++] = x;
                frameData[p++] = z;
                frameData[p++] = -y;
            }
        }

        float[] uvs = new float[numVertices * 2];
        for (int i = 0; i < numVertices && i < numTexCoords; i++) {
            int o = ofsTexCoords + i * 4;
            uvs[i * 2] = in.getShort(o) / (float) skinWidth;
            uvs[i * 2 + 1] = in.getShort(o + 2) / (float) skinHeight;
        }

        short[] indices = new short[numTriangles * 3];
        for (int i = 0; i < indices.length; i++) {
            int value = in.getShort(ofsTriangles + i * 2) & 0xFFFF;
            indices[i] = (short) (value < numVertices ? value : 0);
        }

        int vertexCount = numVertices;
        float[] interleaved = new float[vertexCount * FLOATS_PER_VERTEX];
        FloatBuffer vertexBuffer = ByteBuffer.allocateDirect(interleaved.length * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
        vertexBuffer.position(0);

        int[] buffers = new int[2];
        GLES30.glGenBuffers(2, buffers, 0);
        int vbo = buffers[0];
        int ibo = buffers[1];

        ShortBuffer indexBuffer = ByteBuffer.allocateDirect(indices.length * 2)
                .order(ByteOrder.nativeOrder())
                .asShortBuffer();
        indexBuffer.put(indices).position(0);
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo);
        GLES30.glBufferData(
                GLES30.GL_ELEMENT_ARRAY_BUFFER, indices.length * 2,
                indexBuffer, GLES30.GL_STATIC_DRAW);

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo);
        GLES30.glBufferData(
                GLES30.GL_ARRAY_BUFFER, interleaved.length * 4,
                null, GLES30.GL_DYNAMIC_DRAW);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0);
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0);

        Md2Mesh mesh = new Md2Mesh(
                vbo, ibo, vertexCount, indices.length,
                frameData, uvs, indices, numFrames, interleaved, vertexBuffer);
        mesh.update(0.0f);
        return mesh;
    }

    /** Rebuilds the interleaved buffer for {@code sequence} in [0, 1]. */
    void update(float sequence) {
        if (mFrameCount == 1) {
            sequence = 0.0f;
        }
        if (sequence < 0.0f) sequence = 0.0f;
        if (sequence > 1.0f) sequence = 1.0f;
        float frame = sequence * (mFrameCount - 1);
        int f0 = (int) Math.floor(frame);
        int f1 = Math.min(f0 + 1, mFrameCount - 1);
        float t = frame - f0;
        if (f1 == f0) t = 0.0f;

        int frameStride = vertexCount * 3;
        int base0 = f0 * frameStride;
        int base1 = f1 * frameStride;

        float[] pos = mPositions;
        float[] normals = mNormals;
        for (int i = 0; i < vertexCount; i++) {
            int o = i * 3;
            pos[o] = mFrameData[base0 + o] * (1.0f - t) + mFrameData[base1 + o] * t;
            pos[o + 1] = mFrameData[base0 + o + 1] * (1.0f - t) + mFrameData[base1 + o + 1] * t;
            pos[o + 2] = mFrameData[base0 + o + 2] * (1.0f - t) + mFrameData[base1 + o + 2] * t;
        }

        for (int i = 0; i < normals.length; i++) normals[i] = 0.0f;
        for (int i = 0; i < mIndices.length; i += 3) {
            int a = (mIndices[i] & 0xFFFF) * 3;
            int b = (mIndices[i + 1] & 0xFFFF) * 3;
            int c = (mIndices[i + 2] & 0xFFFF) * 3;
            float ax = pos[b] - pos[a];
            float ay = pos[b + 1] - pos[a + 1];
            float az = pos[b + 2] - pos[a + 2];
            float bx = pos[c] - pos[a];
            float by = pos[c + 1] - pos[a + 1];
            float bz = pos[c + 2] - pos[a + 2];
            float nx = ay * bz - az * by;
            float ny = az * bx - ax * bz;
            float nz = ax * by - ay * bx;
            normals[a] += nx; normals[a + 1] += ny; normals[a + 2] += nz;
            normals[b] += nx; normals[b + 1] += ny; normals[b + 2] += nz;
            normals[c] += nx; normals[c + 1] += ny; normals[c + 2] += nz;
        }

        int out = 0;
        for (int i = 0; i < vertexCount; i++) {
            mInterleaved[out++] = pos[i * 3];
            mInterleaved[out++] = pos[i * 3 + 1];
            mInterleaved[out++] = pos[i * 3 + 2];

            float nx = normals[i * 3];
            float ny = normals[i * 3 + 1];
            float nz = normals[i * 3 + 2];
            float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (len > 1.0e-6f) {
                nx /= len;
                ny /= len;
                nz /= len;
            } else {
                nx = 0.0f;
                ny = 1.0f;
                nz = 0.0f;
            }
            mInterleaved[out++] = nx;
            mInterleaved[out++] = ny;
            mInterleaved[out++] = nz;

            mInterleaved[out++] = mUvs[i * 2];
            mInterleaved[out++] = mUvs[i * 2 + 1];
        }

        mVertexBuffer.clear();
        mVertexBuffer.put(mInterleaved).position(0);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo);
        GLES30.glBufferSubData(
                GLES30.GL_ARRAY_BUFFER, 0, mInterleaved.length * 4, mVertexBuffer);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0);
    }

    void release() {
        GLES30.glDeleteBuffers(2, new int[] {vbo, ibo}, 0);
    }
}
