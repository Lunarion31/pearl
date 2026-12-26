package dev.pearl.pack;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.function.UnaryOperator;
import java.util.regex.*;

/**
 * The settings a pack offers inside its own shaders, and the text of those shaders with the
 * player's choices filled in. Choices live next to the pack in a .txt file of the same name, so the
 * pack itself never changes.
 */
final class Options {
  /**
   * @param usual the value the pack ships with. A switch is either on or off.
   * @param values what it may become, or empty for any number
   */
  private record Option(boolean toggle, String usual, Set<String> values) {}

  /** What a profile sets, with the profiles it includes already in it. */
  private record Profile(Map<String, String> values, Set<String> withoutPrograms) {}

  static final String ON = "on";
  static final String OFF = "off";
  private static final Set<String> SWITCH = new LinkedHashSet<>(List.of(ON, OFF));

  /** The entry in the player's file that picks one of the pack's profiles. */
  static final String PROFILE = "profile";

  private static final Pattern SHADER = Pattern.compile(".+\\.(fsh|vsh|gsh|csh|tcs|tes)");
  private static final Pattern TOGGLE =
      Pattern.compile("(\\s*)(//+\\s*)?(#\\s*define\\s+(\\w+)\\s*(?://.*)?)");
  private static final Pattern VALUE =
      Pattern.compile("(\\s*#\\s*define\\s+(\\w+)\\s+)([-+\\w.]+)(\\s*//.*)");
  private static final Pattern CONST =
      Pattern.compile(
          "(\\s*const\\s+(?:float|int|bool)\\s+(\\w+)\\s*=\\s*)([-+\\w.]+)(\\s*;\\s*(?://.*)?)");
  private static final Pattern LIST = Pattern.compile("\\[([^\\]]*)]");
  private static final Pattern CHECKED = Pattern.compile("(?m)^\\s*#\\s*(?:el)?if(?:n?def)?\\b(.*)");
  private static final Pattern NAME = Pattern.compile("[A-Za-z_]\\w*");
  private static final Pattern NUMBER = Pattern.compile("[-+]?(\\d+\\.?\\d*|\\.\\d+)[fF]?");
  private static final Pattern CONSTANTS =
      Pattern.compile(
          "shadowMapResolution|shadowDistance|shadowDistanceRenderMul|shadowIntervalSize"
              + "|generateShadow(Color)?Mipmap|shadowHardwareFiltering[01]?"
              + "|shadow(tex|[cC]olor|)[0-7]?Mipmap|shadow(tex|color)[01]?(MinMag)?Nearest"
              + "|shadow[01]MinMagNearest|wetnessHalflife|drynessHalflife|eyeBrightnessHalflife"
              + "|centerDepthHalflife|sunPathRotation|ambientOcclusionLevel|superSamplingLevel"
              + "|noiseTextureResolution");

  private final PackFiles files;
  private final Map<String, String> texts = new HashMap<>();
  private final Map<String, Option> options = new TreeMap<>();
  // Offered with different usual values, so nobody can tell what a choice should replace.
  private final Set<String> unclear = new TreeSet<>();
  // A #define alone may be an ordinary constant. It is a switch once some file asks for it.
  private final Map<String, List<Option>> switches = new LinkedHashMap<>();
  private final Set<String> checked = new HashSet<>();
  private final Map<String, String> chosen = new TreeMap<>();
  private Map<String, Profile> profiles = Map.of();
  private String profile;
  private boolean picked;
  private Set<String> withoutPrograms = Set.of();

  private Options(PackFiles files) {
    this.files = files;
  }

  /**
   * @param choices the player's file, which does not have to exist
   * @param properties the pack's shaders.properties, for its profiles
   */
  static Options load(
      PackFiles files, Path choices, Map<String, String> properties, List<String> notes)
      throws PackException {
    var out = new Options(files);
    for (var folder : files.folders())
      for (var file : files.list(folder))
        if (SHADER.matcher(file).matches()) out.scan(folder + "/" + file);
    out.switches.keySet().retainAll(out.checked);
    out.switches.forEach((name, found) -> found.forEach(option -> out.offer(name, option)));
    out.options.keySet().removeAll(out.unclear);
    out.choose(read(choices), profiles(properties), choices.getFileName().toString(), notes);
    return out;
  }

  private static Map<String, String> read(Path choices) throws PackException {
    if (!Files.isRegularFile(choices)) return Map.of();
    var properties = new Properties();
    try (var in = Files.newBufferedReader(choices, StandardCharsets.UTF_8)) {
      properties.load(in);
    } catch (IOException | IllegalArgumentException e) {
      throw new PackException("Cannot read " + choices.getFileName(), e);
    }
    var out = new TreeMap<String, String>();
    properties.stringPropertyNames().forEach(n -> out.put(n, properties.getProperty(n).strip()));
    return out;
  }

  /** The pack's text with the choices filled in, or null for a missing file. Lines keep their number. */
  String read(String path) throws PackException {
    var text = text(path);
    if (text == null || chosen.isEmpty()) return text;
    var lines = text.split("\n", -1);
    for (int i = 0; i < lines.length; i++) lines[i] = fill(lines[i]);
    return String.join("\n", lines);
  }

  // Several programs load at once.
  private synchronized String text(String path) throws PackException {
    var key = path.replaceFirst("^/+", "");
    if (!texts.containsKey(key)) {
      var text = files.read(key);
      texts.put(key, text == null ? null : text.replace("\r\n", "\n").replace('\r', '\n'));
    }
    return texts.get(key);
  }

  private String fill(String line) {
    var toggle = TOGGLE.matcher(line);
    if (toggle.matches()) {
      var value = chosen.get(toggle.group(4));
      if (value == null || !options.get(toggle.group(4)).toggle) return line;
      return toggle.group(1) + (value.equals(ON) ? "" : "//") + toggle.group(3);
    }
    for (var pattern : List.of(VALUE, CONST)) {
      var match = pattern.matcher(line);
      if (!match.matches()) continue;
      var value = chosen.get(match.group(2));
      if (value != null && !options.get(match.group(2)).toggle)
        return match.group(1) + value + match.group(4);
    }
    return line;
  }

  /** Looks for options in a file and everything it includes. */
  private void scan(String path) throws PackException {
    var key = path.replaceFirst("^/+", "");
    if (texts.containsKey(key)) return;
    String text;
    try {
      text = text(key);
    } catch (PackException e) {
      // It only matters once a shader needs the file, and that says so with a line number.
      return;
    }
    if (text == null) return;
    var checks = CHECKED.matcher(text);
    while (checks.find()) {
      var names = NAME.matcher(checks.group(1));
      while (names.find()) checked.add(names.group());
    }
    for (var line : text.split("\n")) {
      var include = Source.INCLUDE.matcher(line);
      if (include.matches()) scan(Source.resolve("/" + key, Source.included(include)));
      var toggle = TOGGLE.matcher(line);
      if (toggle.matches()) {
        var usual = toggle.group(2) == null ? ON : OFF;
        switches
            .computeIfAbsent(toggle.group(4), n -> new ArrayList<>())
            .add(new Option(true, usual, SWITCH));
        continue;
      }
      var value = VALUE.matcher(line);
      if (value.matches()) {
        var list = LIST.matcher(value.group(4));
        if (list.find()) offer(value.group(2), option(value.group(3), list.group(1)));
        continue;
      }
      var constant = CONST.matcher(line);
      if (!constant.matches() || !CONSTANTS.matcher(constant.group(2)).matches()) continue;
      var list = LIST.matcher(constant.group(4));
      var usual = constant.group(3);
      if (list.find()) offer(constant.group(2), option(usual, list.group(1)));
      else if (usual.matches("true|false")) offer(constant.group(2), option(usual, "true false"));
      else offer(constant.group(2), new Option(false, usual, Set.of()));
    }
  }

  private static Option option(String usual, String list) {
    var values = new LinkedHashSet<>(List.of(list.strip().split("\\s+")));
    values.remove("");
    values.add(usual);
    return new Option(false, usual, values);
  }

  private void offer(String name, Option option) {
    var known = options.putIfAbsent(name, option);
    if (known == null || known.equals(option)) return;
    if (known.toggle != option.toggle || !known.usual.equals(option.usual)) {
      unclear.add(name);
      return;
    }
    var values = new LinkedHashSet<>(known.values);
    values.addAll(option.values);
    // One place without a list takes any number.
    boolean any = known.values.isEmpty() || option.values.isEmpty();
    options.put(name, new Option(known.toggle, known.usual, any ? Set.of() : values));
  }

  private static Map<String, Profile> profiles(Map<String, String> properties)
      throws PackException {
    var out = new LinkedHashMap<String, Profile>();
    if (properties == null) return out;
    for (var key : properties.keySet())
      if (key.matches("profile\\.\\w+") && !key.equals("profile.comment")) {
        var profile = new Profile(new LinkedHashMap<>(), new TreeSet<>());
        follow(key, properties, profile, new ArrayDeque<>());
        out.put(key.substring(8), profile);
      }
    return out;
  }

  private static void follow(
      String key, Map<String, String> properties, Profile out, Deque<String> open)
      throws PackException {
    if (open.contains(key))
      throw new PackException("/shaders.properties: " + key + " includes itself");
    var list = properties.get(key);
    if (list == null)
      throw new PackException("/shaders.properties: " + open.peek() + " includes missing " + key);
    open.push(key);
    for (var word : list.split("\\s+")) {
      if (word.isEmpty()) continue;
      var parts = word.split("[:=]", 2);
      if (word.startsWith("profile.")) follow(word, properties, out, open);
      else if (word.startsWith("!program.")) out.withoutPrograms.add(word.substring(9));
      else if (word.startsWith("!")) out.values.put(word.substring(1), OFF);
      else out.values.put(parts[0], parts.length == 1 ? ON : parts[1]);
    }
    open.pop();
  }

  private void choose(
      Map<String, String> choices,
      Map<String, Profile> profiles,
      String file,
      List<String> notes) {
    this.profiles = profiles;
    var wanted = new LinkedHashMap<String, String>();
    var name = choices.get(PROFILE);
    boolean picked = name != null && !options.containsKey(PROFILE);
    if (picked && profiles.containsKey(name)) {
      var odd = new LinkedHashMap<String, String>();
      profiles.get(name).values.forEach(
          (option, value) -> (allows(option, value) ? wanted : odd).put(option, value));
      if (!odd.isEmpty())
        notes.add(
            "Profile " + name + " sets what the shaders do not offer: "
                + PropertiesFile.some(odd.keySet()));
    } else if (picked)
      notes.add(
          file + ": there is no profile " + name
              + (profiles.isEmpty() ? "" : ", only " + String.join(", ", profiles.keySet())));
    choices.forEach(
        (option, value) -> {
          if (picked && option.equals(PROFILE)) return;
          if (allows(option, value)) wanted.put(option, value);
          else if (unclear.contains(option))
            notes.add(file + ": the shaders disagree about " + option + ", so it cannot change");
          else if (!options.containsKey(option)) notes.add(file + ": there is no option " + option);
          else
            notes.add(
                file + ": " + option + " cannot be " + value + ", only "
                    + (options.get(option).values.isEmpty()
                        ? "a number"
                        : String.join(", ", options.get(option).values)));
        });
    wanted.forEach(
        (option, value) -> {
          var known = options.get(option);
          var clean = clean(known, value);
          if (!clean.equals(known.usual)) chosen.put(option, clean);
        });
    this.picked = picked && profiles.containsKey(name);
    profile = this.picked ? name : fitting(this::value);
    if (profile != null) withoutPrograms = profiles.get(profile).withoutPrograms;
  }

  /** The profile that says the most of those these values belong to, or null. */
  String fitting(UnaryOperator<String> values) {
    return profiles.entrySet().stream()
        .filter(p -> fits(p.getValue(), values))
        .max(
            Comparator.comparingInt(
                (Map.Entry<String, Profile> p) -> p.getValue().values.size()
                    + p.getValue().withoutPrograms.size()))
        .map(Map.Entry::getKey)
        .orElse(null);
  }

  /** Other mods write switches as true and false. */
  private static String clean(Option option, String value) {
    return !option.toggle ? value : value.matches("on|true") ? ON : OFF;
  }

  private boolean allows(String name, String value) {
    var option = options.get(name);
    if (option == null) return false;
    if (option.toggle) return value.matches("on|off|true|false");
    return option.values.isEmpty()
        ? NUMBER.matcher(value).matches()
        : option.values.contains(value);
  }

  private boolean fits(Profile profile, UnaryOperator<String> values) {
    return profile.values.entrySet().stream()
        .allMatch(
            e ->
                allows(e.getKey(), e.getValue())
                    && values
                        .apply(e.getKey())
                        .equals(clean(options.get(e.getKey()), e.getValue())));
  }

  /** What an option is set to. */
  String value(String name) {
    return chosen.getOrDefault(name, options.get(name).usual);
  }

  /** What an option can become, or nothing if it cannot be offered as a list. */
  List<String> values(String name) {
    var option = options.get(name);
    return option == null ? List.of() : List.copyOf(option.values);
  }

  /** What the pack ships an option with. */
  String usual(String name) {
    return options.get(name).usual;
  }

  /** Whether an option is either on or off. */
  boolean toggles(String name) {
    return options.get(name).toggle;
  }

  Set<String> names() {
    return Collections.unmodifiableSet(options.keySet());
  }

  /** The names of the pack's profiles, in its order. */
  List<String> profiles() {
    return List.copyOf(profiles.keySet());
  }

  /** What a profile sets, as far as the shaders offer it. */
  Map<String, String> profile(String name) {
    var out = new LinkedHashMap<String, String>();
    profiles.get(name).values.forEach(
        (option, value) -> { if (allows(option, value)) out.put(option, clean(options.get(option), value)); });
    return out;
  }

  /** Whether the player's file names the profile. Otherwise it only happens to fit. */
  boolean picked() {
    return picked;
  }

  /** What #if in a .properties file sees. Switches that are off do not exist there. */
  Map<String, String> macros() {
    var out = new HashMap<String, String>();
    for (var name : options.keySet()) {
      var value = value(name);
      if (options.get(name).toggle) {
        if (value.equals(ON)) out.put(name, "");
      } else out.put(name, value);
    }
    return out;
  }

  /** Every option as a number, for conditions that name switches directly. */
  Map<String, String> conditions() {
    var out = new HashMap<>(Map.of("true", "1", "false", "0"));
    for (var name : options.keySet()) {
      var value = value(name);
      out.put(name, value.equals(ON) || value.equals("true") ? "1"
          : value.equals(OFF) || value.equals("false") ? "0" : value);
    }
    return out;
  }

  /** Programs the current profile leaves out. */
  Set<String> withoutPrograms() {
    return withoutPrograms;
  }

  /** What differs from the pack as it ships. */
  Map<String, String> chosen() {
    return Collections.unmodifiableMap(chosen);
  }

  /** The profile the current values belong to, or null. */
  String profile() {
    return profile;
  }
}
