package dev.pearl.pack;

import java.lang.reflect.InvocationTargetException;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * Pearl's entry in Sodium's video settings. fabric.mod.json names it as sodium:config_api_user,
 * which is how Sodium finds the settings of other mods. Without Sodium nobody asks for it. As in
 * {@link Sodium}, everything of Sodium's is looked up by name.
 */
public final class SodiumPage {
  private static final String API = "net.caffeinemc.mods.sodium.api.config.structure.";
  // The shimmer of a pearl.
  private static final int COLOR = 0xc9d6f2;

  private SodiumPage() {}

  /** Called with Sodium's ConfigBuilder. */
  public static void add(Object builder) {
    try {
      var page = call("ConfigBuilder", builder, "createExternalPage");
      call("ExternalPageBuilder", page, "setName", Component.literal("Shader Packs"));
      Consumer<Screen> open = from -> Minecraft.getInstance().gui.setScreen(new PacksScreen(from));
      call("ExternalPageBuilder", page, "setScreenConsumer", open);
      var pearl = call("ConfigBuilder", builder, "registerOwnModOptions");
      // The page comes first. Whatever fails after it only costs the looks.
      call("ModOptionsBuilder", pearl, "addPage", page);
      call("ModOptionsBuilder", pearl, "setIcon", Identifier.fromNamespaceAndPath("pearl", "mark.png"));
      var theme = call("ConfigBuilder", builder, "createColorTheme");
      call("ColorThemeBuilder", theme, "setBaseThemeRGB", COLOR);
      call("ModOptionsBuilder", pearl, "setColorTheme", theme);
    } catch (ReflectiveOperationException | RuntimeException e) {
      var why = e instanceof InvocationTargetException ? e.getCause() : e;
      System.out.println("Pearl: Something is missing in Sodium's settings, this version of Sodium is different: " + why);
    }
  }

  private static Object call(String type, Object target, String name, Object... with)
      throws ReflectiveOperationException {
    for (var method : Class.forName(API + type).getMethods())
      if (method.getName().equals(name) && method.getParameterCount() == with.length)
        return method.invoke(target, with);
    throw new NoSuchMethodException(type + "." + name);
  }
}
