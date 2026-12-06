package com.reandroid.utils;

import android.graphics.Color;
import android.opengl.GLES30;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

/**
 * 天空色场（{@code *_sky_*.csv}）：把一片平滑的天空存成少量色值，
 * 载入时重采样成一张 {@value #WIDTH}×{@value #HEIGHT} 的小纹理，靠 GPU 双线性放大铺满屏幕。
 *
 * <p>文件格式：纯 CSV，一行是一个横向采样行，逗号分隔的 0xAARRGGBB 色值，行序从上到下。
 * 每段一个文件（如 {@code grass_sky_night.csv}）；grass 是 64 行 × 24 列，
 * fall 的天空是纯竖直渐变，只有 1 列（64 行 × 1 列），重采样后得到 24 列完全相同的竖直渐变。
 */
public final class SkyField {

    /** 重采样后的小纹理尺寸。 */
    public static final int WIDTH = 24;

    public static final int HEIGHT = 64;

    private SkyField() {}

    /**
     * 从 CSV 文本解析一段天空色场。
     *
     * <p>返回的数组按采样器的习惯以 [列][行] 存放 —— 列对应 u，行对应 v；
     * 与文件里的行方向正好相反，解析时转置一次。
     *
     * @return 每列一个 int[]，行数不齐或没有数据时返回 null
     */
    public static int[][] parseCsv(String text) {
        if (text == null) return null;
        String[] lines = text.split("\r?\n");
        List<int[]> rows = new ArrayList<>();
        int cols = 0;
        for (String rawLine : lines) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] parts = line.split(",");
            if (cols == 0) {
                cols = parts.length;
            } else if (parts.length != cols) {
                return null;
            }
            int[] values = new int[parts.length];
            for (int p = 0; p < parts.length; p++) {
                values[p] = Long.decode(parts[p].trim()).intValue();
            }
            rows.add(values);
        }
        if (rows.isEmpty() || cols == 0) return null;
        int[][] field = new int[cols][rows.size()];
        for (int y = 0; y < rows.size(); y++) {
            int[] row = rows.get(y);
            for (int x = 0; x < cols; x++) {
                field[x][y] = row[x];
            }
        }
        return field;
    }

    /**
     * 把色场重采样成 {@value #WIDTH}×{@value #HEIGHT} 的 0xAARRGGBB 像素数组。
     * 供 Vulkan 路径直接上传像素用。
     */
    public static int[] toArgb(int[][] fieldColors) {
        if (fieldColors == null || fieldColors.length == 0 || fieldColors[0].length == 0)
            return null;

        int[] argb = new int[WIDTH * HEIGHT];
        for (int y = 0; y < HEIGHT; y++) {
            float v = y / (float) (HEIGHT - 1);
            for (int x = 0; x < WIDTH; x++) {
                float u = x / (float) (WIDTH - 1);
                argb[y * WIDTH + x] = sample(fieldColors, u, v);
            }
        }
        return argb;
    }

    /**
     * 把色场重采样成 {@value #WIDTH}×{@value #HEIGHT} 的 RGBA 纹理。
     *
     * @param repeatS 横向是否 GL_REPEAT（纵向恒为 CLAMP_TO_EDGE）
     * @return GL 纹理名；色场为空时返回 0
     */
    public static int createTexture(int[][] fieldColors, boolean repeatS) {
        if (fieldColors == null || fieldColors.length == 0 || fieldColors[0].length == 0) return 0;

        byte[] rgba = new byte[WIDTH * HEIGHT * 4];
        for (int y = 0; y < HEIGHT; y++) {
            float v = y / (float) (HEIGHT - 1);
            for (int x = 0; x < WIDTH; x++) {
                float u = x / (float) (WIDTH - 1);
                int c = sample(fieldColors, u, v);
                int idx = (y * WIDTH + x) * 4;
                rgba[idx] = (byte) Color.red(c);
                rgba[idx + 1] = (byte) Color.green(c);
                rgba[idx + 2] = (byte) Color.blue(c);
                rgba[idx + 3] = (byte) Color.alpha(c);
            }
        }

        int[] tex = new int[1];
        GLES30.glGenTextures(1, tex, 0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex[0]);
        GLES30.glTexParameteri(
                GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(
                GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(
                GLES30.GL_TEXTURE_2D,
                GLES30.GL_TEXTURE_WRAP_S,
                repeatS ? GLES30.GL_REPEAT : GLES30.GL_CLAMP_TO_EDGE);
        GLES30.glTexParameteri(
                GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
        ByteBuffer buf = ByteBuffer.allocateDirect(rgba.length).order(ByteOrder.nativeOrder());
        buf.put(rgba).position(0);
        GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D,
                0,
                GLES30.GL_RGBA,
                WIDTH,
                HEIGHT,
                0,
                GLES30.GL_RGBA,
                GLES30.GL_UNSIGNED_BYTE,
                buf);
        return tex[0];
    }

    /** 在 u,v ∈ [0,1] 处对色场做双线性采样，返回 0xAARRGGBB。 */
    private static int sample(int[][] fieldColors, float u, float v) {
        final int cols = fieldColors.length;
        final int rows = fieldColors[0].length;

        float srcY = v * (rows - 1);
        int y0 = MathUtils.clamp((int) Math.floor(srcY), 0, rows - 1);
        int y1 = Math.min(rows - 1, y0 + 1);
        float ty = srcY - y0;

        float srcX = u * (cols - 1);
        int x0 = MathUtils.clamp((int) Math.floor(srcX), 0, cols - 1);
        int x1 = Math.min(cols - 1, x0 + 1);
        float tx = srcX - x0;

        int c00 = fieldColors[x0][y0], c10 = fieldColors[x1][y0];
        int c01 = fieldColors[x0][y1], c11 = fieldColors[x1][y1];

        int r = channel(c00, c10, c01, c11, tx, ty, 16);
        int g = channel(c00, c10, c01, c11, tx, ty, 8);
        int b = channel(c00, c10, c01, c11, tx, ty, 0);
        int a = channel(c00, c10, c01, c11, tx, ty, 24);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static int channel(int c00, int c10, int c01, int c11, float tx, float ty, int shift) {
        float top = MathUtils.lerp((c00 >> shift) & 0xFF, (c10 >> shift) & 0xFF, tx);
        float bottom = MathUtils.lerp((c01 >> shift) & 0xFF, (c11 >> shift) & 0xFF, tx);
        return Math.round(MathUtils.lerp(top, bottom, ty));
    }
}
