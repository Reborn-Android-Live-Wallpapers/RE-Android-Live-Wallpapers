#version 450

/*
 * Flow 光带片元着色器 —— 对应 GLES 的 flow_ripple_fs.glsl。
 *
 * 原 ripple imagefragment 只采样贴图，不乘对象颜色。原图左右/上下边缘有非零 alpha，
 * 直接画到平面边界会出现硬切线，所以两端按 uv 羽化。
 */
layout(set = 0, binding = 0) uniform sampler2D uTex;

layout(location = 0) in vec2 vUV;

layout(location = 0) out vec4 fragColor;

void main() {
    vec4 color = texture(uTex, vUV);
    float edgeFade = smoothstep(0.0, 0.05, vUV.x)
            * (1.0 - smoothstep(0.95, 1.0, vUV.x))
            * smoothstep(0.0, 0.10, vUV.y)
            * (1.0 - smoothstep(0.90, 1.0, vUV.y));
    color.a *= edgeFade;
    fragColor = color;
}
