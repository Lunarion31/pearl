package dev.metalpearl.pack;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import java.util.*;
import java.util.regex.*;

/**
 * Runs a pack's vertex and geometry program as one mesh shader, because Metal has no geometry
 * programs. Each triangle gets three threads. Every thread runs the vertex program for one corner
 * and leaves what comes out where the others see it. Then the first one runs the geometry program.
 * So whatever these programs count is counted as often as in OpenGL, except that two triangles
 * never share a corner.
 *
 * <p>Several triangles share a group, because Apple's chips run 32 threads at a time, whether they
 * are needed or not. With a group for each triangle, shadow maps took several times as long.
 */
final class Mesh {
  /** Buffer slots beside those of the vertex data, which mesh shaders fetch themselves. */
  static final int CORNERS = 23, ORDER = 24;

  /** Errors in lines after this one are the geometry program's. */
  static final int LINES = 500_000;

  /** Metal allows more, but no pack needs them. */
  private static final int MOST = 64;

  /** Triangles in a group at most, so that their threads fill what the chip runs at a time. */
  private static final int GROUP = 10;

  /** Metal's limits for the corners a group makes, and for the bytes its threads share. */
  private static final int GROUP_CORNERS = 256, SHARED = 30_000;

  private Mesh() {}

  // Metal draws the first corner's flat values, OpenGL the last one's. So the last comes first.
  private static final String TRIANGLES =
      """
      int mp_count = 0, mp_strip = 0, mp_older = 0, mp_old = 0;
      void mp_emit() {
        if (mp_count >= mp_MOST) return;
        int mp_new = atomicAdd(mp_corners_made, 1);
        KEEP
        if (++mp_strip > 2)
          mp_shape((mp_strip & 1) != 0 ? ivec3(mp_new, mp_older, mp_old)
              : ivec3(mp_new, mp_old, mp_older));
        mp_older = mp_old;
        mp_old = mp_new;
        mp_count++;
      }
      void mp_close() { mp_strip = 0; }
      """;

  // Mesh shaders on Apple's chips draw no points. A square of one pixel covers the same pixel.
  private static final String POINTS =
      """
      int mp_count = 0;
      void mp_emit() {
        if (mp_count * 4 >= mp_MOST) return;
        vec4 mp_middle_of = mp_Position;
        int mp_four = atomicAdd(mp_corners_made, 4);
        for (int i = 0; i < 4; i++) {
          int mp_new = mp_four + i;
          mp_Position = mp_middle_of;
          mp_Position.xy += (vec2(i & 1, i >> 1) * 2.0 - 1.0) * mp_middle_of.w / mp_size;
          KEEP
        }
        mp_shape(ivec3(mp_four, mp_four + 1, mp_four + 2));
        mp_shape(ivec3(mp_four + 2, mp_four + 1, mp_four + 3));
        mp_count++;
      }
      void mp_close() {}
      """;

  // Three threads for each triangle of each instance. The last group has some left over.
  private static final String START =
      """
      #define mp_CORNERS (3 * mp_GROUP)
      layout(local_size_x=mp_THREADS) in;
      layout(triangles, max_vertices=mp_ALL_CORNERS, max_primitives=mp_ALL_SHAPES) out;
      layout(push_constant) uniform mp_Draw {
        int mp_first, mp_each, mp_base, mp_start, mp_wide, mp_skip, mp_all, mp_unused;
        vec2 mp_size;
      };
      layout(std430, binding=24) readonly buffer mp_Order { uint mp_order[]; };
      int mp_thread = int(gl_LocalInvocationIndex);
      int mp_at = mp_thread % 3;
      int mp_mine = mp_thread / 3;
      int mp_number = (int(gl_WorkGroupID.x) + mp_skip) * mp_GROUP + mp_mine;
      bool mp_here = mp_number < mp_all;
      int mp_triangle = mp_number % mp_each;
      int mp_instance = mp_start + mp_number / mp_each;
      int mp_which() {
        int i = mp_first + mp_triangle * 3 + mp_at;
        if (mp_wide == 0) return i;
        if (mp_wide == 4) return int(mp_order[i]) + mp_base;
        return int(mp_order[i >> 1] >> ((i & 1) * 16) & 65535u) + mp_base;
      }
      int mp_index = mp_here ? mp_which() : 0;
      struct mp_Corner { vec4 mp_Position; float mp_PointSize; };
      shared mp_Corner mp_all_from[mp_CORNERS];
      mp_Corner mp_from[3];
      // Corners go wherever there is room. Triangles keep their order, or faces in the same place
      // would flicker.
      shared int mp_corners_made;
      shared int mp_shapes_made[mp_GROUP];
      shared uint mp_shapes[mp_ALL_SHAPES];
      """;

  // Three corners below 256 in one number.
  private static final String SHAPE =
      """
      int mp_made = 0;
      void mp_shape(ivec3 of) {
        mp_shapes[mp_mine * mp_SHAPES + mp_made++] = uint(of.x | of.y << 8 | of.z << 16);
      }
      """;

  /**
   * What comes before everything else, for a program that makes so many corners at most.
   *
   * @param slots how many vectors travel to the pixels with each corner
   */
  static String start(Stage geometry, int slots) throws PackException {
    if (geometry.most == 0)
      throw new PackException(geometry.path + " does not say how many corners it makes");
    int most = geometry.most * (geometry.points ? 4 : 1);
    if (most > MOST)
      throw new PackException(
          geometry.path + " makes " + geometry.most + " corners, which is not supported yet");
    int shapes = geometry.points ? most / 2 : Math.max(1, most - 2);
    int taken = 3 * 32;
    for (var one : geometry.corners.keySet()) taken += 3 * 16 * one.slots();
    int room = most * (32 + 16 * slots) + shapes * 20 + taken;
    int group = Math.clamp(Math.min(GROUP_CORNERS / most, SHARED / room), 1, GROUP);
    return "#define mp_MOST " + most + "\n#define mp_SHAPES " + shapes
        + "\n#define mp_GROUP " + group + "\n"
        + START
            .replace("mp_THREADS", "" + 3 * group)
            .replace("mp_ALL_CORNERS", "" + most * group)
            .replace("mp_ALL_SHAPES", "" + shapes * group)
        + SHAPE;
  }

  // Packs write OpenGL depth from -1 to 1. The shadow map is ours, so its depth goes the way of
  // OpenGL. Rows are turned around when this becomes Metal, as for every other program.
  private static final String PLACE =
      """
      gl_MeshVerticesEXT[mp_new].gl_Position =
          vec4(mp_Position.xy, (mp_Position.z + mp_Position.w) * 0.5, mp_Position.w);
      """;

  private static final String MAIN =
      """
      void main() {
        bool there = mp_here && FIND;
        if (mp_thread == 0) mp_corners_made = 0;
        if (there) {
          mp_v_run();
          mp_all_from[mp_thread] = mp_Corner(mp_v_Position, mp_v_PointSize);
          CORNER
        }
        barrier();
        if (mp_at == 0) {
          if (there) {
            for (int i = 0; i < 3; i++) {
              mp_from[i] = mp_all_from[mp_thread + i];
              TAKE
            }
            mp_main();
          }
          mp_shapes_made[mp_mine] = mp_made;
        }
        barrier();
        int ahead = 0, all = 0;
        for (int i = 0; i < mp_GROUP; i++) {
          if (i == mp_mine) ahead = all;
          all += mp_shapes_made[i];
        }
        if (mp_at == 0)
          for (int i = 0; i < mp_made; i++) {
            uint of = mp_shapes[mp_mine * mp_SHAPES + i];
            gl_PrimitiveTriangleIndicesEXT[ahead + i] = uvec3(of, of >> 8, of >> 16) & 255u;
          }
        SetMeshOutputsEXT(mp_corners_made, all);
      }
      """;

  /**
   * Both programs and what runs them.
   *
   * @param before what prepares a corner for the vertex program
   * @param sent declares what goes on to the pixels
   * @param keep hands it on for one corner
   * @param listed some corners belong to nothing, see {@link ShadowTerrain}
   */
  static String join(
      Stage vertex,
      Stage geometry,
      CharSequence before,
      CharSequence sent,
      CharSequence keep,
      boolean listed)
      throws PackException {
    var first = new StringBuilder();
    for (var v : vertex.varyings) first.append(v.declaration()).append(";\n");
    first.append(vertex.others).append("#line 1\n").append(vertex.body);
    first.append("\n#line 1000001\nvoid run() {\n").append(before).append("mp_main();\n")
        .append(vertex.parts).append("}\n");
    var second = sent + geometry.others + geometry.body;
    var both = top(first.toString());
    both.retainAll(words(second));
    both.addAll(List.of("run", "gl_Position", "gl_PointSize"));
    var made = new HashMap<String, Stage.Variable>();
    for (var v : vertex.varyings) made.put(v.name(), v);
    var corner = new StringBuilder();
    for (var one : geometry.corners.entrySet()) {
      var wanted = one.getKey();
      var from = made.get(wanted.name());
      if (from == null)
        corner.append(
            Program.zero(new Stage.Variable(wanted.type(), one.getValue(), wanted.array(), "", "")));
      else
        corner.append(one.getValue() + " = ")
            .append(
                apart(
                    from.declaration().equals(wanted.declaration())
                        ? from.name()
                        : Program.fit(vertex, from, wanted),
                    both))
            .append(";\n");
    }
    var take = new StringBuilder();
    for (var name : geometry.taken)
      take.append(name + "[i] = mp_all_" + name + "[mp_thread + i];\n");
    return "vec4 mp_v_Position = vec4(0.0, 0.0, 0.0, 1.0);\nfloat mp_v_PointSize = 1.0;\n"
        + "vec4 mp_Position = mp_v_Position;\nfloat mp_PointSize = 1.0;\nint mp_PrimitiveID = 0;\n"
        + apart(first.toString(), both)
        + sent
        // The blocks and structs it fills are declared further down.
        + "void mp_share();\n"
        + (geometry.points ? POINTS : TRIANGLES).replace("KEEP", PLACE + "mp_share();\n" + keep)
        + geometry.others
        + "#line " + (LINES + 1) + "\n"
        + geometry.body
        + "\n#line 1000001\nvoid mp_share() {\n" + geometry.parts + "}\n"
        + MAIN.replace("FIND", listed ? "mp_find()" : "true")
            .replace("CORNER", corner)
            .replace("TAKE", take);
  }

  private static final Pattern LINE = Pattern.compile("(?m)^pack:(\\d+):");

  /** Whether the first fault is in the geometry program. */
  static boolean late(String message) {
    var line = LINE.matcher(message);
    if (!line.find()) return false;
    int at = Integer.parseInt(line.group(1));
    return at > LINES && at < 1_000_000;
  }

  /** The same with the geometry program's own lines. */
  static String early(String message) {
    return LINE.matcher(message)
        .replaceAll(line -> "pack:" + (Integer.parseInt(line.group(1)) - LINES) + ":");
  }

  /** Vertex code of ours, which asks for the corner by the names vertex shaders have for it. */
  static String asked(String code) {
    return code.replace("gl_VertexIndex", "mp_index")
        .replace("gl_InstanceIndex", "mp_instance")
        .replace("gl_BaseVertexARB", "(mp_wide == 0 ? 0 : mp_base)");
  }

  /** Whether a mesh shader can draw what this pipeline draws. */
  static boolean draws(RenderPipeline pipeline) {
    var shape = pipeline.getPrimitiveTopology();
    return shape == PrimitiveTopology.QUADS || shape == PrimitiveTopology.TRIANGLES;
  }

  /** GLSL that reads one value of a vertex out of the vertex buffer. Null for unusual formats. */
  static String fetch(GpuFormat format, int offset, String type) {
    if (offset % Float.BYTES != 0) return null;
    int word = offset / Float.BYTES;
    var first = "mp_word(" + word + ")";
    return switch (format) {
      case R32_FLOAT -> "uintBitsToFloat(" + first + ")";
      case RG32_FLOAT -> "uintBitsToFloat(uvec2(" + first + ", mp_word(" + (word + 1) + ")))";
      case RGB32_FLOAT ->
          "uintBitsToFloat(uvec3(" + first + ", mp_word(" + (word + 1) + "), mp_word(" + (word + 2)
              + ")))";
      case RGBA8_UNORM -> "unpackUnorm4x8(" + first + ")";
      case RGBA8_SNORM -> type + "(unpackSnorm4x8(" + first + "))";
      case RGB8_SNORM -> "unpackSnorm4x8(" + first + ").xyz";
      case RGBA8_UINT ->
          type + "(uvec4(" + first + ", " + first + " >> 8, " + first + " >> 16, " + first
              + " >> 24) & 255u)";
      case RG16_SINT ->
          "ivec2(int(" + first + " << 16) >> 16, int(" + first + ") >> 16)";
      case RG16_UINT -> "ivec2(" + first + " & 65535u, " + first + " >> 16)";
      default -> null;
    };
  }

  private static final Pattern WORD = Pattern.compile("[A-Za-z_]\\w*");
  private static final Pattern OPEN_BLOCK =
      Pattern.compile("^[^{;]*\\bbuffer\\s+\\w+\\s*\\{(.*)}\\s*;$", Pattern.DOTALL);
  private static final Pattern MEMBER = Pattern.compile("(\\w+)\\s*(?:\\[[^]]*]\\s*)*[,;]");

  private static Set<String> words(String code) {
    var out = new HashSet<String>();
    WORD.matcher(code).results().forEach(word -> out.add(word.group()));
    return out;
  }

  /**
   * Vertex code with other names for what the geometry program has a name for too. Both programs
   * include the same files, and now they are in one.
   */
  private static String apart(String code, Set<String> both) {
    return WORD.matcher(code)
        .replaceAll(
            word ->
                both.contains(word.group())
                    ? "mp_v_" + (word.group().startsWith("gl_") ? word.group().substring(3) : word.group())
                    : word.group());
  }

  // Types and such are in both and mean the same.
  private static final Pattern SAME =
      Pattern.compile(
          "u?int|float|double|bool|void|[iubd]?vec[234]|d?mat[234](x[234])?|const|struct|buffer"
              + "|shared|layout|flat|smooth|highp|mediump|lowp|precision|precise|readonly"
              + "|writeonly|coherent|restrict|volatile|invariant|in|out|uniform|gl_\\w+"
              + "|line|define|undef");

  /** The names of everything declared outside of functions. */
  static Set<String> top(String code) {
    var out = new HashSet<String>();
    int depth = 0;
    int start = 0;
    var outside = new StringBuilder();
    boolean value = false;
    for (int i = 0; i < code.length(); i++) {
      char c = code.charAt(i);
      if (c == '#') {
        // A line of ours.
        i = code.indexOf('\n', i);
        if (i < 0) break;
        start = i + 1;
        continue;
      }
      if (c == '{' || c == '(' || c == '[') depth++;
      if (depth == 0) {
        if (c == '=') value = true;
        if (c == ',' || c == ';') value = false;
        if (!value) outside.append(c);
      } else if (c == '(' || c == '{') outside.append(' ');
      if (c == '}' || c == ')' || c == ']') depth--;
      if (depth != 0 || c != ';' && c != '}') continue;
      if (c == ';') {
        // The members of a block without a name of its own are names like all others.
        var block = OPEN_BLOCK.matcher(code.substring(start, i + 1).strip());
        if (block.matches()) MEMBER.matcher(block.group(1)).results().forEach(m -> out.add(m.group(1)));
      }
      if (c == '}' && next(code, i + 1)) continue;
      start = i + 1;
    }
    WORD.matcher(outside).results().forEach(word -> out.add(word.group()));
    out.removeIf(name -> SAME.matcher(name).matches());
    return out;
  }

  /** Whether a block goes on with its name or a semicolon after its last brace. */
  private static boolean next(String code, int at) {
    while (at < code.length() && Character.isWhitespace(code.charAt(at))) at++;
    return at < code.length() && code.charAt(at) == ';';
  }
}
