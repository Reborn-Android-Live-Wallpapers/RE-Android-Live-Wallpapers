#version 300 es
// 参考实现 ripple 的 imagevertex：每条流光是一条 30 段的竖条网格，按 UV.v 与
// k_ObjectColor 的 RGB 参数（相位、亮度、频率）在平面局部 x 上做正弦横摆。
precision highp float;

uniform highp mat4 uMVP;
uniform highp float uClock;
/** 原 k_ObjectColor：r = 相位偏移（* 6.28），g = 亮度倍率，b = 频率因子（* 255）。 */
uniform highp vec4 uObjectColor;
/** 当前帧在 11×6 帧图集里的 UV 矩形：u0, v0, du, dv。 */
uniform vec4 uUvRect;

in vec2 aPos;
in vec2 aUV;

out mediump vec2 vUV;
out mediump float vEdgeFade;

void main() {
    float clockShift = uObjectColor.r * 6.28;
    float freq = uObjectColor.b * 255.0;
    vec3 displaced = vec3(
            aPos.x + 60.0 * sin((uClock + clockShift + aUV.y) * freq), aPos.y, 0.0);
    gl_Position = uMVP * vec4(displaced, 1.0);
    vUV = uUvRect.xy + aUV * uUvRect.zw;
    // 竖条帧图上下边缘有非零 alpha；在平面两端羽化，避免露出裁切边界。
    vEdgeFade = smoothstep(0.0, 0.10, aUV.y)
            * (1.0 - smoothstep(0.90, 1.0, aUV.y));
}
