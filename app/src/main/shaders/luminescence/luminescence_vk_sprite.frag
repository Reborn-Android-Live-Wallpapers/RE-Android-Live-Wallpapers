#version 450

/*
 * Luminescence 光斑片元着色器 —— 对应 GLES 的 luminescence_sprite_fs.glsl。
 *
 * 绑定顺序与 Java 侧的贴图编号一致：0/1/2 分别是 backlight_14 / backlight_13 /
 * backlight_1（触摸光斑）。素材是直通 alpha，混合因子由 pass 的
 * SRC_ALPHA / ONE_MINUS_SRC_ALPHA 完成。
 */

layout(set = 0, binding = 0) uniform sampler2D uBacklight14;
layout(set = 0, binding = 1) uniform sampler2D uBacklight13;
layout(set = 0, binding = 2) uniform sampler2D uTouch;

layout(location = 0) in vec2 vUV;
layout(location = 1) flat in vec4 vColor;
layout(location = 2) flat in float vTexture;

layout(location = 0) out vec4 fragColor;

void main() {
    int index = int(vTexture + 0.5);
    vec4 tex;
    if (index < 1) {
        tex = texture(uBacklight14, vUV);
    } else if (index < 2) {
        tex = texture(uBacklight13, vUV);
    } else {
        tex = texture(uTouch, vUV);
    }
    fragColor = tex * vColor;
}
