#version 300 es
// Full-screen light sprites: pixel-space rect (top-left origin, y down) to NDC.
precision highp float;

uniform vec2 uViewport;
uniform vec4 uRect;

in vec2 aCorner;

out mediump vec2 vUV;

void main() {
    vec2 pixel = uRect.xy + aCorner * uRect.zw;
    vec2 ndc = vec2(
            pixel.x / uViewport.x * 2.0 - 1.0,
            1.0 - pixel.y / uViewport.y * 2.0);
    gl_Position = vec4(ndc, 0.0, 1.0);
    // aCorner 0,0 is the top-left vertex; sample v=0 there to match bitmap row 0.
    vUV = aCorner;
}
