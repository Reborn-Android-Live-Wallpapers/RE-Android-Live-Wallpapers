#version 300 es
// 触摸粒子：顶点坐标是屏幕像素（左上原点），换算到 NDC。
precision highp float;

uniform vec2 uViewport;

in vec2 aPos;
in vec2 aUV;
in float aAlpha;

out vec2 vUV;
out float vAlpha;

void main() {
    vec2 ndc = vec2(
            aPos.x / uViewport.x * 2.0 - 1.0,
            1.0 - aPos.y / uViewport.y * 2.0);
    gl_Position = vec4(ndc, 0.0, 1.0);
    vUV = aUV;
    vAlpha = aAlpha;
}
