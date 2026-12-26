// Solid things leave their plain color here. A deferred pass lights them all at once.
uniform sampler2D gtexture;
varying vec2 texcoord, lmcoord;
varying vec4 glcolor;
varying vec3 normal;

void main() {
  vec4 albedo = texture2D(gtexture, texcoord) * glcolor;
  /* DRAWBUFFERS:0126 */
  gl_FragData[0] = albedo;
  gl_FragData[1] = vec4(normalize(normal) * 0.5 + 0.5, 1.0);
  gl_FragData[2] = vec4(lmcoord, 1.0, 1.0);
  // The first deferred pass turns this into gray, and water checks that it did.
  gl_FragData[3] = vec4(1.0);
}
