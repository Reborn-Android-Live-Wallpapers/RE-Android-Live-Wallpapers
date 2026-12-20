#version 450

/*
 * Luminescence 光斑精灵顶点着色器 —— 对应 GLES 的 luminescence_sprite_vs.glsl。
 *
 * GLES 每个精灵改一次 uRect/uColor；这里把四个角点的屏幕像素坐标与颜色烘进顶点，
 * 一次画完所有光斑（顺序仍与 GLES 逐次绘制一致），uViewport 走推送常量。
 * 贴图下标按顶点传下来，供片元在固定绑定的三张光斑贴图里选择。
 */

layout(push_constant) uniform PushConstants {
    vec2 uViewport;
} pc;

layout(location = 0) in vec2 aPixel;
layout(location = 1) in vec2 aCorner;
layout(location = 2) in vec4 aColor;
layout(location = 3) in float aTexture;

layout(location = 0) out vec2 vUV;
layout(location = 1) flat out vec4 vColor;
layout(location = 2) flat out float vTexture;

void main() {
    // GLES NDC：像素空间（左上原点，y 向下）→ x 向右、y 向上。
    float ndcX = aPixel.x / pc.uViewport.x * 2.0 - 1.0;
    float ndcY = 1.0 - aPixel.y / pc.uViewport.y * 2.0;
    // Vulkan 裁剪空间 y 向下，取反 GL NDC 的 y；精灵不测深度，z 取 0.5。
    gl_Position = vec4(ndcX, -ndcY, 0.5, 1.0);
    // aCorner (0,0) 是左上角顶点，采样 v=0 对齐位图第 0 行。
    vUV = aCorner;
    vColor = aColor;
    vTexture = aTexture;
}
