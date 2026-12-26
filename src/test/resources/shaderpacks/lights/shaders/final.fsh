#version 330 compatibility
uniform sampler2D colortex0;
uniform usampler2D frames;
uniform int frameCounter;
in vec2 texcoord;

void main() {
  gl_FragColor = vec4(sqrt(texture(colortex0, texcoord).rgb), 1.0);
  // Setup ran once and begin in every frame since, or the corner turns red.
  if (gl_FragCoord.x < 16.0 && gl_FragCoord.y < 16.0) {
    int since = frameCounter - int(texelFetch(frames, ivec2(0), 0).r) + 1;
    gl_FragColor.rgb = int(texelFetch(frames, ivec2(1, 0), 0).r) == since
        ? vec3(0.0, 1.0, 0.0) : vec3(1.0, 0.0, 0.0);
  }
}
