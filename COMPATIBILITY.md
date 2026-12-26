# Compatibility matrix

| Target | Current status |
| --- | --- |
| macOS ARM64, Minecraft 26.4.1, Loader 0.20.1 | Validated via Loom on Apple M5 Pro with Metal API validation |
| GLSL 450 vertex and fragment | Offline triangle translation, depth conversion and location 0 linkage |
| Combined sampler | Offline binding 3 fixture and vanilla world sampling |
| Vanilla and resource packs | Loading, title screen and single-player Overworld verified. Custom packs and pixel parity untested |
| Fabric Rendering API | Runs since 0.14.1, with shader packs. 0.14.0 crashed with Fabric API installed |
| Other mods | 73 mods run together, Fabric API among them. See "Mods tried" below |
| Metallum | Another Metal backend. Must not be installed beside Pearl |
| Another version of Minecraft, Fabric Loader or Java | Since 0.20.0 the game starts with its own renderer and says why. Before that Fabric refused to start |
| Sodium | 0.9.4 runs since 0.14.3, and together with shader packs since 0.15.0. Since 0.21.0 Pearl offers to download it, and Sodium's settings lead to the shader packs. If another version looks different inside, packs that draw the world are refused with a message. No other version was tried. 0.14.2 and older stop on joining a world |
| ImmediatelyFast, Iris | Untested. Audit device selection, batching hooks and direct API calls before enabling |
| Complementary Reimagined, Photon, BSL, Sildur's Vibrant Shaders | One version of each runs with default settings. See "Shader packs tried" below |
| 54 other popular packs | All load with 0.17.0. See "54 popular packs" below |
| SEUS | Untested, skipped for now |
| Multiple color targets, subpasses and input attachments | Verified with a hardware test and Improved Transparency. Up to 8 color targets at once since 0.15.0 |
| Shader pack composite and final passes, with history and live reload | Verified with the bundled tiny pack and four well-known packs |
| Shader pack gbuffers for terrain, water, blocks, mobs, items, particles, weather and the hand | Verified with the bundled world pack, next to the game's own picture, and four well-known packs |
| Shader pack sky and cloud programs | Run since 0.14.0, with renderStage. Verified with four packs in the game and in unit tests |
| Shader pack line, lead, beam, lightning, block crack and text programs | Run since 0.14.0. Verified with four packs in the game and in unit tests |
| Shader pack programs for armor glint and glowing mobs | Not run. The game draws these into colortex0. Packs with IRIS_INLINE_GLINT draw the shimmer themselves since 0.17.0, in unit tests only |
| Block, block entity, mob and item ids, held items, at_midBlock | Verified with the bundled ids pack only. Tags such as %logs since 0.16.0, in unit tests. No old block numbers. Layer lines since 0.19.0, for terrain. at_midBlock is zero outside terrain |
| Normal and specular maps, at_velocity | Read as flat and zero |
| Shader pack shadow maps, shadow colors and sampler2DShadow | Verified with the bundled shadow pack and Complementary. Holds only what shades the picture, unless the pack asks for everything. Solid and see-through depth can be read plainly and compared since 0.17.0 (shadowtex0HW, shadowtex1HW). Mipmaps since 0.21.0 |
| Shader pack options and profiles | Verified with the bundled settings pack. Since 0.21.0 chosen in the game, under Options, Shader Packs. The menus of the 54 packs below all open |
| shaders.properties | Profiles, switched-off programs, alpha tests, blending, buffer sizes, viewport scale, buffer flips, oldLighting, separateAo, sky, clouds, vignette, underwater overlay and shadow switches, shadow.culling, and custom textures and uniforms. Alpha tests only for gbuffers and shadow programs, blending for full-screen passes too since 0.17.0. The log names everything else |
| Shader pack dimension folders, dimension.properties | world-1 and an empty world1 verified in the game, dimension.properties in unit tests only |
| Shader pack prepare and deferred passes, buffer mipmaps, the hand in depthtex0 and depthtex1, particles.ordering | Verified with the bundled deferred pack and with well-known packs |
| Shader pack custom textures, noise texture | Verified with the bundled values pack and Complementary. PNG files, and raw flat and 3D files since 0.14.0, verified with Photon. Textures of the game since 0.17.0. No 1D or rectangle textures |
| Shader pack custom uniforms and variables | Verified with the bundled values pack and Complementary. randomInt and print are missing. The Iris values for the player, vehicle, dimension and time are there since 0.16.0, most of them never checked in the game. The log names lines that are left out |
| Shader pack setup, begin and shadowcomp passes | Run since 0.16.0. Compute programs verified with the bundled lights pack. begin with a fragment program in unit tests only, shadowcomp with one since 0.17.0 |
| Shader pack compute programs, colorimg | Verified with Photon and in unit tests |
| Storage buffers (bufferObject), counting in textures | Since 0.17.0. Verified with several of the 54 packs. Counting in textures needs macOS 14 |
| Color buffers with whole numbers or unusual formats | Since 0.17.0. Verified with several of the 54 packs |
| More than 8 color buffers drawn by the world's programs | Since 0.17.0, as long as each program draws to 8 at most |
| Images of a pack's own (image.name), colored lights | Since 0.16.0. Verified with the bundled lights pack, Photon, BSL and Complementary, with and without Sodium. shadowcolorimg in unit tests only |
| Geometry programs | Since 0.18.0 for the shadow map, the only place where the 54 packs have one. They run as mesh shaders, which need macOS 13. Verified with Arc, Shrimple, Rethinking Voxels and Soft Voxels Lite. Triangles in, triangles or points out, 64 corners at most. A program that asks for more is left out, and the log says why |
| Tessellation programs | Left out and named in the log. One of the 54 packs has them |
| Direct OpenGL integrations | No GL context or emulation. Incompatible path detection is pending |

## Shader packs tried

Default settings unless noted, on an M5 Pro at 1708x960 and 16 chunks. Checked by eye in scripted tours with Metal validation: day, sunset, night, rain, clouds from below and above, water from above and below, the Nether and the End. There was no picture from Iris or OptiFine to compare with.

| Pack | Overworld | Nether | End | Known gaps |
| --- | --- | --- | --- | --- |
| Photon v1.3b | 22 passes, one of them compute, and 119 programs | 20 passes | 20 passes | Speckles on distant leaves and water from inside a cloud. Its clouds start at about Y 183, and in a closed room above that they show as a veil. That is how the pack counts |
| BSL v10.1.3, profile HIGH | 9 passes, 82 programs | 8 passes | 9 passes | None seen |
| Sildur's Vibrant Shaders v2.01 Extreme | 6 passes, 90 programs | 6 passes, the pack has no shadows there | 6 passes, the pack has no shadows there | None seen |
| Complementary Reimagined r5.9.3 | Since 0.11.0 | Yes | Yes | Its programs for enchanted armor and glowing mobs are not run, the game draws both. Name tags look pale in front of the sky, perhaps on purpose |

Flying over new terrain at noon gave 100 fps with Photon, 93 with BSL, 112 with Sildur's and 96 with Complementary. These are middle values of three flights each on a Mac in use, and single flights differed by up to 34 fps. See benchmarks/0.14.0/flights.csv.

Block outlines, leads, beams, lightning, block cracks, signs and name tags come from the pack's own programs in all four. The shimmer of enchanted armor and glowing outlines are still the game's. So is text in gray-scale fonts. Since 0.21.0 End portals and gateways go through the packs too and show stars in all four.

**Colored lights** are off by default in three of these packs. With 0.16.0 they were tried in Photon (COLORED_LIGHTS), BSL (MULTICOLORED_BLOCKLIGHT) and Complementary (COLORED_LIGHTING=128): lamps of seven kinds side by side, light through red glass, lava placed and taken away, walking, a soul torch in hand, night and the Nether. There were no errors, with and without Sodium. How fast they are was not measured.

All four also ran with Sodium 0.9.4 in 0.15.0 and look the same as without it. BSL went through the whole feature tour, the others through two stops.

Chests, beds, banners, skulls, End portals and gateways were looked at with 0.21.0 in BSL, Photon and Bliss, in the Overworld, the Nether and the End, with Sodium and all the mods below running.

### 54 popular packs

The most downloaded packs on Modrinth on 2026-12-25 that are not in the table above, in that order. With 0.16.0, 16 of the 54 loaded, with 0.17.0 all of them do. Each was looked at in the Overworld with default settings: a platform with mobs, glass, lamps and water by day and by night, a forest and the ocean. "Good" means that nothing looked broken by eye. There was no picture from OpenGL to compare with, so a wrong color or a missing effect can have gone unnoticed. All 54 also load in the Nether and the End, and twelve were looked at there. Walking, weather, other settings and speed were not tried.

| Pack | Version | Looks | Remarks |
| --- | --- | --- | --- |
| Complementary Shaders - Unbound | r5.10.1 | Good |  |
| Solas Shader | 3.10 | Good |  |
| Bliss Shaders | 2.1.2 | Good |  |
| MakeUp - Ultra Fast | 9.6b | Good |  |
| Rethinking Voxels | r0.1-beta9 | Good | Since 0.18.0 lamps light their surroundings, and water and stained glass are whole. Before that the sea floor lay bare |
| Mellow | 3.5.1 | Good |  |
| Super Duper Vanilla | 1.3.9.h2 | Good |  |
| Insanity Shader | 1.650 | Good | Very dark, which is what it is for |
| AstraLex Shaders | 93.0 | Good |  |
| Miniature Shader | 2.19 | Good |  |
| Pastel Shaders | 1.200 | Good |  |
| Nostalgia Shader | 5.1 | Good |  |
| Hysteria Shaders | 1.2.1 | Good |  |
| Potato Shaders | 1.0d | Good |  |
| Kappa Shader | 5.3 | Good |  |
| Spooklementary | v2.0.4 | Good | Very dark, which is what it is for |
| VanillAA | 1.3 | Good |  |
| I Like Vanilla | v1.5.0b | Good |  |
| Vanilla Plus Shader | 3.3 | Good |  |
| Visual Vibrance | 0.3.5a | Good |  |
| Noble Shaders | 1.9.9 | Good |  |
| BSL Shaders - Classic | 10.0 | Good |  |
| Shrimple | v0.12 | Good | Casts shadows since 0.18.0. No tessellated water. Wavy lines on walls that the sun only grazes: the pack leaves less room there than one dot of its shadow map takes |
| Bloop Shaders | 1.8.0-Alpha-3 | Good |  |
| FastPBR | 2.0 | Good |  |
| E-LITE shaders (MakeUp edit) | ELT515 | Good |  |
| Clarity | 1.1.4 | Good |  |
| Body Camera | 1.6.2 | Good |  |
| RenderPearl | 2.7.2 | Good |  |
| Lux V1 | 1.3 | Good |  |
| RedHat Shaders | 34.3.1 | Good |  |
| DrDestens Minecraft Shaders | 2.1.5 | Good | Blobs in reflections on water. Its formulas for waves ask for them |
| Arc | 0.15.2 | Gaps | Casts shadows since 0.18.0. Things the game draws itself, such as armor shimmer, are missing |
| Pegasus Shaders | 0.8.1 | Good |  |
| Aurora's Shaders | 1.9 | Good |  |
| Pixel Perfect | 1.5.2 | Good |  |
| Voyager shader 2.0 | 2.0.8 | Good | In the End some of its functions use names it does not define there. Nothing calls them, so they are left out |
| Cursed Fog | 1.0.10 | Good | Thick fog, which is what it is for |
| Builder's QOL Shaders | 2.11.0 | Good |  |
| Just Colored Lighting | 1.0.2 | Good |  |
| LIGHT Shaders | 1.9.2 | Good |  |
| BVS - Best Vanilla Shader | 1.9.3 | Good |  |
| UShader | 2.2 | Good |  |
| CTR VCR | v1.4.5 | Good |  |
| MC VHS | 0.9 | Good |  |
| Ebin Resurrected | 1.5.6 | Good |  |
| Soft Voxels Lite | 2.0 | Good | Lamps, shadows and colored light through glass since 0.18.0 |
| Glimmer | 1.5.3 | Good |  |
| ink-wash-shaderpack | 1.1.0 | Good |  |
| Flashlight Shader | 1.0.0 | Good | Dark except for a flashlight, which is what it is for |
| Eclipse | 1.0 | Good | Gray sky, which its formulas ask for |
| Reverie | v1.1 | Good |  |
| Amethyst Shaders | 2.4 | Good |  |
| Simply Upscaled | 0.4.5 | Good |  |

In 43 of them the pack's own shimmer for enchanted armor (gbuffers_armor_glint) is left out, and what is meant for the mods Distant Horizons, Voxy and Colorwheel. The log names everything else that a pack asks for and does not get. The most common is voxelizeLightBlocks (4 packs), which is about invisible light blocks on adventure maps. Only one pack brings tessellation programs.

## Mods tried

All 16 ran together with 0.14.1 on 2026-12-24, in Prism Launcher and in scripted tours with Metal validation, without a pack and with BSL, Complementary and the bundled ids pack. There was no error. Only Fabric API was also tried alone.

| Mod | Version | Seen working |
| --- | --- | --- |
| Fabric API | 0.170.1+26.4.1 | Terrain, block ids and items, with and without packs |
| Continuity | 3.0.1+26.3 | Joined glass with its own resource pack, next to the game's own renderer and with BSL |
| LambDynamicLights | 4.14.1 | Runs, its light was not checked by itself |
| Particle Rain | 4.0.5 | Its rain, next to the game's own renderer |
| Punchy | 3.2d | The hand with a map |
| Subtle Effects | 1.15.3 | Slime trails and party hats, next to the game's own renderer |
| 3D Skin Layers, Not Enough Animations | 1.12.0, 1.12.8 | Run, the player looks as on the game's own renderer |
| Entity Texture Features, Entity Model Features | 7.2.10, 3.3.16 | Run. They need a resource pack to show anything, none was tried |
| EntityCulling, ModernFix, Particle Core | 1.12.3, 5.27.21-build.3, 0.3.3 | Run, nothing to see |
| GeckoLib, fzzy_config, Fabric Language Kotlin | 5.6, 0.7.7, 1.14.4 | Load. They only serve other mods |

57 more ran with 0.14.2 on 2026-12-25, together with those above, next to the game's own renderer.

| Mods | Seen working |
| --- | --- |
| Farmer's Delight 3.6.32, Waystones 26.4.0.1, Traveler's Backpack 11.5.3, Simply Tents 6.5, Terrain Slabs 3.5.2 | Their blocks, with and without shader packs. Their menus were not opened |
| Untitled Duck 2.0.0, Deer Mod 0.8.0, Lovely Snails 1.4.1 | Their animals |
| Jade 26.4.3, JEI 32.5.0.18, Mod Menu 22.0.0-rc.3, Fancy Toasts 1.5.1 | Labels, item list, mod list and messages. Before 0.14.2 icons were missing |
| Falling Leaves 2.0.9, Particular 1.6.3, Particle Interactions 0.11.0, ShatterLib 0.7.0-beta.7 | Leaves, sparks, splinters and an explosion |
| Fancy Door Anim 1.4.3, Smooth Steps 1.3.0, Easy Anvils, Zoomify 2.17.2, AppleSkin 3.0.10, Accessible Step 2.4.2, Mouse Tweaks 2.32 | Run. Their effect was not checked by itself |
| Dynamic FPS 3.11.11 | Runs. It draws nothing while the window is hidden, so a pack that was just chosen comes on when the window shows again |
| C2ME 0.4.2-alpha.0.175, Lithium 0.27.1, ScalableLux 0.3.0-alpha.0.11, FerriteCore 9.0.0, Chunky 1.5.123 | Run, nothing to see. Once, in 17 tours with all mods, the world stood still while C2ME built terrain. That never happened again, and its cause is not known |
| CliffTree 4.1.0, Lithostitched 2.0.9, TerraBlender, AmbientEnvironment, Presence Footsteps 1.15.0, Sleep Warp 2.14.1, Tree Harvester 11.2, Veinminer 2.14.1, RightClickHarvest 4.7.2, Respawning Animals, Cut Through, Default Options, Resource Pack Overrides, and the libraries the others need | Run, nothing of their own to see was checked |

The 0.14.0 JAR ran in Prism Launcher with Java 25.0.1 and no other mods, including BSL, a new world and a clean exit. The development client reached the title screen and resized successfully. The test instance skipped first-run accessibility onboarding after an initial prompt test. Realms authentication failed with the Loom development identity. Online play was not tested.

Submission is asynchronous with three frame slots. VSync on and off are supported, with one render thread and one surface. Indirect commands, stencil tests and wireframe remain unsupported. The stock client does not use stencil tests. Wireframe is a debug toggle. Texture and vertex formats are a subset.

The feature tour runs the same scripted stops on Metal and on stock Minecraft: mobs, enchanted armor, glowing outlines, beacon, end gateway, glass, water, block cracks, Improved Transparency on and off, underwater, thunder, third person, both inventories, Nether, portal, End, crystal beam, resource reload and resize. Screenshots were compared by eye. They are not pixel-identical because mobs, particles and tree placement vary between runs. The minecraft:end_of_frame warning also appears in stock Minecraft.
