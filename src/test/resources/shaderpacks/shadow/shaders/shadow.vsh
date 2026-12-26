#version 120
#include "/lib/shadow.glsl"
varying vec2 texcoord;
varying vec4 color;

void main() {
  gl_Position = ftransform();
  gl_Position.xyz = bent(gl_Position.xyz);
  texcoord = (gl_TextureMatrix[0] * gl_MultiTexCoord0).st;
  color = gl_Color;
}
