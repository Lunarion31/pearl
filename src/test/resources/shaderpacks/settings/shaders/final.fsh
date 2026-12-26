#version 120
#include "/lib/settings.glsl"
uniform sampler2D colortex0, colortex2, colortex3, colortex4, colortex5;
varying vec2 texcoord;

void main() {
  vec3 color = texture2D(colortex0, texcoord).rgb;
#if VIEW == 1
  color = texcoord.x < 0.5 ? texture2D(colortex4, texcoord).rgb : texture2D(colortex5, texcoord).rgb;
#elif VIEW == 2
  color = texture2D(colortex3, texcoord).rgb;
#elif VIEW == 3
  color = texture2D(colortex2, texcoord).rgb;
#endif
#ifdef WARM
  color *= vec3(1.0, 0.85, 0.65);
#endif
  gl_FragColor = vec4(color, 1.0);
}
