#version 330 compatibility
#include "/lib/color.glsl"
uniform sampler2D gtexture;
uniform int entityId, blockEntityId, currentRenderedItemId;
in vec2 texcoord;
flat in int block, entity;
/* RENDERTARGETS: 0,1 */
layout(location = 0) out vec4 color;
layout(location = 1) out vec4 middle;

void main() {
  vec4 albedo = texture(gtexture, texcoord);
  if (albedo.a < 0.1) discard;
  int id = currentRenderedItemId;
  if (id < 0) id = blockEntityId;
  if (id < 0) id = block;
  if (id < 0) id = entityId;
  color = vec4(entity == entityId ? idColor(id, albedo.rgb) : vec3(1.0, 0.5, 0.0), 1.0);
  middle = vec4(0.0, 0.0, 0.0, 1.0);
}
