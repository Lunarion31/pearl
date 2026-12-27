package dev.pearl;

import net.minecraft.resources.Identifier;

/**
 * A corner of terrain takes 28 bytes in this version. Light fills only half of its four, and
 * terrain is never see-through by its color. Pearl keeps what packs ask for in there, so the game's
 * own shader must not look.
 */
final class Corners {
  private Corners() {}

  static String hide(Identifier shader, String text) {
    if (!shader.toString().equals("minecraft:core/terrain")) return text;
    int main = text.indexOf("void main(");
    if (main < 0) return text;
    return text.substring(0, main)
        + """
          #define UV2 (UV2 & 255)
          #define Color vec4(Color.rgb, 1.0)
          """
        + text.substring(main);
  }
}
