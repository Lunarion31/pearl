#version 330 compatibility
uniform int entityId;
in vec2 mc_Entity;
out vec2 texcoord;
flat out int block, entity;

void main() {
  gl_Position = ftransform();
  texcoord = gl_MultiTexCoord0.st;
  block = int(mc_Entity.x);
  // Fragment shaders have their own way to this number, and both must agree.
  entity = entityId;
}
