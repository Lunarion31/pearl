package dev.metalpearl.pack;

import java.util.*;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

/**
 * The numbers a pack gives to blocks, mobs and items in its .properties files. Whatever it does not
 * list reads as {@link #UNKNOWN}.
 *
 * @param blocks by the game's own number for the block state
 * @param layers blocks the pack wants drawn with others than the game does, by the same number
 */
record Ids(
    Map<Integer, Integer> blocks,
    Map<Integer, ChunkSectionLayer> layers,
    Map<EntityType<?>, Integer> entities,
    Map<Item, Integer> items) {
  static final int UNKNOWN = -1;

  /** Which file gives each value a pack can read its meaning. */
  static final Map<String, String> SOURCES =
      Map.of(
          "mc_Entity", "block.properties",
          "blockEntityId", "block.properties",
          "entityId", "entity.properties",
          "currentRenderedItemId", "item.properties",
          "heldItemId", "item.properties",
          "heldItemId2", "item.properties");

  /** The game has fewer layers by now than packs can name. */
  private static final Map<String, ChunkSectionLayer> LAYERS =
      Map.of(
          "layer.solid", ChunkSectionLayer.SOLID,
          "layer.cutout", ChunkSectionLayer.CUTOUT,
          "layer.cutout_mipped", ChunkSectionLayer.CUTOUT,
          "layer.translucent", ChunkSectionLayer.TRANSLUCENT,
          "layer.tripwire", ChunkSectionLayer.TRANSLUCENT);

  static Ids load(PackFiles files, Map<String, String> macros, List<String> notes)
      throws PackException {
    var layers = new HashMap<Integer, ChunkSectionLayer>();
    return new Ids(
        new Reader<>("block", BuiltInRegistries.BLOCK, notes).blocks(files, macros, layers),
        layers,
        new Reader<>("entity", BuiltInRegistries.ENTITY_TYPE, notes).plain(files, macros),
        new Reader<>("item", BuiltInRegistries.ITEM, notes).plain(files, macros));
  }

  int block(BlockState state) {
    return blocks.getOrDefault(Block.getId(state), UNKNOWN);
  }

  int entity(EntityType<?> type) {
    return entities.getOrDefault(type, UNKNOWN);
  }

  int item(Item item) {
    return items.getOrDefault(item, UNKNOWN);
  }

  /** A name in one of the files: minecraft:oak_log:axis=x,y without the last part for most. */
  private record Name(Identifier id, List<String> conditions) {
    /** Returns null for a name the game could not have. */
    static Name of(String word) {
      var parts = List.of(word.split(":"));
      boolean spaced = parts.size() > 1 && !parts.get(1).contains("=");
      var id = Identifier.tryParse(spaced ? parts.get(0) + ":" + parts.get(1) : parts.get(0));
      return id == null ? null : new Name(id, parts.subList(spaced ? 2 : 1, parts.size()));
    }
  }

  private interface Entry<T> {
    void add(int id, T thing, Name name, String word, Set<String> missing);
  }

  private static final class Reader<T> {
    private final String kind;
    private final Registry<T> registry;
    private final List<String> notes;
    private final Set<String> missing = new LinkedHashSet<>();

    Reader(String kind, Registry<T> registry, List<String> notes) {
      this.kind = kind;
      this.registry = registry;
      this.notes = notes;
    }

    Map<T, Integer> plain(PackFiles files, Map<String, String> macros) throws PackException {
      var out = new HashMap<T, Integer>();
      read(files, macros, Map.of(), (id, thing, name, word, missing) -> out.putIfAbsent(thing, id));
      return out;
    }

    /** Blocks may be picked by their properties. The first line that fits a state wins. */
    static Map<Integer, Integer> states(Block block, int id, Name name, Set<String> missing, String word) {
      var wanted = new HashMap<Property<?>, Set<Object>>();
      for (var condition : name.conditions) {
        var parts = condition.split("=", 2);
        var property = block.getStateDefinition().getProperty(parts[0]);
        if (property == null || parts.length < 2) {
          missing.add(word);
          return Map.of();
        }
        var values = wanted.computeIfAbsent(property, p -> new HashSet<>());
        for (var value : parts[1].split(","))
          property.getValue(value).ifPresentOrElse(values::add, () -> missing.add(word));
      }
      var out = new HashMap<Integer, Integer>();
      for (var state : block.getStateDefinition().getPossibleStates())
        if (wanted.entrySet().stream()
            .allMatch(e -> e.getValue().contains(state.getValue(e.getKey()))))
          out.put(Block.getId(state), id);
      return out;
    }

    Map<Integer, Integer> blocks(
        PackFiles files, Map<String, String> macros, Map<Integer, ChunkSectionLayer> layers)
        throws PackException {
      var out = new HashMap<Integer, Integer>();
      var moves = new HashMap<String, Entry<T>>();
      LAYERS.forEach(
          (key, layer) ->
              moves.put(
                  key,
                  (id, thing, name, word, missing) ->
                      states((Block) thing, id, name, missing, word)
                          .keySet()
                          .forEach(state -> layers.putIfAbsent(state, layer))));
      read(
          files,
          macros,
          moves,
          (id, thing, name, word, missing) ->
              states((Block) thing, id, name, missing, word).forEach(out::putIfAbsent));
      return out;
    }

    /**
     * @param special lines that give no number, by name
     */
    private void read(
        PackFiles files,
        Map<String, String> macros,
        Map<String, Entry<T>> special,
        Entry<T> usual)
        throws PackException {
      var path = kind + ".properties";
      var strange = new TreeSet<String>();
      var lines = PropertiesFile.lists(files, path, macros, strange);
      if (lines == null) return;
      if (!strange.isEmpty())
        notes.add("Followed only as far as it makes sense: " + PropertiesFile.some(strange));
      var odd = new ArrayList<String>();
      // What is listed by its own name counts more than any group it is in.
      var groups = new ArrayList<Runnable>();
      int numbers = 0;
      for (var line : lines.entrySet()) {
        var key = line.getKey();
        boolean numbered = key.matches(kind + "\\.-?\\d{1,9}");
        var entry = numbered ? usual : special.get(key);
        if (entry == null) {
          odd.add(key);
          continue;
        }
        int id = numbered ? Integer.parseInt(key.substring(kind.length() + 1)) : UNKNOWN;
        for (var word : line.getValue().split("\\s+")) {
          if (word.isEmpty()) continue;
          if (word.startsWith("%")) {
            var group = Name.of(word.substring(1));
            var tag =
                group == null ? null : registry.get(TagKey.create(registry.key(), group.id)).orElse(null);
            if (tag == null) missing.add(word);
            else
              groups.add(
                  // Not everything in a group has the property that a line asks for.
                  () -> tag.forEach(one -> entry.add(id, one.value(), group, word, new HashSet<>())));
            continue;
          }
          // Minecraft had numbers instead of names until 1.13.
          if (word.matches("\\d+(:.*)?")) {
            numbers++;
            continue;
          }
          var name = Name.of(word);
          var thing = name == null ? null : registry.getOptional(name.id).orElse(null);
          if (thing != null) entry.add(id, thing, name, word, missing);
          // Packs also list blocks of mods that are not here.
          else if (name == null || name.id.getNamespace().equals("minecraft")) missing.add(word);
        }
      }
      groups.forEach(Runnable::run);
      if (!odd.isEmpty()) notes.add(path + ": not supported yet: " + PropertiesFile.some(odd));
      if (numbers > 0) notes.add(path + ": " + numbers + " old numbers skipped, only names work");
      if (!missing.isEmpty()) notes.add(path + ": not in this Minecraft: " + PropertiesFile.some(missing));
    }
  }
}
