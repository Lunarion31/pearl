package dev.metalpearl.mixin;

import dev.metalpearl.pack.Tags;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The same for liquids. Water inside another block still counts as water. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.fabric.render.FluidRendererImpl", remap = false)
abstract class SodiumFluidMixin {
  @Inject(
      method =
          "render(Lnet/caffeinemc/mods/sodium/client/world/LevelSlice;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/material/FluidState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;Lnet/caffeinemc/mods/sodium/client/render/chunk/translucent_sorting/TranslucentGeometryCollector;Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/ChunkBuildBuffers;)V",
      at = @At("HEAD"),
      require = 0,
      expect = 0)
  private void metalpearl$sodiumFluid(
      @Coerce Object level,
      BlockState state,
      FluidState fluid,
      BlockPos pos,
      BlockPos origin,
      @Coerce Object collector,
      @Coerce Object buffers,
      CallbackInfo callback) {
    var block = fluid.createLegacyBlock();
    Tags.building(
        Block.getId(block), true, pos.getX(), pos.getY(), pos.getZ(), block.getLightEmission());
  }
}
