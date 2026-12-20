#version 300 es
// Matrix mesh height-field / reflection vertex shader.
// Outputs NDC directly (no MVP), as the reference shader does. The fixed design grid
// denominator is replaced by the current visible world units so cells stay square.
precision highp float;

uniform sampler2D heightmap;
uniform float offsetX;
uniform float offsetY;
uniform float offsetZ;
uniform float effectOn;
uniform float uHUnits;
uniform float uVUnits;
uniform float uScrollShift;

in vec3 aPosition;
in vec3 aNormal;
in vec2 aImageCoord;

out mediump vec2 imagecoord;
out mediump vec2 reflectcoord;
out mediump float shiness;

void main() {
    // Original: k_Normal.xy / (vec2(23,39) + landscape * vec2(16,-16)).
    // 23/39 are 2 * visible world units - 1, so derive them from the current grid.
    highp vec2 heightDenom = vec2(2.0 * uHUnits - 1.0, 2.0 * uVUnits - 1.0);
    highp vec2 heightoffset = aNormal.xy / heightDenom - vec2(offsetX, -offsetY);
    highp vec3 heightmapSample = texture(heightmap, heightoffset).xyz;
    heightmapSample = (heightmapSample - 0.5) * 2.0;
    heightmapSample.z = clamp(heightmapSample.z, 0.0, 0.5);
    heightmapSample.z *= offsetZ;

    imagecoord = aImageCoord;
    reflectcoord = aImageCoord + vec2(-0.5, -0.6);
    reflectcoord += (heightmapSample.xy + 0.5) * 0.8;
    shiness = heightmapSample.z * 5.0 * effectOn;

    highp vec3 modpos = aPosition;
    modpos.x += uScrollShift;

    highp vec2 vRect = (imagecoord - 0.5) * 2.0;
    modpos.xy -= (vRect.xy + vec2(0.0, 1.0)) * heightmapSample.z * 0.15;

    modpos = (modpos / vec3(uHUnits, uVUnits, 1.0) * 2.0) - 1.0;
    gl_Position = vec4(modpos, 1.0);
}
