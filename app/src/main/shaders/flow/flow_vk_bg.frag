#version 450

/* Flow 背景片元着色器 —— 对应 GLES 的 flow_bg_fs.glsl：直接采样拉伸铺满的渐变图。 */

layout(set = 0, binding = 0) uniform sampler2D uTex;

layout(location = 0) in vec2 vUV;

layout(location = 0) out vec4 fragColor;

void main() {
    fragColor = texture(uTex, vUV);
}
