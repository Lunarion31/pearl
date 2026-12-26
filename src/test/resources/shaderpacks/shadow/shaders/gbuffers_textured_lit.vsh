#version 120
varying vec2 texcoord, lmcoord;
varying vec4 color;
varying vec3 normal, view;

void main() {
  view = (gl_ModelViewMatrix * gl_Vertex).xyz;
  gl_Position = gl_ProjectionMatrix * vec4(view, 1.0);
  texcoord = (gl_TextureMatrix[0] * gl_MultiTexCoord0).st;
  lmcoord = (gl_TextureMatrix[1] * gl_MultiTexCoord1).st;
  color = gl_Color;
  normal = gl_NormalMatrix * gl_Normal;
}
