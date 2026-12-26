package dev.metalpearl.keeper;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** How far the launches since an update got, read from the journal MetalPearl's own startup writes. */
record Journal(boolean good, boolean pictures) {
  static String last(Path file) {
    var lines = lines(file);
    return lines.isEmpty() ? "" : lines.getLast();
  }

  /** A launch went well if it ran for a while, or if it showed a picture and was closed normally. */
  static Journal since(Path file, String mark) {
    var lines = lines(file);
    int from = mark.isEmpty() ? 0 : lines.lastIndexOf(mark) + 1;
    var pictures = new HashSet<String>();
    boolean good = false;
    for (var line : lines.subList(from, lines.size())) {
      var part = line.split(" ", 4);
      if (part.length < 3) continue;
      switch (part[2]) {
        case "FIRST_FRAME" -> pictures.add(part[1]);
        case "STABLE" -> good = true;
        case "CLOSED" -> good |= pictures.contains(part[1]);
        default -> {}
      }
    }
    return new Journal(good, good || !pictures.isEmpty());
  }

  private static List<String> lines(Path file) {
    try {
      return Files.readAllLines(file);
    } catch (IOException e) {
      return List.of();
    }
  }
}
