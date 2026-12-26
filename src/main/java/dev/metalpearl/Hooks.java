package dev.metalpearl;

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
          "metalpearl$sodiumFormat", 1,
          "metalpearl$sodiumSize", 1,
          "metalpearl$sodiumWriter", 1,
          "metalpearl$sodiumCopy", 1,
          "metalpearl$sodiumBlock", 1,
          "metalpearl$sodiumSide", 1,
          "metalpearl$sodiumFluid", 1,
          "metalpearl$sodiumFrame", 1,
          "metalpearl$sodiumFog", 1);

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
            && calls(writer.get(), "metalpearl$fabricSide")
            && calls(writer.get(), "metalpearl$fabricFace");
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
