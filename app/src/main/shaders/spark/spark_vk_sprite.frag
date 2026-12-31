#version 450

// Sparks 2D 贴图片元着色器 —— 移植自 assets/spark/shaders/GLES/spark_sprite_fs.glsl。

layout(set = 0, binding = 0) uniform sampler2D uTex;

layout(push_constant) uniform PushConstants {
    mat4 uMVP;
    vec4 uUvRect;
    vec4 uColor;
} pc;

layout(location = 0) in vec2 vUV;

layout(location = 0) out vec4 fragColor;

void main() {
    fragColor = texture(uTex, vUV) * pc.uColor;
}
