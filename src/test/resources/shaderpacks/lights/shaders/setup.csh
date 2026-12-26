#version 430 compatibility
layout(local_size_x = 1) in;
const ivec3 workGroups = ivec3(1, 1, 1);
writeonly uniform image2D lamps_img;
writeonly uniform uimage2D frames_img;
uniform int frameCounter;

void main() {
  vec3 lamps[7] = vec3[7](vec3(1.0, 0.7, 0.4), vec3(0.1, 0.8, 1.0), vec3(1.0, 0.1, 0.05),
      vec3(0.5, 0.1, 1.0), vec3(0.3, 1.0, 0.3), vec3(0.8, 0.9, 1.0), vec3(1.0, 0.4, 0.05));
  for (int i = 0; i < 7; i++) imageStore(lamps_img, ivec2(i, 0), vec4(lamps[i], 1.0));
  imageStore(frames_img, ivec2(0), uvec4(frameCounter));
  imageStore(frames_img, ivec2(1, 0), uvec4(0u));
}
