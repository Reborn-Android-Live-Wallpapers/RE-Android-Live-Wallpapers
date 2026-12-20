#version 300 es
// 标准 image shader：贴图保持直通 alpha，按顶点不透明度调制 alpha 后做普通混合。
precision mediump float;

in vec2 vTexCoord;
in float vAlpha;

uniform sampler2D uTexture;

out vec4 fragColor;

void main() {
    vec4 texel = texture(uTexture, vTexCoord);
    fragColor = vec4(texel.rgb, texel.a * vAlpha);
}
