#version 120
uniform sampler2D texture, lightmap;
varying vec2 texcoord, lmcoord;
varying vec4 color;

void main() {
  gl_FragData[0] = texture2D(texture, texcoord) * color * vec4(texture2D(lightmap, lmcoord).rgb, 1.0);
}
