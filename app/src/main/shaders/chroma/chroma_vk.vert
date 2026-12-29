#version 450

layout(push_constant) uniform PushConstants {
    mat4 uClip;
    vec4 uTouch;
    vec4 uTime;
} pc;

layout(location = 0) in vec2 aPosition;

layout(location = 0) out vec2 vPosition;
layout(location = 1) out float vTopCurve;
layout(location = 2) out float vBottomCurve;
layout(location = 3) out float vVignette;
layout(location = 4) out float vNoise0;
layout(location = 5) out float vNoise1;

void main() {
    gl_Position = pc.uClip * vec4(aPosition, 0.0, 1.0);

    vPosition = (aPosition + 1.0) * 0.5;

    vTopCurve = 0.86
            + 0.06 * sin(vPosition.x + pc.uTime.x / 157.3)
            - 0.04 * sin((vPosition.x + pc.uTime.x / 104.0) * 2.1);
    vBottomCurve = 0.20
            + 0.12 * sin((vPosition.x + pc.uTime.x / 230.3) * 1.4)
            - 0.06 * sin((vPosition.x + pc.uTime.x / 204.0) * 0.8);

    vVignette = 1.0 - pow(abs(aPosition.x), 2.0);
    vNoise0 = fract(pc.uTime.x / 313.0);
    vNoise1 = fract(pc.uTime.x / 458.0);
}
