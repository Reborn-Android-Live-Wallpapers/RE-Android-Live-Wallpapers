#version 450
// Spectrum kaleidoscope layer: ice palette with a soft neighbour halo,
// scaled by uParams.x so additive layers do not clip to flat white.
layout(set = 0, binding = 0) uniform sampler2D sTexture;

layout(push_constant) uniform PushConstants {
    mat4 uMvp;
    vec4 uParams;
} pc;

layout(location = 0) in vec2 vTex;

layout(location = 0) out vec4 fragColor;

void main() {
    vec3 core = texture(sTexture, vTex).rgb;
    vec3 halo = 0.5 * (texture(sTexture, vTex + vec2(0.035, 0.0)).rgb
            + texture(sTexture, vTex - vec2(0.035, 0.0)).rgb);
    vec3 color = core * 0.78 + halo * 0.32;
    fragColor = vec4(color * pc.uParams.x, 1.0);
}
