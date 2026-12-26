package dev.pearl.mixin;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import net.minecraft.client.renderer.rendertype.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.*;

@Mixin(RenderType.class)
public interface RenderTypeAccess {
  @Accessor("state")
  RenderSetup pearl$setup();

  @Accessor("nonOitPipeline")
  RenderPipeline pearl$pipeline();

  @Invoker("create")
  static RenderType pearl$create(String name, RenderSetup setup) {
    throw new AssertionError();
  }
}
