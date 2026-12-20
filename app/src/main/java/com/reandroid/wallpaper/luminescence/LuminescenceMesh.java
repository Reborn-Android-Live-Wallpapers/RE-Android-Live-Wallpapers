package com.reandroid.wallpaper.luminescence;

/**
 * Parses the four {@code k3d:mesh3D} TML grids and extends them horizontally when the
 * screen aspect needs more world columns than the original mesh spans.
 *
 * <p>Attributes are plain comma/newline separated number lists. Parsing happens once at
 * GL initialization; the renderer never touches the TML text again.
 */
final class LuminescenceMesh {

    static final int VERTEX_COUNT = 960;
    static final int INDEX_COUNT = 1440;
    private static final int POSITION_FLOATS = VERTEX_COUNT * 3;
    private static final int TEX_COORD_FLOATS = VERTEX_COUNT * 2;
    private static final int INTERLEAVED_FLOATS = 8;
    private static final int MAX_COPIES = 8;

    final float[] positions;
    final float[] normals;
    final float[] texCoords;
    final int[] indices;
    final float positionSpanX;
    final float normalSpanX;

    static final class ExtendedMesh {
        final float[] interleaved;
        final short[] indices;

        ExtendedMesh(float[] interleaved, short[] indices) {
            this.interleaved = interleaved;
            this.indices = indices;
        }

        int vertexCount() {
            return interleaved.length / INTERLEAVED_FLOATS;
        }

        int indexCount() {
            return indices.length;
        }
    }

    private LuminescenceMesh(
            float[] positions,
            float[] normals,
            float[] texCoords,
            int[] indices,
            float positionSpanX,
            float normalSpanX) {
        this.positions = positions;
        this.normals = normals;
        this.texCoords = texCoords;
        this.indices = indices;
        this.positionSpanX = positionSpanX;
        this.normalSpanX = normalSpanX;
    }

    static LuminescenceMesh parse(String tml) {
        float[] positions = parseFloats(attribute(tml, "vertices"));
        float[] normals = parseFloats(attribute(tml, "normals"));
        float[] texCoords = parseFloats(attribute(tml, "texCoords"));
        int[] indices = parseInts(attribute(tml, "tris"));
        if (positions.length != POSITION_FLOATS) {
            throw new IllegalArgumentException(
                    "Unexpected vertices count: " + positions.length / 3);
        }
        if (normals.length != POSITION_FLOATS) {
            throw new IllegalArgumentException("Unexpected normals count: " + normals.length / 3);
        }
        if (texCoords.length != TEX_COORD_FLOATS) {
            throw new IllegalArgumentException(
                    "Unexpected texCoords count: " + texCoords.length / 2);
        }
        if (indices.length != INDEX_COUNT) {
            throw new IllegalArgumentException("Unexpected tris count: " + indices.length);
        }

        float minPositionX = Float.MAX_VALUE;
        float maxPositionX = -Float.MAX_VALUE;
        for (int i = 0; i < positions.length; i += 3) {
            minPositionX = Math.min(minPositionX, positions[i]);
            maxPositionX = Math.max(maxPositionX, positions[i]);
        }
        float positionSpanX = maxPositionX - minPositionX;
        float maxNormalX = 0f;
        for (int i = 0; i < normals.length; i += 3) {
            if (normals[i] > maxNormalX) {
                maxNormalX = normals[i];
            }
        }
        float normalSpanX = maxNormalX + 1f;
        return new LuminescenceMesh(
                positions, normals, texCoords, indices, positionSpanX, normalSpanX);
    }

    static int clampCopies(int copies) {
        return Math.max(1, Math.min(copies, MAX_COPIES));
    }

    static ExtendedMesh extend(LuminescenceMesh mesh, int copies) {
        int count = clampCopies(copies);
        int vertexCount = VERTEX_COUNT * count;
        if (vertexCount > Short.MAX_VALUE) {
            throw new IllegalArgumentException("Too many mesh copies: " + count);
        }
        float[] interleaved = new float[vertexCount * INTERLEAVED_FLOATS];
        for (int copy = 0; copy < count; copy++) {
            float positionOffset = copy * mesh.positionSpanX;
            float normalOffset = copy * mesh.normalSpanX;
            for (int v = 0; v < VERTEX_COUNT; v++) {
                int srcPosition = v * 3;
                int srcTexCoord = v * 2;
                int dst = (copy * VERTEX_COUNT + v) * INTERLEAVED_FLOATS;
                interleaved[dst] = mesh.positions[srcPosition] + positionOffset;
                interleaved[dst + 1] = mesh.positions[srcPosition + 1];
                interleaved[dst + 2] = mesh.positions[srcPosition + 2];
                interleaved[dst + 3] = mesh.normals[srcPosition] + normalOffset;
                interleaved[dst + 4] = mesh.normals[srcPosition + 1];
                interleaved[dst + 5] = mesh.normals[srcPosition + 2];
                interleaved[dst + 6] = mesh.texCoords[srcTexCoord];
                interleaved[dst + 7] = mesh.texCoords[srcTexCoord + 1];
            }
        }
        short[] extendedIndices = new short[INDEX_COUNT * count];
        int cursor = 0;
        for (int copy = 0; copy < count; copy++) {
            int base = copy * VERTEX_COUNT;
            for (int i = 0; i < INDEX_COUNT; i++) {
                extendedIndices[cursor++] = (short) (mesh.indices[i] + base);
            }
        }
        return new ExtendedMesh(interleaved, extendedIndices);
    }

    private static String attribute(String xml, String name) {
        String prefix = name + "=\"";
        int start = xml.indexOf(prefix);
        if (start < 0) {
            throw new IllegalArgumentException("Missing mesh attribute: " + name);
        }
        start += prefix.length();
        int end = xml.indexOf('"', start);
        if (end < 0) {
            throw new IllegalArgumentException("Unterminated mesh attribute: " + name);
        }
        return xml.substring(start, end);
    }

    private static float[] parseFloats(String value) {
        String[] tokens = value.trim().split("[,\\s]+");
        float[] result = new float[tokens.length];
        for (int i = 0; i < tokens.length; i++) {
            result[i] = Float.parseFloat(tokens[i]);
        }
        return result;
    }

    private static int[] parseInts(String value) {
        String[] tokens = value.trim().split("[,\\s]+");
        int[] result = new int[tokens.length];
        for (int i = 0; i < tokens.length; i++) {
            result[i] = Integer.parseInt(tokens[i]);
        }
        return result;
    }
}
