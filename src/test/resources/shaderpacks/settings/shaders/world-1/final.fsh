#version 120
#include "/lib/settings.glsl"
uniform sampler2D colortex0;
varying vec2 texcoord;

// The Nether has nothing but this.
void main() {
  vec3 color = texture2D(colortex0, texcoord).rgb;
  gl_FragColor = vec4(mix(color, vec3(dot(color, vec3(0.33)), 0.0, 0.3), 0.6), 1.0);
#ifdef WARM
  gl_FragColor.rgb *= vec3(1.0, 0.85, 0.65);
#endif
}
