package dev.pearl.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.pearl.pack.Hands;
import net.minecraft.client.renderer.ItemInHandRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Packs draw what is see-through in a hand later than the rest, so hands come one by one. */
@Mixin(ItemInHandRenderer.class)
abstract class HandMixin {
  @ModifyExpressionValue(
      method = "submitHandsWithItems",
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lnet/minecraft/client/renderer/ItemInHandRenderer;evaluateWhichHandsToRender(Lnet/minecraft/client/player/LocalPlayer;)Lnet/minecraft/client/renderer/ItemInHandRenderer$HandRenderSelection;"))
  private ItemInHandRenderer.HandRenderSelection pearl$hands(
      ItemInHandRenderer.HandRenderSelection usual) {
    return Hands.only(usual);
  }
}
