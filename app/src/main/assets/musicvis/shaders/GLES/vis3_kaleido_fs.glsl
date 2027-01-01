#version 300 es
precision mediump float;
in vec2 vTex;
uniform sampler2D uTex;
uniform float uIntensity;
uniform vec3 uAdjust;
out vec4 fragColor;

vec3 hsl2rgb(vec3 hsl) {
    const vec3 K1 = vec3(0.5, 1.0 / 3.0, 2.0 / 3.0);
    const vec3 K2 = vec3(1.0, -1.0, -1.0);
    const vec3 C = vec3(-1.0, 2.0, 2.0);
    vec3 rgb = clamp(abs(6.0 * (hsl.xxx - K1.xyz)) * K2 + C, 0.0, 1.0);
    float chroma = (1.0 - abs(2.0 * hsl.z - 1.0)) * hsl.y;
    return (rgb - 0.5) * chroma + hsl.z;
}

void main() {
    vec3 core = texture(uTex, vTex).rgb;
    vec3 halo = 0.5 * (texture(uTex, vTex + vec2(0.035, 0.0)).rgb
            + texture(uTex, vTex - vec2(0.035, 0.0)).rgb);
    vec3 color = core * 0.78 + halo * 0.32;
    if (uAdjust.x >= 0.0) {
        color = hsl2rgb(vec3(fract(uAdjust.x), uAdjust.y, uAdjust.z * min(color.r, 1.0)));
    }
    fragColor = vec4(color * uIntensity, 1.0);
}
