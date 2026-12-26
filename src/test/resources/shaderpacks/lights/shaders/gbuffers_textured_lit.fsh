#version 330 compatibility
#include "/lib/settings.glsl"
#include "/lib/place.glsl"
uniform sampler2D gtexture;
uniform sampler3D glow_a, glow_b;
uniform int frameCounter;
in vec2 texcoord;
in vec4 color;
in vec3 place;
in vec3 side;
/* RENDERTARGETS: 0 */
layout(location = 0) out vec4 shown;

void main() {
  vec4 albedo = texture(gtexture, texcoord) * color;
  if (albedo.a < 0.1) discard;
  // What hits a face is in the block before it.
  vec3 at = inImages(place + side * 0.5);
  vec3 light = vec3(0.0);
  if (inside(at)) {
    at /= float(SIZE);
    light = (frameCounter % 2 == 0 ? texture(glow_a, at) : texture(glow_b, at)).rgb;
  }
  shown = vec4(albedo.rgb * (0.04 + light), albedo.a);
}
