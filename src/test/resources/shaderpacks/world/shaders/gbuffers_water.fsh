#version 120
#include "/lib/light.glsl"
uniform sampler2D texture;
uniform sampler2D depthtex1;
uniform float viewWidth, viewHeight, near, far;
varying vec2 texcoord, lmcoord;
varying vec4 color;
varying vec3 view;

void main() {
  vec4 albedo = texture2D(texture, texcoord) * color;
  float depth = texture2D(depthtex1, gl_FragCoord.xy / vec2(viewWidth, viewHeight)).r;
  vec4 behind = gl_ProjectionMatrixInverse
      * vec4(0.0, 0.0, depth * 2.0 - 1.0, 1.0);
  float thickness = -behind.z / behind.w + view.z;
  /* DRAWBUFFERS:03 */
  gl_FragData[0] = vec4(fogged(lit(albedo.rgb, lmcoord), view), albedo.a);
  // Blending follows the game, so full alpha replaces what was there.
  gl_FragData[1] = vec4(clamp(thickness / 16.0, 0.0, 1.0), 0.5, 0.0, 1.0);
}
