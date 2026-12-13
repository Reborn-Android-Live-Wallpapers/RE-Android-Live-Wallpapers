package com.reandroid.wallpaper.mushroom;

import android.content.Context;
import android.opengl.GLES30;

import com.reandroid.utils.AssetLoader;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Minimal Wavefront OBJ reader for the converted scene meshes.
 *
 * <p>Assimp already triangulated and joined identical vertices; here the
 * separate position / texture / normal index streams are expanded into one
 * interleaved triangle list, which is what the renderer wants anyway.
 * MTL is not parsed: each mesh has exactly one material, so the texture is
 * chosen by the caller.
 */
final class ObjMesh {

    private static final int FLOATS_PER_VERTEX = 8; // position 3, normal 3, uv 2

    final int vbo;
    final int vertexCount;
    final float centerX;
    final float centerY;
    final float centerZ;

    private ObjMesh(int vbo, int vertexCount,
                    float minX, float minY, float minZ,
                    float maxX, float maxY, float maxZ) {
        this.vbo = vbo;
        this.vertexCount = vertexCount;
        this.centerX = (minX + maxX) * 0.5f;
        this.centerY = (minY + maxY) * 0.5f;
        this.centerZ = (minZ + maxZ) * 0.5f;
    }

    static ObjMesh load(Context context, String assetPath) {
        String text = AssetLoader.readText(context, assetPath);
        String[] lines = text.split("\n");

        int positionCount = 0;
        int uvCount = 0;
        int normalCount = 0;
        int faceCount = 0;
        for (String raw : lines) {
            String line = raw.trim();
            if (line.startsWith("v ")) positionCount++;
            else if (line.startsWith("vt ")) uvCount++;
            else if (line.startsWith("vn ")) normalCount++;
            else if (line.startsWith("f ")) faceCount++;
        }
        if (positionCount == 0 || faceCount == 0) {
            throw new IllegalStateException("Empty OBJ: " + assetPath);
        }

        float[] positions = new float[positionCount * 3];
        float[] uvs = new float[uvCount * 2];
        float[] normals = new float[normalCount * 3];
        int pi = 0;
        int ti = 0;
        int ni = 0;

        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, minZ = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;

        for (String raw : lines) {
            String line = raw.trim();
            if (line.startsWith("v ")) {
                String[] p = line.split("\\s+");
                float x = Float.parseFloat(p[1]);
                float y = Float.parseFloat(p[2]);
                float z = Float.parseFloat(p[3]);
                positions[pi++] = x;
                positions[pi++] = y;
                positions[pi++] = z;
                if (x < minX) minX = x;
                if (y < minY) minY = y;
                if (z < minZ) minZ = z;
                if (x > maxX) maxX = x;
                if (y > maxY) maxY = y;
                if (z > maxZ) maxZ = z;
            } else if (line.startsWith("vt ")) {
                String[] p = line.split("\\s+");
                uvs[ti++] = Float.parseFloat(p[1]);
                uvs[ti++] = Float.parseFloat(p[2]);
            } else if (line.startsWith("vn ")) {
                String[] p = line.split("\\s+");
                normals[ni++] = Float.parseFloat(p[1]);
                normals[ni++] = Float.parseFloat(p[2]);
                normals[ni++] = Float.parseFloat(p[3]);
            }
        }

        int vertexCount = faceCount * 3;
        float[] data = new float[vertexCount * FLOATS_PER_VERTEX];
        int out = 0;
        for (String raw : lines) {
            String line = raw.trim();
            if (!line.startsWith("f ")) continue;
            String[] p = line.split("\\s+");
            for (int corner = 1; corner < p.length && corner <= 3; corner++) {
                String[] parts = p[corner].split("/");
                int vi = Integer.parseInt(parts[0]) - 1;
                if (vi < 0 || vi * 3 + 2 >= positions.length) {
                    throw new IllegalStateException("Bad OBJ vertex index in " + assetPath);
                }
                data[out++] = positions[vi * 3];
                data[out++] = positions[vi * 3 + 1];
                data[out++] = positions[vi * 3 + 2];

                if (parts.length > 2 && !parts[2].isEmpty()) {
                    int idx = Integer.parseInt(parts[2]) - 1;
                    if (idx >= 0 && idx * 3 + 2 < normals.length) {
                        data[out++] = normals[idx * 3];
                        data[out++] = normals[idx * 3 + 1];
                        data[out++] = normals[idx * 3 + 2];
                    } else {
                        data[out++] = 0.0f;
                        data[out++] = 1.0f;
                        data[out++] = 0.0f;
                    }
                } else {
                    data[out++] = 0.0f;
                    data[out++] = 1.0f;
                    data[out++] = 0.0f;
                }

                if (parts.length > 1 && !parts[1].isEmpty()) {
                    int idx = Integer.parseInt(parts[1]) - 1;
                    if (idx >= 0 && idx * 2 + 1 < uvs.length) {
                        data[out++] = uvs[idx * 2];
                        data[out++] = uvs[idx * 2 + 1];
                    } else {
                        data[out++] = 0.0f;
                        data[out++] = 0.0f;
                    }
                } else {
                    data[out++] = 0.0f;
                    data[out++] = 0.0f;
                }
            }
        }

        FloatBuffer buffer = ByteBuffer.allocateDirect(data.length * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
        buffer.put(data).position(0);

        int[] ids = new int[1];
        GLES30.glGenBuffers(1, ids, 0);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, ids[0]);
        GLES30.glBufferData(
                GLES30.GL_ARRAY_BUFFER, data.length * 4, buffer, GLES30.GL_STATIC_DRAW);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0);

        return new ObjMesh(ids[0], vertexCount, minX, minY, minZ, maxX, maxY, maxZ);
    }

    void release() {
        GLES30.glDeleteBuffers(1, new int[] {vbo}, 0);
    }
}
