#version 300 es
// Apply the original light intensity once. This texture uses straight alpha.
precision mediump float;

uniform sampler2D uTex;
uniform highp vec4 uObjectColor;

in mediump vec2 vUV;
in mediump float vEdgeFade;

out vec4 fragColor;

void main() {
    vec4 surfaceColorA = texture(uTex, vUV);
    fragColor = vec4(surfaceColorA.rgb, surfaceColorA.a * uObjectColor.g * vEdgeFade);
}
