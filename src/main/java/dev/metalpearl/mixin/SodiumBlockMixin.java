package dev.metalpearl.mixin;

import dev.metalpearl.pack.Sodium;
import dev.metalpearl.pack.Tags;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Notes which block Sodium is building, and which side of it. */
@Pseudo
@Mixin(
    targets = "net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.BlockRenderer",
    remap = false)
abstract class SodiumBlockMixin {
  @Inject(
      method =
          "renderModel(Lnet/minecraft/client/renderer/block/dispatch/BlockStateModel;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;)V",
      at = @At("HEAD"),
      require = 0,
      expect = 0)
  private void metalpearl$sodiumBlock(
      BlockStateModel model, BlockState state, BlockPos pos, BlockPos origin, CallbackInfo callback) {
    Tags.building(
        Block.getId(state), false, pos.getX(), pos.getY(), pos.getZ(), state.getLightEmission());
  }

  @Inject(
      method =
          "bufferQuad(Lnet/caffeinemc/mods/sodium/client/render/model/MutableQuadViewImpl;[FLnet/caffeinemc/mods/sodium/client/render/chunk/terrain/material/Material;)V",
      at = @At("HEAD"),
      require = 0,
      expect = 0)
  private void metalpearl$sodiumSide(
      @Coerce Object quad, float[] shades, @Coerce Object material, CallbackInfo callback) {
    Sodium.side(quad);
  }
}
