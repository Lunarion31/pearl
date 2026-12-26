package dev.metalpearl.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.renderpearl.api.device.DeviceInfo;
import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.renderpearl.frontend.shaders.PipelineValidator;
import java.util.Optional;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

/**
 * Minecraft refuses pipelines that blend their buffers in different ways. Metal can do that and
 * packs ask for it, so the check does not see how a pack's pipelines blend.
 */
@Mixin(PipelineValidator.class)
abstract class BlendMixin {
  @ModifyExpressionValue(
      method = "validatePipelineCreateInfo",
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lcom/mojang/renderpearl/api/pipeline/ColorTargetState;blendFunction()Ljava/util/Optional;"))
  private static Optional<BlendFunction> metalpearl$blend(
      Optional<BlendFunction> blend, DeviceInfo device, CompiledRenderPipeline.CreateInfo info) {
    return info.name().startsWith("metalpearl/pack/") ? Optional.empty() : blend;
  }
}
