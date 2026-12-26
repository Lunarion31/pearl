package dev.metalpearl.pack;

import java.nio.file.Path;
import java.util.*;
import java.util.regex.*;

/** A shader with its includes expanded. Every line remembers where it came from. */
record Source(String path, List<String> lines, List<String> origins) {
  // Some packs leave out the quotes.
  static final Pattern INCLUDE =
      Pattern.compile("^\\s*#\\s*include\\s+(?:[\"<]([^\">]+)[\">].*|([\\w./-]+)\\s*(?://.*)?)$");
  private static final Pattern TARGETS =
      Pattern.compile("RENDERTARGETS\\s*:\\s*([0-9,\\s]+)|DRAWBUFFERS\\s*:\\s*([0-9]+)");
  private static final Pattern SETTING =
      Pattern.compile("const\\s+\\w+\\s+(\\w+)\\s*=\\s*([^;{}\"]+);");
  private static final int MAX_LINES = 200_000;

  static Source load(Options files, String path) throws PackException {
    var source = new Source(path, new ArrayList<>(), new ArrayList<>());
    var text = files.read(path);
    if (text == null) return null;
    source.expand(files, "/" + path, text, new ArrayDeque<>());
    return source;
  }

  static Source of(String path, String text) {
    var source = new Source(path, new ArrayList<>(), new ArrayList<>());
    for (var line : uncomment(text).split("\n", -1)) source.add(line, path);
    return source;
  }

  private void add(String line, String origin) {
    lines.add(line);
    origins.add(origin);
  }

  private void expand(Options files, String path, String text, Deque<String> open)
      throws PackException {
    if (open.contains(path)) {
      var chain = new ArrayList<>(open.reversed());
      chain.add(path);
      throw new PackException("Include loop: " + String.join(" -> ", chain));
    }
    open.push(path);
    int number = 0;
    for (var line : uncomment(text).split("\n", -1)) {
      var origin = path + ":" + ++number;
      var include = INCLUDE.matcher(line);
      if (include.matches()) {
        var target = resolve(path, included(include));
        var included = files.read(target);
        if (included == null) throw new PackException(origin + " includes missing " + target);
        expand(files, target, included, open);
      } else add(line, origin);
      if (lines.size() > MAX_LINES) throw new PackException(origin + " expands to too many lines");
    }
    open.pop();
  }

  /** The path an {@link #INCLUDE} names. */
  static String included(Matcher include) {
    return include.group(1) == null ? include.group(2) : include.group(1);
  }

  static String resolve(String from, String include) {
    if (include.startsWith("/")) return Path.of(include).normalize().toString();
    // Keep leading ".." so PackFiles can refuse a path that leaves the pack.
    return Path.of(from.substring(1)).resolveSibling(include).normalize().toString()
        .replaceFirst("^(?!\\.\\.)", "/");
  }

  /**
   * Blanks comments but keeps line numbers. Packs put real settings inside comments, so those
   * become markers that survive preprocessing and still obey the surrounding #if.
   */
  static String uncomment(String text) {
    text = text.replace("\r\n", "\n").replace('\r', '\n');
    var out = new StringBuilder(text.length());
    for (int i = 0; i < text.length(); ) {
      if (text.startsWith("//", i)) {
        int end = text.indexOf('\n', i);
        i = end < 0 ? text.length() : end;
      } else if (text.startsWith("/*", i)) {
        int end = text.indexOf("*/", i + 2);
        if (end < 0) end = text.length();
        var comment = text.substring(i, end);
        out.append(' ').append(markers(comment));
        comment.chars().filter(c -> c == '\n').forEach(c -> out.append('\n'));
        i = Math.min(end + 2, text.length());
      } else if (text.charAt(i) == '"') {
        int end = i + 1;
        while (end < text.length() && text.charAt(end) != '"' && text.charAt(end) != '\n') end++;
        end = Math.min(end + 1, text.length());
        out.append(text, i, end);
        i = end;
      } else out.append(text.charAt(i++));
    }
    return out.toString();
  }

  private static String markers(String comment) {
    var out = new StringBuilder();
    var targets = TARGETS.matcher(comment);
    if (targets.find()) {
      var list =
          targets.group(1) != null
              ? targets.group(1).replaceAll("\\s+", "")
              : String.join(",", targets.group(2).split(""));
      out.append("mp_targets(").append(list).append(") ");
    }
    var settings = SETTING.matcher(comment);
    while (settings.find())
      out.append("mp_setting(")
          .append(settings.group(1))
          .append(',')
          .append(settings.group(2).replaceAll("\\s+", " "))
          .append(") mp_end ");
    return out.toString();
  }
}
