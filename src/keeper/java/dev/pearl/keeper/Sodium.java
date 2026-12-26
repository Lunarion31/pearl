package dev.pearl.keeper;

import java.io.IOException;
import java.net.URI;
import java.nio.file.*;
import java.util.*;

/**
 * Brings Sodium along. It belongs to others, and its license does not let everyone pack it into a
 * product of their own. So Pearl holds only the address of the original file and its SHA-256, and
 * gets it from there once the player says yes. From then on it is a mod like any other in the
 * folder, for the player and their launcher to update or remove.
 */
final class Sodium {
  static final String NO = "Play Without It", YES = "Install Sodium";

  /** Says why the mods that are here and this Sodium refuse each other, or nothing. */
  interface Clash {
    Optional<String> with(Path jar) throws IOException;
  }

  private Sodium() {}

  /** The Sodium this Pearl was tested with. */
  static Release tested() throws IOException {
    try (var in = Sodium.class.getResourceAsStream("/pearl-keeper/sodium.properties")) {
      if (in == null) throw new IOException("This build does not know where Sodium is.");
      var about = new Properties();
      about.load(in);
      return Release.read(about);
    }
  }

  /** Asks once, where Sodium is missing. The game must start again to use it. */
  static Keeper.Next offer(Release sodium, Store store, Path mods, Release.Game game, Ask ask, Clash clash) throws IOException {
    // A version on trial should not have to answer for another mod's mistakes.
    if (!store.get("sodium").isEmpty() || !store.get("phase").isEmpty() || sodium.misfit(game).isPresent()) return Keeper.Next.PLAY;
    var from = URI.create(sodium.file());
    var size = String.format(Locale.ROOT, "%.1f MB", sodium.size() / 1e6);
    var answer = ask.ask("Pearl is made to run together with Sodium, a mod by CaffeineMC with its own terrain renderer and video settings.\n\nDownload the original Sodium "
            + sodium.version() + " (" + size + ") from " + from.getHost() + " into the mods folder?", NO, YES);
    // No answer is no decision, so the question may come again.
    if (answer.equals(NO)) store.set("sodium", "no");
    if (!answer.equals(YES)) return Keeper.Next.PLAY;
    var part = store.dir.resolve("sodium.part");
    try {
      var path = from.getPath();
      var to = mods.resolve(path.substring(path.lastIndexOf('/') + 1));
      if (Files.exists(to, LinkOption.NOFOLLOW_LINKS)) throw new IOException("There is already a " + to.getFileName() + " in the mods folder.");
      Feed.download(from, sodium, part);
      var against = clash.with(part);
      if (against.isPresent()) {
        store.set("sodium", "clash");
        throw new IOException(against.get());
      }
      Store.copy(part, to, sodium.sha256());
      store.set("sodium", sodium.sha256());
    } catch (IOException e) {
      store.log("Sodium was not installed. " + e.getMessage());
      ask.tell("Sodium was not installed. " + e.getMessage() + "\n\nThe game goes on without it.");
      return Keeper.Next.PLAY;
    } finally {
      Files.deleteIfExists(part);
    }
    store.log("Installed Sodium " + sodium.version() + ".");
    ask.tell("Sodium " + sodium.version() + " is installed.\n\nPlease start the game again.");
    return Keeper.Next.QUIT;
  }
}
