#version 120
#include "/lib/settings.glsl"
uniform sampler2D texture, lightmap;
varying vec2 texcoord, lmcoord;
varying vec4 color;

void main() {
  vec4 albedo = texture2D(texture, texcoord) * vec4(color.rgb, 1.0);
  /* DRAWBUFFERS:02 */
  gl_FragData[0] = vec4(albedo.rgb * color.a * texture2D(lightmap, lmcoord).rgb, albedo.a);
  gl_FragData[1] = vec4(vec3(color.a), 1.0);
}
