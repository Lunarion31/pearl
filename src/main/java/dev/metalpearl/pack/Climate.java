package dev.metalpearl.pack;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.Holder;
import net.minecraft.tags.*;
import net.minecraft.world.level.biome.Biome;

/** What packs ask about a biome that the game no longer says outright. */
final class Climate {
  /** Old versions sorted biomes into these. Packs know them by their place, with CAT_ in front. */
  static final List<String> KINDS =
      List.of(
          "NONE", "TAIGA", "EXTREME_HILLS", "JUNGLE", "MESA", "PLAINS", "SAVANNA", "ICY", "THE_END",
          "BEACH", "FOREST", "OCEAN", "DESERT", "RIVER", "SWAMP", "MUSHROOM", "NETHER");

  // The first tag that fits decides.
  private static final Map<TagKey<Biome>, String> TAGS = new LinkedHashMap<>();

  static {
    TAGS.put(BiomeTags.IS_END, "THE_END");
    TAGS.put(BiomeTags.IS_NETHER, "NETHER");
    TAGS.put(BiomeTags.IS_CAVE, "NONE");
    TAGS.put(BiomeTags.IS_OCEAN, "OCEAN");
    TAGS.put(BiomeTags.IS_RIVER, "RIVER");
    TAGS.put(BiomeTags.IS_BEACH, "BEACH");
    TAGS.put(BiomeTags.IS_BADLANDS, "MESA");
    TAGS.put(BiomeTags.IS_SAVANNA, "SAVANNA");
    TAGS.put(BiomeTags.IS_JUNGLE, "JUNGLE");
    TAGS.put(BiomeTags.IS_TAIGA, "TAIGA");
    TAGS.put(BiomeTags.IS_FOREST, "FOREST");
    TAGS.put(BiomeTags.IS_HILL, "EXTREME_HILLS");
    TAGS.put(BiomeTags.IS_MOUNTAIN, "EXTREME_HILLS");
  }

  private static final Map<Biome, Float> RAINFALL = new ConcurrentHashMap<>();

  private Climate() {}

  static int kind(Holder<Biome> biome) {
    for (var tag : TAGS.entrySet())
      if (biome.is(tag.getKey())) return KINDS.indexOf(tag.getValue());
    return KINDS.indexOf(
        named(biome.unwrapKey().map(k -> k.identifier().getPath()).orElse("")));
  }

  /** The rest has no tag to go by, so its name has to do. */
  static String named(String biome) {
    if (biome.contains("desert")) return "DESERT";
    if (biome.contains("swamp")) return "SWAMP";
    if (biome.contains("mushroom")) return "MUSHROOM";
    if (biome.contains("snowy") || biome.contains("ice_")) return "ICY";
    if (biome.contains("shore")) return "BEACH";
    return biome.contains("plains") ? "PLAINS" : "NONE";
  }

  /** How wet a biome is, from 0 to 1, whatever the weather. The game keeps this to itself. */
  static float rainfall(Biome biome) {
    return RAINFALL.computeIfAbsent(
        biome,
        b -> {
          try {
            var climate = Biome.class.getDeclaredField("climateSettings");
            climate.setAccessible(true);
            var settings = climate.get(b);
            var downfall = settings.getClass().getDeclaredMethod("downfall");
            downfall.setAccessible(true);
            return (Float) downfall.invoke(settings);
          } catch (ReflectiveOperationException | RuntimeException e) {
            return 0.5f;
          }
        });
  }
}
