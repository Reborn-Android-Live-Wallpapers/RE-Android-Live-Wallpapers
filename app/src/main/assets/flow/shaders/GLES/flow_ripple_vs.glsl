#version 300 es
// 参考实现的 ripple imagevertex：在平面局部 x 上叠加正弦波与滚动滞后位移，再乘 MVP。
// uRipple 就是原 k_ObjectColor 的 RGB（不是画面颜色）：
//   r = 相位偏移（* 6.28），g = 振幅（* 400），b = 频率（* 25.5）。
precision highp float;

uniform highp mat4 uMVP;
uniform highp float uClock;
/** 当前滚动偏移减去平滑后的 xLag（原 shader 的 xLag = xOffset - xLag.value）。 */
uniform highp float uLag;
uniform highp vec3 uRipple;

in vec2 aPos;
in vec2 aUV;

out mediump vec2 vUV;

void main() {
    float clockShift = uRipple.r * 6.28;
    float amp = uRipple.g * 400.0;
    float freq = uRipple.b * 25.5;
    float x = amp * sin((uClock + clockShift + aUV.y) * freq)
            - (1.0 - aUV.y) * uLag * 700.0;
    gl_Position = uMVP * vec4(aPos + vec2(x, 0.0), 0.0, 1.0);
    vUV = aUV;
}
