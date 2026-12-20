#version 300 es
// 原 ripple imagefragment：采样贴图后整体乘 k_ObjectColor.g；
// 背景三条暗曲线就是靠 g = 48/255 压暗的。
precision mediump float;

uniform sampler2D uTex;
uniform highp vec4 uObjectColor;

in mediump vec2 vUV;
in mediump float vEdgeFade;

out vec4 fragColor;

void main() {
    vec4 surfaceColorA = texture(uTex, vUV);
    vec4 color = surfaceColorA * uObjectColor.g;
    color.a *= vEdgeFade;
    fragColor = color;
}
