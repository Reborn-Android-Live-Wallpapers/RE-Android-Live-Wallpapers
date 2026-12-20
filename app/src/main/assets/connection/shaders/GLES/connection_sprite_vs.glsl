#version 300 es
// 背景、装饰圆环与圆环帧都由 CPU 换算成屏幕像素后提交。
in vec2 aPos;
in vec2 aUV;
in vec4 aColor;

uniform mat4 uMVP;

out vec2 vUV;
out vec4 vColor;

void main() {
    gl_Position = uMVP * vec4(aPos, 0.0, 1.0);
    vUV = aUV;
    vColor = aColor;
}
