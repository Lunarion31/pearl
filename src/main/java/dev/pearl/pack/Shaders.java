package dev.pearl.pack;

import com.mojang.blaze3d.pipeline.*;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.*;
import com.mojang.renderpearl.api.pipeline.*;
import dev.pearl.Warm;
import java.util.*;
import net.minecraft.client.*;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.OptionsRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.network.chat.Component;
import org.joml.*;

/** The shader pack in use. Called by the game renderer, always on the render thread. */
public final class Shaders {
  private static final int LINES = 6;
  // Packs that Metal remembers are ready sooner than this.
  private static final long PATIENCE = 2_000_000_000L;

  private static PackLoader loader;
  private static PackRenderer active;
  private static PackRenderer candidate;
  private static boolean trying;
  private static long since;
  // When the pack on its way was chosen, or 0. The player only hears of it if that is a while ago.
  private static long chosen;
  private static boolean announced;
  // Why the pack the player wants is not on, or null.
  private static String trouble;
  // Null while the game draws for itself.
  private static Place place;

  private static final Matrix4f drawn = new Matrix4f();

  private Shaders() {}

  /** Remembers the matrix the world is drawn with, including view bobbing. */
  public static void projection(Matrix4fc matrix) {
    drawn.set(matrix);
  }

  /** The game is about to draw the world. */
  public static void begin(RenderTarget main, LevelRenderState level, OptionsRenderState options) {
    place = null;
    if (!RenderSystem.getDevice().getDeviceInfo().backendName().equals("Metal")) return;
    if (loader == null) {
      var screen = main.getColorTexture().getFormat();
      loader =
          new PackLoader(
              Minecraft.getInstance().gameDirectory.toPath(),
              (pack, hurry, wanted, percent) ->
                  new Rehearsal(hurry, wanted, percent).run(pack, screen));
      loader.start();
    }
    var world = Minecraft.getInstance().level;
    if (world != null) loader.enter(world.dimension().identifier().toString());
    // Asked first, so a pack that is done in between is not missed.
    var loading = loader.loading();
    var result = loader.take();
    if (result != null) accept(result, main);
    progress(candidate == null ? loading : candidate.pack.name());
    trying = false;
    tryCandidate(
        () -> {
          trying = candidate.warm(main);
          if (trying) candidate.begin(main, level, drawn, true);
        });
    Tags.begin(active == null ? null : active.pack.ids(), active != null && active.movingBlocks);
    place = Place.SHADOW;
    if (active != null) active = attempt(active, () -> active.begin(main, level, drawn, false));
    place = null;
    wantTerrain();
    if (active == null) {
      Tags.begin(null, false);
      return;
    }
    var clouds = active.pack.rules().clouds();
    // A player without clouds keeps it that way.
    if (clouds != null && options.cloudStatus != CloudStatus.OFF)
      options.cloudStatus = CloudStatus.valueOf(clouds.toUpperCase(Locale.ROOT));
    // Both spread the world over buffers of the game's own, which a pack replaces.
    options.improvedTransparency = false;
    options.improvedFog = false;
    place = Place.WORLD;
  }

  /** Called for every render pass. Returns null for those that do not draw the world. */
  public static RenderPass open(CommandEncoder encoder, RenderPassDescriptor asked) {
    if (place == null || place == Place.SHADOW) return null;
    var layout = asked.layout();
    if (layout != RenderPassLayouts.COLOR_DEPTH && layout != RenderPassLayouts.COLOR_ONLY)
      return null;
    var main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
    if (asked.attachments().getFirst().textureView() != main.getColorTextureView()) return null;
    return active.open(encoder, asked, place);
  }

  /** Called for every pipeline. Returns null outside the pack's own world pass. */
  public static CompiledRenderPipeline pipeline(
      RenderPipeline asked, RenderPassLayout.Subpass subpass, PipelineCache resources) {
    if (place == null) return null;
    return active.pipeline(asked, place, subpass.renderPassLayout(), resources);
  }

  /** How far the pack leans the sun's path, in degrees. */
  public static float sunPath() {
    return place == Place.WORLD ? active.pack.light().sunPath() : 0;
  }

  /** Whether the pack asks the game to leave something out, by its name in shaders.properties. */
  public static boolean hides(String part) {
    return active != null && !active.pack.rules().on(part);
  }

  /** Whether the pack draws the sky below the horizon as well. */
  public static boolean wholeSky() {
    return place == Place.WORLD && active.wholeSky;
  }

  /** The game is about to draw the moon, or done with it. */
  public static void moon(boolean now) {
    if (place == Place.WORLD || place == Place.MOON) place = now ? Place.MOON : Place.WORLD;
  }

  /** Whether moving blocks go without the game's darker sides. */
  public static boolean plainSides() {
    return active != null && active.plainSides;
  }

  /** Terrain the pack's shadow map wants built, whether the camera sees it or not. */
  public static Iterable<RenderSection> casters() {
    // Sodium decides for itself what to build.
    if (active == null || Sodium.on) return List.of();
    var casters = active.casters();
    return () -> casters.stream().map(s -> ((GameTerrain.Section) s).section).iterator();
  }

  /** When the pack wants particles: before its deferred passes, after them, or mixed. */
  public static String particles() {
    return active == null ? "mixed" : active.particles;
  }

  /**
   * Whether mobs, blocks and text with see-through parts wait for the pack's deferred passes. Packs
   * with a gbuffers_entities_translucent or gbuffers_block_translucent count on that.
   */
  public static boolean separate() {
    return active != null && active.separate;
  }

  /** Whether the pack draws chests and the like itself. */
  static boolean drawsBlockEntities() {
    return active != null && active.blockEntities;
  }

  /** Whether the pack has deferred passes, which may paint over what lies on top of blocks. */
  public static boolean defers() {
    return active != null && active.defers;
  }

  /** Whether lines have to wait for the pack's deferred passes. Its own programs count on them. */
  public static boolean lateLines() {
    return active != null && active.lateLines;
  }

  /** Draws something now, or after the pack's deferred passes if it can wait. */
  public static void late(RenderPass pass, boolean wait, Runnable draw) {
    if (!wait || place != Place.WORLD || !active.late(pass, draw)) draw.run();
  }

  /** The world and its mobs are drawn, water is next. */
  public static void solidDone() {
    if (place == Place.WORLD)
      active.solidDone(
          Minecraft.getInstance().gameRenderer.mainRenderTarget(), Shaders::drawHand);
  }

  /** Draws the hands that hold something see-through, or the others, into the world. */
  private static void drawHand(Place hand) {
    var before = place;
    place = hand;
    try {
      var renderer = Minecraft.getInstance().gameRenderer;
      active.drawHand(
          hand, renderer.gameRenderState().levelRenderState, renderer.mainRenderTarget());
    } finally {
      place = before;
    }
  }

  /** Whether the hand is already in the world, so the game must not draw it over the top. */
  public static boolean handDrawn() {
    return place == Place.SCREEN;
  }

  /** What the game prepares the hand with. */
  public static FeatureRenderDispatcher features(FeatureRenderDispatcher usual) {
    return place == null ? usual : active.hands().features;
  }

  /** The world is drawn and its depth is still there. What covers the eyes is next. */
  public static void world(RenderTarget main) {
    if (active != null) active = attempt(active, () -> active.world(main, Shaders::drawHand));
    // Without a pack the game draws the hand later, so a new one does not see it yet.
    if (trying) tryCandidate(() -> candidate.world(main, hand -> {}));
    place = active == null ? null : Place.SCREEN;
  }

  /** The world is complete. The interface comes later, on top of the pack's output. */
  public static void render(RenderTarget main) {
    place = null;
    if (active != null)
      active = attempt(active, () -> active.render(main, main.getColorTextureView(), false));
    // The world is already drawn for the pack in use, so a new one takes over next frame.
    if (candidate == null || !trying) return;
    tryCandidate(() -> trial(main));
    if (candidate == null) return;
    if (active != null) active.close();
    active = candidate;
    candidate = null;
    Warm.forget();
    loader.on();
    wantTerrain();
    var pack = active.pack;
    if (announced) say("Shader pack " + pack.name() + " is on");
    log(
        "Shader pack " + pack.name() + " is on, "
            + (pack.setup().isEmpty() ? "" : String.join(", ", pack.setup()) + ", ")
            + "passes " + pack.passes().size()
            + (pack.world().programs().isEmpty()
                ? ""
                : ", world programs " + pack.world().names())
            + String.format(Locale.ROOT, ", ready in %.1f s", (System.nanoTime() - since) / 1e9));
    for (var note : pack.notes())
      // The player wrote that file and wants to know what is wrong with it.
      if (note.startsWith(pack.name() + ".txt")) tell(note);
      else log("  " + note);
  }

  /** Terrain starts over at the beginning of the next frame if this changes. */
  private static void wantTerrain() {
    Sodium.want(active != null && active.drawsTerrain);
    if (Tags.layers(active != null && active.drawsTerrain ? active.pack.ids().layers() : Map.of()))
      Minecraft.getInstance().levelExtractor.allChanged();
  }

  /** Metal compiles a new pack for up to half a minute, and nothing else shows that. */
  private static void progress(String name) {
    if (name == null) {
      chosen = 0;
      announced = false;
      return;
    }
    long now = System.nanoTime();
    if (chosen == 0) chosen = now;
    if (now - chosen < PATIENCE) return;
    announced = true;
    int percent = candidate == null ? loader.percent() : 100;
    say("Loading shader pack " + name + ", " + percent + " %");
  }

  public static final String NEEDS_METAL = "Shader packs need Pearl's Metal renderer";

  /** Without Metal the game draws with its own renderer, which knows nothing of packs. */
  public static boolean onMetal() {
    return RenderSystem.getDevice().getDeviceInfo().backendName().equals("Metal");
  }

  /** What the player's pack is doing, in a few words. */
  static String status() {
    if (!onMetal()) return NEEDS_METAL;
    if (Minecraft.getInstance().level == null) return "Packs start when you enter a world";
    var loading =
        candidate != null ? candidate.pack.name() : loader == null ? null : loader.loading();
    if (loading != null)
      return "Loading " + loading + ", " + (candidate == null ? loader.percent() : 100) + " %";
    if (trouble != null) return trouble;
    return active == null ? "No shader pack is on" : active.pack.name() + " is on";
  }

  /** Whether that is bad news. */
  static boolean failed() {
    return trouble != null && Minecraft.getInstance().level != null;
  }

  /** The line above the hotbar, which goes away by itself. */
  private static void say(String message) {
    Minecraft.getInstance().gui.hud.setOverlayMessage(Component.literal(message), false);
  }

  private static void accept(PackLoader.Result result, RenderTarget main) {
    if (candidate != null) candidate.close();
    candidate = null;
    trouble = null;
    if (result.pack() == null) Warm.forget();
    if (result.pack() == null && result.error() == null) {
      if (!result.name().isEmpty())
        log("Shader pack " + result.name() + " has no shaders for this dimension");
      else if (active != null) log("Shader packs are off");
      if (active != null) active.close();
      active = null;
      return;
    }
    if (result.error() != null) {
      failed(result.name(), result.error());
      return;
    }
    try {
      candidate = new PackRenderer(result.pack(), main.getColorTexture().getFormat(), result.made());
      since = result.begun();
    } catch (PackException | RuntimeException e) {
      result.made().close();
      failed(result.name(), reason(e));
    }
  }

  /**
   * Metal compiles a pipeline on its first draw, so a new pack draws one frame out of sight. The
   * pack in use stays until that works.
   */
  private static void trial(RenderTarget main) {
    var device = RenderSystem.getDevice();
    var color = main.getColorTexture();
    try (var texture =
            device.createTexture(
                "Shader pack trial", color.usage(), color.getFormat(), main.width, main.height, 1, 1);
        var view = device.createTextureView(texture)) {
      candidate.render(main, view, true);
    }
  }

  private interface Work {
    void run() throws PackException;
  }

  /** Runs one step of a new pack. A failure drops it and leaves the pack in use alone. */
  private static void tryCandidate(Work work) {
    if (candidate == null) return;
    try {
      work.run();
    } catch (PackException | RuntimeException e) {
      var name = candidate.pack.name();
      candidate.close();
      candidate = null;
      trying = false;
      failed(name, reason(e));
    }
  }

  private static PackRenderer attempt(PackRenderer renderer, Runnable work) {
    try {
      work.run();
      return renderer;
    } catch (RuntimeException e) {
      var name = renderer.pack.name();
      renderer.close();
      trouble = name + " stopped: " + reason(e).lines().findFirst().orElse("");
      tell("Shader pack " + name + " stopped: " + reason(e));
      return null;
    }
  }

  private static void failed(String name, String reason) {
    Warm.forget();
    trouble = name + " did not load: " + reason.lines().findFirst().orElse("");
    var kept =
        active == null
            ? "No pack is on."
            : active.pack.name().equals(name)
                ? "Still using its last working version."
                : "Still using " + active.pack.name() + ".";
    tell("Shader pack " + name + " did not load. " + kept + "\n" + reason);
  }

  static String reason(Throwable e) {
    var cause = e.getCause() == null || e instanceof PackException ? e : e.getCause();
    return cause.getMessage() == null ? cause.toString() : cause.getMessage();
  }

  private static void log(String message) {
    System.out.println("Pearl: " + message);
  }

  private static void tell(String message) {
    log(message);
    Minecraft.getInstance().gui.hud.getChat()
        .addClientSystemMessage(Component.literal("[Pearl] " + brief(message)));
  }

  /** The chat has no room for a whole shader, and the log has it anyway. */
  static String brief(String message) {
    var lines = message.split("\n", LINES + 1);
    return lines.length <= LINES
        ? message
        : String.join("\n", Arrays.asList(lines).subList(0, LINES)) + "\nThe log has more.";
  }
}
