#version 330 core
uniform sampler2D gtexture, lightmap;
uniform vec4 entityColor;
uniform float alphaTestRef;
uniform mat4 gbufferModelViewInverse;
in vec2 texcoord, lmcoord;
in vec4 tint;
in vec3 normal, view;
/* RENDERTARGETS: 0,1,2 */
layout(location = 0) out vec4 color;
layout(location = 1) out vec4 direction;
layout(location = 2) out vec4 light;

void main() {
  color = texture(gtexture, texcoord) * tint;
  if (color.a < alphaTestRef) discard;
  color.rgb = mix(color.rgb, entityColor.rgb, entityColor.a);
  color.rgb *= texture(lightmap, lmcoord).rgb;
  direction = vec4(mat3(gbufferModelViewInverse) * normalize(normal) * 0.5 + 0.5, 1.0);
  light = vec4(lmcoord, 0.0, 1.0);
}
