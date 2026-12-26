package dev.pearl.pack;

import com.mojang.blaze3d.pipeline.*;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.renderpearl.api.pipeline.*;
import dev.pearl.mixin.RenderTypeAccess;
import java.util.*;
import java.util.function.UnaryOperator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.AbstractEndPortalRenderer;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.client.renderer.pipeline.variant.*;
import net.minecraft.client.renderer.rendertype.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import org.joml.Vector3f;

/**
 * Chests, beds, banners and other blocks with a model of their own. The game draws them like mobs,
 * but packs have a program of their own for them. So while a pack is on they get a twin of the
 * game's pipeline, which looks the same to the game and different to {@link Geometry}.
 */
public final class BlockEntities {
  /** A shader define that no shader asks for. It only tells the twins apart. */
  static final String FLAG = "mp_BLOCK_ENTITY";

  private static final List<EntityRenderPipelineVariant> VARIANTS =
      List.of(
          EntityRenderPipelineVariant.SOLID,
          EntityRenderPipelineVariant.SOLID_GLINT,
          EntityRenderPipelineVariant.CUTOUT,
          EntityRenderPipelineVariant.CUTOUT_CULL,
          EntityRenderPipelineVariant.BANNER_PATTERN,
          EntityRenderPipelineVariant.TRANSLUCENT,
          EntityRenderPipelineVariant.TRANSLUCENT_CULL,
          EntityRenderPipelineVariant.TRANSLUCENT_EMISSIVE);

  private static final Map<RenderPipeline, RenderPipeline> twins = new LinkedHashMap<>();
  private static final Map<RenderType, RenderType> types = new WeakHashMap<>();

  static {
    for (var variant : VARIANTS) {
      var usual = RenderPipelines.entity(new RenderPipelines.EntityParameters(variant, null));
      twins.computeIfAbsent(usual, BlockEntities::copy);
    }
  }

  private BlockEntities() {}

  /** A render type that can stand for blocks only. */
  public interface Marked {
    void pearl$swap(UnaryOperator<RenderPipeline> pipelines);
  }

  static Collection<RenderPipeline> pipelines() {
    return twins.values();
  }

  private static RenderPipeline copy(RenderPipeline p) {
    var defines = p.getShaderDefines();
    var flags = new LinkedHashSet<>(defines.flags());
    flags.add(FLAG);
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

  /** What to draw something with that is submitted now. */
  public static RenderType type(RenderType usual) {
    if (!Tags.inBlockEntity()) return usual;
    var known = types.get(usual);
    if (known != null) return known;
    var access = (RenderTypeAccess) usual;
    // Others, such as the beam of a crystal, stay with the mobs.
    var twin = usual;
    if (twins.containsKey(access.pearl$pipeline())) {
      twin = RenderTypeAccess.pearl$create(usual.toString(), access.pearl$setup());
      ((Marked) twin).pearl$swap(pipeline -> twins.getOrDefault(pipeline, pipeline));
    }
    types.put(usual, twin);
    return twin;
  }

  // What the layers of the game's own portal add up to. Packs that know portals paint them anew.
  private static final int PORTAL = 0xff73deff;
  private static final float SPREAD = 4;

  /**
   * End portals and gateways have a shader of their own in the game, whose colors mean nothing to
   * a pack that lights the world later. Their faces become those of a shining block instead.
   *
   * @return whether the game has nothing left to do
   */
  public static boolean portal(
      Collection<Direction> faces, RenderType usual, PoseStack pose, SubmitNodeCollector out) {
    if (!Tags.inBlockEntity() || !Shaders.drawsBlockEntities()) return false;
    if (usual != RenderTypes.endPortal() && usual != RenderTypes.endGateway()) return false;
    var sides = List.copyOf(faces);
    if (sides.isEmpty()) return true;
    var camera = Minecraft.getInstance().gameRenderer.mainCamera().position();
    // Packs that only use the picture still get one that goes on from block to block.
    double x = camera.x % SPREAD, y = camera.y % SPREAD, z = camera.z % SPREAD;
    out.submitCustomGeometry(
        pose,
        RenderTypes.entitySolid(AbstractEndPortalRenderer.END_PORTAL_LOCATION),
        (at, vertices) -> {
          Vector3f from = new Vector3f(), to = new Vector3f(1), corner = new Vector3f();
          for (var side : sides) {
            var face = FaceInfo.fromFacing(side);
            for (int i = 0; i < 4; i++) {
              at.pose().transformPosition(face.getVertexInfo(i).select(from, to), corner);
              double px = corner.x + x, py = corner.y + y, pz = corner.z + z;
              var axis = side.getAxis();
              vertices
                  .addVertex(corner.x, corner.y, corner.z)
                  .setColor(PORTAL)
                  .setUv(
                      (float) (axis == Direction.Axis.X ? pz : px) / SPREAD,
                      (float) (axis == Direction.Axis.Y ? pz : py) / SPREAD)
                  .setOverlay(OverlayTexture.NO_OVERLAY)
                  .setLight(0xf000f0)
                  .setNormal(at, side.getStepX(), side.getStepY(), side.getStepZ());
            }
          }
        });
    return true;
  }
}
