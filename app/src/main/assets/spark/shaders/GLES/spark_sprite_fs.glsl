#version 300 es
precision mediump float;

uniform sampler2D uTex;
uniform vec4 uColor;

in mediump vec2 vUV;

out vec4 fragColor;

void main() {
    fragColor = texture(uTex, vUV) * uColor;
}
