package dev.metalpearl.mixin;

import dev.metalpearl.pack.Sodium;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Has Sodium leave room for a pack's numbers behind every corner of a face. */
@Pseudo
@Mixin(
    targets = "net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkMeshFormats",
    remap = false)
abstract class SodiumFormatMixin {
  @Inject(
      method = "getCurrent()Lnet/caffeinemc/mods/sodium/client/render/chunk/vertex/format/ChunkVertexType;",
      at = @At("HEAD"),
      cancellable = true,
      require = 0,
      expect = 0)
  private static void metalpearl$sodiumFormat(CallbackInfoReturnable<Object> result) {
    var wide = Sodium.current();
    if (wide != null) result.setReturnValue(wide);
  }
}
