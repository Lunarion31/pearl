#version 120
#include "/lib/light.glsl"
uniform sampler2D gtexture;
varying vec2 texcoord, lmcoord;
varying vec4 glcolor;
varying vec3 normal;
uniform mat4 gbufferModelViewInverse;

void main() {
  vec4 albedo = texture2D(gtexture, texcoord) * glcolor;
  /* DRAWBUFFERS:012 */
  gl_FragData[0] = vec4(lit(albedo.rgb, lmcoord), albedo.a);
  gl_FragData[1] = vec4(mat3(gbufferModelViewInverse) * normalize(normal) * 0.5 + 0.5, 1.0);
  gl_FragData[2] = vec4(lmcoord, 0.0, 1.0);
}
