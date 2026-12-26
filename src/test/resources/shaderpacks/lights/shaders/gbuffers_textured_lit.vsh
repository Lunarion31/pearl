#version 330 compatibility
uniform mat4 gbufferModelViewInverse;
out vec2 texcoord;
out vec4 color;
out vec3 place;
out vec3 side;

void main() {
  gl_Position = ftransform();
  texcoord = (gl_TextureMatrix[0] * gl_MultiTexCoord0).st;
  color = gl_Color;
  place = (gbufferModelViewInverse * gl_ModelViewMatrix * gl_Vertex).xyz;
  side = mat3(gbufferModelViewInverse) * gl_NormalMatrix * gl_Normal;
}
