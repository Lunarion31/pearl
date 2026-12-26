#version 120
// A small table of sky colors for everything that follows.
uniform vec3 skyColor;
varying vec2 texcoord;
/* const int colortex4Format = RGBA16F; */

void main() {
  /* DRAWBUFFERS:4 */
  gl_FragColor = vec4(mix(vec3(1.0, 0.6, 0.3), skyColor + 0.2, texcoord.y), 1.0);
}
