#version 300 es
in vec3 aPosition;
in vec3 aNormal;
in vec2 aUv;
uniform mat4 uMvp;
uniform mat4 uModel;
uniform float uFlipV;
out vec3 vNormal;
out vec3 vWorldPos;
out vec2 vUv;
void main() {
  vec4 world = uModel * vec4(aPosition, 1.0);
  vWorldPos = world.xyz;
  vNormal = mat3(uModel) * aNormal;
  vUv = vec2(aUv.x, uFlipV > 0.5 ? 1.0 - aUv.y : aUv.y);
  gl_Position = uMvp * vec4(aPosition, 1.0);
}
