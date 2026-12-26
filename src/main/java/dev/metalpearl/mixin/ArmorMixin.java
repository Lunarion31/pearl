package dev.metalpearl.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.metalpearl.pack.Tags;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer;
import net.minecraft.client.resources.model.EquipmentClientInfo;
import net.minecraft.resources.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.equipment.EquipmentAsset;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Worn armor counts as its item. */
@Mixin(EquipmentLayerRenderer.class)
abstract class ArmorMixin {
  @Unique
  private static final String LAYERS =
      "renderLayers(Lnet/minecraft/client/resources/model/EquipmentClientInfo$LayerType;Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lnet/minecraft/world/item/ItemStack;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/resources/Identifier;II)I";

  @Inject(method = LAYERS, at = @At("HEAD"))
  private void metalpearl$start(
      EquipmentClientInfo.LayerType type,
      ResourceKey<EquipmentAsset> asset,
      Model<?> model,
      Object state,
      ItemStack stack,
      PoseStack pose,
      SubmitNodeCollector collector,
      int light,
      Identifier texture,
      int outline,
      int order,
      CallbackInfoReturnable<Integer> callback) {
    Tags.item(stack.getItem());
  }

  @Inject(method = LAYERS, at = @At("RETURN"))
  private void metalpearl$end(CallbackInfoReturnable<Integer> callback) {
    Tags.item(null);
  }
}
