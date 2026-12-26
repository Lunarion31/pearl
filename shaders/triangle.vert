#version 450
layout(location=0) out vec3 tint;
void main(){
    vec2 p[3] = vec2[](vec2(0,.75),vec2(-.7,-.65),vec2(.7,-.65));
    gl_Position = vec4(p[gl_VertexID],0,1);
    tint = mat3(1)[gl_VertexID];
}
