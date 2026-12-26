package dev.pearl;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.objectweb.asm.tree.*;
import org.spongepowered.asm.mixin.extensibility.*;

/** Notes which of the optional hooks found their place. */
public final class Hooks implements IMixinConfigPlugin {
  private static volatile boolean fabricFaces;

  /** How often each hook has to be called from Sodium's classes. */
  private static final Map<String, Integer> SODIUM =
      Map.of(
          "pearl$sodiumFormat", 1,
          "pearl$sodiumSize", 1,
          "pearl$sodiumWriter", 1,
          "pearl$sodiumCopy", 1,
          "pearl$sodiumBlock", 1,
          "pearl$sodiumSide", 1,
          "pearl$sodiumFluid", 1,
          "pearl$sodiumFrame", 1,
          "pearl$sodiumFog", 1);

  private static final Map<String, Integer> sodium = new ConcurrentHashMap<>();

  /** The hooks that did not find their place in Sodium. Its classes have to be loaded by now. */
  public static Set<String> missingInSodium() {
    var out = new TreeSet<String>();
    SODIUM.forEach(
        (hook, times) -> {
          if (!times.equals(sodium.get(hook))) out.add(hook);
        });
    return out;
  }

  /**
   * Whether blocks are noted in the faces Fabric API writes.
   *
   * @param builder the class they are written by, which has to be loaded for an answer
   */
  public static boolean fabricFaces(Class<?> builder) {
    return builder != null && fabricFaces;
  }

  @Override
  public void postApply(String target, ClassNode type, String mixin, IMixinInfo info) {
    if (mixin.contains(".Sodium")) {
      for (var method : type.methods)
        for (var hook : SODIUM.keySet())
          if (calls(method, hook)) sodium.merge(hook, 1, Integer::sum);
      return;
    }
    if (!mixin.endsWith(".FabricFaceMixin")) return;
    var writer =
        type.methods.stream()
            .filter(m -> m.name.equals("addQuad") && m.desc.contains("/QuadView;FFFIIJ)"))
            .findAny();
    fabricFaces =
        writer.isPresent()
            && calls(writer.get(), "pearl$fabricSide")
            && calls(writer.get(), "pearl$fabricFace");
  }

  private static boolean calls(MethodNode method, String hook) {
    for (var step : method.instructions)
      if (step instanceof MethodInsnNode call && call.name.endsWith(hook)) return true;
    return false;
  }

  @Override
  public void onLoad(String mixins) {}

  @Override
  public String getRefMapperConfig() {
    return null;
  }

  @Override
  public boolean shouldApplyMixin(String target, String mixin) {
    return true;
  }

  @Override
  public void acceptTargets(Set<String> mine, Set<String> others) {}

  @Override
  public List<String> getMixins() {
    return null;
  }

  @Override
  public void preApply(String target, ClassNode type, String mixin, IMixinInfo info) {}
}
