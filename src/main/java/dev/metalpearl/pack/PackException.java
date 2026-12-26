package dev.metalpearl.pack;

/** A shader pack problem, worded for the person who installed the pack. */
public sealed class PackException extends Exception permits Program.Undeclared {
  PackException(String message) {
    super(message);
  }

  PackException(String message, Throwable cause) {
    super(message, cause);
  }
}
