package dev.pearl.mixin;

import com.mojang.blaze3d.vertex.*;
import dev.pearl.pack.BlockEntities;
import java.util.Collection;
import java.util.function.Consumer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.AbstractEndPortalRenderer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hands End portals and gateways to the pack, see {@link BlockEntities#portal}. */
@Mixin(AbstractEndPortalRenderer.class)
abstract class PortalMixin {
  @Inject(
      method =
          "submitCube(Ljava/util/Collection;Lnet/minecraft/client/renderer/rendertype/RenderType;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Ljava/util/function/Consumer;)V",
      at = @At("HEAD"),
      cancellable = true)
  private static void pearl$portal(
      Collection<Direction> faces,
      RenderType type,
      PoseStack pose,
      SubmitNodeCollector out,
      Consumer<VertexConsumer> more,
      CallbackInfo callback) {
    if (BlockEntities.portal(faces, type, pose, out)) callback.cancel();
  }
}
