package dev.pearl.pack;

import java.nio.ByteBuffer;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * A linked program: SPIR-V for both stages and what they read and write. Without a geometry it
 * covers the screen.
 *
 * @param ignoredUniforms what it reads that has no real value
 * @param ids which of {@link Ids#SOURCES} it reads
 * @param mipmaps the buffers that need their smaller copies before it runs
 * @param images the slots of what it reads or writes without a sampler, see {@link Store}
 * @param buffers the slots of the memory it shares with others, see {@link Storage}
 * @param compute null for programs that draw. The others have all their code in the fragment part.
 * @param covers whether a pass surely writes every pixel, so nothing of the old picture is left
 */
record Program(
    String name,
    Geometry geometry,
    ByteBuffer vertex,
    ByteBuffer fragment,
    Map<String, Integer> samplers,
    List<Integer> targets,
    Set<String> ignoredUniforms,
    Set<String> ids,
    Set<Integer> mipmaps,
    Set<Integer> images,
    Set<Integer> buffers,
    Compute compute,
    boolean covers) {
  /** Whether its corners come from a mesh shader, see {@link Mesh}. */
  boolean mesh() {
    return vertex != null && dev.pearl.Warm.mesh(vertex);
  }

  /** Whether it leaves everything as it is. Packs switch passes off this way. */
  boolean idle() {
    return geometry == null && compute == null && targets.isEmpty() && images.isEmpty()
        && buffers.isEmpty();
  }

  /**
   * How a program without a picture runs.
   *
   * @param size how many runs make a group
   * @param groups how many groups there are, or for each pixel if they follow the screen
   * @param shared the bytes of a buffer that stands in for the memory of its group, or 0
   */
  record Compute(
      List<Integer> size,
      List<Double> groups,
      boolean screen,
      int shared) {
    /** The number of groups along one side of a picture. */
    int groups(int axis, int pixels) {
      double count = groups.get(axis);
      return (int) (screen && axis < 2 ? Math.ceil(count * pixels / size.get(axis)) : count);
    }
  }

  // Metal has 16 sampler slots, and bindings become slots.
  static final int BLOCK = 16;

  /** The game's overlay texture, which holds the hurt flash. */
  static final String OVERLAY = "Sampler1";

  static final String GLINT = "GlintSampler";
  static final String DISSOLVE = "DissolveMaskSampler";

  /** The size of the atlas a program reads, or zero for other textures. */
  private static final String ATLAS = "atlasSize";

  /** Marks a shadow map that is read through a comparison. */
  static final String COMPARED = "compared ";

  /** Marks a texture with a depth. A flat one may go by the same name. */
  static final String VOLUME = "volume ";

  /** Stands for the texture of something that has none. */
  static final String WHITE = "white ";

  /** Marks a texture that does not exist, with its type before its name. OpenGL lets that pass. */
  static final String MISSING = "missing ";

  private static final String MIPMAPS = "MipmapEnabled";

  private static final String FUNCTIONS =
      """
      #define texture1D texture
      #define texture2D texture
      #define texture3D texture
      #define textureCube texture
      #define texture2DLod textureLod
      #define texture2DLodEXT textureLod
      #define texture3DLod textureLod
      #define texture2DProj textureProj
      #define texture2DGrad textureGrad
      #define texture2DGradARB textureGrad
      #define texelFetch2D texelFetch
      #define shadow2D(map, at) vec4(texture(map, at))
      #define shadow2DLod(map, at, lod) vec4(textureLod(map, at, lod))
      #define shadow2DProj(map, at) vec4(textureProj(map, at))
      #define min3(a, b, c) min(a, min(b, c))
      #define max3(a, b, c) max(a, max(b, c))
      #define mid3(a, b, c) max(min(a, b), min(max(a, b), c))
      """;

  private static final String MATRICES =
      """
      const mat4 mp_ModelViewMatrix = mat4(1.0);
      const mat4 mp_ModelViewMatrixInverse = mat4(1.0);
      const mat4 mp_ProjectionMatrix =
          mat4(2.0,0.0,0.0,0.0, 0.0,2.0,0.0,0.0, 0.0,0.0,1.0,0.0, -1.0,-1.0,0.0,1.0);
      const mat4 mp_ProjectionMatrixInverse =
          mat4(0.5,0.0,0.0,0.0, 0.0,0.5,0.0,0.0, 0.0,0.0,1.0,0.0, 0.5,0.5,0.0,1.0);
      const mat4 mp_ModelViewProjectionMatrix = mp_ProjectionMatrix;
      const mat3 mp_NormalMatrix = mat3(1.0);
      const mat4 mp_TextureMatrix[8] = mat4[8](
          mat4(1.0), mat4(1.0), mat4(1.0), mat4(1.0), mat4(1.0), mat4(1.0), mat4(1.0), mat4(1.0));
      """;

  private static final String NUMBERS =
      """
      #define mp_VertexID gl_VertexIndex
      #define mp_InstanceID gl_InstanceIndex
      """;

  // The unit square packs expect as gl_Vertex, in a strip. Some move it to a part of the picture.
  private static final String VERTEX =
      """
      vec2 mp_uv = vec2(gl_VertexIndex & 1, gl_VertexIndex >> 1);
      vec4 mp_Vertex = vec4(mp_uv, 0.0, 1.0);
      vec4 mp_MultiTexCoord0 = mp_Vertex;
      const vec4 mp_MultiTexCoord1 = vec4(0.0, 0.0, 0.0, 1.0);
      const vec4 mp_MultiTexCoord2 = mp_MultiTexCoord1;
      const vec4 mp_MultiTexCoord3 = mp_MultiTexCoord1;
      const vec3 mp_Normal = vec3(0.0, 0.0, 1.0);
      const vec4 mp_Color = vec4(1.0);
      vec4 mp_ftransform() { return mp_ProjectionMatrix * mp_Vertex; }
      """;

  private static final String DEFAULT_VERTEX =
      """
      #version 120
      varying vec2 texcoord;
      void main() {
        gl_Position = ftransform();
        texcoord = gl_MultiTexCoord0.xy;
        gl_TexCoord[0] = gl_MultiTexCoord0;
      }
      """;

  private static final String DEFAULT_WORLD_VERTEX =
      """
      #version 120
      varying vec2 texcoord, lmcoord;
      varying vec4 glcolor;
      varying vec3 normal;
      void main() {
        gl_Position = ftransform();
        texcoord = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy;
        lmcoord = (gl_TextureMatrix[1] * gl_MultiTexCoord1).xy;
        gl_TexCoord[0] = gl_TextureMatrix[0] * gl_MultiTexCoord0;
        gl_TexCoord[1] = gl_TextureMatrix[1] * gl_MultiTexCoord1;
        gl_FrontColor = glcolor = gl_Color;
        normal = gl_NormalMatrix * gl_Normal;
      }
      """;

  private static final String TEXTURED =
      """
      #version 120
      uniform sampler2D gtexture;
      varying vec2 texcoord;
      varying vec4 glcolor;
      void main() { gl_FragColor = texture2D(gtexture, texcoord) * glcolor; }
      """;

  private static final String FOG =
      """
      struct mp_FogParameters { vec4 color; float density, start, end, scale; };
      #define mp_Fog mp_FogParameters( \
          mp_fogColor, mp_fogRange.z, mp_fogRange.x, mp_fogRange.y, mp_fogRange.w)
      """;

  static Stage defaultVertex(Map<String, String> macros, boolean world) throws PackException {
    return new Stage(
        Source.of("(default vertex shader)", world ? DEFAULT_WORLD_VERTEX : DEFAULT_VERTEX),
        true,
        macros);
  }

  /** Draws shadows for a pack that reads them without saying how. */
  static Stage defaultShadow(Map<String, String> macros) throws PackException {
    return new Stage(Source.of("(default shadow shader)", TEXTURED), false, macros);
  }

  /** Draws the enchantment shimmer for a pack that says nothing about it. */
  static Stage defaultGlint(Map<String, String> macros) throws PackException {
    return new Stage(Source.of("(default shimmer shader)", TEXTURED), false, macros);
  }

  /** A pass of our own, written like a pack's shader so it runs the same way. */
  static Program internal(String name, String fragment) throws PackException {
    var stage = new Stage(Source.of(name, fragment), false, Map.of());
    return link(name, defaultVertex(Map.of(), false), stage, true, Rules.NONE, Formats.NONE);
  }

  /** Links a full-screen pass. */
  static Program link(
      String name, Stage vertex, Stage fragment, boolean toScreen, Rules rules, Formats formats)
      throws PackException {
    if (toScreen) fragment.targets = List.of(0);
    return link(
        name,
        vertex,
        fragment,
        List.copyOf(fragment.written().values()),
        null,
        rules,
        formats,
        null,
        null);
  }

  /**
   * Links both stages. What a pack forgot to declare is declared for it.
   *
   * @param attached the buffers of the render pass, which may be more than this program writes
   * @param between a geometry program, or null
   */
  static Program link(
      String name,
      Stage vertex,
      Stage fragment,
      List<Integer> attached,
      Geometry geometry,
      Rules rules,
      Formats formats,
      Geometry.Shade shade,
      Stage between)
      throws PackException {
    for (int tries = 0; ; tries++)
      try {
        return linked(name, vertex, fragment, attached, geometry, rules, formats, shade, between);
      } catch (Undeclared e) {
        if (!e.lend(rules) || tries == TRIES) throw e;
      }
  }

  /** Vertex data that depends on all corners of a face. */
  private static final Set<String> FACES = Set.of("mc_midTexCoord", "at_tangent");

  private static final Pattern SHINE =
      Pattern.compile("\\bmc_(hasGlint|sampleGlint)\\b");

  // The compiler stops after a few faults, so there may be more to declare after the first.
  private static final int TRIES = 8;

  /** A shader uses names it does not declare. */
  static final class Undeclared extends PackException {
    private static final Pattern NAME =
        Pattern.compile("'(\\w+)' : undeclared identifier");

    private final Stage stage;
    private final Set<String> names = new TreeSet<>();

    Undeclared(Stage stage, PackException fault, String message) {
      super(fault.getMessage());
      this.stage = stage;
      NAME.matcher(message).results().forEach(name -> names.add(name.group(1)));
    }

    /**
     * Declares them if they are uniforms, and takes out what uses the others if nothing calls it.
     * Another thread may have done so already. Returns whether another try makes sense.
     */
    boolean lend(Rules rules) {
      boolean further = false;
      for (var name : names) {
        var field = Uniforms.FIELDS.getOrDefault(name, rules.values().fields().get(name));
        // Those that say what is drawn are not among the others, because they change all the time.
        if (field == null && !Ids.SOURCES.containsKey(name)) {
          further |= stage.forget(name);
          continue;
        }
        stage.lend(name, field == null ? "int" : field.type());
        further = true;
      }
      return further;
    }
  }

  private static Program linked(
      String name,
      Stage vertex,
      Stage fragment,
      List<Integer> attached,
      Geometry geometry,
      Rules rules,
      Formats formats,
      Geometry.Shade shade,
      Stage between)
      throws PackException {
    boolean world = geometry != null;
    boolean mesh = between != null;
    var stages = mesh ? List.of(vertex, between, fragment) : List.of(vertex, fragment);
    // What the pixels get comes from the last program before them.
    var last = mesh ? between : vertex;
    var alpha = world ? rules.alpha(name, geometry.cutoff()) : Rules.Alpha.OFF;
    boolean shadow = Pack.drawsShadow(name);
    var samplers = new TreeMap<String, Integer>();
    for (var stage : stages)
      for (var sampler : stage.samplers) {
        var key = key(name, stage, sampler, geometry, rules, formats);
        if (key != null) samplers.put(key, 0);
      }
    // The game mixes the hurt flash in per vertex, so it travels to the pixels as a varying.
    boolean flash =
        world
            && geometry.overlay()
            && stages.stream()
                .filter(s -> s != vertex)
                .flatMap(s -> s.uniforms.stream())
                .anyMatch(u -> u.name().equals("entityColor"));
    boolean glint = world && !shadow && geometry.glint();
    boolean dissolve = world && geometry.dissolve();
    if (flash) samplers.put(OVERLAY, 0);
    if (glint) samplers.put(GLINT, 0);
    if (dissolve) samplers.put(DISSOLVE, 0);
    // The game says how large the atlas with the blocks is. Others are measured. Rain has none.
    String atlas = null;
    if (world
        && geometry.atlas()
        && !name.equals("gbuffers_weather")
        && stages.stream()
            .flatMap(s -> s.uniforms.stream())
            .anyMatch(u -> u.name().equals(ATLAS))) {
      boolean terrain = geometry.kind() == Geometry.Kind.TERRAIN;
      atlas = terrain ? "mp_atlasSize" : samplers.containsKey("tex") ? "tex" : "gtexture";
      if (!terrain) samplers.put(atlas, 0);
    }
    share(name, stages, samplers, geometry, rules, formats);
    var images = new TreeSet<Integer>();
    var fragmentImages =
        images(name, List.of(fragment), rules, formats, geometry, samplers, images);
    var vertexImages =
        images(name, stages.subList(0, stages.size() - 1), rules, formats, geometry, samplers, images);
    for (int slot : images)
      if (world && Store.color(slot) && attached.contains(slot - Store.COLORS)
          || shadow && Store.shadow(slot))
        throw new PackException(
            fragment.path + " writes an image that is also what it draws to, which is not"
                + " supported yet");
    int binding = 0;
    for (var entry : samplers.entrySet()) entry.setValue(binding++);

    // Outputs without a target stay as ordinary variables. Targets without an output keep what
    // they held.
    var targets = fragment.written();
    var fragmentHead = new StringBuilder();
    // Metal refuses a shader that writes less than its target holds. OpenGL leaves the rest open.
    var whole = new StringBuilder();
    fragment.outputs.forEach(
        (location, output) -> {
          var given = COMPONENTS.matcher(output.type());
          if (targets.containsKey(location)) {
            var link = "layout(location=" + attached.indexOf(targets.get(location)) + ") out ";
            var stored = letter(name, targets.get(location), formats) + "vec4";
            if (output.type().equals(stored) || !given.matches()) fragmentHead.append(link);
            else {
              int count = given.group(2) == null ? 1 : given.group(2).charAt(0) - '0';
              fragmentHead.append(link + stored + " mp_whole" + location + ";\n");
              whole.append("mp_whole" + location + " = " + stored + "(" + output.name())
                  .append(count == 4 ? ");\n" : ", 0".repeat(3 - count) + ", 1);\n");
            }
          }
          fragmentHead.append(output.declaration()).append(";\n");
        });

    var vertexHead = new StringBuilder();
    var before = new StringBuilder();
    var fitted = new StringBuilder();
    // For a mesh shader: what it hands on, and how one corner of that is filled.
    var sent = new StringBuilder();
    var keep = new StringBuilder();
    var produced = new HashMap<String, Stage.Variable>();
    for (var out : last.varyings) produced.put(out.name(), out);
    int location = 0;
    for (var in : fragment.varyings) {
      var flat = in.type().matches("u?int|[iu]vec\\d") || in.qualifiers().contains("flat");
      var link =
          "layout(location=" + location + ") " + (flat ? "flat " : in.qualifiers() + " ");
      fragmentHead.append(link).append("in ").append(in.declaration()).append(";\n");
      var made = produced.remove(in.name());
      boolean same = made == null || made.declaration().equals(in.declaration());
      if (mesh) {
        sent.append(link).append("out " + in.type() + " mp_out_" + in.name() + "[]" + in.array() + ";\n");
        sent.append((same ? in : made).declaration()).append(";\n");
        if (made == null) keep.append(zero(in));
        keep.append("mp_out_" + in.name() + "[mp_new] = ")
            .append(same ? in.name() : fit(last, made, in)).append(";\n");
        location += in.slots();
        continue;
      }
      if (made == null) before.append(zero(in));
      vertexHead.append(link).append("out ")
          .append(same ? in.declaration() : in.type() + " mp_fit_" + in.name()).append(";\n");
      if (!same) {
        // Drivers let the stages disagree about how many numbers travel.
        vertexHead.append(made.declaration()).append(";\n");
        fitted.append("mp_fit_" + in.name() + " = " + fit(vertex, made, in) + ";\n");
      }
      location += in.slots();
    }
    if (flash) {
      var link = "layout(location=" + location++ + ") flat ";
      fragmentHead.append(link).append("in vec4 entityColor;\n");
      if (mesh) {
        sent.append(link).append("out vec4 mp_out_flash[];\n");
        keep.append("mp_out_flash[mp_new] = mp_flash;\n");
        vertexHead.append("vec4 mp_flash;\n");
      } else vertexHead.append(link).append("out vec4 mp_flash;\n");
      vertexHead.append(sampler(samplers, OVERLAY, "mp_over"));
      before.append("mp_flash = texelFetch(mp_over, mp_in_UV1, 0);\n")
          .append("mp_flash.a = 1.0 - mp_flash.a;\n");
    }
    if (glint) {
      var link = "layout(location=" + location++ + ") ";
      fragmentHead.append(link).append("in vec2 mp_shineAt;\n")
          .append(sampler(samplers, GLINT, "mp_shine"));
      vertexHead.append(link).append("out vec2 mp_shineAt;\n");
      before.append("mp_shineAt = (mp_textureMatrix * vec4(")
          .append(geometry.flags().contains("GLINT_SPECIAL") ? "mp_in_UV3" : "mp_in_UV0")
          .append(", 0.0, 1.0)).xy;\n");
    }
    // Some packs add the shine by themselves.
    boolean shines = world && SHINE.matcher(fragment.body).find();
    if (shines)
      fragmentHead.append(
          """
          bool mc_hasGlint() { return %s; }
          vec3 mc_sampleGlint() { return %s; }
          """
              .formatted(
                  glint, glint ? "mp_glint * texture(mp_shine, mp_shineAt).rgb" : "vec3(0.0)"));
    if (dissolve) {
      var link = "layout(location=" + location++ + ") ";
      fragmentHead.append(link).append("in vec3 mp_burn;\n")
          .append(sampler(samplers, DISSOLVE, "mp_mask"));
      if (mesh) {
        // The corners it makes most likely follow the ones it gets.
        sent.append(link).append("out vec3 mp_out_burn[];\n");
        keep.append("mp_out_burn[mp_new] = mp_burns[mp_thread + mp_count % 3];\n");
        vertexHead.append("vec3 mp_burn;\nshared vec3 mp_burns[mp_CORNERS];\n");
      } else vertexHead.append(link).append("out vec3 mp_burn;\n");
    }
    // The ids too, and they never change within a triangle.
    var tagged = new StringBuilder();
    for (var uniform : world ? fragment.uniforms : List.<Stage.Variable>of()) {
      var part = Geometry.TAGGED.get(uniform.name());
      if (part == null) continue;
      var link = "layout(location=" + location++ + ") flat ";
      fragmentHead.append(link).append("in int " + uniform.name() + ";\n");
      if (mesh) {
        sent.append(link).append("out int mp_out_" + uniform.name() + "[];\n");
        keep.append("mp_out_" + uniform.name() + "[mp_new] = mp_tag." + part + ";\n");
        continue;
      }
      vertexHead.append(link).append("out int mp_out_" + uniform.name() + ";\n");
      tagged.append("mp_out_" + uniform.name() + " = mp_tag." + part + ";\n");
    }
    if (location > 31) throw new PackException(fragment.path + " reads too many varyings");
    produced.values()
        .forEach(v -> (mesh ? sent : vertexHead).append(v.declaration()).append(";\n"));

    var ignored = new TreeSet<String>();
    // What is left out has all its corners in one place, outside the picture.
    if (world && geometry.listed() && !mesh)
      before.append("if (!mp_find()) { gl_Position = vec4(2.0, 2.0, 2.0, 1.0); return; }\n");
    if (world) before.append("mp_load();\n").append(tagged);
    var ids = new TreeSet<String>();
    for (var stage : stages)
      for (var uniform : stage.uniforms)
        if (Ids.SOURCES.containsKey(uniform.name())) ids.add(uniform.name());
    if (world)
      for (var tag : Geometry.TAGGED.entrySet())
        if (stages.stream()
            .filter(s -> s != fragment)
            .flatMap(s -> s.uniforms.stream())
            .anyMatch(u -> u.name().equals(tag.getKey())))
          before.append(tag.getKey() + " = mp_tag." + tag.getValue() + ";\n");
    // Alpha only says how far the dissolving is.
    if (dissolve) before.append("mp_burn = vec3(mp_in_UV0, mp_Color.a);\nmp_Color.a = 1.0;\n");
    for (var v : vertex.attributes) {
      vertexHead.append(v.declaration()).append(";\n");
      before.append(v.name() + " = " + attribute(vertex, v, world ? geometry : null) + ";\n");
      if (Geometry.UNKNOWN.contains(v.name())) ignored.add(v.name());
      if (Ids.SOURCES.containsKey(v.name())) ids.add(v.name());
    }
    // Moving blocks come without a normal. Only the whole face tells where it looks.
    boolean asked =
        world && geometry.kind() == Geometry.Kind.BLOCK
            || vertex.attributes.stream().anyMatch(v -> FACES.contains(v.name()));
    var vertexCode =
        head(
                stages.subList(0, stages.size() - 1),
                name, samplers, ignored, geometry, alpha, flash, atlas, rules, formats)
            + (mesh ? Mesh.start(between, location) : "")
            + (world && geometry.listed() ? "" : mesh ? Mesh.asked(NUMBERS) : NUMBERS)
            + (world ? geometry.load(shade, name, asked, mesh) : VERTEX)
            + vertexImages
            + (world && !mesh && geometry.shimmers() ? "invariant gl_Position;\n" : "")
            + vertexHead;
    ByteBuffer corners;
    if (mesh) {
      if (dissolve) before.append("mp_burns[mp_thread] = mp_burn;\n");
      corners =
          compile(
              vertex,
              between,
              vertexCode + Mesh.join(vertex, between, before, sent, keep, geometry.listed()));
    } else
      corners =
          compile(
              vertex,
              null,
              vertexCode
                  + vertex.others
                  + "#line 1\n"
                  + vertex.body
                  + "\n#line 1000001\nvoid main() {\n" + before + "mp_main();\n" + vertex.parts
                  + fitted
                  + (world && !shadow && geometry.shimmers() ? SAME_PLACE : "")
                  + (world && !shadow ? WORLD_DEPTH : DEPTH)
                  + "}\n");
    var first = fragment.outputs.get(0);
    var after = new StringBuilder();
    // Old OpenGL drops see-through pixels after the shader, going by its first output. Shaders that
    // name their own outputs see to it themselves. Some let water be fully clear and draw it later.
    if (first != null && first.name().equals("mp_FragData0") && alpha.discards(first.name()) != null)
      after.append("if (" + alpha.discards(first.name()) + ") discard;\n");
    if (dissolve)
      after.append("if (mp_burn.z < texture(mp_mask, mp_burn.xy).a) discard;\n");
    if (glint && !shines)
      targets.forEach(
          (at, buffer) -> {
            if (buffer != 0) return;
            var color = fragment.outputs.get(at);
            if (!color.type().matches("vec[34]")) return;
            after.append("vec3 mp_shines = mp_glint * texture(mp_shine, mp_shineAt).rgb;\n")
                .append(color.name() + ".rgb += mp_shines * mp_shines;\n");
            if (color.type().equals("vec4"))
              after.append(color.name() + ".a = max(" + color.name() + ".a, mp_glint);\n");
          });
    after.append(whole);
    if (world && fragment.writesDepth)
      after.append("gl_FragDepth = " + (shadow ? "" : "1.0 - ") + "mp_FragDepth;\n");
    var fragmentText =
        head(List.of(fragment), name, samplers, ignored, geometry, alpha, flash, atlas, rules, formats)
            // Minecraft's depth is 1 at the camera, OpenGL's is 0. The shadow map is ours, so it
            // follows OpenGL.
            + "vec4 mp_FragCoord = vec4(gl_FragCoord.xy, "
            + (world && !shadow ? "1.0 - gl_FragCoord.z" : "gl_FragCoord.z")
            + ", gl_FragCoord.w);\nfloat mp_FragDepth = mp_FragCoord.z;\n"
            + fragmentImages
            + fragmentHead
            + fragment.others
            + "#line 1\n"
            + fragment.body
            + "\n#line 1000001\nvoid main() {\n" + fragment.parts + "mp_main();\n" + after + "}\n";
    return new Program(
        name,
        geometry,
        corners,
        compile(fragment, null, fragmentText),
        samplers,
        List.copyOf(targets.values()),
        ignored,
        ids,
        world ? Set.of() : mipmaps(fragment),
        images,
        buffers(stages.toArray(Stage[]::new)),
        null,
        !world && covers(vertex.body, fragment.body));
  }

  private static final Pattern PLACE = Pattern.compile("\\bgl_Position\\b(\\s*=([^;]+);)?");

  /** The usual ways to put the unit square over the whole picture, without spaces. */
  private static final Pattern EVERYWHERE =
      Pattern.compile(
          "mp_ftransform\\(\\)|mp_ModelViewProjectionMatrix\\*mp_Vertex"
              + "|mp_ProjectionMatrix\\*\\(?mp_ModelViewMatrix\\*mp_Vertex\\)?"
              + "|mp_Vertex\\*2\\.?0*-1\\.?0*"
              + "|vec4\\(\\(?mp_Vertex\\.xy\\*2\\.?0*\\)?-1\\.?0*,[01]\\.?0*,1\\.?0*\\)");

  private static boolean covers(String vertex, String fragment) {
    var places = PLACE.matcher(vertex).results().toList();
    return places.size() == 1
        && places.getFirst().group(2) != null
        && EVERYWHERE.matcher(places.getFirst().group(2).replaceAll("\\s+", "")).matches()
        && !DISCARD.matcher(fragment).find();
  }

  private static final Pattern DISCARD = Pattern.compile("\\bdiscard\\b");

  private static Set<Integer> buffers(Stage... stages) {
    var out = new TreeSet<Integer>();
    for (var stage : stages) out.addAll(stage.buffers);
    return out;
  }

  /**
   * Leaves room for all samplers, those in the shader code included. If there is none, color and
   * depth buffers are read with those, which are just like their own.
   *
   * @param samplers loses these buffers
   */
  private static void share(
      String name,
      List<Stage> stages,
      Map<String, Integer> samplers,
      Geometry geometry,
      Rules rules,
      Formats formats)
      throws PackException {
    boolean smooth = false;
    boolean sharp = false;
    for (var stage : stages)
      for (var sampler : stage.samplers) {
        if (key(name, stage, sampler, geometry, rules, formats) != null) continue;
        int slot = Store.read(sampler, rules.stores());
        if (slot < dev.pearl.Compute.SHARP) smooth = true;
        else sharp = true;
      }
    var shared = new HashSet<Integer>();
    for (var sampler : List.copyOf(samplers.keySet())) {
      if (samplers.size() + (smooth ? 1 : 0) + (sharp ? 1 : 0) <= BLOCK) return;
      int slot = Store.read(sampler, formats);
      if (slot < 0
          || rules.textures().find(Textures.stage(name), sampler) != null
          || !shared.add(slot)) continue;
      samplers.remove(sampler);
      if (slot < dev.pearl.Compute.SHARP) smooth = true;
      else sharp = true;
    }
    if (samplers.size() + (smooth ? 1 : 0) + (sharp ? 1 : 0) > BLOCK)
      throw new PackException(
          stages.getLast().path + " reads more than 16 textures: "
              + String.join(", ", samplers.keySet()));
  }

  /**
   * Declares what a stage writes besides its outputs, and what it reads without a sampler.
   *
   * @param samplers what is bound with a sampler instead
   * @param slots takes up where the images have to be bound
   */
  private static String images(
      String name,
      List<Stage> stages,
      Rules rules,
      Formats formats,
      Geometry geometry,
      Map<String, Integer> samplers,
      Set<Integer> slots)
      throws PackException {
    var out = new StringBuilder();
    var done = new HashSet<String>();
    for (var stage : stages) images(name, stage, rules, formats, geometry, samplers, slots, done, out);
    return out.toString();
  }

  private static void images(
      String name,
      Stage stage,
      Rules rules,
      Formats formats,
      Geometry geometry,
      Map<String, Integer> samplers,
      Set<Integer> slots,
      Set<String> done,
      StringBuilder out)
      throws PackException {
    for (var sampler : stage.samplers) {
      var key = key(name, stage, sampler, geometry, rules, formats);
      if (key != null && samplers.containsKey(key) || !done.add(sampler.name())) continue;
      int slot = Store.read(sampler, rules.stores());
      // Some buffers go by more than one name.
      if (slot < 0) slot = Store.read(key, formats);
      slots.add(slot);
      out.append("layout(binding=" + slot + ") uniform " + sampler.declaration() + ";\n");
    }
    for (var image : stage.images) {
      if (!done.add(image.name())) continue;
      int slot = Store.slot(image, rules.stores(), formats);
      if (slot < 0)
        throw new PackException(
            stage.path + " writes " + image.declaration() + ", which is not supported yet");
      slots.add(slot);
      out.append("layout(binding=" + slot)
          .append(image.value().isBlank() ? "" : ", " + image.value())
          .append(") " + image.qualifiers() + " uniform " + image.declaration() + ";\n");
    }
  }

  /** Prepares a program that writes buffers wherever it likes. */
  static Program compute(String name, Stage stage, Rules rules, Formats formats)
      throws PackException {
    for (int tries = 0; ; tries++)
      try {
        return computed(name, stage, rules, formats);
      } catch (Undeclared e) {
        if (!e.lend(rules) || tries == TRIES) throw e;
      }
  }

  private static Program computed(String name, Stage stage, Rules rules, Formats formats)
      throws PackException {
    var samplers = new TreeMap<String, Integer>();
    for (var sampler : stage.samplers) {
      var key = key(name, stage, sampler, null, rules, formats);
      if (key != null) samplers.put(key, 0);
    }
    share(name, List.of(stage), samplers, null, rules, formats);
    int binding = 0;
    for (var entry : samplers.entrySet()) entry.setValue(binding++);
    var ignored = new TreeSet<String>();
    var text =
        new StringBuilder(
            head(List.of(stage), name, samplers, ignored, null, Rules.Alpha.OFF, false, null, rules, formats));
    var images = new TreeSet<Integer>();
    text.append(images(name, List.of(stage), rules, formats, null, samplers, images));
    boolean fixed = stage.settings.containsKey("workGroups");
    var groups =
        fixed
            ? groups(stage, "workGroups", "ivec3", 3)
            : stage.settings.containsKey("workGroupsRender")
                ? new ArrayList<>(groups(stage, "workGroupsRender", "vec2", 2))
                : new ArrayList<>(List.of(1.0, 1.0));
    if (!fixed) groups.add(1.0);
    text.append(stage.others);
    var main = "\n#line 1000001\nvoid main() { mp_main(); }\n";
    var code = compile(stage, null, text + "#line 1\n" + stage.body + main);
    long shared = Shared.bytes(code);
    if (shared <= Shared.MOST) shared = 0;
    else if (fixed && groups.stream().allMatch(n -> n == 1) && shared <= Integer.MAX_VALUE)
      code = compile(stage, null, text + Shared.buffered(stage.body) + main);
    else
      throw new PackException(
          stage.path + " shares " + shared + " bytes in each group, and this GPU has "
              + Shared.MOST);
    var ids = new TreeSet<String>();
    for (var uniform : stage.uniforms)
      if (Ids.SOURCES.containsKey(uniform.name())) ids.add(uniform.name());
    return new Program(
        name, null, null, code, samplers, List.of(), ignored, ids, mipmaps(stage), images,
        buffers(stage), new Compute(size(stage, code), groups, !fixed, (int) shared), false);
  }

  private static final int LARGEST = 65535;

  private static List<Double> groups(Stage stage, String setting, String type, int count)
      throws PackException {
    var value = stage.settings.get(setting);
    var out = numbers(value, type, count);
    if (out != null && out.stream().allMatch(n -> n >= 0 && n <= LARGEST)) return out;
    throw new PackException(stage.path + " says " + setting + " = " + value + ", which is not " + type);
  }

  /** Reads a setting such as ivec3(8, 8, 1). Returns null if it is something else. */
  static List<Double> numbers(String value, String type, int count) {
    value = value.replaceAll("\\s", "");
    if (!value.startsWith(type + "(") || !value.endsWith(")")) return null;
    var words = value.substring(type.length() + 1, value.length() - 1).split(",");
    try {
      var out = Arrays.stream(words).map(Double::valueOf).toList();
      if (out.size() == 1) out = Collections.nCopies(count, out.getFirst());
      return out.size() == count ? out : null;
    } catch (NumberFormatException e) {
      return null;
    }
  }

  private static final int EXECUTION_MODE = 16, LOCAL_SIZE = 17;

  /** The group size, which the compiler worked out. */
  private static List<Integer> size(Stage stage, ByteBuffer code) throws PackException {
    var words = code.duplicate().order(java.nio.ByteOrder.nativeOrder()).asIntBuffer();
    for (int at = 5; at < words.limit() && words.get(at) >>> 16 > 0; at += words.get(at) >>> 16)
      if ((words.get(at) & 0xffff) == EXECUTION_MODE && words.get(at + 2) == LOCAL_SIZE)
        return List.of(words.get(at + 3), words.get(at + 4), words.get(at + 5));
    throw new PackException(stage.path + " does not say how large its groups are");
  }

  private static Set<Integer> mipmaps(Stage fragment) {
    var out = new TreeSet<Integer>();
    fragment.settings.forEach(
        (name, value) -> {
          if (!name.endsWith(MIPMAPS) || !value.equals("true")) return;
          int buffer = Pack.buffer(name.substring(0, name.length() - MIPMAPS.length()));
          if (buffer >= 0) out.add(buffer);
        });
    return out;
  }

  private static final Pattern COMPONENTS =
      Pattern.compile("(float|u?int|[iu]?vec([234]))");

  /** What the numbers a program draws to a buffer are, see {@link Formats#letter}. */
  private static String letter(String program, int target, Formats formats) {
    if (program.equals("final")) return "";
    return formats.letter((Pack.colorsShadow(program) ? "shadowcolor" : "colortex") + target);
  }

  // Packs write OpenGL depth from -1 to 1. Metal clips below 0.
  private static final String DEPTH = "gl_Position.z = (gl_Position.z + gl_Position.w) * 0.5;\n";

  // Two programs of a pack may take different ways to the same place and round differently.
  private static final String SAME_PLACE =
      """
      vec4 mp_own = mp_ftransform();
      gl_Position = mix(gl_Position, mp_own,
          lessThan(abs(gl_Position - mp_own), vec4(1e-5 * abs(mp_own.w))));
      """;

  // Turning OpenGL depth around loses most of its digits far away. Ordinary geometry has a depth
  // that follows from w, so it gets the game's exact value and still fits what the game draws.
  private static final String WORLD_DEPTH =
      """
      float mp_z = (gl_Position.w - gl_Position.z) * 0.5;
      float mp_exact = mp_depth.x * gl_Position.w + mp_depth.y;
      gl_Position.z = abs(mp_z - mp_exact) < 1e-6 * abs(gl_Position.w) ? mp_exact : mp_z;
      """;

  private static ByteBuffer compile(Stage first, Stage between, String text) throws PackException {
    var stage = first;
    var role = between == null ? stage.role : between.role;
    try {
      return Glsl.compile("pack", text, role);
    } catch (Glsl.Failure e) {
      // Drivers let an offset change, and GLSL does not. The second try goes without offsets.
      if (e.getMessage().contains("'texel offset'"))
        try {
          return Glsl.compile("pack", text.replace(FUNCTIONS, FUNCTIONS + OFFSETS), role);
        } catch (Glsl.Failure other) {
          // The first message says more about the pack.
        }
      var message = e.getMessage();
      if (between != null && Mesh.late(message)) {
        stage = between;
        message = Mesh.early(message);
      }
      var fault = stage.located(message);
      if (e.getMessage().contains("undeclared identifier"))
        throw new Undeclared(stage, fault, e.getMessage());
      throw fault;
    }
  }

  private static final String OFFSETS =
      """
      #define mp_moved(map, at, lod, by) ((at) + vec2(by) / vec2(textureSize(map, int(lod))))
      #define textureLodOffset(map, at, lod, by) textureLod(map, mp_moved(map, at, lod, by), lod)
      #define textureOffset(map, at, by) texture(map, mp_moved(map, at, 0, by))
      #define texelFetchOffset(map, at, lod, by) texelFetch(map, (at) + (by), lod)
      """;

  /**
   * What a texture is bound as. One pack may read a shadow map both plainly and compared, which
   * takes two samplers. Returns null for the pack's own images, which are bound another way.
   *
   * @throws PackException for a kind of texture that nothing can stand in for
   */
  private static String key(
      String program,
      Stage stage,
      Stage.Variable sampler,
      Geometry geometry,
      Rules rules,
      Formats formats)
      throws PackException {
    var name = sampler.name();
    var type = sampler.type();
    boolean world = geometry != null;
    // Only passes over the whole screen get the first four color buffers. In the world a pack
    // that asks for them always found the block's texture there: it is in the first place, and
    // that is where OpenGL looks when nobody says where.
    if (world
        && type.equals("sampler2D")
        && Pack.buffer(name) >= 0
        && Pack.buffer(name) < 4
        && rules.textures().find(Textures.stage(program), name) == null) name = "gtexture";
    // The other way round, there is no block in a pass over the screen, and the first place holds the
    // first color buffer.
    if (!world
        && type.equals("sampler2D")
        && name.matches("gtexture|tex")
        && rules.textures().find(Textures.stage(program), name) == null) name = "colortex0";
    if (sampler.array().isEmpty()) {
      var key =
          switch (type) {
            case "sampler2D" ->
                world && geometry.plain() && name.matches("gtexture|tex") ? WHITE + name : name;
            case "sampler3D" -> VOLUME + name;
            // Some have a name of their own for the map as it is compared.
            case "sampler2DShadow" -> COMPARED + name.replaceFirst("^(shadowtex[01])HW$", "$1");
            default -> type + " " + name;
          };
      if (rules.textures().find(Textures.stage(program), key) != null) return key;
      boolean known =
          switch (type) {
            case "sampler2D" -> Pack.readable(name, world) && formats.letter(name).isEmpty();
            case "usampler2D", "isampler2D" ->
                (Pack.buffer(name) >= 0 || Pack.shadowColor(name) >= 0)
                    && type.startsWith(formats.letter(name) + "s");
            case "sampler2DShadow" -> Pack.shadowDepth(key);
            default -> false;
          };
      if (known) return key;
      if (Store.read(sampler, rules.stores()) >= 0) return null;
      if (type.matches("[iu]?sampler[23]D|sampler2DShadow")) return MISSING + type + " " + name;
    }
    throw new PackException(
        stage.path + " reads " + sampler.type() + " " + name + sampler.array()
            + ", which is not provided yet");
  }

  private static String sampler(Map<String, Integer> samplers, String name, String as) {
    return "layout(binding=" + samplers.get(name) + ") uniform sampler2D " + as + ";\n";
  }

  /** A varying as the type the next stage reads. What is missing is zero. */
  static String fit(Stage stage, Stage.Variable from, Stage.Variable to)
      throws PackException {
    if (from.type().startsWith("mat") && to.type().startsWith("mat") && to.array().isEmpty())
      return to.type() + "(" + from.name() + ")";
    int has = parts(from);
    int wants = parts(to);
    if (has == 0 || wants == 0)
      throw new PackException(
          stage.path + " writes " + from.declaration() + ", but it is read as " + to.declaration());
    return has == 1 || has >= wants
        ? to.type() + "(" + from.name() + ")"
        : to.type() + "(" + from.name() + ", 0".repeat(wants - has) + ")";
  }

  /** The size of a vector, or 0 for everything else. */
  private static int parts(Stage.Variable v) {
    if (!v.array().isEmpty()) return 0;
    return v.type().matches("float|u?int") ? 1
        : v.type().matches("[iu]?vec[234]") ? v.type().charAt(v.type().length() - 1) - '0' : 0;
  }

  static String zero(Stage.Variable v) {
    if (v.array().isEmpty()) return v.name() + " = " + v.type() + "(0);\n";
    return "for (int i = 0; i < " + v.name() + ".length(); i++) "
        + v.name() + "[i] = " + v.type() + "(0);\n";
  }

  private static String attribute(Stage stage, Stage.Variable v, Geometry geometry)
      throws PackException {
    boolean world = geometry != null;
    var tagged = Geometry.TAGGED.get(v.name());
    var value =
        world
            ? tagged == null ? geometry.attribute(v.name()) : "ivec4(mp_tag." + tagged + ")"
            : switch (v.name()) {
              case "vaPosition", "vaUV0" -> "mp_Vertex";
              case "vaColor" -> "mp_Color";
              default -> null;
            };
    if (value == null || !v.array().isEmpty())
      throw new PackException(
          stage.path + " reads vertex attribute " + v.name() + ", which is not provided"
              + (world ? " yet" : " in full-screen passes"));
    var part =
        switch (v.type()) {
          case "float", "int" -> ".x";
          case "vec2", "ivec2" -> ".xy";
          case "vec3", "ivec3" -> ".xyz";
          case "vec4", "ivec4" -> "";
          default ->
              throw new PackException(
                  stage.path + " declares " + v.declaration() + ", which is not a vector");
        };
    return v.type() + "((" + value + ")" + part + ")";
  }

  private static String head(
      List<Stage> stages,
      String program,
      Map<String, Integer> samplers,
      Set<String> ignored,
      Geometry geometry,
      Rules.Alpha alpha,
      boolean flash,
      String atlas,
      Rules rules,
      Formats formats)
      throws PackException {
    for (var stage : stages) stage.idle.forEach(function -> ignored.add(function + "()"));
    boolean pixels = stages.getLast().role == Stage.Role.FRAGMENT;
    var done = new HashSet<String>();
    boolean world = geometry != null;
    var own = rules.values();
    var block = new StringBuilder();
    var values = new StringBuilder();
    Uniforms.FIELDS.forEach(
        (name, field) -> {
          if (name.startsWith("mp_"))
            block
                .append("layout(offset=" + field.offset() + ") ")
                .append(field.type() + " " + name + ";\n");
        });
    for (var stage : stages)
    for (var uniform : stage.uniforms) {
      var name = uniform.name();
      if (!done.add(name)) continue;
      var known = Uniforms.FIELDS.getOrDefault(name, own.fields().get(name));
      if (known != null) {
        // Yes and no are stored as whole numbers.
        if (!known.type().equals(uniform.type())
                && !(known.type() + " " + uniform.type()).matches("bool int|int bool")
            || !uniform.array().isEmpty())
          throw new PackException(
              stage.path + " declares " + uniform.declaration() + ", but it is a " + known.type());
        block.append("layout(offset=" + known.offset() + ") " + uniform.declaration() + ";\n");
        continue;
      }
      if (name.equals(ATLAS)) {
        if (!uniform.declaration().equals("ivec2 " + ATLAS))
          throw new PackException(
              stage.path + " declares " + uniform.declaration() + ", but it is an ivec2");
        continue;
      }
      // Already a varying.
      if (name.equals("entityColor") && flash && pixels) continue;
      // A geometry program sees what the first corner has.
      if (name.equals("entityColor") && flash && stages.size() > 1) {
        values.append("#define entityColor mp_flash\n");
        continue;
      }
      if (Geometry.TAGGED.containsKey(name)) {
        if (!uniform.type().equals("int") || !uniform.array().isEmpty())
          throw new PackException(
              stage.path + " declares " + uniform.declaration() + ", but it is an int");
        // A varying in fragment shaders. Vertex shaders get theirs once the vertex is loaded.
        if (!world) values.append("const int " + name + " = " + Ids.UNKNOWN + ";\n");
        else if (!pixels) values.append("int " + name + ";\n");
        continue;
      }
      var value =
          switch (name) {
            case "modelViewMatrix" -> "mp_ModelViewMatrix";
            case "modelViewMatrixInverse" -> "mp_ModelViewMatrixInverse";
            case "projectionMatrix" -> "mp_ProjectionMatrix";
            case "projectionMatrixInverse" -> "mp_ProjectionMatrixInverse";
            case "normalMatrix" -> "mp_NormalMatrix";
            case "textureMatrix" -> world ? "mp_texture" : "mat4(1.0)";
            case "chunkOffset" -> "vec3(0.0)";
            case "colorModulator" -> "vec4(1.0)";
            case "alphaTestRef" -> alpha.reference();
            case "renderStage" -> world ? "" + geometry.stage(program) : "0";
            case "entityColor" -> "vec4(0.0)";
            default -> null;
          };
      if (value == null) {
        if (!uniform.array().isEmpty())
          throw new PackException(stage.path + " needs unsupported uniform " + uniform.declaration());
        // OpenGL reads what the shader says itself from a uniform nobody sets, or else zero. The
        // loader reports these by name.
        value = uniform.value().isEmpty() ? uniform.type() + "(0)" : uniform.value();
        ignored.add(uniform.value().isEmpty() ? name : name + "=" + value);
      }
      values.append((world ? "" : "const ") + uniform.declaration() + " = " + value + ";\n");
    }
    // Lines the pack does not have, so nobody looks for a mistake of ours in its files.
    var out = new StringBuilder("#version 450\n");
    if (stages.size() > 1) out.append("#extension GL_EXT_mesh_shader : require\n");
    else if (world) out.append("#extension GL_ARB_shader_draw_parameters : enable\n");
    out.append("#line 1000001\n").append(FUNCTIONS);
    out.append("layout(std140, binding=" + BLOCK + ") uniform mp_Uniforms {\n")
        .append(block)
        .append("};\n")
        .append(FOG)
        .append(world ? geometry.head() : MATRICES)
        .append(values);
    var declared = new HashMap<String, String>();
    for (var stage : stages)
    for (var sampler : stage.samplers) {
      if (!done.add(sampler.name())) continue;
      var key = key(program, stage, sampler, geometry, rules, formats);
      var binding = key == null ? null : samplers.get(key);
      if (binding == null) continue;
      var other = declared.putIfAbsent(key, sampler.name());
      if (other == null)
        out.append("layout(binding=" + binding + ") uniform " + sampler.declaration() + ";\n");
      else if (!other.equals(sampler.name()))
        out.append("#define " + sampler.name() + " " + other + "\n");
    }
    if (stages.stream().flatMap(s -> s.uniforms.stream()).anyMatch(u -> u.name().equals(ATLAS))) {
      var size = atlas == null ? "ivec2(0)" : atlas;
      if (samplers.containsKey(size)) {
        if (!declared.containsKey(atlas)) out.append(sampler(samplers, atlas, "mp_sheet"));
        size = "textureSize(" + declared.getOrDefault(atlas, "mp_sheet") + ", 0)";
      }
      out.append("ivec2 " + ATLAS + " = " + size + ";\n");
    }
    return out.toString();
  }
}
