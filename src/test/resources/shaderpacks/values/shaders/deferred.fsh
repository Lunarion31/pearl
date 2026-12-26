#version 120
// Here a picture hides what the prepare pass wrote.
uniform sampler2D colortex6;

/* DRAWBUFFERS:1 */
void main() {
  float middle = texture2D(colortex6, vec2(0.5)).r;
  gl_FragColor = vec4(abs(middle - 0.5) < 0.02 && texture2D(colortex6, vec2(9.0)).b > 0.98);
}
