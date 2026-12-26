uniform sampler2D lightmap;

vec3 lit(vec3 color, vec2 light) {
  return color * texture2D(lightmap, light).rgb;
}

// Minecraft measures fog as a distance from the eye.
vec3 fogged(vec3 color, vec3 view) {
  float fog = clamp((length(view) - gl_Fog.start) * gl_Fog.scale, 0.0, 1.0);
  return mix(color, gl_Fog.color.rgb, fog);
}
