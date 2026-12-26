package dev.metalpearl.pack;

import java.nio.ByteBuffer;
import java.time.LocalDateTime;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Projection;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.util.*;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.*;
import org.joml.*;

/** Turns Minecraft's camera and world state into the values packs expect. */
final class Frame {
  private static final float NEAR = 0.05f;
  private static final int WRAP = 720720;
  private static final int LINEAR = 9729; // GL_LINEAR

  private final Matrix4f modelView = new Matrix4f();
  private final Matrix4f projection = new Matrix4f();
  private final Matrix4f bob = new Matrix4f();
  private final Matrix4f previousModelView = new Matrix4f();
  private final Matrix4f previousProjection = new Matrix4f();
  private final Projection eye = new Projection();
  private final Light light;
  private final Lag lag;
  private final Ids ids;
  private final Rules rules;
  private final double[] calculated;
  final Matrix4f shadowView = new Matrix4f();
  final Matrix4f shadowProjection = new Matrix4f();
  private final Vector3f camera = new Vector3f();
  private final Vector3f previousCamera = new Vector3f();
  // The same in two parts, which stay exact far away from the middle of the world.
  private final Vector3i block = new Vector3i();
  private final Vector3i previousBlock = new Vector3i();
  private final Vector3f inBlock = new Vector3f();
  private final Vector3f previousInBlock = new Vector3f();
  private int frames;
  private float seconds;
  private float wetness = Float.NaN;
  private final Vector2f eyes = new Vector2f(Float.NaN);
  private float focus = Float.NaN;
  private long last;
  private float flashed;
  private float mood;
  private float constantMood;

  /**
   * How far some values stay behind the world, as constants in the pack's shaders.
   *
   * @param wetness the ticks in which the ground gets half as wet after the rain
   * @param dryness the ticks in which it gets half as dry during the rain
   * @param eyes the ticks in which eyes get half used to the light
   * @param focus the ticks in which they get half used to a distance
   */
  record Lag(float wetness, float dryness, float eyes, float focus) {
    static Lag of(Map<String, String> settings, List<String> notes) {
      return new Lag(
          Light.number(settings, "wetnessHalflife", 600, 0, 1e6f, notes),
          Light.number(settings, "drynessHalflife", 200, 0, 1e6f, notes),
          Light.number(settings, "eyeBrightnessHalflife", 10, 0, 1e6f, notes),
          Light.number(settings, "centerDepthHalflife", 1, 0, 1e6f, notes));
    }

    /** Where a value is some seconds later. It starts at the first one it is asked to follow. */
    static float follow(float now, float to, float halflife, float seconds) {
      if (Float.isNaN(now) || halflife <= 0) return to;
      return to + (now - to) * (float) java.lang.Math.pow(0.5, seconds * 20 / halflife);
    }
  }

  Frame(Pack pack) {
    light = pack.light();
    lag = pack.lag();
    ids = pack.ids();
    rules = pack.rules();
    calculated = rules.values().start();
    float reach = light.distance();
    shadowProjection.setOrtho(-reach, reach, -reach, reach, Light.NEAR, Light.FAR);
  }

  /** Where the sun is on its way around, from 0 at sunrise. The day ends at a half. */
  private static float turn(float sunAngle) {
    return Mth.positiveModulo(sunAngle / Mth.TWO_PI + 0.25f, 1);
  }

  /** Same turns as Minecraft's own sun: noon is straight up at angle 0. */
  static Vector3f sun(float angle, Light light) {
    return new Vector3f(0, 100, 0)
        .rotateX(angle)
        .rotateZ((float) java.lang.Math.toRadians(light.sunPath()))
        .rotateY(-Mth.HALF_PI);
  }

  /** Where the game's sky draws the flash in the End, from its two angles in degrees. */
  static Vector3f flash(float x, float y) {
    return new Vector3f(0, 100, 0)
        .rotateX((float) java.lang.Math.toRadians(-90 - x))
        .rotateY((float) java.lang.Math.toRadians(180 - y));
  }

  /** The world seen from the sun, or from the moon at night, with the camera in the middle. */
  static void shadowView(Matrix4f out, float sunAngle, Light light, double x, double y, double z) {
    float angle = turn(sunAngle) <= 0.5f ? sunAngle : sunAngle + Mth.PI;
    out.translation(0, 0, -Light.BACK)
        .rotateX(Mth.HALF_PI)
        .rotateZ(-angle)
        .rotateX((float) java.lang.Math.toRadians(light.sunPath()));
    // Moving in steps keeps shadow edges still while the camera walks.
    double step = light.interval();
    if (step > 0)
      out.translate(
          (float) (Mth.positiveModulo(x, step) - step / 2),
          (float) (Mth.positiveModulo(y, step) - step / 2),
          (float) (Mth.positiveModulo(z, step) - step / 2));
  }

  /**
   * Minecraft's projection has reversed depth from 1 to 0. OpenGL packs expect -1 to 1, which is
   * w - 2z in clip space.
   */
  static Matrix4f openGl(Matrix4fc reversed) {
    return new Matrix4f(
            1, 0, 0, 0,
            0, 1, 0, 0,
            0, 0, -2, 0,
            0, 0, 1, 1)
        .mul(reversed);
  }

  /**
   * Reads the camera. Minecraft folds view bobbing into the matrix it draws with, but packs rebuild
   * positions from a plain projection, so the bobbing moves to the model view matrix.
   */
  void update(LevelRenderState level, Matrix4fc drawn) {
    previousModelView.set(modelView);
    previousProjection.set(projection);
    previousCamera.set(camera);
    previousBlock.set(block);
    previousInBlock.set(inBlock);
    var state = level.cameraRenderState;
    projection.set(openGl(state.projectionMatrix));
    state.projectionMatrix.invert(bob).mul(drawn);
    bob.mul(state.viewRotationMatrix, modelView);
    camera.set((float) state.pos.x, (float) state.pos.y, (float) state.pos.z);
    block.set(Mth.floor(state.pos.x), Mth.floor(state.pos.y), Mth.floor(state.pos.z));
    inBlock.set(Mth.frac(state.pos.x), Mth.frac(state.pos.y), Mth.frac(state.pos.z));
    shadowView(
        shadowView, level.skyRenderState.sunAngle, light, state.pos.x, state.pos.y, state.pos.z);
    if (last == 0) {
      previousModelView.set(modelView);
      previousProjection.set(projection);
      previousCamera.set(camera);
      previousBlock.set(block);
      previousInBlock.set(inBlock);
    }
  }

  /** Turns places seen from the camera into the picture. */
  Matrix4f picture() {
    return projection.mul(modelView, new Matrix4f());
  }

  /** What the game draws the hand and things covering the eyes with, whatever the field of view. */
  Matrix4f hand(LevelRenderState level, int width, int height) {
    var state = level.cameraRenderState;
    eye.setupPerspective(NEAR, state.depthFar, state.hudFov, width, height);
    return eye.getMatrix(new Matrix4f());
  }

  /**
   * Presses the hand into a thin slice right at the camera, so nothing in the world cuts through it.
   * OpenGL scales its clip depth from -1 to 1 by this, and packs know the hand by the result.
   */
  static Matrix4f pressed(Matrix4fc reversed) {
    return new Matrix4f(
            1, 0, 0, 0,
            0, 1, 0, 0,
            0, 0, Pack.HAND_DEPTH, 0,
            0, 0, (1 - Pack.HAND_DEPTH) / 2, 1)
        .mul(reversed);
  }

  /** The matrices geometry is drawn with. The hand has its own projection and no bobbing. */
  static void drawn(ByteBuffer out, Matrix4fc reversed, Matrix4fc bob) {
    var projection = openGl(reversed);
    Uniforms.put(out, "mp_projection", projection);
    Uniforms.put(out, "mp_projectionInverse", projection.invert());
    Uniforms.put(out, "mp_bob", bob);
    // Minecraft's depth as a straight line over w, which is the distance along the view.
    Uniforms.put(out, "mp_depth", -reversed.m22(), reversed.m32(), 0, 0);
  }

  /** The matrices the shadow map is drawn with. */
  void drawnFromSun(ByteBuffer out) {
    Uniforms.put(out, "mp_projection", shadowProjection);
    Uniforms.put(out, "mp_projectionInverse", shadowProjection.invert(new Matrix4f()));
    Uniforms.put(out, "mp_bob", new Matrix4f());
  }

  private static int glow(ItemStack stack) {
    return stack.getItem() instanceof BlockItem item
        ? item.getBlock().defaultBlockState().getLightEmission()
        : 0;
  }

  /**
   * @param seen the depth in the middle of the picture before, or 0 if nobody looked
   */
  void write(ByteBuffer out, LevelRenderState level, int width, int height, float seen) {
    var mc = Minecraft.getInstance();
    long now = System.nanoTime();
    float elapsed = last == 0 ? 0 : (now - last) / 1e9f;
    last = now;
    seconds = (seconds + elapsed) % 3600;

    Uniforms.put(out, "gbufferModelView", modelView);
    Uniforms.put(out, "gbufferModelViewInverse", modelView.invert(new Matrix4f()));
    Uniforms.put(out, "gbufferPreviousModelView", previousModelView);
    Uniforms.put(out, "gbufferProjection", projection);
    Uniforms.put(out, "gbufferProjectionInverse", projection.invert(new Matrix4f()));
    Uniforms.put(out, "gbufferPreviousProjection", previousProjection);
    Uniforms.put(out, "shadowModelView", shadowView);
    Uniforms.put(out, "shadowModelViewInverse", shadowView.invert(new Matrix4f()));
    Uniforms.put(out, "shadowProjection", shadowProjection);
    Uniforms.put(out, "shadowProjectionInverse", shadowProjection.invert(new Matrix4f()));
    Uniforms.put(out, "cameraPosition", camera);
    Uniforms.put(out, "previousCameraPosition", previousCamera);
    Uniforms.put(out, "cameraPositionInt", block);
    Uniforms.put(out, "cameraPositionFract", inBlock);
    Uniforms.put(out, "previousCameraPositionInt", previousBlock);
    Uniforms.put(out, "previousCameraPositionFract", previousInBlock);

    var sky = level.skyRenderState;
    var sun = sun(sky.sunAngle, light);
    modelView.transformDirection(sun);
    float turn = turn(sky.sunAngle);
    boolean day = turn <= 0.5f;
    var moon = sun.negate(new Vector3f());
    Uniforms.put(out, "sunPosition", sun);
    Uniforms.put(out, "moonPosition", moon);
    Uniforms.put(out, "shadowLightPosition", day ? sun : moon);
    Uniforms.put(out, "upPosition", modelView.transformDirection(new Vector3f(0, 100, 0)));
    Uniforms.put(out, "sunAngle", turn);
    Uniforms.put(out, "shadowAngle", day ? turn : turn - 0.5f);
    Uniforms.put(out, "moonPhase", sky.moonPhase == null ? 0 : sky.moonPhase.index());
    Uniforms.put(out, "skyColor", sky.skyColor == null ? new Vector3f() : sky.skyColor);

    var state = level.cameraRenderState;
    drawn(out, state.projectionMatrix, bob);
    var data = state.fogData;
    var fog = data.color;
    Uniforms.put(out, "fogColor", new Vector3f(fog.x, fog.y, fog.z));
    // Packs know one linear fog. Minecraft has two, so the nearer one wins.
    boolean near = data.environmentalEnd < data.renderDistanceEnd;
    float start = near ? data.environmentalStart : data.renderDistanceStart;
    float end = near ? data.environmentalEnd : data.renderDistanceEnd;
    Uniforms.put(out, "fogStart", start);
    Uniforms.put(out, "fogEnd", end);
    Uniforms.put(out, "fogMode", LINEAR);
    // Haze lies around the camera like a ball, and the end of the world like a cylinder.
    Uniforms.put(out, "fogShape", near ? 0 : 1);
    Uniforms.put(out, "mp_fogColor", fog.x, fog.y, fog.z, 1);
    Uniforms.put(out, "mp_fogRange", start, end, 0, 1 / java.lang.Math.max(end - start, 1e-3f));
    Uniforms.put(
        out,
        "isEyeInWater",
        switch (state.fogType) {
          case WATER -> 1;
          case LAVA -> 2;
          case POWDER_SNOW -> 3;
          default -> 0;
        });
    Uniforms.put(out, "eyeAltitude", camera.y);
    Uniforms.put(out, "viewWidth", (float) width);
    Uniforms.put(out, "viewHeight", (float) height);
    Uniforms.put(out, "aspectRatio", (float) width / height);
    Uniforms.put(out, "near", NEAR);
    Uniforms.put(out, "far", mc.options.getEffectiveRenderDistance() * 16f);
    Uniforms.put(out, "frameTime", elapsed);
    Uniforms.put(out, "frameTimeCounter", seconds);
    Uniforms.put(out, "frameCounter", frames);
    if (seen > 0) focus = Lag.follow(focus, seen, lag.focus, elapsed);
    Uniforms.put(out, "centerDepthSmooth", Float.isNaN(focus) ? 1 : focus);
    Uniforms.put(out, "hideGUI", mc.gui.hud.isHidden());
    frames = (frames + 1) % WRAP;

    if (mc.player != null) {
      var main = mc.player.getMainHandItem();
      var other = mc.player.getOffhandItem();
      Uniforms.put(out, "heldItemId", ids.item(main.getItem()));
      Uniforms.put(out, "heldItemId2", ids.item(other.getItem()));
      // Old packs know one hand, so the brighter one counts unless the pack looks at both.
      boolean one = rules.on("oldHandLight");
      Uniforms.put(
          out, "heldBlockLightValue", one ? java.lang.Math.max(glow(main), glow(other)) : glow(main));
      Uniforms.put(out, "heldBlockLightValue2", glow(other));
    }
    if (mc.level == null) return;
    surroundings(out, level, elapsed);
    if (mc.player != null) player(out, mc, level);
    var sides = mc.level.cardinalLighting();
    Uniforms.put(out, "mp_sides", sides.down(), sides.up(), sides.north(), sides.west());
    long time = mc.level.getOverworldClockTime();
    Uniforms.put(out, "worldTime", (int) java.lang.Math.floorMod(time, 24000L));
    Uniforms.put(out, "worldDay", (int) java.lang.Math.floorDiv(time, 24000L));
    float rain = mc.level.getRainLevel(level.worldPartialTicks);
    wetness = Lag.follow(wetness, rain, rain > wetness ? lag.dryness : lag.wetness, elapsed);
    Uniforms.put(out, "rainStrength", rain);
    Uniforms.put(out, "wetness", wetness);
    // The pack's own numbers build on all of these.
    rules.values().run(calculated, out, elapsed);
  }

  /** What surrounds the eyes that see the world, and what clouds them. */
  private void surroundings(ByteBuffer out, LevelRenderState level, float elapsed) {
    var mc = Minecraft.getInstance();
    float partial = level.worldPartialTicks;
    var game = mc.gameRenderer.gameRenderState();
    var lightmap = game.lightmapRenderState;
    Uniforms.put(out, "nightVision", lightmap.nightVisionEffectIntensity);
    Uniforms.put(out, "darknessLightFactor", lightmap.darknessEffectScale);
    Uniforms.put(out, "screenBrightness", mc.options.gamma().get().floatValue());
    // Only the End has one. The sky's own copy of it stays behind when the player leaves.
    var flash = mc.level.endFlashState();
    Uniforms.put(out, "previousEndFlashIntensity", flashed);
    flashed = flash == null ? 0 : flash.getIntensity(partial);
    Uniforms.put(out, "endFlashIntensity", flashed);
    Uniforms.put(
        out,
        "endFlashPosition",
        flash == null
            ? new Vector3f()
            : modelView.transformDirection(flash(flash.getXAngle(), flash.getYAngle())));
    float bolt = 0;
    var place = new Vector3f();
    for (var thing : mc.level.entitiesForRendering())
      if (thing instanceof LightningBolt) {
        bolt = 1;
        place.set(thing.position().subtract(level.cameraRenderState.pos).toVector3f());
      }
    Uniforms.put(out, "lightningBoltPosition", place.x, place.y, place.z, bolt);
    Uniforms.put(out, "heavyFog", mc.gui.hud.getBossOverlay().shouldCreateWorldFog());
    // Packs expect no number at all where there are no clouds.
    boolean clouds = ARGB.alpha(level.cloudColor) > 0;
    Uniforms.put(out, "cloudHeight", clouds ? level.cloudHeight : Float.NaN);
    var dimension = mc.level.dimensionType();
    Uniforms.put(out, "ambientLight", dimension.ambientLight());
    Uniforms.put(out, "hasCeiling", dimension.hasCeiling());
    Uniforms.put(out, "hasSkylight", dimension.hasSkyLight());
    Uniforms.put(out, "bedrockLevel", dimension.minY());
    Uniforms.put(out, "heightLimit", dimension.height());
    Uniforms.put(out, "logicalHeightLimit", dimension.logicalHeight());
    Uniforms.put(out, "thunderStrength", mc.level.getThunderLevel(partial));
    Uniforms.put(out, "firstPersonCamera", level.cameraRenderState.isFirstPerson);
    var now = LocalDateTime.now();
    Uniforms.put(
        out, "currentDate", new Vector3i(now.getYear(), now.getMonthValue(), now.getDayOfMonth()));
    Uniforms.put(
        out, "currentTime", new Vector3i(now.getHour(), now.getMinute(), now.getSecond()));
    int gone = (now.getDayOfYear() - 1) * 86400 + now.toLocalTime().toSecondOfDay();
    Uniforms.put(out, "currentYearTime", gone, now.toLocalDate().lengthOfYear() * 86400 - gone);

    var entity = mc.getCameraEntity();
    if (entity == null) return;
    var from = level.cameraRenderState.pos;
    boolean inside = level.cameraRenderState.isFirstPerson;
    var eye = inside ? from : entity.getEyePosition(partial);
    Uniforms.put(out, "eyePosition", new Vector3f((float) eye.x, (float) eye.y, (float) eye.z));
    var away = from.subtract(eye);
    Uniforms.put(
        out, "relativeEyePosition", new Vector3f((float) away.x, (float) away.y, (float) away.z));
    var at = BlockPos.containing(eye);
    int block = mc.level.getBrightness(LightLayer.BLOCK, at) * 16;
    int sky = mc.level.getBrightness(LightLayer.SKY, at) * 16;
    eyes.set(
        Lag.follow(eyes.x, block, lag.eyes, elapsed), Lag.follow(eyes.y, sky, lag.eyes, elapsed));
    Uniforms.put(out, "eyeBrightness", block, sky);
    Uniforms.put(
        out,
        "eyeBrightnessSmooth",
        java.lang.Math.round(eyes.x),
        java.lang.Math.round(eyes.y));
    var biome = mc.level.getBiome(at);
    Uniforms.put(
        out,
        "biome",
        biome.unwrapKey().map(k -> Values.biome(k.identifier().getPath())).orElse(-1));
    Uniforms.put(
        out,
        "biome_precipitation",
        switch (biome.value().getPrecipitationAt(at, mc.level.getSeaLevel())) {
          case NONE -> 0;
          case RAIN -> 1;
          case SNOW -> 2;
        });
    Uniforms.put(out, "temperature", biome.value().getBaseTemperature());
    Uniforms.put(out, "rainfall", Climate.rainfall(biome.value()));
    Uniforms.put(out, "biome_category", Climate.kind(biome));

    float blindness = 0;
    float darkness = 0;
    if (entity instanceof LivingEntity living) {
      darkness = living.getEffectBlendFactor(MobEffects.DARKNESS, partial);
      // It clears up over its last second, like the game's own fog.
      var blind = living.getEffect(MobEffects.BLINDNESS);
      if (blind != null)
        blindness =
            blind.isInfiniteDuration() ? 1 : java.lang.Math.min(blind.getDuration() / 20f, 1);
    }
    Uniforms.put(out, "blindness", blindness);
    Uniforms.put(out, "darknessFactor", darkness);
  }

  /** How the player is doing. Those who cannot be hurt have no health to show. */
  private void player(ByteBuffer out, Minecraft mc, LevelRenderState level) {
    var player = mc.player;
    float partial = level.worldPartialTicks;
    Uniforms.put(out, "playerMood", player.getCurrentMood());
    constantMood = constantMood(constantMood, mood, player.getCurrentMood());
    mood = player.getCurrentMood();
    Uniforms.put(out, "constantMood", constantMood);

    boolean mortal = !player.isCreative() && !player.isSpectator();
    share(out, "PlayerHealth", player.getHealth(), player.getMaxHealth(), mortal, mortal);
    share(out, "PlayerAir", player.getAirSupply(), player.getMaxAirSupply(), mortal, mortal);
    share(out, "PlayerHunger", player.getFoodData().getFoodLevel(), 20, mortal, true);
    share(out, "PlayerArmor", player.getArmorValue(), 50, mortal, true);

    Uniforms.put(out, "isSpectator", player.isSpectator());
    Uniforms.put(out, "isRightHanded", player.getMainArm() == HumanoidArm.RIGHT);
    Uniforms.put(out, "isElytraFlying", player.isFallFlying());
    Uniforms.put(out, "feetInWater", player.isInWater());
    Uniforms.put(out, "inSwimmingAnimation", player.isVisuallySwimming());
    Uniforms.put(out, "is_sneaking", player.isCrouching());
    Uniforms.put(out, "is_sprinting", player.isSprinting());
    Uniforms.put(out, "is_hurt", player.hurtTime > 0);
    Uniforms.put(out, "is_burning", player.isOnFire());
    Uniforms.put(out, "is_on_ground", player.onGround());
    Uniforms.put(out, "is_invisible", player.isInvisible() || player.isSpectator());
    var look = player.getViewVector(partial).toVector3f();
    Uniforms.put(out, "playerLookVector", look);
    // The documentation says that both are the same.
    Uniforms.put(out, "playerBodyVector", look);

    var vehicle = player.getVehicle();
    Uniforms.put(out, "isRiding", vehicle != null);
    if (vehicle != null) {
      Uniforms.put(out, "vehicleId", ids.entity(vehicle.getType()) & 0xffff);
      Uniforms.put(out, "vehicleInWater", vehicle.isInWater());
      Uniforms.put(out, "vehicleLookVector", vehicle.getViewVector(partial).toVector3f());
      var away = level.cameraRenderState.pos.subtract(vehicle.getPosition(partial));
      Uniforms.put(out, "relativeVehiclePosition", away.toVector3f());
    }
    var center = new Vector3f(-256);
    int id = 0;
    if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
      id = java.lang.Math.max(ids.block(mc.level.getBlockState(hit.getBlockPos())), 0);
      center =
          Vec3.atCenterOf(hit.getBlockPos()).subtract(level.cameraRenderState.pos).toVector3f();
    }
    Uniforms.put(out, "currentSelectedBlockId", id);
    Uniforms.put(out, "currentSelectedBlockPos", center);
  }

  /** Something that is used up, from full to empty, and how much full is. */
  private static void share(
      ByteBuffer out, String name, float left, float full, boolean shown, boolean fullShown) {
    Uniforms.put(out, "current" + name, shown ? left / full : -1);
    Uniforms.put(out, "max" + name, fullShown ? full : -1);
  }

  /** The mood starts over when it has reached its top. This one stays there until it gets better. */
  static float constantMood(float constant, float before, float mood) {
    boolean startsOver = before - mood > 0.5f;
    return org.joml.Math.clamp(0f, 1f, startsOver ? 1 : constant + mood - before);
  }
}
