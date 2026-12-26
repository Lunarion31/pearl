#version 120
#include "/lib/light.glsl"
uniform sampler2D colortex0, colortex1, colortex2, depthtex0;
varying vec2 texcoord;

void main() {
  vec4 color = texture2D(colortex0, texcoord);
  vec4 surface = texture2D(colortex2, texcoord);
  if (surface.b > 0.5 && texture2D(depthtex0, texcoord).r < 1.0)
    color.rgb = lit(color.rgb, texture2D(colortex1, texcoord).rgb * 2.0 - 1.0, surface.rg);
  /* DRAWBUFFERS:06 */
  gl_FragData[0] = color;
  // Tells water and glass that this pass has run.
  gl_FragData[1] = vec4(0.5);
}
