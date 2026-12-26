#version 120
#include "/lib/settings.glsl"
#include "/lib/color.glsl"
uniform sampler2D colortex0, colortex1, shadowcolor0;
uniform int heldItemId, heldItemId2, heldBlockLightValue, heldBlockLightValue2;
varying vec2 texcoord;

void main() {
#if VIEW == 1
  gl_FragColor = texture2D(colortex1, texcoord);
#elif VIEW == 2
  gl_FragColor = texture2D(shadowcolor0, texcoord);
#elif VIEW == 3
  // The main hand above the other one.
  bool main = texcoord.y > 0.5;
  gl_FragColor = vec4(texcoord.x < 0.5
      ? idColor(main ? heldItemId : heldItemId2, vec3(0.0))
      : vec3(float(main ? heldBlockLightValue : heldBlockLightValue2) / 15.0), 1.0);
#else
  gl_FragColor = texture2D(colortex0, texcoord);
#endif
}
