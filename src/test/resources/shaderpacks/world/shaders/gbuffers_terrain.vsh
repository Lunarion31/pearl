#version 120
attribute vec4 at_tangent;
attribute vec4 mc_midTexCoord;
varying vec2 texcoord, lmcoord;
varying vec4 color;
varying vec3 normal, view;
varying vec4 tangent;
varying vec2 middle;

void main() {
  view = (gl_ModelViewMatrix * gl_Vertex).xyz;
  gl_Position = gl_ProjectionMatrix * vec4(view, 1.0);
  texcoord = (gl_TextureMatrix[0] * gl_MultiTexCoord0).st;
  lmcoord = (gl_TextureMatrix[1] * gl_MultiTexCoord1).st;
  middle = mc_midTexCoord.st;
  color = gl_Color;
  normal = gl_NormalMatrix * gl_Normal;
  tangent = vec4(gl_NormalMatrix * at_tangent.xyz, at_tangent.w);
}
