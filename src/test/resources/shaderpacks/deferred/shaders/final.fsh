#version 120
#include "/lib/settings.glsl"
uniform sampler2D colortex0, colortex1, colortex5, colortex4, depthtex0, depthtex1, depthtex2;
varying vec2 texcoord;
const bool colortex0MipmapEnabled = true;

void main() {
#if VIEW == 1
  float all = texture2D(depthtex0, texcoord).r;
  float solid = texture2D(depthtex1, texcoord).r;
  float bare = texture2D(depthtex2, texcoord).r;
  vec3 color = vec3(float(all < solid), float(solid < bare), float(all < 0.56));
  gl_FragColor = vec4(mix(color, vec3(pow(all, 40.0)), 0.3), 1.0);
#elif VIEW == 2
  gl_FragColor = texture2D(colortex1, texcoord);
#elif VIEW == 3
  gl_FragColor = texture2DLod(colortex0, texcoord, floor(texcoord.x * 8.0));
#elif VIEW == 4
  gl_FragColor = texture2D(colortex5, texcoord);
#elif VIEW == 5
  gl_FragColor = texture2D(colortex4, texcoord);
#else
  gl_FragColor = texture2D(colortex0, texcoord);
#endif
}
