#version 120
// Particles and weather come after the deferred passes, so they bring their own light.
uniform sampler2D gtexture, lightmap;
varying vec2 texcoord, lmcoord;
varying vec4 glcolor;

void main() {
  gl_FragColor = texture2D(gtexture, texcoord) * glcolor * texture2D(lightmap, lmcoord);
}
