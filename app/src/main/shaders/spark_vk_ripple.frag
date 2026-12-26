#version 450

// Sparks ripple 片元着色器 —— 移植自 assets/spark/shaders/GLES/spark_ripple_fs.glsl。
// Apply the original light intensity once with the straight-alpha texture.

layout(set = 0, binding = 0) uniform sampler2D uTex;

layout(push_constant) uniform PushConstants {
    mat4 uMVP;
    vec4 uObjectColor;
    vec4 uUvRect;
    float uClock;
} pc;

layout(location = 0) in vec2 vUV;
layout(location = 1) in float vEdgeFade;

layout(location = 0) out vec4 fragColor;

void main() {
    vec4 surfaceColorA = texture(uTex, vUV);
    fragColor = vec4(surfaceColorA.rgb, surfaceColorA.a * pc.uObjectColor.g * vEdgeFade);
}
