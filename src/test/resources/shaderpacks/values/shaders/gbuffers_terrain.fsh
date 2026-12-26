#version 130
uniform sampler2D gtexture, lightmap, gaux1;
uniform ivec2 atlasSize;
uniform float alphaTestRef;
in vec2 texcoord, lmcoord;
in vec4 glcolor;
out vec4 outColor0;

// The world turns red if the atlas has another size, and pink without the picture.
void main() {
  outColor0 = texture(gtexture, texcoord) * glcolor * texture(lightmap, lmcoord);
  if (outColor0.a < alphaTestRef) discard;
  if (atlasSize != textureSize(gtexture, 0)) outColor0.rgb = vec3(1.0, 0.0, 0.0);
  if (textureLod(gaux1, vec2(0.25), 0.0).rgb != vec3(1.0, 0.0, 0.0))
    outColor0.rgb = vec3(1.0, 0.0, 1.0);
}
