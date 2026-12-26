package dev.metalpearl;

import static dev.metalpearl.Metal.*;
import static org.lwjgl.sdl.SDLError.*;
import static org.lwjgl.sdl.SDLMetal.*;
import static org.lwjgl.sdl.SDLVideo.*;
import static org.lwjgl.util.spvc.Spvc.*;

import com.mojang.renderpearl.api.*;
import com.mojang.renderpearl.api.buffers.*;
import com.mojang.renderpearl.api.commands.*;
import com.mojang.renderpearl.api.device.*;
import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.renderpearl.api.textures.*;
import com.mojang.renderpearl.backend.api.*;
import java.nio.*;
import java.util.*;
import java.util.function.*;
import java.util.regex.Pattern;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.spvc.SpvcMslConstexprSampler;
import org.lwjgl.util.spvc.SpvcMslResourceBinding2;

final class Pipeline extends Resource implements BackendRenderPipeline {
  final CompiledRenderPipeline.CreateInfo info;

  private record Shader(ByteBuffer bytes, String entry, ShaderType type) {}

  final List<Shader> shaders;

  Pipeline(CompiledRenderPipeline.CreateInfo info) {
    this.info = info;
    shaders =
        info.shaders().stream()
            .map(s ->
                new Shader(
                    alloc(s.spv().remaining()).put(s.spv().duplicate()).flip(),
                    s.entryPoint(),
                    s.type()))
            .toList();
  }

  static void check(long c, int code) {
    if (code != 0)
      throw new IllegalStateException("SPIRV-Cross " + spvc_context_get_last_error_string(c));
  }

  // Metal's language is C++, where shaders may not use these as names. SPIRV-Cross only knows some.
  private static final Set<String> RESERVED =
      Set.of(
          ("alignas alignof and and_eq asm auto bitand bitor bool break case catch char char8_t"
                  + " char16_t char32_t class compl concept const consteval constexpr constinit"
                  + " const_cast continue decltype default delete do double dynamic_cast else enum"
                  + " explicit export extern false float for friend goto if inline int long mutable"
                  + " namespace new noexcept not not_eq nullptr operator or or_eq private protected"
                  + " public register reinterpret_cast requires return short signed sizeof static"
                  + " static_assert static_cast struct switch template this thread_local throw true"
                  + " try typedef typeid typename union unsigned using virtual void volatile wchar_t"
                  + " while xor xor_eq")
              .split(" "));

  private static final int SPIRV_HEADER = 5, OP_NAME = 5, OP_MEMBER_NAME = 6, OP_FUNCTION = 54;
  private static final int NOTHING = 1 << 16;

  /**
   * Forgets the names Metal cannot take. The code then goes by numbers there. Functions lose all of
   * theirs, because Metal has many of its own and would not know which one is meant.
   */
  static IntBuffer renamed(IntBuffer code) {
    var out = IntBuffer.allocate(code.remaining()).put(code.duplicate()).flip();
    var functions = new HashSet<Integer>();
    for (int at = SPIRV_HEADER; at + 2 < out.limit() && out.get(at) >>> 16 > 0; ) {
      if ((out.get(at) & 0xffff) == OP_FUNCTION) functions.add(out.get(at + 2));
      at += out.get(at) >>> 16;
    }
    for (int at = SPIRV_HEADER; at < out.limit(); ) {
      int count = out.get(at) >>> 16;
      int op = out.get(at) & 0xffff;
      // Broken code is for the translator to report.
      if (count == 0 || at + count > out.limit()) break;
      int text = op == OP_NAME ? 2 : op == OP_MEMBER_NAME ? 3 : count;
      if (text < count
          && (op == OP_NAME && functions.contains(out.get(at + 1))
              || RESERVED.contains(text(out, at + text, at + count))))
        for (int i = at; i < at + count; i++) out.put(i, NOTHING);
      at += count;
    }
    return out;
  }

  private static String text(IntBuffer code, int from, int to) {
    var out = new StringBuilder();
    for (int i = from * 4; i < to * 4; i++) {
      char c = (char) (code.get(i / 4) >>> i % 4 * 8 & 0xff);
      if (c == 0) break;
      out.append(c);
    }
    return out.toString();
  }

  // What SPIR-V calls the kinds of shaders.
  static final int VERTEX = 0, FRAGMENT = 4, COMPUTE = 5, MESH = 5365;

  private static final int ENTRY = 15;

  /** Whether a shader makes whole triangles, in the place of a vertex shader. */
  static boolean mesh(ByteBuffer code) {
    var words = code.duplicate().order(ByteOrder.nativeOrder()).asIntBuffer();
    for (int at = SPIRV_HEADER; at + 1 < words.limit(); at += words.get(at) >>> 16)
      if ((words.get(at) & 0xffff) == ENTRY) return words.get(at + 1) == MESH;
      else if (words.get(at) >>> 16 == 0) return false;
    return false;
  }

  /** What the shader before the pixels is. */
  static int corners(ByteBuffer code) {
    return mesh(code) ? MESH : VERTEX;
  }

  /** The buffer slot for push constants, right below the vertex buffers. */
  static final int PUSH_CONSTANTS = 22;

  private record Code(ByteBuffer code, int kind) {}

  // Metal's text of what helper threads have translated, until the pack it is for is on.
  private static final Map<Code, ByteBuffer> AHEAD = new java.util.concurrent.ConcurrentHashMap<>();

  /** Metal's text of a shader. */
  static ByteBuffer text(ByteBuffer code, String entry, int kind) {
    var ahead = entry.equals("main") ? AHEAD.get(new Code(code, kind)) : null;
    if (ahead != null) return ahead.duplicate();
    var bytes = translate(code, entry, kind).getBytes(java.nio.charset.StandardCharsets.UTF_8);
    return alloc(bytes.length).put(bytes).flip();
  }

  /** The same, and remembers it. */
  static ByteBuffer ahead(ByteBuffer code, int kind) {
    var text = text(code, "main", kind);
    AHEAD.put(new Code(code.duplicate(), kind), text);
    return text.duplicate();
  }

  static void forget() {
    AHEAD.clear();
  }

  private static final int IMAGE_TEXEL_POINTER = 60;

  /** Whether a shader has atomic operations on a texture. */
  private static boolean counts(IntBuffer words) {
    for (int at = words.position() + 5; at < words.limit(); at += words.get(at) >>> 16)
      if ((words.get(at) & 0xffff) == IMAGE_TEXEL_POINTER) return true;
    return false;
  }

  static String translate(ByteBuffer code, String entry, int kind) {
    try (var stack = MemoryStack.stackPush()) {
      var ptr = stack.mallocPointer(1);
      if (spvc_context_create(ptr) != 0) throw new IllegalStateException("SPIRV-Cross context");
      long c = ptr.get(0);
      try {
        // Several threads may read the same code.
        var clean = renamed(code.duplicate().order(ByteOrder.nativeOrder()).asIntBuffer());
        var words = alloc(clean.remaining() * 4L).asIntBuffer().put(clean).flip();
        check(c, spvc_context_parse_spirv(c, words, words.remaining(), ptr));
        check(c, spvc_context_create_compiler(c, SPVC_BACKEND_MSL, ptr.get(0), 0, ptr));
        long comp = ptr.get(0);
        check(c, spvc_compiler_set_entry_point(comp, entry, kind));
        check(c, spvc_compiler_create_compiler_options(comp, ptr));
        long opts = ptr.get(0);
        // Counting in a texture takes the Metal of macOS 14. Everything else works before that.
        int version = counts(words) ? 30100 : kind == MESH ? 30000 : 20300;
        check(c, spvc_compiler_options_set_uint(opts, SPVC_COMPILER_OPTION_MSL_VERSION, version));
        // OpenGL drivers put zeros in variables that a shader forgets to fill, and packs need them.
        for (int key :
            new int[] {
              SPVC_COMPILER_OPTION_FORCE_ZERO_INITIALIZED_VARIABLES,
              SPVC_COMPILER_OPTION_FLIP_VERTEX_Y,
              SPVC_COMPILER_OPTION_MSL_ENABLE_DECORATION_BINDING,
              SPVC_COMPILER_OPTION_MSL_TEXTURE_BUFFER_NATIVE
            }) check(c, spvc_compiler_options_set_bool(opts, key, true));
        check(c, spvc_compiler_install_compiler_options(comp, opts));
        var push =
            SpvcMslResourceBinding2.calloc(stack)
                .stage(kind)
                .desc_set(SPVC_MSL_PUSH_CONSTANT_DESC_SET)
                .binding(SPVC_MSL_PUSH_CONSTANT_BINDING)
                .count(1)
                .msl_buffer(PUSH_CONSTANTS);
        check(c, spvc_compiler_msl_add_resource_binding_2(comp, push));
        var sampler = SpvcMslConstexprSampler.calloc(stack);
        for (int binding = Compute.MORE; binding < Compute.TEXTURES; binding++) {
          boolean smooth = Compute.smooth(binding);
          if (!smooth && !Compute.sharp(binding)) continue;
          spvc_msl_constexpr_sampler_init(sampler);
          int filter =
              smooth
                  ? SPVC_MSL_SAMPLER_FILTER_LINEAR
                  : SPVC_MSL_SAMPLER_FILTER_NEAREST;
          int edge = SPVC_MSL_SAMPLER_ADDRESS_CLAMP_TO_EDGE;
          sampler.min_filter(filter).mag_filter(filter).s_address(edge).t_address(edge).r_address(edge);
          if (smooth) sampler.mip_filter(SPVC_MSL_SAMPLER_MIP_FILTER_LINEAR);
          check(
              c,
              spvc_compiler_msl_remap_constexpr_sampler_by_binding(comp, 0, binding, sampler));
        }
        check(c, spvc_compiler_compile(comp, ptr));
        return sized(placed(packed(ptr.getStringUTF8(0))));
      } finally {
        spvc_context_destroy(c);
      }
    }
  }

  private static final String METAL = "using namespace metal;\n", PACK = "pack_float_to_";

  // Metal scrambles whole-number color targets that get the result of its own functions for this:
  // (1, packed, 3, 4) arrives as (3, 0, 3, 4). Seen on macOS 27 with an M5 Pro.
  private static final String PACKING =
      """

      static inline uint mp_pack_unorm4x8(float4 v)
      {
          uint4 b = uint4(round(saturate(v) * 255.0));
          return b.x | b.y << 8 | b.z << 16 | b.w << 24;
      }

      static inline uint mp_pack_snorm4x8(float4 v)
      {
          uint4 b = uint4(int4(round(clamp(v, -1.0, 1.0) * 127.0))) & 255u;
          return b.x | b.y << 8 | b.z << 16 | b.w << 24;
      }

      static inline uint mp_pack_unorm2x16(float2 v)
      {
          uint2 b = uint2(round(saturate(v) * 65535.0));
          return b.x | b.y << 16;
      }

      static inline uint mp_pack_snorm2x16(float2 v)
      {
          uint2 b = uint2(int2(round(clamp(v, -1.0, 1.0) * 32767.0))) & 65535u;
          return b.x | b.y << 16;
      }
      """;

  /** Puts functions of our own in the place of Metal's for packing numbers. */
  private static String packed(String text) {
    if (!text.contains(PACK)) return text;
    int at = text.indexOf(METAL) + METAL.length();
    return text.substring(0, at) + PACKING + text.substring(at).replace(PACK, "mp_pack_");
  }

  private static final String CORNER = "struct spvPerVertex\n{\n";

  /**
   * A mesh shader that never makes a triangle has no use for a position, but Metal insists on one.
   * Packs do this to only look at what is around.
   */
  private static String placed(String text) {
    int at = text.indexOf(CORNER);
    if (at < 0 || text.substring(at, text.indexOf('}', at)).contains("[[position]]")) return text;
    at += CORNER.length();
    return text.substring(0, at) + "    float4 mp_Position [[position]];\n" + text.substring(at);
  }

  private static final Pattern GROUP =
      Pattern.compile("constant uint3 gl_WorkGroupSize [^=]*= uint3\\((\\d+)u");

  /** Tells Metal how many threads a mesh shader's group has. The native side asks for it there. */
  private static String sized(String text) {
    int at = text.indexOf("[[mesh]]");
    if (at < 0) return text;
    var group = GROUP.matcher(text);
    if (!group.find()) throw new IllegalStateException("A mesh shader without a size");
    return text.substring(0, at) + "[[mesh, max_total_threads_per_threadgroup(" + group.group(1)
        + ")]]" + text.substring(at + "[[mesh]]".length());
  }

  static int vertex(GpuFormat f) {
    return switch (f) {
      case RG8_UINT -> 1;
      case RGB8_UINT -> 2;
      case RGBA8_UINT -> 3;
      case RG8_SINT -> 4;
      case RGB8_SINT -> 5;
      case RGBA8_SINT -> 6;
      case RG8_UNORM -> 7;
      case RGB8_UNORM -> 8;
      case RGBA8_UNORM -> 9;
      case RG8_SNORM -> 10;
      case RGB8_SNORM -> 11;
      case RGBA8_SNORM -> 12;
      case RG16_UINT -> 13;
      case RGB16_UINT -> 14;
      case RGBA16_UINT -> 15;
      case RG16_SINT -> 16;
      case RGB16_SINT -> 17;
      case RGBA16_SINT -> 18;
      case RG16_UNORM -> 19;
      case RGB16_UNORM -> 20;
      case RGBA16_UNORM -> 21;
      case RG16_SNORM -> 22;
      case RGB16_SNORM -> 23;
      case RGBA16_SNORM -> 24;
      case RG16_FLOAT -> 25;
      case RGB16_FLOAT -> 26;
      case RGBA16_FLOAT -> 27;
      case R32_FLOAT -> 28;
      case RG32_FLOAT -> 29;
      case RGB32_FLOAT -> 30;
      case RGBA32_FLOAT -> 31;
      case R32_SINT -> 32;
      case RG32_SINT -> 33;
      case RGB32_SINT -> 34;
      case RGBA32_SINT -> 35;
      case R32_UINT -> 36;
      case RG32_UINT -> 37;
      case RGB32_UINT -> 38;
      case RGBA32_UINT -> 39;
      case RGB10A2_UNORM -> 41;
      case R8_UINT -> 45;
      case R8_SINT -> 46;
      case R8_UNORM -> 47;
      case R8_SNORM -> 48;
      case R16_UINT -> 49;
      case R16_SINT -> 50;
      case R16_UNORM -> 51;
      case R16_SNORM -> 52;
      case R16_FLOAT -> 53;
      default -> throw new UnsupportedOperationException("Metal vertex " + f);
    };
  }

  static int blend(BlendFactor f) {
    return new int[] {13, 11, 8, 6, 1, 14, 12, 9, 7, 5, 3, 4, 10, 2, 0}[f.ordinal()];
  }

  /** Gives back Metal's part, on the thread that made it. The next use makes it again. */
  void unbind() {
    if (handle != 0) call(RELEASE, handle);
    handle = 0;
  }

  long bind() {
    if (get() != 0) return handle;
    try {
      if (info.polygonMode() != PolygonMode.FILL)
        throw new UnsupportedOperationException("Requires fill mode");
      if (info.pushConstantsSize() != 0)
        for (var u : info.uniforms())
          if (u.binding() == PUSH_CONSTANTS)
            throw new UnsupportedOperationException("Too many uniforms beside push constants");
      for (var shader : shaders) {
        int kind = shader.type == ShaderType.VERTEX ? corners(shader.bytes) : FRAGMENT;
        command(SHADER, text(shader.bytes, shader.entry, kind), shader.type.ordinal());
      }
      for (var b : info.vertexBuffers()) call(LAYOUT, b.bufferSlot(), b.stride(), b.stepRate());
      for (var a : info.attribBindings())
        call(ATTRIBUTE, a.location(), a.bufferSlot(), a.offset(), vertex(a.format()));
      var targets = info.colorTargetStates();
      int slots = Math.max(targets.size(), info.subpass().colorAttachments().size());
      for (int slot = 0; slot < slots; slot++) {
        var color = slot < targets.size() ? targets.get(slot) : null;
        call(COLOR_TARGET, slot, color == null ? 0 : Integer.reverse(color.writeMask()) >>> 28);
        if (color == null || color.blendFunction().isEmpty()) continue;
        var b = color.blendFunction().get();
        call(
            BLEND,
            blend(b.color().sourceFactor()),
            blend(b.color().destFactor()),
            b.color().op().ordinal(),
            blend(b.alpha().sourceFactor()),
            blend(b.alpha().destFactor()),
            b.alpha().op().ordinal(),
            slot);
      }
      var d = info.depthStencilState();
      if (d != null && d.stencilTest() != null)
        throw new UnsupportedOperationException("Stencil test");
      handle =
          call(
              PIPELINE,
              d == null ? 7 : new int[] {7, 1, 3, 2, 5, 6, 4, 0}[d.depthTest().ordinal()],
              d != null && d.writeDepth() ? 1 : 0);
      return handle;
    } catch (RuntimeException e) {
      throw new IllegalStateException("Compiling " + info.name(), e);
    }
  }
}
