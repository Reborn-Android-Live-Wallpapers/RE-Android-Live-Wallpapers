#version 300 es
precision highp float;

uniform sampler2D u_ColorSwath;
uniform sampler2D u_Noise;
uniform vec4 u_Touch;

in highp vec2 v_Position;
in highp float v_TopCurve;
in highp float v_BottomCurve;
in highp float v_Vignette;
in highp float v_Noise0;
in highp float v_Noise1;

out vec4 fragColor;

void main() {
    float touch = 1.0;
    if (u_Touch.x != -1.0) {
        touch += 0.01 / abs(u_Touch.x - v_Position.x);
        if (u_Touch.y != -1.0) {
            touch += 0.01 / abs(u_Touch.y - v_Position.x);
            if (u_Touch.z != -1.0) {
                touch += 0.01 / abs(u_Touch.z - v_Position.x);
                if (u_Touch.w != -1.0) {
                    touch += 0.01 / abs(u_Touch.w - v_Position.x);
                }
            }
        }
    }

    float noise0 = texture(u_Noise, vec2(v_Position.x, v_Noise0)).r;
    float noise1 = texture(u_Noise, vec2(v_Position.x, v_Noise1)).b;
    float combinedNoise = 0.24 + noise0 * noise1;

    float value = 10.0 * (v_TopCurve - v_Position.y)
            * (v_Position.y - v_BottomCurve) * v_Vignette;
    value = clamp(value, 0.0, 1.0);

    vec3 color = texture(u_ColorSwath, v_Position).rgb;
    fragColor = vec4(min(touch * combinedNoise * value, 1.0) * color, 1.0);
}
