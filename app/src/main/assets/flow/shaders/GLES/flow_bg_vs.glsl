#version 300 es
// 背景四边形已经按 NDC 铺满整屏（左上 -1,1 对应 uv 0,0）。
in vec2 aPos;
in vec2 aUV;

out vec2 vUV;

void main() {
    gl_Position = vec4(aPos, 0.0, 1.0);
    vUV = aUV;
}
