#version 450

/*
 * Flow 触摸粒子片元着色器 —— 对应 GLES 的 flow_particle_fs.glsl。
 * 贴图是直通 alpha 的柔光粒子，输出预乘颜色后按 ONE / ONE 叠加。
 */
layout(set = 0, binding = 0) uniform sampler2D uTex;

layout(location = 0) in vec2 vUV;
layout(location = 1) in float vAlpha;

layout(location = 0) out vec4 fragColor;

void main() {
    vec4 c = texture(uTex, vUV);
    fragColor = vec4(c.rgb * c.a, c.a) * vAlpha;
}
