#version 450

layout(set = 0, binding = 0) uniform sampler2D uColorSwath;
layout(set = 0, binding = 1) uniform sampler2D uNoise;

layout(push_constant) uniform PushConstants {
    mat4 uClip;
    vec4 uTouch;
    vec4 uTime;
} pc;

layout(location = 0) in vec2 vPosition;
layout(location = 1) in float vTopCurve;
layout(location = 2) in float vBottomCurve;
layout(location = 3) in float vVignette;
layout(location = 4) in float vNoise0;
layout(location = 5) in float vNoise1;

layout(location = 0) out vec4 fragColor;

void main() {
    float touch = 1.0;
    if (pc.uTouch.x != -1.0) {
        touch += 0.01 / abs(pc.uTouch.x - vPosition.x);
        if (pc.uTouch.y != -1.0) {
            touch += 0.01 / abs(pc.uTouch.y - vPosition.x);
            if (pc.uTouch.z != -1.0) {
                touch += 0.01 / abs(pc.uTouch.z - vPosition.x);
                if (pc.uTouch.w != -1.0) {
                    touch += 0.01 / abs(pc.uTouch.w - vPosition.x);
                }
            }
        }
    }

    float noise0 = texture(uNoise, vec2(vPosition.x, vNoise0)).r;
    float noise1 = texture(uNoise, vec2(vPosition.x, vNoise1)).b;
    float combinedNoise = 0.24 + noise0 * noise1;

    float value = 10.0 * (vTopCurve - vPosition.y)
            * (vPosition.y - vBottomCurve) * vVignette;
    value = clamp(value, 0.0, 1.0);

    vec3 color = texture(uColorSwath, vPosition).rgb;
    fragColor = vec4(min(touch * combinedNoise * value, 1.0) * color, 1.0);
}
