#version 120

// Keeps a running average of the frame in colortex1 and the distance in colortex2.
uniform sampler2D colortex0, colortex1;
uniform sampler2D depthtex0;
uniform mat4 gbufferProjectionInverse;
uniform int frameCounter;

varying vec2 texcoord;

#include "lib/depth.glsl"

/* DRAWBUFFERS:12 */

void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
    vec3 history = texture2D(colortex1, texcoord).rgb;
    float keep = frameCounter == 0 ? 0.0 : HISTORY;
    gl_FragData[0] = vec4(mix(color, history, keep), 1.0);
    gl_FragData[1] = vec4(viewDistance(depthtex0, texcoord));
}
