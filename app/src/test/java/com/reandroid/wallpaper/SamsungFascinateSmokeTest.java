package com.reandroid.wallpaper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.reandroid.plugin.WallpaperPlugin;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Samsung Fascinate 六件套（Forest 加五个 TAT 壁纸）的冒烟测试。
 *
 * <p>不启动 EGL/Vulkan，只检查“能装配起来”的入口：资源、info.json、GLES/VK 插件类和
 * VK delegate 引用的着色器源码都在且成对。真正的渲染冒烟在真机预览里跑。
 */
public class SamsungFascinateSmokeTest {

    private static final class Wallpaper {
        final String id;
        final String plugin;
        final String vkPlugin;
        final String vkDelegate;

        Wallpaper(String id, String plugin, String vkPlugin, String vkDelegate) {
            this.id = id;
            this.plugin = plugin;
            this.vkPlugin = vkPlugin;
            this.vkDelegate = vkDelegate;
        }
    }

    private static final Wallpaper[] WALLPAPERS = {
        new Wallpaper(
                "forest",
                "com.reandroid.wallpaper.forest.ForestPlugin",
                "com.reandroid.wallpaper.forest.ForestVKPlugin",
                "ForestVkDelegate.java"),
        new Wallpaper(
                "connection",
                "com.reandroid.wallpaper.connection.ConnectionPlugin",
                "com.reandroid.wallpaper.connection.ConnectionVKPlugin",
                "ConnectionVkDelegate.java"),
        new Wallpaper(
                "flow",
                "com.reandroid.wallpaper.flow.FlowPlugin",
                "com.reandroid.wallpaper.flow.FlowVKPlugin",
                "FlowVkDelegate.java"),
        new Wallpaper(
                "layersoflight",
                "com.reandroid.wallpaper.layersoflight.LayersOfLightPlugin",
                "com.reandroid.wallpaper.layersoflight.LayersOfLightVKPlugin",
                "LayersOfLightVkDelegate.java"),
        new Wallpaper(
                "luminescence",
                "com.reandroid.wallpaper.luminescence.LuminescencePlugin",
                "com.reandroid.wallpaper.luminescence.LuminescenceVKPlugin",
                "LuminescenceVkDelegate.java"),
        new Wallpaper(
                "spark",
                "com.reandroid.wallpaper.spark.SparkPlugin",
                "com.reandroid.wallpaper.spark.SparkVKPlugin",
                "SparkVkDelegate.java"),
    };

    private static String read(File file) throws IOException {
        assertTrue(file + " 不存在", file.isFile());
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static File assetDir(Wallpaper w) {
        return new File("src/main/assets/" + w.id);
    }

    @Test
    public void everyWallpaperHasCompleteAssets() throws IOException {
        for (Wallpaper w : WALLPAPERS) {
            File root = assetDir(w);
            assertTrue(w.id + " assets 目录缺失", root.isDirectory());
            assertTrue(w.id + " icon 缺失", new File(root, "icon.jpg").isFile());
            assertTrue(w.id + " NOTICE.md 缺失", new File(root, "NOTICE.md").isFile());
            assertTrue(
                    w.id + " language/default.json 缺失",
                    new File(root, "language/default.json").isFile());
            assertNotNull(w.id + " layout.json 缺失", read(new File(root, "layout.json")));
            File drawables = new File(root, "drawable");
            String[] names = drawables.list();
            assertTrue(w.id + " drawable 为空", names != null && names.length > 0);
        }
    }

    @Test
    public void infoJsonWiresGlesAndVkPlugins() throws Exception {
        for (Wallpaper w : WALLPAPERS) {
            String info = read(new File(assetDir(w), "info.json"));
            assertTrue(w.id + " plugin 缺失", info.contains(w.plugin));
            assertTrue(w.id + " pluginVk 缺失", info.contains(w.vkPlugin));
            assertTrue(w.id + " previewClass 缺失", info.contains("\"previewClass\""));

            assertPluginClass(w.plugin, w.id);
            assertPluginClass(w.vkPlugin, w.id + "_vk");
        }
    }

    private static void assertPluginClass(String className, String expectedId) throws Exception {
        Class<?> clazz = Class.forName(className);
        assertTrue(
                className + " 未实现 WallpaperPlugin", WallpaperPlugin.class.isAssignableFrom(clazz));
        WallpaperPlugin plugin =
                (WallpaperPlugin) clazz.getDeclaredConstructor().newInstance();
        assertTrue(expectedId, expectedId.equals(plugin.getId()));
    }

    @Test
    public void vkDelegatesOnlyReferenceExistingShaderSources() throws IOException {
        Pattern spv = Pattern.compile(
                "\"([a-z0-9]+)/shaders/Vulkan/([A-Za-z0-9_]+)\\.(vert|frag)\\.spv\"");
        for (Wallpaper w : WALLPAPERS) {
            String path = w.plugin.substring(0, w.plugin.lastIndexOf('.'));
            String pkgPath = path.replace('.', '/').substring("com/reandroid/wallpaper/".length());
            File source = new File(
                    "src/main/java/com/reandroid/wallpaper/" + pkgPath + "/" + w.vkDelegate);
            String java = read(source);
            Set<String> shaders = new LinkedHashSet<>();
            boolean hasVert = false;
            boolean hasFrag = false;
            Matcher m = spv.matcher(java);
            while (m.find()) {
                String owner = m.group(1);
                assertEquals(w.id, owner);
                String base = m.group(2);
                String stage = m.group(3);
                shaders.add(base);
                if ("vert".equals(stage)) hasVert = true;
                if ("frag".equals(stage)) hasFrag = true;
                File glsl = new File("src/main/shaders/" + owner + "/" + base + "." + stage);
                assertTrue(w.id + " 引用但缺失: " + glsl, glsl.isFile());
                assertFalse(glsl + " 为空", read(glsl).trim().isEmpty());
            }
            assertTrue(w.id + " 没有 VK 顶点着色器引用", hasVert);
            assertTrue(w.id + " 没有 VK 片元着色器引用", hasFrag);
            assertFalse(w.id + " 没有引用任何 VK 着色器", shaders.isEmpty());
        }
    }

    @Test
    public void glesShaderPairsAreComplete() {
        for (Wallpaper w : WALLPAPERS) {
            File dir = new File(assetDir(w), "shaders/GLES");
            File[] files = dir.listFiles();
            assertTrue(w.id + " GLES 着色器目录为空", files != null && files.length > 0);
            for (File file : files) {
                String name = file.getName();
                if (name.endsWith("_vs.glsl")) {
                    String fs = name.substring(0, name.length() - "_vs.glsl".length()) + "_fs.glsl";
                    assertTrue(w.id + " 缺少配对片元着色器: " + fs, new File(dir, fs).isFile());
                } else if (name.endsWith("_fs.glsl")) {
                    String vs = name.substring(0, name.length() - "_fs.glsl".length()) + "_vs.glsl";
                    assertTrue(w.id + " 缺少配对顶点着色器: " + vs, new File(dir, vs).isFile());
                }
            }
        }
    }
}
