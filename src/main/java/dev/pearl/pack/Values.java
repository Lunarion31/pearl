package dev.pearl.pack;

import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.*;

/**
 * Numbers a pack calculates itself once per frame, from lines in shaders.properties such as
 * uniform.float.wet=smooth(1, rainStrength, 3, 3). Every line becomes a few steps. Each step leaves
 * one number that later ones may read, so a frame only walks down a list.
 */
final class Values {
  /** Works out one number from the others and from what the game says, see {@link Uniforms}. */
  private interface Step {
    double run(double[] numbers, ByteBuffer game, double seconds);
  }

  /** What a function or operator does with the numbers at these places. */
  private interface Rule {
    double of(double[] numbers, int[] at);
  }

  private record Function(int least, int most, Rule rule) {}

  private record Line(String key, String type, String expression) {}

  /** One number shaders can read, and where they look for it. */
  private record Output(int from, int offset, boolean whole) {}

  /** Tells what is wrong with a line. */
  private static final class Odd extends RuntimeException {
    Odd(String message) {
      super(message, null, false, false);
    }
  }

  static final Pattern KEY =
      Pattern.compile("(uniform|variable)\\.(float|int|bool|vec[234])\\.([A-Za-z_]\\w*)");
  private static final Pattern TOKEN =
      Pattern.compile(
          "\\s*(?:((?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][-+]?\\d+)?)[fF]?(?![\\w.])"
              + "|([A-Za-z_]\\w*(?:\\.\\w+)*|\\|\\||&&|[=!<>]=|[-+*/%!<>(),]))");
  private static final int DEEPEST = 100;

  private static final Map<String, Function> FUNCTIONS = new HashMap<>();

  private static void add(String names, int least, int most, Rule rule) {
    for (var name : names.split(" ")) FUNCTIONS.put(name, new Function(least, most, rule));
  }

  static {
    int any = Integer.MAX_VALUE;
    add("sin", 1, 1, (n, at) -> Math.sin(n[at[0]]));
    add("cos", 1, 1, (n, at) -> Math.cos(n[at[0]]));
    add("tan", 1, 1, (n, at) -> Math.tan(n[at[0]]));
    add("asin", 1, 1, (n, at) -> Math.asin(n[at[0]]));
    add("acos", 1, 1, (n, at) -> Math.acos(n[at[0]]));
    add("atan", 1, 2, (n, at) -> Math.atan2(n[at[0]], at.length > 1 ? n[at[1]] : 1));
    add("atan2", 2, 2, (n, at) -> Math.atan2(n[at[0]], n[at[1]]));
    add("torad radians", 1, 1, (n, at) -> Math.toRadians(n[at[0]]));
    add("todeg degrees", 1, 1, (n, at) -> Math.toDegrees(n[at[0]]));
    add("sqrt", 1, 1, (n, at) -> Math.sqrt(n[at[0]]));
    add("pow", 2, 2, (n, at) -> Math.pow(n[at[0]], n[at[1]]));
    add("exp", 1, 1, (n, at) -> Math.exp(n[at[0]]));
    add("exp2", 1, 1, (n, at) -> Math.pow(2, n[at[0]]));
    add("exp10", 1, 1, (n, at) -> Math.pow(10, n[at[0]]));
    // Two numbers are a base and a value.
    add("log", 1, 2, (n, at) ->
        at.length > 1 ? Math.log(n[at[1]]) / Math.log(n[at[0]]) : Math.log(n[at[0]]));
    add("log2", 1, 1, (n, at) -> Math.log(n[at[0]]) / Math.log(2));
    add("log10", 1, 1, (n, at) -> Math.log10(n[at[0]]));
    add("abs", 1, 1, (n, at) -> Math.abs(n[at[0]]));
    add("sign signum", 1, 1, (n, at) -> Math.signum(n[at[0]]));
    add("floor", 1, 1, (n, at) -> Math.floor(n[at[0]]));
    add("ceil", 1, 1, (n, at) -> Math.ceil(n[at[0]]));
    add("round", 1, 1, (n, at) -> Math.floor(n[at[0]] + 0.5));
    add("frac", 1, 1, (n, at) -> n[at[0]] - Math.floor(n[at[0]]));
    add("fmod", 2, 2, (n, at) -> n[at[0]] - n[at[1]] * Math.floor(n[at[0]] / n[at[1]]));
    add("min", 1, any, (n, at) -> {
      double out = n[at[0]];
      for (int i : at) out = Math.min(out, n[i]);
      return out;
    });
    add("max", 1, any, (n, at) -> {
      double out = n[at[0]];
      for (int i : at) out = Math.max(out, n[i]);
      return out;
    });
    add("clamp", 3, 3, (n, at) -> Math.max(n[at[1]], Math.min(n[at[0]], n[at[2]])));
    add("mix", 3, 3, (n, at) -> n[at[0]] + (n[at[1]] - n[at[0]]) * n[at[2]]);
    add("lerp", 3, 3, (n, at) -> n[at[1]] + (n[at[2]] - n[at[1]]) * n[at[0]]);
    add("edge", 2, 2, (n, at) -> n[at[1]] < n[at[0]] ? 0 : 1);
    add("between", 3, 3, (n, at) -> is(n[at[0]] >= n[at[1]] && n[at[0]] <= n[at[2]]));
    add("equals", 3, 3, (n, at) -> is(Math.abs(n[at[0]] - n[at[1]]) <= n[at[2]]));
    add("in", 2, any, (n, at) -> {
      for (int i = 1; i < at.length; i++) if (n[at[i]] == n[at[0]]) return 1;
      return 0;
    });
    add("if ifb", 3, any, (n, at) -> {
      int i = 0;
      while (i + 1 < at.length && n[at[i]] == 0) i += 2;
      return n[at[i + 1 < at.length ? i + 1 : i]];
    });
    add("random", 0, 2, (n, at) -> {
      double random = ThreadLocalRandom.current().nextDouble();
      return at.length < 2 ? random : n[at[0]] + (n[at[1]] - n[at[0]]) * random;
    });
  }

  /** A pack that calculates nothing. */
  static final Values NONE = new Values(Map.of());

  /**
   * Biomes by number. Some packs write the numbers down instead of the names, and those are from
   * Minecraft 1.20, before new biomes in the middle moved the rest. Later ones and those of mods
   * come after these, by when somebody first asks for them.
   */
  private static final Map<String, Integer> BIOMES = new HashMap<>();

  static {
    var known =
        """
        THE_VOID PLAINS SUNFLOWER_PLAINS SNOWY_PLAINS ICE_SPIKES DESERT SWAMP MANGROVE_SWAMP FOREST
        FLOWER_FOREST BIRCH_FOREST DARK_FOREST OLD_GROWTH_BIRCH_FOREST OLD_GROWTH_PINE_TAIGA
        OLD_GROWTH_SPRUCE_TAIGA TAIGA SNOWY_TAIGA SAVANNA SAVANNA_PLATEAU WINDSWEPT_HILLS
        WINDSWEPT_GRAVELLY_HILLS WINDSWEPT_FOREST WINDSWEPT_SAVANNA JUNGLE SPARSE_JUNGLE
        BAMBOO_JUNGLE BADLANDS ERODED_BADLANDS WOODED_BADLANDS MEADOW CHERRY_GROVE GROVE
        SNOWY_SLOPES FROZEN_PEAKS JAGGED_PEAKS STONY_PEAKS RIVER FROZEN_RIVER BEACH SNOWY_BEACH
        STONY_SHORE WARM_OCEAN LUKEWARM_OCEAN DEEP_LUKEWARM_OCEAN OCEAN DEEP_OCEAN COLD_OCEAN
        DEEP_COLD_OCEAN FROZEN_OCEAN DEEP_FROZEN_OCEAN MUSHROOM_FIELDS DRIPSTONE_CAVES LUSH_CAVES
        DEEP_DARK NETHER_WASTES WARPED_FOREST CRIMSON_FOREST SOUL_SAND_VALLEY BASALT_DELTAS THE_END
        END_HIGHLANDS END_MIDLANDS SMALL_END_ISLANDS END_BARRENS
        """;
    for (var name : known.split("\\s+")) BIOMES.put(name, BIOMES.size());
  }

  // Options and other names with a meaning of their own.
  private final Map<String, String> macros;
  private final Map<String, Line> lines = new LinkedHashMap<>();
  private final List<Step> steps = new ArrayList<>();
  // Where the numbers behind a name are.
  private final Map<String, int[]> found = new HashMap<>();
  private final Set<String> open = new HashSet<>();
  private final Map<String, Odd> broken = new HashMap<>();
  private final Map<String, Uniforms.Field> fields = new LinkedHashMap<>();
  private final List<Output> outputs = new ArrayList<>();
  private int size = Uniforms.SIZE;

  private Values(Map<String, String> macros) {
    this.macros = macros;
  }

  /**
   * @param entries lines whose names match {@link #KEY}
   * @param macros what lines may use besides each other, by name
   * @param odd gets the lines that cannot be calculated, and why
   */
  static Values load(
      Map<String, String> entries, Map<String, String> macros, List<String> odd) {
    var out = new Values(macros);
    entries.forEach(
        (key, expression) -> {
          var parts = KEY.matcher(key);
          if (!parts.matches()) throw new IllegalArgumentException(key);
          var name = parts.group(3);
          if (Uniforms.FIELDS.containsKey(name)) odd.add(key + " (the game sets it already)");
          else if (out.lines.containsKey(name)) odd.add(key + " (that name is taken)");
          else out.lines.put(name, new Line(key, parts.group(2), expression));
        });
    out.lines.forEach(
        (name, line) -> {
          try {
            var numbers = out.define(name);
            if (line.key.startsWith("uniform.")) out.show(name, line.type, numbers);
          } catch (Odd e) {
            odd.add(line.key + " (" + e.getMessage() + ")");
          }
        });
    return out;
  }

  /**
   * The number a biome goes by, which is the same everywhere until the game closes. Packs only
   * compare them.
   */
  static synchronized int biome(String name) {
    return BIOMES.computeIfAbsent(name.toUpperCase(Locale.ROOT), n -> BIOMES.size());
  }

  /** Gives shaders a place to read a line from, after what the game sets. */
  private void show(String name, String type, int[] numbers) {
    int width =
        switch (type) {
          case "vec2" -> 8;
          case "vec3", "vec4" -> 16;
          default -> 4;
        };
    size = size + width - 1 & -width;
    fields.put(name, new Uniforms.Field(type, size));
    for (int i = 0; i < numbers.length; i++)
      outputs.add(new Output(numbers[i], size + 4 * i, type.matches("int|bool")));
    size += width;
  }

  /** What shaders can read, with its place in the same buffer the game's own values are in. */
  Map<String, Uniforms.Field> fields() {
    return fields;
  }

  /** The size of that buffer. */
  int size() {
    return size + 15 & ~15;
  }

  /** Whoever draws with a pack keeps these numbers from one frame to the next. */
  double[] start() {
    var out = new double[steps.size()];
    Arrays.fill(out, Double.NaN);
    return out;
  }

  /**
   * Calculates everything for the next frame.
   *
   * @param game holds what the game sets, and gets the results
   * @param seconds the time since the frame before
   */
  void run(double[] numbers, ByteBuffer game, double seconds) {
    for (int i = 0; i < numbers.length; i++) numbers[i] = steps.get(i).run(numbers, game, seconds);
    for (var out : outputs) {
      if (out.whole) game.putInt(out.offset, (int) numbers[out.from]);
      else game.putFloat(out.offset, (float) numbers[out.from]);
    }
  }

  /** Moves towards a value and covers 99 % of the way in the given time, at any frame rate. */
  private static double follow(double now, double to, double time, double seconds) {
    // Nothing to come from yet.
    if (Double.isNaN(now) || !(time > 0)) return to;
    return to + (now - to) * Math.pow(0.01, seconds / time);
  }

  private static double is(boolean condition) {
    return condition ? 1 : 0;
  }

  private int step(Step step) {
    steps.add(step);
    return steps.size() - 1;
  }

  /** Finds the numbers of a line. A line may use others that only come after it. */
  private int[] define(String name) {
    var known = found.get(name);
    if (known != null) return known;
    if (broken.containsKey(name)) throw broken.get(name);
    if (!open.add(name)) throw new Odd(name + " depends on itself");
    try {
      var line = lines.get(name);
      var value = expression(line.expression);
      int parts = line.type.startsWith("vec") ? line.type.charAt(3) - '0' : 1;
      if (value.length != parts) throw new Odd("it is no " + line.type);
      if (line.type.equals("int")) value = each(List.of(value), (n, at) -> (int) n[at[0]]);
      if (line.type.equals("bool")) value = each(List.of(value), (n, at) -> is(n[at[0]] != 0));
      found.put(name, value);
      return value;
    } catch (Odd e) {
      broken.put(name, e);
      throw e;
    } finally {
      open.remove(name);
    }
  }

  private int[] expression(String text) {
    var tokens = tokens(text);
    var value = binary(tokens, 0, 0);
    if (!tokens.isEmpty()) throw new Odd("\"" + tokens.peek() + "\" is out of place");
    return value;
  }

  /** Works out what an option stands for. */
  private int[] macro(String name) {
    if (!open.add(name)) throw new Odd(name + " depends on itself");
    try {
      return expression(macros.get(name));
    } finally {
      open.remove(name);
    }
  }

  private static Deque<String> tokens(String expression) {
    var out = new ArrayDeque<String>();
    var match = TOKEN.matcher(expression.strip());
    int end = 0;
    while (match.lookingAt()) {
      out.add(match.group(1) == null ? match.group(2) : match.group(1));
      end = match.end();
      match.region(end, match.regionEnd());
    }
    if (end < match.regionEnd())
      throw new Odd("\"" + expression.strip().substring(end).strip() + "\" makes no sense");
    return out;
  }

  /**
   * Applies a rule to every part of its arguments, so vectors work like in a shader. Single numbers
   * go with each part.
   */
  private int[] each(List<int[]> arguments, Rule rule) {
    int parts = parts(arguments);
    var out = new int[parts];
    for (int i = 0; i < parts; i++) {
      var at = part(arguments, i);
      out[i] = step((n, game, seconds) -> rule.of(n, at));
    }
    return out;
  }

  private static int parts(List<int[]> arguments) {
    int parts = arguments.stream().mapToInt(a -> a.length).max().orElse(1);
    if (arguments.stream().anyMatch(a -> a.length != 1 && a.length != parts))
      throw new Odd("it mixes vectors of different sizes");
    return parts;
  }

  private static int[] part(List<int[]> arguments, int part) {
    return arguments.stream().mapToInt(a -> a[a.length == 1 ? 0 : part]).toArray();
  }

  /** Operators from the one that binds least to those that bind most. */
  private static final List<List<String>> LEVELS =
      List.of(
          List.of("||"),
          List.of("&&"),
          List.of("==", "!="),
          List.of("<", ">", "<=", ">="),
          List.of("+", "-"),
          List.of("*", "/", "%"));

  private int[] binary(Deque<String> tokens, int level, int depth) {
    if (level == LEVELS.size()) return single(tokens, depth);
    var a = binary(tokens, level + 1, depth);
    while (!tokens.isEmpty() && LEVELS.get(level).contains(tokens.peek())) {
      Rule rule =
          switch (tokens.poll()) {
            case "||" -> (n, at) -> is(n[at[0]] != 0 || n[at[1]] != 0);
            case "&&" -> (n, at) -> is(n[at[0]] != 0 && n[at[1]] != 0);
            case "==" -> (n, at) -> is(n[at[0]] == n[at[1]]);
            case "!=" -> (n, at) -> is(n[at[0]] != n[at[1]]);
            case "<" -> (n, at) -> is(n[at[0]] < n[at[1]]);
            case ">" -> (n, at) -> is(n[at[0]] > n[at[1]]);
            case "<=" -> (n, at) -> is(n[at[0]] <= n[at[1]]);
            case ">=" -> (n, at) -> is(n[at[0]] >= n[at[1]]);
            case "+" -> (n, at) -> n[at[0]] + n[at[1]];
            case "-" -> (n, at) -> n[at[0]] - n[at[1]];
            case "*" -> (n, at) -> n[at[0]] * n[at[1]];
            case "/" -> (n, at) -> n[at[0]] / n[at[1]];
            default -> (n, at) -> n[at[0]] % n[at[1]];
          };
      a = each(List.of(a, binary(tokens, level + 1, depth)), rule);
    }
    return a;
  }

  private int[] single(Deque<String> tokens, int depth) {
    if (depth > DEEPEST) throw new Odd("it goes too deep");
    var token = tokens.poll();
    if (token == null) throw new Odd("the end is missing");
    char first = token.charAt(0);
    if (first == '.' || Character.isDigit(first)) return number(Double.parseDouble(token));
    if (first == '_' || Character.isLetter(first))
      return "(".equals(tokens.peek()) ? call(token, tokens, depth + 1) : named(token);
    switch (token) {
      case "+" -> {
        return single(tokens, depth + 1);
      }
      case "-" -> {
        return each(List.of(single(tokens, depth + 1)), (n, at) -> -n[at[0]]);
      }
      case "!" -> {
        return each(List.of(single(tokens, depth + 1)), (n, at) -> is(n[at[0]] == 0));
      }
      case "(" -> {
        var value = binary(tokens, 0, depth + 1);
        if (!")".equals(tokens.poll())) throw new Odd("a ) is missing");
        return value;
      }
      default -> throw new Odd("\"" + token + "\" is out of place");
    }
  }

  private int[] number(double value) {
    return new int[] {step((n, game, seconds) -> value)};
  }

  private int[] call(String name, Deque<String> tokens, int depth) {
    tokens.poll();
    // A plain number in front of what smooth follows only tells it from other calls.
    var ahead = tokens.stream().limit(2).toList();
    boolean numbered =
        name.equals("smooth")
            && ahead.size() == 2
            && ahead.get(0).matches("\\d+")
            && ahead.get(1).equals(",");
    var arguments = new ArrayList<int[]>();
    if (")".equals(tokens.peek())) tokens.poll();
    else
      for (var next = ","; !next.equals(")"); ) {
        arguments.add(binary(tokens, 0, depth));
        next = String.valueOf(tokens.poll());
        if (!next.matches("[,)]")) throw new Odd("a ) is missing after " + name);
      }
    if (numbered) arguments.removeFirst();
    int count = arguments.size();
    if (name.equals("smooth")) {
      if (count < 1 || count > 3) throw new Odd("smooth cannot take " + count + " numbers");
      return smooth(arguments);
    }
    if (name.matches("vec[234]")) {
      var parts = arguments.stream().flatMapToInt(Arrays::stream).toArray();
      if (parts.length != name.charAt(3) - '0')
        throw new Odd(name + " cannot take " + parts.length + " numbers");
      return parts;
    }
    var function = FUNCTIONS.get(name);
    if (function == null) throw new Odd("there is no function " + name);
    if (count < function.least
        || count > function.most
        || name.matches("ifb?") && count % 2 == 0
        || name.equals("random") && count == 1)
      throw new Odd(name + " cannot take " + count + " numbers");
    return each(arguments, function.rule);
  }

  /** Follows a value slowly, with one time for rising and one for falling. */
  private int[] smooth(List<int[]> arguments) {
    if (arguments.size() == 1) arguments.add(number(1));
    if (arguments.size() == 2) arguments.add(arguments.getLast());
    var out = new int[parts(arguments)];
    for (int i = 0; i < out.length; i++) {
      var at = part(arguments, i);
      int own = steps.size();
      out[i] =
          step(
              (n, game, seconds) ->
                  follow(n[own], n[at[0]], n[n[at[0]] > n[own] ? at[1] : at[2]], seconds));
    }
    return out;
  }

  /** Whether any of these builds on a value of the game. */
  boolean reads(String name) {
    return found.containsKey(name);
  }

  /** Finds a name, which may ask for one part of a vector or matrix. */
  private int[] named(String token) {
    var parts = token.split("\\.");
    var name = parts[0];
    var field = name.startsWith("mp_") ? null : Uniforms.FIELDS.get(name);
    if (field != null && field.type().equals("mat4")) {
      int row = parts.length == 3 && parts[2].length() == 1 ? "0123xyzw".indexOf(parts[2]) : -1;
      if (row < 0 || !parts[1].matches("[0-3]"))
        throw new Odd(token + " needs a column and a row");
      // The documents say row first. Every pack that was looked at puts the column first, as GLSL
      // does, and the sun of some would follow the camera otherwise.
      int at = field.offset() + 16 * (parts[1].charAt(0) - '0') + 4 * (row % 4);
      return new int[] {step((n, game, seconds) -> game.getFloat(at))};
    }
    var value =
        lines.containsKey(name)
            ? define(name)
            : field != null
                ? found.computeIfAbsent(name, f -> game(field))
                : macros.getOrDefault(name, "").isBlank() ? constant(name) : macro(name);
    if (parts.length == 1) return value;
    int part =
        parts.length == 2 && parts[1].length() == 1 ? "xyzwrgbastpq0123".indexOf(parts[1]) : -1;
    if (part < 0 || value.length == 1 || part % 4 >= value.length)
      throw new Odd("there is no " + token);
    return new int[] {value[part % 4]};
  }

  private int[] game(Uniforms.Field field) {
    var type = field.type();
    boolean whole = type.matches("int|bool|ivec\\d");
    var out = new int[type.contains("vec") ? type.charAt(type.length() - 1) - '0' : 1];
    for (int i = 0; i < out.length; i++) {
      int at = field.offset() + 4 * i;
      out[i] = step((n, game, seconds) -> whole ? game.getInt(at) : game.getFloat(at));
    }
    return out;
  }

  private int[] constant(String name) {
    return number(
        switch (name) {
          case "pi" -> Math.PI;
          case "true", "PPT_RAIN" -> 1;
          case "false", "PPT_NONE" -> 0;
          case "PPT_SNOW" -> 2;
          default -> {
            int kind = name.startsWith("CAT_") ? Climate.KINDS.indexOf(name.substring(4)) : -1;
            if (kind >= 0) yield kind;
            if (!name.startsWith("BIOME_")) throw new Odd("there is no " + name);
            yield biome(name.substring(6));
          }
        });
  }
}
