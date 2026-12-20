package com.reandroid.wallpaper.fluorescence;

/** 运行时生成的发光点贴图（64x64 ARGB，白色 RGB + alpha 遮罩）。 */
final class FluorescenceTextures {

    static final int SIZE = 64;
    static final int COUNT = 4;

    static final int SHAPE_DOT = 0;
    static final int SHAPE_GLOW_DOT = 1;
    static final int SHAPE_ROUND = 2;
    static final int SHAPE_GLOW_ROUND = 3;

    private FluorescenceTextures() {}

    /**
     * 柔光点遮罩：半径按 32 像素归一化、alpha 为高斯分布。贴图边缘 5% 半径内
     * 平滑衰减到 0，避免高斯尾部在四边形边界被裁出方形轮廓。
     */
    static int[] generate(int shape) {
        int[] pixels = new int[SIZE * SIZE];
        for (int y = 0; y < SIZE; y++) {
            float dy = y - SIZE / 2.0f;
            for (int x = 0; x < SIZE; x++) {
                float dx = x - SIZE / 2.0f;
                float dist = (float) Math.sqrt(dx * dx + dy * dy) / (SIZE / 2.0f);
                float t = clamp01((0.95f - dist) / 0.25f);
                float edgeFade = t * t * (3f - 2f * t);
                float alpha = (float) Math.exp(-dist * dist * 2.0f) * edgeFade;
                int a = Math.round(clamp01(alpha) * 255f);
                pixels[y * SIZE + x] = (a << 24) | 0x00FFFFFF;
            }
        }
        return pixels;
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }
}
