#version 130
// Squares are green if what they check holds and red if not. The bars below go from 0 to 1. A blue
// bar is not a number.
uniform sampler2D colortex0, colortex1, colortex6, gaux1, gaux2, noisetex, mine;
uniform float viewWidth, viewHeight;
uniform int frameCounter;
uniform vec3 cameraPosition, eyePosition, relativeEyePosition;
uniform ivec2 eyeBrightness, eyeBrightnessSmooth, atlasSize;
uniform float rainStrength, wetness, blindness, darknessFactor, darknessLightFactor, nightVision,
    screenBrightness, playerMood, endFlashIntensity, temperature;
uniform bool heavyFog;
// The game sets one of these, so the other keeps its value.
uniform float cloudHeight = 1.0, ours = 3.5;

// From shaders.properties.
uniform float eighth, rainFactor, inWastes, precipitation, moved;
uniform int whole;
uniform bool yes;
uniform vec2 pair;
uniform vec3 triple;
uniform vec4 four;

in vec2 texcoord;
out vec4 outColor0;

const vec3 RED = vec3(1.0, 0.0, 0.0), GREEN = vec3(0.0, 1.0, 0.0), BLUE = vec3(0.0, 0.0, 1.0);

bool shows(sampler2D picture, float x, float y, vec3 color) {
  return all(lessThan(abs(textureLod(picture, vec2(x, y), 0.0).rgb - color), vec3(0.02)));
}

bool holds(int i) {
  if (i == 0) return shows(gaux1, 0.25, 0.25, RED) && shows(gaux1, 0.75, 0.25, GREEN);
  if (i == 1) return shows(gaux1, 0.25, 0.75, BLUE) && shows(gaux1, 0.75, 0.75, vec3(1.0));
  // It has hard edges and starts over.
  if (i == 2) return shows(gaux1, 0.49, 0.25, RED) && shows(gaux1, 1.25, -0.25, BLUE);
  // This one is smooth and stops at its edges.
  if (i == 3) return shows(gaux2, 0.5, 0.5, vec3(0.5)) && shows(gaux2, 1.3, 0.5, vec3(1.0));
  if (i == 4) return shows(noisetex, 0.25, 0.25, RED) && shows(mine, 0.75, 0.25, GREEN);
  // A picture hides a buffer in the deferred pass only.
  if (i == 5) return shows(colortex1, 0.5, 0.5, vec3(1.0));
  if (i == 6) return shows(colortex6, 0.5, 0.5, vec3(0.25, 0.5, 0.75));
  if (i == 7) return atlasSize == ivec2(0);
  if (i == 8) return eighth == mod(float(frameCounter), 8.0);
  if (i == 9) return whole == 7 && yes;
  if (i == 10) return pair == vec2(2.0, 3.0);
  if (i == 11) return triple == vec3(2.0, 4.0, 6.0);
  if (i == 12) return four == vec4(1.0, 4.0, 9.0, 16.0);
  if (i == 13) return ours == 3.5;
  if (i == 14) return cloudHeight != 1.0;
  return distance(eyePosition + relativeEyePosition, cameraPosition) < 0.01;
}

float bar(int i) {
  if (i == 0) return rainStrength;
  if (i == 1) return rainFactor;
  if (i == 2) return wetness;
  if (i == 3) return eyeBrightness.x / 240.0;
  if (i == 4) return eyeBrightness.y / 240.0;
  if (i == 5) return eyeBrightnessSmooth.y / 240.0;
  if (i == 6) return blindness;
  if (i == 7) return darknessFactor;
  if (i == 8) return darknessLightFactor;
  if (i == 9) return nightVision;
  if (i == 10) return screenBrightness;
  if (i == 11) return playerMood;
  if (i == 12) return endFlashIntensity;
  if (i == 13) return cloudHeight / 256.0;
  if (i == 14) return inWastes;
  if (i == 15) return precipitation;
  if (i == 16) return temperature / 2.0;
  if (i == 17) return moved;
  if (i == 18) return heavyFog ? 1.0 : 0.0;
  return length(relativeEyePosition) / 8.0;
}

void main() {
  vec3 color = textureLod(colortex0, texcoord, 0.0).rgb;
  // Counted from the top left, with two rows of squares and twenty bars.
  vec2 at = vec2(texcoord.x, 1.0 - texcoord.y) * vec2(20.0, 25.0);
  if (at.x < 8.0 && at.y < 2.0) {
    vec2 inside = fract(at);
    if (all(greaterThan(inside, vec2(0.1))) && all(lessThan(inside, vec2(0.9))))
      color = holds(int(at.y) * 8 + int(at.x)) ? vec3(0.0, 0.7, 0.0) : vec3(0.9, 0.0, 0.0);
  } else if (at.x < 8.0 && at.y >= 3.0 && at.y < 23.0) {
    float value = bar(int(at.y) - 3);
    if (fract(at.y) > 0.2)
      color = isnan(value) ? vec3(0.0, 0.0, 0.9)
          : at.x / 8.0 < value ? vec3(0.95, 0.75, 0.1) : color * 0.3;
  }
  outColor0 = vec4(color, 1.0);
}
