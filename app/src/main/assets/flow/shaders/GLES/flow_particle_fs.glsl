#version 300 es
// 直通 alpha 的柔光粒子，输出预乘颜色后按 GL_ONE / GL_ONE 叠加（原 rendering="a"）。
precision mediump float;

uniform sampler2D uTex;

in vec2 vUV;
in float vAlpha;

out vec4 fragColor;

void main() {
    vec4 c = texture(uTex, vUV);
    fragColor = vec4(c.rgb * c.a, c.a) * vAlpha;
}
