#version 300 es
// 原 ripple imagefragment 只采样贴图，不乘对象颜色。
precision mediump float;

uniform sampler2D uTex;

in mediump vec2 vUV;

out vec4 fragColor;

void main() {
    vec4 color = texture(uTex, vUV);
    // 原图左右/上下边缘有非零 alpha，直接画到平面边界会出现硬切线；两端羽化。
    float edgeFade = smoothstep(0.0, 0.05, vUV.x)
            * (1.0 - smoothstep(0.95, 1.0, vUV.x))
            * smoothstep(0.0, 0.10, vUV.y)
            * (1.0 - smoothstep(0.90, 1.0, vUV.y));
    color.a *= edgeFade;
    fragColor = color;
}
