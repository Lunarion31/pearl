// Drawn after the deferred passes, so what is behind is already lit.
#include "/lib/light.glsl"
uniform sampler2D gtexture, colortex5, colortex6, depthtex1;
uniform float viewWidth, viewHeight;
varying vec2 texcoord, lmcoord;
varying vec4 glcolor;
varying vec3 normal;

void main() {
  vec4 albedo = texture2D(gtexture, texcoord) * glcolor;
  vec2 at = gl_FragCoord.xy / vec2(viewWidth, viewHeight);
  vec2 bent = at + sin(gl_FragCoord.yx * 0.15) * 0.003;
  // What stands in front of the glass does not show in it.
  if (texture2D(depthtex1, bent).r < gl_FragCoord.z) bent = at;
  vec3 behind = texture2D(colortex5, bent).rgb;
  gl_FragColor = vec4(mix(behind, lit(albedo.rgb, normalize(normal), lmcoord), albedo.a), 1.0);
  // Solid things draw to this buffer too. Red means that it still holds what they left.
  if (abs(texture2D(colortex6, at).r - 0.5) > 0.1) gl_FragColor = vec4(1.0, 0.0, 0.0, 1.0);
}
