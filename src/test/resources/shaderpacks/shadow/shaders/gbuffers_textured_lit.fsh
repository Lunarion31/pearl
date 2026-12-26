#version 120
#include "/lib/receive.glsl"
uniform sampler2D gtexture, lightmap, shadowcolor0;
uniform sampler2DShadow shadowtex0, shadowtex1;
uniform vec3 shadowLightPosition;
uniform vec4 entityColor;
varying vec2 texcoord, lmcoord;
varying vec4 color;
varying vec3 normal, view;

void main() {
  vec4 albedo = texture2D(gtexture, texcoord) * color;
  albedo.rgb = mix(albedo.rgb, entityColor.rgb, entityColor.a) * texture2D(lightmap, lmcoord).rgb;
  vec3 at = onMap(view, normalize(normal));
  float open = shadow2D(shadowtex0, at).x;
  float solid = shadow2D(shadowtex1, at).x;
  vec3 sun = mix(texture2D(shadowcolor0, at.xy).rgb * solid, vec3(1.0), open);
  sun *= clamp(dot(normalize(normal), normalize(shadowLightPosition)) * 4.0, 0.0, 1.0);
  gl_FragData[0] = vec4(albedo.rgb * (0.35 + 0.65 * sun), albedo.a);
}
