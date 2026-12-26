package dev.metalpearl.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.metalpearl.pack.Tags;
import net.minecraft.client.renderer.feature.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Passes the number of each submitted thing on to the vertices made from it. Fabric API draws the
 * models of mods with two renderers of its own.
 */
@Pseudo
@Mixin(
    value = {
      ModelFeatureRenderer.class,
      ItemFeatureRenderer.class,
      BlockModelFeatureRenderer.class,
      MovingBlockFeatureRenderer.class,
      CustomFeatureRenderer.class
    },
    targets = {
      "net.fabricmc.fabric.impl.client.indigo.renderer.render.ExtendedItemFeatureRenderer",
      "net.fabricmc.fabric.impl.client.indigo.renderer.render.ExtendedBlockModelFeatureRenderer"
    })
abstract class GroupMixin {
  @ModifyExpressionValue(
      method = "buildGroup",
      at =
          @At(
              value = "INVOKE",
              target = "Ljava/util/Iterator;next()Ljava/lang/Object;",
              ordinal = 0))
  private Object metalpearl$next(Object submit) {
    Tags.write(
        submit,
        submit instanceof MovingBlockFeatureRenderer.Submit block
            ? block.movingBlockRenderState().blockState
            : null);
    return submit;
  }

  @Inject(method = "buildGroup", at = @At("RETURN"))
  private void metalpearl$done(CallbackInfo callback) {
    Tags.written();
  }
}
