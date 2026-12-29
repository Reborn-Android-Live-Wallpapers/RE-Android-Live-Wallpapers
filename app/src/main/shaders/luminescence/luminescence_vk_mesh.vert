#version 450

/*
 * Luminescence 矩阵网格高度场/反射顶点着色器 —— 对应 GLES 的 luminescence_mesh_vs.glsl。
 *
 * 直接输出 NDC（不套 MVP），与参考实现一致。高度贴图在顶点阶段采样，网格按当前
 * 可见世界单位归一化。GL 裁剪空间经 y 取反、z 从 [-1, 1] 映射到 [0, 1] 转成 Vulkan 裁剪空间。
 */

layout(push_constant) uniform PushConstants {
    float offsetX;
    float offsetY;
    float offsetZ;
    float effectOn;
    float uHUnits;
    float uVUnits;
    float uScrollShift;
} pc;

layout(set = 0, binding = 0) uniform sampler2D heightmap;

layout(location = 0) in vec3 aPosition;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec2 aImageCoord;

layout(location = 0) out vec2 imagecoord;
layout(location = 1) out vec2 reflectcoord;
layout(location = 2) out float shiness;

void main() {
    vec2 heightDenom = vec2(2.0 * pc.uHUnits - 1.0, 2.0 * pc.uVUnits - 1.0);
    vec2 heightoffset = aNormal.xy / heightDenom - vec2(pc.offsetX, -pc.offsetY);
    vec3 heightmapSample = textureLod(heightmap, heightoffset, 0.0).xyz;
    heightmapSample = (heightmapSample - 0.5) * 2.0;
    heightmapSample.z = clamp(heightmapSample.z, 0.0, 0.5);
    heightmapSample.z *= pc.offsetZ;

    imagecoord = aImageCoord;
    reflectcoord = aImageCoord + vec2(-0.5, -0.6);
    reflectcoord += (heightmapSample.xy + 0.5) * 0.8;
    shiness = heightmapSample.z * 5.0 * pc.effectOn;

    vec3 modpos = aPosition;
    modpos.x += pc.uScrollShift;

    vec2 vRect = (imagecoord - 0.5) * 2.0;
    modpos.xy -= (vRect.xy + vec2(0.0, 1.0)) * heightmapSample.z * 0.15;

    modpos = (modpos / vec3(pc.uHUnits, pc.uVUnits, 1.0) * 2.0) - 1.0;
    gl_Position = vec4(modpos.x, -modpos.y, 0.5 * modpos.z + 0.5, 1.0);
}
