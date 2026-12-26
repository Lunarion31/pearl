package dev.metalpearl.mixin;

import dev.metalpearl.pack.Shaders;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.world.level.CardinalLighting;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Packs shade the sides of blocks themselves. Terrain does the same in its shader. */
@Mixin(MovingBlockRenderState.class)
abstract class MovingBlockMixin {
  @Unique
  private static final CardinalLighting metalpearl$plain = new CardinalLighting(1, 1, 1, 1, 1, 1);

  @Inject(method = "cardinalLighting", at = @At("HEAD"), cancellable = true)
  private void metalpearl$sides(CallbackInfoReturnable<CardinalLighting> callback) {
    if (Shaders.plainSides()) callback.setReturnValue(metalpearl$plain);
  }
}
