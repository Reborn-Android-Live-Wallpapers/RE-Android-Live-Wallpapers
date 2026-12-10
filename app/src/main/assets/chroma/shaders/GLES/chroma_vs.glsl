#version 300 es
precision highp float;

in vec2 aPosition;

uniform highp float u_Time;

out highp vec2 v_Position;
out highp float v_TopCurve;
out highp float v_BottomCurve;
out highp float v_Vignette;
out highp float v_Noise0;
out highp float v_Noise1;

void main() {
    gl_Position = vec4(aPosition, 0.0, 1.0);

    v_Position = (aPosition + 1.0) * 0.5;

    v_TopCurve = 0.86
            + 0.06 * sin(v_Position.x + u_Time / 157.3)
            - 0.04 * sin((v_Position.x + u_Time / 104.0) * 2.1);
    v_BottomCurve = 0.20
            + 0.12 * sin((v_Position.x + u_Time / 230.3) * 1.4)
            - 0.06 * sin((v_Position.x + u_Time / 204.0) * 0.8);

    v_Vignette = 1.0 - pow(abs(aPosition.x), 2.0);
    v_Noise0 = fract(u_Time / 313.0);
    v_Noise1 = fract(u_Time / 458.0);
}
