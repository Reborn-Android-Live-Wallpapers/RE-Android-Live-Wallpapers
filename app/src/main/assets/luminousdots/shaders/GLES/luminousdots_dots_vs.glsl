#version 300 es
uniform int uIsGradiatObj;
out float vIsGradiatObj;
uniform float u_BatteryAlpha;
uniform float u_gradiantUpYStart;
uniform float u_gradiantDownYStart;
uniform float u_gradiantYUpGap;
uniform float u_gradiantYDownGap;
uniform mat4 u_mvpMatrix;
in vec3 a_position;
in vec2 a_texCoord;
out vec2 v_texCoord;
out float vAlpha;
in vec4 aColor;
out vec4 vColor;
void main()
{
    v_texCoord = a_texCoord;
    gl_Position.xyz = a_position;
    gl_Position.w = 1.0;
    gl_Position = u_mvpMatrix * gl_Position;
    vColor = aColor;
    vIsGradiatObj = float(uIsGradiatObj);
    vAlpha = 1.0;
    if( vIsGradiatObj <  1.0 ){
        vColor.a = aColor.a * u_BatteryAlpha;
        vAlpha = vColor.a;
    }
    float gradiantAlpha = 1.0;
    if(gl_Position.y < u_gradiantDownYStart && gl_Position.y < 0.0){
        if(u_gradiantYDownGap > (u_gradiantDownYStart - gl_Position.y )){
            gradiantAlpha = 1.0  - ( (u_gradiantDownYStart - gl_Position.y) / u_gradiantYDownGap);
        }else{
            gradiantAlpha = 0.0;
        }
    }
    if(gl_Position.y > u_gradiantUpYStart && gl_Position.y > 0.0){
        if(u_gradiantYUpGap > ( gl_Position.y - u_gradiantUpYStart )){
            gradiantAlpha = 1.0  - ( (gl_Position.y - u_gradiantUpYStart) / u_gradiantYUpGap);
        }else{
            gradiantAlpha = 0.0;
        }
    }
  vAlpha = vAlpha * gradiantAlpha;
}
