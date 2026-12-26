#version 120
attribute vec4 mc_Entity;
uniform int entityId;
varying vec2 texcoord;
varying float id;

void main() {
  gl_Position = ftransform();
  texcoord = gl_MultiTexCoord0.st;
  id = mc_Entity.x < 0.0 ? float(entityId) : mc_Entity.x;
}
