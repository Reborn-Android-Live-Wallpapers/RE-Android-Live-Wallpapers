package com.reandroid.wallpaper.layersoflight;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 资源文件、PNG 尺寸与 13 份语言包键的一致性检查。 */
public class LayersOfLightAssetsTest {

    private static final File ROOT = new File("src/main/assets/layersoflight");

    private static final String[] DRAWABLES = {
        "bg.png", "rainbow.png", "rainbow2.png", "rays1.png", "rays2.png", "lightning.png",
    };

    private static final int[][] DRAWABLE_SIZES = {
        {600, 1024},
        {512, 128},
        {512, 128},
        {1112, 400},
        {1112, 400},
        {306, 559},
    };

    private static final String[] LOCALES = {
        "bn", "de", "default", "es", "fr", "hi", "ja", "ko", "pt-rBR", "ru", "zh-rCN", "zh-rHK",
        "zh-rTW",
    };

    @Test
    public void requiredAssetsAndMetadataExist() throws IOException {
        assertTrue(new File(ROOT, "icon.jpg").isFile());
        assertTrue(new File(ROOT, "NOTICE.md").isFile());
        assertTrue(new File(ROOT, "shaders/GLES/layersoflight_sprite_vs.glsl").isFile());
        assertTrue(new File(ROOT, "shaders/GLES/layersoflight_sprite_fs.glsl").isFile());
        assertFalse("particle.png 未被活动场景引用，不应拷入", new File(ROOT, "drawable/particle.png").exists());

        for (String name : DRAWABLES) {
            assertTrue(name + " missing", new File(ROOT, "drawable/" + name).isFile());
        }

        String info = read(new File(ROOT, "info.json"));
        assertTrue(info.contains(
                "\"plugin\": \"com.reandroid.wallpaper.layersoflight.LayersOfLightPlugin\""));
        assertTrue(info.contains(
                "\"pluginVk\": \"com.reandroid.wallpaper.layersoflight.LayersOfLightVKPlugin\""));
        assertTrue(info.contains(
                "\"previewClass\": \"com.reandroid.wallpaper.layersoflight.LayersOfLightGL\""));
        assertTrue(info.contains("\"permissions\": []"));

        String layout = read(new File(ROOT, "layout.json"));
        assertTrue(
                Pattern.compile("\"prefs\"\\s*:\\s*\\[\\s*\\]").matcher(layout).find());
    }

    @Test
    public void drawableDimensionsMatchOriginal() throws IOException {
        for (int i = 0; i < DRAWABLES.length; i++) {
            int[] size = pngSize(new File(ROOT, "drawable/" + DRAWABLES[i]));
            assertEquals(DRAWABLES[i] + " width", DRAWABLE_SIZES[i][0], size[0]);
            assertEquals(DRAWABLES[i] + " height", DRAWABLE_SIZES[i][1], size[1]);
        }
    }

    @Test
    public void languageFilesShareSameKeys() throws IOException {
        Set<String> expected = new LinkedHashSet<>(Arrays.asList("title", "desc"));
        for (String locale : LOCALES) {
            File file = new File(ROOT, "language/" + locale + ".json");
            String json = read(file);
            Set<String> keys = new LinkedHashSet<>();
            Matcher matcher = Pattern.compile("\"([A-Za-z0-9_]+)\"\\s*:").matcher(json);
            while (matcher.find()) {
                keys.add(matcher.group(1));
            }
            assertEquals(locale + " keys", expected, keys);
        }
    }

    private static int[] pngSize(File file) throws IOException {
        try (DataInputStream in = new DataInputStream(new FileInputStream(file))) {
            byte[] signature = new byte[8];
            in.readFully(signature);
            assertEquals((byte) 0x89, signature[0]);
            byte[] header = new byte[8];
            in.readFully(header);
            assertEquals("IHDR", new String(header, 4, 4, StandardCharsets.US_ASCII));
            int width = in.readInt();
            int height = in.readInt();
            return new int[] {width, height};
        }
    }

    private static String read(File file) throws IOException {
        assertTrue(file + " missing", file.isFile());
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }
}
