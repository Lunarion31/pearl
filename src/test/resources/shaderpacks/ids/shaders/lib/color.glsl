// Things without an id stay gray.
vec3 idColor(int id, vec3 none) {
  if (id == 1) return vec3(1.0, 0.0, 0.0);
  if (id == 2) return vec3(0.0, 1.0, 0.0);
  if (id == 3) return vec3(0.0, 0.0, 1.0);
  if (id == 4) return vec3(1.0, 1.0, 0.0);
  if (id == 5) return vec3(1.0, 0.0, 1.0);
  if (id == 6) return vec3(0.0, 1.0, 1.0);
  if (id == 7) return vec3(1.0);
  return vec3(dot(none, vec3(0.3)) * 0.5 + 0.1);
}
