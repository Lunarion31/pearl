package dev.pearl.pack;

import com.mojang.blaze3d.*;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.pearl.mixin.HandAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.level.*;
import net.minecraft.client.renderer.ItemInHandRenderer.HandRenderSelection;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.world.item.*;
import org.joml.Matrix4f;

/**
 * Lets the game draw the hand as a part of the world, so a pack's deferred passes light it too. The
 * game itself draws it last, over an empty depth buffer. The tools it draws the world with are in
 * use at that moment, so the hand has its own.
 */
public final class Hands implements AutoCloseable {
  private final RenderBuffers buffers = new RenderBuffers(1);
  private final ProjectionMatrixBuffer projection = new ProjectionMatrixBuffer("Shader pack hand");
  final FeatureRenderDispatcher features;

  Hands() {
    var mc = Minecraft.getInstance();
    features =
        new FeatureRenderDispatcher(
            buffers,
            mc.getModelManager(),
            mc.getAtlasManager(),
            mc.font,
            mc.gameRenderer.gameRenderState());
  }

  /** Whether packs see this hand with everything else see-through, after the deferred passes. */
  private static boolean seeThrough(ItemStack held) {
    return held.getItem() instanceof BlockItem item
        && Minecraft.getInstance()
            .getModelManager()
            .getBlockStateModelSet()
            .get(item.getBlock().defaultBlockState())
            .hasMaterialFlag(BakedQuad.FLAG_TRANSLUCENT);
  }

  // Which hands the game may draw right now, or null if it decides by itself.
  private static HandRenderSelection only;

  /** Asked by the game before it draws hands. */
  public static HandRenderSelection only(HandRenderSelection usual) {
    return only == null ? usual : only;
  }

  /** Draws the hands that hold something see-through, or the others. */
  void draw(boolean seeThrough, LevelRenderState level, RenderTarget main, Matrix4f matrix) {
    var mc = Minecraft.getInstance();
    if (mc.player == null) return;
    var asked = ItemInHandRenderer.evaluateWhichHandsToRender(mc.player);
    var held = mc.gameRenderer.itemInHandRenderer;
    boolean right = asked.renderMainHand && seeThrough(held.mainHandItem) == seeThrough;
    boolean left = asked.renderOffHand && seeThrough(held.offHandItem) == seeThrough;
    if (!right && !left) return;
    var usual = RenderSystem.getProjectionMatrixBuffer();
    var type = RenderSystem.getProjectionType();
    var view = RenderSystem.getModelViewStack();
    // The world's view is still in place halfway through it, and the game adds the same again.
    view.pushMatrix().identity();
    RenderSystem.setProjectionMatrix(projection.getBuffer(matrix), ProjectionType.PERSPECTIVE);
    only =
        right && left
            ? HandRenderSelection.RENDER_BOTH_HANDS
            : right
                ? HandRenderSelection.RENDER_MAIN_HAND_ONLY
                : HandRenderSelection.RENDER_OFF_HAND_ONLY;
    try {
      float now = mc.gameRenderer.mainCamera().getCameraEntityPartialTicks(mc.getDeltaTracker());
      ((HandAccess) mc.gameRenderer)
          .pearl$hand(level.cameraRenderState, now, level.cameraRenderState.viewRotationMatrix);
    } finally {
      only = null;
      RenderSystem.setProjectionMatrix(usual, type);
      view.popMatrix();
    }
  }

  void endFrame() {
    buffers.endFrame();
  }

  @Override
  public void close() {
    features.close();
    projection.close();
    buffers.close();
  }
}
