#version 120
uniform sampler2D colortex0;
varying vec2 texcoord;

void main() {
  gl_FragData[0] = texture2D(colortex0, texcoord) * (fract(gl_FragCoord.y / 16.0) < 0.25 ? 0.4 : 1.0);
}
