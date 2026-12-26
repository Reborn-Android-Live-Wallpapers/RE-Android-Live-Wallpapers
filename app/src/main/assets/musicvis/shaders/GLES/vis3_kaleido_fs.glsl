#version 300 es
precision mediump float;
in vec2 vTex;
uniform sampler2D uTex;
uniform float uIntensity;
out vec4 fragColor;

void main() {
    vec3 core = texture(uTex, vTex).rgb;
    vec3 halo = 0.5 * (texture(uTex, vTex + vec2(0.035, 0.0)).rgb
            + texture(uTex, vTex - vec2(0.035, 0.0)).rgb);
    vec3 color = core * 0.78 + halo * 0.32;
    fragColor = vec4(color * uIntensity, 1.0);
}
