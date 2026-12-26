package dev.metalpearl.pack;

import java.nio.*;

/**
 * Memory a pack asks for by a line such as {@code bufferObject.0 = 1024}. All its programs read and
 * write it as they like, and it keeps what is in it from frame to frame.
 *
 * @param bytes its size, or its size for each pixel if it follows the screen
 * @param width in screens, or 0 if the size is fixed
 * @param contents what it starts with, or null for zeros
 */
record Storage(long bytes, float width, float height, ByteBuffer contents) {
  /** What the documentation allows, and also the number of slots the game leaves free for them. */
  static final int MOST = 9;

  /** What shaders may count on is a hundredth of this. */
  private static final long LARGEST = 8L << 30;

  /**
   * Reads the value of such a line. Returns null if it makes no sense.
   *
   * @throws PackException if its file is missing or too large
   */
  static Storage of(PackFiles files, String value) throws PackException {
    var words = value.strip().split("\\s+");
    if (!words[0].matches("\\d{1,10}")) return null;
    long bytes = Long.parseLong(words[0]);
    if (bytes > LARGEST) return null;
    if (words.length == 1) return new Storage(bytes, 0, 0, null);
    if (words.length == 2) {
      var path = words[1].replaceFirst("^/+", "");
      var contents = files.bytes(path);
      if (contents == null) throw new PackException("There is no " + path);
      if (contents.length > bytes) throw new PackException(path + " is larger than its buffer");
      // Copies on the GPU go by four bytes.
      var out = ByteBuffer.allocateDirect(contents.length + 3 & ~3).order(ByteOrder.nativeOrder());
      return new Storage(bytes, 0, 0, out.put(contents).clear());
    }
    if (words.length != 4 || !words[1].matches("true|false")) return null;
    for (int i = 2; i < 4; i++) if (!words[i].matches("\\d{1,2}(\\.\\d*)?|\\.\\d+")) return null;
    return words[1].equals("false")
        ? new Storage(bytes, 0, 0, null)
        : new Storage(bytes, Float.parseFloat(words[2]), Float.parseFloat(words[3]), null);
  }

  boolean relative() {
    return width > 0 && height > 0;
  }

  long size(int screenWidth, int screenHeight) {
    return relative()
        ? bytes * (long) (int) (screenWidth * width) * (int) (screenHeight * height)
        : bytes;
  }
}
