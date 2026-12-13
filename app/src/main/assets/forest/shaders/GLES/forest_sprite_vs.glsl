#version 300 es
in vec4 aPosition;
in vec2 aTexCoord;
out vec2 vTexCoord;
uniform mat4 uMVPMatrix;
void main() {
  gl_Position = uMVPMatrix * aPosition;
  vTexCoord = aTexCoord;
}