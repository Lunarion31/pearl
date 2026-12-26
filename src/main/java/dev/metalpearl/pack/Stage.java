package dev.metalpearl.pack;

import java.util.*;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.regex.*;

/**
 * One preprocessed shader with its interface taken apart. Declarations leave the body and are
 * written again by {@link Program}, which decides locations and bindings for both stages at once.
 */
final class Stage {
  enum Role {
    VERTEX,
    /** Gets whole triangles from the vertex program and makes others of them, see {@link Mesh}. */
    GEOMETRY,
    FRAGMENT,
    COMPUTE
  }

  record Variable(String type, String name, String array, String value, String qualifiers) {
    String declaration() {
      return type + " " + name + array;
    }

    /** Interface slots used, or 0 when the array size is not a plain number. */
    int slots() {
      int columns = type.startsWith("mat") ? type.charAt(3) - '0' : 1;
      if (array.isEmpty()) return columns;
      var size = array.replaceAll("[\\[\\]\\s]", "");
      return size.matches("\\d{1,2}") ? columns * Integer.parseInt(size) : 0;
    }
  }

  private static final Pattern IDENTIFIER = Pattern.compile("(?<![\\w.])[A-Za-z_]\\w*");
  private static final Pattern VERSION = Pattern.compile("^\\s*#\\s*version\\s+(\\d+).*$");
  private static final Pattern TARGETS = Pattern.compile("\\bmp_targets\\s*\\(([^)]*)\\)");
  private static final Pattern SETTING =
      Pattern.compile("\\bmp_setting\\s*\\(\\s*(\\w+)\\s*,([^{};]*?)\\)\\s*mp_end\\b");
  private static final Pattern INDEXED =
      Pattern.compile("\\bgl_(FragData|TexCoord)\\s*\\[\\s*(\\d+)\\s*]");
  private static final Pattern CONST =
      Pattern.compile("^\\s*const\\s+(\\w+)\\s+(\\w+)\\s*=\\s*(.+?)\\s*;$", Pattern.DOTALL);
  private static final String QUALIFIER =
      "(?:flat|smooth|noperspective|centroid|invariant|highp|mediump|lowp"
          + "|readonly|writeonly|coherent|restrict|volatile)";
  private static final Pattern LAYOUT = Pattern.compile("layout\\s*\\(([^)]*)\\)\\s*");
  // Layouts and qualifiers come in any order, also after the word they belong to.
  private static final String BEFORE =
      "((?:layout\\s*\\([^)]*\\)\\s*|" + QUALIFIER + "\\s+)*)";
  private static final Pattern DECLARATION =
      Pattern.compile(
          "^\\s*"
              + BEFORE
              + "(uniform|varying|attribute|in|out)\\s+"
              + BEFORE
              + "(\\w+)\\s*((?:\\[[^]]*]\\s*)?)(\\w.*);$",
          Pattern.DOTALL);
  /** The start of a block: its layout, qualifiers, kind and name. */
  private static final Pattern BLOCK =
      Pattern.compile(
          "^\\s*" + BEFORE + "(uniform|varying|in|out|buffer)\\s+" + BEFORE + "(\\w+)\\s*\\{");

  private static final Pattern STRUCT =
      Pattern.compile("^\\s*struct\\s+(\\w+)\\s*\\{(.*)}$", Pattern.DOTALL);
  private static final Pattern MEMBERS =
      Pattern.compile("\\s*((?:" + QUALIFIER + "\\s+)*)(\\w+)\\s+(\\w[^;]*);");

  // Names that became keywords, and the GLSL version that took them.
  private static final Map<String, Integer> NEW_KEYWORDS = new HashMap<>();

  static {
    for (var name : List.of("sample", "patch", "precise", "subroutine")) NEW_KEYWORDS.put(name, 400);
    for (var name :
        List.of("coherent", "volatile", "restrict", "readonly", "writeonly", "resource"))
      NEW_KEYWORDS.put(name, 420);
    for (var name : List.of("buffer", "shared")) NEW_KEYWORDS.put(name, 430);
    // Only the Vulkan dialect has this one, which is what everything is translated from.
    NEW_KEYWORDS.put("sampler", Integer.MAX_VALUE);
  }

  private static final Pattern EXTENSION =
      Pattern.compile("^\\s*#\\s*extension\\s+GL_(\\w+)\\s*:\\s*(?:enable|require|warn)\\b.*$");
  // Extensions bring some of the keywords to older versions.
  private static final Map<String, List<String>> EARLY_KEYWORDS =
      Map.of(
          "ARB_shader_image_load_store",
              List.of("coherent", "volatile", "restrict", "readonly", "writeonly"),
          "ARB_shader_storage_buffer_object",
              List.of("buffer", "coherent", "volatile", "restrict", "readonly", "writeonly"),
          "ARB_compute_shader", List.of("shared"),
          "ARB_gpu_shader5", List.of("sample", "precise"),
          "NV_gpu_shader5", List.of("sample", "precise"));

  private static final Set<String> MODERN_BUILTINS =
      Set.of(
          "gl_Position", "gl_FrontFacing", "gl_PointSize", "gl_PointCoord", "gl_PrimitiveID",
          "gl_HelperInvocation", "gl_PerVertex");
  // Old packs name their main texture like the function that reads it.
  private static final Pattern TEXTURE =
      Pattern.compile("\\buniform\\s+(?:\\w+\\s+)?sampler2D\\s[^;]*\\btexture\\b");
  private static final Set<String> VERTEX_BUILTINS =
      Set.of(
          "gl_Vertex", "gl_Normal", "gl_MultiTexCoord0", "gl_MultiTexCoord1", "gl_MultiTexCoord2",
          "gl_MultiTexCoord3");
  private static final Set<String> MATRICES =
      Set.of(
          "gl_ModelViewMatrix", "gl_ProjectionMatrix", "gl_ModelViewProjectionMatrix",
          "gl_ModelViewMatrixInverse", "gl_ProjectionMatrixInverse", "gl_NormalMatrix",
          "gl_TextureMatrix", "gl_Fog");

  // What a geometry program calls the things it gets and makes, and what Mesh calls them.
  private static final Map<String, String> GEOMETRY_BUILTINS =
      Map.of(
          "gl_in", "mp_from", "gl_Position", "mp_Position", "gl_PointSize", "mp_PointSize",
          "gl_PrimitiveIDIn", "mp_triangle", "gl_PrimitiveID", "mp_PrimitiveID",
          "gl_InvocationID", "0", "EmitVertex", "mp_emit", "EndPrimitive", "mp_close");
  private static final Pattern FROM = Pattern.compile("\\.\\s*gl_(Position|PointSize)\\b");
  private static final Pattern SHAPE =
      Pattern.compile("^\\s*((?:layout\\s*\\([^)]*\\)\\s*)+)(in|out)\\s*;$");
  private static final Pattern MOST = Pattern.compile("\\bmax_vertices\\s*=\\s*(\\d{1,3})\\b");

  private static final Set<String> COMPUTE_BUILTINS =
      Set.of(
          "gl_NumWorkGroups", "gl_WorkGroupSize", "gl_WorkGroupID", "gl_LocalInvocationID",
          "gl_GlobalInvocationID", "gl_LocalInvocationIndex");

  final Role role;
  final boolean vertex;
  final String path;
  // Several programs may share a stage while it is linked, see lend.
  final List<Variable> uniforms = new java.util.concurrent.CopyOnWriteArrayList<>();

  /** The slots of the memory it shares with other programs, see {@link Storage}. */
  final Set<Integer> buffers = new TreeSet<>();

  /** What the shader writes besides its outputs, with the layout in place of a value. */
  final List<Variable> images = new ArrayList<>();

  final List<Variable> samplers = new ArrayList<>();
  final List<Variable> attributes = new ArrayList<>();
  final List<Variable> varyings = new ArrayList<>();

  /** Copies the parts of structs that travel between the stages. They travel one by one. */
  final StringBuilder parts = new StringBuilder();

  /** What a geometry program calls the lists of three corners it gets. */
  final Set<String> taken = new LinkedHashSet<>();

  /** What a geometry program gets from each corner, and where each thread leaves it for its own. */
  final Map<Variable, String> corners = new LinkedHashMap<>();

  /** Whether a geometry program makes single points instead of triangles. */
  boolean points;

  /** How many corners a geometry program makes at most, or 0 if it does not say. */
  int most;

  private final Map<String, List<Variable>> structs = new HashMap<>();
  final Map<Integer, Variable> outputs = new TreeMap<>();
  final Map<String, String> settings = new LinkedHashMap<>();
  final List<String> origins;
  List<Integer> targets = List.of(0);

  /** The shader lists its targets itself. */
  boolean listed;

  boolean writesDepth;
  String body;

  /** Functions of GLSL for types the pack's own versions of them do not take. */
  final String others;

  /** Conditions that make no sense, with their file and line. */
  final List<String> odd = new ArrayList<>();

  private final Builtins builtins = new Builtins();
  private final Set<String> seen = new HashSet<>();

  Stage(Source source, boolean vertex, Map<String, String> macros) throws PackException {
    this(source, vertex ? Role.VERTEX : Role.FRAGMENT, macros);
  }

  Stage(Source source, Role role, Map<String, String> macros) throws PackException {
    this.role = role;
    vertex = role == Role.VERTEX;
    path = source.path();
    origins = source.origins();
    int version = 110;
    var early = new HashSet<String>();
    var lines = new ArrayList<String>();
    for (var line : source.lines()) {
      var match = VERSION.matcher(line);
      if (match.matches()) version = Integer.parseInt(match.group(1));
      var extension = EXTENSION.matcher(line);
      if (extension.matches())
        early.addAll(EARLY_KEYWORDS.getOrDefault(extension.group(1), List.of()));
      lines.add(line);
    }
    var known = new HashMap<>(macros);
    known.put("__VERSION__", "" + version);
    var strange = new ArrayList<String>();
    String text;
    try {
      text = Preprocessor.run(String.join("\n", lines), known, strange);
    } catch (Glsl.Failure e) {
      throw located(e.getMessage());
    }
    for (var condition : strange) {
      int colon = condition.indexOf(':');
      odd.add(origin(Integer.parseInt(condition.substring(0, colon))) + condition.substring(colon + 1));
    }
    text = readMarkers(text);
    text = rename(text, version, early);
    body = builtins.rename(declarations(text));
    others = builtins.others();
    // Packs declare everything they know in one shared file. OpenGL only counts what is read.
    var read = new HashSet<String>();
    IDENTIFIER.matcher(body).results().forEach(name -> read.add(name.group()));
    for (var declared : List.of(uniforms, samplers, attributes, images))
      declared.removeIf(v -> !read.contains(v.name));
    if (vertex) {
      lend(attributes, INPUTS, read);
      lend(uniforms, GIVEN, read);
    }
  }

  /** Declares a uniform the pack forgot. */
  synchronized void lend(String name, String type) {
    if (uniforms.stream().noneMatch(u -> u.name.equals(name)))
      uniforms.add(new Variable(type, name, "", "", ""));
  }

  private static final Pattern FUNCTION =
      Pattern.compile("\\s*(?:\\w+(?:\\s*\\[[^]]*])*\\s+)+(\\w+)\\s*\\([^{;]*\\{.*", Pattern.DOTALL);

  private final Set<String> forgotten = new HashSet<>();

  /** Functions that were taken out. */
  final Set<String> idle = new ConcurrentSkipListSet<>();

  /**
   * Takes out functions that use a name nobody declares, if nothing calls them. No picture depends
   * on what they say. Returns whether there were any, now or before.
   */
  synchronized boolean forget(String name) {
    var uses = Pattern.compile("\\b" + Pattern.quote(name) + "\\b");
    var out = new StringBuilder();
    int depth = 0;
    int start = 0;
    for (int i = 0; i < body.length(); i++) {
      char c = body.charAt(i);
      if (c == '{' || c == '(' || c == '[') depth++;
      else if (c == '}' || c == ')' || c == ']') depth--;
      if (depth != 0 || c != ';' && c != '}') continue;
      var statement = body.substring(start, i + 1);
      start = i + 1;
      var function = FUNCTION.matcher(statement);
      boolean idle =
          c == '}'
              && uses.matcher(statement).find()
              && function.matches()
              && !function.group(1).equals("mp_main")
              && Pattern.compile("\\b" + function.group(1) + "\\b").matcher(body).results().count() == 1;
      if (idle) {
        forgotten.add(name);
        this.idle.add(function.group(1));
      }
      out.append(idle ? blank(statement) : statement);
    }
    body = out.append(body.substring(start)).toString();
    return forgotten.contains(name);
  }

  /** Packs may use these in vertex shaders without a declaration. */
  private static final Map<String, String> INPUTS =
      Map.of(
          "vaPosition", "vec3", "vaColor", "vec4", "vaUV0", "vec2", "vaUV1", "ivec2",
          "vaUV2", "ivec2", "vaNormal", "vec3");

  private static final Map<String, String> GIVEN =
      Map.of(
          "modelViewMatrix", "mat4", "modelViewMatrixInverse", "mat4",
          "projectionMatrix", "mat4", "projectionMatrixInverse", "mat4",
          "normalMatrix", "mat3", "textureMatrix", "mat4", "chunkOffset", "vec3");

  private void lend(List<Variable> declared, Map<String, String> known, Set<String> read) {
    known.forEach(
        (name, type) -> {
          if (!read.contains(name) || seen.contains(name)) return;
          if (declared.stream().anyMatch(v -> v.name.equals(name))) return;
          // It may also be the pack's own, inside a function.
          if (Pattern.compile("\\b[a-z]+[234x]*\\s+" + name + "\\b").matcher(body).find()) return;
          declared.add(new Variable(type, name, "", "", ""));
        });
  }

  private String readMarkers(String text) throws PackException {
    var targets = TARGETS.matcher(text);
    while (targets.find()) {
      var list = new ArrayList<Integer>();
      for (var word : targets.group(1).split(",")) {
        if (word.isBlank()) continue;
        int target = Integer.parseInt(word.replaceAll("\\s", ""));
        if (target >= Pack.BUFFERS || list.contains(target))
          throw error(text, targets.start(), "bad render target list " + targets.group(1));
        list.add(target);
      }
      if (list.isEmpty() || list.size() > 8)
        throw error(text, targets.start(), "a pass can write one to eight targets");
      this.targets = List.copyOf(list);
      listed = true;
    }
    var settings = SETTING.matcher(text);
    while (settings.find()) this.settings.put(settings.group(1), settings.group(2).strip());
    return SETTING.matcher(TARGETS.matcher(text).replaceAll("")).replaceAll("");
  }

  // Functions of Metal that GLSL calls something else. A name of the pack must not hide them.
  private static final Set<String> METAL =
      Set.of(
          "dfdx", "dfdy", "select", "rint", "rsqrt", "powr", "fmin", "fmax", "ctz", "clz",
          "popcount", "reverse_bits", "extract_bits", "insert_bits", "as_type");

  private String rename(String text, int version, Set<String> early) throws PackException {
    var indexed = INDEXED.matcher(text);
    var numbered = new StringBuilder();
    while (indexed.find()) {
      int index = Integer.parseInt(indexed.group(2));
      if (index > 7) throw error(text, indexed.start(), indexed.group() + " is out of range");
      builtin(indexed.group(1), index);
      indexed.appendReplacement(numbered, "mp_" + indexed.group(1) + index);
    }
    text = indexed.appendTail(numbered).toString();
    if (role == Role.GEOMETRY) text = FROM.matcher(text).replaceAll(".mp_$1");
    boolean texture = TEXTURE.matcher(text).find();
    var names = IDENTIFIER.matcher(text);
    var out = new StringBuilder();
    while (names.find()) {
      var name = names.group();
      var to = name;
      if (name.equals("main")) to = "mp_main";
      else if (name.equals("ftransform")) to = "mp_ftransform";
      else if (texture && name.equals("texture") && !called(text, names.end())) to = "gtexture";
      else if (version < NEW_KEYWORDS.getOrDefault(name, 0) && !early.contains(name))
        to = "mp_user_" + name;
      else if (METAL.contains(name)) to = "mp_user_" + name;
      else if (role == Role.GEOMETRY && GEOMETRY_BUILTINS.containsKey(name))
        to = GEOMETRY_BUILTINS.get(name);
      else if (name.equals("gl_VertexID")) to = "mp_VertexID";
      else if (name.equals("gl_InstanceID")) to = "mp_InstanceID";
      else if (name.equals("gl_FragColor") && role == Role.FRAGMENT) {
        builtin("FragData", 0);
        to = "mp_FragData0";
      } else if (name.equals(vertex ? "gl_FrontColor" : "gl_Color")) {
        varying(new Variable("vec4", "mp_FrontColor", "", "", ""));
        to = "mp_FrontColor";
      } else if (name.equals("gl_FogFragCoord")) {
        varying(new Variable("float", "mp_FogFragCoord", "", "", ""));
        to = "mp_FogFragCoord";
      } else if (!vertex && name.equals("gl_FragCoord")) to = "mp_FragCoord";
      else if (!vertex && name.equals("gl_FragDepth")) {
        writesDepth = true;
        to = "mp_FragDepth";
      } else if (name.equals("gl_Color")
          || MATRICES.contains(name)
          || vertex && VERTEX_BUILTINS.contains(name)) to = "mp_" + name.substring(3);
      else if (name.startsWith("gl_")
          // Limits and what groups of threads know.
          && !name.matches("gl_(Max|Min|Subgroup)\\w+")
          && !(role == Role.COMPUTE ? COMPUTE_BUILTINS : MODERN_BUILTINS).contains(name))
        throw error(text, names.start(), name + " is not supported yet");
      names.appendReplacement(out, to);
    }
    return names.appendTail(out).toString();
  }

  /** Whether a name that ends here is that of a function. */
  private static boolean called(String text, int end) {
    while (end < text.length() && Character.isWhitespace(text.charAt(end))) end++;
    return end < text.length() && text.charAt(end) == '(';
  }

  private void builtin(String kind, int index) {
    if (kind.equals("TexCoord")) varying(new Variable("vec4", "mp_TexCoord" + index, "", "", ""));
    else outputs.putIfAbsent(index, new Variable("vec4", "mp_FragData" + index, "", "", ""));
  }

  private void varying(Variable variable) {
    if (seen.add(variable.name)) varyings.add(variable);
  }

  /** Lifts every interface declaration out of the body without moving any line. */
  private String declarations(String text) throws PackException {
    var out = new StringBuilder();
    int depth = 0;
    int start = 0;
    // A lone semicolon belongs to what is before it, unless that is finished.
    boolean finished = true;
    boolean function = false;
    Matcher block = null;
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (c == '{' && depth == 0) {
        function = builtins.function(text.substring(start, i));
        block = BLOCK.matcher(text.substring(start, i + 1));
        if (!block.matches()) block = null;
      }
      if (c == '{' || c == '(' || c == '[') depth++;
      else if (c == '}' || c == ')' || c == ']') depth--;
      if (depth != 0 || c != ';' && c != '}' || c == '}' && block != null) continue;
      var statement = text.substring(start, i + 1);
      int at = start + statement.length() - statement.stripLeading().length();
      struct(statement);
      if (c == ';' && block == null) builtins.function(text.substring(start, i));
      boolean kept = block != null && block.group(2).equals("buffer");
      var left =
          block != null
              ? block(text, at, start, statement, block)
              : c == ';' ? declared(text, at, statement) : null;
      if (finished && statement.strip().equals(";")) left = "";
      out.append(left == null ? statement : kept ? left : blank(statement) + left);
      finished = c == ';' || function;
      function = false;
      block = null;
      start = i + 1;
    }
    return out.append(text.substring(start)).toString();
  }

  /**
   * Takes a block apart. Its members travel between the stages one by one, by the name of the
   * block, because each stage may call the block itself something else. Shared memory stays in the
   * body, where the structs it is made of are known.
   *
   * @param start where the statement starts, which is before the first word at the other place
   */
  private String block(String text, int at, int start, String statement, Matcher block)
      throws PackException {
    int close = statement.lastIndexOf('}');
    var kind = block.group(2);
    var name = block.group(4);
    var instance = statement.substring(close + 1, statement.length() - 1).strip();
    if (kind.equals("uniform")) throw error(text, at, "uniform blocks are not supported yet");
    if (kind.equals("buffer")) {
      var layout = layout(block.group(1) + block.group(3));
      var binding = BINDING.matcher(layout);
      int slot = binding.find() ? Integer.parseInt(binding.group(1)) : 0;
      if (slot >= Storage.MOST)
        throw error(text, at, "shared memory " + slot + " is out of range");
      if (instance.contains("[")) throw error(text, at, "lists of blocks are not supported yet");
      buffers.add(slot);
      return blank(statement.substring(0, at - start))
          + "layout(std430, binding=" + slot + ") "
          + qualifiers(block.group(1) + block.group(3))
          + " buffer " + name + " " + statement.substring(block.end() - 1);
    }
    // Only says which of the usual outputs there are.
    if (name.equals("gl_PerVertex")) return "";
    boolean corners = role == Role.GEOMETRY && kind.equals("in");
    int bracket = instance.indexOf('[');
    if (corners && bracket > 0) instance = instance.substring(0, bracket).strip();
    else if (corners || bracket >= 0)
      throw error(text, at, "lists of blocks are not supported yet");
    var left = new StringBuilder();
    for (var member : members(statement.substring(block.end(), close))) {
      left.append(member.declaration()).append("; ");
      travels(
          text,
          at,
          corners ? Way.CORNERS : vertex || kind.equals("out") ? Way.OUT : Way.IN,
          new Variable(
              member.type,
              "mp_part_" + name + "_" + member.name,
              member.array,
              "",
              (qualifiers(block.group(1) + block.group(3)) + " " + member.qualifiers).strip()),
          corners
              ? "mp_all_" + instance + "[mp_thread]." + member.name
              : (instance.isEmpty() ? "" : instance + ".") + member.name);
    }
    if (corners) return "struct mp_corner_" + name + " { " + left + "}; "
        + taken("mp_corner_" + name, instance, "");
    return instance.isEmpty()
        ? left.toString()
        : "struct mp_block_" + name + " { " + left + "} " + instance + ";";
  }

  private static final Pattern BINDING = Pattern.compile("\\bbinding\\s*=\\s*(\\d{1,3})\\b");

  /** What the layouts before a declaration say, without the word itself. */
  private static String layout(String before) {
    var out = new ArrayList<String>();
    LAYOUT.matcher(before).results().forEach(one -> out.add(one.group(1).strip()));
    return String.join(", ", out);
  }

  private static String qualifiers(String before) {
    return LAYOUT.matcher(before).replaceAll(" ").strip().replaceAll("\\s+", " ");
  }

  private static String blank(String statement) {
    return statement.replaceAll("[^\n]", "");
  }

  private void struct(String statement) {
    var struct = STRUCT.matcher(statement);
    if (!struct.matches()) return;
    structs.put(struct.group(1), members(struct.group(2)));
  }

  private static List<Variable> members(String text) {
    var out = new ArrayList<Variable>();
    var member = MEMBERS.matcher(text);
    while (member.find())
      for (var declarator : split(member.group(3))) {
        int bracket = declarator.indexOf('[');
        var name = bracket < 0 ? declarator : declarator.substring(0, bracket);
        var array = bracket < 0 ? "" : declarator.substring(bracket).strip();
        out.add(new Variable(member.group(2), name.strip(), array, "", member.group(1).strip()));
      }
    return out;
  }

  /** Which way something travels. A geometry program gets it once for each corner. */
  private enum Way {
    OUT,
    IN,
    CORNERS
  }

  /** Records a varying. One that is a struct travels as its members, however deep they are. */
  private void travels(String text, int at, Way way, Variable variable, String path)
      throws PackException {
    var members = structs.get(variable.type);
    if (members == null) {
      if (variable.slots() == 0)
        throw error(text, at, path + " needs an array size written as a number");
      if (rows(variable)) {
        var one = new Variable(variable.type, "", "", "", variable.qualifiers);
        for (int i = 0; i < variable.slots() / one.slots(); i++)
          travels(
              text,
              at,
              way,
              new Variable(
                  variable.type,
                  "mp_part_" + variable.name + "_" + i,
                  "",
                  "",
                  variable.qualifiers),
              path + "[" + i + "]");
        return;
      }
      if (way == Way.CORNERS) {
        corners.put(variable, path);
        return;
      }
      varying(variable);
      if (path.equals(variable.name)) return;
      parts.append(way == Way.OUT ? variable.name + " = " + path : path + " = " + variable.name)
          .append(";\n");
      return;
    }
    if (!variable.array.isEmpty())
      throw error(text, at, path + " is an array of structs, which is not supported yet");
    boolean first = path.equals(variable.name) || path.equals("mp_all_" + variable.name + "[mp_thread]");
    for (var member : members)
      travels(
          text,
          at,
          way,
          new Variable(
              member.type,
              (first ? "mp_part_" : "") + variable.name + "_" + member.name,
              member.array,
              "",
              variable.qualifiers),
          path + "." + member.name);
  }

  /** Many matrices with one name, which Metal does not hand from one stage to the other. */
  private static boolean rows(Variable variable) {
    return variable.type.startsWith("mat") && !variable.array.isEmpty();
  }

  /** Records a declaration. Returns what stays of it in the body, or null if all of it does. */
  private String declared(String text, int at, String statement) throws PackException {
    var constant = CONST.matcher(statement);
    if (constant.matches()) {
      settings.put(constant.group(2), constant.group(3));
      return constant.group(2).endsWith("Format") ? "" : null;
    }
    if (role == Role.GEOMETRY && shape(text, at, statement)) return "";
    var match = DECLARATION.matcher(statement);
    if (!match.matches()) return null;
    var left = new StringBuilder();
    var layout = layout(match.group(1) + match.group(3));
    var kind = match.group(2);
    var type = match.group(4);
    for (var declarator : split(match.group(6))) {
      var parts = declarator.split("=", 2);
      var name = parts[0].strip();
      var array = match.group(5).strip();
      int bracket = name.indexOf('[');
      if (bracket >= 0) {
        array = name.substring(bracket).strip();
        name = name.substring(0, bracket).strip();
      }
      var variable =
          new Variable(
              type,
              name,
              array,
              parts.length > 1 ? parts[1].strip() : "",
              qualifiers(match.group(1) + match.group(3)));
      if (kind.equals("uniform")) {
        // Packs repeat uniforms across included files.
        if (!seen.add(name)) continue;
        if (type.matches("[iu]?image\\w+")) {
          images.add(
              new Variable(
                  type,
                  name,
                  array,
                  layout.replaceAll("\\b(binding|location)\\s*=[^,]*,?", ""),
                  variable.qualifiers));
          continue;
        }
        (type.matches("[iu]?sampler\\w+") ? samplers : uniforms).add(variable);
      } else if (role == Role.GEOMETRY && kind.equals("in")) {
        // The first pair of brackets counts the corners.
        int close = array.indexOf(']');
        if (close < 0) throw error(text, at, name + " needs brackets for the corners");
        var one = new Variable(type, name, array.substring(close + 1).strip(), "", variable.qualifiers);
        left.append(taken(type, name, one.array)).append(" ");
        travels(text, at, Way.CORNERS, one, "mp_all_" + name + "[mp_thread]");
      } else if (vertex && !kind.equals("varying") && !kind.equals("out")) attributes.add(variable);
      else if (vertex || role == Role.GEOMETRY || !kind.equals("out")) {
        if (structs.containsKey(type) || rows(variable))
          left.append(variable.declaration()).append("; ");
        travels(text, at, vertex || role == Role.GEOMETRY ? Way.OUT : Way.IN, variable, name);
        // Written again only to promise how the depth changes, which it does not after our part.
      } else if (!name.equals("mp_FragDepth")) {
        int location = location(layout, name);
        if (outputs.putIfAbsent(location, variable) != null)
          throw error(text, at, "two outputs use location " + location);
      }
    }
    return left.toString();
  }

  /** The three corners a geometry program sees, and those of all triangles in its group. */
  private String taken(String type, String name, String array) {
    taken.add(name);
    return "shared " + type + " mp_all_" + name + "[mp_CORNERS]" + array + "; " + type + " " + name
        + "[3]" + array + ";";
  }

  /** Reads what a geometry program says about triangles. Returns false for everything else. */
  private boolean shape(String text, int at, String statement) throws PackException {
    var match = SHAPE.matcher(statement);
    if (!match.matches()) return false;
    var layout = layout(match.group(1));
    var words = List.of(layout.split("[\\s,]+"));
    if (match.group(2).equals("in")) {
      if (!words.contains("triangles") || layout.contains("invocations"))
        throw error(text, at, "only one run for each triangle is supported yet, not " + layout);
      return true;
    }
    var most = MOST.matcher(layout);
    if (most.find()) this.most = Integer.parseInt(most.group(1));
    points |= words.contains("points");
    if (words.contains("line_strip")) throw error(text, at, "making lines is not supported yet");
    return true;
  }

  private int location(String layout, String name) {
    var match = Pattern.compile("location\\s*=\\s*(\\d+)").matcher(layout);
    if (!match.find()) match = Pattern.compile("^outColor(\\d+)$").matcher(name);
    else return Integer.parseInt(match.group(1));
    if (match.matches()) return Integer.parseInt(match.group(1));
    int free = 0;
    while (outputs.containsKey(free)) free++;
    return free;
  }

  /** The buffers this shader writes, by output location. */
  Map<Integer, Integer> written() {
    var out = new TreeMap<Integer, Integer>();
    for (int location : outputs.keySet())
      if (location < targets.size()) out.put(location, targets.get(location));
    return out;
  }

  private static List<String> split(String declarators) {
    var out = new ArrayList<String>();
    int depth = 0;
    int start = 0;
    for (int i = 0; i < declarators.length(); i++) {
      char c = declarators.charAt(i);
      if (c == '(' || c == '[' || c == '{') depth++;
      if (c == ')' || c == ']' || c == '}') depth--;
      if (c != ',' || depth != 0) continue;
      out.add(declarators.substring(start, i));
      start = i + 1;
    }
    out.add(declarators.substring(start));
    return out;
  }

  private PackException error(String text, int offset, String message) {
    long line = 1 + text.substring(0, offset).chars().filter(c -> c == '\n').count();
    return new PackException(origin((int) line) + " " + message);
  }

  String origin(int line) {
    return line >= 1 && line <= origins.size() ? origins.get(line - 1) : path;
  }

  /** Turns "pack:12: error: text" into the pack's own file and line. */
  PackException located(String compilerMessage) {
    var out = new StringBuilder();
    for (var line : compilerMessage.split("\n")) {
      var match = Pattern.compile("^pack:(\\d+):\\s*(.*)$").matcher(line);
      if (!match.matches() || out.toString().lines().count() >= 3) continue;
      if (!out.isEmpty()) out.append('\n');
      out.append(origin(Integer.parseInt(match.group(1)))).append(' ').append(match.group(2));
    }
    if (out.isEmpty()) return new PackException(path + " " + compilerMessage.strip());
    // Many programs may share the file with the fault.
    return new PackException(
        out.indexOf(path) == (path.startsWith("/") ? 0 : 1)
            ? out.toString()
            : out + "\n(included by " + path + ")");
  }
}
