package dev.metalpearl.mixin;

import com.mojang.blaze3d.vertex.SectionBufferBuilder;
import dev.metalpearl.pack.FabricFaces;
import dev.metalpearl.pack.Tags;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fabric API adds a second way to write terrain faces, with the same 32 bytes and the same unused 8.
 * It has to be there already, hence the priority. {@link dev.metalpearl.Hooks} checks that these
 * found their places, because without them a pack would read numbers nobody wrote.
 */
@Mixin(value = SectionBufferBuilder.class, priority = 1500)
abstract class FabricFaceMixin {
  @Unique
  private static final String FACE =
      "addQuad(Lnet/fabricmc/fabric/api/client/renderer/v1/mesh/QuadView;FFFIIJ)V";

  @Unique private final int[] metalpearl$fabricBlock = Tags.block();
  @Unique private int metalpearl$side;

  @Inject(method = FACE, at = @At("HEAD"), require = 0, expect = 0)
  private void metalpearl$fabricSide(
      @Coerce Object face,
      float x,
      float y,
      float z,
      int color,
      int brightness,
      long light,
      CallbackInfo callback) {
    metalpearl$side = FabricFaces.side(face);
  }

  @ModifyArg(
      method = FACE,
      at =
          @At(
              value = "INVOKE",
              target = "Lorg/lwjgl/system/MemoryUtil;memPutInt(JI)V",
              ordinal = 3),
      index = 1,
      require = 0,
      expect = 0)
  private int metalpearl$fabricFace(long at, int bakedQuad) {
    Tags.face(at, metalpearl$fabricBlock, metalpearl$side);
    return bakedQuad;
  }
}
