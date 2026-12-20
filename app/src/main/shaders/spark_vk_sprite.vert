#version 450

// Sparks 2D 贴图（洋红背景、4×4 爆炸图集）顶点着色器 —— 移植自
// assets/spark/shaders/GLES/spark_sprite_vs.glsl。顶点已经是设计坐标，MVP 负责
// 设计空间到屏幕；最后再乘一次 GL -> Vulkan 的裁剪空间修正。

const mat4 CLIP_CORRECTION = mat4(
        1.0, 0.0, 0.0, 0.0,
        0.0, -1.0, 0.0, 0.0,
        0.0, 0.0, 0.5, 0.0,
        0.0, 0.0, 0.5, 1.0);

layout(push_constant) uniform PushConstants {
    mat4 uMVP;
    // 贴图 UV 矩形：u0, v0, du, dv。
    vec4 uUvRect;
    vec4 uColor;
} pc;

layout(location = 0) in vec2 aPos;
layout(location = 1) in vec2 aUV;

layout(location = 0) out vec2 vUV;

void main() {
    gl_Position = CLIP_CORRECTION * pc.uMVP * vec4(aPos, 0.0, 1.0);
    vUV = pc.uUvRect.xy + aUV * pc.uUvRect.zw;
}
