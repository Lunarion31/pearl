#version 120
uniform sampler2D tex;
varying vec2 texcoord;
varying vec4 color;

void main() {
  gl_FragData[0] = texture2D(tex, texcoord) * color;
}
