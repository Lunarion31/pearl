package dev.metalpearl.mixin;

import java.nio.file.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class WorldSmoke {
  private String smokeId;
  private int elapsed;
  private long flightStart;
  private int reportAt;
  private boolean finished;
  private int flightFrames;
  private double lastX, lastZ, distance;
  private int stalledReports;

  @Inject(method = "renderFrame", at = @At("RETURN"))
  private void countFlightFrames(boolean tick, CallbackInfo ci) {
    if (flightStart != 0) flightFrames++;
  }

  @Inject(method = "tick", at = @At("TAIL"))
  private void smoke(CallbackInfo ci) {
    Minecraft mc = (Minecraft) (Object) this;
    if (smokeId == null
        && mc.gui.screen() instanceof TitleScreen title
        && mc.gui.overlay() == null) {

      mc.options.tutorialStep = net.minecraft.client.tutorial.TutorialSteps.NONE;
      smokeId = "MetalPearlSmoke-" + java.util.UUID.randomUUID();
      var flows = mc.createWorldOpenFlows();
      flows.createFreshLevel(
          smokeId,
          new LevelSettings(
              smokeId,
              GameType.CREATIVE,
              LevelSettings.DifficultySettings.DEFAULT,
              true,
              WorldDataConfiguration.DEFAULT),
          new WorldOptions(12345L, true, false),
          WorldPresets::createNormalWorldDimensions,
          title);
    }

    if (smokeId != null
        && mc.player != null
        && mc.getSingleplayerServer() != null
        && mc.gui.screen() == null) {
      var root =
          mc.getSingleplayerServer()
              .getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT);
      if (!root.normalize().getFileName().toString().equals(smokeId)) return;
      var connection = mc.player.connection;
      elapsed++;
      if (elapsed == 140) {
        for (String command :
            new String[] {
              "gamerule minecraft:send_command_feedback false",
              "time set noon",
              "fill 98 149 -38 108 149 -26 minecraft:oak_planks",
              "tp @s 103.5 150 -36.5 0 12",
              "setblock 103 150 -31 minecraft:campfire",
              "summon minecraft:cow 101.5 150 -32.5 {NoAI:1b,Rotation:[160f,0f]}",
              "summon minecraft:pig 105.5 150 -32.5 {NoAI:1b,Rotation:[200f,0f]}"
            }) connection.sendCommand(command);
      }
      if (elapsed == 560) connection.sendCommand("time set midnight");
      if (elapsed == 980) connection.sendCommand("time set noon");
      if (!Boolean.getBoolean("metalpearl.soak") || finished || elapsed < 260) return;
      // Fly before leaving the platform, or gravity drops the route into the hills.
      if (!mc.player.getAbilities().flying) {
        mc.player.getAbilities().flying = true;
        mc.player.onUpdateAbilities();
      }
      if (elapsed == 260) {
        mc.options.pauseOnLostFocus = false;
        connection.sendCommand("tp @s 103 260 -36 90 28");
      }
      if (elapsed < 280) return;
      if (flightStart == 0) {
        flightStart = System.nanoTime();
        lastX = mc.player.getX();
        lastZ = mc.player.getZ();
      }
      long seconds = (System.nanoTime() - flightStart) / 1_000_000_000L;
      if (seconds >= reportAt) {
        double moved = Math.hypot(mc.player.getX() - lastX, mc.player.getZ() - lastZ);
        distance += moved;
        // Creative flight covers about 100 blocks in ten seconds.
        if (reportAt > 0 && moved < 20) stalledReports++;
        lastX = mc.player.getX();
        lastZ = mc.player.getZ();
        // Minecraft's log only captures println. printf output is lost.
        System.out.println(
            String.format(
                java.util.Locale.ROOT,
                "FLIGHT seconds=%d frames=%d x=%.2f y=%.2f z=%.2f moved=%.1f chunks=%d flying=%b",
                seconds,
                flightFrames,
                mc.player.getX(),
                mc.player.getY(),
                mc.player.getZ(),
                moved,
                mc.level.getChunkSource().getLoadedChunksCount(),
                mc.player.getAbilities().flying));
        reportAt += 10;
      }
      if (seconds >= 180) {
        finished = true;
        mc.options.keyUp.setDown(false);
        System.out.println(
            String.format(
                java.util.Locale.ROOT,
                "FLIGHT %s distance=%.1f stalled_reports=%d",
                stalledReports == 0 ? "complete" : "FAILED",
                distance,
                stalledReports));
        mc.stop();
        return;
      }
      // Fly a U-shaped route through newly generated terrain.
      mc.player.setYRot(seconds < 70 ? 90f : seconds < 110 ? 0f : -90f);
      mc.player.setXRot(28f);
      mc.options.keyUp.setDown(true);
    }
  }
}
