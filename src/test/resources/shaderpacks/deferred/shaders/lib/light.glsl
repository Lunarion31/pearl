uniform sampler2D colortex4;
uniform vec3 shadowLightPosition;

vec3 lit(vec3 color, vec3 normal, vec2 light) {
  float sun = max(dot(normal, normalize(shadowLightPosition)), 0.0);
  vec3 sky = texture2D(colortex4, vec2(0.5, 0.9)).rgb;
  return color * (vec3(1.0, 0.8, 0.5) * light.x * light.x + (sky * 0.5 + sun * 0.7) * light.y);
}
