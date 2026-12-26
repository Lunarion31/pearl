uniform ivec3 cameraPositionInt;
uniform vec3 cameraPositionFract;

// Where a place, seen from the camera, is in the images. They move with it by whole blocks.
vec3 inImages(vec3 place) {
  return place + cameraPositionFract + float(SIZE / 2);
}

bool inside(vec3 at) {
  return all(greaterThanEqual(at, vec3(0.0))) && all(lessThan(at, vec3(SIZE)));
}
