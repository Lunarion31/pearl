#version 120
#include "/lib/color.glsl"
const int shadowMapResolution = 1024;
const float shadowDistance = 24.0;
uniform sampler2D texture;
varying vec2 texcoord;
varying float id;

void main() {
  vec4 albedo = texture2D(texture, texcoord);
  if (albedo.a < 0.1) discard;
  gl_FragData[0] = vec4(idColor(int(floor(id + 0.5)), albedo.rgb), 1.0);
}
