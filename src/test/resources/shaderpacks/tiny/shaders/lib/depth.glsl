#include "/lib/settings.glsl"

// Distance from the camera, rebuilt with the matrix OpenGL packs expect.
float viewDistance(sampler2D depth, vec2 at) {
    vec4 clip = vec4(vec3(at, texture2D(depth, at).x) * 2.0 - 1.0, 1.0);
    vec4 view = gbufferProjectionInverse * clip;
    return length(view.xyz / view.w);
}
