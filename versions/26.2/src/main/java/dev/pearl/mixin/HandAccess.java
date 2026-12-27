package dev.pearl.mixin;

import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The game's own way of drawing the hand. */
@Mixin(GameRenderer.class)
public interface HandAccess {
  @Invoker("renderItemInHand")
  void pearl$hand(CameraRenderState camera, float partial, Matrix4fc view);
}
