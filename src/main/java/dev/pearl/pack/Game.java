package dev.pearl.pack;

import com.mojang.blaze3d.Blaze3D;
import com.mojang.blaze3d.pipeline.*;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.renderpearl.api.buffers.*;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.renderpearl.util.*;
import java.nio.file.Path;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.client.renderer.pipeline.variant.*;
import net.minecraft.client.renderer.state.OptionsRenderState;
import net.minecraft.client.renderer.state.level.*;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.resources.Identifier;
import org.joml.*;

/**
 * What only this version of the game does this way: its pipelines, how it lays out what its shaders
 * read, and where terrain keeps its faces. Versions with a folder of their own bring another one.
 */
final class Game {
  /** What packs know this version by. */
  static final String VERSION = "260401";

  /** The shimmer of enchanted things comes in the same draw as the thing. */
  static final boolean INLINE_GLINT = true;

  /** One pass goes on through the whole world, and clears its buffers when it opens. */
  static final boolean ONE_PASS = true;

  /** Terrain reaches the vertex shader as vertices and not only as a texture. */
  static final boolean TERRAIN_VERTICES = false;

  private Game() {}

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
      if (Geometry.of(text, Place.WORLD) != null) out.add(text);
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

  /** What a pipeline draws, or null for what keeps the game's shader, such as outlines. */
  static Geometry.Kind kind(RenderPipeline pipeline, Place place) {
    var flags = pipeline.getShaderDefines().flags();
    if (flags.contains("OIT") || flags.contains("MULTIDRAW_TERRAIN")) return null;
    return switch (String.valueOf(pipeline.getShaders().get(ShaderType.VERTEX))) {
      case "minecraft:core/terrain" -> Geometry.Kind.TERRAIN;
      case "minecraft:core/block" -> Geometry.Kind.BLOCK;
      case "minecraft:core/entity" -> Geometry.Kind.ENTITY;
      case "minecraft:core/item" -> Geometry.Kind.ITEM;
      case "minecraft:core/particle" -> Geometry.Kind.PARTICLE;
      case "minecraft:core/clouds" -> Geometry.Kind.CLOUDS;
      case "minecraft:core/rendertype_beacon_beam" -> Geometry.Kind.BEAM;
      case "minecraft:core/rendertype_crumbling" -> Geometry.Kind.CRACKS;
      case "minecraft:core/rendertype_lines" -> Geometry.Kind.LINE;
      case "minecraft:core/rendertype_leash" -> Geometry.Kind.LEASH;
      case "minecraft:core/rendertype_lightning" -> Geometry.Kind.LIGHTNING;
      // Some fonts keep their shape in red, which packs do not know. Menus and what shows
      // through walls have no light.
      case "minecraft:core/text" ->
          flags.contains("AFFECTED_BY_FOG_AND_LIGHT") && !flags.contains("IS_GRAYSCALE")
              ? Geometry.Kind.TEXT
              : null;
      default ->
          // These borrow shaders the interface uses too.
          switch (pipeline.getLocation().getPath()) {
            case "pipeline/sky_disc" -> Geometry.Kind.SKY;
            case "pipeline/sunrise_sunset" -> Geometry.Kind.GLOW;
            case "pipeline/stars" -> Geometry.Kind.STARS;
            case "pipeline/celestial" -> place == Place.MOON ? Geometry.Kind.MOON : Geometry.Kind.SUN;
            case "pipeline/end_sky" -> Geometry.Kind.END_SKY;
            default -> null;
          };
    };
  }

  /** Where terrain faces lie in their buffer. */
  static String sizes(Map<String, String> values) {
    var sizes = new StringBuilder();
    for (var name :
        List.of(
            "PER_FACE_INCREMENT", "PER_BAKED_FACE_INCREMENT", "PER_BAKED_FACE_VERTEX_INCREMENT"))
      sizes.append("#define mp_" + name + " " + values.get(name) + "\n");
    return sizes.toString();
  }

  static boolean blended(RenderPipeline pipeline) {
    return pipeline.getColorTargetStates().stream().anyMatch(s -> s.blendFunction().isPresent());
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

  /** What the game and {@link ShadowTerrain} bind for terrain, next to the pack's own. */
  static List<CompiledRenderPipeline.CreateInfo.Uniform> terrain(boolean listed, boolean sodium) {
    var out =
        new ArrayList<>(
            List.of(
                Geometry.buffer("TerrainUniform", 17),
                Geometry.buffer("Globals", 19),
                Geometry.texels("TerrainVertexBuffer", 20)));
    if (!listed && !sodium) out.add(Geometry.buffer("ChunkSection", 18));
    return out;
  }

  static final String TERRAIN_BLOCK =
      """
      layout(std140, binding=17) uniform mp_Terrain { mat4 mp_view; ivec2 mp_atlasSize; };
      """;

  static final String SECTION =
      """
      layout(std140, binding=18) uniform mp_Section {
        ivec3 mp_section; float mp_visibility; ivec2 mp_starts;
      };
      """;

  static final String GLOBALS =
      """
      layout(std140, binding=19) uniform mp_Globals {
        ivec3 mp_cameraBlock; float mp_glint; vec3 mp_cameraOffset; float mp_time; vec2 mp_screen;
      };
      """;

  static final String MODEL_BLOCK =
      """
      layout(std140, binding=17) uniform mp_Transforms {
        mat4 mp_view; mat4 mp_textureMatrix; vec4 mp_tint; vec3 mp_offset;
      };
      """;

  static final String FACES =
      """
      layout(binding=20) uniform usamplerBuffer mp_faces;
      layout(binding=21) uniform usamplerBuffer mp_blocks;
      """;

  // The same layout as the game's terrain.vsh. FaceMixin adds the block in the last two numbers.
  static final String CORNER =
      """
      void mp_corner(int baked, int corner, out vec3 position, out vec2 uv) {
        int at = baked + corner * mp_PER_BAKED_FACE_VERTEX_INCREMENT;
        vec4 data = uintBitsToFloat(texelFetch(mp_faces, at));
        position = data.xyz;
        uv = vec2(data.w, uintBitsToFloat(texelFetch(mp_faces, at + 1).r));
      }
      """;

  private static final String FACE =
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

  /** Finds the corners of a face and what it belongs to, see the terrain in {@link Geometry}. */
  static String face(boolean listed, boolean colors) {
    return FACE.replace(
        "CORNER_COLOR",
        colors
            ? "* unpackUnorm4x8(texelFetch(mp_faces, baked + corner"
                + " * mp_PER_BAKED_FACE_VERTEX_INCREMENT + 1).g)"
            : "");
  }

  /** The same pipeline with one more define, which no shader asks for. */
  static RenderPipeline marked(RenderPipeline p, String flag) {
    var defines = p.getShaderDefines();
    var flags = new LinkedHashSet<>(defines.flags());
    flags.add(flag);
    return new RenderPipeline(
        p.getLocation(),
        p.getShaders(),
        new ShaderDefines(defines.values(), flags),
        p.getBindGroupLayouts(),
        p.getColorTargetStates().toArray(ColorTargetState[]::new),
        p.getDepthStencilState(),
        p.getPolygonMode(),
        p.isCull(),
        p.getVertexFormatBindings().toArray(VertexFormat[]::new),
        p.getPrimitiveTopology(),
        p.pushConstantSize()) {};
  }

  /** What draws the models of blocks such as chests. */
  static List<RenderPipeline> blockEntities() {
    return java.util.stream.Stream.of(
            EntityRenderPipelineVariant.SOLID,
            EntityRenderPipelineVariant.SOLID_GLINT,
            EntityRenderPipelineVariant.CUTOUT,
            EntityRenderPipelineVariant.CUTOUT_CULL,
            EntityRenderPipelineVariant.BANNER_PATTERN,
            EntityRenderPipelineVariant.TRANSLUCENT,
            EntityRenderPipelineVariant.TRANSLUCENT_CULL,
            EntityRenderPipelineVariant.TRANSLUCENT_EMISSIVE)
        .map(v -> RenderPipelines.entity(new RenderPipelines.EntityParameters(v, null)))
        .toList();
  }

  /** One of the game's textures, by its place in the resource packs. */
  static TextureViewAndSampler texture(Identifier id) {
    var handle = Minecraft.getInstance().getTextureManager().getTexture(id);
    return new TextureViewAndSampler(handle.textureView(), handle.sampler());
  }

  /** How the game shades a face, see {@link Tags#side}. */
  static int side(BakedQuad face) {
    // Liquids have no material, and the shader does not ask for their side.
    var material = face.materialInfo();
    var pretended = material == null ? null : material.shadeDirectionOverride();
    return Tags.side(pretended == null ? face.direction() : pretended);
  }

  /** Whether a pipeline only adds the enchantment shimmer. */
  static boolean shimmers(RenderPipeline pipeline) {
    return false;
  }

  /** Turns off what spreads the world over buffers of the game's own, which a pack replaces. */
  static void plain(OptionsRenderState options) {
    options.improvedTransparency = false;
    options.improvedFog = false;
  }

  static Vector3fc skyColor(SkyRenderState sky) {
    return sky.skyColor == null ? new Vector3f() : sky.skyColor;
  }

  /** How far the frame is on the way to the next tick. */
  static float partial(LevelRenderState level) {
    return level.worldPartialTicks;
  }

  static boolean firstPerson(LevelRenderState level) {
    return level.cameraRenderState.isFirstPerson;
  }

  /** Shows a folder in the Finder. */
  static void open(Path folder) {
    Blaze3D.openPath(folder);
  }

  /** Bytes from one face of a layer to the next. */
  static int faceSize(ChunkSectionLayer layer) {
    return layer.vertexBufferFaceSize();
  }

  /** Where the shader finds something in a buffer of faces, from how many bytes come before it. */
  static int place(long bytes) {
    return (int) (bytes / 16);
  }

  static Iterable<RenderSection> sections(ViewArea area) {
    return area.getSections();
  }

  /** What the game's terrain shader reads: the camera's rotation and the size of the atlas. */
  static GpuBufferSlice transform(Matrix4fc view, int width, int height) {
    return RenderSystem.getDynamicUniforms().writeTerrainTransform(view, width, height);
  }

  /** Binds {@link #transform}. */
  static void setTransform(RenderPass pass, GpuBufferSlice transform) {
    pass.setUniform("TerrainUniform", transform);
  }

  /** Binds the buffer terrain faces are in. */
  static void setFaces(RenderPass pass, GpuBuffer faces) {
    pass.setUniform("TerrainVertexBuffer", faces.slice());
  }

  static void setPipeline(RenderPass pass, ChunkSectionLayer layer) {
    pass.setPipeline(
        RenderSystem.getCompiledPipeline(
            layer.pipeline(false, false, false, false, null, false), pass.activeSubpass()));
  }
}
