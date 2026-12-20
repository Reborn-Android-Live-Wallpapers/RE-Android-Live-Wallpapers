#version 300 es
// 贴图按直通 alpha 采样，颜色调制与透明度相乘后做标准 alpha 混合。
precision mediump float;

in vec2 vUV;
in vec4 vColor;

uniform sampler2D uTex;

out vec4 fragColor;

void main() {
    fragColor = texture(uTex, vUV) * vColor;
}
