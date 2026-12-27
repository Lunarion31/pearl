package dev.pearl.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.*;
import dev.pearl.pack.Faces;
import net.minecraft.client.renderer.block.FluidRenderer;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

/** The same as {@link FaceMixin} and {@link QuadMixin}, for liquids. */
@Mixin(FluidRenderer.class)
abstract class FluidMixin implements Faces.Terrain {
  @Unique private boolean pearl$terrain;
  // Every face has four corners, and those that can be seen from behind have four more.
  @Unique private int pearl$corner;

  @Override
  public void pearl$terrain() {
    pearl$terrain = true;
  }

  @WrapOperation(
      method = "tesselate",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/util/ARGB;scaleRGB(IF)I"))
  private int pearl$shade(int color, float shade, Operation<Integer> scale) {
    int scaled = scale.call(color, shade);
    return pearl$terrain ? Faces.shaded(scaled, Math.round(shade * 255)) : scaled;
  }

  @ModifyArg(
      method = "vertex",
      at =
          @At(
              value = "INVOKE",
              target = "Lcom/mojang/blaze3d/vertex/VertexConsumer;addVertex(FFFIFFIIFFF)V"),
      index = 7)
  private int pearl$block(int light) {
    return pearl$terrain ? light | Faces.part(pearl$corner++ & 3) : light;
  }
}
