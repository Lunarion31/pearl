// The player picks these in settings.txt next to the pack.
#define VIEW 0 // [0 1 2 3] The picture, small buffers, see-through layers or dark corners
#define WARM // Warmer colors
//#define LINES // Dark lines across the picture
const float sunPathRotation = 0.0; // [-30.0 0.0 30.0]

// Switches only count when their own file asks for them.
#ifdef WARM
#endif
#ifdef LINES
#endif
