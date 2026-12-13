#version 300 es
precision mediump float;
out vec4 fragColor;
in vec2 v_texCoord;
in float vAlpha;
in vec4 vColor;
uniform float uAlpha;
uniform vec4 uColor;
uniform sampler2D s_texture;
uniform sampler2D s_texture1;
in float vIsGradiatObj;
void main()
{
    vec4 baseColor;
    baseColor = texture( s_texture, v_texCoord );
    if(vIsGradiatObj >= 1.0)
        baseColor = uColor;
    else
        baseColor = baseColor*vColor;
    fragColor = baseColor*vAlpha*uAlpha;
}
