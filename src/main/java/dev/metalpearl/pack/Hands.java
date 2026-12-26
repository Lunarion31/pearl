package dev.metalpearl.pack;

import com.mojang.blaze3d.*;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.metalpearl.mixin.HandAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.level.*;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState.HandRenderSelection;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.world.item.*;
import org.joml.Matrix4f;

/**
 * Lets the game draw the hand as a part of the world, so a pack's deferred passes light it too. The
 * game itself draws it last, over an empty depth buffer. The tools it draws the world with are in
 * use at that moment, so the hand has its own.
 */
final class Hands implements AutoCloseable {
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

  /** Draws the hands that hold something see-through, or the others. */
  void draw(boolean seeThrough, LevelRenderState level, RenderTarget main, Matrix4f matrix) {
    var player = level.playerRenderState;
    var state = player.firstPersonHandsAndItems;
    var asked = state.handRenderSelection;
    if (asked == null) return;
    boolean right = asked.renderMainHand && seeThrough(state.mainHandItem) == seeThrough;
    boolean left = asked.renderOffHand && seeThrough(state.offHandItem) == seeThrough;
    if (!right && !left) return;
    var view = RenderSystem.getModelViewStack();
    var usual = RenderSystem.getProjectionMatrixBuffer();
    var type = RenderSystem.getProjectionType();
    state.handRenderSelection =
        right && left
            ? HandRenderSelection.RENDER_BOTH_HANDS
            : right
                ? HandRenderSelection.RENDER_MAIN_HAND_ONLY
                : HandRenderSelection.RENDER_OFF_HAND_ONLY;
    // The world's view is still in place halfway through it, and the game adds the same again.
    view.pushMatrix().identity();
    RenderSystem.setProjectionMatrix(projection.getBuffer(matrix), ProjectionType.PERSPECTIVE);
    try {
      ((HandAccess) Minecraft.getInstance().gameRenderer)
          .metalpearl$hand(level.cameraRenderState, player, main.getDepthTextureView());
    } finally {
      RenderSystem.setProjectionMatrix(usual, type);
      view.popMatrix();
      state.handRenderSelection = asked;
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
