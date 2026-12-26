#version 120
#include "/lib/color.glsl"
uniform sampler2D texture;
varying vec2 texcoord;
varying vec4 color, middle;
varying vec2 block;

void main() {
  vec4 albedo = texture2D(texture, texcoord) * color;
  // Liquids are darker than blocks with the same id.
  vec3 shown = idColor(int(floor(block.x + 0.5)), albedo.rgb) * (block.y > 0.0 ? 0.5 : 1.0);
  /* DRAWBUFFERS:01 */
  gl_FragData[0] = vec4(shown, albedo.a > 0.0 ? 1.0 : 0.0);
  gl_FragData[1] = vec4(abs(middle.xyz) / 32.0 * (1.0 - middle.w / 30.0), 1.0);
}
