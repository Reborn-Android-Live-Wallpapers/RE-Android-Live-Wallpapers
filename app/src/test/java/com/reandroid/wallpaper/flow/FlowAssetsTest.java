package com.reandroid.wallpaper.flow;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 资源/着色器/清单的跨文件约定：着色器必须放 GLES 目录，且 Java 侧 uniform 名与着色器一致。 */
public class FlowAssetsTest {

    private static final File ASSET_DIR = new File("src/main/assets/flow");

    private static final File SHADER_DIR = new File(ASSET_DIR, "shaders/GLES");

    private static final String[] DRAWABLES = {
        "bg_contracted.png",
        "flow-item3.png",
        "flow-item4.png",
        "flow-item5.png",
        "flow-item6.png",
        "flow-item7.png",
        "flow-stretching.png",
        "flow-thin1.png",
        "flow-thin2.png",
        "particle.png",
    };

    private static final String[] LANGUAGES = {
        "bn", "de", "default", "es", "fr", "hi", "ja", "ko", "pt-rBR", "ru", "zh-rCN", "zh-rHK",
        "zh-rTW",
    };

    private static String read(File file) throws IOException {
        assertTrue(file + " 不存在", file.isFile());
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    @Test
    public void drawablesMatchBrief() {
        File drawableDir = new File(ASSET_DIR, "drawable");
        assertTrue(drawableDir.isDirectory());
        for (String name : DRAWABLES) {
            assertTrue(name + " 缺失", new File(drawableDir, name).isFile());
        }
        assertFalse("flow-item1.png 未被场景引用，不应拷入", new File(drawableDir, "flow-item1.png").exists());
        assertTrue("icon.jpg 缺失", new File(ASSET_DIR, "icon.jpg").isFile());
    }

    @Test
    public void manifestFiles() throws IOException {
        String info = read(new File(ASSET_DIR, "info.json"));
        assertTrue(info.contains("\"plugin\": \"com.reandroid.wallpaper.flow.FlowPlugin\""));
        assertTrue(info.contains("\"previewClass\": \"com.reandroid.wallpaper.flow.FlowGL\""));
        assertTrue(info.contains("\"permissions\": []"));
        assertTrue(info.contains("\"pluginVk\""));
        assertTrue(info.contains("com.reandroid.wallpaper.flow.FlowVKPlugin"));

        String layout = read(new File(ASSET_DIR, "layout.json"));
        assertTrue(layout.contains("\"prefs\""));
        assertTrue(layout.contains("[]"));

        String notice = read(new File(ASSET_DIR, "NOTICE.md"));
        assertTrue(notice.contains("TAT"));
        assertTrue(notice.contains("Apache-2.0"));
    }

    @Test
    public void allLanguageFilesHaveSameKeys() throws IOException {
        Pattern keyPattern = Pattern.compile("\"([a-z_]+)\"\\s*:");
        Set<String> expected = new TreeSet<>(Arrays.asList("desc", "title"));
        for (String lang : LANGUAGES) {
            String text = read(new File(ASSET_DIR, "language/" + lang + ".json"));
            Set<String> keys = new HashSet<>();
            Matcher matcher = keyPattern.matcher(text);
            while (matcher.find()) {
                keys.add(matcher.group(1));
            }
            assertEquals(lang + ".json 的键应与 default.json 一致", expected, keys);
        }
        String defaultText = read(new File(ASSET_DIR, "language/default.json"));
        assertTrue(defaultText.contains("\"title\": \"Flow\""));
        assertTrue(defaultText.contains("Ambient drapes of light dancing in harmony."));
    }

    @Test
    public void shadersAreGles3FilesInGlesDir() throws IOException {
        String[] names = {
            "flow_bg_vs.glsl",
            "flow_bg_fs.glsl",
            "flow_ripple_vs.glsl",
            "flow_ripple_fs.glsl",
            "flow_particle_vs.glsl",
            "flow_particle_fs.glsl",
        };
        for (String name : names) {
            String text = read(new File(SHADER_DIR, name));
            assertTrue(name + " 必须以 #version 300 es 开头", text.startsWith("#version 300 es"));
        }

        String rippleVs = read(new File(SHADER_DIR, "flow_ripple_vs.glsl"));
        assertTrue(rippleVs.contains("uniform highp mat4 uMVP;"));
        assertTrue(rippleVs.contains("uniform highp float uClock;"));
        assertTrue(rippleVs.contains("uniform highp float uLag;"));
        assertTrue(rippleVs.contains("uniform highp vec3 uRipple;"));
        assertTrue(rippleVs.contains("uRipple.r * 6.28"));
        assertTrue(rippleVs.contains("uRipple.g * 400.0"));
        assertTrue(rippleVs.contains("uRipple.b * 25.5"));
        assertTrue(rippleVs.contains("sin((uClock + clockShift + aUV.y) * freq)"));
        assertTrue(rippleVs.contains("(1.0 - aUV.y) * uLag * 700.0"));

        String bgVs = read(new File(SHADER_DIR, "flow_bg_vs.glsl"));
        String bgFs = read(new File(SHADER_DIR, "flow_bg_fs.glsl"));
        assertTrue(bgVs.contains("in vec2 aPos;"));
        assertTrue(bgVs.contains("in vec2 aUV;"));
        assertTrue(bgFs.contains("uniform sampler2D uTex;"));

        String particleVs = read(new File(SHADER_DIR, "flow_particle_vs.glsl"));
        String particleFs = read(new File(SHADER_DIR, "flow_particle_fs.glsl"));
        assertTrue(particleVs.contains("uniform vec2 uViewport;"));
        assertTrue(particleVs.contains("in vec2 aPos;"));
        assertTrue(particleVs.contains("in vec2 aUV;"));
        assertTrue(particleVs.contains("in float aAlpha;"));
        assertTrue(particleFs.contains("uniform sampler2D uTex;"));
        assertTrue(particleFs.contains("texture(uTex, vUV)"));
    }

    @Test
    public void glslIsNotEmbeddedInJava() throws IOException {
        File javaDir = new File("src/main/java/com/reandroid/wallpaper/flow");
        for (String name : new String[] {"FlowGL.java", "FlowScene.java"}) {
            String source = read(new File(javaDir, name));
            assertFalse(name + " 不应内嵌 GLSL", source.contains("#version"));
            assertFalse(name + " 不应内嵌 GLSL", source.contains("gl_FragColor"));
        }
    }
}
