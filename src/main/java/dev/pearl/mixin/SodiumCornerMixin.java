package dev.pearl.mixin;

import dev.pearl.pack.Sodium;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Lets the copies Sodium keeps of see-through faces remember their block. */
@Pseudo
@Mixin(
    targets =
        "net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkVertexEncoder$Vertex",
    remap = false)
abstract class SodiumCornerMixin implements Sodium.Corner {
  @Unique
  private static final String CORNER =
      "Lnet/caffeinemc/mods/sodium/client/render/chunk/vertex/format/ChunkVertexEncoder$Vertex;";

  @Unique private int pearl$block, pearl$place;

  @Override
  public int pearl$block() {
    return pearl$block;
  }

  @Override
  public int pearl$place() {
    return pearl$place;
  }

  @Override
  public void pearl$belongs(int block, int place) {
    pearl$block = block;
    pearl$place = place;
  }

  @Inject(method = "copyVertexTo(" + CORNER + CORNER + ")V", at = @At("TAIL"), require = 0, expect = 0)
  private static void pearl$sodiumCopy(
      @Coerce Object from, @Coerce Object to, CallbackInfo callback) {
    Sodium.copied((Sodium.Corner) from, (Sodium.Corner) to);
  }
}
