#include "/lib/shadow.glsl"
uniform mat4 gbufferModelViewInverse, shadowModelView, shadowProjection;

vec3 onMap(vec3 view, vec3 normal) {
  vec3 world = (gbufferModelViewInverse * vec4(view, 1.0)).xyz
      + mat3(gbufferModelViewInverse) * normal * 0.1;
  vec4 clip = shadowProjection * (shadowModelView * vec4(world, 1.0));
  return bent(clip.xyz) * 0.5 + 0.5 - vec3(0.0, 0.0, 0.0003);
}
