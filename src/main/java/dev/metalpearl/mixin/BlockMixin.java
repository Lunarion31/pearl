package dev.metalpearl.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import dev.metalpearl.pack.Tags;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Notes which block a section is building, for the faces that come out of it. Fabric API replaces
 * the second of these calls, so this only looks and leaves the calls alone.
 */
@Mixin(SectionCompiler.class)
abstract class BlockMixin {
  @Inject(
      method = "compile",
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lnet/minecraft/client/renderer/block/FluidRenderer;tesselate(Lnet/minecraft/client/renderer/block/BlockAndTintGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/client/renderer/block/FluidRenderer$Output;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/material/FluidState;)V"))
  private void metalpearl$fluid(
      CallbackInfoReturnable<SectionCompiler.Results> callback,
      @Local(name = "pos") BlockPos pos,
      @Local(name = "fluidState") FluidState fluid) {
    // Water inside another block still counts as water.
    metalpearl$building(fluid.createLegacyBlock(), true, pos);
  }

  @Inject(
      method = "compile",
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lnet/minecraft/client/renderer/block/ModelBlockRenderer;tesselateBlock(Lnet/minecraft/client/renderer/block/BlockQuadOutput;FFFLnet/minecraft/client/renderer/block/BlockAndTintGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/client/renderer/block/dispatch/BlockStateModel;J)V"))
  private void metalpearl$block(
      CallbackInfoReturnable<SectionCompiler.Results> callback,
      @Local(name = "pos") BlockPos pos,
      @Local(name = "blockState") BlockState state) {
    metalpearl$building(state, false, pos);
  }

  /** Packs can have plain glass drawn like stained glass, for example, so that it reflects. */
  @ModifyVariable(method = "getOrBeginLayer", at = @At("HEAD"), argsOnly = true)
  private ChunkSectionLayer metalpearl$layer(ChunkSectionLayer usual) {
    return Tags.layer(usual);
  }

  @Unique
  private static void metalpearl$building(BlockState state, boolean fluid, BlockPos pos) {
    Tags.building(
        Block.getId(state), fluid, pos.getX(), pos.getY(), pos.getZ(), state.getLightEmission());
  }
}
