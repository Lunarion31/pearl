#version 430 compatibility
#include "/lib/settings.glsl"
layout(local_size_x = 4, local_size_y = 4, local_size_z = 4) in;
#if SIZE == 32
const ivec3 workGroups = ivec3(8, 8, 8);
#elif SIZE == 64
const ivec3 workGroups = ivec3(16, 16, 16);
#else
const ivec3 workGroups = ivec3(32, 32, 32);
#endif
writeonly uniform image3D glow_a_img;
writeonly uniform image3D glow_b_img;
uniform sampler3D glow_a, glow_b;
uniform usampler3D blocks;
uniform sampler2D lamps;
uniform ivec3 cameraPositionInt, previousCameraPositionInt;
uniform int frameCounter;

vec3 before(ivec3 at) {
  // Nothing comes from outside.
  if (any(lessThan(at, ivec3(0))) || any(greaterThanEqual(at, ivec3(SIZE)))) return vec3(0.0);
  return (frameCounter % 2 == 0 ? texelFetch(glow_b, at, 0) : texelFetch(glow_a, at, 0)).rgb;
}

void main() {
  ivec3 here = ivec3(gl_GlobalInvocationID);
  // The same block, where the last frame had it.
  ivec3 at = here + cameraPositionInt - previousCameraPositionInt;
  uint block = texelFetch(blocks, here, 0).r;
  vec3 light = vec3(0.0);
  if (block >= 100u) light = texelFetch(lamps, ivec2(int(block) - 100, 0), 0).rgb * 4.0;
  else if (block != 1u) {
    for (int axis = 0; axis < 3; axis++) {
      ivec3 step = ivec3(axis == 0, axis == 1, axis == 2);
      light += before(at + step) + before(at - step);
    }
    light *= block == 2u ? vec3(0.16, 0.01, 0.01) : vec3(0.16);
  }
  if (frameCounter % 2 == 0) imageStore(glow_a_img, here, vec4(light, 1.0));
  else imageStore(glow_b_img, here, vec4(light, 1.0));
}
