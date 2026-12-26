package dev.metalpearl.mixin;

import com.mojang.blaze3d.pipeline.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The shader files of the active resource packs. */
@Mixin(PipelineCache.class)
public interface PipelineCacheAccess {
  @Accessor("shaderSource")
  ShaderSource metalpearl$shaders();
}
