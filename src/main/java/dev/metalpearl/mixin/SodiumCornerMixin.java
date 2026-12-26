package dev.metalpearl.mixin;

import dev.metalpearl.pack.Sodium;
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

  @Unique private int metalpearl$block, metalpearl$place;

  @Override
  public int metalpearl$block() {
    return metalpearl$block;
  }

  @Override
  public int metalpearl$place() {
    return metalpearl$place;
  }

  @Override
  public void metalpearl$belongs(int block, int place) {
    metalpearl$block = block;
    metalpearl$place = place;
  }

  @Inject(method = "copyVertexTo(" + CORNER + CORNER + ")V", at = @At("TAIL"), require = 0, expect = 0)
  private static void metalpearl$sodiumCopy(
      @Coerce Object from, @Coerce Object to, CallbackInfo callback) {
    Sodium.copied((Sodium.Corner) from, (Sodium.Corner) to);
  }
}
