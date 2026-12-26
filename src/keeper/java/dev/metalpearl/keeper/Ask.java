package dev.metalpearl.keeper;

import java.io.IOException;
import java.util.*;

/** Questions to the player before the game has a window. */
interface Ask {
  /** Returns the button that was pressed, or an empty text if nothing could be shown. The last button is the usual one. */
  String ask(String text, String... buttons);

  default void tell(String text) {
    ask(text, "OK");
  }

  /** A notice that needs no answer. */
  void note(String text);

  /**
   * The Mac's own dialogs, shown by its osascript. They work with every Minecraft version. Texts
   * travel as arguments and are never read as script.
   */
  final class Mac implements Ask {
    @Override
    public String ask(String text, String... buttons) {
      var command = new ArrayList<>(List.of(
          "on run a",
          "activate",
          "with timeout of 86400 seconds",
          "set b to items 2 thru -1 of a",
          "return button returned of (display dialog (item 1 of a) with title \"MetalPearl\" buttons b default button (count of b) with icon note)",
          "end timeout",
          "end run"));
      return run(command, text, buttons);
    }

    @Override
    public void note(String text) {
      run(List.of("on run a", "display notification (item 1 of a) with title \"MetalPearl\"", "end run"), text);
    }

    private static String run(List<String> script, String text, String... more) {
      var command = new ArrayList<>(List.of("/usr/bin/osascript"));
      for (var line : script) command.addAll(List.of("-e", line));
      command.add("--");
      command.add(text);
      command.addAll(List.of(more));
      try {
        var process = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        process.getOutputStream().close();
        var answer = new String(process.getInputStream().readAllBytes()).strip();
        return process.waitFor() == 0 ? answer : "";
      } catch (IOException e) {
        return "";
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return "";
      }
    }
  }
}
