package com.reandroid.plugin;

/** Scene capture, bright extraction, separable blur, and final composition. */
public final class VkBloom {
    private static final String SCENE = "bloomScene";
    private static final String BRIGHT = "bloomBright";
    private static final String BLUR = "bloomBlur";

    private final VkPass bright;
    private final VkPass horizontal;
    private final VkPass vertical;
    private final VkPass composite;
    private final float[] values = new float[4];
    private final boolean toneMapping;

    public VkBloom(VkPassScene scene, String prefix, boolean toneMapping) {
        this.toneMapping = toneMapping;
        scene.createRenderTarget(SCENE, 1.0f);
        scene.createRenderTarget(BRIGHT, 0.5f);
        scene.createRenderTarget(BLUR, 0.5f);
        int extended = toneMapping ? 3 : 2;
        bright = scene.add(pass(prefix, "bright", 4, BRIGHT)).texture(0, SCENE);
        horizontal = scene.add(pass(prefix, "blur", extended, BLUR)).texture(0, BRIGHT);
        vertical = scene.add(pass(prefix, "blur", extended, BRIGHT)).texture(0, BLUR);
        composite = scene.add(pass(prefix, "composite", toneMapping ? 3 : 1, ""))
                .texture(0, SCENE).texture(1, BRIGHT);
    }

    private static VkPass pass(String prefix, String fragment, int floats, String target) {
        return new VkPass(prefix + ".vert.spv", prefix + "_" + fragment + ".frag.spv",
                new int[0], 0, VkPass.TOPOLOGY_TRIANGLE_STRIP, VkPass.BLEND_NONE)
                .buffer("", 4).pushConstants(floats * Float.BYTES).postProcess(target);
    }

    public boolean update(VkPassFrame frame, boolean enabled, int width, int height,
            float threshold, float knee, float radius, float strength,
            float sigma, float tone, float gamma) {
        if (!frame.setPostProcessing(SCENE, enabled)) return false;
        values[0] = 1.0f / Math.max(1, width);
        values[1] = 1.0f / Math.max(1, height);
        values[2] = threshold;
        values[3] = knee;
        frame.pushConstants(bright, values);
        values[0] = radius * 0.25f / Math.max(1, width / 2);
        values[1] = 0.0f;
        values[2] = sigma;
        frame.pushConstants(horizontal, values);
        values[0] = 0.0f;
        values[1] = radius * 0.25f / Math.max(1, height / 2);
        frame.pushConstants(vertical, values);
        values[0] = strength;
        if (toneMapping) {
            values[1] = tone;
            values[2] = gamma;
        }
        frame.pushConstants(composite, values);
        return true;
    }
}
