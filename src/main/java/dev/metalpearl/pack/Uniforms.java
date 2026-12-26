package dev.metalpearl.pack;

import java.nio.ByteBuffer;
import java.util.*;
import org.joml.*;

/**
 * The values packs may read, laid out once so every program shares a single buffer. Names with mp_
 * stand in for what old OpenGL built into the language.
 */
final class Uniforms {
  record Field(String type, int offset) {}

  static final Map<String, Field> FIELDS = new LinkedHashMap<>();
  static final int SIZE;

  static {
    int offset = 0;
    for (var group :
        List.of(
            "mat4 gbufferModelView gbufferModelViewInverse gbufferPreviousModelView"
                + " gbufferProjection gbufferProjectionInverse gbufferPreviousProjection"
                + " shadowModelView shadowModelViewInverse shadowProjection shadowProjectionInverse"
                + " mp_projection mp_projectionInverse mp_bob",
            "vec4 mp_fogColor mp_fogRange mp_depth mp_sides lightningBoltPosition",
            "vec3 cameraPosition previousCameraPosition sunPosition moonPosition upPosition"
                + " shadowLightPosition skyColor fogColor eyePosition relativeEyePosition"
                + " endFlashPosition cameraPositionFract previousCameraPositionFract"
                + " playerLookVector playerBodyVector vehicleLookVector relativeVehiclePosition"
                + " currentSelectedBlockPos",
            "ivec3 cameraPositionInt previousCameraPositionInt currentDate currentTime",
            "ivec2 eyeBrightness eyeBrightnessSmooth currentYearTime",
            "float viewWidth viewHeight aspectRatio near far frameTime frameTimeCounter sunAngle"
                + " shadowAngle rainStrength eyeAltitude fogStart fogEnd fogDensity wetness"
                + " blindness darknessFactor darknessLightFactor nightVision screenBrightness"
                + " playerMood endFlashIntensity cloudHeight temperature"
                + " rainfall previousEndFlashIntensity thunderStrength constantMood ambientLight"
                + " currentPlayerHealth maxPlayerHealth currentPlayerHunger maxPlayerHunger"
                + " currentPlayerArmor maxPlayerArmor currentPlayerAir maxPlayerAir"
                + " centerDepthSmooth",
            "int frameCounter worldTime worldDay moonPhase isEyeInWater fogMode fogShape"
                + " heldItemId heldItemId2 heldBlockLightValue heldBlockLightValue2 biome"
                + " biome_precipitation biome_category bedrockLevel heightLimit"
                + " logicalHeightLimit currentColorSpace vehicleId currentSelectedBlockId",
            "bool heavyFog hasCeiling hasSkylight firstPersonCamera isSpectator isRightHanded"
                + " isElytraFlying isRiding vehicleInWater feetInWater inSwimmingAnimation"
                + " is_sneaking is_sprinting is_hurt is_burning is_on_ground is_invisible hideGUI")) {
      var words = group.split(" ");
      int size = switch (words[0]) {
        case "mat4" -> 64;
        case "vec3", "ivec3", "vec4" -> 16;
        case "ivec2" -> 8;
        default -> 4;
      };
      for (int i = 1; i < words.length; i++, offset += size)
        FIELDS.put(words[i], new Field(words[0], offset));
    }
    SIZE = (offset + 15) & ~15;
  }

  private Uniforms() {}

  private static int offset(String name, String type) {
    var field = FIELDS.get(name);
    if (field == null || !field.type.equals(type))
      throw new IllegalArgumentException("Uniform " + type + " " + name);
    return field.offset;
  }

  static void put(ByteBuffer out, String name, float value) {
    out.putFloat(offset(name, "float"), value);
  }

  static void put(ByteBuffer out, String name, int value) {
    out.putInt(offset(name, "int"), value);
  }

  static void put(ByteBuffer out, String name, boolean value) {
    out.putInt(offset(name, "bool"), value ? 1 : 0);
  }

  static void put(ByteBuffer out, String name, int x, int y) {
    int at = offset(name, "ivec2");
    out.putInt(at, x).putInt(at + 4, y);
  }

  static void put(ByteBuffer out, String name, Vector3ic value) {
    int at = offset(name, "ivec3");
    out.putInt(at, value.x()).putInt(at + 4, value.y()).putInt(at + 8, value.z());
  }

  static void put(ByteBuffer out, String name, Vector3fc value) {
    int at = offset(name, "vec3");
    out.putFloat(at, value.x()).putFloat(at + 4, value.y()).putFloat(at + 8, value.z());
  }

  static void put(ByteBuffer out, String name, float x, float y, float z, float w) {
    int at = offset(name, "vec4");
    out.putFloat(at, x).putFloat(at + 4, y).putFloat(at + 8, z).putFloat(at + 12, w);
  }

  static void put(ByteBuffer out, String name, Matrix4fc value) {
    value.get(offset(name, "mat4"), out);
  }
}
