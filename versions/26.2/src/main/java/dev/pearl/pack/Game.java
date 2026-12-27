package dev.pearl.pack;

import com.mojang.blaze3d.buffers.*;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.*;
import dev.pearl.*;
import java.nio.file.Path;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.client.renderer.state.OptionsRenderState;
import net.minecraft.client.renderer.state.level.*;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.util.*;
import org.joml.*;

/**
 * What only this version of the game does this way: its pipelines, how it lays out what its shaders
 * read, and where terrain keeps its faces.
 */
final class Game {
  /** What packs know this version by. */
  static final String VERSION = "260200";

  /** The shimmer of enchanted things is a draw of its own. */
  static final boolean INLINE_GLINT = false;

  /** Every thing is drawn in a pass of its own, so the first one cannot clear for the others. */
  static final boolean ONE_PASS = false;

  /** Terrain comes as vertices, which the shader looks up by itself. */
  static final boolean TERRAIN_VERTICES = true;

  private Game() {}

  /** Every pipeline the pack may take over, so all of them compile before the pack is used. */
  static List<RenderPipeline> pipelines() {
    var out =
        new ArrayList<>(
            List.of(
                RenderPipelines.SOLID_TERRAIN,
                RenderPipelines.CUTOUT_TERRAIN,
                RenderPipelines.TRANSLUCENT_TERRAIN,
                RenderPipelines.SOLID_BLOCK,
                RenderPipelines.CUTOUT_BLOCK,
                RenderPipelines.TRANSLUCENT_BLOCK,
                RenderPipelines.ARMOR_CUTOUT_NO_CULL,
                RenderPipelines.ARMOR_DECAL_CUTOUT_NO_CULL,
                RenderPipelines.ARMOR_TRANSLUCENT,
                RenderPipelines.ENTITY_SOLID,
                RenderPipelines.ENTITY_SOLID_Z_OFFSET_FORWARD,
                RenderPipelines.ENTITY_CUTOUT_CULL,
                RenderPipelines.ENTITY_CUTOUT,
                RenderPipelines.ENTITY_CUTOUT_Z_OFFSET,
                RenderPipelines.ENTITY_CUTOUT_DISSOLVE,
                RenderPipelines.ENTITY_TRANSLUCENT,
                RenderPipelines.ENTITY_TRANSLUCENT_EMISSIVE,
                RenderPipelines.ENTITY_TRANSLUCENT_CULL,
                RenderPipelines.END_CRYSTAL_BEAM,
                RenderPipelines.BANNER_PATTERN,
                RenderPipelines.BREEZE_WIND,
                RenderPipelines.ENERGY_SWIRL,
                RenderPipelines.EYES));
    out.addAll(BlockEntities.pipelines());
    out.addAll(
        List.of(
            RenderPipelines.ITEM_CUTOUT,
            RenderPipelines.ITEM_TRANSLUCENT,
            RenderPipelines.GLINT,
            RenderPipelines.OPAQUE_PARTICLE,
            RenderPipelines.TRANSLUCENT_PARTICLE,
            RenderPipelines.WEATHER_DEPTH_WRITE,
            RenderPipelines.WEATHER_NO_DEPTH_WRITE,
            RenderPipelines.BEACON_BEAM_OPAQUE,
            RenderPipelines.BEACON_BEAM_TRANSLUCENT,
            RenderPipelines.CRUMBLING,
            RenderPipelines.TEXT,
            RenderPipelines.TEXT_POLYGON_OFFSET,
            RenderPipelines.LINES,
            RenderPipelines.LINES_TRANSLUCENT,
            RenderPipelines.LINES_DEPTH_BIAS,
            RenderPipelines.SECONDARY_BLOCK_OUTLINE,
            RenderPipelines.LEASH,
            RenderPipelines.LIGHTNING,
            RenderPipelines.DRAGON_RAYS,
            RenderPipelines.SKY,
            RenderPipelines.SUNRISE_SUNSET,
            RenderPipelines.STARS,
            RenderPipelines.CELESTIAL,
            RenderPipelines.END_SKY,
            RenderPipelines.FLAT_CLOUDS,
            RenderPipelines.CLOUDS));
    return out;
  }

  /** What a pipeline draws, or null for what keeps the game's shader, such as outlines. */
  static Geometry.Kind kind(RenderPipeline pipeline, Place place) {
    var flags = pipeline.getShaderDefines().flags();
    return switch (pipeline.getVertexShader().toString()) {
      case "minecraft:core/terrain" ->
          pipeline == RenderPipelines.WIREFRAME ? null : Geometry.Kind.TERRAIN;
      case "minecraft:core/block" -> Geometry.Kind.BLOCK;
      case "minecraft:core/entity" -> Geometry.Kind.ENTITY;
      case "minecraft:core/glint" -> Geometry.Kind.GLINT;
      case "minecraft:core/item" -> Geometry.Kind.ITEM;
      case "minecraft:core/particle" -> Geometry.Kind.PARTICLE;
      case "minecraft:core/rendertype_clouds" -> Geometry.Kind.CLOUDS;
      case "minecraft:core/rendertype_beacon_beam" -> Geometry.Kind.BEAM;
      case "minecraft:core/rendertype_crumbling" -> Geometry.Kind.CRACKS;
      case "minecraft:core/rendertype_lines" -> Geometry.Kind.LINE;
      case "minecraft:core/rendertype_leash" -> Geometry.Kind.LEASH;
      case "minecraft:core/rendertype_lightning" -> Geometry.Kind.LIGHTNING;
      // Some fonts keep their shape in red, which packs do not know. Menus and what shows
      // through walls have no light.
      case "minecraft:core/text" ->
          flags.contains("IS_GRAYSCALE")
                  || flags.contains("IS_SEE_THROUGH")
                  || flags.contains("IS_GUI")
              ? null
              : Geometry.Kind.TEXT;
      default ->
          // These borrow shaders the interface uses too.
          switch (pipeline.getLocation().getPath()) {
            case "pipeline/sky" -> Geometry.Kind.SKY;
            case "pipeline/sunrise_sunset" -> Geometry.Kind.GLOW;
            case "pipeline/stars" -> Geometry.Kind.STARS;
            case "pipeline/celestial" ->
                place == Place.MOON ? Geometry.Kind.MOON : Geometry.Kind.SUN;
            case "pipeline/end_sky" -> Geometry.Kind.END_SKY;
            default -> null;
          };
    };
  }

  /** Where terrain faces lie in their buffer. The numbers are always the same here. */
  static String sizes(Map<String, String> values) {
    return "";
  }

  static boolean blended(RenderPipeline pipeline) {
    for (var state : pipeline.getColorTargetStates())
      if (state != null && state.blendFunction().isPresent()) return true;
    return false;
  }

  /** The dark spot the game puts under mobs, which real shadows replace. */
  static boolean spot(RenderPipeline pipeline) {
    return pipeline == RenderPipelines.ENTITY_SHADOW;
  }

  /** The cover under the horizon shares a pipeline with the sky here, see the sky's hook. */
  static boolean dark(RenderPipeline pipeline) {
    return false;
  }

  /** What the game and {@link ShadowTerrain} bind for terrain, next to the pack's own. */
  static List<PackPipeline.CreateInfo.Uniform> terrain(boolean listed, boolean sodium) {
    return List.of(Geometry.buffer("ChunkSection", 17), Geometry.buffer("Globals", 19));
  }

  static final String TERRAIN_BLOCK =
      """
      layout(std140, binding=17) uniform mp_Terrain {
        mat4 mp_view; float mp_visibility; ivec2 mp_atlasSize; ivec3 mp_oneSection;
      };
      """;

  static final String SECTION = "#define mp_section mp_oneSection\n";

  static final String GLOBALS =
      """
      layout(std140, binding=19) uniform mp_Globals {
        ivec3 mp_cameraBlock; vec3 mp_cameraOffset; vec2 mp_screen; float mp_glint; float mp_time;
      };
      """;

  static final String MODEL_BLOCK =
      """
      layout(std140, binding=17) uniform mp_Transforms {
        mat4 mp_view; vec4 mp_tint; vec3 mp_offset; mat4 mp_textureMatrix;
      };
      """;

  static final String FACES =
      "layout(binding=21) uniform usamplerBuffer mp_blocks;\n" + Geometry.BUFFER;

  // The game's own corner, 7 numbers of 4 bytes. TerrainMixin adds the block in two bytes the light
  // leaves free.
  static final String CORNER =
      """
      void mp_corner(int at, out vec3 position, out vec2 uv) {
        int i = at * 7;
        position = uintBitsToFloat(uvec3(mp_corners[i], mp_corners[i + 1], mp_corners[i + 2]));
        uv = uintBitsToFloat(uvec2(mp_corners[i + 4], mp_corners[i + 5]));
      }
      uint mp_more(int at) {
        uint both = mp_corners[at * 7 + 6];
        return (both >> 8) & 255u | (both >> 24) << 8;
      }
      """;

  private static final String FACE =
      """
        corner = NUMBER & 3;
        int first = START + gl_VertexIndex - corner;
        for (int i = 0; i < 4; i++) mp_corner(first + i, p[i], uv[i]);
        section = WHERE;
        uint more = mp_more(first) | mp_more(first + 1) << 16;
        state = more & 0x1fffffffu;
        side = (more >> 29) & 3u;
        liquid = more >> 31 != 0u;
        place = mp_more(first + 2);
        vec4 both = unpackUnorm4x8(mp_corners[(first + corner) * 7 + 3]);
        color = min(both.rgb / max(both.a, 1.0 / 255.0), 1.0);
        corners = vec4(1.0);
        shade = both.a;
        uint lights = mp_corners[(first + corner) * 7 + 6];
        light = vec2(lights & 255u, (lights >> 16) & 255u);
      """;

  /** Finds the corners of a face and what it belongs to, see the terrain in {@link Geometry}. */
  static String face(boolean listed, boolean colors) {
    return FACE.replace(
            "NUMBER", listed ? "gl_VertexIndex" : "(gl_VertexIndex - gl_BaseVertexARB)")
        .replace("START", listed ? "mp_starts.x" : "0");
  }

  /** The same pipeline with one more define, which no shader asks for. */
  static RenderPipeline marked(RenderPipeline p, String flag) {
    var defines = p.getShaderDefines();
    var flags = new LinkedHashSet<>(defines.flags());
    flags.add(flag);
    return new RenderPipeline(
        p.getLocation(),
        p.getVertexShader(),
        p.getFragmentShader(),
        new ShaderDefines(defines.values(), flags),
        p.getBindGroupLayouts(),
        p.getColorTargetStates(),
        p.getDepthStencilState(),
        p.getPolygonMode(),
        p.isCull(),
        p.getVertexFormatBindings(),
        p.getPrimitiveTopology(),
        p.getSortKey()) {};
  }

  /** What draws the models of blocks such as chests. */
  static List<RenderPipeline> blockEntities() {
    return List.of(
        RenderPipelines.ENTITY_SOLID,
        RenderPipelines.ENTITY_SOLID_Z_OFFSET_FORWARD,
        RenderPipelines.ENTITY_CUTOUT,
        RenderPipelines.ENTITY_CUTOUT_CULL,
        RenderPipelines.ENTITY_CUTOUT_Z_OFFSET,
        RenderPipelines.BANNER_PATTERN,
        RenderPipelines.ENTITY_TRANSLUCENT,
        RenderPipelines.ENTITY_TRANSLUCENT_CULL,
        RenderPipelines.ENTITY_TRANSLUCENT_EMISSIVE);
  }

  /** One of the game's textures, by its place in the resource packs. */
  static TextureViewAndSampler texture(Identifier id) {
    var handle = Minecraft.getInstance().getTextureManager().getTexture(id);
    return new TextureViewAndSampler(handle.getTextureView(), handle.getSampler());
  }

  /** How the game shades a face, see {@link Tags#side}. */
  static int side(BakedQuad face) {
    return Tags.side(face.materialInfo().shade() ? face.direction() : Direction.UP);
  }

  /** Whether a pipeline only adds the enchantment shimmer. */
  static boolean shimmers(RenderPipeline pipeline) {
    return pipeline == RenderPipelines.GLINT;
  }

  /** Turns off what spreads the world over buffers of the game's own, which a pack replaces. */
  static void plain(OptionsRenderState options) {
    options.improvedTransparency = false;
  }

  static Vector3f skyColor(SkyRenderState sky) {
    return ARGB.vector3fFromRGB24(sky.skyColor);
  }

  /** How far the frame is on the way to the next tick. */
  static float partial(LevelRenderState level) {
    return Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
  }

  static boolean firstPerson(LevelRenderState level) {
    return Minecraft.getInstance().options.getCameraType().isFirstPerson();
  }

  /** Shows a folder in the Finder. */
  static void open(Path folder) {
    Util.getPlatform().openPath(folder);
  }

  /** Bytes from one face of a layer to the next. */
  static int faceSize(ChunkSectionLayer layer) {
    return 4 * layer.vertexFormat().getVertexSize();
  }

  /** Where the shader finds something in a buffer of faces, from how many bytes come before it. */
  static int place(long bytes) {
    return (int) (bytes / 28);
  }

  static Iterable<RenderSection> sections(ViewArea area) {
    return area.sections;
  }

  /** What the game's terrain shader reads: the camera's rotation and the size of the atlas. */
  static GpuBufferSlice transform(Matrix4fc view, int width, int height) {
    return RenderSystem.getDynamicUniforms()
        .writeChunkSections(
            new DynamicUniforms.ChunkSectionInfo(view, 0, 0, 0, 1, width, height))[0];
  }

  /** Binds {@link #transform}. */
  static void setTransform(RenderPass pass, GpuBufferSlice transform) {
    pass.setUniform("ChunkSection", transform);
  }

  /** Binds the buffer terrain faces are in. */
  static void setFaces(RenderPass pass, GpuBuffer faces) {
    pass.setVertexBuffer(0, faces.slice());
  }

  static void setPipeline(RenderPass pass, ChunkSectionLayer layer) {
    pass.setPipeline(layer.pipeline());
  }
}
