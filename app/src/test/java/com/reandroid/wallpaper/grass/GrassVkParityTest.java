package com.reandroid.wallpaper.grass;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * grass 两条渲染路径之间靠**约定**连起来的那些东西。
 *
 * <p>草叶光照和辉光在 GLES 与 VK 各有一份着色器。
 */
public class GrassVkParityTest {

    private static final File GRASS_FS_GLES =
            new File("src/main/assets/grass/shaders/GLES/grass_grass_fs.glsl");
    private static final File GRASS_FS_VK = new File("src/main/shaders/grass/grassvk_grass.frag");
    private static final File GLOW_BLUR_GLES =
            new File("src/main/assets/grass/shaders/GLES/glow_blur_fs.glsl");
    private static final File GLOW_BLUR_VK =
            new File("src/main/shaders/grass/grassvk_glow_blur.frag");
    private static final File GLOW_PARAMS =
            new File("src/main/java/com/reandroid/gles/GlowParams.java");
    private static final File GRASS_VNATIVE =
            new File("src/main/java/com/reandroid/wallpaper/grass/GrassVkTextures.java");

    private static String read(File file) throws IOException {
        assertTrue(file + " 不存在", file.isFile());
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    /**
     * 逆光里几处系数两份着色器必须一致。
     *
     * <p>它们不是常量（写死在式子里），抄错一个数不会有任何报错 ——
     * 只是 VK 那边的草看起来比 GLES 那边"薄"或"厚"一点，很难定位。
     */
    @Test
    public void backlightWeightsMatchBetweenTheEngines() throws IOException {
        String gles = read(GRASS_FS_GLES);
        String vk = read(GRASS_FS_VK);
        for (String snippet : new String[] {
            "mix(0.85, 1.10", // 透射：偏背光侧的加成
            "mix(0.90, 1.15", // 透射色：薄处透得更多
            "4.0 * a * (1.0 - a)", // 轮廓：必须用 alpha 本身
        }) {
            assertTrue(GRASS_FS_GLES.getName() + " 缺少 " + snippet, gles.contains(snippet));
            assertTrue(GRASS_FS_VK.getName() + " 缺少 " + snippet, vk.contains(snippet));
        }
    }

    /** 光源数组的长度：Java 侧常量、VK UBO 与着色器循环三者必须一致。 */
    @Test
    public void fireflyLightCountFitsTheShaderLoop() throws IOException {
        assertEquals(16, GrassConstants.FIREFLY_LIGHT_MAX);
        assertTrue("VK 着色器的循环上限与 FIREFLY_LIGHT_MAX 不一致", read(GRASS_FS_VK).contains("i < 16"));
        assertTrue(
                "GLES 着色器的 FLY_MAX 与 FIREFLY_LIGHT_MAX 不一致",
                read(GRASS_FS_GLES).contains("#define FLY_MAX 16"));
    }

    /**
     * 精灵槽位表必须覆盖所有纹理绑定。
     *
     * <p>漏一个槽位的症状是"那张天气贴图永远不出现"，不报错；多一个则会有未写的描述符。
     */
    @Test
    public void spriteTexturesUseEveryDeclaredSlot() throws IOException {
        String java = read(GRASS_VNATIVE);
        for (int slot = 0; slot < GrassVkTextures.SPRITE_COUNT; slot++) {
            assertTrue("Sprite slot " + slot + " has no texture",
                    java.contains("uploadSpriteTexture(context, scene, " + slot + ",")
                            || java.contains("uploadSolidTexture(scene, " + slot + ",")
                            || java.contains("scene.setTexture(sprite(" + slot + "),"));
        }
    }

    /**
     * 辉光模糊的核两份着色器必须一致（grass 用的是现算权重的 9 抽头，不是 fall 那套固定权重）。
     *
     * <p>抄错一个数只是光晕观感不同，不会报错；σ 也得两边同一个来源。
     */
    @Test
    public void glowBlurKernelMatchesBetweenTheEngines() throws IOException {
        String gles = read(GLOW_BLUR_GLES);
        String vk = read(GLOW_BLUR_VK);
        for (String snippet : new String[] {"const int TAPS = 4;", "exp(-0.5 * f * f * inv)"}) {
            assertTrue(GLOW_BLUR_GLES.getName() + " 缺少 " + snippet, gles.contains(snippet));
            assertTrue(GLOW_BLUR_VK.getName() + " 缺少 " + snippet, vk.contains(snippet));
        }
        assertTrue("GlowParams 的 σ 变了", read(GLOW_PARAMS).contains("BLUR_SIGMA_STEPS = 2.0f"));
        assertEquals(2.0f, GrassVkDelegate.BLUR_SIGMA_STEPS, 0.0f);
    }
}
