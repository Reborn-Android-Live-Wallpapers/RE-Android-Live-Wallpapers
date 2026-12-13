#version 300 es
in vec3 aPosition;
in vec3 aNormal;
in vec2 aTexCoord;
in float aIndex0;
in float aWeight0;
in float aIndex1;
in float aWeight1;
in float aIndex2;
in float aWeight2;
in float aIndex3;
in float aWeight3;
uniform mat4 uViewProjection;
uniform mat4 uModel;
uniform int uJointsPerVertex;
uniform mat4 uJointWorld[20];
out vec2 vTexCoord;
out vec3 vNormal;
out vec3 vWorldPosition;
void main() {
  vec4 position;
  vec3 normal;
  if (uJointsPerVertex > 0) {
    mat4 skin = aWeight0 * uJointWorld[int(aIndex0 + 0.5)];
    if (uJointsPerVertex > 1 && aWeight1 > 0.0) {
      skin += aWeight1 * uJointWorld[int(aIndex1 + 0.5)];
    }
    if (uJointsPerVertex > 2 && aWeight2 > 0.0) {
      skin += aWeight2 * uJointWorld[int(aIndex2 + 0.5)];
    }
    if (uJointsPerVertex > 3 && aWeight3 > 0.0) {
      skin += aWeight3 * uJointWorld[int(aIndex3 + 0.5)];
    }
    position = skin * vec4(aPosition, 1.0);
    normal = normalize((skin * vec4(aNormal, 0.0)).xyz);
  } else {
    position = uModel * vec4(aPosition, 1.0);
    normal = normalize(mat3(uModel) * aNormal);
  }
  vWorldPosition = position.xyz;
  vNormal = normal;
  vTexCoord = aTexCoord;
  gl_Position = uViewProjection * position;
}