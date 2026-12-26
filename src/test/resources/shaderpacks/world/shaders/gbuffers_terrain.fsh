#version 120
#include "/lib/light.glsl"
uniform sampler2D texture;
uniform mat4 gbufferModelViewInverse;
varying vec2 texcoord, lmcoord;
varying vec4 color;
varying vec3 normal, view;
varying vec4 tangent;
varying vec2 middle;

void main() {
  vec4 albedo = texture2D(texture, texcoord) * color;
  /* DRAWBUFFERS:0124 */
  gl_FragData[0] = vec4(fogged(lit(albedo.rgb, lmcoord), view), albedo.a);
  gl_FragData[1] = vec4(mat3(gbufferModelViewInverse) * normalize(normal) * 0.5 + 0.5, 1.0);
  gl_FragData[2] = vec4(lmcoord, 0.0, 1.0);
  gl_FragData[3] = vec4(mat3(gbufferModelViewInverse) * tangent.xyz * 0.5 + 0.5, 1.0);
}
