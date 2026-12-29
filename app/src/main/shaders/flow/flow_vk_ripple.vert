#version 450

/*
 * Flow 光带顶点着色器 —— 对应 GLES 的 flow_ripple_vs.glsl。
 *
 * 在平面局部 x 上叠加正弦波与滚动滞后位移，再乘 MVP。uMVP 在 CPU 侧已经乘过
 * GL → Vulkan 裁剪空间修正，所以这里的数学与 GLES 一致。
 *
 * uRipple 就是原 k_ObjectColor 的 RGB（不是画面颜色）：
 *   r = 相位偏移（* 6.28），g = 振幅（* 400），b = 频率（* 25.5）。
 * 三个分量拆成标量，避免 std430 中 vec3 的 16 字节对齐在 Java 侧产生填充；
 * 整个 push constant 正好 21 个 float（84 字节）。
 */
layout(push_constant) uniform PushConstants {
    mat4 uMVP;
    float uClock;
    float uLag;
    float uRippleR;
    float uRippleG;
    float uRippleB;
} pc;

layout(location = 0) in vec2 aPos;
layout(location = 1) in vec2 aUV;

layout(location = 0) out vec2 vUV;

void main() {
    float clockShift = pc.uRippleR * 6.28;
    float amp = pc.uRippleG * 400.0;
    float freq = pc.uRippleB * 25.5;
    float x = amp * sin((pc.uClock + clockShift + aUV.y) * freq)
            - (1.0 - aUV.y) * pc.uLag * 700.0;
    gl_Position = pc.uMVP * vec4(aPos + vec2(x, 0.0), 0.0, 1.0);
    vUV = aUV;
}
