#version 450
layout(set = 0, binding = 0) uniform sampler2D uTex0;
layout(set = 0, binding = 1) uniform sampler2D uTex1;
layout(set = 0, binding = 2) uniform sampler2D uTex2;
layout(set = 0, binding = 3) uniform sampler2D uTex3;

layout(location = 0) in vec2 vUV;
layout(location = 1) in vec4 vColor;
layout(location = 2) in float vAlpha;
layout(location = 3) flat in float vTexIndex;

layout(location = 0) out vec4 fragColor;

void main() {
    float mask;
    if (vTexIndex < 0.5) {
        mask = texture(uTex0, vUV).a;
    } else if (vTexIndex < 1.5) {
        mask = texture(uTex1, vUV).a;
    } else if (vTexIndex < 2.5) {
        mask = texture(uTex2, vUV).a;
    } else {
        mask = texture(uTex3, vUV).a;
    }
    fragColor = vec4(vColor.rgb, mask * vAlpha);
}
