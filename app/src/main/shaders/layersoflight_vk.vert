#version 450

/*
 * Layers of Light 的公共顶点着色器 —— 对应 GLES 的 layersoflight_sprite_vs.glsl。
 *
 * 顶点坐标已经是屏幕像素（y 向下），uMvp 是正交投影乘过 GL → Vulkan 裁剪空间修正。
 * 贴图下标按顶点传下来：一个 pass 绑定全部 6 张贴图（与 GLES 的 TEXTURE_* 编号一致），
 * 片元按下标选图。同一个四边形的 6 个顶点下标相同，所以用 flat 插值。
 */

layout(push_constant) uniform PushConstants {
    mat4 uMvp;
} pc;

layout(location = 0) in vec2 aPosition;
layout(location = 1) in vec2 aTexCoord;
layout(location = 2) in float aAlpha;
layout(location = 3) in float aTexIndex;

layout(location = 0) out vec2 vTexCoord;
layout(location = 1) out float vAlpha;
layout(location = 2) flat out float vTexIndex;

void main() {
    gl_Position = pc.uMvp * vec4(aPosition, 0.0, 1.0);
    vTexCoord = aTexCoord;
    vAlpha = aAlpha;
    vTexIndex = aTexIndex;
}
