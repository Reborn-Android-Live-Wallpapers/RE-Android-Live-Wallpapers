package com.reandroid.wallpaper.spark;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/** 资源文件、PNG 尺寸、图集帧内容、着色器与 13 份语言包的一致性检查。 */
public class SparkAssetsTest {

    private static final File ROOT = new File("src/main/assets/spark");

    private static final File DRAWABLE = new File(ROOT, "drawable");

    private static final File SHADER_DIR = new File(ROOT, "shaders/GLES");

    private static final String[] LANGUAGES = {
        "bn", "de", "default", "es", "fr", "hi", "ja", "ko", "pt-rBR", "ru", "zh-rCN", "zh-rHK",
        "zh-rTW",
    };

    @Test
    public void requiredAssetsAndMetadataExist() throws IOException {
        assertTrue(new File(ROOT, "icon.jpg").isFile());
        assertTrue(new File(ROOT, "NOTICE.md").isFile());
        assertTrue(new File(ROOT, "info.json").isFile());
        assertTrue(new File(ROOT, "layout.json").isFile());

        String[] shaders = {
            "spark_ripple_vs.glsl",
            "spark_ripple_fs.glsl",
            "spark_sprite_vs.glsl",
            "spark_sprite_fs.glsl",
        };
        for (String name : shaders) {
            assertTrue(name + " missing", new File(SHADER_DIR, name).isFile());
        }

        assertTrue(new File(DRAWABLE, "bg2.png").isFile());
        assertTrue(new File(DRAWABLE, "explosion_big.png").isFile());
        assertTrue(new File(DRAWABLE, "line_sheet.png").isFile());
        for (int n = 1; n <= 66; n++) {
            assertTrue(
                    "linespark1_" + n + ".png missing",
                    new File(DRAWABLE, "linespark1_" + n + ".png").isFile());
        }

        String info = read(new File(ROOT, "info.json"));
        assertTrue(info.contains("\"plugin\": \"com.reandroid.wallpaper.spark.SparkPlugin\""));
        assertTrue(info.contains("\"previewClass\": \"com.reandroid.wallpaper.spark.SparkGL\""));
        assertTrue(info.contains("\"permissions\": []"));
        assertTrue(info.contains("\"pluginVk\": \"com.reandroid.wallpaper.spark.SparkVKPlugin\""));

        String layout = read(new File(ROOT, "layout.json"));
        assertTrue(
                Pattern.compile("\"prefs\"\\s*:\\s*\\[\\s*\\]").matcher(layout).find());

        String notice = read(new File(ROOT, "NOTICE.md"));
        assertTrue(notice.contains("TAT"));
        assertTrue(notice.contains("Samsung"));
        assertTrue(notice.contains("Apache-2.0"));
    }

    @Test
    public void drawableDimensionsMatchOriginal() throws IOException {
        assertPngSize(new File(DRAWABLE, "bg2.png"), 6, 5);
        assertPngSize(new File(DRAWABLE, "explosion_big.png"), 840, 840);
        assertPngSize(new File(DRAWABLE, "line_sheet.png"), 352, 3072);
        for (int n = 1; n <= 66; n++) {
            assertPngSize(new File(DRAWABLE, "linespark1_" + n + ".png"), 32, 512);
        }
    }

    @Test
    public void lineAtlasTilesMatchSourceFrames() throws IOException {
        PngImage atlas = decodeRgba8(new File(DRAWABLE, "line_sheet.png"));
        assertEquals(352, atlas.width);
        assertEquals(3072, atlas.height);
        assertEquals(32 * 11, atlas.width);
        assertEquals(512 * 6, atlas.height);
        for (int n = 1; n <= 66; n++) {
            int col = (n - 1) % 11;
            int row = (n - 1) / 11;
            PngImage frame = decodeRgba8(new File(DRAWABLE, "linespark1_" + n + ".png"));
            assertEquals(32, frame.width);
            assertEquals(512, frame.height);
            assertTileEquals(n, atlas, col * 32, row * 512, frame);
        }
    }

    @Test
    public void languageFilesShareSameKeys() throws IOException {
        Pattern keyPattern = Pattern.compile("\"([A-Za-z0-9_]+)\"\\s*:");
        Set<String> expected = new TreeSet<>(Arrays.asList("desc", "title"));
        for (String language : LANGUAGES) {
            String json = read(new File(ROOT, "language/" + language + ".json"));
            Set<String> keys = new HashSet<>();
            Matcher matcher = keyPattern.matcher(json);
            while (matcher.find()) {
                keys.add(matcher.group(1));
            }
            assertEquals(language + ".json keys", expected, keys);
        }
        String english = read(new File(ROOT, "language/default.json"));
        assertTrue(english.contains("\"title\": \"Sparks\""));
        assertTrue(english.contains("Trails of light flow on moving curves. "
                + "Dazzling spark is generated when the lights cross each other."));
    }

    @Test
    public void shadersAreGles3FilesInGlesDir() throws IOException {
        String rippleVs = read(new File(SHADER_DIR, "spark_ripple_vs.glsl"));
        String rippleFs = read(new File(SHADER_DIR, "spark_ripple_fs.glsl"));
        String spriteVs = read(new File(SHADER_DIR, "spark_sprite_vs.glsl"));
        String spriteFs = read(new File(SHADER_DIR, "spark_sprite_fs.glsl"));

        String[] all = {rippleVs, rippleFs, spriteVs, spriteFs};
        for (String source : all) {
            assertTrue("shader 必须以 #version 300 es 开头", source.startsWith("#version 300 es"));
        }

        assertTrue(rippleVs.contains("uniform highp mat4 uMVP;"));
        assertTrue(rippleVs.contains("uniform highp float uClock;"));
        assertTrue(rippleVs.contains("uniform highp vec4 uObjectColor;"));
        assertTrue(rippleVs.contains("float clockShift = uObjectColor.r * 6.28;"));
        assertTrue(rippleVs.contains("float freq = uObjectColor.b * 255.0;"));
        assertTrue(rippleVs.contains("60.0 * sin((uClock + clockShift + aUV.y) * freq)"));
        assertTrue(rippleVs.contains("uUvRect.xy + aUV * uUvRect.zw"));

        assertTrue(rippleFs.contains("uniform sampler2D uTex;"));
        assertTrue(rippleFs.contains("texture(uTex, vUV)"));
        assertTrue(rippleFs.contains("vec4(surfaceColorA.rgb, surfaceColorA.a * uObjectColor.g"));

        assertTrue(spriteVs.contains("uniform highp mat4 uMVP;"));
        assertTrue(spriteVs.contains("in vec2 aPos;"));
        assertTrue(spriteVs.contains("in vec2 aUV;"));
        assertTrue(spriteFs.contains("uniform sampler2D uTex;"));
        assertTrue(spriteFs.contains("texture(uTex, vUV) * uColor"));
    }

    @Test
    public void glslIsNotEmbeddedInJava() throws IOException {
        File javaDir = new File("src/main/java/com/reandroid/wallpaper/spark");
        for (String name : new String[] {"SparkGL.java", "SparkScene.java"}) {
            String source = read(new File(javaDir, name));
            assertFalse(name + " 不应内嵌 GLSL", source.contains("#version"));
            assertFalse(name + " 不应内嵌 GLSL", source.contains("gl_FragColor"));
        }
    }

    private static void assertTileEquals(
            int frameNumber, PngImage atlas, int offsetX, int offsetY, PngImage tile) {
        for (int y = 0; y < tile.height; y++) {
            for (int x = 0; x < tile.width; x++) {
                int atlasIndex = ((offsetY + y) * atlas.width + (offsetX + x)) * 4;
                int tileIndex = (y * tile.width + x) * 4;
                for (int channel = 0; channel < 4; channel++) {
                    if (atlas.rgba[atlasIndex + channel] != tile.rgba[tileIndex + channel]) {
                        throw new AssertionError(
                                "frame " + frameNumber + " mismatch at (" + x + "," + y + ")");
                    }
                }
            }
        }
    }

    private static void assertPngSize(File file, int width, int height) throws IOException {
        try (DataInputStream in = new DataInputStream(new FileInputStream(file))) {
            byte[] signature = new byte[8];
            in.readFully(signature);
            assertEquals((byte) 0x89, signature[0]);
            byte[] header = new byte[8];
            in.readFully(header);
            assertEquals("IHDR", new String(header, 4, 4, StandardCharsets.US_ASCII));
            assertEquals(file.getName() + " width", width, in.readInt());
            assertEquals(file.getName() + " height", height, in.readInt());
        }
    }

    private static final class PngImage {
        final int width;
        final int height;
        final byte[] rgba;

        PngImage(int width, int height, byte[] rgba) {
            this.width = width;
            this.height = height;
            this.rgba = rgba;
        }
    }

    /** 仅支持 8 位 RGBA、非隔行的 PNG（本壁纸的图集与帧素材都是这种格式）。 */
    private static PngImage decodeRgba8(File file) throws IOException {
        byte[] png = Files.readAllBytes(file.toPath());
        assertTrue("not png", png.length > 33);
        int position = 8;
        int width = 0;
        int height = 0;
        ByteArrayOutputStream idat = new ByteArrayOutputStream();
        while (position + 8 <= png.length) {
            int length = readInt(png, position);
            position += 4;
            String type = new String(png, position, 4, StandardCharsets.US_ASCII);
            position += 4;
            if ("IHDR".equals(type)) {
                width = readInt(png, position);
                height = readInt(png, position + 4);
                int bitDepth = png[position + 8] & 0xFF;
                int colorType = png[position + 9] & 0xFF;
                int interlace = png[position + 12] & 0xFF;
                assertEquals("bit depth", 8, bitDepth);
                assertEquals("color type", 6, colorType);
                assertEquals("interlace", 0, interlace);
            } else if ("IDAT".equals(type)) {
                idat.write(png, position, length);
            }
            position += length + 4; // skip CRC
        }
        assertTrue("missing IHDR", width > 0 && height > 0);

        byte[] compressed = idat.toByteArray();
        int rowBytes = width * 4;
        byte[] raw = new byte[(rowBytes + 1) * height];
        Inflater inflater = new Inflater();
        inflater.setInput(compressed);
        int filled = 0;
        try {
            while (filled < raw.length) {
                int count = inflater.inflate(raw, filled, raw.length - filled);
                if (count == 0) {
                    if (inflater.finished()) {
                        break;
                    }
                    throw new IOException("inflate stalled: " + file);
                }
                filled += count;
            }
        } catch (DataFormatException e) {
            throw new IOException("bad png data: " + file, e);
        } finally {
            inflater.end();
        }
        assertEquals("inflated size", raw.length, filled);

        byte[] previous = new byte[rowBytes];
        byte[] current = new byte[rowBytes];
        byte[] rgba = new byte[rowBytes * height];
        for (int y = 0; y < height; y++) {
            int base = y * (rowBytes + 1);
            int filter = raw[base] & 0xFF;
            System.arraycopy(raw, base + 1, current, 0, rowBytes);
            unfilter(filter, current, previous, rowBytes);
            System.arraycopy(current, 0, rgba, y * rowBytes, rowBytes);
            byte[] swap = previous;
            previous = current;
            current = swap;
        }
        return new PngImage(width, height, rgba);
    }

    private static void unfilter(int filter, byte[] row, byte[] previous, int length)
            throws IOException {
        for (int x = 0; x < length; x++) {
            int left = x >= 4 ? row[x - 4] & 0xFF : 0;
            int up = previous[x] & 0xFF;
            int upLeft = x >= 4 ? previous[x - 4] & 0xFF : 0;
            int add;
            switch (filter) {
                case 0:
                    add = 0;
                    break;
                case 1:
                    add = left;
                    break;
                case 2:
                    add = up;
                    break;
                case 3:
                    add = (left + up) >> 1;
                    break;
                case 4:
                    add = paeth(left, up, upLeft);
                    break;
                default:
                    throw new IOException("unsupported PNG filter " + filter);
            }
            row[x] = (byte) ((row[x] & 0xFF) + add);
        }
    }

    private static int paeth(int a, int b, int c) {
        int p = a + b - c;
        int pa = Math.abs(p - a);
        int pb = Math.abs(p - b);
        int pc = Math.abs(p - c);
        if (pa <= pb && pa <= pc) {
            return a;
        }
        if (pb <= pc) {
            return b;
        }
        return c;
    }

    private static int readInt(byte[] data, int offset) {
        return ((data[offset] & 0xFF) << 24)
                | ((data[offset + 1] & 0xFF) << 16)
                | ((data[offset + 2] & 0xFF) << 8)
                | (data[offset + 3] & 0xFF);
    }

    private static String read(File file) throws IOException {
        assertTrue(file + " missing", file.isFile());
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }
}
