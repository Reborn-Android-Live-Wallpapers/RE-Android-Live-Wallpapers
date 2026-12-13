#version 300 es
in vec2 aPosition;
in vec2 aUv;
uniform vec2 uCenter;
uniform vec2 uSize;
out vec2 vUv;
void main() {
  vUv = aUv;
  vec2 p = uCenter + aPosition * uSize;
  gl_Position = vec4(p, 0.0, 1.0);
}
