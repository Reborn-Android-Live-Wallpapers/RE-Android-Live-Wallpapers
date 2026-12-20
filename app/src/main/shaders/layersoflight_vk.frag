#version 450

/*
 * Layers of Light 的片元着色器 —— 对应 GLES 的 layersoflight_sprite_fs.glsl。
 *
 * 绑定顺序与 LayersOfLightScene.TEXTURE_* 编号逐一对应：
 * 0 背景、1/2 两条彩虹带、3/4 两组光束、5 触摸粒子。
 * 贴图是直通 alpha（未预乘），输出保持 rgb 不变、alpha 乘顶点不透明度，
 * 由 pass 的 SRC_ALPHA / ONE_MINUS_SRC_ALPHA 混合，与 GLES 完全一致。
 */

layout(set = 0, binding = 0) uniform sampler2D uTexture0;
layout(set = 0, binding = 1) uniform sampler2D uTexture1;
layout(set = 0, binding = 2) uniform sampler2D uTexture2;
layout(set = 0, binding = 3) uniform sampler2D uTexture3;
layout(set = 0, binding = 4) uniform sampler2D uTexture4;
layout(set = 0, binding = 5) uniform sampler2D uTexture5;

layout(location = 0) in vec2 vTexCoord;
layout(location = 1) in float vAlpha;
layout(location = 2) flat in float vTexIndex;

layout(location = 0) out vec4 fragColor;

void main() {
    int index = int(vTexIndex + 0.5);
    vec4 texel;
    if (index < 1) {
        texel = textureLod(uTexture0, vTexCoord, 0.0);
    } else if (index < 2) {
        texel = textureLod(uTexture1, vTexCoord, 0.0);
    } else if (index < 3) {
        texel = textureLod(uTexture2, vTexCoord, 0.0);
    } else if (index < 4) {
        texel = textureLod(uTexture3, vTexCoord, 0.0);
    } else if (index < 5) {
        texel = textureLod(uTexture4, vTexCoord, 0.0);
    } else {
        texel = textureLod(uTexture5, vTexCoord, 0.0);
    }
    fragColor = vec4(texel.rgb, texel.a * vAlpha);
}
