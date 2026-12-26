package dev.metalpearl.pack;

import static org.lwjgl.util.shaderc.Shaderc.*;

import java.nio.ByteBuffer;
import org.lwjgl.system.*;

/** Runs the bundled shaderc library. Errors keep the "name:line: message" form it reports. */
final class Glsl {
  private static final int VULKAN_1_2 = 1 << 22 | 2 << 12;

  private Glsl() {}

  static final class Failure extends Exception {
    Failure(String message) {
      super(message);
    }
  }

  static ByteBuffer compile(String name, String text, Stage.Role role) throws Failure {
    // LWJGL would copy a string to its stack, which is 64 KB. Real packs have longer shaders.
    var source = MemoryUtil.memUTF8(text, false);
    long compiler = shaderc_compiler_initialize();
    long options = shaderc_compile_options_initialize();
    long result = 0;
    int kind =
        switch (role) {
          case VERTEX -> shaderc_glsl_vertex_shader;
          // Metal has no geometry programs, see Mesh.
          case GEOMETRY -> shaderc_glsl_mesh_shader;
          case FRAGMENT -> shaderc_glsl_fragment_shader;
          case COMPUTE -> shaderc_glsl_compute_shader;
        };
    try (var stack = MemoryStack.stackPush()) {
      shaderc_compile_options_set_target_env(options, shaderc_target_env_vulkan, VULKAN_1_2);
      shaderc_compile_options_set_forced_version_profile(options, 450, shaderc_profile_core);
      shaderc_compile_options_set_suppress_warnings(options);
      // OpenGL drivers work out a function again for each call, so what is multiplied by a zero
      // from there is gone. This does the same, and Metal then takes half the time.
      shaderc_compile_options_set_optimization_level(
          options, shaderc_optimization_level_performance);
      result =
          shaderc_compile_into_spv(
              compiler, source, kind, stack.UTF8(name), stack.UTF8("main"), options);
      if (result == 0) throw new Failure("The shader compiler ran out of memory");
      if (shaderc_result_get_compilation_status(result) != shaderc_compilation_status_success)
        throw new Failure(shaderc_result_get_error_message(result));
      var bytes = shaderc_result_get_bytes(result);
      return Zeros.fold(bytes);
    } finally {
      if (result != 0) shaderc_result_release(result);
      shaderc_compile_options_release(options);
      shaderc_compiler_release(compiler);
      MemoryUtil.memFree(source);
    }
  }
}
