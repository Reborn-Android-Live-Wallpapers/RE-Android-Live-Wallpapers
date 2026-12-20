#version 300 es
// 2D 贴图（洋红背景、4×4 爆炸图集）：顶点已经是设计坐标，MVP 负责设计空间到屏幕。
precision highp float;

uniform highp mat4 uMVP;
/** 贴图 UV 矩形：u0, v0, du, dv。 */
uniform vec4 uUvRect;

in vec2 aPos;
in vec2 aUV;

out mediump vec2 vUV;

void main() {
    gl_Position = uMVP * vec4(aPos, 0.0, 1.0);
    vUV = uUvRect.xy + aUV * uUvRect.zw;
}
