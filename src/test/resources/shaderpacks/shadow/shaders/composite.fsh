#version 330 core
#include "/lib/receive.glsl"
uniform sampler2D depthtex0, shadowtex0;
uniform mat4 gbufferProjectionInverse;
in vec2 texcoord;
/* RENDERTARGETS: 1 */
layout(location = 0) out vec4 lit;

void main() {
  float depth = texture(depthtex0, texcoord).r;
  vec4 view = gbufferProjectionInverse * vec4(vec3(texcoord, depth) * 2.0 - 1.0, 1.0);
  view.xyz /= view.w;
  vec3 normal = normalize(cross(dFdx(view.xyz), dFdy(view.xyz)));
  vec3 at = onMap(view.xyz, normal);
  // The same question as sampler2DShadow, asked by hand.
  lit = vec4(depth == 1.0 ? 0.5 : float(at.z <= texture(shadowtex0, at.xy).r));
}
