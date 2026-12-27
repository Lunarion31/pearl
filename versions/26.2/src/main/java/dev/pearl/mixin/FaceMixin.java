package dev.pearl.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.mojang.blaze3d.vertex.*;
import dev.pearl.Warm;
import dev.pearl.pack.*;
import net.minecraft.client.renderer.block.*;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Stores the block with every terrain face, see {@link Faces}. */
@Mixin(SectionCompiler.class)
abstract class FaceMixin {
  @ModifyExpressionValue(
      method = "compile",
      at = @At(value = "NEW", target = "net/minecraft/client/renderer/block/ModelBlockRenderer"))
  private ModelBlockRenderer pearl$blocks(ModelBlockRenderer made) {
    if (Warm.on()) ((Faces.Terrain) made).pearl$terrain();
    return made;
  }

  @ModifyExpressionValue(
      method = "compile",
      at = @At(value = "NEW", target = "net/minecraft/client/renderer/block/FluidRenderer"))
  private FluidRenderer pearl$fluids(FluidRenderer made) {
    if (Warm.on()) ((Faces.Terrain) made).pearl$terrain();
    return made;
  }

  @WrapOperation(
      method = {"lambda$compile$0", "lambda$compile$1"},
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lcom/mojang/blaze3d/vertex/BufferBuilder;putBlockBakedQuad(FFFLnet/minecraft/client/resources/model/geometry/BakedQuad;Lcom/mojang/blaze3d/vertex/QuadInstance;)V"))
  private void pearl$face(
      BufferBuilder builder,
      float x,
      float y,
      float z,
      BakedQuad face,
      QuadInstance corners,
      Operation<Void> put) {
    put.call(builder, x, y, z, face, corners);
    if (Warm.on()) Faces.mark(((BuilderAccess) builder).pearl$last(), Tags.side(face));
  }
}
