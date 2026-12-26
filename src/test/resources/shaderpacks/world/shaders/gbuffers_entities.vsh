#version 330 core
uniform mat4 modelViewMatrix, projectionMatrix;
uniform mat3 normalMatrix;
in vec3 vaPosition;
in vec4 vaColor;
in vec2 vaUV0;
in ivec2 vaUV2;
in vec3 vaNormal;
out vec2 texcoord, lmcoord;
out vec4 tint;
out vec3 normal, view;

void main() {
  view = (modelViewMatrix * vec4(vaPosition, 1.0)).xyz;
  gl_Position = projectionMatrix * vec4(view, 1.0);
  texcoord = vaUV0;
  lmcoord = vaUV2 / 256.0 + 1.0 / 32.0;
  tint = vaColor;
  normal = normalMatrix * vaNormal;
}
