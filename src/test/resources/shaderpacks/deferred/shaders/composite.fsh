#version 120
uniform sampler2D colortex0;
varying vec2 texcoord;
const bool colortex0MipmapEnabled = true;

void main() {
  vec3 color = texture2D(colortex0, texcoord).rgb;
  vec3 glow = vec3(0.0);
  for (int level = 2; level < 7; level++) glow += texture2DLod(colortex0, texcoord, float(level)).rgb;
  /* DRAWBUFFERS:0 */
  gl_FragColor = vec4(mix(color, glow / 5.0, 0.15), 1.0);
}
