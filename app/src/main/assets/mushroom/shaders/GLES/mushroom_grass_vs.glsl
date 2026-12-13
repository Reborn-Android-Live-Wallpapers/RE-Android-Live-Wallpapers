#version 300 es
in vec2 aLocal;
in vec3 aRoot;
in float aYaw;
in float aHeight;
in float aWidth;
in float aBend;
in float aPhase;
in vec3 aBaseColor;
in vec3 aTipColor;
uniform mat4 uVp;
uniform float uTime;
uniform float uPlane;
out vec3 vColor;
void main() {
  float t = aLocal.y;
  float side = aLocal.x;
  float c = cos(aYaw);
  float s = sin(aYaw);
  vec3 bendDir = vec3(c, 0.0, s);
  vec3 widthDir = uPlane > 0.5 ? bendDir : vec3(-s, 0.0, c);
  vec3 ctrl = aRoot + vec3(0.0, aHeight * 0.55, 0.0)
      + bendDir * aBend * 0.65;
  vec3 tip = aRoot + vec3(0.0, aHeight, 0.0) + bendDir * aBend;
  float omt = 1.0 - t;
  vec3 center = omt * omt * aRoot + 2.0 * omt * t * ctrl + t * t * tip;
  float halfWidth = aWidth * (1.0 - 0.85 * t) * 0.5;
  vec3 p = center + widthDir * (side * halfWidth);
  vec2 root = aRoot.xz;
  float spatial = dot(root, vec2(0.62, 0.48));
  float rnd = fract(sin(aPhase * 12.9898) * 43758.5453);
  float gustA = smoothstep(0.25, 0.9,
      0.5 + 0.5 * sin(uTime * 0.13 + spatial * 0.37 + rnd * 2.0));
  float gustB = smoothstep(0.40, 1.0,
      0.5 + 0.5 * sin(uTime * 0.07 - spatial * 0.22 + 1.7));
  float gust = 0.55 + 0.55 * gustA + 0.25 * gustB;
  float tip2 = t * t;
  float wave1 = sin(uTime * 1.35 + spatial * 0.85 + aPhase * 0.9);
  float wave2 = sin(uTime * 0.61 - spatial * 0.42 + aPhase * 1.7);
  float wave3 = sin(uTime * 2.17 + spatial * 1.70 + rnd * 4.0);
  float sway = (wave1 * 0.045 + wave2 * 0.030 + wave3 * 0.012)
      * tip2 * gust * (0.70 + 0.30 * rnd);
  float lean = (0.5 + 0.5 * sin(uTime * 0.09 + spatial * 0.18))
      * 0.030 * tip2;
  vec2 wobble = vec2(sin(uTime * 0.19 + spatial * 0.23),
                     cos(uTime * 0.23 - spatial * 0.17));
  vec2 windDir = normalize(vec2(0.90, 0.45) + 0.35 * wobble);
  p.xz += windDir * (sway + lean);
  vec3 color = mix(aBaseColor, aTipColor, t);
  vec3 n = normalize(vec3(sin(aPhase) * 0.35, 1.0, cos(aPhase) * 0.35));
  vec3 l = normalize(vec3(0.35, 0.9, 0.25));
  float ndl = 0.5 + 0.5 * dot(n, l);
  float ao = mix(0.62, 1.0, smoothstep(0.0, 0.25, t));
  vColor = color * (0.72 + 0.32 * ndl) * ao;
  vColor += vec3(0.020, 0.035, 0.008) * smoothstep(0.72, 1.0, t);
  gl_Position = uVp * vec4(p, 1.0);
}
