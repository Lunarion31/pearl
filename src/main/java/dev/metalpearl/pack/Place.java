package dev.metalpearl.pack;

/** Which part of a frame a pack is drawing. */
enum Place {
  /** The world seen from the sun. */
  SHADOW,
  WORLD,
  /** The moon, which the game draws just like the sun. */
  MOON,
  HAND,
  /** A hand that holds something see-through, such as stained glass. */
  HAND_WATER,
  /** What covers the eyes, such as fire or water. */
  SCREEN
}
