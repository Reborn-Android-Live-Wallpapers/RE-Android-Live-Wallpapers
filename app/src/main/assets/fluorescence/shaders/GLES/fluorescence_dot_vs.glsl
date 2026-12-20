#version 300 es
// 顶点已经是 NDC；颜色、透明度和点形状贴图下标由 CPU 按粒子状态填好。
precision highp float;

in vec2 aPosition;
in vec2 aUV;
in vec4 aColor;
in float aAlpha;
in float aTexIndex;

out vec2 vUV;
out vec4 vColor;
out float vAlpha;
flat out float vTexIndex;

void main() {
    gl_Position = vec4(aPosition, 0.0, 1.0);
    vUV = aUV;
    vColor = aColor;
    vAlpha = aAlpha;
    vTexIndex = aTexIndex;
}
