#version 450

/*
 * Luminescence 矩阵网格片元着色器 —— 对应 GLES 的 luminescence_mesh_fs.glsl。
 *
 * 绑定 0 是高度贴图（只在顶点阶段用），1 是反射贴图，2 是网格图 k_Image，
 * 与 GLES 的纹理单元 0/1/2 一致。
 */

layout(set = 0, binding = 1) uniform sampler2D reflectionMap;
layout(set = 0, binding = 2) uniform sampler2D k_Image;

layout(location = 0) in vec2 imagecoord;
layout(location = 1) in vec2 reflectcoord;
layout(location = 2) in float shiness;

layout(location = 0) out vec4 fragColor;

void main() {
    vec4 imgcolor = texture(k_Image, imagecoord);
    float reflvalue = texture(reflectionMap, reflectcoord).r;
    reflvalue *= shiness;
    reflvalue *= imgcolor.a;
    imgcolor *= 1.0 + shiness * 0.2;
    fragColor = vec4(imgcolor.rgb + reflvalue, imgcolor.a);
}
