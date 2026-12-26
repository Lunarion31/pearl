package dev.pearl.mixin;

import com.mojang.blaze3d.vertex.VertexFormat;
import dev.pearl.pack.Sodium;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Sodium takes the size of a corner and what writes it from here, so wide ones need no more. */
@Pseudo
@Mixin(
    targets =
        "net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.impl.CompactChunkVertex",
    remap = false)
abstract class SodiumVertexMixin implements Sodium.Format {
  @Unique private boolean pearl$wide;

  @Override
  public void pearl$widen() {
    pearl$wide = true;
  }

  @Inject(
      method = "getVertexFormat()Lcom/mojang/blaze3d/vertex/VertexFormat;",
      at = @At("HEAD"),
      cancellable = true,
      require = 0,
      expect = 0)
  private void pearl$sodiumSize(CallbackInfoReturnable<VertexFormat> result) {
    if (pearl$wide) result.setReturnValue(Sodium.format());
  }

  @Inject(
      method =
          "getEncoder()Lnet/caffeinemc/mods/sodium/client/render/chunk/vertex/format/ChunkVertexEncoder;",
      at = @At("HEAD"),
      cancellable = true,
      require = 0,
      expect = 0)
  private void pearl$sodiumWriter(CallbackInfoReturnable<Object> result) {
    if (pearl$wide) result.setReturnValue(Sodium.writer());
  }
}
