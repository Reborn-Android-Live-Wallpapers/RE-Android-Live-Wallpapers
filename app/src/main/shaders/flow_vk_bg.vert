#version 450

/*
 * Flow 背景顶点着色器 —— 对应 GLES 的 flow_bg_vs.glsl。
 *
 * 顶点按 GL NDC 铺满整屏（左上 -1,1 对应 uv 0,0）；这里翻 y 并把 z 从
 * GL 裁剪空间的 [-w, w] 映射到 Vulkan 的 [0, w]。
 */
layout(location = 0) in vec2 aPos;
layout(location = 1) in vec2 aUV;

layout(location = 0) out vec2 vUV;

void main() {
    gl_Position = vec4(aPos.x, -aPos.y, 0.5, 1.0);
    vUV = aUV;
}
