package dev.pearl.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import dev.pearl.pack.PacksScreen;
import dev.pearl.pack.Shaders;
import java.util.function.Supplier;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.layouts.GridLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Puts the shader packs next to the video settings. Not into them, because mods such as Sodium
 * replace that screen. A game whose options look different does without the button.
 */
@Mixin(OptionsScreen.class)
abstract class OptionsMixin {
  @Shadow
  private Button openScreenButton(Component title, Supplier<Screen> screen) {
    throw new AssertionError();
  }

  @Inject(
      method = "init",
      require = 0,
      at =
          @At(
              value = "INVOKE",
              target =
                  "Lnet/minecraft/client/gui/layouts/GridLayout$RowHelper;addChild(Lnet/minecraft/client/gui/layouts/LayoutElement;)Lnet/minecraft/client/gui/layouts/LayoutElement;",
              ordinal = 2,
              shift = At.Shift.AFTER))
  private void pearl$packs(CallbackInfo callback, @Local GridLayout.RowHelper row) {
    var button =
        openScreenButton(
            Component.literal("Shader Packs..."), () -> new PacksScreen((Screen) (Object) this));
    if (!Shaders.onMetal()) {
      button.active = false;
      button.setTooltip(Tooltip.create(Component.literal(Shaders.NEEDS_METAL)));
    }
    row.addChild(button);
  }
}
