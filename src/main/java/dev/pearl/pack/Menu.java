package dev.pearl.pack;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * The settings of a pack as it wants them shown: its pages from shaders.properties and its names
 * for everything from shaders/lang. Changes stay in here until {@link #save}.
 */
final class Menu {
  enum Kind { GAP, PROFILE, PAGE, OPTION }

  /** One place on a page. Those of a kind that needs no name have an empty one. */
  record Item(Kind kind, String name) {
    static final Item GAP = new Item(Kind.GAP, ""), PROFILE = new Item(Kind.PROFILE, "");
  }

  record Page(int columns, List<Item> items) {}

  /** The first page. */
  static final String MAIN = "";

  private static final String ENGLISH = "en_us";
  private static final int COLUMNS = 2, MOST_COLUMNS = 6;

  private final Path file;
  private final Options options;
  private final Map<String, Page> pages = new HashMap<>();
  private final Set<String> sliders = new HashSet<>();
  private final Map<String, String> words;
  // What is not as the pack ships it.
  private final Map<String, String> changed = new TreeMap<>();
  // The profile the player asked for by name, as long as nothing differs from it.
  private String picked;
  private boolean dirty;

  private Menu(Path file, Options options, Map<String, String> entries, Map<String, String> words) {
    this.file = file;
    this.options = options;
    this.words = words;
    changed.putAll(options.chosen());
    if (options.picked() && follows(options.profile())) picked = options.profile();
    for (var word : entries.getOrDefault("sliders", "").split("\\s+")) sliders.add(word);
    arrange(entries);
  }

  /**
   * Reads the settings of one pack. This goes through all its shaders, so not on a thread that has
   * to draw, and with {@link PackLoader#STACK}.
   *
   * @param language as the game names it, for example en_us
   */
  static Menu load(Path shaderpacks, String name, String language) throws PackException {
    try (var files = PackFiles.open(shaderpacks, name)) {
      var known = new HashMap<>(Pack.MACROS);
      var plain = PropertiesFile.read(files, Rules.FILE, known);
      known.putAll(Rules.features(plain));
      plain = PropertiesFile.read(files, Rules.FILE, known);
      var file = Pack.choices(shaderpacks, name);
      var options = Options.load(files, file, plain, new ArrayList<>());
      known.putAll(options.macros());
      var entries = PropertiesFile.read(files, Rules.FILE, known);
      return new Menu(
          file, options, entries == null ? Map.of() : entries, words(files, language));
    }
  }

  /** The pack's own words, in English where it does not speak the player's language. */
  private static Map<String, String> words(PackFiles files, String language) throws PackException {
    var out = new HashMap<String, String>();
    var there = Objects.requireNonNullElse(files.list("lang"), List.<String>of());
    for (var wanted : new String[] {ENGLISH, language.toLowerCase(Locale.ROOT)})
      for (var file : there)
        if (file.toLowerCase(Locale.ROOT).equals(wanted + ".lang"))
          for (var line : files.read("lang/" + file).split("\\R")) {
            int split = line.indexOf('=');
            if (split > 0 && !line.stripLeading().startsWith("#"))
              out.put(line.substring(0, split).strip(), line.substring(split + 1).stripLeading());
          }
    return out;
  }

  private void arrange(Map<String, String> entries) {
    var placed = new HashSet<String>();
    var whole = new ArrayList<String>();
    for (var entry : entries.entrySet()) {
      var key = entry.getKey();
      if (!key.equals("screen") && !key.startsWith("screen.") || key.endsWith(".columns")) continue;
      var name = key.equals("screen") ? MAIN : key.substring(7);
      var items = new ArrayList<Item>();
      for (var word : entry.getValue().split("\\s+")) {
        if (word.isEmpty()) continue;
        if (word.equals("*")) {
          // What belongs here is only known once all pages are read.
          items.add(null);
          whole.add(name);
        } else if (word.equals("<profile>"))
          items.add(options.profiles().isEmpty() ? Item.GAP : Item.PROFILE);
        else if (word.matches("\\[.+]"))
          items.add(new Item(Kind.PAGE, word.substring(1, word.length() - 1)));
        else {
          // One the shaders do not have keeps its place, or the others would move.
          items.add(offered(word) ? new Item(Kind.OPTION, word) : Item.GAP);
          placed.add(word);
        }
      }
      var columns = entries.getOrDefault(key + ".columns", "" + COLUMNS);
      pages.put(
          name,
          new Page(
              columns.matches("[1-9]") ? Math.min(Integer.parseInt(columns), MOST_COLUMNS) : COLUMNS,
              items));
    }
    var others =
        options.names().stream()
            .filter(o -> !placed.contains(o) && offered(o))
            .map(o -> new Item(Kind.OPTION, o))
            .toList();
    if (!pages.containsKey(MAIN)) {
      var items = new ArrayList<Item>();
      if (!options.profiles().isEmpty()) items.addAll(List.of(Item.PROFILE, Item.GAP));
      items.addAll(others);
      pages.put(MAIN, new Page(COLUMNS, items));
    }
    for (var name : whole) {
      var items = pages.get(name).items;
      for (int at; (at = items.indexOf(null)) >= 0; ) {
        items.remove(at);
        items.addAll(at, others);
      }
    }
    // A page that is only talked about is no use.
    for (var page : pages.values())
      page.items.replaceAll(
          i -> i.kind == Kind.PAGE && !pages.containsKey(i.name) ? Item.GAP : i);
  }

  private boolean offered(String option) {
    return options.values(option).size() > 1;
  }

  /** Whether there is anything to set. */
  boolean empty() {
    return pages.values().stream().flatMap(p -> p.items.stream()).allMatch(Item.GAP::equals);
  }

  Page page(String name) {
    return pages.get(name);
  }

  /** What the pack calls something. */
  String title(Item item) {
    return switch (item.kind) {
      case GAP -> "";
      case PROFILE -> "Profile";
      case PAGE -> words.getOrDefault("screen." + item.name, item.name);
      case OPTION -> words.getOrDefault("option." + item.name, item.name);
    };
  }

  /** What the pack explains about something, or an empty text. */
  String about(Item item) {
    return switch (item.kind) {
      case GAP -> "";
      case PROFILE -> words.getOrDefault("profile.comment", "");
      case PAGE -> words.getOrDefault("screen." + item.name + ".comment", "");
      case OPTION -> words.getOrDefault("option." + item.name + ".comment", "");
    };
  }

  /** What the pack calls one value of an option. Switches are {@link Options#ON} and OFF. */
  String title(String option, String value) {
    return words.getOrDefault("prefix." + option, "")
        + words.getOrDefault("value." + option + "." + value, value)
        + words.getOrDefault("suffix." + option, "");
  }

  /** The profile that applies, or null if the settings belong to none. */
  String profile() {
    return picked != null ? picked : options.fitting(this::value);
  }

  String profileTitle(String profile) {
    return words.getOrDefault("profile." + profile, profile);
  }

  List<String> profiles() {
    return options.profiles();
  }

  void pick(String profile) {
    options.profile(profile).forEach(this::put);
    picked = profile;
    dirty = true;
  }

  boolean toggles(String option) {
    return options.toggles(option);
  }

  boolean slides(String option) {
    return sliders.contains(option) && values(option).size() > 1;
  }

  List<String> values(String option) {
    return options.values(option);
  }

  String usual(String option) {
    return options.usual(option);
  }

  String value(String option) {
    return changed.getOrDefault(option, options.usual(option));
  }

  void set(String option, String value) {
    if (value.equals(value(option))) return;
    put(option, value);
    if (picked != null && !follows(picked)) picked = null;
    dirty = true;
  }

  private void put(String option, String value) {
    if (value.equals(options.usual(option))) changed.remove(option);
    else changed.put(option, value);
  }

  private boolean follows(String profile) {
    return options.profile(profile).entrySet().stream()
        .allMatch(e -> value(e.getKey()).equals(e.getValue()));
  }

  /** Everything as the pack ships it. */
  void reset() {
    dirty |= picked != null || !changed.isEmpty();
    changed.clear();
    picked = null;
  }

  /**
   * Writes what differs from the pack to the player's file, where the loader finds it. Lines that
   * have nothing to do with the settings shown here stay.
   */
  void save() throws IOException {
    if (!dirty) return;
    var lines = new LinkedHashMap<String, String>();
    // Nothing keeps a pack from having an option of that name.
    boolean named = picked != null && !options.names().contains(Options.PROFILE);
    if (named) lines.put(Options.PROFILE, picked);
    var from = named ? options.profile(picked) : Map.<String, String>of();
    changed.forEach((name, value) -> { if (!value.equals(from.get(name))) lines.put(name, value); });
    // The profile may move an option away from what the pack ships, and the player back again.
    from.forEach((name, value) -> { if (!value(name).equals(value)) lines.put(name, value(name)); });
    var out = new ArrayList<String>();
    if (Files.exists(file))
      for (var line : Files.readAllLines(file)) {
        var name = line.strip().split("[=:\\s]", 2)[0];
        if (!name.equals(Options.PROFILE) && !options.names().contains(name)) out.add(line);
      }
    lines.forEach((name, value) -> out.add(name + "=" + value));
    replace(file, out);
    dirty = false;
  }

  /** The loader must never see half of a file. */
  static void replace(Path file, List<String> lines) throws IOException {
    var next = file.resolveSibling(file.getFileName() + ".new");
    Files.writeString(
        next, lines.isEmpty() ? "" : String.join("\n", lines) + "\n", StandardCharsets.UTF_8);
    Files.move(next, file, StandardCopyOption.REPLACE_EXISTING);
  }
}
