#version 430 compatibility
layout(local_size_x = 1) in;
const ivec3 workGroups = ivec3(1, 1, 1);
layout(r32ui) uniform uimage2D frames_img;

void main() {
  imageStore(frames_img, ivec2(1, 0), imageLoad(frames_img, ivec2(1, 0)) + 1u);
}
