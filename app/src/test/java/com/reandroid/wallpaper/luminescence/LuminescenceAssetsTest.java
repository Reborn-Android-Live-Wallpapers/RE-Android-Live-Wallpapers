package com.reandroid.wallpaper.luminescence;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** 网格 TML 解析、着色器 uniform 与语言包的对表。 */
public class LuminescenceAssetsTest {

    private static final String ASSET_RELATIVE = "app/src/main/assets/luminescence";

    private static File asset(String relative) {
        File dir = new File("").getAbsoluteFile();
        while (dir != null) {
            File candidate = new File(dir, ASSET_RELATIVE + "/" + relative);
            if (candidate.isFile()) {
                return candidate;
            }
            dir = dir.getParentFile();
        }
        throw new IllegalStateException("找不到素材 " + ASSET_RELATIVE + "/" + relative);
    }

    private static String read(File file) throws IOException {
        assertTrue(file + " 不存在", file.isFile());
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static float min(float[] values, int offset, int step) {
        float result = Float.MAX_VALUE;
        for (int i = offset; i < values.length; i += step) {
            result = Math.min(result, values[i]);
        }
        return result;
    }

    private static float max(float[] values, int offset, int step) {
        float result = -Float.MAX_VALUE;
        for (int i = offset; i < values.length; i += step) {
            result = Math.max(result, values[i]);
        }
        return result;
    }

    @Test
    public void allFourMeshesParseWithExpectedCounts() throws IOException {
        String[] names = {
            "grids_portrait.tml", "grids_portrait2.tml",
            "grids_landscape.tml", "grids_landscape2.tml",
        };
        for (String name : names) {
            LuminescenceMesh mesh = LuminescenceMesh.parse(read(asset("data/" + name)));
            assertEquals(name + " positions", 960 * 3, mesh.positions.length);
            assertEquals(name + " normals", 960 * 3, mesh.normals.length);
            assertEquals(name + " texCoords", 960 * 2, mesh.texCoords.length);
            assertEquals(name + " tris", 480 * 3, mesh.indices.length);
            for (int index : mesh.indices) {
                assertTrue(name + " index " + index, index >= 0 && index < 960);
            }
        }
    }

    @Test
    public void meshRangesMatchTheOriginalGrids() throws IOException {
        LuminescenceMesh portraitTop =
                LuminescenceMesh.parse(read(asset("data/grids_portrait.tml")));
        assertEquals(0f, min(portraitTop.positions, 0, 3), 1e-4f);
        assertEquals(24f, max(portraitTop.positions, 0, 3), 1e-4f);
        assertEquals(0f, min(portraitTop.positions, 1, 3), 1e-4f);
        assertEquals(10f, max(portraitTop.positions, 1, 3), 1e-4f);
        assertEquals(47f, max(portraitTop.normals, 0, 3), 1e-4f);
        assertEquals(19f, max(portraitTop.normals, 1, 3), 1e-4f);
        assertEquals(24f, portraitTop.positionSpanX, 1e-4f);
        assertEquals(48f, portraitTop.normalSpanX, 1e-4f);

        LuminescenceMesh portraitBottom =
                LuminescenceMesh.parse(read(asset("data/grids_portrait2.tml")));
        assertEquals(10f, min(portraitBottom.positions, 1, 3), 1e-4f);
        assertEquals(20f, max(portraitBottom.positions, 1, 3), 1e-4f);
        assertEquals(20f, min(portraitBottom.normals, 1, 3), 1e-4f);
        assertEquals(39f, max(portraitBottom.normals, 1, 3), 1e-4f);

        LuminescenceMesh landscapeTop =
                LuminescenceMesh.parse(read(asset("data/grids_landscape.tml")));
        assertEquals(40f, max(landscapeTop.positions, 0, 3), 1e-4f);
        assertEquals(6f, max(landscapeTop.positions, 1, 3), 1e-4f);
        assertEquals(79f, max(landscapeTop.normals, 0, 3), 1e-4f);
        assertEquals(11f, max(landscapeTop.normals, 1, 3), 1e-4f);
        assertEquals(40f, landscapeTop.positionSpanX, 1e-4f);
        assertEquals(80f, landscapeTop.normalSpanX, 1e-4f);

        LuminescenceMesh landscapeBottom =
                LuminescenceMesh.parse(read(asset("data/grids_landscape2.tml")));
        assertEquals(12f, max(landscapeBottom.positions, 1, 3), 1e-4f);
        assertEquals(12f, min(landscapeBottom.normals, 1, 3), 1e-4f);
        assertEquals(23f, max(landscapeBottom.normals, 1, 3), 1e-4f);
    }

    @Test
    public void extendingMeshTilesPositionsNormalsAndIndices() throws IOException {
        LuminescenceMesh mesh = LuminescenceMesh.parse(read(asset("data/grids_portrait.tml")));
        LuminescenceMesh.ExtendedMesh extended = LuminescenceMesh.extend(mesh, 2);
        assertEquals(1920, extended.vertexCount());
        assertEquals(2880, extended.indexCount());
        // First vertex of the second copy is shifted by one position span / normal span.
        assertEquals(0f, extended.interleaved[0], 1e-4f);
        assertEquals(0f, extended.interleaved[3], 1e-4f);
        int second = 960 * 8;
        assertEquals(24f, extended.interleaved[second], 1e-4f);
        assertEquals(48f, extended.interleaved[second + 3], 1e-4f);
        assertEquals(mesh.positions[1], extended.interleaved[second + 1], 1e-4f);
        assertEquals(mesh.texCoords[0], extended.interleaved[second + 6], 1e-4f);
        assertEquals(mesh.indices[0], extended.indices[0]);
        assertEquals(mesh.indices[0] + 960, extended.indices[1440]);
        for (short index : extended.indices) {
            int unsigned = index & 0xFFFF;
            assertTrue("extended index " + unsigned, unsigned >= 0 && unsigned < 1920);
        }
    }

    @Test
    public void shadersDeclareTheUniformsTheRendererBinds() throws IOException {
        String meshVs = read(asset("shaders/GLES/luminescence_mesh_vs.glsl"));
        String meshFs = read(asset("shaders/GLES/luminescence_mesh_fs.glsl"));
        String spriteVs = read(asset("shaders/GLES/luminescence_sprite_vs.glsl"));
        String spriteFs = read(asset("shaders/GLES/luminescence_sprite_fs.glsl"));

        for (String shader : new String[] {meshVs, meshFs, spriteVs, spriteFs}) {
            assertTrue(shader.startsWith("#version 300 es"));
            assertFalse(shader.contains("texture2D"));
            assertFalse(shader.contains("gl_FragColor"));
        }
        String[] meshVsUniforms = {
            "heightmap",
            "offsetX",
            "offsetY",
            "offsetZ",
            "effectOn",
            "uHUnits",
            "uVUnits",
            "uScrollShift",
        };
        for (String uniform : meshVsUniforms) {
            assertTrue(
                    "mesh VS missing " + uniform,
                    meshVs.contains("uniform ") && meshVs.contains(" " + uniform + ";"));
        }
        assertTrue(meshFs.contains(" k_Image;"));
        assertTrue(meshFs.contains(" reflectionMap;"));
        assertTrue(spriteVs.contains(" uViewport;"));
        assertTrue(spriteVs.contains(" uRect;"));
        assertTrue(spriteFs.contains(" uTexture;"));
        assertTrue(spriteFs.contains(" uColor;"));
        assertTrue(meshVs.contains("2.0 * uHUnits - 1.0"));
        assertTrue(meshVs.contains("2.0 * uVUnits - 1.0"));
    }

    @Test
    public void languageBundlesHaveMatchingTitleAndDescription() throws IOException {
        String[] locales = {
            "bn", "de", "default", "es", "fr", "hi", "ja", "ko", "pt-rBR", "ru", "zh-rCN", "zh-rHK",
            "zh-rTW",
        };
        Set<String> keys = new HashSet<>(Arrays.asList("title", "desc"));
        for (String locale : locales) {
            String json = read(asset("language/" + locale + ".json"));
            for (String key : keys) {
                assertTrue(locale + " missing " + key, json.contains("\"" + key + "\""));
            }
            assertNotNull(json);
        }
    }

    @Test
    public void infoAndLayoutMatchThePluginContract() throws IOException {
        String info = read(asset("info.json"));
        assertTrue(info.contains("com.reandroid.wallpaper.luminescence.LuminescencePlugin"));
        assertTrue(info.contains("com.reandroid.wallpaper.luminescence.LuminescenceGL"));
        assertTrue(info.contains("\"permissions\": []"));
        String layout = read(asset("layout.json"));
        assertTrue(layout.contains("\"prefs\": []"));
    }
}
