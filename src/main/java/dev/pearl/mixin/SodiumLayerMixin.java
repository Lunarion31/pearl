package dev.pearl.mixin;

import dev.pearl.pack.Tags;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

/** The same as in {@link BlockMixin} for terrain that Sodium builds. */
@Pseudo
@Mixin(
    targets = "net.caffeinemc.mods.sodium.client.render.chunk.terrain.material.DefaultMaterials",
    remap = false)
abstract class SodiumLayerMixin {
  @ModifyVariable(
      method = "forChunkLayer",
      at = @At("HEAD"),
      argsOnly = true,
      require = 0,
      expect = 0)
  private static ChunkSectionLayer pearl$sodiumLayer(ChunkSectionLayer usual) {
    return Tags.layer(usual);
  }
}
