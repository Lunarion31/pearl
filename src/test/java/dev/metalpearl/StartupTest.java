package dev.metalpearl;

import static org.lwjgl.util.shaderc.Shaderc.*;

import com.mojang.renderpearl.api.device.BackendCreationException;
import java.nio.file.*;
import java.util.*;

/** Injects startup damage and failures. Run with ./gradlew startupTest. */
public final class StartupTest {
  private static final byte[] LIBRARY = {1, 2, 3, 4};
  private static final String DIGEST = Startup.sha256(LIBRARY);

  public static void main(String[] args) throws Exception {
    healthyLaunchChangesNothing();
    damagedLibraryIsReplacedOnce();
    damagedJarIsRefused();
    failedLaunchesStopOnceThenRetry();
    shownFrameOrNewLibraryClearsFailures();
    unwritableJournalDoesNotStopTheGame();
    check(Startup.unimplemented(ArrayList.class).isEmpty(), "complete class");
    check(!Startup.unimplemented(AbstractList.class).isEmpty(), "incomplete class");
    pushConstantsKeepTheirSlot();
    System.out.println("Startup tests passed");
  }

  private static void healthyLaunchChangesNothing() throws Exception {
    var dir = Files.createTempDirectory("startup");
    var file = new Startup(dir).library(LIBRARY, DIGEST);
    var time = Files.getLastModifiedTime(file);
    Thread.sleep(20);
    check(new Startup(dir).library(LIBRARY, DIGEST).equals(file), "same file");
    check(Files.getLastModifiedTime(file).equals(time), "untouched file");
    check(!Files.exists(dir.resolve("startup.log")), "no repair recorded");
  }

  private static void damagedLibraryIsReplacedOnce() throws Exception {
    var dir = Files.createTempDirectory("startup");
    var file = new Startup(dir).library(LIBRARY, DIGEST);
    Files.write(file, new byte[] {1, 2});
    new Startup(dir).library(LIBRARY, DIGEST);
    new Startup(dir).library(LIBRARY, DIGEST);
    check(Arrays.equals(Files.readAllBytes(file), LIBRARY), "restored contents");
    var log = Files.readAllLines(dir.resolve("startup.log"));
    check(log.size() == 1 && log.getFirst().contains("REPAIRED"), "one repair recorded");
    try (var files = Files.list(file.getParent())) {
      check(files.count() == 1, "no temporary files left");
    }
  }

  private static void damagedJarIsRefused() throws Exception {
    var dir = Files.createTempDirectory("startup");
    refused(() -> new Startup(dir).library(new byte[] {9}, DIGEST));
    check(!Files.exists(dir.resolve("native")), "nothing extracted");
  }

  private static void failedLaunchesStopOnceThenRetry() throws Exception {
    var dir = Files.createTempDirectory("startup");
    for (int i = 0; i < Startup.MAX_FAILED_LAUNCHES; i++) new Startup(dir).begin(DIGEST);
    refused(() -> new Startup(dir).begin(DIGEST));
    new Startup(dir).begin(DIGEST);
  }

  private static void shownFrameOrNewLibraryClearsFailures() throws Exception {
    var dir = Files.createTempDirectory("startup");
    for (int i = 0; i < 10; i++) {
      var launch = new Startup(dir);
      launch.begin(DIGEST);
      if (i % 2 == 1) launch.record(Startup.Stage.FIRST_FRAME, "");
    }
    for (int i = 0; i < 2; i++) new Startup(dir).begin(DIGEST);
    var other = Startup.sha256(new byte[] {5});
    new Startup(dir).begin(other);
    var lines = Files.readAllLines(dir.resolve("startup.log"));
    check(Startup.failedLaunches(lines, other.substring(0, 12)) == 1, "fresh count");
  }

  private static void unwritableJournalDoesNotStopTheGame() throws Exception {
    new Startup(Files.createTempFile("startup", "")).begin(DIGEST);
  }

  private interface Action {
    void run() throws Exception;
  }

  private static void refused(Action action) throws Exception {
    try {
      action.run();
    } catch (BackendCreationException expected) {
      return;
    }
    throw new AssertionError("expected a refusal");
  }

  /** The encoder hands the values over in that slot, whatever the shader's own uniforms use. */
  private static void pushConstantsKeepTheirSlot() {
    var source =
        """
        #version 450
        layout(push_constant) uniform Values { vec3 offset; uint region; };
        layout(std140, set = 0, binding = 3) uniform Globals { mat4 view; };
        layout(location = 0) in vec3 position;
        void main() { gl_Position = view * vec4(position + offset, float(region)); }
        """;
    long compiler = shaderc_compiler_initialize();
    long options = shaderc_compile_options_initialize();
    long result =
        shaderc_compile_into_spv(
            compiler, source, shaderc_glsl_vertex_shader, "push.vsh", "main", options);
    try {
      check(
          shaderc_result_get_compilation_status(result) == shaderc_compilation_status_success,
          "test shader: " + shaderc_result_get_error_message(result));
      var metal = Pipeline.translate(shaderc_result_get_bytes(result), "main", Pipeline.VERTEX);
      check(metal.contains("[[buffer(" + Pipeline.PUSH_CONSTANTS + ")]]"), "push constants " + metal);
      check(metal.contains("[[buffer(3)]]"), "uniform buffer " + metal);
    } finally {
      shaderc_result_release(result);
      shaderc_compile_options_release(options);
      shaderc_compiler_release(compiler);
    }
  }

  private static void check(boolean ok, String what) {
    if (!ok) throw new AssertionError(what);
  }
}
