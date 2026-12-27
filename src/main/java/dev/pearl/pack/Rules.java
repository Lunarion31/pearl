package dev.pearl.pack;

import com.mojang.renderpearl.api.pipeline.*;
import java.util.*;
import java.util.regex.*;

/**
 * What a pack decides in shaders.properties, for the shaders of one dimension. Programs go by their
 * plain names here. Whatever this version cannot follow ends up in the notes.
 */
final class Rules {
  static final String FILE = "shaders.properties";

  /**
   * Which pixels stay, by their alpha.
   *
   * @param operator a comparison in GLSL, or empty if every pixel stays
   */
  record Alpha(String operator, String reference) {
    static final Alpha OFF = new Alpha("", "0.0");

    static Alpha atLeast(String cutoff) {
      return cutoff.isEmpty() ? OFF : new Alpha(">=", cutoff);
    }

    /** The condition under which a pixel goes, or null. */
    String discards(String color) {
      return operator.isEmpty() ? null : "!(" + color + ".a " + operator + " " + reference + ")";
    }
  }

  /** The part of its buffers a pass draws, as fractions. */
  record Area(float scale, float x, float y) {
    static final Area ALL = new Area(1, 0, 0);
  }

  /** The size of a buffer, in pixels or as a fraction of the screen. */
  record Size(float width, float height, boolean widthInPixels, boolean heightInPixels) {
    static final Size SCREEN = new Size(1, 1, false, false);

    int width(int screen) {
      return pixels(width, widthInPixels, screen);
    }

    int height(int screen) {
      return pixels(height, heightInPixels, screen);
    }

    private static int pixels(float value, boolean pixels, int screen) {
      return Math.clamp(Math.round(pixels ? value : value * screen), 1, LARGEST);
    }
  }

  private static final int LARGEST = 16384;
  private static final int EVERY = -1;

  /** Things a pack may switch, and what they are if it does not. */
  private static final Map<String, Boolean> SWITCHES = new HashMap<>();

  static {
    for (var name :
        List.of(
            "sun", "moon", "stars", "sky", "vignette", "underwaterOverlay", "shadow.enabled",
            "shadowTerrain", "shadowTranslucent", "shadowEntities", "shadowBlockEntities",
            "oldHandLight")) SWITCHES.put(name, true);
    for (var name :
        List.of("shadowPlayer", "oldLighting", "separateAo", "beacon.beam.depth", "rain.depth"))
      SWITCHES.put(name, false);
  }

  /**
   * Settings, and the values that ask for what happens here anyway. The game has no lights in hand
   * or distant terrain of other mods to switch, and each mob always brings its own ids. Packs draw
   * their own fog, and textures are never filtered along a slope.
   */
  private static final Pattern USUAL =
      Pattern.compile(
          "(dynamicHandLight|separateEntityDraws|allowConcurrentCompute|supportsColorCorrection"
              + "|dhShadow\\.enabled|breaksAnisotropy)=(true|false)|dhClouds=\\w+|fog=\\w+"
              + "|(frustum|occlusion)\\.culling=true"
              + "|(voxelizeLightBlocks|backFace\\.\\w+)=false");

  // Only a settings screen needs most of these.
  private static final String FINE =
      "(screen|sliders|profile|version)(\\..+)?|iris\\.features\\.optional";

  /** Iris features this version also has. Packs may refuse to run without some. */
  private static final Set<String> FEATURES =
      Set.of("PER_BUFFER_BLENDING", "ENTITY_TRANSLUCENT", "BLOCK_EMISSION_ATTRIBUTE",
          "REVERSED_CULLING", "CUSTOM_IMAGES", "COMPUTE_SHADERS", "SSBO",
          "SEPARATE_HARDWARE_SAMPLERS", "HIGHER_SHADOWCOLOR");

  private static final Pattern WORD = Pattern.compile("(?<![\\w.])[A-Za-z_]\\w*");

  private static final Map<String, String> COMPARISONS =
      Map.of(
          "LESS", "<",
          "EQUAL", "==",
          "LEQUAL", "<=",
          "LESS_EQUAL", "<=",
          "GREATER", ">",
          "NOTEQUAL", "!=",
          "GEQUAL", ">=",
          "GREATER_EQUAL", ">=",
          "ALWAYS", "");

  private final String folder;
  private final Map<String, Boolean> switches = new HashMap<>();
  private final Set<String> disabled = new TreeSet<>();
  private final Map<String, Alpha> alphas = new HashMap<>();
  private final Map<String, Map<Integer, Optional<BlendFunction>>> blends = new HashMap<>();
  private final Map<String, Area> areas = new HashMap<>();
  private final Map<String, Map<Integer, Boolean>> flips = new TreeMap<>();
  private final Map<Integer, Size> sizes = new TreeMap<>();
  private final Textures textures = new Textures();
  private final Map<String, Store> stores = new LinkedHashMap<>();
  private final Map<Integer, Storage> storages = new TreeMap<>();
  private Values values = Values.NONE;
  private String clouds;
  private String particles;
  private String shadows = "true";
  private boolean particlesEarly;

  private Rules(String folder) {
    this.folder = folder;
  }

  /** A pack that decides nothing. */
  static final Rules NONE = new Rules("");

  /**
   * @param plain the file read without the options, or null if the pack has none
   * @param full the same with the options as macros
   */
  static Rules load(
      PackFiles files,
      Map<String, String> plain,
      Map<String, String> full,
      Options options,
      String folder,
      List<String> notes)
      throws PackException {
    var out = new Rules(folder);
    options.withoutPrograms().forEach(p -> out.disable(p, true));
    if (plain == null) return out;
    var entries = new LinkedHashMap<>(full);
    // These may not depend on an option.
    for (var name : List.of("oldLighting", "separateAo")) {
      entries.remove(name);
      if (plain.containsKey(name)) entries.put(name, plain.get(name));
    }
    var lines = new LinkedHashMap<String, String>();
    entries.forEach((key, value) -> { if (Values.KEY.matcher(key).matches()) lines.put(key, value); });
    entries.keySet().removeAll(lines.keySet());
    var unknown = new ArrayList<String>();
    var odd = new ArrayList<String>();
    var chosen = options.macros();
    // Sizes may go by the name of an option.
    entries.replaceAll(
        (key, value) ->
            key.matches("(size\\.buffer|scale|image|bufferObject)\\..+")
                ? WORD.matcher(value)
                    .replaceAll(w -> Matcher.quoteReplacement(chosen.getOrDefault(w.group(), w.group())))
                : value);
    // An entry with a folder in it says more than one without, so it comes last.
    entries.entrySet().stream()
        .sorted(Comparator.comparing(e -> e.getKey().contains("/")))
        .forEachOrdered(
            e -> {
              if (e.getKey().matches(FINE)) return;
              Boolean known =
                  e.getKey().matches("(texture|customTexture)\\..+")
                      ? out.textures.add(files, e.getKey(), e.getValue(), notes)
                      : e.getKey().startsWith("bufferObject.")
                          ? out.store(files, e.getKey(), e.getValue(), notes)
                          : out.follow(e.getKey(), e.getValue(), options);
              if (known == null) unknown.add(e.getKey());
              else if (!known) odd.add(e.getKey() + "=" + e.getValue());
            });
    var needed = full.getOrDefault("iris.features.required", "").strip();
    if (!needed.isEmpty()) {
      var missing =
          Arrays.stream(needed.split("\\s+")).filter(f -> !FEATURES.contains(f)).toList();
      if (!missing.isEmpty())
        throw new PackException(
            "The pack needs what is not supported yet: " + String.join(", ", missing));
    }
    if (!unknown.isEmpty())
      notes.add(FILE + ": not supported yet: " + PropertiesFile.some(unknown));
    if (!odd.isEmpty()) notes.add(FILE + ": makes no sense here: " + PropertiesFile.some(odd));
    var wrong = new ArrayList<String>();
    out.values = Values.load(lines, chosen, wrong);
    if (!wrong.isEmpty())
      notes.add(FILE + ": cannot be calculated: " + PropertiesFile.some(wrong));
    return out;
  }

  private Boolean store(PackFiles files, String key, String value, List<String> notes) {
    var slot = key.substring(key.indexOf('.') + 1);
    if (!slot.matches("\\d") || Integer.parseInt(slot) >= Storage.MOST) return false;
    try {
      var storage = Storage.of(files, value);
      if (storage != null) storages.put(Integer.parseInt(slot), storage);
      return storage != null;
    } catch (PackException e) {
      notes.add(FILE + ": " + key + " is left out: " + e.getMessage());
      return true;
    }
  }

  /**
   * Names that tell a pack which of the features it asks for are there.
   *
   * @param entries of shaders.properties, or null if the pack has none
   */
  static Map<String, String> features(Map<String, String> entries) {
    var out = new HashMap<String, String>();
    if (entries == null) return out;
    for (var list : List.of("iris.features.optional", "iris.features.required"))
      for (var name : entries.getOrDefault(list, "").strip().split("\\s+"))
        if (FEATURES.contains(name)) out.put("IRIS_FEATURE_" + name, "");
    return out;
  }

  /** Returns null for an entry this version does not know and false for a value that is wrong. */
  private Boolean follow(String key, String value, Options options) {
    if (key.equals("iris.features.required") || USUAL.matcher(key + "=" + value).matches())
      return true;
    if (SWITCHES.containsKey(key)) {
      if (!value.matches("true|false")) return false;
      switches.put(key, value.equals("true"));
      return true;
    }
    if (key.matches("(sun|moon|stars|sky)\\.enabled")) {
      // Unlike the short names, these may go by an option.
      var enabled = PropertiesFile.evaluate(value, options.conditions());
      if (enabled != null) switches.put(key.substring(0, key.indexOf('.')), enabled);
      return enabled != null;
    }
    if (key.equals("clouds")) {
      if (!value.matches("off|fast|fancy")) return false;
      clouds = value;
      return true;
    }
    if (key.equals("shadow.culling")) {
      if (!value.matches("true|false|reversed")) return false;
      shadows = value;
      return true;
    }
    if (key.equals("particles.ordering")) {
      if (!value.matches("mixed|before|after")) return false;
      particles = value;
      return true;
    }
    if (key.equals("particles.before.deferred")) {
      if (!value.matches("true|false")) return false;
      particlesEarly = value.equals("true");
      return true;
    }
    if (key.startsWith("image.")) {
      var store = Store.of(key.substring(6), Store.OWN + stores.size(), value);
      if (store == null) return false;
      if (stores.size() == Store.MOST) return null;
      stores.put(store.name(), store);
      return true;
    }
    var parts = key.split("\\.");
    if (parts.length == 3 && parts[0].equals("program") && parts[2].equals("enabled")) {
      var enabled = PropertiesFile.evaluate(value, options.conditions());
      if (enabled != null) disable(parts[1], !enabled);
      return enabled != null;
    }
    if (parts.length == 3 && key.startsWith("size.buffer.")) return readSize(parts[2], value);
    if (parts.length < 2 || !parts[0].matches("alphaTest|blend|scale|flip")) return null;
    var program = program(parts[1]);
    if (program == null) return true;
    boolean full = fullScreen(program);
    return switch (parts[0]) {
      case "alphaTest" ->
          parts.length > 2 || full && !value.matches("off|false")
              ? null
              : (Boolean) readAlpha(program, value);
      case "blend" -> parts.length > 3 ? null : (Boolean) readBlend(program, parts, value);
      case "scale" -> parts.length > 2 || !full ? null : (Boolean) readScale(program, value);
      default -> parts.length != 3 || !full ? null : (Boolean) readFlip(program, parts[2], value);
    };
  }

  static boolean fullScreen(String program) {
    return !program.startsWith("gbuffers_") && !Pack.drawsShadow(program);
  }

  /** Returns null for a program of another dimension. */
  private String program(String path) {
    int slash = path.lastIndexOf('/');
    return slash < 0 || path.substring(0, slash).equals(folder) ? path.substring(slash + 1) : null;
  }

  /** Switching off is the one thing that never reaches from shaders into a dimension's folder. */
  private void disable(String path, boolean off) {
    var program = program(path);
    if (program == null || path.indexOf('/') < 0 && !folder.isEmpty()) return;
    if (off) disabled.add(program);
    else disabled.remove(program);
  }

  private boolean readAlpha(String program, String value) {
    var words = value.split("\\s+");
    var test = words[0].replaceFirst("^GL_", "");
    // Packs write both words, and Iris takes both.
    if (value.matches("off|false")) alphas.put(program, Alpha.OFF);
    else if (words.length > 2 || words.length == 2 && !words[1].matches("\\d+\\.?\\d*|\\.\\d+"))
      return false;
    else if (test.equals("NEVER")) alphas.put(program, new Alpha("<", "-1e9"));
    else if (test.equals("ALWAYS")) alphas.put(program, Alpha.OFF);
    else if (words.length == 1 || !COMPARISONS.containsKey(test)) return false;
    else
      alphas.put(
          program, new Alpha(COMPARISONS.get(test), "" + Float.parseFloat(words[1])));
    return true;
  }

  private boolean readBlend(String program, String[] parts, String value) {
    int buffer = EVERY;
    if (parts.length == 3) {
      var name = parts[2].replaceFirst("^shadowcolor(?=[0-7]$)", "colortex");
      buffer = name.equals(parts[2]) == Pack.colorsShadow(program) ? -1 : Pack.buffer(name);
      if (buffer < 0) return false;
    }
    Optional<BlendFunction> function = Optional.empty();
    if (!value.equals("off")) {
      var factors = new ArrayList<BlendFactor>();
      for (var word : value.split("\\s+")) {
        var name = word.replaceFirst("^GL_", "");
        if (name.contains("CONSTANT")) return false;
        try {
          factors.add(BlendFactor.valueOf(name));
        } catch (IllegalArgumentException e) {
          return false;
        }
      }
      if (factors.size() != 2 && factors.size() != 4) return false;
      function =
          Optional.of(
              factors.size() == 2
                  ? new BlendFunction(factors.get(0), factors.get(1))
                  : new BlendFunction(
                      factors.get(0), factors.get(1), factors.get(2), factors.get(3)));
    }
    blends.computeIfAbsent(program, p -> new HashMap<>()).put(buffer, function);
    return true;
  }

  private boolean readScale(String program, String value) {
    var words = value.split("\\s+");
    if (words.length != 1 && words.length != 3) return false;
    var numbers = new float[3];
    for (int i = 0; i < words.length; i++) {
      if (!words[i].matches("\\d+\\.?\\d*|\\.\\d+")) return false;
      numbers[i] = Float.parseFloat(words[i]);
      if (numbers[i] > 1) return false;
    }
    if (numbers[0] == 0 || numbers[0] + Math.max(numbers[1], numbers[2]) > 1.0001) return false;
    areas.put(program, new Area(numbers[0], numbers[1], numbers[2]));
    return true;
  }

  private boolean readFlip(String program, String buffer, String value) {
    int index = Pack.buffer(buffer);
    if (index < 0 || !value.matches("true|false")) return false;
    flips.computeIfAbsent(program, p -> new TreeMap<>()).put(index, value.equals("true"));
    return true;
  }

  private Boolean readSize(String buffer, String value) {
    int index = Pack.buffer(buffer);
    if (index < 0) return null;
    var words = value.split("\\s+");
    if (words.length != 2) return false;
    var numbers = new float[2];
    for (int i = 0; i < 2; i++) {
      if (!words[i].matches("\\d{1,5}(\\.\\d*)?|\\.\\d+")) return false;
      numbers[i] = Float.parseFloat(words[i]);
      if (numbers[i] == 0 || numbers[i] > (words[i].contains(".") ? 8 : LARGEST)) return false;
    }
    sizes.put(
        index, new Size(numbers[0], numbers[1], !words[0].contains("."), !words[1].contains(".")));
    return true;
  }

  /** Pictures that take the place of samplers. */
  Textures textures() {
    return textures;
  }

  /** The images the pack keeps for itself. */
  Collection<Store> stores() {
    return stores.values();
  }

  /** Makes up an image that shaders use without a line for it. Returns false if there is one. */
  boolean lend(Stage.Variable image) {
    if (stores.containsKey(image.name())
        || stores.size() == Store.MOST
        || !image.array().isEmpty()
        || !image.type().matches("[iu]?image[23]D")) return false;
    stores.put(image.name(), Store.blank(image, Store.OWN + stores.size()));
    return true;
  }

  /** The memory its programs share, by its slot. */
  Map<Integer, Storage> storages() {
    return storages;
  }

  /** What the pack calculates itself. */
  Values values() {
    return values;
  }

  boolean on(String name) {
    return switches.getOrDefault(name, SWITCHES.get(name));
  }

  /**
   * How far from the camera everything belongs into the shadow map, in blocks. Further away, only
   * what casts a shadow into the picture does.
   */
  float wholeShadows(Light light) {
    return switch (shadows) {
      case "false" -> Float.POSITIVE_INFINITY;
      case "reversed" -> light.voxels();
      default -> 0;
    };
  }

  Set<String> disabled() {
    return disabled;
  }

  /** Returns what the game does for a program without a rule of its own. */
  Alpha alpha(String program, String cutoff) {
    var own = alphas.get(program);
    return own == null ? Alpha.atLeast(cutoff) : own;
  }

  Optional<BlendFunction> blend(String program, int buffer, Optional<BlendFunction> usual) {
    var own = blends.getOrDefault(program, Map.of());
    return own.getOrDefault(buffer, own.getOrDefault(EVERY, usual));
  }

  /** Whether a full-screen pass mixes with what is there. */
  boolean blends(String program) {
    return blends.getOrDefault(program, Map.of()).values().stream().anyMatch(Optional::isPresent);
  }

  Area area(String program) {
    return areas.getOrDefault(program, Area.ALL);
  }

  /** Whether the next pass sees what this one wrote. */
  boolean flips(String program, int buffer, boolean written) {
    return flips.getOrDefault(program, Map.of()).getOrDefault(buffer, written);
  }

  /** Whether the pack says itself when the copies of a buffer trade places. */
  boolean swaps(int buffer) {
    return flips.values().stream().anyMatch(f -> f.containsKey(buffer));
  }

  Size size(int buffer) {
    return sizes.getOrDefault(buffer, Size.SCREEN);
  }

  /** Buffers that do not have the size of the screen. */
  Set<Integer> sized() {
    return sizes.keySet();
  }

  /**
   * When particles are drawn: before the deferred passes, after them, or mixed, which is solid ones
   * before and the others after.
   */
  String particles(boolean deferred) {
    if (particles != null) return particles;
    return particlesEarly ? "before" : deferred ? "after" : "mixed";
  }

  /** Returns off, fast, fancy or null if the player decides. */
  String clouds() {
    return clouds;
  }
}
