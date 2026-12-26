package dev.metalpearl.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.metalpearl.pack.Shaders;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.SectionUpdateTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.client.renderer.extract.LevelExtractor;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

/**
 * The game only builds terrain the camera has seen. What stands behind the camera also casts
 * shadows, so a pack with a shadow map gets a few of those sections built every frame.
 */
@Mixin(LevelExtractor.class)
abstract class SectionMixin {
  @Unique private static final int PER_FRAME = 8;

  @Shadow private SectionUpdateTracker sectionUpdateTracker;
  @Shadow private ClientLevel level;

  @ModifyExpressionValue(
      method = "extract",
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lnet/minecraft/client/renderer/LevelRenderer;visibleSections()Lit/unimi/dsi/fastutil/objects/ObjectArrayList;"))
  private ObjectArrayList<RenderSection> metalpearl$build(
      ObjectArrayList<RenderSection> visible) {
    ObjectArrayList<RenderSection> all = null;
    for (var section : Shaders.casters()) {
      long node = section.getSectionNode();
      var state = sectionUpdateTracker.getDirtyState(node);
      if (state == null
          || !state.isDirty()
          || section.getSectionMesh() == CompiledSectionMesh.UNCOMPILED
              && !sectionUpdateTracker.hasAllNeighbors(level, node)) continue;
      if (all == null) all = new ObjectArrayList<>(visible);
      all.add(section);
      if (all.size() == visible.size() + PER_FRAME) break;
    }
    return all == null ? visible : all;
  }
}
