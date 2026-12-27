package dev.pearl.mixin;

import com.mojang.blaze3d.vertex.QuadInstance;
import dev.pearl.pack.Faces;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps how dark a corner of terrain is apart from its color, see {@link Faces}. */
@Mixin(ModelBlockRenderer.class)
abstract class QuadMixin implements Faces.Terrain {
  @Shadow @Final private QuadInstance quadInstance;
  @Unique private int[] pearl$shades;

  @Override
  public void pearl$terrain() {
    pearl$shades = new int[4];
  }

  // Before the color of grass and the like is in there, all three numbers are the same.
  @Inject(method = "putQuadWithTint", at = @At("HEAD"))
  private void pearl$note(CallbackInfo callback) {
    if (pearl$shades == null) return;
    for (int i = 0; i < 4; i++) pearl$shades[i] = quadInstance.getColor(i) & 255;
  }

  @Inject(
      method = "putQuadWithTint",
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lnet/minecraft/client/renderer/block/BlockQuadOutput;put(FFFLnet/minecraft/client/resources/model/geometry/BakedQuad;Lcom/mojang/blaze3d/vertex/QuadInstance;)V"))
  private void pearl$store(CallbackInfo callback) {
    if (pearl$shades == null) return;
    for (int i = 0; i < 4; i++)
      quadInstance.setColor(i, Faces.shaded(quadInstance.getColor(i), pearl$shades[i]));
  }
}
