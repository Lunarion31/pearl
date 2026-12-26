package dev.metalpearl.pack;

import com.mojang.renderpearl.api.GpuFormat;
import dev.metalpearl.Warm;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.*;

/**
 * Compiles all of a pack's shaders on helper threads. Metal remembers what it has compiled, even
 * after the game was closed, so the render thread later gets the same in a moment. Problems are
 * left for the render thread, which meets them again and tells the player.
 */
final class Rehearsal {
  interface Job {
    void run() throws PackException;
  }

  /**
   * What the renderer can go on with. It starts from nothing where this is null.
   *
   * @param shadow draws the shadow map
   */
  record Made(WorldPipelines world, WorldPipelines shadow) implements AutoCloseable {
    static final Made NOTHING = new Made(null, null);

    @Override
    public void close() {
      if (world != null) world.close();
      if (shadow != null) shadow.close();
    }
  }

  // Shaders take Metal about three times as long as putting them together.
  private static final int WEIGHT = 3;
  // Half of the cores are left to the game.
  private static final int MOST = Math.clamp(Runtime.getRuntime().availableProcessors() / 2, 1, 8);

  private final boolean hurry;
  private final BooleanSupplier wanted;
  private final IntConsumer percent;
  private final AtomicInteger done = new AtomicInteger();
  private int all;

  /**
   * @param hurry whether the player is waiting
   * @param wanted asked again and again, and everything stops if the answer is no
   * @param percent is told how much is done
   */
  Rehearsal(boolean hurry, BooleanSupplier wanted, IntConsumer percent) {
    this.hurry = hurry;
    this.wanted = wanted;
    this.percent = percent;
  }

  /**
   * Returns null if it was stopped.
   *
   * @param screen the format of what the final pass draws to
   */
  Made run(Pack pack, GpuFormat screen) {
    var worlds = new ArrayList<Pack.World>(List.of(pack.world()));
    if (pack.shadow() != null) worlds.add(pack.shadow().casters());
    var programs = new ArrayList<>(pack.passes());
    worlds.forEach(world -> programs.addAll(world.programs().values()));

    var shaders = new ArrayList<Job>();
    var vertex = new HashSet<ByteBuffer>();
    var fragment = new HashSet<ByteBuffer>();
    for (var program : programs) {
      if (program.compute() != null) {
        var size = program.compute().size();
        shaders.add(
            () ->
                Warm.rehearse(
                    program.fragment(), size.get(0), size.get(1), size.get(2),
                    program.compute().shared()));
        continue;
      }
      if (vertex.add(program.vertex()))
        shaders.add(() -> Warm.rehearse(program.vertex(), true));
      if (fragment.add(program.fragment()))
        shaders.add(() -> Warm.rehearse(program.fragment(), false));
    }

    var pipelines = new ArrayList<Job>();
    for (var program : pack.passes())
      if (program.compute() == null)
        pipelines.add(
            () -> {
              try (var pipeline = PackRenderer.pipeline(pack, program, screen)) {
                Warm.rehearse(pipeline);
              }
            });
    var made = Made.NOTHING;
    try {
      made = new Made(PackRenderer.world(pack), null);
      if (pack.shadow() != null) made = new Made(made.world, Shadows.pipelines(pack));
    } catch (RuntimeException e) {
      made.close();
      return Made.NOTHING;
    }
    pipelines.addAll(made.world.rehearsals());
    if (made.shadow != null) pipelines.addAll(made.shadow.rehearsals());
    all = shaders.size() * WEIGHT + pipelines.size();
    boolean finished = all(shaders, WEIGHT) && all(pipelines, 1);
    // Nobody draws with these soon.
    if (!hurry) Warm.forget();
    if (finished) return made;
    made.close();
    return null;
  }

  private boolean all(List<Job> jobs, int weight) {
    var names = Thread.ofPlatform().daemon().stackSize(PackLoader.STACK).name("Shader pack ", 0);
    var workers =
        Executors.newFixedThreadPool(hurry ? MOST : Math.min(MOST, 2), names.factory());
    for (var job : jobs)
      workers.execute(
          () -> {
            try {
              job.run();
            } catch (PackException | RuntimeException e) {
              // The render thread will say so.
            } finally {
              percent.accept(done.addAndGet(weight) * 100 / all);
            }
          });
    workers.shutdown();
    try {
      while (!workers.awaitTermination(250, TimeUnit.MILLISECONDS))
        if (!wanted.getAsBoolean()) {
          workers.shutdownNow();
          return false;
        }
      return true;
    } catch (InterruptedException e) {
      workers.shutdownNow();
      Thread.currentThread().interrupt();
      return false;
    }
  }
}
