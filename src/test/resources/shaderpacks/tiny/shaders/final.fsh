#version 130

// Four quarters: the frame, its history, distance, and a pattern that shows which way is up.
uniform sampler2D colortex0;
uniform sampler2D colortex1;
uniform sampler2D colortex2;
uniform float viewWidth;
uniform float viewHeight;

in vec2 texcoord;
out vec4 outColor0;

void main() {
    vec2 pixel = gl_FragCoord.xy / vec2(viewWidth, viewHeight);
    vec4 color = texture(colortex0, texcoord);
    if (pixel.x >= 0.5 && pixel.y >= 0.5) color = texture(colortex1, texcoord);
    else if (pixel.x < 0.5 && pixel.y < 0.5) color = vec4(vec3(texture(colortex2, texcoord).x / 64.0), 1.0);
    else if (pixel.y < 0.5) color = vec4(texcoord, 0.0, 1.0);
    outColor0 = color;
}
