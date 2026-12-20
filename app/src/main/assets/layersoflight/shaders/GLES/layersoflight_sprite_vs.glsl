#version 300 es
// 顶点已经是屏幕像素坐标（y 向下），直接经正交矩阵映射到裁剪空间。
in vec2 aPosition;
in vec2 aTexCoord;
in float aAlpha;

uniform mat4 uMatrix;

out vec2 vTexCoord;
out float vAlpha;

void main() {
    gl_Position = uMatrix * vec4(aPosition, 0.0, 1.0);
    vTexCoord = aTexCoord;
    vAlpha = aAlpha;
}
