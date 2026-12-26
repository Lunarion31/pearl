package dev.metalpearl.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.SectionBufferBuilder;
import dev.metalpearl.pack.Tags;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

/**
 * Stores the block with every terrain face. A face takes 32 bytes and the game leaves the last 8
 * unused, so nothing grows and the game's own shader sees no difference.
 */
@Mixin(SectionBufferBuilder.class)
abstract class FaceMixin {
  // One builder belongs to one thread, and so does this array.
  @Unique private final int[] metalpearl$block = Tags.block();

  @ModifyArg(
      method = "addQuad(Lnet/minecraft/client/resources/model/geometry/BakedQuad;FFFIIJ)V",
      at =
          @At(
              value = "INVOKE",
              target = "Lorg/lwjgl/system/MemoryUtil;memPutInt(JI)V",
              ordinal = 3),
      index = 1)
  private int metalpearl$face(long at, int bakedQuad, @Local(argsOnly = true) BakedQuad face) {
    Tags.face(at, metalpearl$block, Tags.side(face));
    return bakedQuad;
  }
}
