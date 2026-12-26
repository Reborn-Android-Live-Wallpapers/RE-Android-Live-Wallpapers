#version 450
// Spectrum kaleidoscope mode: same vertex positions as the plain wave path,
// with an intensity parameter packed after the MVP in the push constants.
layout(push_constant) uniform PushConstants {
    mat4 uMvp;
    vec4 uParams;
} pc;

layout(location = 0) in vec2 aPosition;
layout(location = 1) in vec2 aTexCoord;

layout(location = 0) out vec2 vTex;

void main() {
    vTex = aTexCoord;
    gl_Position = pc.uMvp * vec4(aPosition, 0.0, 1.0);
}
