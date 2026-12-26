package dev.metalpearl.keeper;

import java.io.IOException;
import java.net.URI;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.*;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.zip.ZipFile;

/**
 * For whoever publishes MetalPearl, never part of the JAR. Makes the release key once, and signs the
 * list of releases with it each time.
 */
public final class Publish {
  public static void main(String[] args) throws Exception {
    try {
      if (args.length == 3 && args[0].equals("key")) {
        var place = Path.of(args[2]);
        if (Files.exists(place)) throw new IOException(place + " exists. A new key would cut off everyone who has the old one.");
        var pub = Base64.getEncoder().encodeToString(key(Path.of(args[1])).getEncoded());
        Files.createDirectories(place.getParent());
        Files.writeString(place, pub + "\n");
        System.out.println("The private key is in " + args[1] + ". Keep a copy somewhere safe, and never share it.");
      } else if (args.length == 5 && args[0].equals("release")) {
        var jar = Path.of(args[2]);
        var number = Long.parseLong(DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZoneOffset.UTC).format(Instant.now()));
        var all = release(Path.of(args[1]), jar, Path.of(args[3]), live(jar), args[4].equals("first"), number);
        System.out.println("Ready in " + args[3] + ": " + all.stream().map(Release::version).toList() + ". Nothing is online yet.");
      } else if (args.length == 2 && args[0].equals("verify")) {
        System.out.println(verify(live(Path.of(args[1])), Path.of(args[1])));
      } else throw new IOException("key PRIVATE PUBLIC, release KEY JAR FOLDER first|next, or verify JAR");
    } catch (IOException e) {
      System.err.println("Stopped: " + e.getMessage());
      System.exit(1);
    }
  }

  /** What this JAR itself will ask for updates later. */
  private static Feed live(Path jar) throws IOException {
    return new Feed(URI.create(inside(jar, "source.txt")), Feed.key(inside(jar, "release-key.txt")));
  }

  private static String inside(Path jar, String name) throws IOException {
    try (var zip = new ZipFile(jar.toFile())) {
      var entry = zip.getEntry("metalpearl-keeper/" + name);
      if (entry == null) throw new IOException(jar.getFileName() + " has no " + name + ", so it could never update itself. Make the key first, then build again.");
      return new String(zip.getInputStream(entry).readAllBytes()).strip();
    }
  }

  /**
   * Fills an empty folder with everything a GitHub release needs. The list names the versions that
   * are online already too, since players on older Minecraft versions still need them.
   */
  static List<Release> release(Path keyFile, Path jar, Path folder, Feed live, boolean first, long number) throws IOException, GeneralSecurityException {
    Helper.check(jar);
    var now = Store.describe(jar);
    var probe = "metalpearl".getBytes();
    if (!Feed.signed(probe, signature(keyFile, probe).getBytes(), Feed.key(inside(jar, "release-key.txt"))))
      throw new IOException("This key does not belong to the one inside " + jar.getFileName() + ". Its updates would be refused.");
    var all = new ArrayList<Release>();
    if (first) {
      // Said by mistake, it would drop every older version from the list.
      boolean online;
      try {
        live.list(0);
        online = true;
      } catch (IOException e) {
        online = false;
      }
      if (online) throw new IOException("There is a list online already, so this is not the first release.");
    } else {
      var before = live.list(0);
      if (before.number() >= number) throw new IOException("The list online is newer than this Mac's clock.");
      for (var old : before.releases())
        if (!old.version().equals(now.version())) all.add(old);
        else if (!old.sha256().equals(now.sha256()))
          throw new IOException("Version " + now.version() + " is online already with other contents. Raise the version.");
    }
    all.addFirst(new Release(now.version(), now.minecraft(), now.loader(), now.java(), now.size(), now.sha256(),
        "../../download/v" + now.version() + "/metalpearl-" + now.version() + ".jar"));
    Files.createDirectories(folder);
    try (var files = Files.list(folder)) {
      if (files.findAny().isPresent()) throw new IOException(folder + " is not empty.");
    }
    var text = text(number, all);
    Feed.parse(text);
    Files.copy(jar, folder.resolve("metalpearl-" + now.version() + ".jar"));
    sign(keyFile, folder, text);
    return all;
  }

  /** Reads the list and this version's file the way a player's keeper does. */
  static String verify(Feed live, Path jar) throws IOException {
    var here = Store.describe(jar);
    var list = live.list(0);
    var there = list.releases().stream().filter(r -> r.version().equals(here.version())).findFirst()
        .orElseThrow(() -> new IOException("Version " + here.version() + " is not in the list online."));
    if (!there.sha256().equals(here.sha256())) throw new IOException("Version " + here.version() + " online is another file than the one here.");
    var folder = Files.createTempDirectory("metalpearl-verify");
    try {
      live.download(there, folder.resolve("metalpearl.jar"));
      Helper.check(folder.resolve("metalpearl.jar"));
    } finally {
      Files.deleteIfExists(folder.resolve("metalpearl.jar"));
      Files.delete(folder);
    }
    return "Version " + here.version() + " is online, signed, and downloads as it should. Versions in the list: " + list.releases().stream().map(Release::version).toList();
  }

  /** Writes a new private key that only its owner can read, and returns the public one. */
  static PublicKey key(Path file) throws IOException, GeneralSecurityException {
    var pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
    Files.createFile(file, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
    Files.writeString(file, Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded()) + "\n");
    return pair.getPublic();
  }

  /** For the tests: writes releases.txt and its signature. Prefix is where the JARs lie, seen from the list. */
  static void list(Path keyFile, Path folder, long number, List<Path> jars, String prefix) throws IOException, GeneralSecurityException {
    var all = new ArrayList<Release>();
    for (var jar : jars) {
      Helper.check(jar);
      var r = Store.describe(jar);
      all.add(new Release(r.version(), r.minecraft(), r.loader(), r.java(), r.size(), r.sha256(), prefix + r.file()));
    }
    var text = text(number, all);
    Feed.parse(text);
    sign(keyFile, folder, text);
  }

  private static String text(long number, List<Release> releases) {
    var text = new StringBuilder(Feed.HEADER + "\nnumber " + number + "\n");
    for (var r : releases)
      text.append("version=" + r.version() + " minecraft=" + String.join(",", r.minecraft()) + " loader=" + r.loader() + " java=" + r.java()
          + " size=" + r.size() + " sha256=" + r.sha256() + " file=" + r.file() + "\n");
    return text.toString();
  }

  static void sign(Path keyFile, Path folder, String text) throws IOException, GeneralSecurityException {
    Files.writeString(folder.resolve("releases.txt"), text);
    Files.writeString(folder.resolve("releases.txt.sig"), signature(keyFile, text.getBytes()) + "\n");
  }

  private static String signature(Path keyFile, byte[] bytes) throws IOException, GeneralSecurityException {
    var secret = new PKCS8EncodedKeySpec(Base64.getDecoder().decode(Files.readString(keyFile).strip()));
    var signature = Signature.getInstance("Ed25519");
    signature.initSign(KeyFactory.getInstance("Ed25519").generatePrivate(secret));
    signature.update(bytes);
    return Base64.getEncoder().encodeToString(signature.sign());
  }
}
