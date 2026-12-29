#version 450

/*
 * Flow 触摸粒子顶点着色器 —— 对应 GLES 的 flow_particle_vs.glsl。
 *
 * 顶点坐标是屏幕像素（左上原点），先按 GLES 换算到 GL NDC，再翻 y 映射到
 * Vulkan 裁剪空间；z 用 0.5 对应 GL 的 z=0。
 */
layout(push_constant) uniform PushConstants {
    vec2 uViewport;
} pc;

layout(location = 0) in vec2 aPos;
layout(location = 1) in vec2 aUV;
layout(location = 2) in float aAlpha;

layout(location = 0) out vec2 vUV;
layout(location = 1) out float vAlpha;

void main() {
    vec2 ndc = vec2(
            aPos.x / pc.uViewport.x * 2.0 - 1.0,
            1.0 - aPos.y / pc.uViewport.y * 2.0);
    gl_Position = vec4(ndc.x, -ndc.y, 0.5, 1.0);
    vUV = aUV;
    vAlpha = aAlpha;
}
