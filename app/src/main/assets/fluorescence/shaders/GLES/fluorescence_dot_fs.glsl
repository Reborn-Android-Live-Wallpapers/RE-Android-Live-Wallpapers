#version 300 es
// 只取形状遮罩 alpha，颜色来自点的颜色；叠加混合由调用方 glBlendFunc(SRC_ALPHA, ONE) 完成。
precision mediump float;

uniform sampler2D uTex0;
uniform sampler2D uTex1;
uniform sampler2D uTex2;
uniform sampler2D uTex3;

in vec2 vUV;
in vec4 vColor;
in float vAlpha;
flat in float vTexIndex;

out vec4 fragColor;

void main() {
    float mask;
    if (vTexIndex < 0.5) {
        mask = texture(uTex0, vUV).a;
    } else if (vTexIndex < 1.5) {
        mask = texture(uTex1, vUV).a;
    } else if (vTexIndex < 2.5) {
        mask = texture(uTex2, vUV).a;
    } else {
        mask = texture(uTex3, vUV).a;
    }
    fragColor = vec4(vColor.rgb, mask * vAlpha);
}
