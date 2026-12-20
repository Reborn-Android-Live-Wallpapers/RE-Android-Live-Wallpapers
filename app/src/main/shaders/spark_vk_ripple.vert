#version 450

// Sparks ripple 顶点着色器 —— 移植自 assets/spark/shaders/GLES/spark_ripple_vs.glsl。
// 每条流光平面是一条 30 段的竖条网格，按 UV.v 与 k_ObjectColor 的 RGB 参数
// （相位、亮度、频率）在平面局部 x 上做正弦横摆。
// GL 裁剪空间 y 向上、z 在 [-w, w]；Vulkan y 向下、z 在 [0, w]，所以最后乘 ClipCorrection。

const mat4 CLIP_CORRECTION = mat4(
        1.0, 0.0, 0.0, 0.0,
        0.0, -1.0, 0.0, 0.0,
        0.0, 0.0, 0.5, 0.0,
        0.0, 0.0, 0.5, 1.0);

layout(push_constant) uniform PushConstants {
    mat4 uMVP;
    // 原 k_ObjectColor：r = 相位偏移（* 6.28），g = 亮度倍率，b = 频率因子（* 255）。
    vec4 uObjectColor;
    // 当前帧在 11×6 帧图集里的 UV 矩形：u0, v0, du, dv。
    vec4 uUvRect;
    // 放在 vec4 之后，避免 std430 对齐在中间插入填充。
    float uClock;
} pc;

layout(location = 0) in vec2 aPos;
layout(location = 1) in vec2 aUV;

layout(location = 0) out vec2 vUV;
layout(location = 1) out float vEdgeFade;

void main() {
    float clockShift = pc.uObjectColor.r * 6.28;
    float freq = pc.uObjectColor.b * 255.0;
    vec3 displaced = vec3(
            aPos.x + 60.0 * sin((pc.uClock + clockShift + aUV.y) * freq), aPos.y, 0.0);
    gl_Position = CLIP_CORRECTION * pc.uMVP * vec4(displaced, 1.0);
    vUV = pc.uUvRect.xy + aUV * pc.uUvRect.zw;
    // 竖条帧图上下边缘有非零 alpha；在平面两端羽化，避免露出裁切边界。
    vEdgeFade = smoothstep(0.0, 0.10, aUV.y)
            * (1.0 - smoothstep(0.90, 1.0, aUV.y));
}
