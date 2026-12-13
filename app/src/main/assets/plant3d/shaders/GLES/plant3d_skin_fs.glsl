#version 300 es
precision mediump float;
in vec2 vTexCoord;
in vec3 vNormal;
in vec3 vWorldPosition;
uniform sampler2D uDiffuse;
uniform vec3 uLightDirection;
uniform vec3 uAmbientColour;
uniform vec3 uDiffuseColour;
uniform float uOpacity;
out vec4 fragColour;
void main() {
  vec4 texel = texture(uDiffuse, vTexCoord);
  if (texel.a < 0.5) {
    discard;
  }
  float ndl = max(dot(normalize(vNormal), uLightDirection), 0.0);
  vec3 colour = texel.rgb * uDiffuseColour
      * (uAmbientColour + vec3(ndl));
  fragColour = vec4(colour, texel.a * uOpacity);
}