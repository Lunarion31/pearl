package dev.metalpearl.mixin;

import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The game's own way of drawing the hand. */
@Mixin(GameRenderer.class)
public interface HandAccess {
  @Invoker("renderItemInHand")
  void metalpearl$hand(CameraRenderState camera, PlayerRenderState player, GpuTextureView depth);
}
