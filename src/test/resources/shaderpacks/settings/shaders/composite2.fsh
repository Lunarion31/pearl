#version 120

// Never seen, because the buffer does not flip afterwards.
void main() {
  /* DRAWBUFFERS:5 */
  gl_FragData[0] = vec4(1.0, 0.0, 0.0, 1.0);
}
