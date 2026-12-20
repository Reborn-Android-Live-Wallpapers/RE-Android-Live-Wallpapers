#version 300 es
precision mediump float;

uniform sampler2D k_Image;
uniform sampler2D reflectionMap;

in mediump vec2 imagecoord;
in mediump vec2 reflectcoord;
in mediump float shiness;

out vec4 fragColor;

void main() {
    lowp vec4 imgcolor = texture(k_Image, imagecoord);
    lowp float reflvalue = texture(reflectionMap, reflectcoord).r;
    reflvalue *= shiness;
    reflvalue *= imgcolor.a;
    imgcolor *= 1.0 + shiness * 0.2;
    fragColor = vec4(imgcolor.rgb + reflvalue, imgcolor.a);
}
