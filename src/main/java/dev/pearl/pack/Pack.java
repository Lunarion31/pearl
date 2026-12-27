package dev.pearl.pack;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.GpuFormat;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Stream;
import org.joml.Vector4f;

/**
 * A pack compiled as far as possible without a GPU, so it can load on a background thread.
 *
 * @param setup the dimension folder, profile and options in use, for the log
 */
record Pack(
    String name,
    List<String> setup,
    List<Program> passes,
    World world,
    Shadow shadow,
    Light light,
    Frame.Lag lag,
    boolean focuses,
    Map<Integer, Target> targets,
    Ids ids,
    Rules rules,
    List<String> notes) {
  static final int BUFFERS = 16;

  /** How many colors the shadow map can have. */
  static final int SHADOW_COLORS = 8;

  /** How many buffers Metal can draw to at once. */
  static final int AT_ONCE = 8;

  /**
   * The full-screen passes in their order: once, at the start of a frame, after the shadow map,
   * before the world, before water, after everything.
   */
  static final List<String> GROUPS =
      List.of("setup", "begin", "shadowcomp", "prepare", "deferred", "composite", "final");

  static final float HAND_DEPTH = 0.125f;

  private static final String FOCUS = "centerDepthSmooth";

  /** The programs that draw the shadow map, and how to store what they color. */
  record Shadow(World casters, Map<Integer, Target> targets) {}

  /** How the pack wants one color buffer stored. */
  /**
   * @param clear whether every frame starts with an empty buffer
   * @param color what empty means to the pack, or null for what is usual for that buffer
   */
  record Target(GpuFormat format, boolean clear, Vector4f color) {
    Target(GpuFormat format, boolean clear) {
      this(format, clear, null);
    }
  }

  /** One world program, compiled for one kind of geometry. */
  record Use(String program, Geometry geometry) {}

  /**
   * The programs that draw the world, either for the camera or for the shadow map. A pack without
   * any leaves that to the game's own shaders, which draw to the pack's first buffer.
   *
   * @param attached the buffers they write between them, always starting with the first
   * @param groups the same in as many parts as it takes to draw to all of a part at once. The first
   *     buffer is in the first part. Each program needs only one of them.
   * @param available the gbuffers or shadow programs the pack contains
   */
  record World(
      boolean shadow,
      List<Integer> attached,
      List<List<Integer>> groups,
      Set<String> available,
      Map<Use, Program> programs) {
    /** The part of the buffers a program draws to, by its place in the list. */
    int group(Program program) {
      return group(groups, program.targets());
    }

    static int group(List<List<Integer>> groups, Collection<Integer> targets) {
      for (int i = 0; i < groups.size(); i++) if (groups.get(i).containsAll(targets)) return i;
      throw new IllegalStateException("No pass draws to " + targets);
    }

    /** Divides what programs draw to. Programs with the most buffers go first. */
    static List<List<Integer>> groups(Collection<? extends Collection<Integer>> programs) {
      var all = new TreeSet<Integer>(List.of(0));
      programs.forEach(all::addAll);
      if (all.size() <= AT_ONCE) return List.of(List.copyOf(all));
      var groups = new ArrayList<TreeSet<Integer>>();
      groups.add(new TreeSet<>(List.of(0)));
      programs.stream()
          .distinct()
          .sorted(Comparator.comparing(targets -> -targets.size()))
          .forEach(
              targets -> {
                for (var group : groups) {
                  var both = new TreeSet<>(group);
                  both.addAll(targets);
                  if (both.size() > AT_ONCE) continue;
                  group.addAll(targets);
                  return;
                }
                groups.add(new TreeSet<>(targets));
              });
      return groups.stream().map(List::copyOf).toList();
    }

    /** The programs in use, without repeats. */
    List<String> names() {
      return programs.keySet().stream().map(Use::program).distinct().toList();
    }

    /** Whether the pack draws every pipeline of this kind. */
    boolean covers(Geometry.Kind kind) {
      return Geometry.pipelines().stream()
          .filter(p -> Geometry.of(p, Place.WORLD).kind() == kind)
          .allMatch(
              p ->
                  places().stream()
                      .filter(place -> Geometry.of(p, place) != null)
                      .allMatch(place -> find(p, place) != null));
    }

    /** What these programs have to draw. */
    List<Place> places() {
      return shadow ? List.of(Place.SHADOW) : CAMERA;
    }

    /** Returns null when the game's own shader draws this. */
    Program find(RenderPipeline pipeline, Place place) {
      var use = use(available, pipeline, place);
      return use == null ? null : programs.get(use);
    }
  }

  private static final List<Place> CAMERA =
      List.of(Place.WORLD, Place.MOON, Place.HAND, Place.HAND_WATER);

  private static final List<String> OLD_NAMES =
      List.of(
          "gcolor", "gdepth", "gnormal", "composite", "gaux1", "gaux2", "gaux3", "gaux4");

  static final Map<String, String> MACROS =
      new HashMap<>(
          Map.of(
              "MC_VERSION", Game.VERSION,
              "MC_GL_VERSION", "460",
              "MC_GLSL_VERSION", "460",
              // Packs take the name of this system for its old OpenGL, and leave things out that
              // Metal can do.
              "MC_OS_OTHER", "",
              "MC_GL_VENDOR_OTHER", "",
              "MC_GL_RENDERER_OTHER", "",
              "MC_RENDER_QUALITY", "1.0",
              "MC_SHADOW_QUALITY", "1.0",
              "MC_HAND_DEPTH", "" + HAND_DEPTH));

  static {
    // Iris and OptiFine give some values another meaning. This version follows what is
    // documented for Iris, so packs have to know. The number is the Iris version it resembles.
    MACROS.put("IS_IRIS", "");
    MACROS.put("IRIS_VERSION", "11103");
    // The game sorts what is see-through, and so does Sodium.
    MACROS.put("IRIS_HAS_TRANSLUCENCY_SORTING", "");
    MACROS.put("MAX_COLOR_BUFFERS", "" + BUFFERS);
    // OptiFine has a setting for each, which is on. Without such maps, surfaces are plain.
    MACROS.put("MC_NORMAL_MAP", "");
    MACROS.put("MC_SPECULAR_MAP", "");
    // Lists may hold tags, which count less than single names.
    MACROS.put("IRIS_TAG_SUPPORT", "2");
    // Packs may draw the shimmer of enchanted things themselves, see Program.
    if (Game.INLINE_GLINT) MACROS.put("IRIS_INLINE_GLINT", "");
    for (int i = 0; i < Geometry.STAGES.size(); i++)
      MACROS.put("MC_RENDER_STAGE_" + Geometry.STAGES.get(i), "" + i);
  }

  /** Every name of a color buffer. Frames look them up for each texture of each pass. */
  private static final Map<String, Integer> BUFFER_NAMES = new HashMap<>();

  static {
    for (int i = 0; i < BUFFERS; i++) BUFFER_NAMES.put("colortex" + i, i);
    for (int i = 0; i < OLD_NAMES.size(); i++) BUFFER_NAMES.put(OLD_NAMES.get(i), i);
  }

  static int buffer(String sampler) {
    return BUFFER_NAMES.getOrDefault(sampler, -1);
  }

  /** What old packs call a color buffer, or null. */
  static String oldName(int buffer) {
    return buffer >= 0 && buffer < OLD_NAMES.size() ? OLD_NAMES.get(buffer) : null;
  }

  private static final Map<String, Integer> SHADOW_NAMES = new HashMap<>(Map.of("shadowcolor", 0));

  static {
    for (int i = 0; i < SHADOW_COLORS; i++) SHADOW_NAMES.put("shadowcolor" + i, i);
    // Those that hold whole numbers go by their type as well, see Program.
    for (var type : List.of("usampler2D ", "isampler2D ")) {
      for (var name : List.copyOf(SHADOW_NAMES.keySet()))
        if (name.indexOf(' ') < 0) SHADOW_NAMES.put(type + name, SHADOW_NAMES.get(name));
      for (var name : List.copyOf(BUFFER_NAMES.keySet()))
        if (name.indexOf(' ') < 0) BUFFER_NAMES.put(type + name, BUFFER_NAMES.get(name));
    }
  }

  /** The number of a color of the shadow map, or -1. */
  static int shadowColor(String sampler) {
    return SHADOW_NAMES.getOrDefault(sampler, -1);
  }

  static boolean depth(String sampler) {
    return sampler.matches("depthtex[0-2]|gdepthtex");
  }

  static boolean readable(String sampler, boolean world) {
    return buffer(sampler) >= 0
        || depth(sampler)
        || shadow(sampler)
        || sampler.matches("noisetex|lightmap")
        || world && WORLD_SAMPLERS.contains(sampler);
  }

  /** Whether a texture belongs to the shadow map, compared or not. */
  static boolean shadow(String sampler) {
    return shadowDepth(sampler) || shadowColor(sampler) >= 0;
  }

  static boolean shadowDepth(String sampler) {
    return sampler.matches("(" + Program.COMPARED + ")?(shadow|watershadow|shadowtex[01])");
  }

  static boolean drawsShadow(String program) {
    return program.matches("shadow(_\\w+)?");
  }

  /** Whether nothing of what was there is left after a full-screen pass. */
  boolean fills(Program pass) {
    return pass.covers()
        && rules.area(pass.name()).equals(Rules.Area.ALL)
        && !rules.blends(pass.name());
  }

  /**
   * Whether both copies of a buffer have to start out empty: some pass leaves a part of one alone, or
   * the pack swaps them itself, usually to draw see-through things into a copy of their own.
   */
  boolean both(int buffer) {
    return rules.swaps(buffer)
        || passes.stream()
            .anyMatch(
                p -> !colorsShadow(p.name()) && p.targets().contains(buffer) && !fills(p));
  }

  /** Whether what a program draws to are the colors of the shadow map. */
  static boolean colorsShadow(String program) {
    return drawsShadow(program) || group(program).equals("shadowcomp");
  }

  /** What may draw the enchantment shimmer, best first. */
  private static final List<String> SHIMMERS =
      List.of("gbuffers_armor_glint", "gbuffers_textured", "gbuffers_basic");

  private static final Set<String> WORLD_SAMPLERS =
      Set.of("gtexture", "tex", "normals", "specular");

  private static Use use(Set<String> available, RenderPipeline pipeline, Place place) {
    for (var name : Geometry.programs(pipeline, place))
      if (available.contains(name)) return new Use(name, Geometry.of(pipeline, place));
    return null;
  }

  /** Where the player's choices for a pack are kept. Other shader mods use the same file. */
  static Path choices(Path shaderpacks, String name) {
    return shaderpacks.resolve(name + ".txt");
  }

  /**
   * A program that is read, but not linked yet.
   *
   * @param vertex null for a compute program
   * @param between a geometry program, or null
   * @param odd why the geometry program is left out
   */
  private record Draft(String name, Stage vertex, Stage between, Stage fragment, Set<String> odd) {
    Draft(String name, Stage vertex, Stage fragment) {
      this(name, vertex, null, fragment, new ConcurrentSkipListSet<>());
    }

    List<Stage> stages() {
      return Stream.of(vertex, between, fragment).filter(Objects::nonNull).toList();
    }

    boolean colorsShadow() {
      return vertex != null && Pack.colorsShadow(name)
          || fragment.images.stream().anyMatch(i -> i.name().startsWith("shadowcolorimg"));
    }
  }

  /** The drafts of the programs that draw the world or the shadow map, and what draws what. */
  private record Drafts(Set<String> available, Set<Use> uses, Map<String, Draft> programs) {}

  /** Where one dimension's shaders come from. */
  private record Origin(
      Options options,
      String folder,
      List<String> names,
      Rules rules,
      Map<String, String> macros) {
    /** A full-screen pass, or a compute program by its file name. */
    Draft draft(String name) throws PackException {
      if (!name.endsWith(".csh")) return new Draft(name, vertex(name, false), fragment(name));
      return new Draft(
          name.substring(0, name.length() - 4),
          null,
          new Stage(Source.load(options, path(name)), Stage.Role.COMPUTE, macros));
    }

    Stage fragment(String program) throws PackException {
      return new Stage(Source.load(options, path(program) + ".fsh"), false, macros);
    }

    Stage vertex(String program, boolean world) throws PackException {
      var source = Source.load(options, path(program) + ".vsh");
      return source == null
          ? Program.defaultVertex(macros, world)
          : new Stage(source, true, macros);
    }

    /** A geometry program. */
    Stage between(String program) throws PackException {
      return new Stage(
          Source.load(options, path(program) + ".gsh"), Stage.Role.GEOMETRY, macros);
    }

    private String path(String program) {
      return folder.isEmpty() ? program : folder + "/" + program;
    }
  }

  /** Returns null if the pack leaves this dimension to the game. */
  static Pack load(Path shaderpacks, String name, String dimension) throws PackException {
    try (var files = PackFiles.open(shaderpacks, name)) {
      var folder = Worlds.folder(files, dimension);
      if (folder == null) return null;
      var notes = new ArrayList<String>();
      var odd = new TreeSet<String>();
      var plain = PropertiesFile.read(files, Rules.FILE, MACROS);
      var known = new HashMap<>(MACROS);
      known.putAll(Rules.features(plain));
      if (known.size() > MACROS.size()) plain = PropertiesFile.read(files, Rules.FILE, known);
      var options = Options.load(files, choices(shaderpacks, name), plain, notes);
      var macros = new HashMap<>(known);
      macros.putAll(options.macros());
      var rules =
          Rules.load(
              files,
              plain,
              PropertiesFile.read(files, Rules.FILE, macros, odd),
              options,
              folder,
              notes);
      // Switched off counts as not there, so another program may take over.
      var names =
          files.list(folder).stream()
              .filter(n -> !rules.disabled().contains(n.replaceFirst("\\.\\w+$", "")))
              .toList();
      var origin = new Origin(options, folder, names, rules, known);
      // Everything is read before anything is linked, because the constants of one program say what
      // the others find in a buffer.
      var drafts = new ArrayList<>(each(passes(names), origin::draft));
      var world = drafts(origin, false);
      if (drafts.isEmpty() && world.programs.isEmpty())
        throw new PackException(name + " has no gbuffers, composite or final shader to run");
      var read = new ArrayList<>(drafts);
      read.addAll(world.programs.values());
      // Nobody would see the map otherwise. But some only draw it to note the blocks around.
      boolean seen =
          read.stream().anyMatch(d -> readsShadow(d, rules))
              || !(rules.stores().isEmpty() && rules.storages().isEmpty())
                  && names.contains("shadow.vsh");
      boolean allowed = rules.on("shadow.enabled") && !rules.disabled().contains("shadow");
      var casters = seen && allowed ? drafts(origin, true) : null;
      if (casters == null) {
        read.removeIf(Draft::colorsShadow);
        drafts.removeIf(Draft::colorsShadow);
      } else read.addAll(casters.programs.values());
      var settings = new LinkedHashMap<String, String>();
      for (var draft : read)
        for (var stage : draft.stages()) {
          settings.putAll(stage.settings);
          odd.addAll(stage.odd);
        }
      var formats = new Formats(settings);
      var idle = new ArrayList<String>();
      var lent = new TreeSet<String>();
      for (var draft : read)
        for (var stage : draft.stages())
          for (var image : stage.images)
            if (Store.slot(image, rules.stores(), formats) < 0 && rules.lend(image))
              lent.add(image.name());
      if (!lent.isEmpty())
        notes.add("Images that do not exist, so they stay empty: " + String.join(", ", lent));
      var programs = new ArrayList<Program>();
      for (var program :
          each(
              drafts,
              d ->
                  d.vertex == null
                      ? Program.compute(d.name, d.fragment, rules, formats)
                      : Program.link(
                          d.name, d.vertex, d.fragment, d.name.equals("final"), rules, formats)))
        if (program.idle()) idle.add(program.name());
        else programs.add(program);
      var drawn = world(world, origin, settings, formats, false);

      var used = new TreeSet<>(drawn.attached);
      var colors = new TreeSet<Integer>();
      for (var program : programs)
        if (program.compute() == null && !program.name().equals("final"))
          (colorsShadow(program.name()) ? colors : used).addAll(program.targets());
      var all = new ArrayList<>(programs);
      all.addAll(drawn.programs.values());
      World cast = null;
      if (casters != null) {
        cast = world(casters, origin, settings, formats, true);
        colors.addAll(cast.attached);
        all.addAll(cast.programs.values());
      }
      for (var program : all) {
        rules.textures().others(program).stream()
            .map(Pack::buffer)
            .filter(b -> b >= 0)
            .forEach(used::add);
        for (int slot : program.images())
          if (Store.color(slot)) used.add(slot - Store.COLORS);
          else if (Store.colorRead(slot)) used.add(slot - Store.READ);
          else if (Store.shadow(slot)) colors.add(slot - Store.SHADOWS);
      }
      Shadow shadow = null;
      if (cast != null) {
        var stored = new TreeMap<Integer, Target>();
        for (int index : colors)
          stored.put(index, target("shadowcolor" + index, "", settings, formats, notes));
        shadow = new Shadow(cast, stored);
      }
      var targets = new TreeMap<Integer, Target>();
      for (int index : used) {
        var old = oldName(index);
        targets.put(
            index, target("colortex" + index, old == null ? "" : old, settings, formats, notes));
      }
      var light = Light.of(settings, notes);
      sizes(rules, drawn, programs, notes);
      if (!seen && names.contains("shadow.fsh"))
        notes.add("No program reads the shadow map, so it is not drawn");
      notes(notes, names, files.list(""), all, idle, settings, shadow != null);
      for (var draft : read)
        for (var reason : draft.odd)
          notes.add(draft.name + ".gsh is left out: " + reason.replace('\n', ' '));
      if (Formats.whole(targets.get(0).format()))
        notes.add("colortex0 holds whole numbers, so what no program of the pack draws is missing");
      var ids = Ids.load(files, macros, notes);
      if (!odd.isEmpty())
        notes.add("Followed only as far as it makes sense: " + PropertiesFile.some(odd));
      return new Pack(
          name,
          setup(folder, options),
          List.copyOf(programs),
          drawn,
          shadow,
          light,
          Frame.Lag.of(settings, notes),
          rules.values().reads(FOCUS)
              || read.stream()
                  .flatMap(d -> d.stages().stream())
                  .flatMap(s -> s.uniforms.stream())
                  .anyMatch(u -> u.name().equals(FOCUS)),
          targets,
          ids,
          rules,
          List.copyOf(notes));
    }
  }

  private static List<String> setup(String folder, Options options) {
    var out = new ArrayList<String>();
    if (!folder.isEmpty()) out.add(folder);
    if (options.profile() != null) out.add("profile " + options.profile());
    options.chosen().forEach((option, value) -> out.add(option + "=" + value));
    return List.copyOf(out);
  }

  /** The buffers of one pass must agree on their size, and the world always fills the screen. */
  private static void sizes(Rules rules, World world, List<Program> passes, List<String> notes)
      throws PackException {
    for (int index : world.attached)
      if (rules.sized().remove(index))
        notes.add(
            "colortex" + index + " keeps the size of the screen, because the world is drawn to it");
    for (var pass : passes)
      if (!pass.name().equals("final")
          && !colorsShadow(pass.name())
          && pass.targets().stream().map(rules::size).distinct().count() > 1)
        throw new PackException(pass.name() + " writes buffers of different sizes");
  }

  /** Whether a program looks at the shadow map, which the pack may have a picture for instead. */
  private static boolean readsShadow(Draft draft, Rules rules) {
    var group = Textures.stage(draft.name);
    return draft.stages().stream()
        .flatMap(s -> s.samplers.stream())
        .anyMatch(
            s ->
                shadow(s.name().replaceFirst("HW$", ""))
                    && rules.textures().find(group, s.name()) == null);
  }

  /** Reads every program the world or the shadow map needs. The shadow map always has one. */
  private static Drafts drafts(Origin origin, boolean shadow) throws PackException {
    var names = origin.names;
    var available = new TreeSet<String>();
    for (var file : names) {
      if (!file.endsWith(".fsh")) continue;
      var name = file.substring(0, file.length() - 4);
      if (shadow ? drawsShadow(name) : name.matches("gbuffers_\\w+")) available.add(name);
    }
    if (shadow) available.add("shadow");
    // The shimmer needs the very same depth as what is under it, which the game's shader does not
    // get once that comes from the pack.
    else if (!Game.INLINE_GLINT
        && available.stream().anyMatch(name -> !SHIMMERS.contains(name))
        && Collections.disjoint(available, SHIMMERS)) available.add(SHIMMERS.getFirst());
    var uses = new LinkedHashSet<Use>();
    for (var pipeline : Geometry.pipelines())
      for (var place : shadow ? List.of(Place.SHADOW) : CAMERA) {
        var use = use(available, pipeline, place);
        if (use != null) uses.add(use);
      }
    var needed = uses.stream().map(Use::program).distinct().toList();
    var programs = new LinkedHashMap<String, Draft>();
    for (var draft :
        each(
            needed,
            program -> {
              boolean own = names.contains(program + ".fsh");
              var fragment =
                  own
                      ? origin.fragment(program)
                      : shadow
                          ? Program.defaultShadow(origin.macros)
                          : Program.defaultGlint(origin.macros);
              if (shadow && !fragment.listed) fragment.targets = List.of(0, 1);
              var vertex =
                  own ? origin.vertex(program, true) : Program.defaultVertex(origin.macros, true);
              if (!shadow || !own || !names.contains(program + ".gsh"))
                return new Draft(program, vertex, fragment);
              var odd = new ConcurrentSkipListSet<String>();
              Stage between = null;
              try {
                between = origin.between(program);
              } catch (PackException e) {
                odd.add(e.getMessage());
              }
              return new Draft(program, vertex, between, fragment, odd);
            })) programs.put(draft.name, draft);
    return new Drafts(available, uses, programs);
  }

  /** Links what {@link #drafts} has read. */
  private static World world(
      Drafts drafts, Origin origin, Map<String, String> settings, Formats formats, boolean shadow)
      throws PackException {
    // The game's own shaders write the first buffer, so it is always there.
    var attached = new TreeSet<Integer>(List.of(0));
    var written = new ArrayList<Collection<Integer>>();
    for (var draft : drafts.programs.values()) {
      var targets = new TreeSet<>(draft.fragment.written().values());
      if (shadow && !targets.isEmpty() && targets.getLast() >= SHADOW_COLORS)
        throw new PackException(
            draft.fragment.path + " writes shadowcolor" + targets.getLast()
                + ", which does not exist");
      written.add(targets);
      attached.addAll(targets);
    }
    var groups = World.groups(written);
    var shade =
        new Geometry.Shade(
            origin.rules.on("oldLighting"),
            origin.rules.on("separateAo"),
            Light.corners(settings));
    var linked =
        each(
            drafts.uses,
            use -> {
              var draft = drafts.programs.get(use.program);
              Step<Stage, Program> link =
                  between ->
                      Program.link(
                          use.program,
                          draft.vertex,
                          draft.fragment,
                          groups.get(World.group(groups, draft.fragment.written().values())),
                          use.geometry,
                          origin.rules,
                          formats,
                          shade,
                          between);
              if (draft.between == null || use.geometry.fetch() == null) return link.run(null);
              try {
                return link.run(draft.between);
              } catch (PackException e) {
                // Without it the shadow map lacks something. Without the pack everything does.
                var program = link.run(null);
                draft.odd.add(e.getMessage());
                return program;
              }
            });
    var programs = new LinkedHashMap<Use, Program>();
    for (var use : drafts.uses) programs.put(use, linked.get(programs.size()));
    return new World(shadow, List.copyOf(attached), groups, drafts.available, programs);
  }

  private interface Step<A, B> {
    B run(A item) throws PackException;
  }

  /**
   * Translating a large pack takes one core most of a minute, so half of them share it. The game
   * needs the others. Results come in order, and so does the first fault.
   */
  private static <A, B> List<B> each(Collection<A> items, Step<A, B> work) throws PackException {
    int cores = Math.max(1, Runtime.getRuntime().availableProcessors() / 2);
    try (var workers =
        Executors.newFixedThreadPool(
            cores, Thread.ofPlatform().daemon().stackSize(PackLoader.STACK).name("Shader pack ", 0).factory())) {
      var pending = items.stream().map(item -> workers.submit(() -> work.run(item))).toList();
      var out = new ArrayList<B>();
      try {
        for (var one : pending) out.add(one.get());
      } catch (ExecutionException e) {
        workers.shutdownNow();
        if (e.getCause() instanceof PackException fault) throw fault;
        throw new IllegalStateException(e.getCause());
      } catch (InterruptedException e) {
        workers.shutdownNow();
        Thread.currentThread().interrupt();
        throw new PackException("Loading was interrupted");
      }
      return out;
    }
  }

  private static List<String> passes(List<String> names) {
    var out = new ArrayList<String>();
    for (var group : GROUPS)
      for (int i = 0; i < (group.equals("final") ? 1 : 100); i++) {
        var pass = i == 0 ? group : group + i;
        // Compute programs go first, the one without a letter before the others.
        if (names.contains(pass + ".csh")) out.add(pass + ".csh");
        for (char letter = 'a'; letter <= 'z'; letter++)
          if (names.contains(pass + "_" + letter + ".csh")) out.add(pass + "_" + letter + ".csh");
        // The setup only calculates.
        if (names.contains(pass + ".fsh") && !group.equals("setup")) out.add(pass);
      }
    return out;
  }

  /** Which of the {@link #GROUPS} a pass belongs to. */
  static String group(String pass) {
    return pass.replaceFirst("\\d*(_[a-z])?$", "");
  }

  private static Target target(
      String name,
      String oldName,
      Map<String, String> settings,
      Formats formats,
      List<String> notes)
      throws PackException {
    var format = formats.asked(name);
    var stored = Formats.of(format);
    if (stored == null)
      throw new PackException(name + " asks for " + format + ", which is not supported yet");
    var clear = settings.getOrDefault(name + "Clear", settings.get(oldName + "Clear"));
    var setting = name + "ClearColor";
    if (!settings.containsKey(setting)) setting = oldName + "ClearColor";
    var color = settings.get(setting);
    if (color == null) return new Target(stored, !"false".equals(clear));
    var numbers = Program.numbers(color, "vec4", 4);
    if (numbers == null) notes.add(setting + " is left out, because it is no vec4: " + color);
    return new Target(
        stored,
        !"false".equals(clear),
        numbers == null
            ? null
            : new Vector4f(
                numbers.get(0).floatValue(),
                numbers.get(1).floatValue(),
                numbers.get(2).floatValue(),
                numbers.get(3).floatValue()));
  }

  /** Everything the pack contains that this version leaves out, so nothing is dropped silently. */
  private static void notes(
      List<String> out,
      List<String> names,
      List<String> root,
      List<Program> programs,
      List<String> idle,
      Map<String, String> settings,
      boolean shadows) {
    var skipped =
        names.stream()
            .filter(n -> n.matches(".+\\.(fsh|csh|gsh|tcs|tes)"))
            .map(n -> n.endsWith(".fsh") ? n.substring(0, n.length() - 4) : n)
            .filter(
                n ->
                    programs.stream()
                        .noneMatch(
                            p ->
                                n.equals(p.compute() == null ? p.name() : p.name() + ".csh")
                                    || p.mesh() && n.equals(p.name() + ".gsh")))
            .filter(n -> (shadows || !drawsShadow(n)) && !idle.contains(n))
            .toList();
    if (!skipped.isEmpty()) out.add("Not run yet: " + String.join(", ", skipped));
    var ignored = new TreeSet<String>();
    programs.forEach(p -> ignored.addAll(p.ignoredUniforms()));
    var uncalled = new TreeSet<>(ignored);
    uncalled.removeIf(name -> !name.endsWith("()"));
    ignored.removeAll(uncalled);
    if (!uncalled.isEmpty())
      out.add("Nothing calls these, and they use unknown names, so they are left out: "
          + String.join(", ", uncalled));
    var unknown = new TreeSet<>(ignored);
    unknown.retainAll(Geometry.UNKNOWN);
    ignored.removeAll(unknown);
    var kept = new TreeSet<>(ignored);
    kept.removeIf(name -> !name.contains("="));
    ignored.removeAll(kept);
    if (!ignored.isEmpty()) out.add("Uniforms read as zero: " + String.join(", ", ignored));
    if (!kept.isEmpty())
      out.add("Uniforms that keep the pack's own value: " + String.join(", ", kept));
    if (!unknown.isEmpty()) out.add("Vertex data left empty: " + String.join(", ", unknown));
    var missing = new TreeSet<String>();
    for (var program : programs)
      for (var sampler : program.samplers().keySet())
        if (sampler.startsWith(Program.MISSING))
          missing.add(
              sampler.substring(sampler.lastIndexOf(' ') + 1) + " in " + group(program.name()));
    if (!missing.isEmpty())
      out.add("Textures that do not exist there, so they are blank: " + String.join(", ", missing));
    var unlisted = new TreeMap<String, Set<String>>();
    programs.forEach(
        p ->
            p.ids().stream()
                .filter(id -> !root.contains(Ids.SOURCES.get(id)))
                .forEach(
                    id ->
                        unlisted.computeIfAbsent(Ids.SOURCES.get(id), f -> new TreeSet<>()).add(id)));
    unlisted.forEach(
        (file, ids) ->
            out.add(
                "There is no " + file + ", so these always read as " + Ids.UNKNOWN + ": "
                    + String.join(", ", ids)));
    settings.forEach(
        (name, value) -> {
          if (name.equals("shadowMapFov")) out.add(name + " is not supported yet");
        });
  }
}
