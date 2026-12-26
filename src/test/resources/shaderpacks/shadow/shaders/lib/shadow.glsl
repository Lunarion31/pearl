const int shadowMapResolution = 2048;
const float shadowDistance = 96.0;
const float sunPathRotation = -30.0;
const bool shadowHardwareFiltering = true;

// Spends more of the map on what is close.
vec3 bent(vec3 clip) {
  return vec3(clip.xy / (length(clip.xy) * 0.9 + 0.1), clip.z * 0.5);
}
