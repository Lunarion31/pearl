package dev.pearl.pack;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.*;
import java.util.*;
import java.util.stream.*;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.client.renderer.pipeline.variant.*;

/**
 * How the game feeds one kind of world geometry to a shader. The GLSL here reads the game's own
 * vertex data and fills the inputs packs know, such as gl_Vertex and at_tangent.
 *
 * @param cutoff the alpha below which pixels vanish, or empty
 * @param flags the game's shader defines that change what a pack sees
 * @param sizes where terrain faces lie in their buffer, or how the corners of others do
 * @param listed one call draws many sections, which come from the table of {@link ShadowTerrain}
 * @param sodium the terrain is {@link Sodium}'s
 * @param fetch how a mesh shader reads the vertex inputs by itself, or null if it cannot
 */
record Geometry(
    Kind kind,
    String cutoff,
    Set<String> flags,
    String sizes,
    boolean listed,
    boolean sodium,
    String fetch) {
  /** Terrain that shows what is behind it. */
  private static final String BLENDED = "mp_BLENDED";

  private static final Set<String> FLAGS =
      Set.of(
          "NO_OVERLAY",
          "EMISSIVE",
          "APPLY_TEXTURE_MATRIX",
          "GLINT",
          "GLINT_SPECIAL",
          "DISSOLVE",
          BlockEntities.FLAG,
          FabricFaces.COLORS);

  enum Kind {
    TERRAIN,
    BLOCK("vec3 Position", "vec4 Color", "vec2 UV0", "ivec2 UV2"),
    ENTITY("vec3 Position", "vec4 Color", "vec2 UV0", "ivec2 UV1", "ivec2 UV2", "vec3 Normal"),
    ITEM("vec3 Position", "vec4 Color", "vec2 UV0", "ivec2 UV1", "ivec2 UV2", "vec3 Normal"),
    PARTICLE("vec3 Position", "vec2 UV0", "vec4 Color", "ivec2 UV2"),
    /** The beam over a beacon, which shines by itself. */
    BEAM("vec3 Position", "vec4 Color", "vec2 UV0"),
    /** What a block looks like while someone breaks it, drawn over the block. */
    CRACKS("vec3 Position", "vec4 Color", "vec2 UV0", "ivec2 UV2"),
    /** Signs, name tags and maps. */
    TEXT("vec3 Position", "vec4 Color", "vec2 UV0", "ivec2 UV2"),
    /** Block outlines and other lines. The normal is the way the line goes. */
    LINE("vec3 Position", "vec4 Color", "vec3 Normal", "float LineWidth"),
    LEASH("vec3 Position", "vec4 Color", "ivec2 UV2"),
    /** Lightning and the light out of a dying dragon. */
    LIGHTNING("vec3 Position", "vec4 Color"),
    /** The sky itself, all around. The game only draws what is above. */
    SKY("vec3 Position"),
    /** The glow around a low sun. */
    GLOW("vec3 Position", "vec4 Color"),
    STARS("vec3 Position"),
    /** The sun, the moon and the flash in the End. */
    SUN("vec3 Position", "vec2 UV0"),
    MOON("vec3 Position", "vec2 UV0"),
    END_SKY("vec3 Position", "vec2 UV0", "vec4 Color"),
    CLOUDS;

    final List<String> inputs;

    Kind(String... inputs) {
      this.inputs = List.of(inputs);
    }

    boolean has(String input) {
      return inputs.stream().anyMatch(i -> i.endsWith(" " + input));
    }

    /** Whether it belongs to the sky, which has no light, no ids and nothing behind it. */
    boolean above() {
      return ordinal() >= SKY.ordinal();
    }

    /** Whether it is never held and casts no shadow, although it is part of the world. */
    boolean onlySeen() {
      return ordinal() >= BEAM.ordinal() && !above();
    }

    /** Whether its vertices carry a number from {@link Tags}. */
    boolean tagged() {
      return this == BLOCK || this == ENTITY || this == ITEM;
    }
  }

  /**
   * How much of the game's own shading terrain colors carry.
   *
   * @param sides faces are darker or brighter by their direction
   * @param separate corners darken alpha instead of the color
   * @param corners how strongly corners darken, from 0 to 1
   */
  record Shade(boolean sides, boolean separate, float corners) {}

  /** Every pipeline the pack may take over, so all of them compile before the pack is used. */
  static List<RenderPipeline> pipelines() {
    var out = new ArrayList<RenderPipeline>();
    for (var v : TerrainRenderPipelineVariant.values())
      for (boolean mask : new boolean[] {false, true})
        out.add(
            RenderPipelines.terrain(
                new RenderPipelines.TerrainParameters(v, false, false, false, false, null, mask)));
    for (var v : BlockRenderPipelineVariant.values())
      out.add(RenderPipelines.block(new RenderPipelines.BlockParameters(v, null)));
    for (var v : EntityRenderPipelineVariant.values())
      out.add(RenderPipelines.entity(new RenderPipelines.EntityParameters(v, null)));
    out.addAll(BlockEntities.pipelines());
    for (var v : ItemRenderPipelineVariant.values())
      out.add(RenderPipelines.item(new RenderPipelines.ItemParameters(v, null)));
    for (var v : ParticleRenderPipelineVariant.values())
      out.add(RenderPipelines.particle(new RenderPipelines.ParticleParameters(v, null)));
    for (boolean translucent : new boolean[] {false, true})
      out.add(
          RenderPipelines.beaconBeam(new RenderPipelines.BeaconBeamParameters(translucent, null)));
    out.add(RenderPipelines.crumbling(null));
    for (var v : TextRenderPipelineVariant.values()) {
      var text = RenderPipelines.text(new RenderPipelines.TextParameters(v, null));
      if (of(text, Place.WORLD) != null) out.add(text);
    }
    for (var v : LineRenderPipelineVariant.values())
      out.add(RenderPipelines.lines(new RenderPipelines.LinesParameters(v, null)));
    out.add(RenderPipelines.LEASH);
    for (var shape : List.of(PrimitiveTopology.QUADS, PrimitiveTopology.TRIANGLES))
      out.add(
          RenderPipelines.additiveVisualEffect(
              new RenderPipelines.AdditiveVisualEffectParameters(shape, null)));
    for (var v : SkyRenderer.SkyElement.values())
      if (v != SkyRenderer.SkyElement.SKY_OCCLUDER)
        out.add(RenderPipelines.sky(new RenderPipelines.SkyParameters(v)));
    for (boolean cull : new boolean[] {false, true})
      out.add(RenderPipelines.clouds(new RenderPipelines.CloudParameters(cull)));
    return out.stream().distinct().toList();
  }

  /** Returns null for pipelines that keep the game's shader, such as outlines. */
  static Geometry of(RenderPipeline pipeline, Place place) {
    return of(pipeline, place, Sodium.on);
  }

  static Geometry of(RenderPipeline pipeline, Place place, boolean modded) {
    var defines = pipeline.getShaderDefines();
    var flags = defines.flags();
    if (flags.contains("OIT") || flags.contains("MULTIDRAW_TERRAIN")) return null;
    var kind =
        switch (String.valueOf(pipeline.getShaders().get(ShaderType.VERTEX))) {
          case "minecraft:core/terrain" -> Kind.TERRAIN;
          case "minecraft:core/block" -> Kind.BLOCK;
          case "minecraft:core/entity" -> Kind.ENTITY;
          case "minecraft:core/item" -> Kind.ITEM;
          case "minecraft:core/particle" -> Kind.PARTICLE;
          case "minecraft:core/clouds" -> Kind.CLOUDS;
          case "minecraft:core/rendertype_beacon_beam" -> Kind.BEAM;
          case "minecraft:core/rendertype_crumbling" -> Kind.CRACKS;
          case "minecraft:core/rendertype_lines" -> Kind.LINE;
          case "minecraft:core/rendertype_leash" -> Kind.LEASH;
          case "minecraft:core/rendertype_lightning" -> Kind.LIGHTNING;
          // Some fonts keep their shape in red, which packs do not know. Menus and what shows
          // through walls have no light.
          case "minecraft:core/text" ->
              flags.contains("AFFECTED_BY_FOG_AND_LIGHT") && !flags.contains("IS_GRAYSCALE")
                  ? Kind.TEXT
                  : null;
          default ->
              // These borrow shaders the interface uses too.
              switch (pipeline.getLocation().getPath()) {
                case "pipeline/sky_disc" -> Kind.SKY;
                case "pipeline/sunrise_sunset" -> Kind.GLOW;
                case "pipeline/stars" -> Kind.STARS;
                case "pipeline/celestial" -> place == Place.MOON ? Kind.MOON : Kind.SUN;
                case "pipeline/end_sky" -> Kind.END_SKY;
                default -> null;
              };
        };
    if (kind == null || (place == Place.MOON) != (kind == Kind.MOON)) return null;
    // Nobody holds the sky, and it casts no shadow.
    if (kind.above() && place != Place.WORLD && place != Place.MOON) return null;
    // The same goes for beams, cracks, text and lines.
    if (kind.onlySeen() && place != Place.WORLD) return null;
    // Nor does anybody hold a chest that stands somewhere.
    if (flags.contains(BlockEntities.FLAG) && place != Place.WORLD && place != Place.SHADOW)
      return null;
    var values = defines.values();
    var sizes = new StringBuilder();
    boolean sodium = kind == Kind.TERRAIN && modded;
    if (kind == Kind.TERRAIN && !sodium)
      for (var name :
          List.of(
              "PER_FACE_INCREMENT", "PER_BAKED_FACE_INCREMENT", "PER_BAKED_FACE_VERTEX_INCREMENT"))
        sizes.append("#define mp_" + name + " " + values.get(name) + "\n");
    if (kind.has("UV0")) sizes.append(corners(pipeline));
    var geometry = new Geometry(
        kind,
        // The game writes this one into these shaders itself.
        kind == Kind.PARTICLE || kind == Kind.CRACKS || kind == Kind.TEXT
            ? "0.1"
            : values.getOrDefault("ALPHA_CUTOUT", ""),
        Stream.concat(
                flags.stream()
                    .filter(
                        flag ->
                            FLAGS.contains(flag) && !(sodium && flag.equals(FabricFaces.COLORS))),
                kind == Kind.TERRAIN && blended(pipeline) ? Stream.of(BLENDED) : Stream.empty())
            .collect(Collectors.toUnmodifiableSet()),
        sizes.toString(),
        kind == Kind.TERRAIN && place == Place.SHADOW,
        sodium,
        null);
    return place == Place.SHADOW ? geometry.fetched(pipeline) : geometry;
  }

  private Geometry fetched(RenderPipeline pipeline) {
    if (!Mesh.draws(pipeline)) return this;
    var out = new StringBuilder();
    if (!inputs().isEmpty()) {
      var format = pipeline.getVertexFormatBinding(0);
      if (format.getStepRate() != 0 || format.getVertexSize() % Float.BYTES != 0) return this;
      out.append("#define mp_word(i) mp_corners[mp_index * ")
          .append(format.getVertexSize() / Float.BYTES + " + i]\n");
      for (var input : inputs()) {
        var name = input.split(" ")[1];
        boolean tag = name.equals(TAG);
        var element = format.getElement(tag ? "Normal" : name);
        var value =
            Mesh.fetch(
                tag ? GpuFormat.RGBA8_UINT : element.format(), element.offset(), input.split(" ")[0]);
        if (value == null) return this;
        out.append(input.replace(" ", " mp_in_") + " = " + value + ";\n");
      }
    }
    return new Geometry(kind, cutoff, flags, sizes, listed, sodium, out.toString());
  }

  /** Where {@link #CORNERS} finds what it needs, in numbers. Empty if it cannot be sure. */
  private static String corners(RenderPipeline pipeline) {
    var format = pipeline.getVertexFormatBinding(0);
    if (pipeline.getPrimitiveTopology() != PrimitiveTopology.QUADS || format.getStepRate() != 0)
      return "";
    var place = format.getElement("Position");
    var picture = format.getElement("UV0");
    if (place.format() != GpuFormat.RGB32_FLOAT
        || picture.format() != GpuFormat.RG32_FLOAT
        || (place.offset() | picture.offset() | format.getVertexSize()) % Float.BYTES != 0)
      return "";
    return "#define mp_CORNER " + format.getVertexSize() / Float.BYTES
        + "\n#define mp_PLACE " + place.offset() / Float.BYTES
        + "\n#define mp_PICTURE " + picture.offset() / Float.BYTES + "\n";
  }

  /** Its shaders may read the vertex buffer themselves. */
  boolean corners() {
    return kind != Kind.TERRAIN && !sizes.isEmpty();
  }

  private static boolean blended(RenderPipeline pipeline) {
    return pipeline.getColorTargetStates().stream().anyMatch(s -> s.blendFunction().isPresent());
  }

  /** The programs a pack may provide for a pipeline, best match first. */
  static List<String> programs(RenderPipeline pipeline, Place place) {
    var geometry = of(pipeline, place);
    if (geometry == null) return List.of();
    if (place == Place.SHADOW) return shadowPrograms(geometry, pipeline);
    // Nobody holds terrain.
    if (geometry.kind == Kind.TERRAIN && place != Place.WORLD) return List.of();
    var path = pipeline.getLocation().getPath();
    boolean blended = blended(pipeline);
    var out = new ArrayList<String>();
    if (geometry.kind == Kind.CLOUDS) return names("clouds", "textured", "basic");
    if (geometry.kind == Kind.BEAM) return names("beaconbeam", "textured", "basic");
    if (geometry.kind == Kind.LINE) return names("line", "basic");
    if (geometry.kind == Kind.LEASH) return names("basic");
    if (geometry.kind == Kind.LIGHTNING)
      return names(
          "lightning", "entities_translucent", "entities", "textured_lit", "textured", "basic");
    if (geometry.kind == Kind.CRACKS)
      return names("damagedblock", "terrain", "textured_lit", "textured", "basic");
    if (geometry.kind.above())
      return geometry.kind.has("UV0")
          ? names("skytextured", "textured", "basic")
          : names("skybasic", "basic");
    if (place != Place.WORLD) {
      // Not by blending, which the player's own skin asks for too.
      if (place != Place.HAND) out.add("hand_water");
      out.add("hand");
    } else
      switch (geometry.kind) {
        case TERRAIN -> {
          out.add(
              blended ? "water" : geometry.cutoff.isEmpty() ? "terrain_solid" : "terrain_cutout");
          out.add("terrain");
        }
        case BLOCK, TEXT -> {
          if (blended) out.add("block_translucent");
          out.addAll(List.of("block", "terrain"));
        }
        case ENTITY, ITEM -> {
          if (path.contains("eyes")) return names("spidereyes", "textured", "basic");
          if (geometry.standing()) {
            if (blended) out.add("block_translucent");
            out.addAll(List.of("block", "terrain"));
          } else {
            if (blended) out.add("entities_translucent");
            out.add("entities");
          }
        }
        case PARTICLE -> {
          if (path.contains("weather")) out.add("weather");
          else {
            if (blended) out.add("particles_translucent");
            out.add("particles");
          }
        }
        default -> throw new IllegalArgumentException("" + geometry.kind);
      }
    out.addAll(List.of("textured_lit", "textured", "basic"));
    return names(out.toArray(String[]::new));
  }

  /** The same for the shadow map. Particles cast no shadow. */
  private static List<String> shadowPrograms(Geometry geometry, RenderPipeline pipeline) {
    if (geometry.kind == Kind.PARTICLE) return List.of();
    boolean blended =
        pipeline.getColorTargetStates().stream().anyMatch(s -> s.blendFunction().isPresent());
    return List.of(
        switch (geometry.kind) {
          case TERRAIN ->
              blended
                  ? "shadow_water"
                  : geometry.cutoff.isEmpty() ? "shadow_solid" : "shadow_cutout";
          case BLOCK -> "shadow_block";
          default -> geometry.standing() ? "shadow_block" : "shadow_entities";
        },
        "shadow");
  }

  /** The dark spot the game puts under mobs, which real shadows replace. */
  static boolean spot(RenderPipeline pipeline) {
    return String.valueOf(pipeline.getShaders().get(ShaderType.VERTEX))
        .equals("minecraft:core/rendertype_entity_shadow");
  }

  /** The game darkens the sky below the ground with this. A pack draws its own sky there. */
  static boolean dark(RenderPipeline pipeline) {
    return pipeline.getLocation().getPath().equals("pipeline/sky_occluder");
  }

  private static List<String> names(String... programs) {
    return Arrays.stream(programs).map("gbuffers_"::concat).toList();
  }

  /** The vertices carry the hurt and creeper flash. */
  boolean overlay() {
    return kind == Kind.ITEM || kind == Kind.ENTITY && !flags.contains("NO_OVERLAY");
  }

  /** It is the model of a block, such as a chest. */
  boolean standing() {
    return flags.contains(BlockEntities.FLAG);
  }

  /** Its texture holds many pictures. Mobs mostly have one of their own. */
  boolean atlas() {
    return kind == Kind.TERRAIN || kind == Kind.BLOCK || kind == Kind.ITEM || kind == Kind.PARTICLE;
  }

  /** It has no texture. OpenGL reads white then. */
  boolean plain() {
    return kind != Kind.TERRAIN && !kind.has("UV0");
  }

  /** What packs know this part of the frame by, as a number in the order of {@link #STAGES}. */
  int stage(String program) {
    var name =
        switch (kind) {
          case TERRAIN ->
              flags.contains(BLENDED)
                  ? "TERRAIN_TRANSLUCENT"
                  : cutoff.isEmpty() ? "TERRAIN_SOLID" : "TERRAIN_CUTOUT";
          case BLOCK, BEAM, TEXT -> "BLOCK_ENTITIES";
          case CRACKS -> "DESTROY";
          case LINE -> "OUTLINE";
          case LEASH, LIGHTNING -> "ENTITIES";
          case ENTITY, ITEM -> standing() ? "BLOCK_ENTITIES" : "ENTITIES";
          case PARTICLE -> program.endsWith("weather") ? "RAIN_SNOW" : "PARTICLES";
          case SKY, END_SKY -> "SKY";
          case GLOW -> "SUNSET";
          case STARS -> "STARS";
          case SUN -> "SUN";
          case MOON -> "MOON";
          case CLOUDS -> "CLOUDS";
        };
    return STAGES.indexOf(
        switch (program) {
          case "gbuffers_hand" -> "HAND_SOLID";
          case "gbuffers_hand_water" -> "HAND_TRANSLUCENT";
          // Shadows too. Packs that note the blocks around find them by these numbers.
          default -> name;
        });
  }

  static final List<String> STAGES =
      List.of(
          "NONE", "SKY", "SUNSET", "CUSTOM_SKY", "SUN", "MOON", "STARS", "VOID", "TERRAIN_SOLID",
          "TERRAIN_CUTOUT_MIPPED", "TERRAIN_CUTOUT", "ENTITIES", "BLOCK_ENTITIES", "DESTROY",
          "OUTLINE", "DEBUG", "HAND_SOLID", "TERRAIN_TRANSLUCENT", "TRIPWIRE", "PARTICLES",
          "CLOUDS", "RAIN_SNOW", "WORLD_BORDER", "HAND_TRANSLUCENT");

  /** The game adds the enchantment shimmer in the same draw. */
  boolean glint() {
    return flags.contains("GLINT");
  }

  /** The dying dragon falls apart along a mask. */
  boolean dissolve() {
    return flags.contains("DISSOLVE");
  }

  /** The number from {@link Tags}, in the last byte of the normal. */
  static final String TAG = "Tag";

  /** Vertex inputs in location order. */
  List<String> inputs() {
    if (kind != Kind.ENTITY && kind != Kind.ITEM) return kind.inputs;
    var out = new ArrayList<>(kind.inputs);
    if (flags.contains("GLINT_SPECIAL")) out.add("vec2 UV3");
    out.add("uvec4 " + TAG);
    return out;
  }

  /** Buffers the game binds, next to the pack's own block and textures. */
  List<CompiledRenderPipeline.CreateInfo.Uniform> buffers() {
    if (kind == Kind.CLOUDS)
      return List.of(
          buffer("DynamicTransforms", 17),
          buffer("CloudInfo", 18),
          texels("CloudFaces", 19, GpuFormat.R8_SINT));
    if (kind == Kind.LINE) return List.of(buffer("DynamicTransforms", 17), buffer("Globals", 19));
    if (kind != Kind.TERRAIN && !kind.tagged()) return List.of(buffer("DynamicTransforms", 17));
    if (kind != Kind.TERRAIN)
      return glint()
          ? List.of(buffer("DynamicTransforms", 17), buffer("Globals", 19), texels(TAGS, 21))
          : List.of(buffer("DynamicTransforms", 17), texels(TAGS, 21));
    var out =
        new ArrayList<>(
            List.of(
                buffer("TerrainUniform", 17),
                buffer("Globals", 19),
                texels("TerrainVertexBuffer", 20),
                texels(BLOCKS, 21)));
    if (listed) out.add(texels(SECTIONS, 18));
    else if (!sodium) out.add(buffer("ChunkSection", 18));
    return out;
  }

  /** How many bytes come with every region Sodium draws. */
  int pushed() {
    return sodium && !listed ? Sodium.PUSHED : 0;
  }

  /** Which faces each repeat of a shadow draw takes, and where they belong. */
  static final String SECTIONS = "mp_Sections";

  /** The ids of every block state, four to a texel. */
  static final String BLOCKS = "mp_Blocks";

  /** The ids behind each number a vertex can carry, one texel each. */
  static final String TAGS = "mp_Tags";

  private static CompiledRenderPipeline.CreateInfo.Uniform texels(String name, int binding) {
    return texels(name, binding, BindGroupLayouts.TERRAIN_VERTEX_TEXEL_FORMAT);
  }

  private static CompiledRenderPipeline.CreateInfo.Uniform texels(
      String name, int binding, GpuFormat format) {
    return new CompiledRenderPipeline.CreateInfo.Uniform(
        name, 0, binding, UniformType.TEXEL_BUFFER, format);
  }

  private static CompiledRenderPipeline.CreateInfo.Uniform buffer(String name, int binding) {
    return new CompiledRenderPipeline.CreateInfo.Uniform(
        name, 0, binding, UniformType.UNIFORM_BUFFER, null);
  }

  private static final String TERRAIN_BLOCK =
      """
      layout(std140, binding=17) uniform mp_Terrain { mat4 mp_view; ivec2 mp_atlasSize; };
      """;

  private static final String SECTION =
      """
      layout(std140, binding=18) uniform mp_Section {
        ivec3 mp_section; float mp_visibility; ivec2 mp_starts;
      };
      """;

  // The last repeat of a section may have room for more faces than are left. Packs see the numbers
  // each vertex has when the section is drawn by itself.
  private static final String LISTED_SECTION =
      """
      layout(binding=18) uniform usamplerBuffer mp_sections;
      #define mp_VertexID (gl_VertexIndex + mp_before)
      #define mp_InstanceID 0
      ivec3 mp_section;
      ivec2 mp_starts;
      int mp_before;
      bool mp_find() {
        ivec4 line = ivec4(texelFetch(mp_sections, gl_InstanceIndex * 2));
        mp_section = line.xyz;
        ivec4 next = ivec4(texelFetch(mp_sections, gl_InstanceIndex * 2 + 1));
        mp_starts = next.xy;
        mp_before = next.z;
        return (gl_VertexIndex >> 2) < line.w;
      }
      """;

  private static final String GLOBALS =
      """
      layout(std140, binding=19) uniform mp_Globals {
        ivec3 mp_cameraBlock; float mp_glint; vec3 mp_cameraOffset; float mp_time; vec2 mp_screen;
      };
      """;

  private static final String MODEL_BLOCK =
      """
      layout(std140, binding=17) uniform mp_Transforms {
        mat4 mp_view; mat4 mp_textureMatrix; vec4 mp_tint; vec3 mp_offset;
      };
      """;

  // OpenGL keeps light levels from 0 to 240 and scales them with the second texture matrix.
  private static final String MATRICES =
      """
      #define mp_ModelViewMatrix (mp_bob * mp_view)
      #define mp_ModelViewMatrixInverse inverse(mp_ModelViewMatrix)
      #define mp_ProjectionMatrix mp_projection
      #define mp_ProjectionMatrixInverse mp_projectionInverse
      #define mp_ModelViewProjectionMatrix (mp_projection * mp_ModelViewMatrix)
      #define mp_NormalMatrix mat3(mp_ModelViewMatrix)
      const mat4 mp_light =
          mat4(0.00390625,0.0,0.0,0.0, 0.0,0.00390625,0.0,0.0, 0.0,0.0,0.00390625,0.0,
              0.03125,0.03125,0.03125,1.0);
      #define mp_TextureMatrix mat4[8](mp_texture, mp_light, mp_light, mat4(1.0), mat4(1.0), \
      mat4(1.0), mat4(1.0), mat4(1.0))
      """;

  /** Matrices, for both stages. */
  String head() {
    return (kind == Kind.TERRAIN ? TERRAIN_BLOCK : MODEL_BLOCK)
        + (kind == Kind.TERRAIN || kind == Kind.LINE || glint() ? GLOBALS : "")
        + "#define mp_texture "
        + (flags.contains("APPLY_TEXTURE_MATRIX") ? "mp_textureMatrix" : "mat4(1.0)")
        + "\n"
        + MATRICES;
  }

  private static final String INPUTS =
      """
      vec4 mp_Vertex, mp_Color, mp_MultiTexCoord0, mp_MultiTexCoord1, mp_tangent, mp_middle;
      vec4 mp_Entity = vec4(-1.0, -1.0, 0.0, 1.0), mp_midBlock = vec4(0.0);
      // The ids of the mob, block entity, item and block.
      ivec4 mp_tag = ivec4(-1);
      #define mp_MultiTexCoord2 mp_MultiTexCoord1
      const vec4 mp_MultiTexCoord3 = vec4(0.0, 0.0, 0.0, 1.0);
      vec3 mp_Normal;
      vec4 mp_ftransform() { return mp_ModelViewProjectionMatrix * mp_Vertex; }
      """;

  private static final String FACES =
      """
      layout(binding=20) uniform usamplerBuffer mp_faces;
      layout(binding=21) uniform usamplerBuffer mp_blocks;
      """;

  /** What the four corners say about a face: the middle of its picture, and where that goes. */
  private static final String FACE =
      """
      vec3 mp_unit(vec3 v, vec3 none) { return dot(v, v) > 0.0 ? normalize(v) : none; }
      void mp_face(vec3 p[4], vec2 uv[4]) {
        mp_middle = vec4((uv[0] + uv[1] + uv[2] + uv[3]) * 0.25, 0.0, 1.0);
        vec3 a = p[1] - p[0], b = p[2] - p[0];
        vec2 s = uv[1] - uv[0], t = uv[2] - uv[0];
        float turn = s.x * t.y - t.x * s.y < 0.0 ? -1.0 : 1.0;
        vec3 tangent = mp_unit((a * t.y - b * s.y) * turn, vec3(1.0, 0.0, 0.0));
        vec3 bitangent = (b * s.x - a * t.x) * turn;
        mp_tangent = vec4(tangent, dot(cross(tangent, mp_Normal), bitangent) < 0.0 ? -1.0 : 1.0);
      }
      """;

  // The corners of a face lie side by side in the vertex buffer. Metal lets a shader look into it
  // while it also gets its own corner from there.
  private static final String BUFFER =
      "layout(std430, binding=23) readonly buffer mp_Corners { uint mp_corners[]; };\n";

  private static final String CORNERS =
      """
      vec2 mp_two(int at) {
        return uintBitsToFloat(uvec2(mp_corners[at], mp_corners[at + 1]));
      }
      void mp_look() {
        vec3 p[4];
        vec2 uv[4];
        int first = gl_VertexIndex - (gl_VertexIndex - gl_BaseVertexARB & 3);
        for (int i = 0; i < 4; i++) {
          int at = (first + i) * mp_CORNER;
          p[i] = vec3(mp_two(at + mp_PLACE), mp_two(at + mp_PLACE + 1).y);
          uv[i] = mp_two(at + mp_PICTURE);
        }
        TURN
        mp_face(p, uv);
      }
      """;

  private static final String TURN =
      "mp_Normal = mp_unit(cross(p[2] - p[0], p[3] - p[1]), mp_Normal);";

  // The same layout as the game's terrain.vsh. FaceMixin adds the block in the last two numbers.
  private static final String GAME_CORNER =
      """
      void mp_corner(int baked, int corner, out vec3 position, out vec2 uv) {
        int at = baked + corner * mp_PER_BAKED_FACE_VERTEX_INCREMENT;
        vec4 data = uintBitsToFloat(texelFetch(mp_faces, at));
        position = data.xyz;
        uv = vec2(data.w, uintBitsToFloat(texelFetch(mp_faces, at + 1).r));
      }
      """;

  private static final String GAME_FACE =
      """
        corner = gl_VertexIndex & 3;
        int face = mp_starts.x + (gl_VertexIndex >> 2) * mp_PER_FACE_INCREMENT;
        uvec4 first = texelFetch(mp_faces, face);
        uvec4 second = texelFetch(mp_faces, face + 1);
        int baked = mp_starts.y + int(second.y) * mp_PER_BAKED_FACE_INCREMENT;
        vec3 offset = (vec3(uvec3(first.x, first.x >> 8, first.x >> 16) & 255u) - 7.0) / 15.0;
        for (int i = 0; i < 4; i++) {
          mp_corner(baked, i, p[i], uv[i]);
          p[i] += offset;
        }
        section = WHERE;
        state = second.z & 0x1fffffffu;
        side = (second.z >> 29) & 3u;
        liquid = second.z >> 31 != 0u;
        place = second.w;
        color = unpackUnorm4x8(first.y).yzw;
        corners = vec4(1.0) CORNER_COLOR;
        shade = float((first.z >> (8 * corner)) & 255u) / 255.0;
        uint both = (corner < 2 ? first.w : second.x) >> (16 * (corner & 1));
        light = vec2(both & 255u, (both >> 8) & 255u);
      """;

  // What Sodium stores for a corner, and behind it what Sodium.widen adds: the block, its place, and
  // the color and shade Sodium has multiplied already. Every number of a place has 20 bits, from 8
  // blocks before the section to 8 behind it.
  private static final String SODIUM_CORNER =
      """
      void mp_corner(int at, out vec3 position, out vec2 uv) {
        uvec4 data = texelFetch(mp_faces, at * 2);
        uvec3 high = uvec3(data.x, data.x >> 10, data.x >> 20) & 1023u;
        uvec3 low = uvec3(data.y, data.y >> 10, data.y >> 20) & 1023u;
        position = vec3(high << 10 | low) / 32768.0 - 8.0;
        // The highest bit tells which way the edge of the picture was moved by one step.
        uvec2 edge = uvec2(data.w, data.w >> 16) & 65535u;
        uv = (vec2(edge & 32767u) + vec2(edge >> 15) * 2.0 - 1.0) / 32768.0;
      }
      """;

  private static final String SODIUM_FACE =
      """
        int own = FIRST gl_VertexIndex;
        uvec4 more = texelFetch(mp_faces, own * 2 + 1);
        corner = int(more.y >> 26) & 3;
        for (int i = 0; i < 4; i++) mp_corner(own - corner + i, p[i], uv[i]);
        section = WHERE;
        state = more.y & 0x3ffffffu;
        side = (more.y >> 28) & 3u;
        liquid = more.y >> 31 != 0u;
        place = more.z;
        color = unpackUnorm4x8(more.w).rgb;
        corners = vec4(1.0);
        shade = unpackUnorm4x8(more.w).a;
        light = vec2(more.x & 255u, (more.x >> 8) & 255u) - 8.0;
      """;

  // Sodium draws regions of 8 by 4 by 8 sections, and every corner knows its own. It says how many
  // whole blocks a region is away from the camera, by its own way of rounding. All sections start at
  // a multiple of 16, which leaves no doubt.
  private static final String REGION =
      """
      layout(push_constant) uniform mp_Region { vec3 mp_region; };
      ivec3 mp_inRegion(uint i) {
        ivec3 start = (ivec3(round(mp_region)) + mp_cameraBlock + 8) >> 4;
        return (start + ivec3(i >> 5, i & 3u, (i >> 2) & 7u)) << 4;
      }
      """;

  // Normals and tangents are not stored, so they come from the corners of the face.
  private static final String TERRAIN =
      """
      void mp_load() {
        int corner;
        vec3 p[4], section, color;
        vec2 uv[4], light;
        uint state, side, place;
        bool liquid;
        vec4 corners;
        float shade;
      FACE
        mp_Vertex = vec4(p[corner] + section, 1.0);
        mp_tag.w = int(texelFetch(mp_blocks, int(state >> 2))[state & 3u]);
        // Packs know liquids by the kind 1 they had in old versions.
        mp_Entity.xy = vec2(mp_tag.w, liquid ? 1.0 : -1.0);
        vec3 center = vec3(uvec3(place, place >> 4, place >> 8) & 15u) + 0.5;
        mp_midBlock = vec4((center - p[corner]) * 64.0, place >> 12);
        // One number holds the brightness of the side times that of the corner. Liquids have no
        // dark corners.
        float lit = liquid ? shade : max(mp_sides[side], 0.01);
        float ao = 1.0 - (1.0 - (liquid ? 1.0 : min(shade / lit, 1.0))) * CORNERS;
        mp_Color = vec4(color, 1.0) * SHADE * corners;
        mp_MultiTexCoord0 = vec4(uv[corner], 0.0, 1.0);
        mp_MultiTexCoord1 = vec4(light, 0.0, 1.0);
        mp_Normal = mp_unit(cross(p[2] - p[0], p[3] - p[1]), vec3(0.0, 1.0, 0.0));
        mp_face(p, uv);
      }
      """;

  private static final String MODEL =
      """
      void mp_load() {
        IDS
        mp_Vertex = vec4(PLACE, 1.0);
        mp_Color = COLOR;
        mp_MultiTexCoord0 = vec4(PICTURE, 0.0, 1.0);
        mp_MultiTexCoord1 = vec4(LIGHT, 0.0, 1.0);
        mp_middle = mp_MultiTexCoord0;
        mp_Normal = NORMAL;
        mp_tangent = vec4(
            normalize(cross(abs(mp_Normal.y) < 0.9 ? vec3(0.0, 1.0, 0.0) : vec3(0.0, 0.0, 1.0),
                mp_Normal)), 1.0);
        LOOK
      }
      """;

  // Lines are thin faces that look at the camera. A program for lines makes them itself, all others
  // get them ready made. Like in the game's shader they come a little closer than what they lie on.
  private static final String WIDEN =
      """
      vec3 mp_widen() {
        const float closer = 1.0 - 1.0 / 256.0;
        vec3 at = closer * (mp_ModelViewMatrix * vec4(mp_in_Position, 1.0)).xyz;
        vec3 next = closer * (mp_ModelViewMatrix * vec4(mp_in_Position + mp_in_Normal, 1.0)).xyz;
        vec4 from = mp_projection * vec4(at, 1.0), to = mp_projection * vec4(next, 1.0);
        vec2 along = normalize((to.xy / to.w - from.xy / from.w) * mp_screen);
        vec2 aside = vec2(-along.y, along.x) * mp_in_LineWidth / mp_screen;
        if ((aside.x < 0.0) != (gl_VertexIndex % 2 != 0)) aside = -aside;
        at.xy += aside * from.w / vec2(mp_projection[0].x, mp_projection[1].y);
        return (mp_ModelViewMatrixInverse * vec4(at, 1.0)).xyz;
      }
      """;

  // The game's sky is a flat disc overhead, and what is below it keeps the color of the fog. Packs
  // want to draw all of it, so a second copy hangs from the same rim. It is turned around to face
  // the inside as well.
  private static final String AROUND =
      """
      bool mp_below() { return gl_InstanceIndex > 0; }
      vec3 mp_around() {
        if (!mp_below()) return mp_in_Position;
        return mp_in_Position * (gl_VertexIndex == 0 ? vec3(1.0, -1.0, 1.0) : vec3(1.0, 1.0, -1.0));
      }
      """;

  // The same layout as the game's clouds.vsh. Every face takes three numbers: its cell, and a last
  // one with its direction, a bit for each cell number that did not fit, and two switches.
  private static final String CLOUDS =
      """
      layout(std140, binding=18) uniform mp_Clouds {
        vec4 mp_cloudColor; vec3 mp_cloudOffset; vec3 mp_cellSize;
      };
      layout(binding=19) uniform isamplerBuffer mp_cloudFaces;
      void mp_load() {
        int face = (gl_VertexIndex >> 2) * 3;
        int flags = texelFetch(mp_cloudFaces, face + 2).r;
        vec3 cell = vec3(
            texelFetch(mp_cloudFaces, face).r * 2 + (flags >> 7 & 1), 0.0,
            texelFetch(mp_cloudFaces, face + 1).r * 2 + (flags >> 6 & 1));
        // Down, up, north, south, west, east.
        int direction = flags & 7;
        int axis = direction < 2 ? 1 : direction < 4 ? 2 : 0;
        bool far = (direction & 1) != 0;
        bool inside = (flags & 16) != 0;
        int corner = inside ? 3 - (gl_VertexIndex & 3) : gl_VertexIndex & 3;
        // Once around the face, starting where the game does.
        bvec2 at = bvec2(corner == 1 || corner == 2, corner > 1);
        vec3 place;
        if (axis == 1) place = far ? vec3(at.y, 1.0, at.x) : vec3(!at.y, 0.0, at.x);
        else if (axis == 2) place = far ? vec3(!at.y, at.x, 1.0) : vec3(at.y, at.x, 0.0);
        else place = far ? vec3(1.0, at.x, at.y) : vec3(0.0, at.x, !at.y);
        mp_Vertex = vec4((place + cell) * mp_cellSize + mp_cloudOffset, 1.0);
        const vec3 shades = vec3(0.9, 1.0, 0.8);
        float shade = direction == 0 && (flags & 32) == 0 ? 0.7 : (flags & 32) != 0 ? 1.0 : shades[axis];
        mp_Color = mp_cloudColor * vec4(vec3(shade), 1.0);
        mp_MultiTexCoord0 = mp_middle = vec4(0.5, 0.5, 0.0, 1.0);
        mp_MultiTexCoord1 = vec4(240.0, 240.0, 0.0, 1.0);
        mp_Normal = vec3(0.0);
        mp_Normal[axis] = far != inside ? 1.0 : -1.0;
        mp_tangent = axis == 0 ? vec4(0.0, 0.0, 1.0, 1.0) : vec4(1.0, 0.0, 0.0, 1.0);
      }
      """;

  private static final String FIND =
      "mp_tag = ivec4(texelFetch(mp_tags, NUMBER)); mp_Entity.x = mp_tag.w;";

  /**
   * Fills the pack's vertex inputs from the game's data.
   *
   * @param asked the pack wants to know something about whole faces
   * @param mesh nobody fetches the vertices
   */
  String load(Shade shade, String program, boolean asked, boolean mesh) {
    var code = load(shade, program, asked && corners(), mesh ? fetch : null);
    return mesh ? Mesh.asked(code) : code;
  }

  private String load(Shade shade, String program, boolean look, String fetch) {
    boolean widen = kind == Kind.LINE && !program.equals("gbuffers_line");
    if (kind == Kind.TERRAIN) {
      var here = listed ? LISTED_SECTION : sodium ? REGION : SECTION;
      var section =
          sodium && !listed ? "mp_inRegion(more.x >> 24)" : "mp_section";
      var face =
          sodium
              ? SODIUM_FACE.replace("FIRST", listed ? "mp_starts.x +" : "")
              : GAME_FACE.replace(
                  "CORNER_COLOR",
                  flags.contains(FabricFaces.COLORS)
                      ? "* unpackUnorm4x8(texelFetch(mp_faces, baked + corner"
                          + " * mp_PER_BAKED_FACE_VERTEX_INCREMENT + 1).g)"
                      : "");
      return sizes
          + INPUTS
          + here
          + FACES
          + FACE
          + (sodium ? SODIUM_CORNER : GAME_CORNER)
          + TERRAIN
              .replace("FACE", face.replace("WHERE", "vec3(" + section + " - mp_cameraBlock) + mp_cameraOffset"))
              .replace("CORNERS", "" + shade.corners)
              .replace(
                  "SHADE",
                  "vec4(vec3("
                      + (shade.sides ? "lit" : "1.0")
                      + (shade.separate ? "), ao)" : " * ao), 1.0)"));
    }
    var out = new StringBuilder(INPUTS);
    if (kind == Kind.CLOUDS) return out.append(CLOUDS).toString();
    int location = 0;
    if (look || fetch != null) out.append(BUFFER);
    if (fetch != null) out.append(fetch);
    else
      for (var input : inputs())
        out.append("layout(location=" + location++ + ") in " + input.replace(" ", " mp_in_") + ";\n");
    if (kind == Kind.SKY) out.append(AROUND);
    else if (widen) out.append(WIDEN);
    else if (kind.tagged())
      out.append("layout(binding=21) uniform usamplerBuffer mp_tags;\n");
    if (look)
      out.append(sizes)
          .append(FACE)
          .append(CORNERS.replace("TURN", kind == Kind.BLOCK ? TURN : ""));
    return out.append(
            MODEL
                .replace("LOOK", look ? "mp_look();" : "")
                .replace(
                    "IDS",
                    switch (kind) {
                      // Moving blocks have no normal, so their number sits above the light.
                      case BLOCK -> FIND.replace("NUMBER", "(mp_in_UV2.x >> 8) & 255");
                      case ENTITY, ITEM -> FIND.replace("NUMBER", "int(mp_in_Tag.w)");
                      default -> "";
                    })
                .replace(
                    "PLACE",
                    switch (kind) {
                      case BLOCK -> "mp_in_Position + mp_offset";
                      case SKY -> "mp_around()";
                      case LINE -> widen ? "mp_widen()" : "mp_in_Position";
                      default -> "mp_in_Position";
                    })
                .replace(
                    "COLOR",
                    kind == Kind.SKY
                        ? "mp_below() ? vec4(mp_fogColor.rgb, 1.0) : mp_tint"
                        : kind.has("Color") ? "mp_in_Color * mp_tint" : "mp_tint")
                .replace("PICTURE", kind.has("UV0") ? "mp_in_UV0" : "vec2(0.5)")
                .replace(
                    "LIGHT",
                    !kind.has("UV2") || flags.contains("EMISSIVE")
                        ? "vec2(240.0)"
                        : "vec2(mp_in_UV2 & 255)")
                .replace(
                    "NORMAL",
                    switch (kind) {
                      // Particles face the camera.
                      case PARTICLE -> "vec3(mp_view[0].z, mp_view[1].z, mp_view[2].z)";
                      case ENTITY, ITEM -> "normalize(mp_in_Normal)";
                      case LINE -> widen ? "vec3(0.0, 1.0, 0.0)" : "normalize(mp_in_Normal)";
                      default -> "vec3(0.0, 1.0, 0.0)";
                    }))
        .toString();
  }

  /** A value for a vertex attribute packs declare themselves, or null for unknown names. */
  static String attribute(String name) {
    return switch (name) {
      case "vaPosition" -> "mp_Vertex";
      case "vaColor" -> "mp_Color";
      case "vaUV0" -> "mp_MultiTexCoord0";
      case "vaUV1" -> "vec4(0.0, 10.0, 0.0, 0.0)";
      case "vaUV2" -> "mp_MultiTexCoord1";
      case "vaNormal" -> "vec4(mp_Normal, 0.0)";
      case "at_tangent" -> "mp_tangent";
      case "mc_midTexCoord" -> "mp_middle";
      case "mc_Entity" -> "mp_Entity";
      case "at_midBlock" -> "mp_midBlock";
      case "at_velocity" -> "vec4(0.0)";
      default -> null;
    };
  }

  /** Attributes that load but hold no real data yet. */
  static final Set<String> UNKNOWN = Set.of("at_velocity");

  /** Uniforms that change from thing to thing, and where they are in mp_tag. */
  static final Map<String, String> TAGGED =
      Map.of("entityId", "x", "blockEntityId", "y", "currentRenderedItemId", "z");
}
