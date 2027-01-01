#version 450
// Spectrum kaleidoscope layer with a soft neighbour halo.
layout(set = 0, binding = 0) uniform sampler2D sTexture;
layout(set = 0, binding = 1) uniform sampler2D sGreyTexture;

layout(push_constant) uniform PushConstants {
    mat4 uMvp;
    vec4 uParams;
} pc;

layout(location = 0) in vec2 vTex;

layout(location = 0) out vec4 fragColor;

vec3 hsl2rgb(vec3 hsl) {
    const vec3 K1 = vec3(0.5, 1.0 / 3.0, 2.0 / 3.0);
    const vec3 K2 = vec3(1.0, -1.0, -1.0);
    const vec3 C = vec3(-1.0, 2.0, 2.0);
    vec3 rgb = clamp(abs(6.0 * (hsl.xxx - K1.xyz)) * K2 + C, 0.0, 1.0);
    float chroma = (1.0 - abs(2.0 * hsl.z - 1.0)) * hsl.y;
    return (rgb - 0.5) * chroma + hsl.z;
}

vec3 sampleSpectrum(vec2 uv) {
    if (pc.uParams.y >= 0.0) {
        return texture(sGreyTexture, uv).rgb;
    }
    return texture(sTexture, uv).rgb;
}

void main() {
    vec3 core = sampleSpectrum(vTex);
    vec3 halo = 0.5 * (sampleSpectrum(vTex + vec2(0.035, 0.0))
            + sampleSpectrum(vTex - vec2(0.035, 0.0)));
    vec3 color = core * 0.78 + halo * 0.32;
    if (pc.uParams.y >= 0.0) {
        vec3 adjust = pc.uParams.yzw;
        color = hsl2rgb(vec3(fract(adjust.x), adjust.y, adjust.z * min(color.r, 1.0)));
    }
    fragColor = vec4(color * pc.uParams.x, 1.0);
}
