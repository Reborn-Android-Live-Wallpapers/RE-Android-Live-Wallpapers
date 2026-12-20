#version 450

/*
 * 背景与装饰圆环的片元着色器：绑定 0..4 依次是 bg_free / bg_secure / bg_none /
 * bg_circle01 / bg_circle02。
 *
 * 贴图是直通 alpha 的素材，采样值乘顶点色（含整体透明度）后交给 pass 的
 * SRC_ALPHA / ONE_MINUS_SRC_ALPHA 混合，与 GLES 版一致。
 */

layout(set = 0, binding = 0) uniform sampler2D uTexture0;
layout(set = 0, binding = 1) uniform sampler2D uTexture1;
layout(set = 0, binding = 2) uniform sampler2D uTexture2;
layout(set = 0, binding = 3) uniform sampler2D uTexture3;
layout(set = 0, binding = 4) uniform sampler2D uTexture4;

layout(location = 0) in vec2 vUV;
layout(location = 1) in vec4 vColor;
layout(location = 2) flat in float vTexIndex;

layout(location = 0) out vec4 fragColor;

void main() {
    int index = int(vTexIndex + 0.5);
    vec4 color;
    if (index < 1) {
        color = textureLod(uTexture0, vUV, 0.0);
    } else if (index < 2) {
        color = textureLod(uTexture1, vUV, 0.0);
    } else if (index < 3) {
        color = textureLod(uTexture2, vUV, 0.0);
    } else if (index < 4) {
        color = textureLod(uTexture3, vUV, 0.0);
    } else {
        color = textureLod(uTexture4, vUV, 0.0);
    }
    fragColor = color * vColor;
}
