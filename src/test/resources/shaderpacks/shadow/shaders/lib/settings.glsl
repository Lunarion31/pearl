// What the screen shows: 0 the lit world, 1 the shadow map, 2 its colors, 3 shadows worked out
// afterwards from the depth of the screen, 4 small copies of the map and its colors.
#define VIEW 0
#if VIEW == 4
const bool shadowtex0Mipmap = true;
const bool shadowcolor0Mipmap = true;
#endif
