package dev.pearl.pack;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.*;
import dev.pearl.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.stream.Stream;
import java.util.zip.*;
import javax.imageio.ImageIO;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.joml.*;
import org.lwjgl.system.MemoryUtil;

/** Loads good and broken packs without a GPU. Run with ./gradlew packTest. */
public final class PackTest {
  private static final Path FIXTURES = Path.of("src/test/resources/shaderpacks");
  private static final float NO_LIMIT = Float.POSITIVE_INFINITY;
  private static final String PASS = "void main() { gl_FragColor = vec4(1.0); }";

  public static void main(String[] args) throws Exception {
    // Ids need the game's lists of blocks, mobs and items.
    net.minecraft.SharedConstants.tryDetectVersion();
    net.minecraft.server.Bootstrap.bootStrap();
    // No test touches what another one uses, so they run side by side.
    var tests =
        List.<Test>of(
            PackTest::tinyPackLoads,
            PackTest::idsPackLoads,
            PackTest::idFilesFollowTheirRules,
            PackTest::tagsAreGroupsOfNames,
            PackTest::idsReachTheShaders,
            PackTest::tagsStayInTheirByte,
            PackTest::fabricFacesKeepBlockAndColor,
            PackTest::hooksLeaveRoomForOthers,
            PackTest::sodiumTerrainCompiles,
            PackTest::ownImagesLoad,
            PackTest::conditionsAreForgiving,
            PackTest::ownFunctionsMayTakeOldNames,
            PackTest::forgottenPartsAreFilledIn,
            PackTest::worldProgramsReadTheirTexture,
            PackTest::packsFocus,
            PackTest::matricesTravelOneByOne,
            PackTest::yesAndNoAreNumbers,
            PackTest::picturesEndWhereBuffersBegin,
            PackTest::timesZeroIsZero,
            PackTest::forgottenVariablesAreZero,
            PackTest::facesOfMobsHaveAMiddle,
            PackTest::geometryProgramsRun,
            PackTest::geometryProgramsMayDrawNothing,
            PackTest::geometryProgramsMayFail,
            PackTest::ownOutputsAreNotTested,
            PackTest::constantArgumentsAreFolded,
            PackTest::passesKeepWhatTheyLeaveOut,
            PackTest::crowdedPassesReadByTwoNames,
            PackTest::screenPassesReadTheFirstBuffer,
            PackTest::packsMayShineThemselves,
            PackTest::formatsAreKept,
            PackTest::memoryIsShared,
            PackTest::buffersFormGroups,
            PackTest::irisValuesExist,
            PackTest::settingsPackLoads,
            PackTest::optionsFollowThePlayer,
            PackTest::profilesSetOptions,
            PackTest::rulesFollowTheFile,
            PackTest::oddRulesAreReported,
            PackTest::valuesPackLoads,
            PackTest::picturesTakeTheirPlace,
            PackTest::oddPicturesAreReported,
            PackTest::rawTexturesLoad,
            PackTest::skyTakesItsPrograms,
            PackTest::whatIsOnlySeenTakesItsPrograms, PackTest::blockModelsTakeTheirPrograms, PackTest::shadowsComeInSmallerSizes, PackTest::menusFollowThePack, PackTest::choicesArePickedOnce,
            PackTest::inputsNeedNoDeclaration,
            PackTest::packedNumbersStayWhole,
            PackTest::computePassesLoad,
            PackTest::lightsPackLoads,
            PackTest::biomesHaveCategories,
            PackTest::biomesKeepTheirNumbers,
            PackTest::modernGlslTranslates,
            PackTest::switchesCountWhereverTheyAreRead,
            PackTest::valuesAreCalculated,
            PackTest::valuesFollowSlowly,
            PackTest::oddValuesAreReported,
            PackTest::shadersReadValues,
            PackTest::defaultsAreKept,
            PackTest::atlasHasASize,
            PackTest::dimensionsPickTheirFolder,
            PackTest::worldPackLoads,
            PackTest::deferredPackLoads,
            PackTest::passesRunInOrder,
            PackTest::handsPickTheirProgram,
            PackTest::handComesFirst,
            PackTest::worldProgramsFallBack,
            PackTest::shadowPackLoads,
            PackTest::shadowsFollowThePack,
            PackTest::sectionsAreCutIntoRepeats,
            PackTest::shadowTerrainReadsTheTable,
            PackTest::sunCastsShadows,
            PackTest::farTerrainCastsShadows,
            PackTest::onlySeenShadowsAreDrawn,
            PackTest::packsChooseWhatIsDrawn,
            PackTest::oldWorldGlslTranslates,
            PackTest::zipMatchesFolder,
            PackTest::includesStayInside,
            PackTest::errorsNameFileAndLine,
            PackTest::oldGlslTranslates,
            PackTest::settingsFollowConditions,
            PackTest::unsupportedPartsAreReported,
            PackTest::declaringIsNotReading,
            PackTest::longShadersCompile,
            PackTest::signedBuffersLoad,
            PackTest::loaderOutlivesErrors,
            PackTest::loaderFollowsChanges,
            PackTest::loaderFollowsThePlayer,
            PackTest::loaderCompilesAhead,
            PackTest::depthMatchesOpenGl);
    try (var threads = Executors.newFixedThreadPool(4)) {
      var results = tests.stream().map(t -> threads.submit(() -> { t.run(); return null; })).toList();
      Throwable first = null;
      for (var result : results)
        try {
          result.get();
        } catch (java.util.concurrent.ExecutionException e) {
          if (first == null) first = e.getCause();
          else first.addSuppressed(e.getCause());
        }
      if (first != null) throw new AssertionError("Pack tests failed", first);
    }
    System.out.println("Pack tests passed");
  }

  private interface Test {
    void run() throws Exception;
  }

  private static void tinyPackLoads() throws Exception {
    var pack = Pack.load(FIXTURES, "tiny", Worlds.OVERWORLD);
    check(pack.passes().stream().map(Program::name).toList().equals(List.of("composite", "final")),
        "pass order");
    var composite = pack.passes().getFirst();
    check(composite.targets().equals(List.of(1, 2)), "targets " + composite.targets());
    check(composite.samplers().keySet().equals(Set.of("colortex0", "colortex1", "depthtex0")),
        "samplers");
    check(pack.targets().get(0).equals(new Pack.Target(GpuFormat.RGBA8_UNORM, true)), "colortex0");
    check(pack.targets().get(1).equals(new Pack.Target(GpuFormat.RGBA16_FLOAT, false)), "history");
    check(pack.targets().get(2).equals(new Pack.Target(GpuFormat.R32_FLOAT, true)), "colortex2");
    check(pack.notes().isEmpty(), "notes " + pack.notes());
  }

  private static void idsPackLoads() throws Exception {
    var pack = Pack.load(FIXTURES, "ids", Worlds.OVERWORLD);
    var ids = pack.ids();
    // Only one of its other views shows the shadow map.
    check(pack.notes().equals(List.of("No program reads the shadow map, so it is not drawn")),
        "notes " + pack.notes());
    check(ids.block(Blocks.STONE.defaultBlockState()) == 1
        && ids.block(Blocks.SHORT_GRASS.defaultBlockState()) == 1, "continued line");
    for (var state : Blocks.WATER.getStateDefinition().getPossibleStates())
      check(ids.block(state) == 2, "water " + state);
    for (var state : Blocks.FURNACE.getStateDefinition().getPossibleStates()) {
      var facing = state.getValue(FurnaceBlock.FACING);
      boolean along = facing == Direction.NORTH || facing == Direction.SOUTH;
      check(ids.block(state) == (along && state.getValue(FurnaceBlock.LIT) ? 3 : 6), "" + state);
    }
    check(ids.block(Blocks.DIRT.defaultBlockState()) == -1, "unlisted block");
    check(ids.entity(EntityTypes.ZOMBIE) == 2 && ids.entity(EntityTypes.PIG) == -1, "mobs");
    check(ids.item(Items.TORCH) == 6 && ids.item(Items.APPLE) == -1, "items");
    check(pack.world().covers(Geometry.Kind.BLOCK), "moving blocks");
  }

  private static void idFilesFollowTheirRules() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var ids = pack(dir, "final.fsh", PASS, "block.properties", """
        #define EXTRA 2
        ! block.1=stone
        #if (EXTRA * 3 == 6 || MISSING) && defined EXTRA // yes
          #ifndef EXTRA
          block.1=stone
            #if this makes no sense
            #endif
          #elif EXTRA > 1
          block.10=stone:nothing=1 dirt oak_log:axis=x,y,sideways
          #else
          block.2=dirt
          #endif
        #else
        block.3=dirt
        #endif
        #undef EXTRA
        #ifdef EXTRA
        block.4=sand
        #endif
        block.-5=dirt Gravel gravel 1:2 35 %logs notablock somemod:rock:a=b
        layer.translucent=glass_pane:north=true  stone
        layer.solid=stone nether_portal notablock
        layer.glass=stone
        """, "entity.properties", "entity.70000=pig\\\r\n cow\r\nentity.1=\r\n");
    var log = Blocks.OAK_LOG.defaultBlockState();
    check(ids.ids().block(Blocks.DIRT.defaultBlockState()) == 10, "nested conditions");
    check(ids.ids().block(log) == 10
        && ids.ids().block(log.setValue(RotatedPillarBlock.AXIS, Direction.Axis.Z)) == -1, "axis");
    check(ids.ids().block(Blocks.STONE.defaultBlockState()) == -1, "unknown property");
    check(ids.ids().block(Blocks.SAND.defaultBlockState()) == -1, "undef");
    check(ids.ids().block(Blocks.GRAVEL.defaultBlockState()) == -5, "negative id");
    check(ids.ids().entity(EntityTypes.PIG) == 70000 && ids.ids().entity(EntityTypes.COW) == 70000,
        "Windows line ends");
    check(ids.notes().equals(List.of(
        "block.properties: not supported yet: layer.glass",
        "block.properties: 2 old numbers skipped, only names work",
        "block.properties: not in this Minecraft: stone:nothing=1, oak_log:axis=x,y,sideways, "
            + "Gravel, %logs, notablock")), "notes " + ids.notes());
    var pane = Blocks.GLASS_PANE.defaultBlockState();
    check(ids.ids().layers().get(Block.getId(pane)) == null
        && ids.ids().layers().get(Block.getId(pane.setValue(BlockStateProperties.NORTH, true)))
            == ChunkSectionLayer.TRANSLUCENT, "a layer for some panes");
    check(Tags.layers(ids.ids().layers()) && !Tags.layers(Map.copyOf(ids.ids().layers())), "layers");
    Tags.building(Block.getId(Blocks.STONE.defaultBlockState()), false, 0, 0, 0, 0);
    check(Tags.layer(ChunkSectionLayer.SOLID) == ChunkSectionLayer.TRANSLUCENT, "first line wins");
    Tags.building(Block.getId(Blocks.STONE.defaultBlockState()), true, 0, 0, 0, 0);
    check(Tags.layer(ChunkSectionLayer.SOLID) == ChunkSectionLayer.SOLID, "liquids stay");
    Tags.building(Block.getId(Blocks.DIRT.defaultBlockState()), false, 0, 0, 0, 0);
    check(Tags.layer(ChunkSectionLayer.CUTOUT) == ChunkSectionLayer.CUTOUT, "others stay");
    check(Tags.layers(Map.of()) && Tags.layer(ChunkSectionLayer.CUTOUT) == ChunkSectionLayer.CUTOUT,
        "no pack");
    // Other loaders go on after these, so packs come with them. The player is told.
    for (var broken : List.of("#if 1", "#endif", "#else", "#if 1 +\n#endif", "#if 1 / 0\n#endif",
        "#if (1\n#endif", "#if a.b\n#endif")) {
      var notes = pack(dir, "block.properties", "\nblock.7=stone\n" + broken).notes();
      check(notes.size() == 1
          && notes.getFirst().startsWith("Followed only as far as it makes sense: /block.properties:"),
          broken + " " + notes);
    }
    check(pack(dir, "block.properties", "#define A A\n#if A\nblock.1=stone\n#endif").notes()
        .isEmpty(), "a name for itself is an unknown name");
    refused(() -> pack(dir, "block.properties", "\n=stone"), "/block.properties:2");
    refused(() -> pack(dir, "block.properties", "\nblock.1=stone\n=what"), "/block.properties:3");
    check(pack(dir, "block.properties", "#define A B\n#define B 1\n#if A == 1\nwhat is this\n#endif",
        "entity.properties", "").notes().equals(
        List.of("block.properties: not supported yet: what is this")), "stray line");
  }

  @SuppressWarnings("unchecked")
  private static void tagsAreGroupsOfNames() throws Exception {
    var blocks = BuiltInRegistries.BLOCK;
    // Other tests run at the same time and see these too.
    var logs = TagKey.create(blocks.key(), Identifier.parse("test_woods"));
    var mine = TagKey.create(blocks.key(), Identifier.parse("somemod:mine"));
    var holders = Stream.of(Blocks.OAK_LOG, Blocks.BIRCH_LOG, Blocks.DIRT)
        .map(block -> (Holder<Block>) blocks.wrapAsHolder(block)).toList();
    blocks.prepareTagReload(new TagLoader.LoadResult<>(blocks.key(),
        Map.of(logs, holders, mine, List.of(blocks.wrapAsHolder(Blocks.SAND))))).apply();
    var pack = pack(Files.createTempDirectory("packs"), "final.fsh", PASS, "block.properties", """
        #if IRIS_TAG_SUPPORT > 1
        #define woods more_woods acacia_log
        #define more_woods %test_woods:axis=y woods
        #endif
        block.1=woods
        block.2=%minecraft:test_woods %somemod:mine
        block.3=birch_log %nothing
        """);
    var oak = Blocks.OAK_LOG.defaultBlockState();
    var ids = pack.ids();
    check(ids.block(oak) == 1, "a tag with a property");
    check(ids.block(oak.setValue(RotatedPillarBlock.AXIS, Direction.Axis.X)) == 2, "the next tag");
    check(ids.block(Blocks.DIRT.defaultBlockState()) == 2, "a block without the property");
    check(ids.block(Blocks.ACACIA_LOG.defaultBlockState()) == 1, "a name beside a name for tags");
    check(ids.block(Blocks.SAND.defaultBlockState()) == 2, "a tag of a mod");
    check(ids.block(Blocks.BIRCH_LOG.defaultBlockState()) == 3, "single names count more");
    check(pack.notes().equals(List.of(
        "block.properties: not in this Minecraft: woods, %nothing")), "notes " + pack.notes());
  }

  private static void idsReachTheShaders() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var reader = "uniform int entityId, heldItemId;\nvoid main() { gl_FragColor = vec4(entityId + heldItemId); }";
    // The screen belongs to no mob, but asking is allowed.
    var pack = pack(dir, "final.fsh", reader, "gbuffers_basic.fsh", reader,
        "gbuffers_basic.vsh", "attribute vec3 mc_Entity;\nvoid main() { gl_Position = ftransform() * mc_Entity.x; }");
    check(pack.notes().equals(List.of(
        "There is no block.properties, so these always read as -1: mc_Entity",
        "There is no entity.properties, so these always read as -1: entityId",
        "There is no item.properties, so these always read as -1: heldItemId")), "" + pack.notes());
    refused(() -> pack(dir, "final.fsh", "uniform float entityId;\nvoid main() { gl_FragColor = vec4(entityId); }"), "it is an int");
  }

  private static void tagsStayInTheirByte() throws Exception {
    var ids = Pack.load(FIXTURES, "ids", Worlds.OVERWORLD).ids();
    Tags.begin(ids, true);
    Tags.entity(EntityTypes.SHEEP);
    int sheep = Tags.current();
    Tags.item(Items.DIAMOND_SWORD);
    int armed = Tags.current();
    Tags.item(null);
    check(sheep != 0 && armed != sheep && Tags.current() == sheep, "each has its own number");
    Tags.entity(null);
    check(Tags.current() == 0, "nothing");
    var row = Arrays.copyOfRange(Tags.table(), armed * 4, armed * 4 + 4);
    check(Arrays.equals(row, new int[] {1, -1, 4, -1}), "row " + Arrays.toString(row));

    Tags.write((Tags.Tagged) () -> sheep, Blocks.SAND.defaultBlockState());
    row = Arrays.copyOfRange(Tags.table(), Tags.writing() * 4, Tags.writing() * 4 + 4);
    check(Arrays.equals(row, new int[] {1, -1, -1, 4}), "moving " + Arrays.toString(row));
    check(Tags.writingBlock() == Tags.writing(), "shared with the light");
    Tags.begin(ids, false);
    Tags.write((Tags.Tagged) () -> sheep, null);
    check(Tags.writing() == sheep && Tags.writingBlock() == 0, "the game's shader needs the light");

    // Far more things than numbers.
    var many = new HashMap<EntityType<?>, Integer>();
    int next = 0;
    for (var type : BuiltInRegistries.ENTITY_TYPE) many.put(type, next++);
    var items = new HashMap<Item, Integer>(Map.of(Items.APPLE, 1, Items.STICK, 2, Items.BOWL, 3));
    var crowd = new Ids(Map.of(), Map.of(), many, items);
    Tags.begin(crowd, true);
    int most = 0;
    for (var item : items.keySet())
      for (var type : many.keySet()) {
        Tags.entity(type);
        Tags.item(item);
        most = java.lang.Math.max(most, Tags.current());
      }
    check(most == Tags.COUNT - 1 && Tags.current() == 0, "most " + most);
    Tags.begin(crowd, true);
    Tags.entity(EntityTypes.PIG);
    check(Tags.current() != 0, "starts over");
    Tags.begin(null, false);
    Tags.entity(EntityTypes.PIG);
    check(Tags.current() == 0, "no pack");
  }

  private static void fabricFacesKeepBlockAndColor() throws Exception {
    long face = MemoryUtil.nmemCallocChecked(1, 36);
    Tags.building(77, true, 17, 2, 3, 15);
    Tags.face(face + 20, Tags.block(), Tags.side(Direction.EAST));
    for (int at : new int[] {0, 4, 8, 12, 16, 20, 32})
      check(MemoryUtil.memGetInt(face + at) == 0, "nothing else is written at " + at);
    check(MemoryUtil.memGetInt(face + 24) == (77 | 1 << 31 | 3 << 29), "block and side");
    check(MemoryUtil.memGetInt(face + 28) == (1 | 2 << 4 | 3 << 8 | 15 << 12), "place and light");
    MemoryUtil.nmemFree(face);
    FabricFaces.check(false);
    refused(() -> { FabricFaces.check(true); return null; }, "Fabric API draws terrain");

    var rules = pack(Files.createTempDirectory("packs"), "gbuffers_basic.fsh", PASS).rules();
    var shade = new Geometry.Shade(true, true, 1);
    int terrain = 0;
    for (var pipeline : Geometry.pipelines())
      for (var place : List.of(Place.WORLD, Place.SHADOW)) {
        var usual = Geometry.of(pipeline, place);
        if (usual == null || usual.kind() != Geometry.Kind.TERRAIN) continue;
        terrain++;
        var fabric =
            new Geometry(usual.kind(), usual.cutoff(), Set.of(FabricFaces.COLORS), usual.sizes(), usual.listed(), false, null);
        check(!usual.load(shade, "gbuffers_terrain", true, false).contains("CORNER_COLOR"), "no name is left");
        check(!usual.load(shade, "gbuffers_terrain", true, false).equals(fabric.load(shade, "gbuffers_terrain", true, false)),
            "corners have colors");
        Program.link("gbuffers_terrain", Program.defaultVertex(Pack.MACROS, true),
            new Stage(Source.of("/terrain.fsh", PASS), false, Pack.MACROS), List.of(0), fabric, rules,
            Formats.NONE, shade, null);
      }
    check(terrain > 0, "there is terrain");
  }

  // Both programs include the same file, as real ones do.
  private static final String SHARED_LIB = """
      const float SCALE = 2.0;
      vec3 bend(vec3 v) { return v * SCALE; }
      struct Ray { vec3 at; float far; };
      layout(std430, binding = 1) buffer lamps { int count; vec4 all[]; };
      uniform mat4 shadowModelView;
      uniform int renderStage, entityId;
      layout(r32i) uniform iimage3D cells;
      """;

  private static final String CASTER = """
      #version 430 compatibility
      #include "lib.glsl"
      attribute vec4 mc_Entity;
      out VertexData { vec4 color; vec2 texcoord; flat int block; } vOut;
      out vec3 place[2];
      float side = 1.0;
      void main() {
        gl_Position = gl_ModelViewProjectionMatrix * vec4(bend(gl_Vertex.xyz), 1.0);
        vOut.color = gl_Color; vOut.texcoord = gl_MultiTexCoord0.xy; vOut.block = int(mc_Entity.x);
        place[0] = place[1] = gl_Vertex.xyz * side;
      }
      """;

  private static final String FORMER = """
      #version 430 compatibility
      #include "lib.glsl"
      layout(triangles) in;
      layout(triangle_strip, max_vertices = 6) out;
      in VertexData { vec4 color; vec2 texcoord; flat int block; } vIn[];
      in vec3 place[3][2];
      out VertexData { vec4 color; vec2 texcoord; } vOut;
      flat out uint which;
      uniform sampler2D gtexture;
      void main() {
        if (vIn[0].block == 7) return;
        Ray ray = Ray(bend(place[0][1]), 1.0);
        imageAtomicAdd(cells, ivec3(ray.at), entityId);
        atomicAdd(count, 1);
        for (int side = 0; side < 2; side++) {
          for (int i = 0; i < gl_in.length(); i++) {
            gl_Position = gl_in[i].gl_Position + vec4(side, 0.0, 0.0, 0.0);
            vOut.color = vIn[i].color * textureLod(gtexture, vIn[i].texcoord, 0.0);
            vOut.texcoord = vIn[i].texcoord;
            which = uint(vIn[i].block + renderStage);
            EmitVertex();
          }
          EndPrimitive();
        }
      }
      """;

  private static final String CAST = """
      #version 430 compatibility
      in VertexData { vec4 color; vec2 texcoord; } vIn;
      flat in uint which;
      uniform sampler2D gtexture;
      uniform int entityId;
      /* RENDERTARGETS: 0 */
      layout(location = 0) out vec4 shown;
      void main() { shown = vIn.color * texture(gtexture, vIn.texcoord) * float(which + uint(entityId)); }
      """;

  private static final String CELLS =
      "image.cells = cells RED_INTEGER R32I INT true false 64 64 64\nbufferObject.1 = 1024\n";

  /** The settings screen shows what the pack lays out, and writes only what differs from it. */
  private static void shadowsComeInSmallerSizes() {
    check(Light.smaller(Map.of("shadowtexMipmap", "true", "shadowcolor1Mipmap", "true", "shadowcolor0Mipmap", "false"))
        .equals(Set.of("shadowtex0", "shadowtex1", "shadowcolor1")), "by name");
    check(Light.smaller(Map.of("generateShadowMipmap", "true", "shadowColor0Mipmap", "true", "shadowMapResolution", "1024"))
        .equals(Set.of("shadowtex0", "shadowtex1", "shadowcolor0")), "older names");
    check(Light.smaller(Map.of("generateShadowColorMipmap", "true")).size() == Pack.SHADOW_COLORS, "all colors");
    check(Light.smaller(Map.of("shadowtex1Mipmap", "true")).equals(Set.of("shadowtex1")), "one alone");
  }

  private static void menusFollowThePack() throws Exception {
    var dir = Files.createTempDirectory("packs");
    pack(dir, "final.fsh", "#version 120\n#define SIZE 2 // [1 2 4]\n#define GLOW\n//#define DIM\n"
        + "#define MORE 1 // [1 2]\n#define FIXED 3\nconst float sunPathRotation = 0.0; // [0.0 -30.0]\n"
        + "#ifdef GLOW\n#endif\n#ifdef DIM\n#endif\nvoid main() { gl_FragColor = vec4(SIZE); }\n",
        "lang/en_US.lang", "# words\noption.SIZE=Size\noption.SIZE.comment=How big = how slow\n"
        + "value.SIZE.4=Huge\nsuffix.SIZE= px\nscreen.LIGHT=Light\nprofile.HIGH=High\noption.GLOW=Glow\n",
        "lang/de_de.lang", "option.SIZE=Gr\u00f6\u00dfe\n",
        "shaders.properties", "profile.LOW=SIZE=1 !GLOW\nprofile.HIGH=SIZE=4 GLOW\nprofile.ODD=NOTHING=2 DIM\n"
        + "sliders=SIZE\nscreen=<profile> <empty> SIZE \\\n [LIGHT] [GONE] NOTHING\nscreen.columns=3\nscreen.LIGHT=GLOW *\n");
    var menu = Menu.load(dir, "p", "de_de");
    var main = menu.page(Menu.MAIN);
    check(main.columns() == 3 && main.items().stream().map(i -> i.kind() + i.name()).toList().equals(
        List.of("PROFILE", "GAP", "OPTIONSIZE", "PAGELIGHT", "GAP", "GAP")), "" + main);
    var light = menu.page("LIGHT");
    check(light.columns() == 2 && light.items().stream().map(Menu.Item::name).toList().equals(
        List.of("GLOW", "DIM", "MORE", "sunPathRotation")), "" + light);
    var size = main.items().get(2);
    check(menu.title(size).equals("Gr\u00f6\u00dfe") && menu.about(size).equals("How big = how slow"), "words");
    check(menu.title("SIZE", "4").equals("Hugepx") && menu.title("SIZE", "2").equals("2px"), "values");
    check(menu.title(main.items().get(3)).equals("Light") && menu.title(light.items().get(1)).equals("DIM"), "names");
    check(menu.slides("SIZE") && !menu.slides("GLOW") && menu.toggles("GLOW") && !menu.empty(), "kinds");
    check(menu.values("SIZE").equals(List.of("1", "2", "4")) && menu.profile() == null, "" + menu.profile());

    // Nothing changed, nothing written.
    var file = dir.resolve("p.txt");
    menu.save();
    check(!Files.exists(file), "no file for no choice");
    Files.writeString(file, "# mine\nGLOW = off\nOLD=1\n");
    menu = Menu.load(dir, "p", "xx");
    check(menu.value("GLOW").equals("off") && menu.title(size).equals("Size"), "a language it does not speak");
    menu.pick("HIGH");
    check(menu.value("SIZE").equals("4") && menu.value("GLOW").equals("on"), "a profile sets all it names");
    menu.set("MORE", "2");
    check(menu.profile().equals("HIGH"), "MORE has nothing to do with it");
    menu.save();
    check(Files.readAllLines(file).equals(List.of("# mine", "OLD=1", "profile=HIGH", "MORE=2")), Files.readString(file));
    menu = Menu.load(dir, "p", "xx");
    check(menu.profile().equals("HIGH") && menu.value("SIZE").equals("4") && menu.value("MORE").equals("2"), "read again");
    menu.set("SIZE", "2");
    check(menu.profile() == null, "" + menu.profile());
    menu.save();
    check(Files.readAllLines(file).equals(List.of("# mine", "OLD=1", "MORE=2")), Files.readString(file));
    menu.set("SIZE", "1");
    menu.set("GLOW", "off");
    check(menu.profile().equals("LOW"), "a profile that happens to fit");
    menu.reset();
    menu.save();
    check(Files.readAllLines(file).equals(List.of("# mine", "OLD=1")), Files.readString(file));
    // What it writes, the pack takes.
    menu.pick("LOW");
    menu.set("sunPathRotation", "-30.0");
    menu.save();
    var pack = Pack.load(dir, "p", "overworld");
    check(pack.light().sunPath() == -30 && pack.setup().toString().contains("SIZE=1"), "" + pack.setup());

    // A pack without a menu still has settings, and one without settings has none.
    Files.delete(dir.resolve("p/shaders/shaders.properties"));
    menu = Menu.load(dir, "p", "en_us");
    check(menu.page(Menu.MAIN).items().size() == 5 && menu.page(Menu.MAIN).columns() == 2, "" + menu.page(Menu.MAIN));
    Files.writeString(dir.resolve("p/shaders/final.fsh"), "#version 120\nvoid main() { gl_FragColor = vec4(1.0); }\n");
    check(Menu.load(dir, "p", "en_us").empty(), "nothing to set");
  }

  /** The screen and a text editor write the same file. */
  private static void choicesArePickedOnce() throws Exception {
    var game = Files.createTempDirectory("game");
    check(PackLoader.packs(game).isEmpty() && PackLoader.chosen(game).isEmpty(), "a new game");
    PackLoader.choose(game, "Some \\ Pack's v1 = 2.zip");
    check(PackLoader.chosen(game).equals("Some \\ Pack's v1 = 2.zip"), PackLoader.chosen(game));
    var file = game.resolve("config/pearl.properties");
    check(Files.readString(file).startsWith("# The shader pack to use"), "the comments stay");
    PackLoader.choose(game, "");
    check(PackLoader.chosen(game).isEmpty() && Files.readAllLines(file).stream().filter(l -> l.startsWith("shaderPack")).count() == 1, Files.readString(file));
    Files.writeString(file, "other=1\n  shaderPack : old\n");
    PackLoader.choose(game, "new");
    check(Files.readAllLines(file).equals(List.of("other=1", "shaderPack=new")), Files.readString(file));
    var packs = game.resolve("shaderpacks");
    Files.createDirectories(packs.resolve("b/shaders"));
    Files.createDirectories(packs.resolve("Wrapped/inside/shaders"));
    Files.createDirectories(packs.resolve("nothing/else"));
    Files.writeString(packs.resolve("A.ZIP"), "");
    Files.writeString(packs.resolve("A.ZIP.txt"), "");
    check(PackLoader.packs(game).equals(List.of("A.ZIP", "b", "Wrapped")), "" + PackLoader.packs(game));
  }

  /** Metal has no geometry programs, so a mesh shader does what they do. */
  private static void geometryProgramsRun() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var pack = pack(dir, "final.fsh", "#version 120\nuniform sampler2D shadowtex0;\n"
        + "void main() { gl_FragColor = texture2D(shadowtex0, vec2(0.5)); }\n",
        "lib.glsl", SHARED_LIB, "shadow.vsh", CASTER, "shadow.gsh", FORMER, "shadow.fsh", CAST,
        "shaders.properties", CELLS);
    check(pack.notes().stream().noneMatch(n -> n.contains("gsh")), "" + pack.notes());
    var kinds = new java.util.HashSet<Geometry.Kind>();
    for (var program : pack.shadow().casters().programs().values()) {
      var kind = program.geometry().kind();
      kinds.add(kind);
      check(program.mesh(), kind + " goes through the geometry program");
      var metal = Pipelines.metal(program.vertex(), true);
      check(metal.contains("[[mesh, max_total_threads_per_threadgroup(30)]]"), kind + "\n" + metal);
      check(metal.contains("[[buffer(24)]]"), kind + " gets the order of the corners");
      check(metal.contains("[[buffer(23)]]") == (kind != Geometry.Kind.TERRAIN), kind + "\n" + metal);
      check(metal.contains("atomic_fetch_add"), kind + " counts");
      check(metal.contains("level(0.0)"), kind + " hands on the color it reads\n" + metal);
    }
    check(kinds.containsAll(List.of(Geometry.Kind.TERRAIN, Geometry.Kind.BLOCK,
        Geometry.Kind.ENTITY)), "" + kinds);
    // Single points become squares of one pixel.
    var points = FORMER.replace("triangle_strip, max_vertices = 6", "points, max_vertices = 1")
        .replace("} vOut;", "};").replace("vOut.", "");
    Files.writeString(dir.resolve("p/shaders/shadow.gsh"), points);
    pack = Pack.load(dir, "p", "overworld");
    for (var program : pack.shadow().casters().programs().values()) {
      check(program.mesh(), "" + pack.notes());
      check(Pipelines.metal(program.vertex(), true).contains("level(0.0)"), "blocks need no name");
    }
  }

  /** Some packs only count what is there and draw nothing. Metal wants a position even so. */
  private static void geometryProgramsMayDrawNothing() throws Exception {
    var pack = pack(Files.createTempDirectory("packs"), "final.fsh",
        "#version 120\nuniform sampler2D shadowtex0;\n"
        + "void main() { gl_FragColor = texture2D(shadowtex0, vec2(0.5)); }\n",
        "lib.glsl", SHARED_LIB, "shadow.vsh", CASTER, "shadow.gsh",
        FORMER.replace("for (int side = 0; side < 2; side++) {", "return; {").replace("side,", "0.0,"),
        "shadow.fsh", CAST, "shaders.properties", CELLS);
    for (var program : pack.shadow().casters().programs().values()) {
      var metal = Pipelines.metal(program.vertex(), true);
      check(program.mesh() && metal.contains("[[position]]"), metal);
      check(metal.indexOf("[[position]]") == metal.lastIndexOf("[[position]]"), metal);
    }
  }

  /** A pack that cannot have its geometry program still loads. */
  private static void geometryProgramsMayFail() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var faults = new java.util.LinkedHashMap<String, String>();
    faults.put(FORMER.replace("(triangles)", "(lines)"), "/shadow.gsh:3 only one run");
    faults.put(FORMER.replace("triangle_strip", "line_strip"), "/shadow.gsh:4 making lines");
    faults.put(FORMER.replace("EndPrimitive();", "gl_Layer = 1;"), "gl_Layer is not supported");
    faults.put(FORMER.replace("max_vertices = 6", "max_vertices = 200"), "makes 200 corners");
    faults.put(FORMER.replace("max_vertices = 6", "stream = 0"), "how many corners");
    faults.put(FORMER.replace("bend(place[0][1])", "nothing(place[0][1])"), "/shadow.gsh:12");
    for (var fault : faults.entrySet()) {
      var pack = pack(dir, "final.fsh", "#version 120\nuniform sampler2D shadowtex0;\n"
          + "void main() { gl_FragColor = texture2D(shadowtex0, vec2(0.5)); }\n",
          "lib.glsl", SHARED_LIB, "shadow.vsh", CASTER, "shadow.gsh", fault.getKey(), "shadow.fsh", CAST,
          "shaders.properties", CELLS);
      check(pack.shadow().casters().programs().values().stream().noneMatch(Program::mesh), fault.getValue());
      check(pack.notes().stream().anyMatch(n ->
          n.startsWith("shadow.gsh is left out: ") && n.contains(fault.getValue())), fault.getValue() + " " + pack.notes());
    }
  }

  /** Mobs and items know the middle of a face's picture too, if a pack asks for it. */
  private static void facesOfMobsHaveAMiddle() throws Exception {
    var rules = pack(Files.createTempDirectory("packs"), "gbuffers_basic.fsh", PASS).rules();
    var kinds = EnumSet.noneOf(Geometry.Kind.class);
    for (var pipeline : Geometry.pipelines()) {
      var geometry = Geometry.of(pipeline, Place.WORLD);
      if (geometry == null || !geometry.corners() || !kinds.add(geometry.kind())) continue;
      for (var input : List.of("mc_midTexCoord", "at_tangent", "gl_Vertex", "vec4(gl_Normal, 0.0)")) {
        var vertex = new Stage(Source.of("/mob.vsh", """
            #version 120
            attribute vec4 mc_midTexCoord, at_tangent;
            varying vec4 middle;
            void main() { gl_Position = ftransform(); middle = NAME; }
            """.replace("NAME", input)), true, Pack.MACROS);
        var program = Program.link("gbuffers_basic", vertex, new Stage(Source.of("/mob.fsh", """
            #version 120
            varying vec4 middle;
            void main() { gl_FragColor = middle; }
            """), false, Pack.MACROS), List.of(0), geometry, rules, Formats.NONE,
            new Geometry.Shade(true, true, 1), null);
        var metal = Pipelines.metal(program.vertex(), true);
        boolean looks = metal.contains("[[buffer(23)]]") && metal.contains("[[base_vertex]]");
        // Moving blocks bring no normal, so it comes from the face as well.
        boolean needs = input.contains("gl_Normal")
            ? geometry.kind() == Geometry.Kind.BLOCK : !input.equals("gl_Vertex");
        check(looks == needs, geometry.kind() + " " + input + "\n" + metal);
      }
    }
    check(kinds.containsAll(List.of(Geometry.Kind.BLOCK, Geometry.Kind.ENTITY, Geometry.Kind.ITEM,
        Geometry.Kind.PARTICLE, Geometry.Kind.TEXT)), "" + kinds);
  }

  /** Sodium itself is not here, but what packs do with its faces can be tried without it. */
  private static void sodiumTerrainCompiles() throws Exception {
    var rules = pack(Files.createTempDirectory("packs"), "gbuffers_basic.fsh", PASS).rules();
    int terrain = 0;
    for (var pipeline : Geometry.pipelines())
      for (var place : List.of(Place.WORLD, Place.SHADOW)) {
        var geometry = Geometry.of(pipeline, place, true);
        if (geometry == null) continue;
        check(geometry.sodium() == (geometry.kind() == Geometry.Kind.TERRAIN), "only terrain");
        if (!geometry.sodium()) {
          check(geometry.pushed() == 0, "nothing is pushed for " + pipeline.getLocation());
          continue;
        }
        terrain++;
        boolean world = place == Place.WORLD;
        check(geometry.pushed() == (world ? 20 : 0), "pushed " + geometry.pushed());
        var names = geometry.buffers().stream().map(b -> b.name()).toList();
        check(!names.contains("ChunkSection") && names.contains(Geometry.SECTIONS) != world, "" + names);
        for (var shade : List.of(new Geometry.Shade(true, true, 1), new Geometry.Shade(false, false, 0.5f)))
          Program.link("gbuffers_terrain", Program.defaultVertex(Pack.MACROS, true),
              new Stage(Source.of("/terrain.fsh", PASS), false, Pack.MACROS), List.of(0), geometry, rules,
              Formats.NONE, shade, null);
      }
    check(terrain > 0, "there is terrain");
  }

  /** Two mods cannot redirect the same call, and the game stops if they try. */
  private static void hooksLeaveRoomForOthers() throws Exception {
    try (var files = Files.list(Path.of("src/main/java/dev/pearl/mixin"))) {
      for (var file : files.toList()) {
        var text = Files.readString(file);
        check(!text.contains("@Redirect") && !text.contains("@Overwrite"), file.getFileName() + "");
      }
    }
  }

  private static void settingsPackLoads() throws Exception {
    var pack = Pack.load(FIXTURES, "settings", Worlds.OVERWORLD);
    check(pack.notes().isEmpty(), "notes " + pack.notes());
    check(pack.setup().isEmpty(), "setup " + pack.setup());
    check(pack.passes().stream().map(Program::name).toList()
        .equals(List.of("composite", "composite1", "composite2", "final")), "LINES is off");
    var rules = pack.rules();
    check(!rules.on("sun") && rules.on("moon") && !rules.on("vignette") && rules.on("separateAo")
        && !rules.on("oldLighting") && "off".equals(rules.clouds()), "switches");
    check(rules.size(4).width(1600) == 100 && rules.size(5).width(1600) == 1600, "sizes");
    var nether = Pack.load(FIXTURES, "settings", "minecraft:the_nether");
    check(nether.world().programs().isEmpty() && nether.passes().size() == 1
        && nether.setup().equals(List.of("world-1")), "Nether " + nether.setup());
    check(Pack.load(FIXTURES, "settings", "minecraft:the_end") == null, "empty End folder");
  }

  private static final String SETTINGS = """
      #define FANCY // Nicer
        // #define PLAIN  // Simpler
      #define SIZE 2 // Size [1 2 4]
      #define UNLISTED 3 // No list
      #define ALONE // Nobody checks this here
      const int shadowMapResolution = 1024; // [512 2048]
      const float sunPathRotation = 5.0;
      const bool shadowtex0Nearest = false; // any
      const float myOwn = 1.0; // [1.0 2.0]
      #ifdef FANCY
      #endif
      #ifndef PLAIN
      #endif
      #ifdef UNCLEAR
      #endif
      """;

  /** Tells the options by what the preprocessor makes of them. */
  private static Pack chosen(Path dir, String choices, String... more) throws Exception {
    Files.writeString(dir.resolve("p.txt"), choices);
    write(dir, more);
    return pack(dir, "lib/settings.glsl", SETTINGS + "#define UNCLEAR\n",
        "lib/other.glsl", "//#define UNCLEAR\n#ifdef UNCLEAR\n#endif\n",
        "composite.fsh", """
            #include "/lib/settings.glsl"
            #include "lib/other.glsl"
            uniform sampler2D shadowtex0;
            #if defined FANCY && !defined PLAIN
            /* DRAWBUFFERS:1 */
            #elif defined PLAIN
            /* DRAWBUFFERS:2 */
            #else
            /* DRAWBUFFERS:3 */
            #endif
            const int size = SIZE + UNLISTED; const float mine = myOwn;
            void main() { gl_FragColor = vec4(size); }
            """);
  }

  private static void optionsFollowThePlayer() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var usual = chosen(dir, "");
    check(usual.passes().getFirst().targets().equals(List.of(1)) && usual.setup().isEmpty(),
        "as it ships");
    var original = Files.readString(dir.resolve("p/shaders/lib/settings.glsl"));
    var changed = chosen(dir, "#Written by another mod\nPLAIN=true\nSIZE=4\n"
        + "shadowMapResolution=2048\nsunPathRotation=-12.5\nshadowtex0Nearest=true\n");
    check(changed.passes().getFirst().targets().equals(List.of(2)), "switched on");
    check(changed.light().equals(new Light(2048, 160, NO_LIMIT, 160, 2, -12.5f, Set.of("shadowtex0"), Set.of())),
        "constants " + changed.light());
    check(changed.setup().equals(List.of("PLAIN=on", "SIZE=4", "shadowMapResolution=2048",
        "shadowtex0Nearest=true", "sunPathRotation=-12.5")), "setup " + changed.setup());
    check(changed.notes().isEmpty(), "notes " + changed.notes());
    check(chosen(dir, "FANCY=off").passes().getFirst().targets().equals(List.of(3)), "switched off");
    check(Files.readString(dir.resolve("p/shaders/lib/settings.glsl")).equals(original),
        "the pack stays as it is");

    var odd = chosen(dir, "SIZE=3\nFANCY=1\nUNCLEAR=off\nALONE=off\nUNLISTED=4\nmyOwn=2.0\n"
        + "sunPathRotation=x;\nprofile=LOW\nSIZE\\ 2=1");
    check(odd.passes().getFirst().targets().equals(List.of(1)) && odd.setup().isEmpty(), "refused");
    check(odd.notes().equals(List.of(
        "p.txt: there is no profile LOW",
        "p.txt: there is no option ALONE",
        "p.txt: FANCY cannot be 1, only on, off",
        "p.txt: SIZE cannot be 3, only 1, 2, 4",
        "p.txt: there is no option SIZE 2",
        "p.txt: the shaders disagree about UNCLEAR, so it cannot change",
        "p.txt: there is no option UNLISTED",
        "p.txt: there is no option myOwn",
        "p.txt: sunPathRotation cannot be x;, only a number")), "notes " + odd.notes());

    // Filling in a choice keeps every line where it was.
    refused(() -> chosen(dir, "FANCY=off\nSIZE=1", "final.fsh",
        "#include \"/lib/settings.glsl\"\nvoid main() { gl_FragColor = broken; }"), "/final.fsh:2");
    Files.delete(dir.resolve("p/shaders/final.fsh"));
    // Options reach the other files as macros.
    var ids = chosen(dir, "SIZE=4\nPLAIN=on", "block.properties",
        "#if SIZE == 4 && defined PLAIN\nblock.5=stone\n#endif");
    check(ids.ids().block(Blocks.STONE.defaultBlockState()) == 5, "ids follow options");
    Files.delete(dir.resolve("p.txt"));
    Files.createDirectory(dir.resolve("p.txt"));
    check(pack(dir).setup().isEmpty(), "a folder is no settings file");
  }

  private static void profilesSetOptions() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var profiles = """
        profile.LOW=!FANCY SIZE:1 !program.composite1
        profile.HIGH=profile.LOW FANCY SIZE=4 shadowMapResolution:512
        profile.ODD=FANCY NOTHING SIZE:9
        profile.comment=A comment
        """;
    var more = new String[] {"shaders.properties", profiles, "composite1.fsh", PASS};
    var low = chosen(dir, "profile=LOW", more);
    check(low.setup().equals(List.of("profile LOW", "FANCY=off", "SIZE=1")), "" + low.setup());
    check(low.passes().size() == 1, "a profile leaves programs out");
    var high = chosen(dir, "profile=HIGH\nshadowMapResolution=1024", more);
    check(high.setup().equals(List.of("profile HIGH", "SIZE=4")) && high.light().resolution() == 1024,
        "own choices win " + high.setup());
    // Other mods only write the values.
    check(chosen(dir, "FANCY=false\nSIZE=1", more).setup().getFirst().equals("profile LOW"), "found");
    check(chosen(dir, "SIZE=1", more).setup().equals(List.of("SIZE=1")), "no profile fits");
    var odd = chosen(dir, "profile=ODD", more);
    check(odd.notes().equals(
        List.of("Profile ODD sets what the shaders do not offer: NOTHING, SIZE")), "" + odd.notes());
    check(chosen(dir, "profile=low", more).notes().equals(
        List.of("p.txt: there is no profile low, only LOW, HIGH, ODD")), "profile name");
    refused(() -> pack(dir, "shaders.properties", "profile.A=profile.B\nprofile.B=profile.A"),
        "includes itself");
    refused(() -> pack(dir, "shaders.properties", "profile.A=profile.B"), "missing profile.B");
  }

  private static void rulesFollowTheFile() throws Exception {
    var dir = Files.createTempDirectory("packs");
    Files.writeString(dir.resolve("p.txt"), "BLOOM=on");
    var pack = pack(dir, "final.fsh", PASS, "composite.fsh", "/* DRAWBUFFERS:12 */\n"
            + "//#define BLOOM\n#ifdef BLOOM\n#endif\n"
            + "void main() { gl_FragData[0] = gl_FragData[1] = vec4(1.0); }",
        "composite1.fsh", PASS, "composite2.fsh", PASS, "gbuffers_basic.fsh", PASS,
        "gbuffers_water.fsh", PASS, "shadow.fsh", PASS, "shaders.properties", """
        # A comment = not an entry
        oldLighting=true
        #ifdef BLOOM
        separateAo=true
        clouds=fancy
        blend.gbuffers_water=SRC_ALPHA ONE_MINUS_SRC_ALPHA ONE GL_ZERO
        #else
        clouds=off
        #endif
        blend.gbuffers_water.gdepth=off
        blend.gbuffers_basic.colortex3=ONE ONE
        alphaTest.gbuffers_water=GEQUAL .25
        alphaTest.gbuffers_basic=NEVER
        alphaTest.world0/gbuffers_basic=off
        alphaTest.gbuffers_weather=false
        scale.composite=0.5
        scale.composite1=0.25 0.5 0.75
        size.buffer.colortex1=0.5 128
        size.buffer.colortex2=0.5 128
        size.buffer.colortex0=0.5 0.5
        flip.composite.colortex1=false
        flip.composite.colortex5=true
        program.composite1.enabled=!BLOOM || (false && true)
        program.composite2.enabled=BLOOM && !false
        program.world0/composite2.enabled=false
        shadowPlayer=true
        sun.enabled=!BLOOM
        moon.enabled=BLOOM
        screen.columns=3
        version.26.4.1=A
        iris.features.required=PER_BUFFER_BLENDING
        """);
    var rules = pack.rules();
    check(rules.on("oldLighting") && !rules.on("separateAo"), "fixed before the options");
    check(rules.on("shadowPlayer") && rules.on("shadowEntities") && rules.on("stars")
        && !rules.on("sun") && rules.on("moon"), "switches");
    check(rules.clouds().equals("fancy"), "clouds");
    var game = Optional.of(BlendFunction.TRANSLUCENT);
    check(rules.blend("gbuffers_water", 0, game).equals(Optional.of(new BlendFunction(
        BlendFactor.SRC_ALPHA, BlendFactor.ONE_MINUS_SRC_ALPHA, BlendFactor.ONE,
        BlendFactor.ZERO))), "blend");
    check(rules.blend("gbuffers_water", 1, game).isEmpty(), "blend one buffer");
    check(rules.blend("gbuffers_basic", 3, game).equals(Optional.of(
        new BlendFunction(BlendFactor.ONE, BlendFactor.ONE))), "two factors");
    check(rules.blend("gbuffers_basic", 0, game).equals(game), "the game's own");
    check("!(c.a >= 0.25)".equals(rules.alpha("gbuffers_water", "").discards("c")), "alpha test");
    check(rules.alpha("gbuffers_basic", "0.5").discards("c").contains("< -1e9"), "never");
    check(rules.alpha("gbuffers_weather", "0.1").equals(Rules.Alpha.OFF), "off, spelled false");
    check("!(c.a >= 0.5)".equals(rules.alpha("gbuffers_entities", "0.5").discards("c")), "cutout");
    check(rules.alpha("gbuffers_entities", "").discards("c") == null, "solid");
    check(rules.area("composite").equals(new Rules.Area(0.5f, 0, 0))
        && rules.area("composite1").equals(new Rules.Area(0.25f, 0.5f, 0.75f))
        && rules.area("final").equals(Rules.Area.ALL), "areas");
    check(rules.size(1).width(1000) == 500 && rules.size(1).height(1000) == 128
        && rules.size(3).height(77) == 77 && rules.size(1).width(1) == 1, "sizes");
    check(!rules.flips("composite", 1, true) && rules.flips("composite", 5, false)
        && rules.flips("composite", 2, true) && !rules.flips("composite", 3, false), "flips");
    check(pack.passes().stream().map(Program::name).toList()
        .equals(List.of("composite", "composite2", "final")), "programs");
    check(pack.notes().equals(List.of(
        "colortex0 keeps the size of the screen, because the world is drawn to it",
        "No program reads the shadow map, so it is not drawn")), "notes " + pack.notes());

    // Without the option, and with a folder that brings its own rules.
    Files.writeString(dir.resolve("p.txt"), "");
    var home = pack(dir, "world0/composite.fsh", PASS, "world0/composite2.fsh", PASS,
        "world0/gbuffers_basic.fsh", PASS, "composite1.fsh", "junk");
    check(home.passes().stream().map(Program::name).toList().equals(List.of("composite")),
        "switched off by folder");
    check(home.rules().alpha("gbuffers_basic", "0.5").equals(Rules.Alpha.OFF), "own rule");
    check(home.rules().clouds().equals("off"), "other branch");
    check(home.world().names().equals(List.of("gbuffers_basic")), "nothing borrowed");
  }

  private static void oddRulesAreReported() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var pack = pack(dir, "final.fsh", PASS, "gbuffers_basic.fsh", PASS, "shaders.properties", """
        sun=no
        clouds=many
        blend.gbuffers_basic=ONE
        blend.gbuffers_basic.colortex99=off
        alphaTest.gbuffers_basic=GREATER
        scale.composite=2
        program.composite.enabled=MAYBE
        flip.composite.colortex1=yes
        size.buffer.colortex1=wide 3
        """);
    check(pack.notes().equals(List.of("shaders.properties: makes no sense here: sun=no, clouds=many,"
        + " blend.gbuffers_basic=ONE, blend.gbuffers_basic.colortex99=off,"
        + " alphaTest.gbuffers_basic=GREATER, scale.composite=2, program.composite.enabled=MAYBE,"
        + " flip.composite.colortex1=yes and 1 more")), "notes " + pack.notes());
    check(pack.rules().on("sun") && pack.rules().clouds() == null, "left alone");
    pack = pack(dir, "shaders.properties", """
        texture.composite.colortex3=lib/lut.dat TEXTURE_1D RGBA8 16 RGBA UNSIGNED_BYTE
        texture.gbuffers.gtexture=lib/noise.png
        frustum.culling=false
        blend.composite=off
        scale.gbuffers_basic=0.5
        size.buffer.shadowcolor0=1 1
        a line of nonsense
        """);
    check(pack.notes().equals(List.of("shaders.properties: not supported yet:"
        + " texture.composite.colortex3, texture.gbuffers.gtexture, frustum.culling,"
        + " scale.gbuffers_basic, size.buffer.shadowcolor0, a line of nonsense")),
        "notes " + pack.notes());
    var rules = pack(dir, "shaders.properties",
        "rain.depth=true\ndynamicHandLight=false\nfrustum.culling=true\ndhClouds=off");
    check(rules.notes().isEmpty() && rules.rules().on("rain.depth")
        && !rules.rules().on("beacon.beam.depth"), "usual " + rules.notes());
    refused(() -> pack(dir, "shaders.properties", "iris.features.required=TESSELLATION_SHADERS SSBO"),
        "not supported yet: TESSELLATION_SHADERS");
    refused(() -> pack(dir, "shaders.properties", "size.buffer.colortex1=8 8", "composite.fsh",
        "/* DRAWBUFFERS:12 */\nvoid main() { gl_FragData[0] = gl_FragData[1] = vec4(1.0); }"),
        "composite writes buffers of different sizes");
    var reader = "uniform sampler2D shadowtex0;\nvoid main() { gl_FragColor = texture2D(shadowtex0, vec2(0.0)); }";
    for (var off : List.of("shadow.enabled=false", "program.shadow.enabled=false")) {
      var dark = pack(Files.createTempDirectory("packs"), "final.fsh", reader, "shadow.fsh", PASS,
          "shaders.properties", off);
      check(dark.shadow() == null && dark.notes().isEmpty(),
          off + " " + dark.notes());
    }
  }

  private static void valuesPackLoads() throws Exception {
    for (var place : List.of(Worlds.OVERWORLD, "minecraft:the_nether", "minecraft:the_end")) {
      var pack = Pack.load(FIXTURES, "values", place);
      check(pack.notes().equals(List.of("Uniforms that keep the pack's own value: ours=3.5")),
          "notes " + pack.notes());
      check(pack.passes().stream().map(Program::name).toList().equals(
          List.of("prepare", "deferred", "final")), "passes");
      // Pictures stand in for four of the buffers its shaders name.
      check(pack.targets().keySet().equals(Set.of(0, 1, 6)), "buffers " + pack.targets().keySet());
      check(pack.shadow() == null, "no shadow map");
    }
  }

  /** A picture of one color per pixel, which may be see-through. */
  private static void picture(Path dir, String path, int width, int height, int... colors)
      throws IOException {
    var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
    for (int i = 0; i < width * height; i++)
      image.setRGB(i % width, i / width, colors[i % colors.length]);
    var file = dir.resolve("p/shaders").resolve(path);
    Files.createDirectories(file.getParent());
    ImageIO.write(image, "png", file.toFile());
  }

  private static String reader(String... samplers) {
    var out = new StringBuilder();
    for (var sampler : samplers) out.append("uniform sampler2D " + sampler + ";\n");
    out.append("void main() {\n  gl_FragColor = vec4(0.0);\n");
    for (var sampler : samplers)
      out.append("  gl_FragColor += texture2D(" + sampler + ", gl_FragCoord.xy);\n");
    return out + "}\n";
  }

  private static void picturesTakeTheirPlace() throws Exception {
    var dir = Files.createTempDirectory("packs");
    // Row by row from the top: red, green, blue, and white at half strength.
    picture(dir, "lib/a.png", 2, 2, 0xffff0000, 0xff00ff00, 0xff0000ff, 0x80ffffff);
    picture(dir, "lib/b.png", 3, 1, 0xff102030);
    var pack = pack(dir, "lib/a.png.mcmeta", "{\"texture\":{\"blur\":true}}",
        "lib/b.png.mcmeta", "{\"texture\":{\"clamp\":true}, \"other\":1}",
        "gbuffers_terrain.fsh", reader("gaux4", "normals"),
        "deferred.fsh", reader("composite", "colortex5", "depthtex1"),
        "composite.fsh", reader("colortex3", "shadowtex0", "noisetex", "mine"),
        "final.fsh", reader("gaux2"),
        "shaders.properties", """
        texture.noise=/lib/b.png
        texture.gbuffers.colortex7=lib/a.png
        texture.gbuffers.normals.1=lib/a.png
        texture.deferred.colortex3=lib/a.png
        texture.deferred.depthtex1=lib/b.png
        texture.composite.shadowtex0=lib/b.png
        texture.composite.gaux2=lib/b.png
        customTexture.mine=lib/a.png
        """);
    check(pack.notes().isEmpty(), "notes " + pack.notes());
    // Nobody reads buffer 7 itself, and nobody but the deferred pass reads 5.
    check(pack.targets().keySet().equals(Set.of(0, 3, 5)), "buffers " + pack.targets().keySet());
    check(pack.shadow() == null, "a picture instead of the shadow map");
    var textures = pack.rules().textures();
    var a = textures.find("deferred", "composite");
    check(a.width() == 2 && a.height() == 2 && a.smooth() && a.repeat(), "a " + a);
    check(texels(a).equals(List.of("ff0000ff", "ff00ff00", "ffff0000", "80ffffff")),
        "pixels " + texels(a));
    check(textures.find("gbuffers", "gaux4") == a && textures.find("gbuffers", "mine") == a
        && textures.find("composite", "mine") == a, "one picture in several places");
    var b = textures.find("composite", "noisetex");
    check(b.width() == 3 && !b.smooth() && !b.repeat()
        && texels(b).get(2).equals("ff302010") && !b.volume(), "b " + b);
    check(textures.find("composite", "colortex3") == null
        && textures.find("composite", "gaux4") == null, "other stages");
    check(Textures.stage("final").equals("composite") && Textures.stage("deferred12").equals("deferred")
        && Textures.stage("shadow_cutout").equals("gbuffers")
        && Textures.stage("gbuffers_water").equals("gbuffers"), "stages");
    // Which programs need a depth or color of the pack's own.
    check(textures.others(pack.passes().get(0)).equals(List.of("colortex5"))
        && textures.of(pack.passes().get(1)).equals(List.of(a, b, b)), "readers");
  }

  /** Four bytes at a time, with the first in the lowest place. */
  private static List<String> texels(Textures.Picture picture) {
    var numbers = picture.texels().duplicate().clear().order(java.nio.ByteOrder.nativeOrder()).asIntBuffer();
    var out = new ArrayList<String>();
    while (numbers.hasRemaining()) out.add(Integer.toHexString(numbers.get()));
    return out;
  }

  private static void raw(Path dir, String path, int... numbers) throws IOException {
    var bytes = new byte[numbers.length];
    for (int i = 0; i < bytes.length; i++) bytes[i] = (byte) numbers[i];
    var file = dir.resolve("p/shaders").resolve(path);
    Files.createDirectories(file.getParent());
    Files.write(file, bytes);
  }

  /** Files of plain numbers, which hold noise and colors of the sky. */
  private static void rawTexturesLoad() throws Exception {
    var dir = Files.createTempDirectory("packs");
    raw(dir, "sky.dat", java.util.stream.IntStream.range(0, 24).map(i -> i * 10).toArray());
    // Two halves for each pixel: 1 and -2, then 0.5 and 0.
    raw(dir, "half.bin", 0, 0x3c, 0, 0xc0, 0, 0x38, 0, 0);
    raw(dir, "small.bin", 1, 2, 3);
    var volume = "uniform sampler3D colortex3;\n"
        + "void main() { gl_FragColor = texture3D(colortex3, vec3(0.5)); }";
    var pack = pack(dir, "sky.dat.mcmeta", "{\"texture\":{\"blur\":true,\"clamp\":true}}",
        "composite.fsh", volume, "final.fsh", reader("colortex3", "colortex4"),
        "shaders.properties", """
        texture.composite.colortex3=sky.dat TEXTURE_3D RGB8 2 1 4 RGB UNSIGNED_BYTE
        texture.composite.colortex4=half.bin TEXTURE_2D RG16F 2 1 RG HALF_FLOAT
        texture.composite.colortex5=small.bin TEXTURE_2D R8 2 2 RED UNSIGNED_BYTE
        texture.composite.colortex6=small.bin TEXTURE_2D R8 0 2 RED UNSIGNED_BYTE
        texture.composite.colortex7=small.bin TEXTURE_2D R8 1 RED UNSIGNED_BYTE
        texture.composite.colortex8=small.bin TEXTURE_2D R32UI 1 1 RED UNSIGNED_INT
        texture.composite.colortex9=small.bin TEXTURE_3D R8 1 1 513 RED UNSIGNED_BYTE
        """);
    var textures = pack.rules().textures();
    var sky = textures.find("composite", Program.VOLUME + "colortex3");
    check(sky.volume() && sky.width() == 2 && sky.height() == 1 && sky.depth() == 4 && sky.smooth()
        && !sky.repeat() && sky.format() == GpuFormat.RGBA8_UNORM, "volume " + sky);
    // Rows of three bytes with full strength added, the first in the lowest place.
    check(texels(sky).get(0).equals("ff140a00") && texels(sky).get(7).equals("ffe6dcd2"),
        "texels " + texels(sky));
    var half = textures.find("composite", "colortex4");
    check(!half.volume() && half.format() == GpuFormat.RGBA16_FLOAT
        && texels(half).equals(List.of("c0003c00", "3c000000", "3800", "3c000000")),
        "halves " + texels(half));
    // The same name also stands for the flat buffer, and the kind of sampler decides.
    check(textures.find("composite", "colortex3") == null, "flat buffer");
    check(pack.passes().getFirst().samplers().keySet().equals(Set.of(Program.VOLUME + "colortex3")),
        "volume reader " + pack.passes().getFirst().samplers());
    check(pack.passes().getLast().samplers().containsKey("colortex3"), "flat reader");
    check(pack.targets().containsKey(3) && !pack.targets().containsKey(4), "" + pack.targets());
    var notes = String.join("\n", pack.notes());
    for (var expected : List.of(
        "colortex5 is left out: small.bin is smaller than its size says",
        "colortex6 is left out: small.bin is not between 1 and 8192 pixels",
        "colortex7 is left out: small.bin has no proper size",
        "colortex8 is left out: small.bin is R32UI RED UNSIGNED_INT, which is not supported yet",
        "colortex9 is left out: small.bin is not between 1 and 512 pixels"))
      check(notes.contains(expected), expected + " in " + notes);
    check(pack(Files.createTempDirectory("packs"), "composite.fsh", volume).notes().equals(
        List.of("Textures that do not exist there, so they are blank: colortex3 in composite")),
        "no volume");
  }

  private static void skyTakesItsPrograms() throws Exception {
    var stages = "uniform int renderStage;\nvoid main() {\n"
        + "  if (renderStage == MC_RENDER_STAGE_MOON) discard;\n  gl_FragColor = vec4(1.0);\n}";
    // One that only leaves things out is fine in the world.
    var pack = pack(Files.createTempDirectory("packs"), "gbuffers_basic.fsh", PASS,
        "gbuffers_textured.fsh", stages, "gbuffers_skybasic.fsh", "void main() { discard; }");
    check(pack.notes().isEmpty(), "notes " + pack.notes());
    check(pack.world().covers(Geometry.Kind.SKY), "the whole sky");
    var seen = new TreeMap<String, String>();
    for (var pipeline : Geometry.pipelines()) {
      check(!Game.dark(pipeline), "the game's cover under the horizon has no program");
      for (var place : List.of(Place.WORLD, Place.MOON)) {
        var geometry = Geometry.of(pipeline, place);
        if (geometry == null || !geometry.kind().above()) continue;
        var program = pack.world().find(pipeline, place);
        check(program.targets().isEmpty() == program.name().equals("gbuffers_skybasic"),
            program.name() + " writes " + program.targets());
        seen.put(geometry.kind() + "", program.name().substring(9) + " "
            + Geometry.STAGES.get(geometry.stage(program.name())));
      }
    }
    check(seen.equals(new TreeMap<>(Map.of(
        "SKY", "skybasic SKY", "GLOW", "skybasic SUNSET", "STARS", "skybasic STARS",
        "SUN", "textured SUN", "MOON", "textured MOON", "END_SKY", "textured SKY",
        "CLOUDS", "textured CLOUDS"))), "sky " + seen);
    // Packs compare with these numbers.
    var numbers = Map.of("SKY", 1, "SUN", 4, "MOON", 5, "STARS", 6, "TERRAIN_SOLID", 8,
        "CLOUDS", 20, "HAND_TRANSLUCENT", 23);
    numbers.forEach((name, number) ->
        check(Geometry.STAGES.indexOf(name) == number, name + " " + Geometry.STAGES.indexOf(name)));
    // A pass that leaves nothing behind is left out.
    check(pack(Files.createTempDirectory("packs"), "final.fsh", PASS, "composite.fsh",
        "void main() { discard; }").passes().stream().map(Program::name).toList()
        .equals(List.of("final")), "idle pass");
    var plain = pack(Files.createTempDirectory("packs"), "final.fsh", PASS);
    for (var pipeline : Geometry.pipelines())
      check(plain.world().find(pipeline, Place.WORLD) == null, "the game keeps its sky");
  }

  private static void whatIsOnlySeenTakesItsPrograms() throws Exception {
    var few = pack(Files.createTempDirectory("packs"), "gbuffers_textured.fsh", PASS,
        "gbuffers_terrain.fsh", PASS);
    check(few.notes().isEmpty(), "notes " + few.notes());
    check(onlySeen(few).equals(Map.of("BEAM", "textured BLOCK_ENTITIES",
        "CRACKS", "terrain DESTROY", "TEXT", "terrain BLOCK_ENTITIES",
        "LIGHTNING", "textured ENTITIES")), "" + onlySeen(few));
    check(!few.world().covers(Geometry.Kind.LINE), "lines stay with the game");
    var own = pack(Files.createTempDirectory("packs"), "gbuffers_textured.fsh", PASS,
        "gbuffers_beaconbeam.fsh", PASS, "gbuffers_damagedblock.fsh", PASS,
        "gbuffers_block.fsh", PASS, "gbuffers_line.fsh", PASS, "gbuffers_basic.fsh", PASS,
        "gbuffers_lightning.fsh", PASS);
    check(own.notes().isEmpty(), "notes " + own.notes());
    check(onlySeen(own).equals(Map.of("BEAM", "beaconbeam BLOCK_ENTITIES",
        "CRACKS", "damagedblock DESTROY", "TEXT", "block BLOCK_ENTITIES", "LINE", "line OUTLINE",
        "LEASH", "basic ENTITIES", "LIGHTNING", "lightning ENTITIES")), "" + onlySeen(own));
  }

  /** Chests and the like look like mobs to the game, but packs have another program for them. */
  private static void blockModelsTakeTheirPrograms() throws Exception {
    var usual = Geometry.pipelines().stream()
        .filter(p -> !BlockEntities.pipelines().contains(p))
        .filter(p -> Geometry.of(p, Place.WORLD).kind() == Geometry.Kind.ENTITY)
        .filter(p -> !p.getLocation().getPath().contains("eyes")).toList();
    check(BlockEntities.pipelines().size() == 8 && usual.size() > 8, "both kinds are there");
    var both = pack(Files.createTempDirectory("packs"), "gbuffers_entities.fsh", PASS,
        "gbuffers_block.fsh", PASS, "gbuffers_block_translucent.fsh", PASS, "shadow.fsh", PASS,
        "shadow_block.fsh", PASS, "final.fsh",
        "#version 120\nuniform sampler2D shadowtex0;\n"
        + "void main() { gl_FragColor = texture2D(shadowtex0, vec2(0.5)); }\n");
    var older = pack(Files.createTempDirectory("packs"), "gbuffers_entities.fsh", PASS,
        "gbuffers_terrain.fsh", PASS);
    var none = pack(Files.createTempDirectory("packs"), "gbuffers_entities.fsh", PASS);
    var programs = new java.util.HashSet<String>();
    for (var pipeline : BlockEntities.pipelines()) {
      var program = both.world().find(pipeline, Place.WORLD);
      programs.add(program.name());
      check(program.geometry().stage(program.name()) == Geometry.STAGES.indexOf("BLOCK_ENTITIES"),
          "stage of " + pipeline);
      check(both.world().find(pipeline, Place.HAND) == null, "nobody holds what stands somewhere");
      check(both.shadow().casters().find(pipeline, Place.SHADOW).name().equals("shadow_block"), "shadow");
      check(older.world().find(pipeline, Place.WORLD).name().equals("gbuffers_terrain"), "older packs");
      check(none.world().find(pipeline, Place.WORLD) == null, "the game draws them");
    }
    check(programs.equals(Set.of("gbuffers_block", "gbuffers_block_translucent")), "" + programs);
    for (var pipeline : usual) {
      check(!both.world().find(pipeline, Place.WORLD).name().startsWith("gbuffers_block"), "mobs stay");
      check(both.shadow().casters().find(pipeline, Place.SHADOW).name().equals("shadow"), "their shadow");
    }
  }

  private static void inputsNeedNoDeclaration() throws Exception {
    // The second one is the pack's own, although it has a known name.
    var vertex = """
        #version 130
        out vec4 tint;
        float turn(vec3 vaNormal) { return vaNormal.x; }
        void main() {
          gl_Position = projectionMatrix * modelViewMatrix * vec4(vaPosition + chunkOffset, 1.0);
          tint = vaColor * turn(vec3(1.0));
        }
        """;
    var pack = pack(Files.createTempDirectory("packs"), "gbuffers_line.vsh", vertex,
        "gbuffers_line.fsh", "#version 130\nin vec4 tint;\nvoid main() { gl_FragData[0] = tint; }");
    check(pack.notes().isEmpty(), "notes " + pack.notes());
    check(pack.world().covers(Geometry.Kind.LINE), "lines");
    refused(() -> pack(Files.createTempDirectory("packs"), "final.vsh", vertex, "final.fsh",
        "#version 130\nin vec4 tint;\nvoid main() { gl_FragData[0] = tint * unknown; }"), "unknown");
  }

  private static Map<String, String> onlySeen(Pack pack) {
    var seen = new TreeMap<String, String>();
    for (var pipeline : Geometry.pipelines()) {
      var geometry = Geometry.of(pipeline, Place.WORLD);
      if (!geometry.kind().onlySeen()) continue;
      check(!geometry.atlas() && geometry.plain() != geometry.kind().has("UV0"),
          geometry.kind() + " knows whether it has a picture");
      for (var place : List.of(Place.HAND, Place.SHADOW))
        check(pack.world().find(pipeline, place) == null, geometry.kind() + " in " + place);
      if (pack.world().find(pipeline, Place.WORLD) == null) continue;
      var program = pack.world().find(pipeline, Place.WORLD).name();
      seen.put("" + geometry.kind(),
          program.substring(9) + " " + Geometry.STAGES.get(geometry.stage(program)));
    }
    return seen;
  }

  /** Metal's own functions for this scramble what is written next to their results. */
  private static void packedNumbersStayWhole() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var pack = pack(dir, "final.fsh", "void main() { gl_FragColor = vec4(1.0); }", "composite.fsh", """
        #version 430 compatibility
        /* RENDERTARGETS: 1 */
        /* const int colortex1Format = RGBA32UI; */
        layout(location = 0) out uvec4 data;
        void main() {
          vec4 v = gl_FragCoord * 0.01;
          data = uvec4(packUnorm4x8(v), packSnorm4x8(v), packUnorm2x16(v.xy), packSnorm2x16(v.xy));
        }
        """);
    var metal = Pipelines.metal(pack.passes().getFirst().fragment(), false);
    check(!metal.contains("pack_float_to_"), metal);
    for (var kind : List.of("unorm4x8", "snorm4x8", "unorm2x16", "snorm2x16"))
      check(metal.split("mp_pack_" + kind + "\\(").length == 3, kind + " in " + metal);
  }

  private static void computePassesLoad() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var few = """
        #version 430 compatibility
        layout(local_size_x = 8, local_size_y = 4) in;
        const vec2 workGroupsRender = vec2(0.5, 1.0);
        const bool colortex3MipmapEnabled = true;
        layout(rgba16f) writeonly uniform image2D colorimg4;
        uniform sampler2D colortex3;
        uniform float viewWidth;
        shared vec3 few[2][32];
        void main() {
          few[0][gl_LocalInvocationIndex] = vec3(viewWidth);
          barrier();
          imageStore(colorimg4, ivec2(gl_GlobalInvocationID.xy),
              textureLod(colortex3, vec2(0.5), 2.0) + few[0][0].x);
        }
        """;
    var many = """
        #version 430 compatibility
        layout(local_size_x = 256) in;
        const ivec3 workGroups = ivec3(1, 1, 1);
        layout(rgba16f) uniform writeonly image2D colorimg5;
        shared vec3 many[256][9];
        shared float more;
        void main() {
          many[gl_LocalInvocationID.x][0] = vec3(1.0);
          if (gl_NumWorkGroups.x == 1u) barrier();
          if (gl_LocalInvocationID.x == 0u) {
            more = many[255][0].x;
            imageStore(colorimg5, ivec2(0), vec4(more));
          }
        }
        """;
    var pack = pack(dir, "deferred1.fsh", PASS, "deferred1_b.csh", many, "deferred1.csh", few,
        "composite2_a.csh", many, "final.fsh", reader("colortex4", "colortex5"));
    check(pack.notes().isEmpty(), "notes " + pack.notes());
    check(pack.passes().stream().map(p -> p.name() + (p.compute() == null ? "" : " runs")).toList()
        .equals(List.of("deferred1 runs", "deferred1_b runs", "deferred1", "composite2_a runs",
            "final")), "order " + pack.passes().stream().map(Program::name).toList());
    check(Pack.group("deferred1_b").equals("deferred") && Pack.group("composite_z").equals("composite"),
        "groups");
    check(pack.targets().keySet().equals(Set.of(0, 3, 4, 5)), "buffers " + pack.targets().keySet());
    var first = pack.passes().getFirst();
    check(first.samplers().equals(Map.of("colortex3", 0)) && first.mipmaps().equals(Set.of(3))
        && first.targets().isEmpty() && first.vertex() == null, "reads " + first.samplers());
    var compute = first.compute();
    check(first.images().equals(Set.of(Store.COLORS + 4)) && compute.size().equals(List.of(8, 4, 1))
        && compute.shared() == 0, "" + compute);
    // Part of a group still counts.
    check(compute.groups(0, 1001) == 63 && compute.groups(1, 602) == 151 && compute.groups(2, 1) == 1,
        "groups follow the screen");
    var large = pack.passes().get(1).compute();
    check(large.size().equals(List.of(256, 1, 1)) && large.groups(0, 1001) == 1
        && large.shared() == 256 * 9 * 16 + 16, "" + large);

    var struct = """
        #version 430 compatibility
        layout(local_size_x = 64) in;
        const ivec3 workGroups = ivec3(1, 1, 1);
        layout(std430, binding = 1) buffer lights { uint count; uint[6000] data; } ll;
        layout(rgba16f) uniform writeonly image2D colorimg5;
        shared struct {
          uint found; // how many
          uint[ll.data.length()] index, color;
        } sh;
        shared vec2 a, b[2];
        void main() {
          uint i = gl_LocalInvocationIndex;
          sh.index[i] = sh.color[i] = ll.data[i];
          b[i & 1u] = a = vec2(1.0);
          barrier();
          uint at = atomicAdd(sh.found, 1u);
          memoryBarrierShared();
          imageStore(colorimg5, ivec2(at), vec4(sh.index[at] + sh.color[at]) + b[0].x + a.x);
        }
        """;
    var moved = pack(dir, "deferred1.csh", struct, "deferred1_b.csh", few, "composite2_a.csh", few,
        "shaders.properties", "bufferObject.1=24004").passes().getFirst();
    check(moved.compute().shared() == 48016 + 16 + 16, "" + moved.compute());
    var metal = Pipelines.compute(moved.fragment());
    check(!metal.contains("threadgroup ") && metal.contains("[[buffer(17)]]"), metal);
    refused(() -> pack(dir, "deferred1.csh", many.replace("ivec3(1, 1, 1)", "ivec3(2, 1, 1)")),
        "deferred1.csh shares 36880 bytes in each group, and this GPU has 32768");
    refused(() -> pack(dir, "deferred1.csh", few.replace("vec2(0.5, 1.0)", "ivec2(1)")),
        "workGroupsRender = ivec2(1), which is not vec2");
    // Without a shadow map there is nothing to write to.
    var blind = pack(dir, "deferred1.csh", few.replace("colorimg4", "shadowcolorimg0"));
    check(blind.passes().stream().noneMatch(p -> p.name().equals("deferred1") && p.compute() != null)
        && blind.notes().contains("Not run yet: deferred1.csh"), "" + blind.notes());
    refused(() -> pack(dir, "deferred1.csh", few.replace("vec3(viewWidth)", "vec3(broken)")),
        "/deferred1.csh:10");
    refused(() -> pack(dir, "deferred1.csh", few.replace("uniform sampler2D colortex3",
        "uniform samplerCube colortex3")), "deferred1.csh reads samplerCube colortex3");
  }

  /** What colored lights are made of: images of the pack's own, filled from all kinds of programs. */
  private static void lightsPackLoads() throws Exception {
    for (var place : List.of(Worlds.OVERWORLD, "minecraft:the_nether", "minecraft:the_end")) {
      var pack = Pack.load(FIXTURES, "lights", place);
      check(pack.notes().isEmpty(), "notes " + pack.notes());
      check(pack.passes().stream().map(Program::name).toList()
          .equals(List.of("setup", "begin", "shadowcomp", "final")), "passes " + pack.passes());
      check(pack.rules().stores().size() == 5, "images " + pack.rules().stores());
      check(pack.shadow() != null, "the shadow map notes the blocks");
    }
  }

  private static String preprocessed(String text, List<String> odd) throws Glsl.Failure {
    var out = Preprocessor.run(text, Map.of("SET", "3"), odd);
    check(out.chars().filter(c -> c == '\n').count() == text.chars().filter(c -> c == '\n').count(),
        "every line keeps its number: " + out);
    return out.replaceAll("\\s+", " ").strip();
  }

  /** Packs come with mistakes that the drivers they were written on let pass. */
  private static void conditionsAreForgiving() throws Exception {
    var odd = new ArrayList<String>();
    // Each asks whether the first or the second branch counts.
    var answers = new LinkedHashMap<>(Map.of(
        "SET > 2.5", "yes", "SET == 3 && !defined(GONE)", "yes", "GONE", "no", "(SET + 1) / 2 == 2", "yes",
        "defined SET || 1 / 0", "no", "0x10 == 16u", "yes", "SET ? 0 : 1", "no", "1 << SET == 8", "yes"));
    for (var one : answers.entrySet())
      check(preprocessed("#if " + one.getKey() + "\nyes\n#else\nno\n#endif", odd).equals(one.getValue()),
          one.getKey());
    check(odd.equals(List.of("1: #if defined SET || 1 / 0")), "odd " + odd);
    odd.clear();
    check(preprocessed("#if SET\na\n#elif 1\nb\n#else\nc\n#endif\n#endif\nd\n#ifdef GONE\ne", odd)
        .equals("a d"), "branches");
    check(odd.equals(List.of("8: #endif without #if", "11: ends inside an #if")), "odd " + odd);
    odd.clear();
    // Macros with arguments, joined names, one that names itself and one over two lines.
    check(preprocessed("#define TWICE(a) (a) * 2\nTWICE(SET) TWICE", odd).equals("( 3 ) * 2 TWICE"),
        "arguments");
    check(preprocessed("#define JOIN(a, b) a##b\nJOIN(co, lor)", odd).equals("color"), "joined");
    check(preprocessed("#define x x + 1\nx", odd).equals("x + 1"), "itself");
    check(preprocessed("#define LONG 1 + \\\n 2\nLONG", odd).equals("1 + 2"), "two lines");
    check(preprocessed("#define A 1\nA\n#undef A\n#define A 2\nA", odd).equals("1 2"), "again");
    check(odd.isEmpty(), "odd " + odd);
    try {
      preprocessed("#if 0\n#error one\n#endif\n#error two", odd);
      throw new AssertionError("#error counts");
    } catch (Glsl.Failure e) {
      check(e.getMessage().contains(":4:") && e.getMessage().contains("two"), e.getMessage());
    }
  }

  /** The compiler does not take a function of the pack that has the name of one of its own. */
  private static void ownFunctionsMayTakeOldNames() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var pack = pack(dir, "final.fsh", """
        #version 120
        varying vec2 texcoord;
        float round(float x) { return floor(x + 0.5); }
        vec3 max3(vec3 a, vec3 b, vec3 c) { return max(max(a, b), c); }
        float inverse(float x) { return 1.0 / x; }
        void main() {
          vec2 other = round(texcoord * 4.0);
          gl_FragColor = vec4(max3(vec3(round(texcoord.x)), vec3(other, 0.0), vec3(0.1)), inverse(2.0));
        }
        """);
    check(pack.notes().isEmpty() && pack.passes().size() == 1, "" + pack.notes());
  }

  /** Old packs find the texture of a block where others find the first color buffers. */
  private static void timesZeroIsZero() throws Exception {
    var text = """
        #version 450
        layout(location = 0) in vec3 x;
        layout(location = 0) out vec4 y;
        const float NONE = 0.0;
        void main() { y = vec4(%s, 1.0); }
        """;
    // The number of multiplications and divisions left.
    var expected = new LinkedHashMap<String, Integer>();
    expected.put("vec3(NONE * x.x)", 0);
    expected.put("vec3(x.x * -0.0)", 0);
    expected.put("x * NONE", 0);
    expected.put("vec3(0.0) * x", 0);
    expected.put("vec3(0.0) * x.x", 0);
    expected.put("vec3(NONE / x.x)", 0);
    expected.put("vec3(x.x / NONE)", 1);
    expected.put("x * x.x + x * 0.5", 2);
    expected.put("x * vec3(0.0, 0.0, 1.0)", 1);
    for (var entry : expected.entrySet()) {
      var code = Glsl.compile("test", text.formatted(entry.getKey()), Stage.Role.FRAGMENT);
      check(code.position() == 0 && code.remaining() == code.capacity(), "whole program");
      var words = code.order(java.nio.ByteOrder.nativeOrder()).asIntBuffer();
      int left = 0;
      int at = 5;
      for (; at < words.limit(); at += words.get(at) >>> 16) {
        int kind = words.get(at) & 0xffff;
        if (Set.of(133, 136, 142).contains(kind)) left++;
      }
      check(at == words.limit(), "sound program");
      check(left == entry.getValue(), entry + " but " + left);
      // It has to survive the way to Metal as well.
      check(!dev.pearl.Pipelines.metal(code, false).isEmpty(), "translated");
    }
    var exact = text.formatted("vec3(0.0)").replace("void main() {", "void main() { precise float a = 0.0 * x.x;")
        .replace("vec3(0.0),", "vec3(a),");
    var words = Glsl.compile("test", exact, Stage.Role.FRAGMENT).order(java.nio.ByteOrder.nativeOrder()).asIntBuffer();
    int left = 0;
    for (int at = 5; at < words.limit(); at += words.get(at) >>> 16)
      if ((words.get(at) & 0xffff) == 133) left++;
    check(left == 1, "precise is left alone");
  }

  private static void forgottenVariablesAreZero() throws Exception {
    var code = Glsl.compile("test", """
        #version 450
        layout(location = 0) in float x;
        layout(location = 0) out vec4 y;
        void main() {
          float forgotten;
          vec2 list[3];
          if (x < 0.5) { forgotten = x; list[1] = vec2(x); }
          y = vec4(forgotten, list[1], list[int(x)].x);
        }
        """, Stage.Role.FRAGMENT);
    var metal = dev.pearl.Pipelines.metal(code, false);
    check(metal.matches("(?s).*\\bfloat _\\d+ = \\{};.*spvUnsafeArray<float2, 3> _\\d+ = \\{};.*"), metal);
  }

  /** A direction without a length times nothing is nothing, also when a function finds out. */
  private static void constantArgumentsAreFolded() throws Exception {
    var code = Glsl.compile("test", """
        #version 450
        layout(location = 0) in vec3 x;
        layout(location = 0) out vec4 y;
        vec3 scatter(vec3 at, vec3 light) {
          return at + dot(light, vec3(0.3)) * pow(normalize(light), vec3(0.3)) * at.x;
        }
        void main() { y = vec4(scatter(x, vec3(0.0)), 1.0); }
        """, Stage.Role.FRAGMENT);
    var metal = Pipelines.metal(code, false);
    check(!metal.contains("normalize") && !metal.contains("pow"), metal);
  }

  /** Whatever a full-screen pass does not draw over stays. */
  private static void passesKeepWhatTheyLeaveOut() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var head = "#version 330 compatibility\n";
    var covering = new LinkedHashMap<String, Boolean>();
    covering.put("gl_Position = ftransform();", true);
    covering.put("gl_Position = gl_ModelViewProjectionMatrix * gl_Vertex;", true);
    covering.put("gl_Position = gl_ProjectionMatrix * (gl_ModelViewMatrix * gl_Vertex);", true);
    covering.put("gl_Position = vec4(gl_Vertex.xy * 2.0 - 1.0, 0.0, 1.0);", true);
    covering.put("gl_Position = vec4((gl_Vertex.xy * 2.) - 1., 1, 1);", true);
    covering.put("gl_Position = vec4(gl_Vertex.xy - 1.0, 0.0, 1.0);", false);
    covering.put("gl_Position = ftransform();\ngl_Position.x *= 0.5;", false);
    covering.put("gl_Position = ftransform();\ngl_Position = vec4(-1.0);", false);
    covering.put("gl_Position.xy = gl_Vertex.xy; gl_Position.zw = vec2(0, 1);", false);
    for (var entry : covering.entrySet()) {
      var pack = pack(dir, "composite.vsh", head + "void main() { " + entry.getKey() + " }",
          "composite.fsh", head + "void main() { gl_FragData[0] = vec4(1.0); }");
      check(pack.fills(pack.passes().getFirst()) == entry.getValue(), entry.toString());
    }
    var plain = head + "void main() { gl_FragData[0] = vec4(1.0); }";
    var pack = pack(dir,
        "composite.fsh", head + "in vec4 c;\nvoid main() { if (gl_FragCoord.x < 9.0) discard; gl_FragData[0] = vec4(1.0); }",
        "composite1.fsh", plain, "composite2.fsh", plain, "composite3.fsh", plain,
        "composite4.fsh", head + "/* RENDERTARGETS: 0,2 */\nvoid main() { gl_FragData[0] = gl_FragData[1] = vec4(1.0); }",
        "shaders.properties", """
            blend.composite1=ONE SRC_ALPHA ONE ONE
            blend.composite2=off
            scale.composite3=0.5
            blend.composite4.colortex2=ONE ONE
            """);
    check(pack.notes().isEmpty(), "notes " + pack.notes());
    check(pack.passes().stream().map(pack::fills).toList()
        .equals(List.of(false, false, true, false, false)), "kept");
    var none = Optional.<BlendFunction>empty();
    check(pack.rules().blend("composite1", 0, none).equals(Optional.of(new BlendFunction(
        BlendFactor.ONE, BlendFactor.SRC_ALPHA, BlendFactor.ONE, BlendFactor.ONE))), "blended");
    check(pack.rules().blend("composite2", 0, none).isEmpty()
        && pack.rules().blend("composite4", 0, none).isEmpty()
        && pack.rules().blend("composite4", 2, none).isPresent(), "one of two");
  }

  /** The first color buffer also goes by "tex" there, and all have to fit into 16 slots. */
  private static void crowdedPassesReadByTwoNames() throws Exception {
    var names = new ArrayList<>(List.of("tex", "noisetex", "depthtex0", "depthtex1"));
    for (int i = 1; i < 16; i++) names.add("colortex" + i);
    var text = new StringBuilder("#version 330 compatibility\n");
    for (var name : names) text.append("uniform sampler2D " + name + ";\n");
    text.append("void main() { gl_FragData[0] = vec4(0.0)");
    for (var name : names) text.append(" + texture2D(" + name + ", gl_FragCoord.xy)");
    var program = pack(Files.createTempDirectory("packs"), "composite.fsh", text + "; }")
        .passes().getFirst();
    check(program.images().contains(Store.READ) && !program.samplers().containsKey("colortex0"),
        program.samplers() + " " + program.images());
  }

  /** Only old shaders have see-through pixels dropped for them. */
  private static void ownOutputsAreNotTested() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var vertex = "#version 330 compatibility\nvoid main() { gl_Position = ftransform(); }";
    for (boolean old : new boolean[] {true, false}) {
      var pack = pack(dir, "composite.fsh", PASS, "gbuffers_terrain.vsh", vertex, "gbuffers_terrain.fsh",
          "#version 330 compatibility\nuniform float alphaTestRef;\n"
              + (old
                  ? "void main() { gl_FragData[0] = vec4(alphaTestRef); }"
                  : "layout(location = 0) out vec4 mine;\nvoid main() { mine = vec4(alphaTestRef); }"));
      int tested = 0;
      for (var program : pack.world().programs().values())
        if (Pipelines.metal(program.fragment(), false).contains("discard_fragment()")) tested++;
      check(old ? tested > 0 : tested == 0, old + " " + tested);
    }
  }

  private static void screenPassesReadTheFirstBuffer() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var pack = pack(dir, "composite.fsh", """
        #version 120
        uniform sampler2D tex;
        varying vec2 at;
        void main() { gl_FragColor = texture2D(tex, at); }
        """, "composite.vsh", """
        #version 120
        varying vec2 at;
        void main() { gl_Position = ftransform(); at = gl_MultiTexCoord0.st; }
        """);
    var read = pack.passes().getFirst().samplers().keySet();
    check(read.equals(Set.of("colortex0")), "" + read);
  }

  private static void worldProgramsReadTheirTexture() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var world = """
        #version 120
        uniform sampler2D gcolor;
        uniform sampler2D gaux1;
        varying vec2 at;
        void main() { gl_FragData[0] = texture2D(gcolor, at) * texture2D(gaux1, at); }
        """;
    var pack = pack(dir, "composite.fsh", PASS, "gbuffers_terrain.fsh", world,
        "gbuffers_terrain.vsh", """
        #version 120
        varying vec2 at;
        void main() { gl_Position = ftransform(); at = gl_MultiTexCoord0.st; }
        """);
    var read = pack.world().programs().values().iterator().next().samplers().keySet();
    check(read.equals(Set.of("gtexture", "colortex4")) || read.equals(Set.of("gtexture", "gaux1")),
        "" + read);
    // Both names may stand for the same texture.
    pack = pack(dir, "composite.fsh", PASS, "gbuffers_terrain.fsh",
        world.replace("gaux1", "gtexture"));
    check(pack.world().programs().values().iterator().next().samplers().keySet()
        .equals(Set.of("gtexture")), "one texture with two names");
    pack = pack(dir, "composite.fsh", reader("gcolor"));
    check(pack.passes().getFirst().samplers().containsKey("gcolor"), "color buffer");
  }

  /** Packs that focus on something get its distance, and others do without the work. */
  private static void packsFocus() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var focused = """
        #version 120
        const float centerDepthHalflife = 2.0;
        uniform float centerDepthSmooth;
        uniform bool hideGUI;
        void main() { gl_FragColor = vec4(hideGUI ? 0.0 : centerDepthSmooth); }
        """;
    var pack = pack(dir, "final.fsh", focused);
    check(pack.focuses() && pack.lag().focus() == 2 && pack.notes().isEmpty(), "" + pack.notes());
    pack = pack(dir, "final.fsh", PASS, "shaders.properties",
        "uniform.float.far_away = centerDepthSmooth * 2.0");
    check(pack.focuses(), "own value");
    check(!pack(Files.createTempDirectory("packs"), "final.fsh", PASS).focuses(), "nothing");
  }

  /** Metal takes no array of matrices from one stage to the next, so they go one by one. */
  private static void matricesTravelOneByOne() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var pack = pack(dir, "final.vsh", """
        #version 330 compatibility
        flat out mat2x3 fog[2];
        void main() {
          gl_Position = ftransform();
          for (int i = 0; i < 2; i++) fog[i] = mat2x3(float(i));
        }
        """, "final.fsh", """
        #version 330 compatibility
        flat in mat2x3 fog[2];
        void main() { gl_FragColor = vec4(fog[1][0] + fog[0][1], 1.0); }
        """);
    check(pack.passes().size() == 1 && pack.notes().isEmpty(), "" + pack.notes());
  }

  /** Many packs ask for the hidden interface as a number. */
  private static void yesAndNoAreNumbers() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var pack = pack(dir, "final.fsh", """
        #version 330 compatibility
        uniform int hideGUI;
        uniform bool isEyeInWater;
        void main() { gl_FragColor = vec4(isEyeInWater ? 1.0 : float(hideGUI)); }
        """);
    check(pack.passes().size() == 1 && pack.notes().isEmpty(), "" + pack.notes());
  }

  /** A picture only takes a buffer's place until the stage writes to it. */
  private static void picturesEndWhereBuffersBegin() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var look = "uniform sampler2D colortex7;\n/* DRAWBUFFERS:%s */\n"
        + "void main() { gl_FragData[0] = texelFetch(colortex7, ivec2(0), 0); }\n";
    var version = "#version 330 compatibility\n";
    var pack = pack(dir,
        "deferred.fsh", version + look.formatted("7"),
        "composite.fsh", version + look.formatted("0"),
        "composite1.fsh", version + look.formatted("7"),
        "composite2.fsh", version + look.formatted("0"),
        "final.fsh", version + "uniform sampler2D colortex7;\n"
            + "void main() { gl_FragColor = texelFetch(colortex7, ivec2(0), 0); }\n");
    check(
        Textures.written(pack.passes())
            .equals(List.of(Set.of(), Set.of(), Set.of(0), Set.of(0, 7), Set.of(0, 7))),
        "" + Textures.written(pack.passes()));
  }

  /** The shimmer of enchanted things comes from the pack if it wants that, and never twice. */
  private static void packsMayShineThemselves() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var pack = pack(dir, "composite.fsh", PASS, "gbuffers_entities.fsh", """
        #version 120
        uniform sampler2D gtexture;
        varying vec2 at;
        void main() {
          vec4 color = texture2D(gtexture, at);
          #ifdef IRIS_INLINE_GLINT
          if (mc_hasGlint()) { vec3 glint = mc_sampleGlint(); color.rgb += glint * glint; }
          #else
          broken
          #endif
          gl_FragData[0] = color;
        }
        """, "gbuffers_entities.vsh", """
        #version 120
        varying vec2 at;
        void main() { gl_Position = ftransform(); at = gl_MultiTexCoord0.st; }
        """);
    var programs = pack.world().programs().values();
    check(programs.stream().anyMatch(p -> p.samplers().containsKey(Program.GLINT))
        && programs.stream().anyMatch(p -> !p.samplers().containsKey(Program.GLINT)), "glint");
  }

  /** What only strict compilers want: declarations, and both stages of one mind. */
  private static void forgottenPartsAreFilledIn() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var pack = pack(dir, "composite.vsh", """
        #version 330 compatibility
        out vec3 color;
        out vec4 more;
        void main() {
          gl_Position = ftransform();
          color = vec3(rainStrength);
          more = vec4(1.0);
        }
        """, "composite.fsh", """
        #version 330 compatibility
        in vec4 color;
        in vec2 more;
        /* RENDERTARGETS: 1 */
        layout(location = 0) out vec4 result;
        void main() { result = color * more.x * float(worldTime) * viewWidth; }
        """, "final.fsh", reader("colortex1"));
    check(pack.passes().size() == 2 && pack.notes().isEmpty(), "" + pack.notes());
    refused(() -> pack(dir, "composite.fsh", "void main() { gl_FragColor = vec4(viewWidth, nothing, 0.0, 1.0); }"),
        "'nothing' : undeclared identifier");
    // It does not matter what a function gets wrong that nothing calls.
    var idle = pack(dir, "composite.fsh", """
        #version 120
        const vec2 list[2] = vec2[2](vec2(0.0), vec2(1.0));
        float[2] unused(const in vec3 at) {
          if (at.x > 0.5) { return float[2](nothing, 0.0); }
          return float[2](0.0, 1.0);
        }
        void main() { gl_FragColor = vec4(list[1], viewWidth, 1.0); }
        """);
    check(idle.notes().toString().endsWith("so they are left out: unused()]"), "" + idle.notes());
    refused(() -> pack(dir, "composite.fsh", """
        #version 120
        float used() { return nothing; }
        void main() { gl_FragColor = vec4(used()); }
        """), "composite.fsh:2 error: 'nothing' : undeclared identifier");
    // One of them has it as vertex data, the other relies on it being there.
    pack(dir, "composite.fsh", PASS, "gbuffers_block.vsh", """
        #version 120
        attribute float blockEntityId;
        varying float id;
        void main() { id = blockEntityId; gl_Position = ftransform(); }
        """, "gbuffers_block.fsh", """
        #version 420 compatibility
        layout(depth_greater) out float gl_FragDepth;
        void main() { gl_FragDepth = gl_FragCoord.z; gl_FragColor = vec4(blockEntityId, entityId, fogShape, 1.0); }
        """);
    // Whatever stands around the word layout.
    pack(dir, "composite.fsh", """
        #version 430 compatibility
        uniform layout(rgba16f) restrict writeonly image2D colorimg2;
        void main() { imageStore(colorimg2, ivec2(gl_FragCoord.xy), vec4(1.0)); }
        """);
  }

  private static void formatsAreKept() throws Exception {
    // The names OpenGL has for them, and what the documentation allows for color buffers.
    for (var name : ("R8 RG8 RGB8 RGBA8 R8_SNORM RG8_SNORM RGB8_SNORM RGBA8_SNORM R16 RG16 RGB16 RGBA16"
        + " R16_SNORM RG16_SNORM RGB16_SNORM RGBA16_SNORM R16F RG16F RGB16F RGBA16F R32F RG32F RGB32F"
        + " RGBA32F R8I RG8I RGB8I RGBA8I R8UI RG8UI RGB8UI RGBA8UI R16I RG16I RGB16I RGBA16I R16UI RG16UI"
        + " RGB16UI RGBA16UI R32I RG32I RGB32I RGBA32I R32UI RG32UI RGB32UI RGBA32UI RGBA2 RGBA4 R3_G3_B2"
        + " RGB5_A1 RGB565 RGB10_A2 RGB10_A2UI R11F_G11F_B10F RGB9_E5").split(" ")) {
      var format = Formats.of(name);
      check(format != null, name);
      var letter = name.endsWith("UI") ? "u" : name.endsWith("I") ? "i" : "";
      check(Formats.letter(format).equals(letter) && Formats.whole(format) != letter.isEmpty(), name);
    }
    check(Formats.of("RGBA7") == null, "unknown");

    // Whole numbers go in and out as they are, and plain colors are turned into them.
    var pack = pack(Files.createTempDirectory("packs"), "composite.fsh", """
        #version 330 compatibility
        const int colortex1Format = RGBA32UI;
        const int gaux1Format = R16I;
        /* RENDERTARGETS: 1,4 */
        layout(location = 0) out uvec4 whole;
        layout(location = 1) out vec4 plain;
        void main() { whole = uvec4(7u); plain = vec4(3.0); }
        """, "final.fsh", """
        #version 330 compatibility
        uniform usampler2D colortex1;
        uniform sampler2D colortex4;
        out vec4 color;
        void main() { color = vec4(texelFetch(colortex1, ivec2(0), 0)) + texture(colortex4, vec2(0.5)); }
        """);
    check(pack.targets().get(1).format() == GpuFormat.RGBA32_UINT
        && pack.targets().get(4).format() == GpuFormat.R16_SINT, "" + pack.targets());
    check(pack.passes().getLast().samplers().keySet()
        .equals(Set.of("usampler2D colortex1", "missing sampler2D colortex4")),
        "" + pack.passes().getLast().samplers());
  }

  private static void memoryIsShared() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var fill = """
        #version 430 compatibility
        layout(local_size_x = 1) in;
        const ivec3 workGroups = ivec3(1, 1, 1);
        layout(std430, binding = 3) buffer Lights { int count; vec4 all[]; } lights;
        void main() { lights.count = 1; lights.all[0] = vec4(1.0); }
        """;
    var pack = pack(dir, "start.bin", "12345", "setup.csh", fill, "final.fsh", """
        #version 430 compatibility
        layout(binding = 3, std430) readonly buffer Lights { int count; vec4 all[]; } lights;
        layout(std430, binding = 0) buffer Screen { float exposure; };
        void main() { exposure += 1.0; gl_FragColor = lights.all[lights.count - 1] * exposure; }
        """, "gbuffers_basic.vsh", """
        #version 430 compatibility
        #define MANY 64 // [32 64 128]
        layout(std430, binding = 8) buffer Seen { uint seen; };
        void main() { atomicAdd(seen, 1u); gl_Position = ftransform(); }
        """, "gbuffers_basic.fsh", PASS, "shaders.properties", """
        iris.features.required = SSBO
        #ifdef IRIS_FEATURE_SSBO
          bufferObject.0 = 16 true 0.5 1
          bufferObject.3 = MANY start.bin
          bufferObject.8 = 4 false 0 0
        #endif
        """);
    check(pack.notes().isEmpty(), "notes " + pack.notes());
    check(pack.passes().getFirst().buffers().equals(Set.of(3))
        && pack.passes().getLast().buffers().equals(Set.of(0, 3)), "slots");
    check(pack.world().programs().values().stream().allMatch(p -> p.buffers().equals(Set.of(8))), "world");
    var all = pack.rules().storages();
    check(all.keySet().equals(Set.of(0, 3, 8)), "" + all);
    check(all.get(0).relative() && all.get(0).size(101, 10) == 16 * 50 * 10
        && all.get(8).size(101, 10) == 4 && !all.get(8).relative(), "" + all);
    // A copy to the GPU takes four bytes at a time.
    var start = all.get(3);
    check(start.bytes() == 64 && start.contents().capacity() == 8 && start.contents().get(4) == '5'
        && start.contents().get(5) == 0, "" + start);
    check(Pipelines.metal(pack.passes().getLast().fragment(), false).contains("[[buffer(3)]]"), "slot in Metal");
    for (var broken : List.of("bufferObject.9 = 16", "bufferObject.1 = many", "bufferObject.1 = 16 true 1"))
      check(pack(dir, "shaders.properties", broken).notes().toString().contains("makes no sense here: bufferObject"),
          broken);
    check(pack(dir, "shaders.properties", "bufferObject.1 = 4 start.bin").notes().toString()
        .contains("start.bin is larger than its buffer"), "too small");
    check(pack(dir, "shaders.properties", "bufferObject.1 = 4 gone.bin").notes().toString()
        .contains("There is no gone.bin"), "no file");
  }

  /** Metal draws to eight buffers at once, and packs have more. */
  private static void buffersFormGroups() {
    check(Pack.World.groups(List.of()).equals(List.of(List.of(0))), "always one");
    check(Pack.World.groups(List.of(List.of(3, 1), List.of(7, 2))).equals(List.of(List.of(0, 1, 2, 3, 7))),
        "one is enough");
    var programs = List.of(List.of(9, 10), List.of(1, 2, 3, 4, 5, 6), List.of(0), List.of(7, 8, 9), List.of(1, 9));
    var groups = Pack.World.groups(programs);
    check(groups.size() == 2 && groups.getFirst().getFirst() == 0, "" + groups);
    for (var group : groups) check(group.size() <= Pack.AT_ONCE, "" + groups);
    for (var program : programs)
      check(groups.get(Pack.World.group(groups, program)).containsAll(program), program + " in " + groups);
  }

  private static void ownImagesLoad() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var lines = """
        iris.features.required = CUSTOM_IMAGES
        iris.features.optional = TESSELLATION_SHADERS COMPUTE_SHADERS
        #if defined IRIS_FEATURE_CUSTOM_IMAGES && !defined IRIS_FEATURE_TESSELLATION_SHADERS
          image.voxel_img = voxel_sampler red_integer r16ui unsigned_int true false SPREAD HIGH SPREAD
        #endif
        size.buffer.colortex5 = SHARE SHARE
        image.light_img = light_sampler rgba RGBA16F half_float false false 128 64 128
        image.flat_img = none rgba r11f_g11f_b10f float false true 0.5 1
        """;
    // An old version, with an extension for the images.
    var vertex = """
        #version 130
        #extension GL_ARB_shader_image_load_store : enable
        writeonly uniform uimage3D voxel_img;
        attribute vec4 mc_Entity;
        uniform mat4 shadowModelViewInverse;
        void main() {
          ivec3 at = ivec3((shadowModelViewInverse * gl_ModelViewMatrix * gl_Vertex).xyz) + 64;
          if (gl_VertexID % 4 == 0) imageStore(voxel_img, at, uvec4(uint(mc_Entity.x), 0u, 0u, 0u));
          gl_Position = ftransform();
        }
        """;
    var spread = """
        #version 430 compatibility
        layout(local_size_x = 8, local_size_y = 8, local_size_z = 8) in;
        const ivec3 workGroups = ivec3(16, 8, 16);
        uniform usampler3D voxel_sampler;
        uniform sampler3D light_sampler;
        layout(rgba16f) uniform image3D light_img;
        void main() {
          ivec3 at = ivec3(gl_GlobalInvocationID);
          float here = float(texelFetch(voxel_sampler, at, 0).r);
          imageStore(light_img, at, texelFetch(light_sampler, at, 0) * 0.5 + here);
        }
        """;
    var setup = """
        #version 430 compatibility
        layout(local_size_x = 1) in;
        const ivec3 workGroups = ivec3(1, 1, 1);
        layout(r11f_g11f_b10f) uniform image2D flat_img;
        void main() { imageStore(flat_img, ivec2(0), imageLoad(flat_img, ivec2(1)) + 1.0); }
        """;
    var last = """
        #version 430 compatibility
        #define SPREAD 128 // [128 256]
        #define HIGH 64 // [64 128]
        #define SHARE 0.5 // [0.5 1.0]
        #if !defined IS_IRIS || IRIS_VERSION < 11103 || !defined IRIS_FEATURE_COMPUTE_SHADERS
          broken
        #endif
        uniform sampler3D light_sampler;
        uniform sampler2D colortex5;
        uniform ivec3 cameraPositionInt, previousCameraPositionInt;
        uniform vec3 cameraPositionFract, previousCameraPositionFract;
        layout(r11f_g11f_b10f) uniform image2D flat_img;
        void main() {
          imageStore(flat_img, ivec2(2), vec4(1.0));
          vec3 moved = vec3(cameraPositionInt - previousCameraPositionInt)
              + cameraPositionFract - previousCameraPositionFract;
          gl_FragColor = texture(light_sampler, vec3(0.5) + moved) + texture(colortex5, vec2(0.5));
        }
        """;
    var all = new String[] {"block.properties", "block.1=stone", "shaders.properties", lines, "shadow.vsh", vertex, "shadow.fsh", PASS,
        "shadowcomp.csh", spread, "setup.csh", setup, "begin.fsh", PASS, "final.fsh", last};
    var pack = pack(dir, all);
    check(pack.notes().isEmpty(), "notes " + pack.notes());
    check(pack.passes().stream().map(Program::name).toList()
        .equals(List.of("setup", "begin", "shadowcomp", "final")), "order " + pack.passes());
    // Nothing reads the shadow map, but drawing it finds the blocks.
    check(pack.shadow() != null, "shadow map");
    // Packs only note terrain, which they know by the number of its stage.
    var parts = new TreeSet<String>();
    for (var pipeline : Geometry.pipelines()) {
      var geometry = Geometry.of(pipeline, Place.SHADOW, false);
      if (geometry != null && geometry.kind() == Geometry.Kind.TERRAIN)
        parts.add(Geometry.STAGES.get(geometry.stage("shadow")));
      if (geometry != null && geometry.kind() == Geometry.Kind.ENTITY)
        check(Geometry.STAGES.get(geometry.stage("shadow"))
            .equals(geometry.standing() ? "BLOCK_ENTITIES" : "ENTITIES"), "mobs and chests");
    }
    check(parts.equals(Set.of("TERRAIN_SOLID", "TERRAIN_CUTOUT", "TERRAIN_TRANSLUCENT")), "" + parts);
    for (var program : pack.shadow().casters().programs().values()) {
      check(program.images().equals(Set.of(Store.OWN)), "blocks " + program.images());
      var code = Pipelines.metal(program.vertex(), true);
      check(code.matches("(?s).*texture3d<uint, access::write> \\w+ \\[\\[texture\\(32\\)]].*"), code);
    }
    var comp = pack.passes().get(2);
    check(comp.samplers().isEmpty() && comp.images().equals(
        Set.of(Store.OWN + 1, Compute.SMOOTH + 1, Compute.SHARP)), "" + comp.images());
    var end = pack.passes().getLast();
    check(end.images().equals(Set.of(Store.OWN + 2, Compute.SMOOTH + 1)), "" + end.images());
    var metal = Pipelines.metal(end.fragment(), false);
    var volume = java.util.regex.Pattern.compile("texture3d<float> (\\w+) \\[\\[texture\\(73\\)]]").matcher(metal);
    check(volume.find(), metal);
    check(metal.contains("constexpr sampler " + volume.group(1) + "Smplr(filter::linear")
        && !metal.contains(volume.group(1) + "Smplr [[sampler("), metal);
    check(pack.rules().size(5).width(1000) == 500, "a size by the name of an option");
    var stores = List.copyOf(pack.rules().stores());
    check(stores.getFirst().clear() && stores.getFirst().letter().equals("u")
        && stores.getFirst().depth() == 128 && stores.getFirst().height(9999) == 64
        && !stores.get(1).clear() && stores.get(1).letter().isEmpty(), "" + stores);
    var flat = stores.getLast();
    check(flat.sampler() == null && flat.depth() == 0 && flat.width(1001) == 500
        && flat.height(601) == 601, "" + flat);

    for (var broken : List.of("r8ui unsigned_int maybe false 8 8", "r8ui unsigned_int true false 8",
        "what unsigned_int true false 8 8", "r8ui unsigned_int true false 8 8 4096",
        "r8ui unsigned_int true false 0 8", "r8ui unsigned_int true true 0.5 9.5"))
      check(pack(Files.createTempDirectory("packs"), "final.fsh", PASS, "shaders.properties", "image.a=b red_integer " + broken)
          .notes().toString().contains("makes no sense here: image.a"), broken);
    // Metal counts all samplers, those in the code too. Buffers make room where they can.
    var names = new ArrayList<String>();
    for (int i = 0; i < 14; i++) names.add("colortex" + i);
    names.addAll(List.of("gaux1", "depthtex0", "depthtex1", "noisetex"));
    var crowded = pack(Files.createTempDirectory("packs"), "composite.fsh",
        reader(names.toArray(String[]::new)), "composite1.fsh",
        reader(names.subList(0, 14).toArray(String[]::new)), "final.fsh", PASS);
    var full = crowded.passes().getFirst();
    check(full.samplers().size() == 15 && full.samplers().containsKey("gaux1")
        && full.images().equals(Set.of(Store.READ, Store.READ + 1, Store.READ + 10)),
        full.samplers() + " " + full.images());
    check(Pipelines.metal(full.fragment(), false).contains(" [[texture(98)]]"), "slot");
    check(crowded.passes().get(1).images().isEmpty(), "enough room");
    check(crowded.targets().keySet().containsAll(Set.of(0, 1, 10)), "" + crowded.targets());
    // An image without a line gets one pixel, so the shaders still have something to write to.
    var lent = pack(Files.createTempDirectory("packs"), "final.fsh", PASS, "setup.csh", setup);
    check(lent.notes().equals(List.of("Images that do not exist, so they stay empty: flat_img"))
        && lent.rules().stores().size() == 1 && lent.rules().stores().iterator().next().width(1000) == 1
        && lent.passes().getFirst().images().equals(Set.of(Store.OWN)), "" + lent.notes());
    var other = pack(Files.createTempDirectory("packs"), "shaders.properties", lines, "final.fsh",
        last.replace("sampler3D", "usampler3D").replace("gl_FragColor = ", "gl_FragColor = vec4(1) * "));
    check(other.notes().contains(
        "Textures that do not exist there, so they are blank: light_sampler in final"), "" + other.notes());
    refused(() -> pack(Files.createTempDirectory("packs"), "final.fsh", PASS, "gbuffers_basic.fsh",
        "layout(rgba8) uniform image2D colorimg0;\n"
            + "void main() { imageStore(colorimg0, ivec2(0), vec4(1)); gl_FragColor = vec4(1); }"),
        "writes an image that is also what it draws to");
  }

  /** What Iris tells packs about the player and the world, which they ask for once they know it. */
  private static void irisValuesExist() throws Exception {
    var wanted = Map.of(
        "vec3", "playerLookVector playerBodyVector vehicleLookVector relativeVehiclePosition"
            + " currentSelectedBlockPos",
        "ivec3", "currentDate currentTime",
        "ivec2", "currentYearTime",
        "float", "previousEndFlashIntensity thunderStrength constantMood ambientLight"
            + " currentPlayerHealth maxPlayerHealth currentPlayerHunger maxPlayerHunger"
            + " currentPlayerArmor maxPlayerArmor currentPlayerAir maxPlayerAir",
        "int", "bedrockLevel heightLimit logicalHeightLimit currentColorSpace vehicleId"
            + " currentSelectedBlockId",
        "bool", "hasCeiling hasSkylight firstPersonCamera isSpectator isRightHanded isElytraFlying"
            + " isRiding vehicleInWater feetInWater inSwimmingAnimation is_sneaking is_sprinting"
            + " is_hurt is_burning is_on_ground is_invisible");
    var code = new StringBuilder("#version 330 compatibility\n");
    var sum = new StringBuilder("void main() {\n  float all = 0.0;\n");
    wanted.forEach((type, names) -> {
      for (var name : names.split(" ")) {
        code.append("uniform " + type + " " + name + ";\n");
        sum.append("  all += float(" + name + (type.contains("vec") ? ".y" : "") + ");\n");
      }
    });
    var pack = pack(Files.createTempDirectory("packs"), "final.fsh",
        code + "" + sum + "  gl_FragColor = vec4(all);\n}\n", "shaders.properties",
        "uniform.float.tired = if(is_sprinting && currentPlayerHunger < 0.5, 1.0, 0.0)");
    check(pack.notes().isEmpty(), "notes " + pack.notes());
    // It climbs with the mood, stays when that starts over, and falls with it.
    float mood = Frame.constantMood(0.5f, 0.5f, 0.75f);
    check(mood == 0.75f && Frame.constantMood(0.99f, 0.99f, 0) == 1, "climbs");
    check(Frame.constantMood(1, 0, 0.25f) == 1 && Frame.constantMood(1, 0.5f, 0.25f) == 0.75f, "falls");
  }

  private static void biomesHaveCategories() throws Exception {
    check(Climate.KINDS.size() == 17 && Climate.KINDS.indexOf("PLAINS") == 5
        && Climate.KINDS.indexOf("NETHER") == 16, "numbers");
    var names = Map.of("desert", "DESERT", "mangrove_swamp", "SWAMP", "ice_spikes", "ICY",
        "snowy_plains", "ICY", "sunflower_plains", "PLAINS", "stony_shore", "BEACH",
        "mushroom_fields", "MUSHROOM", "the_void", "NONE");
    names.forEach((name, kind) -> check(Climate.named(name).equals(kind), name));
    var pack = pack(Files.createTempDirectory("packs"), "final.fsh",
        "uniform float cold;\nuniform int biome_category;\nuniform vec4 lightningBoltPosition;\n"
            + "uniform vec3 endFlashPosition;\nvoid main() { gl_FragColor = cold"
            + " * lightningBoltPosition + vec4(endFlashPosition, float(biome_category)); }",
        "shaders.properties",
        "uniform.float.cold=if(in(biome_category, CAT_ICY, CAT_TAIGA), rainfall, 0.0)");
    check(pack.notes().isEmpty() && pack.passes().getFirst().ignoredUniforms().isEmpty(),
        "notes " + pack.notes());
    check(pack(Files.createTempDirectory("packs"), "final.fsh", PASS, "shaders.properties",
        "uniform.float.cold=CAT_SPACE").notes().toString().contains("there is no CAT_SPACE"), "odd");
    // Straight ahead of a player who looks at it.
    check(Frame.flash(0, 180).distance(0, 0, -100) < 1e-3f
        && Frame.flash(-90, 0).distance(0, 100, 0) < 1e-3f, "flash " + Frame.flash(0, 180));
  }

  /** Packs that write numbers mean the ones of Minecraft 1.20, whatever anyone asked for before. */
  private static void biomesKeepTheirNumbers() {
    var numbers = Map.of("pale_garden", -1, "the_void", 0, "desert", 5, "swamp", 6, "dark_forest", 11,
        "jungle", 23, "jagged_peaks", 34, "frozen_river", 37, "lush_caves", 52, "end_barrens", 63);
    int late = Values.biome("some_mod_biome");
    check(late > 63 && Values.biome("SOME_MOD_BIOME") == late, "later ones " + late);
    numbers.forEach((name, number) -> {
      int got = Values.biome(name);
      check(name.equals("pale_garden") ? got > 63 && got != late : got == number, name + " is " + got);
    });
  }

  /** What newer packs write that the translation could trip over. */
  private static void modernGlslTranslates() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var light = "struct Light { vec3 color; float power[2]; mat3 turn; };\n";
    var pack = pack(dir, "light.glsl", light,
        "composite.vsh", "#version 330 compatibility\n#include \"/light.glsl\"\n"
            + "flat out Light light;\nout vec2 uv;\nvoid main() {\n  light.color = vec3(1.0);\n"
            + "  light.power[0] = light.power[1] = 0.5;\n  light.turn = mat3(1.0);\n"
            + "  uv = gl_MultiTexCoord0.xy;\n  gl_Position = ftransform();\n}\n",
        "composite.fsh", "#version 330 compatibility\n#include \"/light.glsl\"\n"
            + "flat in Light light;\nin vec2 uv;\nuniform sampler2D colortex0;\n"
            + "float bright(sampler2D sampler, vec2 at) { return texture(sampler, at).x; }\n"
            + "void main() {\n  float new = bright(colortex0, uv) * light.power[1];\n"
            + "  gl_FragData[0] = vec4(light.turn * light.color * new, 1.0);\n}\n");
    check(pack.notes().isEmpty(), "notes " + pack.notes());
    // Metal wants all four parts of a color, however many the shader gives.
    var narrow = pack(Files.createTempDirectory("packs"), "composite.fsh", """
        #version 330 compatibility
        layout(location = 0) out vec3 color;
        layout(location = 1) out float depth;
        layout(location = 2) out vec4 all;
        layout(location = 3) out vec2 spare;
        /* RENDERTARGETS: 0,3,5 */
        void main() { color = vec3(1.0); depth = 0.5; all = vec4(0.0); spare = vec2(0.0); }
        """).passes().getFirst();
    var whole = Pipelines.metal(narrow.fragment(), false);
    check(narrow.targets().equals(List.of(0, 3, 5))
        && whole.split("float4 \\w+ \\[\\[color\\(").length == 4 && !whole.contains("color(3)"),
        "whole colors");
    refused(() -> pack(dir, "composite.fsh", "#version 330 compatibility\n"
        + "#include \"/light.glsl\"\nflat in Light light;\n"
        + "void main() { gl_FragData[0] = vec4(light.missing); }"), "/composite.fsh:4");
  }

  private static void switchesCountWhereverTheyAreRead() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var files = new String[] {"settings.glsl", "#define FANCY\n#define UNREAD\n",
        "final.fsh", "#include \"/settings.glsl\"\n" + PASS,
        "composite.fsh", "#include \"/settings.glsl\"\n#ifdef FANCY\n/* DRAWBUFFERS:1 */\n#else\n"
            + "/* DRAWBUFFERS:2 */\n#endif\nvoid main() { gl_FragData[0] = vec4(1.0); }"};
    check(pack(dir, files).passes().getFirst().targets().equals(List.of(1)), "as it ships");
    Files.writeString(dir.resolve("p.txt"), "FANCY=false\nUNREAD=false\n");
    var pack = pack(dir, files);
    check(pack.passes().getFirst().targets().equals(List.of(2)), "switched off");
    check(pack.notes().equals(List.of("p.txt: there is no option UNREAD")), "" + pack.notes());
  }

  private static void oddPicturesAreReported() throws Exception {
    var dir = Files.createTempDirectory("packs");
    picture(dir, "good.png", 1, 1, -1);
    picture(dir, "wide.png", 8193, 1, -1);
    picture(dir, "odd.png", 1, 1, -1);
    var pack = pack(dir, "final.fsh", reader("colortex1", "colortex2", "colortex3", "colortex4"),
        "bad.png", "not a picture", "odd.png.mcmeta", "[}", "shaders.properties", """
        texture.composite.colortex1=missing.png
        texture.composite.colortex2=bad.png
        texture.composite.colortex3=wide.png
        texture.composite.colortex4=odd.png
        texture.composite.colortex5=../../outside.png
        texture.composite.colortex99=good.png
        texture.composite.normals=good.png
        customTexture.colortex1=good.png
        texture.other.colortex1=good.png
        texture.composite.colortex6=minecraft:textures/block/dirt.png
        """);
    var notes = String.join("\n", pack.notes());
    for (var expected : List.of(
        "colortex1 is left out: There is no missing.png",
        "colortex2 is left out: bad.png is not a PNG file the game can read",
        "colortex3 is left out: wide.png is larger than 8192 pixels",
        "colortex4 is left out: odd.png.mcmeta makes no sense",
        "colortex5 is left out: ../../outside.png points outside the pack",
        "not supported yet: texture.other.colortex1"))
      check(notes.contains(expected), "expected \"" + expected + "\" in " + notes);
    // One of the game's own has no contents here. The renderer looks it up.
    var dirt = pack.rules().textures().find("composite", "colortex6");
    check(dirt.game().equals("minecraft:textures/block/dirt.png") && dirt.texels() == null, "" + dirt);
    check(pack.notes().size() == 7, "notes " + notes);
    // Whatever is left out reads the usual buffer.
    check(pack.targets().keySet().equals(Set.of(1, 2, 3, 4, 0)), "buffers " + pack.targets());
    var unknown = pack(dir, "final.fsh", reader("mine"));
    check(unknown.passes().getLast().samplers().keySet().equals(Set.of("missing sampler2D mine"))
        && unknown.notes().contains("Textures that do not exist there, so they are blank: mine in final"),
        "" + unknown.notes());
  }

  /** Runs lines for some frames of the same length and returns the last value of each. */
  // What a pack's options stand for. The last ones have no number.
  private static final Map<String, String> MACROS =
      Map.of("FOG", "2", "HALF_FOG", "(FOG * 0.5)", "RAINY", "", "ROUND", "ROUND + 1");

  private static Map<String, List<Double>> calculated(
      Map<String, String> lines, ByteBuffer game, double seconds, int frames) {
    var odd = new ArrayList<String>();
    var values = Values.load(lines, MACROS, odd);
    check(odd.isEmpty(), "odd " + odd);
    var numbers = values.start();
    var buffer = ByteBuffer.allocate(values.size()).order(ByteOrder.nativeOrder());
    buffer.put(0, game, 0, Uniforms.SIZE);
    for (int i = 0; i < frames; i++) values.run(numbers, buffer, seconds);
    var out = new HashMap<String, List<Double>>();
    values.fields().forEach((name, field) -> {
      check(field.offset() >= Uniforms.SIZE && field.offset() + 4 <= values.size(), "place of " + name);
      var type = field.type();
      int parts = type.startsWith("vec") ? type.charAt(3) - '0' : 1;
      check(field.offset() % (parts == 1 ? 4 : parts == 2 ? 8 : 16) == 0, "alignment of " + name);
      var read = new ArrayList<Double>();
      for (int i = 0; i < parts; i++)
        read.add(type.matches("int|bool") ? buffer.getInt(field.offset() + 4 * i)
            : (double) buffer.getFloat(field.offset() + 4 * i));
      out.put(name, read);
    });
    return out;
  }

  private static ByteBuffer game() {
    // JOML writes matrices to an address, which only these have.
    return ByteBuffer.allocateDirect(Uniforms.SIZE).order(ByteOrder.nativeOrder());
  }

  private static void valuesAreCalculated() throws Exception {
    var game = game();
    Uniforms.put(game, "eyeBrightness", 32, 240);
    Uniforms.put(game, "cameraPosition", new Vector3f(10, 64, -3));
    Uniforms.put(game, "previousCameraPosition", new Vector3f(9.5f, 64, -3));
    Uniforms.put(game, "frameCounter", 13);
    Uniforms.put(game, "rainStrength", 0.25f);
    Uniforms.put(game, "heavyFog", true);
    Uniforms.put(game, "biome", Values.biome("nether_wastes"));
    Uniforms.put(game, "biome_precipitation", 1);
    // Columns come first in memory, packs ask by row.
    Uniforms.put(game, "gbufferModelView", new Matrix4f().translation(5, 6, 7));
    // Expressions and what they should give.
    var expected = new LinkedHashMap<String, Double>();
    expected.put("1 + 2 * 3 - 4 / 8", 6.5);
    expected.put("(1 + 2) * -3", -9.0);
    expected.put("2 - 3 - 4", -5.0);
    expected.put("- - 2e1 + .5f", 20.5);
    expected.put("17 % 5", 2.0);
    expected.put("frameCounter % 8", 5.0);
    expected.put("1 < 2 && !(3 >= 4) || 1 / 0 == 0", 1.0);
    expected.put("1 + 1 == 2", 1.0);
    expected.put("2 != 2", 0.0);
    expected.put("true + pi * false", 1.0);
    expected.put("eyeBrightness.y / 240.0", 1.0);
    expected.put("eyeBrightness.r", 32.0);
    expected.put("cameraPosition.x - previousCameraPosition.0", 0.5);
    // The column comes first, as in GLSL.
    expected.put("gbufferModelView.3.1", 6.0);
    expected.put("gbufferModelView.1.3", 0.0);
    expected.put("gbufferModelView.3.z", 7.0);
    expected.put("10.0 / (FOG + HALF_FOG * 3)", 2.0);
    expected.put("if(heavyFog, 3, 4)", 3.0);
    expected.put("if(0, 1, 0, 2, 5)", 5.0);
    expected.put("ifb(0, 1, 7, 2, 5)", 2.0);
    expected.put("in(biome, BIOME_PLAINS, BIOME_NETHER_WASTES)", 1.0);
    expected.put("in(biome, BIOME_PLAINS)", 0.0);
    expected.put("biome_precipitation == PPT_RAIN", 1.0);
    expected.put("PPT_SNOW", 2.0);
    expected.put("between(3, 3, 4) + between(5, 3, 4)", 1.0);
    expected.put("equals(1, 1.1, 0.2) + equals(1, 1.1, 0.05)", 1.0);
    expected.put("min(3, 1, 2) + max(3, 10, 2)", 11.0);
    expected.put("clamp(7, 0, 5) + clamp(-7, 0, 5)", 5.0);
    expected.put("floor(-1.5) + ceil(1.2) + round(2.5)", 3.0);
    expected.put("frac(-0.25) + fmod(-1, 4)", 3.75);
    expected.put("signum(-3) + sign(2) + abs(-4)", 4.0);
    expected.put("sin(torad(90)) + cos(0) + todeg(pi)", 182.0);
    expected.put("tan(radians(45)) + asin(1) + acos(1) - degrees(pi) / 360 * pi", 1.0);
    expected.put("sqrt(16) + pow(2, 3) + exp(0) + exp2(4) + exp10(2)", 129.0);
    expected.put("log(exp(2)) + log(3, 9) + log2(8) + log10(1000)", 10.0);
    expected.put("atan(1) * 4 / pi + atan2(1, 1) * 4 / pi + atan(-1, -1) * 4 / pi", -1.0);
    expected.put("mix(2, 4, 0.25) + lerp(0.25, 2, 4) + edge(2, 1) + edge(2, 2)", 6.0);
    expected.put("random() < 1 && random(5, 6) >= 5", 1.0);
    var lines = new LinkedHashMap<String, String>();
    for (var expression : expected.keySet())
      lines.put("uniform.float.v" + lines.size(), expression);
    // Lines may use others in any order. A variable stays out of the shaders' reach.
    lines.put("uniform.vec3.direction", "vec3(up.xy0, 1, 2) * twice + vec3(1, 1, 1)".replace(".xy0", ".y"));
    lines.put("uniform.vec2.high", "max(up, 1)");
    lines.put("uniform.vec4.all", "vec4(up, up)");
    lines.put("uniform.float.last", "all.w + all.3");
    lines.put("variable.vec2.up", "vec2(0, 3)");
    lines.put("variable.int.twice", "2.9");
    lines.put("uniform.int.whole", "-2.9");
    lines.put("uniform.bool.any", "0.5");
    var out = calculated(lines, game, 0.01, 2);
    int i = 0;
    for (var e : expected.entrySet()) {
      double got = out.get("v" + i++).getFirst();
      check(java.lang.Math.abs(got - e.getValue()) < 1e-5, e.getKey() + " gave " + got);
    }
    check(out.get("direction").equals(List.of(7.0, 3.0, 5.0)), "vec3 " + out.get("direction"));
    check(out.get("high").equals(List.of(1.0, 3.0)), "vec2 " + out.get("high"));
    check(out.get("all").equals(List.of(0.0, 3.0, 0.0, 3.0)) && out.get("last").equals(List.of(6.0)),
        "vec4 " + out.get("all") + out.get("last"));
    check(out.get("whole").equals(List.of(-2.0)) && out.get("any").equals(List.of(1.0)), "whole");
    check(!out.containsKey("up") && !out.containsKey("twice"), "variables");
  }

  private static void valuesFollowSlowly() throws Exception {
    var lines = Map.of(
        "uniform.float.rise", "smooth(1, rainStrength, 3, 6)",
        "uniform.float.fall", "smooth(1, 1 - rainStrength, 3, 6)",
        "uniform.float.usual", "smooth(rainStrength)",
        "uniform.float.both", "smooth(7, rainStrength, 2)",
        "uniform.float.unnamed", "smooth(rainStrength * 1, 0, 6)",
        "uniform.vec2.pair", "smooth(vec2(rainStrength, 1 - rainStrength), 3, 6)");
    // However fast the game runs, it is the same after three seconds.
    for (int rate : new int[] {10, 60, 240}) {
      var odd = new ArrayList<String>();
      var values = Values.load(lines, MACROS, odd);
      var numbers = values.start();
      var game = ByteBuffer.allocate(values.size()).order(ByteOrder.nativeOrder());
      java.util.function.ToDoubleFunction<String> read =
          name -> game.getFloat(values.fields().get(name).offset());
      values.run(numbers, game, 0);
      check(read.applyAsDouble("rise") == 0 && read.applyAsDouble("fall") == 1, "first values");
      Uniforms.put(game, "rainStrength", 1f);
      for (int i = 0; i < 3 * rate; i++) values.run(numbers, game, 1.0 / rate);
      var got = new ArrayList<Double>();
      for (var name : List.of("rise", "fall", "usual", "both", "unnamed", "pair"))
        got.add(read.applyAsDouble(name));
      var expected = List.of(0.99, 0.1, 0.999999, 0.999, 1.0, 0.99);
      for (int i = 0; i < got.size(); i++)
        check(java.lang.Math.abs(got.get(i) - expected.get(i)) < 1e-3, rate + " fps: " + got);
      check(java.lang.Math.abs(game.getFloat(values.fields().get("pair").offset() + 4) - 0.1) < 1e-3,
          "the other half");
    }
    // The ground dries slower than it gets wet.
    float wet = Frame.Lag.follow(0, 1, 200, 10);
    check(wet == 0.5f && Frame.Lag.follow(Float.NaN, 1, 200, 10) == 1
        && Frame.Lag.follow(1, 0, 600, 30) == 0.5f && Frame.Lag.follow(3, 1, 0, 0) == 1, "half " + wet);
  }

  private static void oddValuesAreReported() throws Exception {
    var expected = new LinkedHashMap<String, String>();
    expected.put("1 +", "the end is missing");
    expected.put("(1", "a ) is missing");
    expected.put("sin(1", "a ) is missing after sin");
    expected.put("sin(1, 2)", "sin cannot take 2 numbers");
    expected.put("if(1, 2)", "if cannot take 2 numbers");
    expected.put("smooth()", "smooth cannot take 0 numbers");
    expected.put("smooth(", "the end is missing");
    expected.put("random(1)", "random cannot take 1 numbers");
    expected.put("wobble(1)", "there is no function wobble");
    expected.put("snowfall * 2", "there is no snowfall");
    expected.put("mp_glint", "there is no mp_glint");
    expected.put("1 2", "\"2\" is out of place");
    expected.put("* 2", "\"*\" is out of place");
    expected.put("1 ? 2 : 3", "\"? 2 : 3\" makes no sense");
    expected.put("cameraPosition", "it is no float");
    expected.put("cameraPosition.w", "there is no cameraPosition.w");
    expected.put("cameraPosition.xy", "there is no cameraPosition.xy");
    expected.put("near.x", "there is no near.x");
    expected.put("gbufferModelView.1", "gbufferModelView.1 needs a column and a row");
    expected.put("1 + RAINY", "there is no RAINY");
    expected.put("ROUND", "ROUND depends on itself");
    expected.put("vec2(1)", "vec2 cannot take 1 numbers");
    expected.put("cameraPosition.x + max(cameraPosition, vec2(1, 2))",
        "it mixes vectors of different sizes");
    expected.put("(".repeat(5000) + "1" + ")".repeat(5000), "it goes too deep");
    expected.put("v0 + 1", "the end is missing");
    var lines = new LinkedHashMap<String, String>();
    for (var expression : expected.keySet())
      lines.put("uniform.float.v" + lines.size(), expression);
    lines.put("uniform.float.around", "back");
    lines.put("variable.float.back", "around");
    lines.put("uniform.float.near", "1");
    lines.put("variable.int.v0", "1");
    lines.put("uniform.float.fine", "2");
    var odd = new ArrayList<String>();
    var values = Values.load(lines, MACROS, odd);
    var wanted = new ArrayList<>(List.of(
        "uniform.float.near (the game sets it already)", "variable.int.v0 (that name is taken)"));
    int i = 0;
    for (var reason : expected.values()) wanted.add("uniform.float.v" + i++ + " (" + reason + ")");
    wanted.add("uniform.float.around (around depends on itself)");
    wanted.add("variable.float.back (around depends on itself)");
    for (var line : wanted) check(odd.contains(line), "expected " + line + " in " + odd);
    check(odd.size() == wanted.size(), "odd " + odd);
    check(values.fields().keySet().equals(Set.of("fine")), "left " + values.fields());
  }

  private static void shadersReadValues() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var reads = "uniform float a;\nuniform vec2 b;\nuniform vec3 c;\nuniform vec4 d;\n"
        + "uniform bool e;\nuniform int f;\nuniform ivec2 eyeBrightness;\n"
        + "uniform bool heavyFog;\nuniform float cloudHeight = 192.0;\n";
    var sum = "a + b.y + c.z + d.w + float(e) + float(f) + float(eyeBrightness.y) + float(heavyFog)"
        + " + (isnan(cloudHeight) ? 0.0 : cloudHeight)";
    var pack = pack(dir, "gbuffers_terrain.vsh", reads + "void main() { gl_Position = ftransform() * (" + sum + "); }",
        "gbuffers_terrain.fsh", reads + "void main() { gl_FragColor = vec4(" + sum + "); }",
        "final.fsh", reads + "uniform float g;\nvoid main() { gl_FragColor = vec4(g + " + sum + "); }",
        "shaders.properties", """
        uniform.float.a=1
        uniform.vec2.b=vec2(1, 2)
        uniform.vec3.c=vec3(1, 2, 3)
        uniform.vec4.d=vec4(1, 2, 3, 4)
        uniform.bool.e=1
        uniform.int.f=1
        uniform.float.g=humidity
        """);
    check(pack.notes().equals(List.of(
        "shaders.properties: cannot be calculated: uniform.float.g (there is no humidity)",
        "Uniforms read as zero: g")), "notes " + pack.notes());
    int size = pack.rules().values().size();
    check(size > Uniforms.SIZE && size % 16 == 0, "size " + size);
    refused(() -> pack(dir, "final.fsh", "uniform int a;\nvoid main() { gl_FragColor = vec4(a); }"),
        "declares int a, but it is a float");
  }

  private static void defaultsAreKept() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var pack = pack(dir, "final.fsh", "uniform float ours = 3.5, none;\n"
        + "void main() { gl_FragColor = vec4(ours + none); }");
    check(pack.notes().equals(List.of("Uniforms read as zero: none",
        "Uniforms that keep the pack's own value: ours=3.5")), "notes " + pack.notes());
    // 3.5 as a float, the way it is written in the compiled shader.
    var code = pack.passes().getFirst().fragment().duplicate().order(ByteOrder.nativeOrder()).asIntBuffer();
    boolean found = false;
    while (code.hasRemaining()) found |= code.get() == Float.floatToIntBits(3.5f);
    check(found, "the default is in the shader");
  }

  /** Water divides by it. */
  private static void atlasHasASize() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var reads = "uniform ivec2 atlasSize;\nvarying float size;\nvoid main() { ";
    var vertex = reads + "gl_Position = ftransform(); size = 1.0 / float(atlasSize.x); }";
    var fragment = reads + "gl_FragColor = vec4(size * float(atlasSize.y)); }";
    var files = new ArrayList<String>();
    for (var name : List.of("water", "block", "entities", "particles", "weather")) {
      files.addAll(List.of("gbuffers_" + name + ".vsh", vertex));
      files.addAll(List.of("gbuffers_" + name + ".fsh", fragment));
    }
    files.addAll(List.of("final.vsh", vertex, "final.fsh", fragment));
    // The other name of the game's texture, in one of two stages.
    files.addAll(List.of("gbuffers_hand.vsh", vertex, "gbuffers_hand.fsh",
        "uniform sampler2D tex;\n" + fragment.replace("vec4(", "texture2D(tex, vec2(0.0)) * (")));
    var pack = pack(dir, files.toArray(String[]::new));
    check(pack.notes().isEmpty(), "notes " + pack.notes());
    pack.world().programs().forEach((use, program) -> {
      var kind = use.geometry().kind();
      var expected = kind == Geometry.Kind.TERRAIN || kind == Geometry.Kind.ENTITY
          || kind.onlySeen() || use.program().equals("gbuffers_weather") ? Set.of() : Set.of("gtexture");
      if (use.program().equals("gbuffers_hand")) expected = Set.of("tex");
      var got = new HashSet<>(program.samplers().keySet());
      got.removeAll(Set.of(Program.OVERLAY, Program.GLINT, Program.DISSOLVE));
      check(got.equals(expected), use.program() + " " + kind + " measures " + got);
    });
    refused(() -> pack(dir, "final.fsh", "uniform vec2 atlasSize;\nvoid main() { gl_FragColor = atlasSize.xyxy; }"),
        "but it is an ivec2");
  }

  private static void dimensionsPickTheirFolder() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var nether = "minecraft:the_nether";
    write(dir, "final.fsh", PASS, "world-1/final.fsh", PASS, "world1/readme.txt", "");
    check(Worlds.folder(dir, "p", Worlds.OVERWORLD).isEmpty(), "Overworld without a folder");
    check(Worlds.folder(dir, "p", nether).equals("world-1"), "Nether");
    check(Worlds.folder(dir, "p", "minecraft:the_end") == null, "empty End");
    write(dir, "world0/final.fsh", PASS);
    check(Worlds.folder(dir, "p", "other:place").equals("world0"), "other dimensions");
    Files.delete(dir.resolve("p/shaders/final.fsh"));
    Files.delete(dir.resolve("p/shaders/world0/final.fsh"));
    Files.delete(dir.resolve("p/shaders/world0"));
    check(Worlds.folder(dir, "p", Worlds.OVERWORLD) == null, "only the Nether has shaders");

    write(dir, "final.fsh", PASS, "hot/final.fsh", PASS, "rest/final.fsh", PASS,
        "dimension.properties", "dimension.hot=the_nether other:sun\ndimension.rest=*\n");
    check(Worlds.folder(dir, "p", nether).equals("hot")
        && Worlds.folder(dir, "p", "other:sun").equals("hot")
        && Worlds.folder(dir, "p", Worlds.OVERWORLD).equals("rest"), "named folders");
    write(dir, "dimension.properties", "dimension.hot=the_nether");
    check(Worlds.folder(dir, "p", "minecraft:the_end").isEmpty(), "unlisted dimension");
    Files.writeString(dir.resolve("p/shaders/hot/final.fsh"),
        "#include \"../lib/a.glsl\"\n#include \"/lib/a.glsl\"\nvoid main() { gl_FragColor = broken; }");
    write(dir, "lib/a.glsl", "");
    refused(() -> Pack.load(dir, "p", nether), "/hot/final.fsh:3");
    write(dir, "dimension.properties", "dimension.gone=the_nether");
    refused(() -> Pack.load(dir, "p", nether), "names gone");
    write(dir, "dimension.properties", "dimension.../../..=the_nether");
    refused(() -> Pack.load(dir, "p", nether), "outside the pack");
    // Zips list their folders with a slash at the end.
    var zip = dir.resolve("z.zip");
    try (var out = new ZipOutputStream(Files.newOutputStream(zip))) {
      for (var name : List.of("shaders/world-1/", "shaders/world-1/final.fsh", "shaders/final.fsh")) {
        out.putNextEntry(new ZipEntry(name));
        if (!name.endsWith("/")) out.write(PASS.getBytes());
      }
    }
    check(Pack.load(dir, "z.zip", nether).setup().equals(List.of("world-1")), "zip folder");
  }

  private static void worldPackLoads() throws Exception {
    var pack = Pack.load(FIXTURES, "world", Worlds.OVERWORLD);
    var world = pack.world();
    check(world.attached().equals(List.of(0, 1, 2, 3, 4)), "attached " + world.attached());
    check(world.names().containsAll(List.of("gbuffers_terrain", "gbuffers_water",
        "gbuffers_entities", "gbuffers_textured_lit")), "names " + world.names());
    int covered = 0;
    for (var pipeline : Geometry.pipelines())
      for (var place : world.places())
        if (world.find(pipeline, place) != null) covered++;
    check(covered > 40, "covered " + covered);
    // The game draws these inside its own shaders, so the pack's have to carry them.
    for (var sampler : List.of("GlintSampler", "DissolveMaskSampler"))
      check(world.programs().values().stream().anyMatch(p -> p.samplers().containsKey(sampler)),
          sampler);
    check(pack.notes().isEmpty(), "notes " + pack.notes());
  }

  private static void deferredPackLoads() throws Exception {
    var pack = Pack.load(FIXTURES, "deferred", Worlds.OVERWORLD);
    check(pack.notes().isEmpty(), "notes " + pack.notes());
    check(pack.passes().stream().map(Program::name).toList().equals(List.of(
        "prepare", "prepare1", "deferred", "deferred1", "composite", "final")), "passes");
    check(pack.world().attached().equals(List.of(0, 1, 2, 6)), "attached " + pack.world().attached());
    // The world reads what earlier passes left in buffers it does not draw to itself.
    var water = pack.world().programs().values().stream()
        .filter(p -> p.name().equals("gbuffers_water")).findFirst().orElseThrow();
    check(water.samplers().keySet().containsAll(Set.of("colortex5", "colortex4", "depthtex1")),
        "water " + water.samplers().keySet());
    check(pack.passes().stream().filter(p -> p.mipmaps().equals(Set.of(0))).map(Program::name)
        .toList().equals(List.of("composite", "final")), "mipmaps");
    check(pack.rules().particles(true).equals("after"), "particles");
  }

  private static void passesRunInOrder() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var pack = pack(dir, "final.fsh", PASS, "composite2.fsh", PASS, "composite.fsh", PASS,
        "deferred10.fsh", PASS, "deferred9.fsh", """
            const bool gaux1MipmapEnabled = true;
            /* const bool colortex2MipmapEnabled = true; */
            const bool colortex3MipmapEnabled = false;
            // const bool colortex5MipmapEnabled = true;
            """ + PASS, "prepare99.fsh", PASS, "final1.fsh", "junk", "shaders.properties", """
            particles.before.deferred = true
            flip.deferred_pre.colortex2 = true
            """);
    check(pack.passes().stream().map(Program::name).toList().equals(List.of("prepare99", "deferred9",
        "deferred10", "composite", "composite2", "final")), "numbers count as numbers");
    check(Pack.group("deferred10").equals("deferred") && Pack.group("final").equals("final"), "groups");
    check(pack.passes().get(1).mipmaps().equals(Set.of(2, 4)), "" + pack.passes().get(1).mipmaps());
    check(pack.passes().get(2).mipmaps().isEmpty(), "each pass asks for itself");
    check(pack.world().programs().isEmpty() && pack.world().attached().equals(List.of(0)),
        "the game draws to the first buffer");
    check(pack.notes().equals(List.of("Not run yet: final1")), "notes " + pack.notes());
    check(pack.rules().flips("deferred_pre", 2, false), "swap before the first pass");
    check(pack.both(2) && !pack.both(0), "a swapped buffer needs two empty copies");
    check(pack.rules().particles(true).equals("before"), "old name");

    var files = new String[] {"shaders.properties", ""};
    check(pack(dir, files).rules().particles(true).equals("after"), "with deferred passes");
    check(pack(dir, files).rules().particles(false).equals("mixed"), "without");
    files[1] = "particles.before.deferred=true\nparticles.ordering=mixed";
    check(pack(dir, files).rules().particles(true).equals("mixed"), "new name wins");
    files[1] = "particles.ordering=sometimes";
    check(pack(dir, files).notes().toString().contains("no sense here: particles.ordering=sometimes"),
        "odd order");
  }

  private static boolean neverHeld(Geometry geometry) {
    var kind = geometry.kind();
    return kind == Geometry.Kind.TERRAIN || kind.onlySeen() || kind.above() || geometry.standing();
  }

  private static void handsPickTheirProgram() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var world = pack(dir, "gbuffers_textured.fsh", PASS, "gbuffers_hand.fsh", PASS,
        "gbuffers_hand_water.fsh", PASS).world();
    for (var pipeline : Geometry.pipelines()) {
      if (neverHeld(Geometry.of(pipeline, Place.WORLD))) continue;
      // What is held decides, not how the game blends it. Skin always blends.
      check(world.find(pipeline, Place.HAND).name().equals("gbuffers_hand"), "solid");
      check(world.find(pipeline, Place.HAND_WATER).name().equals("gbuffers_hand_water"), "glass");
    }
  }

  private static void handComesFirst() {
    // The game's own projection for the hand, with depth 1 at the camera and 0 far away.
    float near = 0.05f;
    float far = 1024;
    var reversed = new Matrix4f().setPerspective(1.2f, 1.6f, far, near, true);
    var pressed = Frame.pressed(reversed);
    for (float distance : new float[] {0.05f, 0.3f, 1, 3}) {
      var at = new Vector4f(0.1f, -0.2f, -distance, 1);
      var usual = reversed.transform(new Vector4f(at));
      var hand = pressed.transform(new Vector4f(at));
      check(hand.x == usual.x && hand.y == usual.y && hand.w == usual.w, "same place on screen");
      // Packs undo it like this.
      float depth = 1 - hand.z / hand.w;
      float undone = (depth * 2 - 1) / Pack.HAND_DEPTH;
      float plain = 1 - usual.z / usual.w;
      check(java.lang.Math.abs(undone - (plain * 2 - 1)) < 1e-4f, "undone at " + distance);
      check(distance > 1 || depth < 0.56f, "known as a hand at " + distance + ": " + depth);
      // The nearest a block can come to the camera is about this.
      check(hand.z / hand.w > near / 0.12f, "in front of blocks at " + distance);
    }
  }

  private static void shadowPackLoads() throws Exception {
    var pack = Pack.load(FIXTURES, "shadow", Worlds.OVERWORLD);
    var casters = pack.shadow().casters();
    check(casters.names().equals(List.of("shadow")), "names " + casters.names());
    check(casters.attached().equals(List.of(0)), "attached " + casters.attached());
    check(pack.light().equals(new Light(2048, 96, NO_LIMIT, 96, 2, -30, Set.of(), Set.of())), "light " + pack.light());
    // One program compares the map, another reads it plainly.
    var lit = pack.world().programs().values().iterator().next().samplers().keySet();
    check(lit.containsAll(Set.of("compared shadowtex0", "compared shadowtex1", "shadowcolor0"))
        && !lit.contains("shadowtex0"), "samplers " + lit);
    check(pack.passes().getFirst().samplers().containsKey("shadowtex0"), "plain map");
    for (var pipeline : Geometry.pipelines()) {
      var kind = Geometry.of(pipeline, Place.WORLD).kind();
      check((casters.find(pipeline, Place.SHADOW) == null)
              == (kind == Geometry.Kind.PARTICLE || kind.onlySeen() || kind.above()),
          "caster " + pipeline.getLocation());
    }
    check(pack.notes().isEmpty(), "notes " + pack.notes());
    check(Pack.load(FIXTURES, "world", Worlds.OVERWORLD).shadow() == null, "no map without a reader");
  }

  private static void shadowsFollowThePack() throws Exception {
    var reader = "uniform sampler2D shadowtex0;\nvoid main() { gl_FragColor = texture2D(shadowtex0, vec2(0.0)); }";
    // A map without a shader of its own still gets drawn.
    var dir = Files.createTempDirectory("packs");
    var plain = pack(dir, "final.fsh", reader);
    check(plain.shadow().casters().names().equals(List.of("shadow")), "default shader");
    check(plain.world().programs().isEmpty() && plain.world().attached().equals(List.of(0)),
        "world left to the game");
    check(plain.light().equals(new Light(1024, 160, NO_LIMIT, 160, 2, 0, Set.of(), Set.of())), "defaults " + plain.light());

    var full = pack(dir, "shadow.fsh",
        "const int shadowMapResolution = 4096;\nconst float shadowDistance = 64.0f;\n"
            + "const float shadowDistanceRenderMul = 1.5;\nconst float voxelDistance = 48.0;\n"
            + "const float sunPathRotation = 45.0 * 3.0;\nconst bool shadowtex0Nearest = true;\n"
            + "const int shadowcolor1Format = RGBA16F;\nconst bool shadowcolor0Clear = false;\n"
            + "void main() { gl_FragData[0] = vec4(1.0); gl_FragData[1] = vec4(1.0);\n"
            + "  gl_FragDepth = gl_FragCoord.z; }",
        "shadow_water.fsh", PASS, "shadow_odd.fsh", PASS);
    var shadow = full.shadow();
    check(Set.copyOf(shadow.casters().names()).equals(Set.of("shadow", "shadow_water")),
        "names " + shadow.casters().names());
    check(shadow.targets().equals(Map.of(0, new Pack.Target(GpuFormat.RGBA8_UNORM, false),
        1, new Pack.Target(GpuFormat.RGBA16_FLOAT, true))), "targets " + shadow.targets());
    check(full.light().equals(new Light(4096, 64, 96, 48, 2, 0, Set.of("shadowtex0"), Set.of())),
        "light " + full.light());
    check(full.notes().equals(List.of("sunPathRotation cannot be 45.0 * 3.0, so it stays at 0.0",
        "Not run yet: shadow_odd")), "notes " + full.notes());

    var third = pack(dir, "shadow_water.fsh", "/* RENDERTARGETS: 2 */\n" + PASS);
    check(third.shadow().targets().keySet().equals(Set.of(0, 1, 2)), "" + third.shadow().targets());
    var unread = pack(Files.createTempDirectory("packs"), "final.fsh", PASS, "shadow.fsh", "?");
    check(unread.shadow() == null && unread.notes().equals(
        List.of("No program reads the shadow map, so it is not drawn")), "" + unread.notes());
  }

  private static void sectionsAreCutIntoRepeats() {
    int[] head = {-16, 64, 32, 0, 100, 9000, 0, 0};
    var part = ShadowTerrain.split(null, head, 600, 2);
    check(Arrays.equals(part.whole(), new int[] {
        -16, 64, 32, 256, 100, 9000, 0, 0,
        -16, 64, 32, 256, 100 + 512, 9000, 1024, 0}), "whole " + Arrays.toString(part.whole()));
    check(Arrays.equals(part.rest(), new int[] {-16, 64, 32, 88, 100 + 1024, 9000, 2048, 0}),
        "rest " + Arrays.toString(part.rest()));
    check(ShadowTerrain.SIZES[part.size()] == 128, "88 faces fit in 128");
    check(head[3] == 0 && head[4] == 100, "the first line stays as it is");
    for (int count = 0; count <= 1100; count++) {
      part = ShadowTerrain.split(null, head, count, 2);
      int drawn = part.whole().length / ShadowTerrain.LINE * ShadowTerrain.SIZES[0];
      int left = part.rest().length == 0 ? 0 : part.rest()[3];
      check(drawn + left == count, "all of " + count);
      check(left <= ShadowTerrain.SIZES[part.size()], "room for " + left);
      check(left == 0 || part.size() == ShadowTerrain.SIZES.length - 1
          || left > ShadowTerrain.SIZES[part.size() + 1], "no size too large for " + left);
    }
  }

  private static void shadowTerrainReadsTheTable() throws Exception {
    for (var pipeline : Geometry.pipelines()) {
      var geometry = Geometry.of(pipeline, Place.SHADOW);
      if (geometry == null) continue;
      boolean terrain = geometry.kind() == Geometry.Kind.TERRAIN;
      check(geometry.listed() == terrain, "table " + pipeline.getLocation());
      check(!Geometry.of(pipeline, Place.WORLD).listed(), "the game draws " + pipeline.getLocation());
      if (!terrain) continue;
      var names = geometry.buffers().stream().map(b -> b.name()).toList();
      check(names.contains(Geometry.SECTIONS) && !names.contains("ChunkSection"), "" + names);
    }
    // A pack may ask for the numbers the table is found with.
    var dir = Files.createTempDirectory("packs");
    var numbers = "#version 120\n#extension GL_EXT_gpu_shader4 : enable\nvoid main() { gl_Position = ftransform() * float(gl_VertexID % 4 + gl_InstanceID); }";
    var pack = pack(dir, "final.fsh",
        "uniform sampler2D shadowtex0;\nvoid main() { gl_FragColor = texture2D(shadowtex0, vec2(0.0)); }",
        "shadow.vsh", numbers, "shadow.fsh", PASS,
        "gbuffers_basic.vsh", numbers, "gbuffers_basic.fsh", PASS, "final.vsh", numbers);
    check(pack.shadow().casters().names().equals(List.of("shadow")), "vertex numbers");
  }

  private static void sunCastsShadows() {
    for (float lean : new float[] {0, -40, 25})
      for (int hour = 0; hour < 24; hour++) {
        float angle = hour * (float) java.lang.Math.PI / 12 + 0.01f;
        var light = new Light(1024, 100, NO_LIMIT, 100, 2, lean, Set.of(), Set.of());
        var view = new Matrix4f();
        Frame.shadowView(view, angle, light, 1001.3, 64.2, -77.7);
        // The direction packs get for the sun must be the one its shadows fall along.
        var sun = Frame.sun(angle, light).normalize();
        // At night the moon does it from the other side.
        if (sun.y < 0) sun.negate();
        var seen = view.transformDirection(new Vector3f(sun));
        check(seen.distance(0, 0, 1) < 1e-4f, "light at hour " + hour + " leaning " + lean + " " + seen);
      }
    // Walking less than a step moves the world and not the map.
    var light = new Light(1024, 100, NO_LIMIT, 100, 2, -30, Set.of(), Set.of());
    var here = new Matrix4f();
    var there = new Matrix4f();
    Frame.shadowView(here, 0.4f, light, 10.1, 64.1, 20.1);
    Frame.shadowView(there, 0.4f, light, 11.6, 65.3, 21.9);
    var before = here.transformPosition(new Vector3f(5 - 10.1f, 70 - 64.1f, 25 - 20.1f));
    var after = there.transformPosition(new Vector3f(5 - 11.6f, 70 - 65.3f, 25 - 21.9f));
    check(before.distance(after) < 1e-4f, "steps " + before + " " + after);
  }

  private static void farTerrainCastsShadows() {
    var away = new double[] {9, 0, 4.5, 9, 1e9, 0.25};
    check(Arrays.equals(Shadows.nearest(6, i -> away[i]), new int[] {1, 5, 2, 0, 3, 4}),
        "nearest first, equals in their order");
    check(Shadows.nearest(0, i -> 0).length == 0, "nothing near");
    for (float lean : new float[] {0, -40, 25})
      for (int hour = 0; hour < 24; hour++) {
        float angle = hour * (float) java.lang.Math.PI / 12 + 0.01f;
        var light = new Light(1024, 100, NO_LIMIT, 100, 2, lean, Set.of(), Set.of());
        var view = new Matrix4f();
        Frame.shadowView(view, angle, light, 1001.3, 64.2, -77.7);
        var projection = new Matrix4f().setOrtho(-100, 100, -100, 100, Light.NEAR, Light.FAR);
        var reach = new FrustumIntersection();
        Shadows.reach(reach, projection, view);
        // Straight towards the light, straight away from it, and to the side.
        var sun = view.invert(new Matrix4f()).transformDirection(new Vector3f(0, 0, 1));
        var side = view.invert(new Matrix4f()).transformDirection(new Vector3f(1, 0, 0));
        for (float far : new float[] {-600, -200, 0, 140, 600}) {
          var at = sun.mul(far, new Vector3f());
          check(Shadows.casts(reach, NO_LIMIT, at), "hour " + hour + " drops " + far);
          check(!Shadows.casts(reach, NO_LIMIT, side.mul(140, new Vector3f()).add(at)),
              "hour " + hour + " keeps the side");
          float most = java.lang.Math.abs(at.get(at.maxComponent()));
          check(Shadows.casts(reach, most - 31, at) && !Shadows.casts(reach, most - 33, at),
              "hour " + hour + " limit at " + far);
        }
      }
  }

  private static Matrix4f picture(float yaw, float pitch) {
    return new Matrix4f().setPerspective(1.2f, 1.8f, 0.05f, 1000).rotateX(pitch).rotateY(yaw);
  }

  private static void onlySeenShadowsAreDrawn() {
    var random = new java.util.Random(3);
    var seen = new Seen();
    int left = 0;
    for (int i = 0; i < 20000; i++) {
      var picture = picture(random.nextFloat() * 7, random.nextFloat() * 3 - 1.5f);
      var sun = new Vector3f(random.nextFloat() - 0.5f, random.nextFloat(), random.nextFloat() - 0.5f).normalize();
      seen.set(picture, sun);
      // Whatever stands between the sun and a spot in the picture has to stay.
      var spot = picture.invert(new Matrix4f()).transformProject(new Vector3f(
          random.nextFloat() * 2 - 1, random.nextFloat() * 2 - 1, 0)).normalize(random.nextFloat() * 300);
      var caster = sun.mul(random.nextFloat() * 400, new Vector3f()).add(spot);
      check(seen.shades(caster.x, caster.y, caster.z, 0), "drops " + caster + " before " + spot);
      // What goes must not have such a spot anywhere on its way.
      var other = new Vector3f(random.nextFloat(), random.nextFloat(), random.nextFloat()).sub(0.5f, 0.5f, 0.5f).mul(500);
      if (seen.shades(other.x, other.y, other.z, 0)) continue;
      left++;
      for (int far = 0; far < 1000; far += 5) {
        var at = picture.transform(new Vector4f(sun.mul(-far, new Vector3f()).add(other), 1));
        check(java.lang.Math.abs(at.x) > at.w || java.lang.Math.abs(at.y) > at.w, "misses " + other);
      }
    }
    check(left > 6000, "leaves out only " + left);

    // Looking north and a little down.
    var noon = new Vector3f(0, 1, 0);
    seen.set(picture(0, 0.2f), noon);
    check(seen.shades(0, 200, -100, 8), "high above the picture");
    check(!seen.shades(0, 0, 60, 8), "behind the camera at noon");
    check(seen.shades(0, 0, 60, 60), "a big one that reaches the picture");
    seen.set(picture(0, 0.2f), new Vector3f(0, 0.3f, 1).normalize());
    check(seen.shades(0, 20, 60, 8), "behind the camera with the sun there too");
    seen.set(picture(0, 0.2f), new Vector3f(0, 0.3f, -1).normalize());
    check(!seen.shades(0, 0, 60, 8), "behind the camera with the sun ahead");
  }

  private static void packsChooseWhatIsDrawn() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var reader = "uniform sampler2D shadowtex0;\nvoid main() { gl_FragColor = texture2D(shadowtex0, vec2(0.0)); }";
    var lines = new LinkedHashMap<String, Float>();
    lines.put("", 0f);
    lines.put("shadow.culling=true", 0f);
    lines.put("shadow.culling=false", Float.POSITIVE_INFINITY);
    lines.put("shadow.culling=reversed", 160f);
    lines.put("iris.features.required=REVERSED_CULLING", 0f);
    for (var line : lines.entrySet()) {
      var pack = pack(dir, "final.fsh", reader, "shaders.properties", line.getKey());
      check(pack.rules().wholeShadows(pack.light()) == line.getValue(), "after " + line.getKey());
      check(pack.notes().isEmpty(), "notes " + pack.notes());
    }
    var near = pack(dir, "final.fsh", "const float voxelDistance = 48.0;\n" + reader,
        "shaders.properties", "shadow.culling=reversed");
    check(near.rules().wholeShadows(near.light()) == 48, "distance " + near.light());
    var odd = pack(dir, "final.fsh", reader, "shaders.properties", "shadow.culling=maybe");
    check(odd.notes().equals(List.of("shaders.properties: makes no sense here: shadow.culling=maybe"))
        && odd.rules().wholeShadows(odd.light()) == 0, "notes " + odd.notes());
  }

  private static void worldProgramsFallBack() throws Exception {
    var dir = Files.createTempDirectory("packs");
    // No full-screen pass is needed when the world is covered.
    var pack = pack(dir, "gbuffers_basic.fsh", PASS, "gbuffers_water.fsh", PASS);
    check(pack.passes().isEmpty(), "no passes");
    check(pack.world().names().equals(List.of("gbuffers_basic", "gbuffers_water"))
        || pack.world().names().equals(List.of("gbuffers_water", "gbuffers_basic")), "fallbacks");
    for (var pipeline : Geometry.pipelines()) {
      var geometry = Geometry.of(pipeline, Place.WORLD);
      boolean blended = pipeline.getColorTargetStates().getFirst().blendFunction().isPresent();
      var expected = geometry.kind() == Geometry.Kind.TERRAIN && blended ? "gbuffers_water" : "gbuffers_basic";
      check(pack.world().find(pipeline, Place.WORLD).name().equals(expected), pipeline.getLocation() + "");
      var held = pack.world().find(pipeline, Place.HAND_WATER);
      if (neverHeld(geometry))
        check(held == null, "nobody holds terrain, beams, cracks, text or the sky");
      else check(held.name().equals("gbuffers_basic"), "hand");
    }
    var other = Files.createTempDirectory("packs");
    pack = pack(other, "gbuffers_water.fsh", PASS, "gbuffers_armor_glint.fsh", "junk");
    check(pack.world().programs().keySet().stream()
        .allMatch(u -> u.geometry().kind() == Geometry.Kind.TERRAIN), "only water");
    check(pack.notes().toString().contains("gbuffers_armor_glint"), "the shimmer is reported");
  }

  private static void oldWorldGlslTranslates() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var pack = pack(dir, "gbuffers_textured.vsh", """
        #version 120
        attribute vec4 mc_Entity, at_tangent;
        attribute vec2 mc_midTexCoord;
        attribute vec3 at_midBlock;
        varying vec4 position;
        varying float fog;
        void main() {
          position = gl_ModelViewProjectionMatrix * gl_Vertex + gl_ModelViewMatrixInverse[0];
          position += vec4(at_tangent.xyz, mc_midTexCoord.x) + vec4(at_midBlock, mc_Entity.x);
          position += gl_TextureMatrix[2] * gl_MultiTexCoord2 + gl_ProjectionMatrixInverse[1];
          fog = (length(position) - gl_Fog.start) / (gl_Fog.end - gl_Fog.start) * gl_Fog.density;
          gl_Position = ftransform();
          gl_FrontColor = gl_Color;
        }
        """, "gbuffers_textured.fsh", """
        #version 120
        uniform sampler2D texture, normals, specular, shadowtex0;
        uniform int fogMode; uniform float fogStart, fogEnd;
        uniform vec4 entityColor;
        varying vec4 position;
        varying float fog;
        void main() {
          vec4 color = texture2D(texture, position.xy) * gl_Color + entityColor;
          if (fogMode == 9729) color.rgb = mix(color.rgb, gl_Fog.color.rgb, fog + fogStart / fogEnd);
          gl_FragDepth = gl_FragCoord.z;
          gl_FragColor = color + texture2D(normals, position.xy) * texture2D(shadowtex0, position.zw);
        }
        """);
    var notes = pack.notes().toString();
    check(notes.contains("There is no block.properties") && !notes.contains("at_midBlock"),
        "block data " + notes);
    check(pack.shadow() != null, "shadows");
    refused(() -> pack(dir, "gbuffers_textured.fsh",
        "#version 120\nvoid main() {\n  gl_FragColor = 3;\n}\n"), "/gbuffers_textured.fsh:3");
    var many = Files.createTempDirectory("packs");
    // With the first buffer these are nine, which takes two passes.
    var world = pack(many,
        "gbuffers_basic.fsh", "/* RENDERTARGETS: 1,2,3,4,5,6,7,8 */\nvoid main() {\n"
            + "gl_FragData[0] = gl_FragData[1] = gl_FragData[2] = gl_FragData[3] = vec4(1.0);\n"
            + "gl_FragData[4] = gl_FragData[5] = gl_FragData[6] = gl_FragData[7] = vec4(1.0);\n}").world();
    check(world.groups().equals(List.of(List.of(0), List.of(1, 2, 3, 4, 5, 6, 7, 8)))
        && world.attached().size() == 9
        && world.programs().values().stream().allMatch(p -> world.group(p) == 1), "" + world.groups());
  }

  private static void zipMatchesFolder() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var root = FIXTURES.resolve("tiny");
    try (var zip = new ZipOutputStream(Files.newOutputStream(dir.resolve("tiny.zip")));
        var files = Files.walk(root)) {
      for (var file : files.filter(Files::isRegularFile).toList()) {
        zip.putNextEntry(new ZipEntry("Tiny v1/" + root.relativize(file)));
        zip.write(Files.readAllBytes(file));
      }
    }
    var pack = Pack.load(dir, "tiny.zip", Worlds.OVERWORLD);
    check(pack.targets().equals(Pack.load(FIXTURES, "tiny", Worlds.OVERWORLD).targets()), "zip targets");
    Files.write(dir.resolve("broken.zip"), new byte[] {1, 2, 3});
    refused(() -> Pack.load(dir, "broken.zip", Worlds.OVERWORLD), "cannot be opened");
  }

  private static void includesStayInside() throws Exception {
    var dir = Files.createTempDirectory("packs");
    Files.writeString(dir.resolve("secret.glsl"), "secret");
    for (var path : List.of("../../secret.glsl", "/../../secret.glsl", "lib/../../../secret.glsl"))
      refused(() -> pack(dir, "final.fsh", "#include \"" + path + "\"\n" + PASS), "secret.glsl");
    pack(dir, "final.fsh", PASS);
    Files.createSymbolicLink(dir.resolve("p/shaders/link.glsl"), dir.resolve("secret.glsl"));
    refused(() -> pack(dir, "final.fsh", "#include \"link.glsl\"\n" + PASS), "outside the pack");
    for (var name : List.of("..", ".", "", "../p", "p/shaders", "missing"))
      refused(() -> Pack.load(dir, name, Worlds.OVERWORLD), "shaderpacks");
    refused(() -> pack(dir, "final.fsh", "#include \"/final.fsh\"\n" + PASS), "Include loop");
    refused(() -> pack(dir, "final.fsh", "\n#include \"/no.glsl\"\n" + PASS), "/final.fsh:2");
  }

  private static void errorsNameFileAndLine() throws Exception {
    check(Shaders.brief("a\nb").equals("a\nb"), "short messages stay");
    check(Shaders.brief("a\n".repeat(9)).equals("a\n".repeat(6) + "The log has more."), "long ones");
    var dir = Files.createTempDirectory("packs");
    var lib = dir.resolve("p/shaders/lib.glsl");
    pack(dir, "final.fsh", PASS);
    Files.writeString(lib, "/* one\ntwo */\nfloat f() {\n  return missing;\n}\n");
    refused(() -> pack(dir, "final.fsh", "#version 120\n#include \"lib.glsl\"\n"
        + "void main() { gl_FragColor = vec4(f()); }\n"), "/lib.glsl:4");
    refused(() -> pack(dir, "final.fsh", "#version 120\nuniform float near;\n\nvoid main() {\n"
        + "  gl_FragColor = vec4(near);\n  gl_FragColor = 3;\n}\n"), "/final.fsh:6");
    // Only a fault in another file says which program it belongs to.
    for (var body : List.of("#include \"lib.glsl\"\nvoid main() { gl_FragColor = vec4(f()); }", "void main() { gl_FragColor = vec4(gone); }"))
      try {
        pack(dir, "final.fsh", "#version 120\n" + body + "\n");
        throw new AssertionError("Accepted " + body);
      } catch (PackException e) {
        check(e.getMessage().contains("included by final.fsh") == body.startsWith("#include"), e.getMessage());
      }
    check(pack(dir, "final.fsh", "#version 120\n#if 1\n" + PASS).notes().equals(
        List.of("Followed only as far as it makes sense: /final.fsh:3 ends inside an #if")), "open #if");
    refused(() -> pack(dir, "final.fsh", "\n\nvoid main() { gl_FragColor = gl_LightSource[0].position; }"),
        "/final.fsh:3 gl_LightSource");
  }

  private static void oldGlslTranslates() throws Exception {
    var dir = Files.createTempDirectory("packs");
    pack(dir, "final.vsh", """
        #version 120
        varying vec4 a, b[2];
        varying mat3 basis;
        flat varying int count;
        varying float unread;
        void main() {
          gl_Position = gl_ModelViewProjectionMatrix * gl_Vertex;
          a = gl_Color; b[0] = b[1] = gl_MultiTexCoord1;
          basis = gl_NormalMatrix; count = 3; unread = 1.0;
          gl_TexCoord[0] = gl_TextureMatrix[0] * gl_MultiTexCoord0;
          gl_FrontColor = gl_Color;
        }
        """, "final.fsh", """
        #version 120
        #extension GL_ARB_shader_texture_lod : enable
        uniform sampler2D gcolor; uniform sampler2D noisetex;
        uniform sampler2D gdepthtex;
        uniform float near, far; uniform vec3 sunPosition;
        uniform bool madeUp;
        varying vec4 a, b[2];
        varying mat3 basis;
        flat varying int count;
        varying vec2 neverWritten;
        const vec2 kernel[2] = vec2[2](vec2(0.0), vec2(1.0));
        struct Light { vec3 color; float power; };
        float sample(vec2 at) { return texture2D(gdepthtex, at).r; }
        void main() {
          Light light = Light(sunPosition, near / far);
          vec3 color = texture2DLod(gcolor, gl_TexCoord[0].st, 0.0).rgb * light.power;
          for (int i = 0; i < 2; i++) color += texture2D(noisetex, neverWritten + kernel[i]).rgb;
          #if __VERSION__ == 120 && defined MC_VERSION
          color *= sample(gl_TexCoord[0].xy) + float(count) + a.x + b[1].y + basis[2].z;
          #else
          error;
          #endif
          if (madeUp) color = vec3(0.0);
          gl_FragColor.rgb = color;
          gl_FragColor *= gl_Color;
        }
        """);
    var pack = Pack.load(dir, "p", Worlds.OVERWORLD);
    check(pack.passes().getFirst().ignoredUniforms().equals(Set.of("madeUp")), "ignored uniform");
    pack(dir, "composite.fsh", """
        #version 330 compatibility
        in vec2 texcoord;
        layout(location = 1) out vec4 second;
        layout(location = 0) out vec3 first;
        layout(location = 5) out vec4 spare;
        /* RENDERTARGETS: 3,10 */
        void main() { first = vec3(texcoord, 0.0); second = vec4(1.0); spare = second; }
        """);
    check(Pack.load(dir, "p", Worlds.OVERWORLD).passes().getFirst().targets().equals(List.of(3, 10)), "locations");
  }

  private static void settingsFollowConditions() throws Exception {
    var dir = Files.createTempDirectory("packs");
    pack(dir, "composite.fsh", """
        #define FANCY
        #ifdef FANCY
        /* DRAWBUFFERS:4 */
        /* const int gaux1Format = RGB16F; */
        #else
        /* DRAWBUFFERS:7 */
        #endif
        // const bool gaux1Clear = false;
        void main() { gl_FragData[0] = vec4(1.0); }
        """);
    var pack = Pack.load(dir, "p", Worlds.OVERWORLD);
    check(pack.passes().getFirst().targets().equals(List.of(4)), "conditional target");
    check(pack.targets().get(4).equals(new Pack.Target(GpuFormat.RGBA16_FLOAT, true)),
        "commented setting");
    check(pack(dir, "composite.fsh",
        "/* DRAWBUFFERS:1 */ const int colortex1Format = RGBA8I;\n" + PASS).targets().get(1).format()
        == GpuFormat.RGBA8_SINT, "whole numbers");
    // A pack can say what an empty buffer holds.
    var colors = pack(Files.createTempDirectory("packs"), "composite.fsh", """
        const vec4 colortex0ClearColor = vec4(0.0, 0.25, 0.5, 1.0);
        const vec4 colortex4ClearColor = vec4(0.5);
        const vec4 colortex5ClearColor = vec4(1.0, 2.0, 3.0, 0.5 * 2.0);
        const bool colortex4Clear = false;
        /* DRAWBUFFERS:045 */
        void main() { gl_FragData[0] = gl_FragData[1] = gl_FragData[2] = vec4(1.0); }
        """);
    check(new Vector4f(0, 0.25f, 0.5f, 1).equals(colors.targets().get(0).color())
        && colors.targets().get(4).equals(new Pack.Target(GpuFormat.RGBA8_UNORM, false, new Vector4f(0.5f)))
        && colors.targets().get(5).color() == null, "" + colors.targets());
    check(colors.notes().equals(List.of(
        "colortex5ClearColor is left out, because it is no vec4: vec4(1.0, 2.0, 3.0, 0.5 * 2.0)")), "" + colors.notes());
  }

  private static void unsupportedPartsAreReported() throws Exception {
    var dir = Files.createTempDirectory("packs");
    pack(dir, "final.fsh", PASS, "shadowcomp.fsh", "junk", "shaders.properties", "");
    check(Pack.load(dir, "p", Worlds.OVERWORLD).notes().equals(
        List.of("Not run yet: shadowcomp")), "notes");
    refused(() -> pack(dir, "final.fsh", "uniform sampler2D shadowtex0;\n"
        + "void main() { gl_FragColor = texture2D(shadowtex0, vec2(0.0)); }"), "/shadowcomp.fsh:1");
    Files.delete(dir.resolve("p/shaders/shadowcomp.fsh"));
    // Drivers hand out something empty for a texture of another kind.
    for (var type : List.of("sampler2DShadow colortex0", "isampler2D shadowtex0")) {
      var name = type.substring(type.indexOf(' ') + 1);
      var odd = pack(dir, "final.fsh", "uniform " + type + ";\nvoid main() { gl_FragColor = vec4(texture("
          + name + (type.startsWith("i") ? ", vec2(0.0))); }" : ", vec3(0.0))); }"));
      check(odd.passes().getLast().samplers().keySet().equals(Set.of("missing " + type))
          && odd.notes().contains(
              "Textures that do not exist there, so they are blank: " + name + " in final"), "" + odd.notes());
    }
    var empty = Files.createTempDirectory("packs");
    refused(() -> pack(empty, "shadow.fsh", PASS), "no gbuffers, composite or final");
  }

  /** Well-known packs declare everything in one file that every shader includes. */
  private static void declaringIsNotReading() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var all = new StringBuilder("uniform sampler2D normals, unheardOf;\nuniform isampler3D odd;\n"
        + "uniform float madeUp, many[4], entityId;\n");
    for (int i = 0; i < 16; i++) all.append("uniform sampler2D colortex" + i + ";\n");
    var pack = pack(dir, "all.glsl", all.toString(),
        "final.vsh", "#include \"/all.glsl\"\nattribute vec4 nowhere;\n"
            + "void main() { gl_Position = ftransform(); }",
        "final.fsh", "#include \"/all.glsl\"\nuniform sampler2D depthtex0;\n// normals\n"
            + "void main() { gl_FragColor = texture2D(colortex3, vec2(0.0)); }");
    check(pack.passes().getFirst().samplers().keySet().equals(Set.of("colortex3")),
        "samplers " + pack.passes().getFirst().samplers());
    check(pack.targets().keySet().equals(Set.of(0, 3)), "buffers " + pack.targets().keySet());
    check(pack.notes().isEmpty(), "notes " + pack.notes());
    var reads = new StringBuilder("#include \"/all.glsl\"\nuniform sampler2D depthtex0;\n"
        + "void main() { gl_FragColor = texture2D(depthtex0, vec2(0.0))");
    for (int i = 0; i < 16; i++) reads.append(" + texture2D(colortex" + i + ", vec2(0.0))");
    check(pack(dir, "final.fsh", reads + "; }").passes().getFirst().images().size() == 2, "17 fit");
    // Pictures all look different, so they need samplers of their own.
    var pictures = new StringBuilder();
    var uses = new StringBuilder("void main() { gl_FragColor = vec4(0.0)");
    for (int i = 0; i < 17; i++) {
      pictures.append("customTexture.mine" + i
          + " = dot.dat TEXTURE_2D RGBA8 1 1 RGBA UNSIGNED_BYTE\n");
      uses.insert(0, "uniform sampler2D mine" + i + ";\n");
      uses.append(" + texture2D(mine" + i + ", vec2(0.0))");
    }
    refused(() -> pack(Files.createTempDirectory("packs"), "dot.dat", "abcd", "shaders.properties",
        pictures.toString(), "final.fsh", uses + "; }"), "more than 16 textures");
  }

  private static void longShadersCompile() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var text = new StringBuilder("float f(float x) {\n");
    // Four times what LWJGL's stack holds, with a letter that takes two bytes.
    for (int i = 0; text.length() < 1 << 18; i++) text.append("x = x * 0.5 + " + i + ".0;\n");
    var body = text + "return x;\n}\nvoid main() { gl_FragColor = vec4(f(1.0)); }\n";
    check(pack(dir, "final.fsh", "// \u00e9\n" + body).passes().size() == 1, "long shader");
    long line = body.lines().count() + 1;
    refused(() -> pack(dir, "final.fsh", body + "broken;\n"), "/final.fsh:" + line);
  }

  private static void signedBuffersLoad() throws Exception {
    var dir = Files.createTempDirectory("packs");
    var formats = List.of("R8_SNORM", "RG8_SNORM", "RGB8_SNORM", "RGBA8_SNORM", "R16_SNORM",
        "RG16_SNORM", "RGB16_SNORM", "RGBA16_SNORM");
    var text = new StringBuilder("/* DRAWBUFFERS:01234567 */\n/*\n");
    var main = new StringBuilder("void main() {\n");
    for (int i = 0; i < 8; i++) {
      text.append("const int colortex" + i + "Format = " + formats.get(i) + ";\n");
      main.append("gl_FragData[" + i + "] = vec4(-1.0);\n");
    }
    var pack = pack(dir, "composite.fsh", text + "*/\n" + main + "}\n");
    var stored = pack.targets().values().stream().map(Pack.Target::format).toList();
    check(stored.equals(List.of(GpuFormat.R8_SNORM, GpuFormat.RG8_SNORM, GpuFormat.RGBA8_SNORM,
        GpuFormat.RGBA8_SNORM, GpuFormat.R16_SNORM, GpuFormat.RG16_SNORM, GpuFormat.RGBA16_SNORM,
        GpuFormat.RGBA16_SNORM)), "formats " + stored);
  }

  /** Nesting this deep overflows Java's stack, which is an Error and no Exception. */
  private static void loaderOutlivesErrors() throws Exception {
    var game = Files.createTempDirectory("game");
    var packs = Files.createDirectories(game.resolve("shaderpacks"));
    var settings = Files.createDirectories(game.resolve("config")).resolve("pearl.properties");
    write(packs, "final.fsh", PASS, "dimension.properties",
        "#if " + "(".repeat(1 << 18) + "1" + ")".repeat(1 << 18) + "\n#endif\n");
    Files.writeString(settings, "shaderPack=p\n");
    var loader = new PackLoader(game);
    var result = next(loader);
    check(result.pack() == null && result.error().contains("StackOverflowError"), "" + result);
    check(next(loader) == null, "reported once");
    Files.delete(packs.resolve("p/shaders/dimension.properties"));
    check(next(loader).pack() != null, "the loader still works");
  }

  private static void loaderFollowsChanges() throws Exception {
    var game = Files.createTempDirectory("game");
    var packs = Files.createDirectories(game.resolve("shaderpacks"));
    var settings = Files.createDirectories(game.resolve("config")).resolve("pearl.properties");
    var loader = new PackLoader(game);
    check(next(loader) == null, "nothing chosen, nothing loaded");

    pack(packs, "final.fsh", PASS);
    Files.writeString(settings, "shaderPack=p\n");
    loader.poll();
    check(loader.take() == null, "a change waits until it settles");
    check(next(loader).pack() != null, "chosen pack");
    check(loader.loading() == null, "nothing is on its way any more");
    check(next(loader) == null, "unchanged pack loads once");

    Files.writeString(packs.resolve("p/shaders/final.fsh"), "void main() { gl_FragColor = broken; }");
    var error = next(loader).error();
    check(error.contains("/final.fsh:1"), "broken edit: " + error);
    check(next(loader) == null, "broken pack is reported once");
    Files.writeString(packs.resolve("p/shaders/final.fsh"), PASS);
    check(next(loader).pack() != null, "repaired pack");

    Files.writeString(settings, "shaderPack=../config\n");
    check(next(loader).error().contains("shaderpacks"), "name outside shaderpacks");
    Files.writeString(settings, "shaderPack=\n");
    var off = next(loader);
    check(off.pack() == null && off.error() == null, "switched off");
  }

  private static void loaderFollowsThePlayer() throws Exception {
    var game = Files.createTempDirectory("game");
    var packs = Files.createDirectories(game.resolve("shaderpacks"));
    Files.writeString(Files.createDirectories(game.resolve("config"))
        .resolve("pearl.properties"), "shaderPack=p\n");
    write(packs, "final.fsh", "#define A 1 // [1 2]\n" + PASS, "world-1/final.fsh", PASS,
        "world1/none", "");
    var loader = new PackLoader(game);
    var home = next(loader);
    check(home.pack().setup().isEmpty(), "home");
    Files.writeString(packs.resolve("p.txt"), "A=2");
    check(next(loader).pack().setup().equals(List.of("A=2")), "new choice");

    loader.enter("minecraft:the_nether");
    loader.poll();
    var nether = loader.take();
    check(nether.pack().setup().contains("world-1"), "a portal does not wait for files to settle");
    loader.enter("minecraft:the_end");
    loader.poll();
    var end = loader.take();
    check(end.pack() == null && end.error() == null && end.name().equals("p"), "no shaders here");
    loader.enter("minecraft:the_nether");
    loader.poll();
    check(loader.take().pack() == nether.pack(), "loaded once");
    loader.enter("minecraft:overworld");
    loader.poll();
    check(loader.take().pack().setup().equals(List.of("A=2")), "home again");
    loader.enter("other:place");
    loader.poll();
    check(loader.take() == null, "same shaders, nothing to do");
  }

  private static void loaderCompilesAhead() throws Exception {
    var game = Files.createTempDirectory("game");
    var packs = Files.createDirectories(game.resolve("shaderpacks"));
    Files.writeString(Files.createDirectories(game.resolve("config"))
        .resolve("pearl.properties"), "shaderPack=p\n");
    write(packs, "final.fsh", PASS, "world-1/final.fsh", PASS, "world1/none", "");
    var seen = new ArrayList<String>();
    var loaders = new ArrayList<PackLoader>();
    var goes = new ArrayDeque<String>();
    var loader =
        new PackLoader(
            game,
            (pack, hurry, wanted, percent) -> {
              seen.add((hurry ? "now " : "later ") + pack.setup());
              percent.accept(50);
              check(loaders.getFirst().percent() == (hurry ? 50 : 0), "percent");
              if (!goes.isEmpty()) loaders.getFirst().enter(goes.poll());
              return wanted.getAsBoolean() ? Rehearsal.Made.NOTHING : null;
            });
    loaders.add(loader);
    // The player leaves while the pack is still being compiled.
    goes.add("minecraft:the_nether");
    check(next(loader) == null, "stopped");
    loader.poll();
    check(loader.take().pack().setup().contains("world-1"), "where the player is now");
    loader.idle();
    check(seen.equals(List.of("now []", "now [world-1]")), "not before the pack is on " + seen);
    loader.enter(Worlds.OVERWORLD);
    loader.poll();
    check(loader.take().pack().setup().isEmpty(), "back");
    seen.clear();
    loader.on();
    loader.idle();
    // Both were loaded before, and the End has no shaders.
    check(seen.isEmpty(), "nothing left " + seen);

    loader =
        new PackLoader(
            game,
            (pack, hurry, wanted, percent) -> {
              seen.add(pack.setup() + " " + hurry);
              return Rehearsal.Made.NOTHING;
            });
    next(loader);
    loader.on();
    loader.idle();
    loader.idle();
    check(seen.equals(List.of("[] true", "[world-1] false")), "the Nether once " + seen);
  }

  private static PackLoader.Result next(PackLoader loader) {
    loader.poll();
    loader.poll();
    return loader.take();
  }

  private static void depthMatchesOpenGl() {
    float near = 0.05f;
    float far = 512;
    var reversed = new Matrix4f().setPerspective(1.2f, 1.5f, far, near, true);
    var expected = new Matrix4f().setPerspective(1.2f, 1.5f, near, far, false);
    var actual = Frame.openGl(reversed);
    check(actual.equals(expected, 1e-4f), "projection\n" + actual + "\n" + expected);
    for (float z : new float[] {-0.05f, -1, -20, -512}) {
      var minecraft = reversed.transformProject(new Vector3f(1, 2, z));
      var pack = expected.transformProject(new Vector3f(1, 2, z));
      check(java.lang.Math.abs(1 - minecraft.z - (pack.z * 0.5f + 0.5f)) < 1e-5f, "depth at " + z);
    }
  }

  /** Writes files into pack "p" and loads it. */
  private static Pack pack(Path dir, String... files) throws IOException, PackException {
    write(dir, files);
    return Pack.load(dir, "p", Worlds.OVERWORLD);
  }

  private static void write(Path dir, String... files) throws IOException {
    var shaders = Files.createDirectories(dir.resolve("p/shaders"));
    for (int i = 0; i < files.length; i += 2) {
      Files.createDirectories(shaders.resolve(files[i]).getParent());
      Files.writeString(shaders.resolve(files[i]), files[i + 1]);
    }
  }

  private interface Load {
    Object run() throws Exception;
  }

  private static void refused(Load load, String expected) throws Exception {
    try {
      load.run();
    } catch (PackException e) {
      check(e.getMessage().contains(expected), "expected \"" + expected + "\" in: " + e.getMessage());
      System.out.println("  refused: " + e.getMessage().replace("\n", " | "));
      return;
    }
    throw new AssertionError("Accepted a pack that should fail with " + expected);
  }

  private static void check(boolean condition, String what) {
    if (!condition) throw new AssertionError(what);
  }
}
