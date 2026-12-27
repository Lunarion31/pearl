package dev.pearl.mixin;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.*;
import java.util.*;
import net.minecraft.client.*;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.*;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.input.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelResource;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Development-only walk through features the flight and benchmark never touch. */
@Mixin(Minecraft.class)
abstract class Tour {
  @Unique private String tourId;
  @Unique private final List<Object[]> stops = new ArrayList<>();
  @Unique private int stop = -1;
  // Ticks on the title screen, which the menu tour visits too.
  @Unique private int early;
  @Unique private long due;
  @Unique private boolean toured;

  @Unique
  private void stop(String name, int seconds, Runnable action) {
    stops.add(new Object[] {name, seconds * 1000L, action});
  }

  @Unique
  private void send(String... commands) {
    var mc = (Minecraft) (Object) this;
    for (var c : commands) mc.player.connection.sendCommand(c);
  }

  @Unique
  private void plan(Minecraft mc) {
    String view = "tp @s 103.5 201 -40.5 0 10";
    stop(
        "mobs",
        8,
        () ->
            send(
                "gamerule minecraft:send_command_feedback false",
                "time set noon",
                "weather clear",
                "fill 91 200 -46 115 200 -20 minecraft:stone",
                "fill 91 201 -20 115 204 -20 minecraft:white_concrete",
                view,
                "summon minecraft:sheep 99 201 -34",
                "summon minecraft:chicken 101 201 -34",
                "summon minecraft:villager 103 201 -33",
                "summon minecraft:horse 106 201 -33",
                "summon minecraft:slime 109 201 -32 {Size:2}",
                "summon minecraft:armor_stand 104.5 201 -36 {equipment:{chest:{id:\"minecraft:diamond_chestplate\",components:{\"minecraft:enchantments\":{\"minecraft:protection\":4}}}}}"));
    stop("outline", 4, () -> send("effect give @e minecraft:glowing 60 0 true"));
    stop(
        "blocks",
        8,
        () -> {
          send(
              "kill @e[type=!minecraft:player]",
              "fill 96 201 -30 98 203 -30 minecraft:red_stained_glass",
              "fill 99 201 -31 101 203 -29 minecraft:glass",
              "fill 100 201 -30 100 203 -30 minecraft:water",
              "fill 103 201 -31 105 201 -29 minecraft:iron_block",
              "setblock 104 202 -30 minecraft:beacon",
              "fill 107 201 -30 108 203 -30 minecraft:obsidian",
              "setblock 107 202 -31 minecraft:enchanting_table",
              "fill 109 201 -30 110 202 -30 minecraft:end_gateway",
              "setblock 111 201 -31 minecraft:chest",
              "setblock 95 201 -31 minecraft:lava_cauldron",
              "setblock 94 201 -31 minecraft:campfire",
              "setblock 102 201 -36 minecraft:diamond_block",
              "setblock 105 201 -36 minecraft:slime_block",
              "give @s minecraft:filled_map",
              view);
        });
    stop("crack", 2, () -> mc.level.destroyBlockProgress(77, new BlockPos(102, 201, -36), 6));
    stop("transparency", 5, () -> mc.options.improvedTransparency().set(true));
    stop("transparency-ocean", 7, () -> send("gamemode spectator", "tp @s 40 90 -36 90 30"));
    stop("transparency-off", 5, () -> mc.options.improvedTransparency().set(false));
    stop("underwater", 6, () -> send("tp @s 20 50 -36 90 0"));
    stop("rain", 7, () -> send("gamemode creative", "weather thunder", view));
    stop("third-person", 3, () -> mc.options.setCameraType(CameraType.THIRD_PERSON_BACK));
    stop(
        "creative-inventory",
        3,
        () -> {
          mc.options.setCameraType(CameraType.FIRST_PERSON);
          mc.gui.setScreen(new InventoryScreen(mc.player));
        });
    stop(
        "survival",
        3,
        () -> {
          mc.gui.setScreen(null);
          // A shimmering icon is drawn again every frame. The others have to survive that.
          send(
              "gamemode survival",
              "weather clear",
              "give @s minecraft:clock",
              "give @s minecraft:diamond_sword[minecraft:enchantments={\"minecraft:sharpness\":5}]",
              "give @s minecraft:apple");
        });
    stop("survival-inventory", 3, () -> mc.gui.setScreen(new InventoryScreen(mc.player)));
    stop(
        "nether",
        12,
        () -> {
          mc.gui.setScreen(null);
          send(
              "gamemode spectator",
              "execute in minecraft:the_nether run tp @s 0.5 90 0.5 0 20");
        });
    // Block edits need the destination chunks, which the teleport above loads.
    stop(
        "nether-portal",
        6,
        () ->
          send(
              "gamemode creative",
              "execute in minecraft:the_nether run fill -7 89 -4 7 99 24 minecraft:air",
              "execute in minecraft:the_nether run fill -7 88 -4 7 88 8 minecraft:glowstone",
              "execute in minecraft:the_nether run fill -3 89 8 3 93 8 minecraft:crying_obsidian",
              "execute in minecraft:the_nether run fill -2 90 8 2 92 8 minecraft:nether_portal",
              "execute in minecraft:the_nether run tp @s 0.5 90 0.5 0 5"));
    stop(
        "end",
        12,
        () ->
            send(
                "gamemode spectator", "execute in minecraft:the_end run tp @s 70 90 0 90 20"));
    stop(
        "end-beam",
        3,
        () ->
            send(
                "execute in minecraft:the_end run summon minecraft:end_crystal 60 86 -6"
                    + " {beam_target:[I;60,90,8]}"));
    stop(
        "return",
        10,
        () ->
            send(
                "execute in minecraft:overworld run tp @s 103.5 201 -40.5 0 10",
                "gamemode creative"));
    stop("reload", 12, () -> mc.reloadResourcePacks());
    stop("resize", 4, () -> mc.getWindow().setWindowed(1000, 640));
  }

  @Unique
  private void write(Minecraft mc, String file, String find, String replace) {
    var path = mc.gameDirectory.toPath().resolve(file);
    try {
      if (find == null) Files.writeString(path, replace);
      else Files.writeString(path, Files.readString(path).replace(find, replace));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** Loads, edits, breaks and repairs the tiny pack while the world runs. */
  @Unique
  private void packs(Minecraft mc) {
    var settings = "config/pearl.properties";
    var tiny = "shaderpacks/tiny/shaders/";
    stop(
        "off",
        7,
        () -> {
          // A moving enchantment shimmer would differ between any two pictures.
          mc.options.glintSpeed().set(0.0);
          write(mc, settings, null, "shaderPack=\n");
          var from = Path.of(System.getProperty("pearl.fixtures"));
          var to = mc.gameDirectory.toPath().resolve("shaderpacks");
          try (var files = Files.walk(from)) {
            for (var file : files.filter(Files::isRegularFile).toList()) {
              var copy = to.resolve(from.relativize(file).toString());
              Files.createDirectories(copy.getParent());
              Files.copy(file, copy, StandardCopyOption.REPLACE_EXISTING);
            }
          } catch (IOException e) {
            throw new UncheckedIOException(e);
          }
          send(
              "gamerule minecraft:send_command_feedback false",
              "time set noon",
              "weather clear",
              "fill 91 200 -46 115 200 -20 minecraft:stone",
              "fill 91 201 -20 115 204 -20 minecraft:white_concrete",
              "fill 96 201 -30 98 203 -30 minecraft:red_stained_glass",
              "fill 107 201 -30 108 203 -30 minecraft:gold_block",
              "tp @s 103.5 201 -40.5 0 0",
              "tick freeze");
        });
    stop("on", 4, () -> write(mc, settings, null, "shaderPack=tiny\n"));
    // From here colortex1 holds the first frame after loading, as long as history survives.
    stop("hold", 3, () -> write(mc, tiny + "lib/settings.glsl", "HISTORY 0.9", "HISTORY 1.0"));
    stop("hold-turned", 3, () -> send("tp @s 103.5 201 -40.5 25 10"));
    stop("broken", 3, () -> write(mc, tiny + "final.fsh", "outColor0 = color;", "outColor0 = colour;"));
    stop("repaired", 3, () -> write(mc, tiny + "final.fsh", "outColor0 = colour;", "outColor0 = color;"));
    stop("resources", 6, () -> mc.reloadResourcePacks());
    // The vignette has faded by now, so the pack's untouched quarter must match exactly.
    stop("settled-off", 3, () -> write(mc, settings, null, "shaderPack=\n"));
    stop("settled-on", 3, () -> write(mc, settings, null, "shaderPack=tiny\n"));
    stop("resize", 3, () -> mc.getWindow().setWindowed(1000, 640));
    stop("missing", 3, () -> write(mc, settings, null, "shaderPack=nothing\n"));
    stop("nether", 7, () -> send("tick unfreeze", "gamemode spectator",
        "execute in minecraft:the_nether run tp @s 0.5 90 0.5 0 20"));
    stop("return", 5, () -> send("execute in minecraft:overworld run tp @s 103.5 201 -40.5 0 0"));
    stop("off-again", 3, () -> write(mc, settings, null, "shaderPack=\n"));
  }

  /** Where a button, slider or row with this text is, or null. */
  @Unique
  private static double[] find(ContainerEventHandler in, String text) {
    for (var child : in.children()) {
      if (child instanceof AbstractWidget w && w.getMessage().getString().startsWith(text)
          || child instanceof ObjectSelectionList.Entry<?> e && e.getNarration().getString().contains(text)) {
        var at = child.getRectangle();
        return new double[] {at.left() + at.width() / 2.0, at.top() + at.height() / 2.0};
      }
      if (child instanceof ContainerEventHandler more) {
        var at = find(more, text);
        if (at != null) return at;
      }
    }
    return null;
  }

  /** Clicks on something with this text, as the mouse would. */
  @Unique
  private void click(Minecraft mc, String text) {
    var at = find(mc.gui.screen(), text);
    if (at == null) {
      System.out.println("TOUR cannot find " + text);
      return;
    }
    // Widgets take no clicks before the mouse has moved, and here it never does.
    mc.setLastInputType(InputType.MOUSE);
    var event = new MouseButtonEvent(at[0], at[1], new MouseButtonInfo(1, 0));
    mc.gui.screen().mouseClicked(event, false);
    mc.gui.screen().mouseReleased(event);
  }

  /** The same screens without a world. A first run finds no packs yet. */
  @Unique
  private void titled(Minecraft mc) {
    if (early == 0 && (!(mc.gui.screen() instanceof TitleScreen) || mc.gui.overlay() != null)) return;
    switch (++early) {
      case 1 -> {
        mc.gui.setScreen(new OptionsScreen(mc.gui.screen(), mc.options));
        click(mc, "Shader Packs");
      }
      case 20 -> click(mc, "settings");
      case 30 -> click(mc, "Pack Settings");
      case 60, 80 -> {
        var name = early == 60 ? "title-menu.png" : "title-packs.png";
        Screenshot.grab(mc.gameDirectory, name, mc.gameRenderer.mainRenderTarget(), 1, message -> {});
        click(mc, "Done");
      }
      case 85 -> click(mc, "Done");
      default -> {}
    }
  }

  /** Picks a pack and changes its settings with clicks alone. */
  @Unique
  private void menu(Minecraft mc) {
    packs(mc);
    stops.subList(1, stops.size()).clear();
    var player = mc.gameDirectory.toPath().resolve("shaderpacks/settings.txt");
    stop("options", 2, () -> {
      try {
        Files.deleteIfExists(player);
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
      mc.gui.setScreen(new OptionsScreen(new PauseScreen(true), mc.options));
    });
    stop("packs", 1, () -> click(mc, "Shader Packs"));
    stop("picked", 5, () -> click(mc, "settings"));
    stop("menu", 3, () -> click(mc, "Pack Settings"));
    stop("changed", 1, () -> click(mc, "WARM"));
    stop("slid", 1, () -> click(mc, "VIEW"));
    stop("applied", 4, () -> click(mc, "Apply"));
    stop("world", 2, () -> mc.gui.setScreen(null));
    stop("again", 3, () -> {
      mc.gui.setScreen(new OptionsScreen(new PauseScreen(true), mc.options));
      click(mc, "Shader Packs");
      click(mc, "Pack Settings");
    });
    stop("profile", 1, () -> click(mc, "Profile"));
    stop("reset", 1, () -> click(mc, "Reset All"));
    stop("done", 4, () -> click(mc, "Done"));
    stop("broken", 4, () -> {
      write(mc, "shaderpacks/tiny/shaders/final.fsh", "outColor0 = color;", "outColor0 = colour;");
      click(mc, "tiny");
    });
    stop("off-again", 4, () -> click(mc, "Off"));
    stop("small", 2, () -> mc.getWindow().setWindowed(640, 480));
    stop("small-on", 3, () -> click(mc, "settings"));
    stop("small-menu", 2, () -> click(mc, "Pack Settings"));
    stop("wide-menu", 2, () -> mc.getWindow().setWindowed(1100, 700));
    // A folder where the new file should go keeps it from being saved. Done stays once to say so.
    var blocked = player.resolveSibling("settings.txt.new");
    stop("blocked", 2, () -> {
      try {
        Files.createDirectories(blocked);
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
      click(mc, "WARM");
      click(mc, "Done");
    });
    stop("back", 2, () -> {
      click(mc, "Done");
      blocked.toFile().delete();
    });
  }

  /** Draws the world through a pack that shows one of its buffers at a time. */
  @Unique
  private void world(Minecraft mc) {
    var settings = "config/pearl.properties";
    var shaders = "shaderpacks/world/shaders/";
    packs(mc);
    // Only its first stop is needed here: it copies the packs and freezes the scene.
    stops.subList(1, stops.size()).clear();
    stop(
        "scene",
        7,
        () ->
            send(
                "tick unfreeze",
                "gamerule minecraft:spawn_mobs false",
                "summon minecraft:sheep 100 201 -34 {NoAI:1b}",
                "summon minecraft:villager 103 201 -33 {NoAI:1b}",
                "summon minecraft:zombie 105 201 -35 {NoAI:1b,Silent:1b,equipment:{head:{id:\"minecraft:diamond_helmet\"},mainhand:{id:\"minecraft:diamond_sword\"}}}",
                "summon minecraft:armor_stand 107 201 -34 {equipment:{chest:{id:\"minecraft:diamond_chestplate\",components:{\"minecraft:enchantments\":{\"minecraft:protection\":4}}}}}",
                "summon minecraft:spider 110 201 -32 {NoAI:1b,Silent:1b}",
                "fill 99 200 -40 101 200 -38 minecraft:water",
                "setblock 102 201 -37 minecraft:oak_leaves",
                "setblock 104 201 -37 minecraft:short_grass",
                "setblock 98 201 -36 minecraft:chest",
                "setblock 106 201 -37 minecraft:slime_block",
                "setblock 108 201 -37 minecraft:torch",
                "item replace entity @s weapon.mainhand with minecraft:diamond_pickaxe[minecraft:enchantments={\"minecraft:efficiency\":5}]",
                "tp @s 103.5 201 -42.5 0 15"));
    stop("vanilla", 5, () -> send("tick freeze"));
    stop("color", 6, () -> write(mc, settings, null, "shaderPack=world\n"));
    if (System.getProperty("pearl.tour").equals("world2")) {
      worldChanges(mc, settings, shaders);
      return;
    }
    var views = List.of("color", "normals", "light", "water", "tangents");
    for (int i = 1; i < views.size(); i++) {
      int view = i;
      stop(views.get(i), 5, () -> view(mc, view - 1, view));
    }
    stop("color-again", 5, () -> view(mc, 4, 0));
    // Time stands still, so the red flash stays for the picture.
    stop(
        "hurt",
        2,
        () -> send("damage @e[type=minecraft:villager,limit=1] 1 minecraft:generic"));
    stop(
        "names",
        2,
        () ->
            send(
                "summon minecraft:pig 107.5 201 -28 {NoAI:1b,Silent:1b,CustomNameVisible:1b,CustomName:\"Behind\"}",
                "effect give @e[type=minecraft:sheep] minecraft:glowing 60 0 true"));
    stop("names-off", 3, () -> write(mc, settings, null, "shaderPack=\n"));
    stop("names-on", 3, () -> write(mc, settings, null, "shaderPack=world\n"));
    // The dragon falls apart while it dies.
    stop("dragon", 3, () -> send(
        "tick unfreeze", "summon minecraft:ender_dragon 103.5 212 5 {DragonDeathTime:90,Health:0f}",
        "tp @s 103.5 201 -42.5 0 0"));
    stop("dragon-on", 2, () -> send("tick freeze"));
    stop("dragon-off", 3, () -> write(mc, settings, null, "shaderPack=\n"));
  }

  /** Edits, reloads and other places, to run next to the first half. */
  @Unique
  private void worldChanges(Minecraft mc, String settings, String shaders) {
    stop(
        "broken",
        4,
        () -> write(mc, shaders + "gbuffers_water.fsh", "vec4 behind", "vec3 behind"));
    stop(
        "repaired",
        5,
        () -> write(mc, shaders + "gbuffers_water.fsh", "vec3 behind", "vec4 behind"));
    stop("resources", 7, () -> {
      send("tick unfreeze");
      mc.reloadResourcePacks();
    });
    stop("resize", 3, () -> mc.getWindow().setWindowed(1000, 640));
    stop("third-person", 3, () -> mc.options.setCameraType(CameraType.THIRD_PERSON_BACK));
    stop("rain", 6, () -> {
      mc.options.setCameraType(CameraType.FIRST_PERSON);
      send("weather thunder");
    });
    stop("ocean", 8, () -> send("weather clear", "gamemode spectator", "tp @s 40 90 -36 90 30"));
    stop("ocean-off", 3, () -> write(mc, settings, null, "shaderPack=\n"));
    stop("nether-off", 9, () -> send("execute in minecraft:the_nether run tp @s 0.5 90 0.5 0 20"));
    stop("nether", 5, () -> write(mc, settings, null, "shaderPack=world\n"));
    stop("tiny", 4, () -> write(mc, settings, null, "shaderPack=tiny\n"));
  }

  @Unique
  private void view(Minecraft mc, int from, int to) {
    write(mc, "shaderpacks/world/shaders/lib/settings.glsl", "VIEW " + from, "VIEW " + to);
  }

  /** Shadows through the day, their maps, and things that cast them unseen. */
  @Unique
  private void shadows(Minecraft mc) {
    var settings = "config/pearl.properties";
    var view = "shaderpacks/shadow/shaders/lib/settings.glsl";
    var spot = "tp @s 103.5 203 -44.5 0 20";
    packs(mc);
    stops.subList(1, stops.size()).clear();
    stop("scene", 6, () -> send(
        "tick unfreeze", "gamerule minecraft:spawn_mobs false",
        "summon minecraft:sheep 100 201 -34 {NoAI:1b}",
        "summon minecraft:villager 103 201 -33 {NoAI:1b}",
        "summon minecraft:armor_stand 107 201 -34 {equipment:{chest:{id:\"minecraft:diamond_chestplate\"}}}",
        "setblock 102 201 -37 minecraft:oak_leaves", "setblock 104 201 -37 minecraft:short_grass",
        "setblock 98 201 -36 minecraft:chest", "setblock 108 201 -37 minecraft:torch",
        "fill 103 204 -38 105 204 -36 minecraft:lime_stained_glass", spot));
    if (System.getProperty("pearl.tour").equals("shadow2")) {
      shadowPlaces(mc, settings, view, spot);
      return;
    }
    stop("vanilla", 3, () -> send("tick freeze"));
    stop("noon", 5, () -> write(mc, settings, null, "shaderPack=shadow\n"));
    stop("map", 3, () -> write(mc, view, "VIEW 0", "VIEW 1"));
    stop("tint", 3, () -> write(mc, view, "VIEW 1", "VIEW 2"));
    stop("afterwards", 3, () -> write(mc, view, "VIEW 2", "VIEW 3"));
    stop("small", 3, () -> write(mc, view, "VIEW 3", "VIEW 4"));
    stop("afternoon", 3, () -> {
      write(mc, view, "VIEW 4", "VIEW 0");
      send("time set 10000");
    });
    stop("night", 3, () -> send("time set 16000"));
    stop("body", 2, () -> send("time set 2500", "tp @s 103.5 201 -42.5 90 45"));
    // The tower stands behind the camera, so only the shadow map asks for it.
    stop("unseen", 4, () -> send(
        "tp @s 112.5 202 -41 90 20", "time set 1800", "fill 145 200 -36 148 236 -24 minecraft:stone"));
    stop("sun", 2, () -> send("time set noon", "tp @s 103.5 201 -42.5 0 -75"));
  }

  /** Natural terrain, other dimensions and a pack that leaves shadows to the defaults. */
  @Unique
  private void shadowPlaces(Minecraft mc, String settings, String view, String spot) {
    stop("ground-off", 7, () -> send("time set 9000", "gamemode spectator", "tp @s 140 135 60 200 40"));
    stop("ground", 5, () -> write(mc, settings, null, "shaderPack=shadow\n"));
    stop("ground-map", 3, () -> write(mc, view, "VIEW 0", "VIEW 1"));
    stop("ground-afterwards", 3, () -> write(mc, view, "VIEW 1", "VIEW 3"));
    stop("nether", 7, () -> {
      write(mc, view, "VIEW 3", "VIEW 0");
      send("execute in minecraft:the_nether run tp @s 0.5 90 0.5 0 20");
    });
    stop("back", 4, () -> send("execute in minecraft:overworld run " + spot));
    // Two shadows of the same size, from 40 and 110 blocks up.
    stop("high", 6, () -> send(
        "gamerule minecraft:advance_time false", "time set 9000",
        "fill 66 240 -19 68 240 -17 minecraft:stone", "fill 16 310 21 18 310 23 minecraft:stone"));
    stop("resources", 6, () -> mc.reloadResourcePacks());
    // Terrain behind the camera is built a little every frame, so the map needs time to fill.
    stop("default", 9, () -> {
      var plain = mc.gameDirectory.toPath().resolve("shaderpacks/plain/shaders");
      plain.toFile().mkdirs();
      write(mc, "shaderpacks/plain/shaders/final.fsh", null, "uniform sampler2D shadowcolor0;\n"
          + "varying vec2 texcoord;\nvoid main() { gl_FragColor = texture2D(shadowcolor0, texcoord); }\n");
      write(mc, settings, null, "shaderPack=plain\n");
    });
    stop("off", 3, () -> write(mc, settings, null, "shaderPack=\n"));
  }

  /**
   * The same places with every pack that lies in the folder already. Bring them yourself.
   *
   * @param worlds rain, night, the Nether and the End instead of the view from far away
   */
  @Unique
  private void real(Minecraft mc, boolean worlds) {
    var settings = "config/pearl.properties";
    packs(mc);
    stops.subList(1, stops.size()).clear();
    var spot = "tp @s 103.5 201 -40.5 0 10";
    stop("scene", 7, () -> send(
        "gamerule minecraft:spawn_mobs false", "time set 3000",
        "fill 98 200 -37 101 200 -34 minecraft:water",
        "fill 107 201 -35 107 203 -32 minecraft:lime_stained_glass",
        "setblock 105 201 -36 minecraft:sea_lantern", "setblock 102 201 -35 minecraft:chest",
        "setblock 104 201 -34 minecraft:oak_leaves[persistent=true]",
        "summon minecraft:zombie 103 201 -33 {NoAI:1b,Silent:1b,equipment:{chest:{id:\"minecraft:diamond_chestplate\",components:{\"minecraft:enchantment_glint_override\":true}}}}",
        "summon minecraft:sheep 106 201 -34 {NoAI:1b,Silent:1b}",
        "item replace entity @s weapon.mainhand with minecraft:diamond_pickaxe[enchantment_glint_override=true]",
        spot));
    String[] all;
    try (var files = Files.list(mc.gameDirectory.toPath().resolve("shaderpacks"))) {
      all = files.map(p -> p.getFileName().toString()).filter(n -> n.endsWith(".zip")).sorted().toArray(String[]::new);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    for (var pack : all) {
      var name = pack.replaceAll("\\W", "_");
      stop(name, 10, () -> {
        write(mc, settings, null, "shaderPack=" + pack + "\n");
        send("gamemode creative", "execute in minecraft:overworld run " + spot);
        // The weather only turns while time runs, and each dimension has a clock of its own.
        if (worlds)
          send("tick unfreeze", "gamerule minecraft:advance_time false",
              "execute in minecraft:overworld run time set 3000", "weather thunder");
      });
      if (!worlds) {
        stop(name + "-far", 4, () -> send("gamemode spectator", "tp @s 60 160 60 100 15"));
        continue;
      }
      stop(name + "-night", 8, () -> send("weather clear", "execute in minecraft:overworld run time set 18000"));
      stop(name + "-nether", 8, () -> send("gamemode spectator", "execute in minecraft:the_nether run tp @s 0.5 90 0.5 0 20"));
      stop(name + "-end", 7, () -> send("execute in minecraft:the_end run tp @s 70 90 0 90 20"));
    }
    stop("off", 3, () -> write(mc, settings, null, "shaderPack=\n"));
  }

  /** One of everything that carries an id, drawn in the id's color. */
  @Unique
  private void ids(Minecraft mc) {
    var settings = "config/pearl.properties";
    var ids = "shaderpacks/ids/shaders/";
    packs(mc);
    stops.subList(1, stops.size()).clear();
    stop("scene", 7, () -> send(
        "tick unfreeze", "gamerule minecraft:spawn_mobs false",
        "summon minecraft:sheep 98 201 -34 {NoAI:1b,Silent:1b}",
        "summon minecraft:pig 100 201 -34 {NoAI:1b,Silent:1b}",
        "summon minecraft:villager 102 201 -34 {NoAI:1b,Silent:1b}",
        "summon minecraft:zombie 104 201 -34 {NoAI:1b,Silent:1b,equipment:{chest:{id:\"minecraft:diamond_chestplate\"},mainhand:{id:\"minecraft:diamond_sword\"},head:{id:\"minecraft:iron_helmet\"}}}",
        "summon minecraft:falling_block 106 201.5 -34 {NoGravity:1b,Time:1,BlockState:{id:\"minecraft:sand\"}}",
        "summon minecraft:falling_block 107.5 201.5 -34 {NoGravity:1b,Time:1,BlockState:{id:\"minecraft:gold_block\"}}",
        "summon minecraft:item 109 201.5 -36 {NoGravity:1b,PickupDelay:32767,Age:-32768,Item:{id:\"minecraft:diamond_sword\"}}",
        "setblock 99 201 -38 minecraft:chest", "setblock 101 201 -38 minecraft:sand",
        "setblock 102 201 -38 minecraft:dirt",
        "setblock 103 201 -38 minecraft:furnace[lit=true,facing=north]",
        "setblock 104 201 -38 minecraft:furnace[lit=true,facing=east]",
        "setblock 105 201 -38 minecraft:oak_slab[waterlogged=true]",
        "setblock 106 201 -38 minecraft:oak_leaves", "setblock 107 201 -38 minecraft:short_grass",
        "setblock 108 201 -38 minecraft:glowstone",
        "fill 100 200 -41 101 200 -40 minecraft:water",
        "item replace entity @s weapon.mainhand with minecraft:diamond_sword",
        "item replace entity @s weapon.offhand with minecraft:torch",
        "tp @s 103.5 202 -43.5 0 20"));
    stop("vanilla", 3, () -> send("tick freeze"));
    stop("ids", 5, () -> write(mc, settings, null, "shaderPack=ids\n"));
    stop("center", 3, () -> write(mc, ids + "lib/settings.glsl", "VIEW 0", "VIEW 1"));
    stop("shadow", 3, () -> write(mc, ids + "lib/settings.glsl", "VIEW 1", "VIEW 2"));
    stop("held", 3, () -> write(mc, ids + "lib/settings.glsl", "VIEW 2", "VIEW 3"));
    // Stone turns white although no terrain is built again.
    stop("edited", 4, () -> {
      write(mc, ids + "lib/settings.glsl", "VIEW 3", "VIEW 0");
      write(mc, ids + "block.properties", "block.1 = stone", "block.7 = stone");
    });
    stop("broken", 3, () -> write(mc, ids + "block.properties", "#ifdef MC_VERSION", "#if MC_VERSION +"));
    stop("repaired", 4, () -> {
      write(mc, ids + "block.properties", "#if MC_VERSION +", "#ifdef MC_VERSION");
      write(mc, ids + "block.properties", "block.7 = stone minecraft", "block.1 = stone minecraft");
    });
    stop("resources", 6, () -> mc.reloadResourcePacks());
    stop("third-person", 3, () -> mc.options.setCameraType(CameraType.THIRD_PERSON_BACK));
    // Sand pushed by a piston is a block entity that draws a moving block.
    stop("piston", 1, () -> {
      mc.options.setCameraType(CameraType.FIRST_PERSON);
      send("setblock 103 203 -36 minecraft:piston[facing=east]", "setblock 104 203 -36 minecraft:sand",
          "setblock 102 203 -36 minecraft:redstone_block", "tick step 2");
    });
    stop("ground", 7, () -> send("tick unfreeze", "gamemode spectator", "tp @s 140 135 60 200 40"));
    stop("off", 3, () -> write(mc, settings, null, "shaderPack=\n"));
  }

  /** Everything a pack's options and shaders.properties change, and one set of shaders per place. */
  @Unique
  private void settings(Minecraft mc) {
    var chosen = "config/pearl.properties";
    var player = "shaderpacks/settings.txt";
    var pack = "shaderpacks/settings/shaders/shaders.properties";
    var spot = "tp @s 103.5 202 -43.5 0 20";
    packs(mc);
    stops.subList(1, stops.size()).clear();
    stop("scene", 7, () -> {
      write(mc, player, null, "");
      mc.options.cloudStatus().set(CloudStatus.FANCY);
      send(
          "tick unfreeze", "gamerule minecraft:spawn_mobs false",
          "summon minecraft:sheep 98 201 -34 {NoAI:1b,Silent:1b}",
          "summon minecraft:zombie 104 201 -34 {NoAI:1b,Silent:1b,equipment:{chest:{id:\"minecraft:diamond_chestplate\"}}}",
          "summon minecraft:falling_block 105.8 201.3 -40 {NoGravity:1b,Time:1,BlockState:{id:\"minecraft:gold_block\"}}",
          "fill 98 201 -38 100 203 -36 minecraft:white_concrete",
          "fill 102 201 -38 104 203 -38 minecraft:red_stained_glass",
          "fill 103 201 -36 105 203 -36 minecraft:lime_stained_glass",
          "setblock 107 201 -38 minecraft:oak_leaves", "setblock 108 201 -38 minecraft:short_grass",
          "setblock 109 201 -38 minecraft:chest",
          "fill 100 200 -41 101 200 -40 minecraft:water", spot);
    });
    if (System.getProperty("pearl.tour").equals("settings2")) {
      settingsPlaces(mc, chosen, pack, spot);
      return;
    }
    stop("vanilla", 3, () -> send("tick freeze"));
    stop("settings", 6, () -> write(mc, chosen, null, "shaderPack=settings\n"));
    stop("small", 3, () -> write(mc, player, null, "VIEW=1\n"));
    stop("layers", 3, () -> write(mc, player, null, "VIEW=2\n"));
    stop("corners", 3, () -> write(mc, player, null, "VIEW=3\nWARM=false\n"));
    stop("profile", 3, () -> write(mc, player, null, "profile=DRAWN\n"));
    stop("wrong", 3, () -> write(mc, player, null, "VIEW=7\nNOTHING=1\n"));
    stop("old-lighting", 3, () -> write(mc, pack, "separateAo = true", "oldLighting = true"));
    stop("alpha", 3, () -> {
      write(mc, pack, "oldLighting = true", "separateAo = true");
      write(mc, pack, "GREATER 0.5", "off");
    });
    stop("night", 3, () -> send("time set 18000"));
    stop("night-vignette", 3, () -> write(mc, pack, "vignette = false", "vignette = true"));
    var rules = "shaderpacks/shadow/shaders/shaders.properties";
    stop("shadows", 5, () -> {
      send("time set 3000", "tp @s 109.5 201 -42.5 60 35");
      write(mc, rules, null, "");
      write(mc, chosen, null, "shaderPack=shadow\n");
    });
    stop("shadows-few", 3, () -> write(mc, rules, null,
        "shadowTranslucent=false\nshadowEntities=false\nshadowBlockEntities=false\n"));
    stop("shadows-player", 3, () -> write(mc, rules, null,
        "shadowTerrain=false\nshadowEntities=false\nshadowPlayer=true\n"));
  }

  /** The sky, being under water and other dimensions, to run next to the first half. */
  @Unique
  private void settingsPlaces(Minecraft mc, String chosen, String pack, String spot) {
    stop("sky", 6, () -> {
      write(mc, chosen, null, "shaderPack=settings\n");
      send("tick freeze", "time set 1500", "gamemode spectator", "tp @s 103.5 150 -42.5 -90 -20");
    });
    stop("sky-shown", 3, () -> {
      write(mc, pack, "sun = false", "sun = true");
      write(mc, pack, "clouds = off", "clouds = fast");
    });
    stop("sky-plain", 3, () -> write(mc, pack, "sun = true", "sky = false"));
    stop("sky-off", 3, () -> write(mc, chosen, null, "shaderPack=\n"));
    stop("wet-off", 5, () -> send("gamemode creative", "fill 101 201 -44 105 206 -40 minecraft:water", "tp @s 103.5 202 -42.5 0 0"));
    stop("wet", 4, () -> write(mc, chosen, null, "shaderPack=settings\n"));
    stop("wet-plain", 3, () -> write(mc, pack, "sky = false", "underwaterOverlay = false"));
    stop("nether", 7, () -> send("tick unfreeze", "gamemode spectator",
        "execute in minecraft:the_nether run tp @s 0.5 90 0.5 0 20"));
    stop("end", 7, () -> send("execute in minecraft:the_end run tp @s 70 90 0 90 20"));
    stop("back", 5, () -> send("execute in minecraft:overworld run " + spot));
    stop("off", 3, () -> write(mc, chosen, null, "shaderPack=\n"));
  }

  /** Lights the world after it is drawn, with the hand in it and water still to come. */
  @Unique
  private void deferred(Minecraft mc) {
    var chosen = "config/pearl.properties";
    var player = "shaderpacks/deferred.txt";
    var rules = "shaderpacks/deferred/shaders/shaders.properties";
    packs(mc);
    stops.subList(1, stops.size()).clear();
    stop("scene", 7, () -> {
      write(mc, player, null, "");
      write(mc, rules, null, "");
      send(
          "tick unfreeze", "gamerule minecraft:spawn_mobs false", "time set 3000",
          "summon minecraft:sheep 98 201 -34 {NoAI:1b,Silent:1b}",
          "summon minecraft:slime 101 201 -34 {NoAI:1b,Silent:1b,Size:1}",
          "summon minecraft:zombie 104 201 -34 {NoAI:1b,Silent:1b,equipment:{chest:{id:\"minecraft:diamond_chestplate\"}}}",
          "fill 98 201 -38 100 203 -38 minecraft:lime_stained_glass",
          "setblock 107 201 -38 minecraft:oak_leaves", "setblock 108 201 -38 minecraft:short_grass",
          "setblock 109 201 -38 minecraft:chest", "setblock 102 201 -38 minecraft:glowstone",
          "fill 102 200 -42 105 200 -39 minecraft:water",
          "item replace entity @s weapon.mainhand with minecraft:diamond_pickaxe",
          "tp @s 103.5 202 -43.5 0 20");
    });
    if (System.getProperty("pearl.tour").equals("deferred2")) {
      deferredChanges(mc, chosen);
      return;
    }
    stop("particles", 1, () -> send(
        "particle minecraft:campfire_cosy_smoke 106 202.5 -39 0.4 0.4 0.1 0 30",
        "particle minecraft:block{block_state:\"minecraft:gold_block\"} 101 203 -39.5 0.4 0.4 0.1 0 60"));
    stop("vanilla", 3, () -> send("tick freeze"));
    stop("color", 6, () -> write(mc, chosen, null, "shaderPack=deferred\n"));
    var views = List.of("depth", "normals", "sizes", "before-water", "table");
    for (int i = 0; i < views.size(); i++) {
      int view = i + 1;
      stop(views.get(i), 3, () -> write(mc, player, null, "VIEW=" + view + "\n"));
    }
    stop("particles-before", 3, () -> {
      write(mc, player, null, "VIEW=4\n");
      write(mc, rules, null, "particles.ordering=before\n");
    });
    stop("glass", 3, () -> {
      write(mc, player, null, "");
      write(mc, rules, null, "");
      send("item replace entity @s weapon.mainhand with minecraft:red_stained_glass",
          "item replace entity @s weapon.offhand with minecraft:diamond_sword");
    });
    stop("glass-depth", 3, () -> write(mc, player, null, "VIEW=1\n"));
    stop("arm-depth", 3, () -> send("item replace entity @s weapon.mainhand with minecraft:air"));
    stop("arm", 3, () -> write(mc, player, null, ""));
    stop("arm-off", 3, () -> write(mc, chosen, null, "shaderPack=\n"));
  }

  /** The same pack while the window, the camera and the player change. */
  @Unique
  private void deferredChanges(Minecraft mc, String chosen) {
    stop("start", 5, () -> {
      send("tick freeze");
      write(mc, chosen, null, "shaderPack=deferred\n");
    });
    stop("resize", 3, () -> mc.getWindow().setWindowed(1000, 640));
    stop("third-person", 3, () -> mc.options.setCameraType(CameraType.THIRD_PERSON_BACK));
    // A pack without world shaders still gets its passes before water and the hand.
    var bare = "shaderpacks/bare/shaders/deferred.fsh";
    stop("bare", 4, () -> {
      mc.options.setCameraType(CameraType.FIRST_PERSON);
      try {
        Files.createDirectories(mc.gameDirectory.toPath().resolve(bare).getParent());
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
      write(mc, bare, null, """
          #version 120
          uniform sampler2D colortex0, depthtex0;
          varying vec2 texcoord;
          void main() {
            vec3 color = texture2D(colortex0, texcoord).rgb;
            float depth = texture2D(depthtex0, texcoord).r;
            if (depth < 1.0) color = depth < 0.56 ? color.gbr : 1.0 - color;
            gl_FragColor = vec4(color, 1.0);
          }
          """);
      write(mc, chosen, null, "shaderPack=bare\n");
    });
    stop("burning", 3, () -> {
      write(mc, chosen, null, "shaderPack=deferred\n");
      send("tick unfreeze", "gamemode survival", "effect give @s minecraft:resistance 60 4 true",
          "setblock 103 200 -44 minecraft:netherrack", "setblock 103 201 -44 minecraft:fire");
    });
    stop("burning-off", 3, () -> write(mc, chosen, null, "shaderPack=\n"));
    stop("under-water", 4, () -> {
      write(mc, chosen, null, "shaderPack=deferred\n");
      send("gamemode creative",
        "fill 101 202 -46 105 206 -41 minecraft:water", "tp @s 103.5 202 -43.5 0 10");
    });
    stop("nether", 7, () -> send("gamemode spectator",
        "execute in minecraft:the_nether run tp @s 0.5 90 0.5 0 20"));
    stop("off", 3, () -> write(mc, chosen, null, "shaderPack=\n"));
  }

  /** A pack's own pictures and calculated values, checked by its shaders and shown as bars. */
  @Unique
  private void values(Minecraft mc) {
    var chosen = "config/pearl.properties";
    var spot = "tp @s 103.5 202 -43.5 0 20";
    packs(mc);
    stops.subList(1, stops.size()).clear();
    stop("scene", 7, () -> send(
        "tick unfreeze", "gamerule minecraft:spawn_mobs false", "gamerule minecraft:advance_time false",
        "gamerule minecraft:advance_weather false",
        "summon minecraft:sheep 104 201 -34 {NoAI:1b,Silent:1b}",
        "summon minecraft:item 106 201.5 -38 {NoGravity:1b,PickupDelay:32767,Age:-32768,Item:{id:\"minecraft:diamond_sword\"}}",
        "summon minecraft:falling_block 108 201.5 -38 {NoGravity:1b,Time:1,BlockState:{id:\"minecraft:gold_block\"}}",
        "setblock 109 201 -38 minecraft:chest", "setblock 110 201 -38 minecraft:oak_leaves",
        "item replace entity @s weapon.mainhand with minecraft:diamond_pickaxe", spot));
    stop("on", 5, () -> write(mc, chosen, null, "shaderPack=values\n"));
    // Rain takes five seconds to start, and the ground half of the way in the ten after that.
    stop("rain", 15, () -> send("weather rain"));
    stop("rain-over", 8, () -> send("weather clear"));
    // Snow falls where it is cold.
    stop("snow", 5, () -> send("fillbiome 96 196 -48 112 212 -32 minecraft:snowy_plains"));
    stop("effects", 4, () -> send(
        "effect give @s minecraft:blindness 20 0 true", "effect give @s minecraft:night_vision 20 0 true",
        "effect give @s minecraft:darkness 20 0 true"));
    // Eyes get used to the dark, halfway in half a second.
    stop("dark", 1, () -> send("effect clear @s",
        "fill 101 201 -46 105 205 -41 minecraft:stone", "fill 102 202 -45 104 204 -42 minecraft:air"));
    stop("dark-later", 4, () -> {});
    stop("third-person", 3, () -> {
      send("fill 101 201 -46 105 205 -41 minecraft:air");
      mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
    });
    stop("edited", 4, () -> {
      mc.options.setCameraType(CameraType.FIRST_PERSON);
      write(mc, "shaderpacks/values/shaders/shaders.properties", "uniform.vec2.pair", "uniform.vec2.pear");
    });
    stop("resources", 6, () -> {
      write(mc, "shaderpacks/values/shaders/shaders.properties", "uniform.vec2.pear", "uniform.vec2.pair");
      mc.reloadResourcePacks();
    });
    stop("resize", 3, () -> mc.getWindow().setWindowed(1000, 640));
    stop("nether", 8, () -> send("gamemode spectator",
        "execute in minecraft:the_nether run tp @s 0.5 90 0.5 0 20"));
    stop("end", 8, () -> send("execute in minecraft:the_end run tp @s 70 90 0 90 20"));
    stop("off", 3, () -> write(mc, chosen, null, "shaderPack=\n"));
  }

  /** Colored light that spreads from block to block, in images of the pack's own. */
  @Unique
  private void lights(Minecraft mc) {
    var chosen = "config/pearl.properties";
    var player = "shaderpacks/lights.txt";
    var spot = "tp @s 103.5 202 -40.5 0 12";
    // A dark white room. Each lamp has a bay of its own, between short walls.
    var room = new ArrayList<String>(List.of("tick unfreeze", "gamerule minecraft:spawn_mobs false",
        "gamerule minecraft:advance_time false", "gamemode spectator", spot,
        "fill 90 199 -46 116 207 -20 minecraft:white_concrete hollow"));
    var lamps = List.of("torch", "soul_torch", "redstone_torch", "sea_lantern", "glowstone",
        "crying_obsidian", "ochre_froglight", "verdant_froglight");
    for (int i = 0; i < lamps.size(); i++) {
      int x = 92 + i * 3;
      room.add("fill " + (x + 2) + " 200 -30 " + (x + 2) + " 203 -24 minecraft:white_concrete");
      room.add("setblock " + x + " 200 -28 minecraft:" + lamps.get(i));
    }
    packs(mc);
    stops.subList(1, stops.size()).clear();
    stop("room", 7, () -> {
      write(mc, player, null, "");
      send(room.toArray(new String[0]));
    });
    stop("on", 5, () -> write(mc, chosen, null, "shaderPack=lights\n"));
    stop("glass", 4, () -> send("setblock 103 200 -34 minecraft:glowstone",
        "fill 102 200 -35 104 202 -33 minecraft:red_stained_glass outline",
        "setblock 97 200 -35 minecraft:lava"));
    stop("walk", 3, () -> send("tp @s 100.5 202 -38.5 20 14"));
    // The light reaches 16 blocks from the camera, then 64.
    stop("near", 4, () -> write(mc, player, null, "SIZE=32\n"));
    stop("far", 5, () -> write(mc, player, null, "SIZE=128\n"));
    stop("dark", 4, () -> send("fill 92 200 -28 113 200 -28 minecraft:air",
        "setblock 103 200 -34 minecraft:air", "setblock 97 200 -35 minecraft:air"));
    stop("night", 5, () -> send("time set midnight",
        "fill 90 200 -46 116 207 -20 minecraft:air", "setblock 98 200 -32 minecraft:soul_campfire",
        "setblock 102 200 -32 minecraft:campfire", "setblock 106 200 -32 minecraft:redstone_torch",
        "setblock 110 200 -32 minecraft:sea_lantern", spot));
    stop("resources", 6, () -> mc.reloadResourcePacks());
    // The corner stays green only if the pack's setup keeps up with this.
    stop("resize", 3, () -> mc.getWindow().setWindowed(1000, 640));
    stop("nether", 7, () -> send("execute in minecraft:the_nether run tp @s 0.5 90 0.5 0 20"));
    stop("back", 5, () -> send("execute in minecraft:overworld run " + spot));
    stop("off", 3, () -> write(mc, chosen, null, "shaderPack=\n"));
  }

  @Inject(method = "tick", at = @At("TAIL"))
  private void tour(CallbackInfo ci) {
    var mc = (Minecraft) (Object) this;
    if (tourId == null && System.getProperty("pearl.tour").equals("menu") && early < 90) {
      titled(mc);
      return;
    }
    if (tourId == null) {
      if (!(mc.gui.screen() instanceof TitleScreen title) || mc.gui.overlay() != null) return;
      tourId = "Tour-" + UUID.randomUUID();
      mc.options.tutorialStep = net.minecraft.client.tutorial.TutorialSteps.NONE;
      mc.options.pauseOnLostFocus = false;
      mc.createWorldOpenFlows()
          .createFreshLevel(
              tourId,
              new LevelSettings(
                  tourId,
                  GameType.CREATIVE,
                  LevelSettings.DifficultySettings.DEFAULT,
                  true,
                  WorldDataConfiguration.DEFAULT),
              new WorldOptions(12345L, true, false),
              WorldPresets::createNormalWorldDimensions,
              title);
      return;
    }
    if (toured || mc.player == null || mc.getSingleplayerServer() == null) return;
    // Never send commands to any world but the one created above.
    if (!mc.getSingleplayerServer()
        .getWorldPath(LevelResource.ROOT)
        .normalize()
        .getFileName()
        .toString()
        .equals(tourId)) return;
    long now = System.currentTimeMillis();
    if (stop < 0) {
      if (mc.gui.screen() != null) return;
      if (System.getProperty("pearl.tour", "").equals("packs")) packs(mc);
      else if (System.getProperty("pearl.tour", "").startsWith("world")) world(mc);
      else if (System.getProperty("pearl.tour", "").startsWith("shadow")) shadows(mc);
      else if (System.getProperty("pearl.tour", "").equals("ids")) ids(mc);
      else if (System.getProperty("pearl.tour", "").startsWith("real")) real(mc, System.getProperty("pearl.tour").equals("real2"));
      else if (System.getProperty("pearl.tour", "").startsWith("deferred")) deferred(mc);
      else if (System.getProperty("pearl.tour", "").startsWith("settings")) settings(mc);
      else if (System.getProperty("pearl.tour", "").equals("values")) values(mc);
      else if (System.getProperty("pearl.tour", "").equals("lights")) lights(mc);
      else if (System.getProperty("pearl.tour", "").equals("menu")) menu(mc);
      else plan(mc);
    } else {
      if (now < due || mc.gui.overlay() != null) return;
      String name = String.format(Locale.ROOT, "%02d-%s.png", stop, stops.get(stop)[0]);
      Screenshot.grab(
          mc.gameDirectory, name, mc.gameRenderer.mainRenderTarget(), 1, message -> {});
    }
    if (++stop == stops.size()) {
      toured = true;
      System.out.println("TOUR complete stops=" + stops.size());
      mc.stop();
      return;
    }
    var next = stops.get(stop);
    System.out.println("TOUR " + next[0]);
    due = now + (Long) next[1];
    ((Runnable) next[2]).run();
  }
}
