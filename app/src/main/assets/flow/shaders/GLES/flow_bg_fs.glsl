#version 300 es
// 背景是一张平滑的 RGB 渐变图，直接拉伸铺满屏幕。
precision mediump float;

uniform sampler2D uTex;

in vec2 vUV;

out vec4 fragColor;

void main() {
    fragColor = texture(uTex, vUV);
}
