package dev.metalpearl.pack;

import dev.metalpearl.Hooks;
import com.mojang.blaze3d.vertex.SectionBufferBuilder;
import java.lang.invoke.*;
import net.minecraft.core.Direction;

/**
 * Fabric API lets mods make faces the game has no words for, and then draws all terrain itself. It
 * may not be installed, so its classes are only looked up here.
 */
public final class FabricFaces {
  /** The define Fabric API gives the terrain shader when every corner has a color of its own. */
  static final String COLORS = "C_EXTENDED_TERRAIN_VERTEX_COLORS";

  private FabricFaces() {}

  /** Only loaded once there is such a face. */
  private static final class Face {
    static final MethodHandle PRETENDED = find("shadeDirectionOverride");
    static final MethodHandle LIGHT = find("lightFace");

    private static MethodHandle find(String name) {
      try {
        var type = Class.forName("net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadView");
        return MethodHandles.publicLookup()
            .findVirtual(type, name, MethodType.methodType(Direction.class))
            .asType(MethodType.methodType(Direction.class, Object.class));
      } catch (ReflectiveOperationException e) {
        throw new IllegalStateException("Fabric API's faces have no " + name, e);
      }
    }
  }

  /** The same as {@link Tags#side(net.minecraft.client.resources.model.geometry.BakedQuad)}. */
  public static int side(Object face) {
    try {
      var pretended = (Direction) Face.PRETENDED.invokeExact(face);
      return Tags.side(pretended == null ? (Direction) Face.LIGHT.invokeExact(face) : pretended);
    } catch (RuntimeException | Error e) {
      throw e;
    } catch (Throwable e) {
      throw new IllegalStateException(e);
    }
  }

  /** Refuses packs if Fabric API draws the terrain and the blocks in it are not known. */
  static void check(boolean extended) throws PackException {
    // Naming the class loads it, and that is when the hooks look for their places.
    if (extended && !Hooks.fabricFaces(SectionBufferBuilder.class))
      throw new PackException(
          "This version of Fabric API draws terrain in a way MetalPearl does not know yet");
  }
}
