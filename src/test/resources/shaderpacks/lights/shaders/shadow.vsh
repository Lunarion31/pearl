#version 430 compatibility
#include "/lib/settings.glsl"
#include "/lib/place.glsl"
in vec4 mc_Entity;
in vec4 at_midBlock;
writeonly uniform uimage3D blocks_img;
uniform mat4 shadowModelViewInverse;
uniform int renderStage;

void main() {
  gl_Position = ftransform();
  vec4 middle = gl_Vertex + vec4(at_midBlock.xyz / 64.0, 0.0);
  vec3 at = inImages((shadowModelViewInverse * gl_ModelViewMatrix * middle).xyz);
  bool terrain = renderStage == MC_RENDER_STAGE_TERRAIN_SOLID
      || renderStage == MC_RENDER_STAGE_TERRAIN_CUTOUT
      || renderStage == MC_RENDER_STAGE_TERRAIN_TRANSLUCENT;
  if (terrain && mc_Entity.x > 0.0 && inside(at))
    imageStore(blocks_img, ivec3(at), uvec4(uint(mc_Entity.x)));
}
