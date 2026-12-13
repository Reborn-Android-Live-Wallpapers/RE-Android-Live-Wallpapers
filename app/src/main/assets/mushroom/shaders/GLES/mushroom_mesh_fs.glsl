#version 300 es
precision mediump float;
in vec3 vNormal;
in vec3 vWorldPos;
in vec2 vUv;
uniform sampler2D uTex;
uniform vec3 uLightPos;
uniform vec3 uCameraPos;
uniform float uAmbient;
uniform float uDiffuse;
uniform float uSpecular;
uniform float uUnlit;
uniform float uTwoSided;
uniform float uOpacity;
uniform float uAlphaTest;
out vec4 fragColor;
void main() {
  vec4 texel = texture(uTex, vUv);
  if (uAlphaTest > 0.0 && texel.a < uAlphaTest) discard;
  vec3 color;
  if (uUnlit > 0.5) {
    color = texel.rgb;
  } else {
    vec3 n = normalize(vNormal);
    vec3 l = normalize(uLightPos - vWorldPos);
    float ndl = dot(n, l);
    if (uTwoSided > 0.5) ndl = abs(ndl);
    ndl = max(ndl, 0.0);
    vec3 v = normalize(uCameraPos - vWorldPos);
    vec3 h = normalize(l + v);
    float spec = pow(max(dot(n, h), 0.0), 28.0) * uSpecular;
    color = texel.rgb * (uAmbient + uDiffuse * ndl) + vec3(spec);
  }
  fragColor = vec4(color, texel.a * uOpacity);
}
