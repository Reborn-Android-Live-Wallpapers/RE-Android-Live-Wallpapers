#version 450
// 顶点是 GL 约定的 NDC（y 向上），这里翻成 Vulkan 的 y 向下裁剪空间。
layout(location = 0) in vec2 aPosition;
layout(location = 1) in vec2 aUV;
layout(location = 2) in vec4 aColor;
layout(location = 3) in float aAlpha;
layout(location = 4) in float aTexIndex;

layout(location = 0) out vec2 vUV;
layout(location = 1) out vec4 vColor;
layout(location = 2) out float vAlpha;
layout(location = 3) flat out float vTexIndex;

void main() {
    gl_Position = vec4(aPosition.x, -aPosition.y, 0.0, 1.0);
    vUV = aUV;
    vColor = aColor;
    vAlpha = aAlpha;
    vTexIndex = aTexIndex;
}
