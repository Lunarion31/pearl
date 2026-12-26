#version 120
#include "/lib/settings.glsl"
uniform sampler2D colortex0, colortex1, shadowtex0, shadowcolor0;
varying vec2 texcoord;

void main() {
#if VIEW == 1
  gl_FragColor = vec4(vec3(texture2D(shadowtex0, texcoord).r * 3.0 - 1.0), 1.0);
#elif VIEW == 2
  gl_FragColor = vec4(texture2D(shadowcolor0, texcoord).rgb, 1.0);
#elif VIEW == 3
  gl_FragColor = vec4(texture2D(colortex1, texcoord).rgb, 1.0);
#elif VIEW == 4
  // Every dot is as large as 32 dots of the map.
  gl_FragColor = texcoord.x < 0.5
      ? vec4(vec3(texture2DLod(shadowtex0, texcoord, 5.0).r * 3.0 - 1.0), 1.0)
      : vec4(texture2DLod(shadowcolor0, texcoord, 5.0).rgb, 1.0);
#else
  gl_FragColor = texture2D(colortex0, texcoord);
#endif
}
