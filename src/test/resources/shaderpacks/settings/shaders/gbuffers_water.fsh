#version 120
uniform sampler2D texture, lightmap;
varying vec2 texcoord, lmcoord;
varying vec4 color;

void main() {
  vec4 albedo = texture2D(texture, texcoord) * vec4(color.rgb, 1.0);
  /* DRAWBUFFERS:032 */
  gl_FragData[0] = vec4(albedo.rgb * texture2D(lightmap, lmcoord).rgb, albedo.a);
  gl_FragData[1] = vec4(0.25, 0.1, 0.0, 0.0);
  // Would be half gone if it blended like the color.
  gl_FragData[2] = vec4(0.0, 0.5, 1.0, 0.5);
}
