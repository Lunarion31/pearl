package dev.metalpearl.mixin;

import com.mojang.blaze3d.vertex.BufferBuilder;
import dev.metalpearl.pack.Tags;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Writes the number from {@link Tags} into every vertex of a mob, block entity or item. */
@Mixin(BufferBuilder.class)
abstract class VertexMixin {
  // A normal takes four bytes and the game only fills three.
  @Inject(method = "putNormals", at = @At("TAIL"))
  private static void metalpearl$tag(long at, float x, float y, float z, CallbackInfo callback) {
    MemoryUtil.memPutByte(at + 3, (byte) Tags.writing());
  }

  // Moving blocks have no normal. The first half of the light only needs its lower byte.
  @ModifyArg(
      method = "addVertex(FFFIFFIIFFF)V",
      at =
          @At(
              value = "INVOKE",
              target = "Lcom/mojang/blaze3d/vertex/BufferBuilder;putPackedUv(JI)V",
              ordinal = 0))
  private int metalpearl$block(int light) {
    return light | Tags.writingBlock() << 8;
  }
}
