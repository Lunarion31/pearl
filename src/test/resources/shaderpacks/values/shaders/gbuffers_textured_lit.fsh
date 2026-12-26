#version 130
uniform sampler2D gtexture, lightmap;
uniform ivec2 atlasSize;
uniform float alphaTestRef;
in vec2 texcoord, lmcoord;
in vec4 glcolor;
out vec4 outColor0;

// Mobs have a texture of their own and turn blue. Things from another atlas turn red.
void main() {
  outColor0 = texture(gtexture, texcoord) * glcolor * texture(lightmap, lmcoord);
  if (outColor0.a < alphaTestRef) discard;
  if (atlasSize == ivec2(0)) outColor0.rgb *= vec3(0.4, 0.6, 1.6);
  else if (atlasSize != textureSize(gtexture, 0)) outColor0.rgb = vec3(1.0, 0.0, 0.0);
}
