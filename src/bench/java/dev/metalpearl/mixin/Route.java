package dev.metalpearl.mixin;

import java.io.*;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelResource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class Route {
  private String routeId;
  private long origin, previous;
  private int step = -1;
  private PrintWriter frames;
  private boolean done;

  @Inject(method = "tick", at = @At("TAIL"))
  private void routeTick(CallbackInfo ci) throws IOException {
    var mc = (Minecraft) (Object) this;
    if (routeId == null
        && mc.gui.screen() instanceof TitleScreen title
        && mc.gui.overlay() == null) {
      routeId = "Bench-" + UUID.randomUUID();
      mc.options.tutorialStep = net.minecraft.client.tutorial.TutorialSteps.NONE;
      mc.createWorldOpenFlows()
          .createFreshLevel(
              routeId,
              new LevelSettings(
                  routeId,
                  GameType.CREATIVE,
                  LevelSettings.DifficultySettings.DEFAULT,
                  true,
                  WorldDataConfiguration.DEFAULT),
              new WorldOptions(12345L, true, false),
              WorldPresets::createNormalWorldDimensions,
              title);
      return;
    }
    if (done
        || routeId == null
        || mc.player == null
        || mc.gui.screen() != null
        || mc.getSingleplayerServer() == null) return;
    if (!mc.getSingleplayerServer()
        .getWorldPath(LevelResource.ROOT)
        .normalize()
        .getFileName()
        .toString()
        .equals(routeId)) return;
    var c = mc.player.connection;
    if (origin == 0) {
      frames = new PrintWriter(new BufferedWriter(new FileWriter("frames.csv")));
      frames.println("elapsed_ns,interval_ns,x,y,z,chunks,width,height,focused");
      System.out.println(
          "ROUTE start "
              + System.getProperty("metalpearl.variant")
              + " distance="
              + mc.options.renderDistance().get()
              + " vsync="
              + mc.options.enableVsync().get());
      for (String cmd :
          new String[] {
            "gamerule minecraft:send_command_feedback false",
            "time set noon",
            "weather clear",
            "gamemode spectator",
            "tp @s 103 160 -36 90 30"
          }) c.sendCommand(cmd);
      origin = System.nanoTime();
    }
    long ms = (System.nanoTime() - origin) / 1000000;
    if (ms >= 100000) {
      done = true;
      frames.close();
      System.out.println("ROUTE complete");
      mc.stop();
      return;
    }
    if (ms >= 40000) {
      int target = (int) ((ms - 40000) / 2000);
      if (target > step) {
        step = target;
        c.sendCommand("tp @s " + (103 - 32 * (step + 1)) + " 160 -36 90 30");
        frames.flush();
      }
    }
  }

  @Inject(method = "renderFrame", at = @At("RETURN"))
  private void measure(boolean tick, CallbackInfo ci) {
    var mc = (Minecraft) (Object) this;
    if (done || origin == 0 || mc.player == null || mc.level == null) return;
    long now = System.nanoTime();
    if (previous != 0)
      frames.println(
          (now - origin)
              + ","
              + (now - previous)
              + ","
              + mc.player.getX()
              + ","
              + mc.player.getY()
              + ","
              + mc.player.getZ()
              + ","
              + mc.level.getChunkSource().getLoadedChunksCount()
              + ","
              + mc.getWindow().getWidth()
              + ","
              + mc.getWindow().getHeight()
              + ","
              + mc.isWindowActive());
    previous = now;
  }
}
