#version 120
attribute vec4 mc_Entity;
attribute vec4 at_midBlock;
varying vec2 texcoord;
varying vec4 color, middle;
varying vec2 block;

void main() {
  gl_Position = ftransform();
  texcoord = (gl_TextureMatrix[0] * gl_MultiTexCoord0).st;
  color = gl_Color;
  middle = at_midBlock;
  block = mc_Entity.xy;
}
