#version 120
#include "/lib/settings.glsl"
uniform sampler2D colortex0, colortex1, colortex2, colortex3, colortex4;
varying vec2 texcoord;

void main() {
#if VIEW == 1
  gl_FragColor = texture2D(colortex1, texcoord);
#elif VIEW == 2
  gl_FragColor = texture2D(colortex2, texcoord);
#elif VIEW == 3
  gl_FragColor = texture2D(colortex3, texcoord);
#elif VIEW == 4
  gl_FragColor = texture2D(colortex4, texcoord);
#else
  gl_FragColor = texture2D(colortex0, texcoord);
#endif
}
