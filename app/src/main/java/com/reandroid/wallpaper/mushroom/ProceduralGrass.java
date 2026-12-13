package com.reandroid.wallpaper.mushroom;

import android.content.Context;
import android.graphics.Bitmap;
import android.opengl.GLES30;

import com.reandroid.utils.AssetLoader;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;

/**
 * Optional full-ground stylized grass, drawn with instancing.
 *
 * <p>Blades are rooted on the actual floor triangles, so the lawn follows the
 * ground's hills and stops at its rim instead of spilling into the water.
 * A tiny 8-vertex strip is instanced for every root; the vertex shader bends
 * it into a three-segment curve, picks one of two crossed planes, applies the
 * wind, fake ambient occlusion and half-Lambert lighting. Root colour is
 * sampled from the floor texture so the grass does not look like a separate
 * green layer. Keeping only per-instance data (14 floats) is what allows tens
 * of thousands of blades without a huge vertex buffer.
 */
final class ProceduralGrass {

    static final int BLADE_COUNT = 40000;
    static final int FLOATS_PER_INSTANCE = 14;

    final int instanceVbo;
    final int baseVbo;
    final int ibo;
    final int instanceCount;

    private ProceduralGrass(int instanceVbo, int baseVbo, int ibo, int instanceCount) {
        this.instanceVbo = instanceVbo;
        this.baseVbo = baseVbo;
        this.ibo = ibo;
        this.instanceCount = instanceCount;
    }

    static ProceduralGrass create(Context context) {
        Floor floor = loadFloor(context);
        int[] ground = loadGroundPixels(context);

        float[] data = new float[BLADE_COUNT * FLOATS_PER_INSTANCE];
        int out = 0;
        long state = 0x5EEDBEEFL;
        for (int blade = 0; blade < BLADE_COUNT; blade++) {
            SurfacePoint point = sampleRoot(floor, state);
            state = point.state;

            float density = patchDensity(point.x, point.z);
            float radius = (float) Math.sqrt(point.x * point.x + point.z * point.z) / 4.6f;
            state = next(state);
            float height = (0.065f + uniform(state) * 0.185f)
                    * (0.82f + 0.30f * density)
                    * (1.0f - 0.35f * smoothstep(0.78f, 1.0f, radius));
            state = next(state);
            float width = 0.020f + uniform(state) * 0.020f;
            state = next(state);
            float yaw = uniform(state) * (float) (Math.PI * 2.0);
            state = next(state);
            float bend = 0.025f + uniform(state) * 0.075f;
            state = next(state);
            float shade = 0.80f + uniform(state) * 0.40f;
            state = next(state);
            float phase = uniform(state) * (float) (Math.PI * 2.0);

            float groundR = 0.0f;
            float groundG = 0.0f;
            float groundB = 0.0f;
            if (ground != null) {
                int rgb = sampleGround(ground, point.u, point.v);
                groundR = ((rgb >> 16) & 0xFF) / 255.0f;
                groundG = ((rgb >> 8) & 0xFF) / 255.0f;
                groundB = (rgb & 0xFF) / 255.0f;
            }

            float baseR = mix(0.10f * shade, groundR * 0.55f, 0.38f);
            float baseG = mix(0.26f * shade, groundG * 0.55f, 0.38f);
            float baseB = mix(0.05f * shade, groundB * 0.55f, 0.38f);
            float tipR = mix(0.30f * shade, groundR * 0.80f, 0.15f);
            float tipG = mix(0.58f * shade, groundG * 0.80f, 0.15f) + 0.02f;
            float tipB = mix(0.12f * shade, groundB * 0.80f, 0.15f);

            data[out++] = point.x;
            data[out++] = point.y;
            data[out++] = point.z;
            data[out++] = yaw;
            data[out++] = height;
            data[out++] = width;
            data[out++] = bend;
            data[out++] = phase;
            data[out++] = baseR;
            data[out++] = baseG;
            data[out++] = baseB;
            data[out++] = tipR;
            data[out++] = tipG;
            data[out++] = tipB;
        }

        FloatBuffer instanceBuffer = ByteBuffer.allocateDirect(data.length * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
        instanceBuffer.put(data).position(0);

        float[] base = {
            -1.0f,
            0.0f,
            1.0f,
            0.0f,
            -1.0f,
            1.0f / 3.0f,
            1.0f,
            1.0f / 3.0f,
            -1.0f,
            2.0f / 3.0f,
            1.0f,
            2.0f / 3.0f,
            -1.0f,
            1.0f,
            1.0f,
            1.0f,
        };
        short[] indices = {
            0, 1, 2, 1, 3, 2,
            2, 3, 4, 3, 5, 4,
            4, 5, 6, 5, 7, 6,
        };
        FloatBuffer baseBuffer = ByteBuffer.allocateDirect(base.length * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer();
        baseBuffer.put(base).position(0);
        ShortBuffer indexBuffer = ByteBuffer.allocateDirect(indices.length * 2)
                .order(ByteOrder.nativeOrder())
                .asShortBuffer();
        indexBuffer.put(indices).position(0);

        int[] ids = new int[3];
        GLES30.glGenBuffers(3, ids, 0);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, ids[0]);
        GLES30.glBufferData(
                GLES30.GL_ARRAY_BUFFER, data.length * 4, instanceBuffer, GLES30.GL_STATIC_DRAW);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, ids[1]);
        GLES30.glBufferData(
                GLES30.GL_ARRAY_BUFFER, base.length * 4, baseBuffer, GLES30.GL_STATIC_DRAW);
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ids[2]);
        GLES30.glBufferData(
                GLES30.GL_ELEMENT_ARRAY_BUFFER,
                indices.length * 2,
                indexBuffer,
                GLES30.GL_STATIC_DRAW);
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0);
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0);

        return new ProceduralGrass(ids[0], ids[1], ids[2], BLADE_COUNT);
    }

    /** Interpolated point on an upward floor triangle, plus its texture coordinates. */
    private static final class SurfacePoint {
        float x;
        float y;
        float z;
        float u;
        float v;
        long state;
    }

    private static SurfacePoint sampleRoot(Floor floor, long state) {
        state = next(state);
        float pick = (state >>> 40) / (float) (1 << 24) * floor.totalArea;
        int tri = findTriangle(floor.cumulativeArea, pick);
        int ia = floor.triangleVertices[tri * 3] * 3;
        int ib = floor.triangleVertices[tri * 3 + 1] * 3;
        int ic = floor.triangleVertices[tri * 3 + 2] * 3;

        state = next(state);
        float r1 = (float) Math.sqrt((state >>> 40) / (float) (1 << 24));
        state = next(state);
        float r2 = (state >>> 40) / (float) (1 << 24);
        float wa = 1.0f - r1;
        float wb = r1 * (1.0f - r2);
        float wc = r1 * r2;

        SurfacePoint p = new SurfacePoint();
        p.state = state;
        p.x = floor.vertices[ia] * wa + floor.vertices[ib] * wb + floor.vertices[ic] * wc;
        p.y = floor.vertices[ia + 1] * wa
                + floor.vertices[ib + 1] * wb
                + floor.vertices[ic + 1] * wc;
        p.z = floor.vertices[ia + 2] * wa
                + floor.vertices[ib + 2] * wb
                + floor.vertices[ic + 2] * wc;

        int ta = floor.triangleUvs[tri * 3] * 2;
        int tb = floor.triangleUvs[tri * 3 + 1] * 2;
        int tc = floor.triangleUvs[tri * 3 + 2] * 2;
        p.u = floor.uvs[ta] * wa + floor.uvs[tb] * wb + floor.uvs[tc] * wc;
        p.v = floor.uvs[ta + 1] * wa + floor.uvs[tb + 1] * wb + floor.uvs[tc + 1] * wc;
        return p;
    }

    private static float patchDensity(float x, float z) {
        float n = 0.5f
                + 0.22f * (float) Math.sin(x * 0.82f + z * 0.61f)
                + 0.16f * (float) Math.sin(x * 1.73f - z * 1.21f + 1.3f)
                + 0.12f * (float) Math.sin(x * 0.37f + z * 0.49f + 2.2f);
        n = clamp(n, 0.0f, 1.0f);
        float radius = (float) Math.sqrt(x * x + z * z) / 4.6f;
        float edge = 1.0f - 0.45f * clamp(radius, 0.0f, 1.0f);
        return clamp((0.50f + 0.50f * n) * edge, 0.08f, 1.0f);
    }

    private static final class Floor {
        float[] vertices;
        float[] uvs;
        int[] triangleVertices;
        int[] triangleUvs;
        float[] cumulativeArea;
        float totalArea;
    }

    private static Floor loadFloor(Context context) {
        String text = AssetLoader.readText(context, "mushroom/data/mushroom_floor.obj");
        String[] lines = text.split("\n");
        int vertexLines = 0;
        int uvLines = 0;
        int faceLines = 0;
        for (String raw : lines) {
            String line = raw.trim();
            if (line.startsWith("v ")) vertexLines++;
            else if (line.startsWith("vt ")) uvLines++;
            else if (line.startsWith("f ")) faceLines++;
        }
        Floor floor = new Floor();
        floor.vertices = new float[vertexLines * 3];
        floor.uvs = new float[uvLines * 2];
        floor.triangleVertices = new int[faceLines * 3];
        floor.triangleUvs = new int[faceLines * 3];
        int vi = 0;
        int ti = 0;
        int fi = 0;
        for (String raw : lines) {
            String line = raw.trim();
            if (line.startsWith("v ")) {
                String[] p = line.split("\\s+");
                floor.vertices[vi++] = Float.parseFloat(p[1]);
                floor.vertices[vi++] = Float.parseFloat(p[2]);
                floor.vertices[vi++] = Float.parseFloat(p[3]);
            } else if (line.startsWith("vt ")) {
                String[] p = line.split("\\s+");
                floor.uvs[ti++] = Float.parseFloat(p[1]);
                floor.uvs[ti++] = Float.parseFloat(p[2]);
            } else if (line.startsWith("f ")) {
                String[] p = line.split("\\s+");
                for (int i = 1; i <= 3 && i < p.length; i++) {
                    String[] bits = p[i].split("/");
                    floor.triangleVertices[fi] = Integer.parseInt(bits[0]) - 1;
                    floor.triangleUvs[fi] = bits.length > 1 && !bits[1].isEmpty()
                            ? Integer.parseInt(bits[1]) - 1
                            : 0;
                    fi++;
                }
            }
        }

        int triangleCount = faceLines;
        floor.cumulativeArea = new float[triangleCount];
        float total = 0.0f;
        for (int i = 0; i < triangleCount; i++) {
            int a = floor.triangleVertices[i * 3] * 3;
            int b = floor.triangleVertices[i * 3 + 1] * 3;
            int c = floor.triangleVertices[i * 3 + 2] * 3;
            float abx = floor.vertices[b] - floor.vertices[a];
            float aby = floor.vertices[b + 1] - floor.vertices[a + 1];
            float abz = floor.vertices[b + 2] - floor.vertices[a + 2];
            float acx = floor.vertices[c] - floor.vertices[a];
            float acy = floor.vertices[c + 1] - floor.vertices[a + 1];
            float acz = floor.vertices[c + 2] - floor.vertices[a + 2];
            float nx = aby * acz - abz * acy;
            float ny = abz * acx - abx * acz;
            float nz = abx * acy - aby * acx;
            float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            // Compare the normalised Y component: small centre triangles have
            // a small unnormalised cross product but are still upward-facing.
            if (length > 1.0e-6f && ny / length > 0.3f) {
                total += 0.5f * length;
            }
            floor.cumulativeArea[i] = total;
        }
        floor.totalArea = total;
        if (total <= 0.0f) {
            throw new IllegalStateException("floor.obj has no upward-facing surface");
        }
        return floor;
    }

    private static int[] loadGroundPixels(Context context) {
        Bitmap bitmap;
        try {
            bitmap = AssetLoader.decodeBitmap(context, "mushroom/drawable/mushroom_floor.jpg");
        } catch (Exception e) {
            return null;
        }
        if (bitmap == null) return null;
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        int[] pixels = new int[width * height];
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height);
        bitmap.recycle();
        int[] result = new int[pixels.length + 2];
        result[0] = width;
        result[1] = height;
        System.arraycopy(pixels, 0, result, 2, pixels.length);
        return result;
    }

    private static int sampleGround(int[] ground, float u, float v) {
        int width = ground[0];
        int height = ground[1];
        u = u - (float) Math.floor(u);
        v = v - (float) Math.floor(v);
        int x = (int) (u * (width - 1));
        int y = (int) ((1.0f - v) * (height - 1));
        return ground[2 + y * width + x];
    }

    private static long next(long state) {
        return state * 6364136223846793005L + 1442695040888963407L;
    }

    private static float uniform(long state) {
        return (state >>> 40) / (float) (1 << 24);
    }

    private static int findTriangle(float[] cumulativeArea, float pick) {
        int lo = 0;
        int hi = cumulativeArea.length - 1;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (cumulativeArea[mid] < pick) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    private static float mix(float a, float b, float t) {
        return a * (1.0f - t) + b * t;
    }

    private static float smoothstep(float edge0, float edge1, float x) {
        float t = clamp((x - edge0) / (edge1 - edge0), 0.0f, 1.0f);
        return t * t * (3.0f - 2.0f * t);
    }

    private static float clamp(float v, float min, float max) {
        return v < min ? min : (v > max ? max : v);
    }

    void release() {
        GLES30.glDeleteBuffers(3, new int[] {instanceVbo, baseVbo, ibo}, 0);
    }
}
