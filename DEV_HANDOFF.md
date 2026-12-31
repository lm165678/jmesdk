## 2026-12-31 Instance lightmap bake and playback

Use SDK dd2ed0ccd with engine 94b05c80e. Engine acceptance notes are in
docs/validation/2026-12-31-instance-lightmaps.md and the local comparison
viewer is in the engine checkout under build/ilm1/report/index.html.

- InstanceReceivers collects static opaque PBR InstancedNode sources and
  detached FastInstancedNode proxies for Radiosity and Probe GI. Dynamic and
  kinematic bodies on a source or ancestor exclude it. Fast slots retain IDs
  and transforms and have no per-slot rigid body control. Staged indirect
  results are checked before publication. Re-bake after moving static sources.
- Apply baked GI temporarily disables playback without removing the layout.
  Clear drops it. Undo and redo restore the scene layouts. Pages have a
  maximum side of 4096 and use embedded losslessly stored linear HDR data.
  No per-instance direct bands, mipmaps or VT residency management yet.
- Isolated SDK compilation and diagnostics only. Two native CPU BVH runs
  baked 12 receivers and directional maps each. Verified cancellation, stale
  jobs, undo/redo, J3O reload, physics and UserData. Six-instance two-page
  GPUScene steady draws had 130 / 260 / 130 hits before, enabled and disabled
  over 130 frames without TAA. All 108 steady off-state RGB comparisons
  matched. TAA draw counts differed by up to two hits. Engine F still FPS
  in TestSDFGI were 691.8 / 893.8 / 593.3 (original / off / on, no mapped
  instances). Review matched phase and Windows P0 tables before attribution.
- SDK building and launching remain with the user. End-to-end editor UI,
  Probe workflow, OpenGL and large-scene streaming are not validated.

## 2026-12-30 · Lightmap indirect playback and compression

SDK master cd03c40f5 requires the matching engine implementation on
dev_feature_lightmap_baker e6595f5a6. The engine validation record is
docs/validation/2026-12-30-lightmap-lm1.md. Core/VT test snapshot SHA-256
starts da5bd5819384 (build/lm-11bc/new.json). The interactive evidence
is local to the engine checkout under build/lm-11bc/report/index.html.

- In Baked Lightmaps use Intensity and linear Red, Green, Blue or Reset
  indirect light. The scene thread applies coalesced values to WorldSettings.
  A drag creates one undo edit. GiPreview applies the current world per view.
  New Probe GI and Radiosity main and direction assets use lossless storage.
  Keep old files for older engines. Do not copy new-format files into old SDKs.
- Five SDK sources compiled in isolation against the paired engine.
  Headless control checks passed at 240, 310 and 480 px. No SDK build,
  export, install or launch. User-built SDK still needs live drag, undo/redo,
  scene close/reopen and bake checks. No TestGame files were replaced.
- Engine TestLightmap M-VD-4-base/new on Vulkan TiledDeferredGPU at 960x540
  matched exactly on all eight default and restored frames. Long-VD-4-base/new
  default was 4657.83 vs 4370.64 offscreen FPS (5000 warm, median of three
  250-frame windows). This is an engine measurement, not SDK timing.
  See the engine record for scene variability and P0 present timings.

## 2026-12-30 · SceneComposer MotionPath previews

SDK master implementation 6d46ae22 (nbm.revision 3087), existing engine
dev_feature_lightmap_baker a2b9aaf74 (cluster core SHA-256 79A4B33AA0C5).
No engine source or project edits. No SDK export, build, installation or IDE launch.

- Marker discovery skips MotionEvent subtrees. Expanding a path reads its
  point references without waiting on the render thread or allocating meshes.
  Select Motion Path or a waypoint in SceneExplorer to preview just the
  primary path. Debug Shapes > Hide / Show still works. Clearing selection,
  selecting another object or closing the editor releases the preview.
- Boxes and curve use ShadowMode.Off under the request's editor tools
  viewport. They never join the asset graph, main GPUScene or shadow casters.
  The path and point coordinates remain editable and serializable.
- Run tools/verify-motion-preview.ps1 -GameAssets <TestAndroidProject/assets>
  -Jdk <JDK 25> against an existing cluster. Isolated javac and headless
  regression passed. PointShadow240 round trips with the preview visible
  before and after a move preserved 669 geometry nodes, 240 motions and 4080
  points, with no debug objects. Add, delete, resize, hide and rapid selection
  changes also passed. Original scene SHA-256 starts 6D2F1A31DF04.
- A separate pre-push isolated smoke run with the current PointShadow240
  asset E3F99068D81C also passed (240 paths, 4080 points, 669 meshes,
  preview 0/18/0, edits and J3O round trips). Earlier marker timings below
  used 6D2F1A31DF04. For the separate 240-caster diagnostic, see the engine
  tilebasedShadowMap待优化.md and local SDK build/point240-analyze-261230-1125/report/index.html.
  Geometry light sorting and filtering remain engine follow-ups.
- Local evidence under SDK build/ (not packaged or transferred).
  motion-preview-qa-261230d/control1 tested real controller calls with an
  independent OpenGL/AWT renderer. Path, waypoint, second path, root, rapid
  deselection gave 18, 18, 18, 0, 0 tool meshes. motion-awt-261230-104823/check2/index.html
  compares AWT with OpenGL, 0/1555200 changed pixel positions. Both hides
  restored the initial image (0/518400). The initial harness had disabled
  input and hit a shutdown error. The rerun with input enabled exited cleanly.
- path-perf-261230-104226/report/index.html compares the simulated old
  all-path layout, empty tools, then the new preview for L049. Fixed
  1172x645, TiledDeferredGPU + TileBasedShadowMap, warm 120, time 120,
  separate GPU samples and 9 captures. Series A offscreen FPS old/none/one
  Vulkan 19.17/128.51/133.86, OpenGL 21.19/126.13/136.53. Series B none/one
  Vulkan 121.60/127.36, OpenGL 138.64/119.65. 56 shadow lights in view
  (screenshot 58), 336 faces without cross-light MDI to 224 with MDI.
  Max RGB8 difference >2 per 6803460 positions (VK/GL) old vs empty
  3699309/3699348, empty vs one 58467/58466 including 58464 cyan marker
  pixels. The few other differences remain unexplained. Frozen adjacent
  comparisons 0/22678200 above tolerance. These are not full viewer FPS.
- motion-qa-1f6a6f4b/index.html records the four unrelated GiPreview controls
  (zero MotionEvents, 261230a before the final property EDT guard and add
  dirty flag, unchanged preview class AD5DA896A15F). Initial A to B still,
  moving and rotating-light FPS respectively, rounded:
  SDFGI1 1724/2414/1941 to 1646/2459/1899, SDFGI2 668/657/665 to
  606/662/639, TestScene5 723/956/1090 to 734/685/1109, JungleFoliage
  653/773/121 to 555/778/122. Above tolerance 2334/21626880, all Jungle.
  Repeated moving frame 326 pixel (51,64) differs by 47. Rotating light
  also varies in same-build repeats. Cause unresolved. Ship fixture had
  663 lightmap stream failures. See raw controls and limitations in report.
- After the user rebuilds the SDK, verify end-to-end NetBeans selection,
  wall time to open, long-running flicker and P0 Windows presentation.
  No claim of complete editor, per-phase fresh-JVM or scanout coverage.


## TestLightmap2 · Sky visibility, High 512 and repeated previews

SDK master af0ac262 plus local SDK changes, engine dev_feature_lightmap_baker
feb371230 unchanged. No SDK build or launch, engine export or project changes.
Windows x64 native JAR E32F990CB820, DLL 5BB9B7064A8E. Supersedes the older
native artifacts below. Six SDK-only native JARs regenerated with SHA pins.
Only Windows x64 executed. Rebuild SDK before testing the new worker.

- OpenGL BVH pages previous-bounce radiance. Old D603E57A reproduced the GL
  texture-buffer failure. Final TestLightmap2 High 512, 64 rays, three bounces,
  Far 100 used 3 pages for 180355072 texels. Wall time 377.44 s with overlapping
  diagnostics. BakedMaps and J3O roundtrip passed 688 energy and 688 direction
  textures. The scene file stayed unchanged. No separate sky channel.
- First pass transports direct-lit surfaces and emission. Only sky misses add
  sky radiance. Far previously turned distant occluders into misses. All three
  integrators now include the static scene for first-pass sky visibility only.
  A short-range roof fixture went from 3.14159 to 0.04728 on GL BVH. Preview
  Far 1000 output matched the previous paged worker byte for byte. The bright
  floor is primarily runtime environment specular in the isolated Forward view.
  Disabling live diffuse left 65730 ROI pixels unchanged. GI specular occlusion
  is an opt-in heuristic. Do not claim directional reflection visibility.
- Avoid a large cache copy and generated model imports. Release retired lightmap
  images on the preview render thread for the Vulkan legacy adapter. TestLightmap2
  swap6/new6 measured 0 changed pixels across 21 captures. First to sixth load
  373.47 to 368.67 FPS old, 325.55 to 337.81 new. Direct buffers still grew
  641.5 to 1050.2 MiB after the fix versus 636.7 to 1729.7 MiB before. Investigate
  remaining growth separately. No SDK UI / Windows presentation performance claim.
- Native tests and tools/verify-radiosity.ps1 passed, including all four cancellation
  cases. See build/radiosity-qa-1798539/ship-high-2029/report/index.html on this
  machine for captures and timings. TestSDFGI1 and TestScene5 matched, while
  TestSDFGI2 rotation and JungleFoliage showed differences. Keep original and
  repeated captures separate. No general flicker or performance parity claim.

## TestLightmap2 · OpenGL BVH and shared cutouts

SDK master af0ac262 plus local changes. Compatible engine dev_feature_lightmap_baker
feb371230 unchanged. No engine export, SDK build, installation, launch or project
edits. The SDK ships the six lightmapper native JARs and updated SHA-256 pins
together with the sources. Windows x64 JAR 79a76a1c50b0 contains DLL D603E57A.
MSVC on Windows x64 and Zig 0.14.1 on the other five targets. All six passed
format, architecture, exported symbol and checksum checks. Only Windows x64 was
executed. Linux, macOS and Windows ARM64 hardware still need testing.

- SceneComposer > Baked Lightmaps > Radiosity > Integrator > OpenGL BVH.
  Try Preview with 16 rays and one bounce. Increase rays to reduce noise.
  Select OpenGL hemicube to restore the previous default, then rebake.
  CPU BVH remains available. No implicit integrator changes. Old constructors
  still select their original integrator. Changing mode invalidates reuse.
- The old hemicube worker uploaded one RGBA32F cutout per mesh. The live
  scene has 462 meshes using texture 6 (2048², opacity 1, cutoff 0.5).
  Two contexts allocated 57.75 GiB for this one mask. The new path reuses a
  single R8 mask per texture, opacity and cutoff in each context (8 MiB
  total for these leaves), avoids redundant mask binds, and prepares frustum
  planes once per sub-view. Per-mesh radiance still updates each bounce.
- OpenGL BVH uses one private GL 3.2 context. GlBvh.h walks the CPU-built
  tree in a fragment shader using texture buffers. It batches only covered
  receiver texels, calculates directional moments alongside irradiance,
  shares source opacity data, and reads a complete preceding bounce.
  Direct lighting and scene preparation still use the CPU. This is software
  BVH traversal on the GPU. Hardware RT extensions are unnecessary. Very
  large tables may exceed GL_MAX_TEXTURE_BUFFER_SIZE or exact index limits.
  Select CPU BVH or OpenGL hemicube if reported. GPU BVH uses the CPU-like
  ray denoiser or optional GL softening. The closed-surface contact validity
  test and topology fill are shared with GL hemicube.
- Windows isolated QA ship-preview-1951 in build/radiosity-qa-1798539,
  report/index.html and serial2/timings.csv. SDK smoke directory
  build/radiosity-check-e853048cf84b4fe28758cd93661ab651, existing cluster
  jme3-core 08dbf956b3a2. Sponza three-receiver sample roundtrips, AO, sky
  and moments (max error 0.000001431), opacity thresholds and odd rows,
  direct snapshots, multi-bounce, terrain, missing UV, UI state, undo and
  cancellation in four modes passed. GPU BVH cancellation took 15 ms.
- TestLightmap2 exported snapshot DF82FF8A, 688 meshes, 560071 triangles,
  12746752 texels, RTX 5060 Ti driver 576.88. Old GL DLL AED2580B PID
  76628 was still running after 888 s, no complete old GL image or timing.
  Worker dedicated/shared memory sampled at 10.18/49.70 GiB. Patched
  hemicube DLL 5EC65252 double-context gl-full took 690.49 s with competing
  diagnostics. A 14-mesh real ivy subset produced identical raw maps and
  directions between AED2580B and final D603E57A (0/720896 texels).
- Final isolated serial2 runs from the packaged DLL, fresh processes with
  no cache. GL BVH with softening gpuA 15.879 s and gpuB 15.933 s, without
  softening gpuClear 15.768 s, CPU cpuA 51.693 s. Early runs with concurrent
  workloads (100.76 s old CPU, 85.93 s CPU and 25.12 s GL BVH B840509F)
  are not the serial baseline. Peak sampled GPU process memory in gpuA
  was 279.81 MiB dedicated and 87.40 MiB shared. No SDK export, postprocessing or save in
  these worker timings. FPS before and after, frame flicker and presentation
  are inapplicable to offline output. No runtime renderer or live SDK retest.
- CPU reference before and after and repeated GL BVH were byte-identical
  (0/12746752 texels each). First serial B840509F had minor differences in
  8541 direction texels when toggling GL softening. The final worker preserves
  exact coverage through denoising, leaving 0 directional differences.
  CPU vs gpuA had linear RGB MAE 0.002949 on 2855859 jointly valid texels
  (126436 over 0.01 on any channel) with 34420 different coverage flags.
  Hemicube vs gpuA had RGB MAE 0.010674 on 2853261 jointly valid texels,
  10020 coverage differences. Do not assume visual parity across integrators.

## TestLightmap2 · Missing material UVs in Radiosity

SDK master af0ac262 plus working tree, engine dev_feature_lightmap_baker
feb371230 unchanged. SDK-only Java export fix. Isolated diagnostics used
cluster jme3-core 08dbf956b3a2 and Windows x64 worker JAR d6f7240cab17.

- With TestGame/Scenes/TestLightmap2.j3o (SHA-256 prefix 9d83bc59ae8f),
  receivers 235 through 240 of 690 have Position, Index and Normal only.
  The same display name null_0 occurs on other, correctly mapped receivers.
  The original export aborted at 235 with "needs float2 TexCoord".
- The frozen snapshot now retains the six meshes with material constants,
  mesh normals and generated UV2. Skip UV0-dependent maps before registering
  images for those receivers only. Texture-based opacity, detail and emission
  cannot be reconstructed without source UVs. Other meshes sharing a material
  keep their maps. Report the fallback count on completion and log the first
  ten receiver IDs. Malformed existing UV buffers still fail validation.
- Local logs in build/radiosity-qa-1798539/ship-uv-1911/ include inspect.log
  (old), export.log (new default export 690/690), cpu.log, gl.log, verify.log.
  One bounce at minimum 64, 8 rays, 16 hemisphere. CPU BVH all 690 receivers
  and 1380 texture round trips passed (29.44 s). Dual OpenGL isolated subset
  of six affected receivers and one textured control passed 14 round trips
  (19.84 s). All six generated 512 UV2 with 195659 covered texels each.
  Timings include export, worker and readback. These runs differ in scope.
  PBR and Lighting mixed-UV worker input matched the explicit constant-only
  reference byte for byte. Terrain, cancel, options, clear/undo, direct and
  single/dual three-receiver Sponza checks passed.
- No baseline image exists because export previously failed. No image or FPS
  comparison for this offline input change. Full-quality 690-mesh GL transport,
  SDK viewer, runtime rendering suite and other OS targets were not run.
  No game files modified. Owner rebuilds SDK, then runs Bake Lightmaps.

## TestLightmap · OpenGL contact leaks on closed solids

SDK master af0ac262 plus working tree, engine dev_feature_lightmap_baker
feb37123 unchanged. Private Windows x64 worker DLL 12fda2418071 → aed2580bdc97,
native JAR 70e1a9dec69d → d6f7240cab17. All six desktop native bundles
regenerated with checksums. Only Windows x64 executed. SDK build, editor
launch, project J3O and game assets left to the owner.

- The two boxes touch the floor. A hemisphere above a covered floor texel
  looked into a closed box. Its back faces had full validity, causing bright
  interior samples to bleed into the bilinear footprint at the outside edge.
  The OpenGL worker now checks each connected component independently, keeps
  closed back faces in depth with zero RGB and validity, and distinguishes
  rejected hemispheres from missing raster coverage. Never run the fallback
  integrator on those rejections. After filtering, propagate energy and slope
  from neighboring valid texels in breadth-first rings through original UV
  topology. CPU BVH is unchanged. Components must be closed, outward wound
  and weldable by exact position within one mesh. Sheets, cutout textures,
  nonmanifold edges and inside-out rooms retain two-sided behavior.
- Rebuild SDK and rebake in Radiosity / OpenGL hemicube. Existing UV2 is
  sufficient, softening is optional. Native JAR hash invalidates cached
  transport. No engine export, scene clearing or shader edits required.
- Evidence under build/radiosity-qa-1798539/contact-baker-1747/
  playback-contact-r1/index.html. The old 512 x 512 dual-GL bake reproduces
  the saved cache byte for byte. Left contact strip in 1173 x 615, 1575
  pixels, threshold Y > 70 in isolated Lightmap, 116 → 0. Lighting.j3md
  peak Y 39.452 → 20.237 in both Vulkan and OpenGL. End-to-end worker
  time single observations 13.045 → 16.804 s, soft 10.458 → 12.977 s.
  Single and dual GL outputs identical. CPU old/new outputs identical.
- Nine matched frames (1000 warm, 500 timed, 3 captures per still/move/light
  phase). Any RGB change out of 6492555 pixels, aggregate offscreen FPS.
  Vulkan vkOld/vkNew 102499, 1362.76 → 1346.57. OpenGL glOld/glNew 102621,
  433.83 → 465.35 (repeat 390.07 → 428.72). Softening softOld/softNew
  210429, 897.86 → 428.25 (repeat 395.76 → 417.57). CPU textures 0 changes,
  408.81 → 554.59 (repeat 457.71 → 410.80). All repeated GL images matched.
  Timing varies widely even for identical assets. CPU submission, GPU time
  and presentation not measured independently. No FPS inference. Vulkan
  printed buffer cleanup warnings in both runs. A separate continuous bright
  edge at the wall is visible in lit playback. No full viewer, long-term
  flicker, four runtime scene benchmarks or other OS/architecture runs.
  File links and images validated. Chrome headless hung, in-app file URL
  policy blocked interactive controls verification.
- Worker regression CONTACT_VALIDITY_PASS covers a split-vertex closed
  box mixed with an open floor, an open shell, inverted room and alpha mask.
  Independent SDK smoke tests passed cancellation, terrain, direct, options,
  clear/undo/redo and three Sponza sample receivers on one and two GL contexts.

## TestLightmap · Radiosity sky integration and optional OpenGL softening

SDK master af0ac262 plus this working tree. Engine dev_feature_lightmap_baker
feb37123 unchanged. The current Windows x64 cluster core JAR used in the tests
is 08dbf956b3a2a6e4a8b3d5991fa903a1d267de590467afff8fbc0ec2d0b0d235.
The revision and cluster below describe earlier tests. No game assets, engine
sources or installed SDK modules were changed. No editor launch or SDK build.

- Old reuse of fixed BVH directions for a nonuniform sky correlated errors across
  planar receivers. Sky radiance is now part of the first five-view hemicube
  integration. CPU BVH uses deterministic sample shifts and guided reconstruction.
  The reference for "keep CPU" is the user's first (already denoised) comparison.
- Baked Lightmaps / Radiosity / OpenGL hemicube / Soften indirect (OpenGL) is off
  by default. Toggle then Bake Lightmaps. Reuse UV2. The flag is part of the native
  cache key. Final irradiance RGB only, no extra runtime pass. Disabled for CPU,
  AO and direct-only. Smoothing can soften small contact details within a chart.
- Rebuilt all six SDK-private native JARs and checked their pins and target headers.
  Windows x64 JAR 70e1a9dec69d tested. Other architectures/OS not run. Native
  SH integration, coverage and slope identity, dual contexts and CPU immunity passed.
  A preliminary GL filter rounded alpha. Restoring original alpha fixed the byte check.
  Isolated Swing options, terrain, clear/undo, cancellation, direct, and the three-mesh
  Sponza single/dual smoke passed. The SDK owner must rebuild and rebake to use this.
- Local evidence under build/radiosity-qa-1798539/cornell-1229-a/softening-r2/index.html.
  TestLightmap.j3o, 512, three bounces, 64 rays. Compare a common scene re-export.
  Old absolute brightness did not exactly match the user's cache. For old, off, on,
  wall second-difference counts above .005 were 9310, 0, 0 of 55744, ceiling counts
  11719, 484, 158 of 57418 (including real occlusion). GL wall time 15.95, 19.35,
  22.34 s for one run each, not a speed comparison. Nine frames at 768 square,
  old/off changed 2015700 of 5308416 pixel samples, MAE 0.1900/255. Off/on changed
  334189, MAE 0.0361/255. CPU first/final 0 changed. Same-state GL repeats also
  matched all nine frames. Aggregate offscreen FPS for old/off/on were
  445.75 / 462.08 / 441.14, repeats 458.92 / 496.13 / 473.44. CPU-baked
  texture playback 463.11 / 442.54 FPS. Assets, sliders and diff verified in Chrome.
  1000 warmup and 500 timed frames per phase before captures. No CPU/GPU/present
  split, no SDK Vulkan playback, no four-scene runtime sweep. Offline change only.
  The standalone GL view retains a bright rim at the back wall unrelated to the
  metric. Check the final look and contact softness in the user's own editor.

## SDK-only Radiosity Lightmaps and terrain

SDK working tree based on master af0ac262e3e7dfd907491c0c051e1b8be0b55619.
Engine sources inspected at dev_feature_lightmap_baker feb371230cad8d191367749542ecd31d34548b17, unchanged.
Diagnostics actually used the existing SDK cluster export 861c39d (dev_feature_tb_shadow_map),
jme3-core-3.10.0-local-SNAPSHOT.jar SHA-256 b09f01e531c51c6c2335baccf4e68096d62816ce286fd6a4a5be46900e4b7f49,
including Common/MatDefs/Light/PBRLighting.frag. No SDK build, export, installation or editor launch.
See [usage, asset layout, platform recipe and limits](jme3-core/native/lightmapper/README.md).

- SceneComposer Baked Lightmaps retains Probe GI as default. Radiosity uses the SDK-only
  core.scene.lightmapper package and a private native process. It works without a probe grid.
  TerrainPatch bakes the full LOD0 surface, samples the five built-in GBuffer techniques
  and keeps the live LOD strip. Lighting uses the base irradiance. Optional direction and
  static directional direct bands depend on material declarations. Sky radiance is integrated
  into RGB, without a separate bent-sky band. Shadow-only export, additive AO, local-light
  direct bands and pure Lightmap Only playback are not implemented.
- Two OpenGL contexts is opt-in. Every context owns its GPU resources and joins the
  whole-scene barrier after readback. CPU BVH is an alternative. The control and status
  bars count completed work per mesh. Cancel terminates the private process before cleanup.
  Clear Scene Lightmaps removes both workflows' bindings with undo/redo. Preserve shared UV2,
  ordinary probe volumes and asset files. The cache reuses identical whole-scene transport,
  not arbitrary local changes. Build only the native bundles with build-release.ps1.
  Six pinned JARs cover Windows, Linux and macOS x86_64/arm64. The final Windows x86_64
  native JAR is 9a930a3d1160. Other targets were cross-compiled and inspected only.
- Standalone verification with tools/verify-radiosity.ps1 -GameAssets <TestGame/assets> -Playback,
  run radiosity-check-46b42319eaba4586881335f26438d363 on Windows x64, JDK 25, RTX 5060 Ti.
  White-sky GL and BVH checks, range/cone, cutout, two/three-bounce order,
  dual context byte comparison, cancellation and stale/rollback tests passed.
  Observed cancellation to worker exit in CPU/single GL/dual GL was 6/15/56 ms in this run.
  No private worker directories remained. Mixed clear/undo/redo passed. Terrain after J3O reload
  in GL 4.3, center green off/LOD0/LOD2 on constant 9x9 patches was 51/102/102 for Terrain and
  HeightBasedTerrain, 0/50/50 for TerrainLighting and 0/49/49 for PBRTerrain and AdvancedPBRTerrain.
  Lighting center red off/on was 0/163. No steep slope, patch boundary or custom shader claim.
  Existing TestBakedDirectLightmap passed using the exported engine, including moving
  casters/receivers. Actual SceneComposer combined direct-band publication remains untested.
  Follow-up build/radiosity-qa-1798539/toggle.log uses an isolated two-light fixture after reload.
  With a fixed Cast box and moving Receive quad the linear red channel under the box was
  0.000000. Turning the fixed caster Off invalidated its snapshot and direct bands, producing
  0.276363 in Forward and 0.276367 in TiledDeferredGPU. Disabling Receive alone also lit the
  quad but kept the atlas active. Restoring Cast and Receive returned both to zero. Leave
  casting enabled and let ShadowManager skip captured geometry in live shadow draws.
- TestGame Sponza.gltf sample with three normal-mapped meshes, GL 16, two bounces,
  64 minimum, mipmaps and reloaded textures. Single/dual 0.935/0.958 s and 1.360/0.994 s
  including preparation and serialization. Identical raw hash 45e2f501dd2b1bc601f5ca662996d6c59fedb12b0c0467ac8d9408b98a34ccb2.
  Do not assume consistent acceleration. Earlier native 1d81a3c75bed only, full CPU BVH
  103/103 receivers, 95 safe mip chains, 739.596 s. The full run predates local-light and
  scheduling changes. Legacy regeneration timed out while concurrent with full Sponza,
  passed the assertions in isolation with an unrelated headless asset browser warning.
- Report build/radiosity-qa-1798539/comparison-final-bf68d7dc/index.html, controls and links verified.
  512x512 offscreen PBR plane, static, moving camera and rotating sun in order, 1000 warm-up,
  500 timed frames then 1501–1503 readbacks per phase. Existing cluster/no binding vs
  updated SDK/no binding vs updated/bound, 2533.46 / 2474.89 / 2350.62 FPS. Repeats
  2370.73 / 2228.50 / 2260.11. RGB differences above zero, before vs off 0/2359296,
  off vs on 1320186/2359296, same-state repeats 0. Earlier comparison-20261229-161601
  with e330846ebeb4 had 400.56 / 411.43 / 397.08 FPS and 445.10 / 404.53 / 425.58,
  unexplained cross-run timing variation. No inference of speedup, CPU/GPU split or presentation.
  Only offline SDK authoring changed. No engine scene suite, Vulkan, full editor workflow or
  non-Windows-x64 runtime verification. Recheck those paths before release.

## 2026-12-29 Paired project shadow settings

Use engine `8c6af3619731` on `dev_feature_tb_shadow_map` with SDK
`a9bf5bde6880` on `master` (NBM 3083). These revisions include the
project setting, preview overrides and lower-left atlas display described
below. The engine root file `tilebasedShadowMap待优化.md` preserves the
discussion of six proposed optimizations. These are future work.

## 2026-12-29 Project local shadows and 3DViewer overrides

Pair the working trees based on engine `861c39dbdc68` and SDK `b046e6f2ea90`.
The prior entries below describe earlier UI and evidence. Project Properties →
Render → Shadows writes `tileBasedShadows` to `assets/Render/project.properties`.
Absent or invalid values retain traditional point and spot shadows. The main
game viewport reads this at startup. Directional cascades, RayFlux and the
backend implementations are unchanged. Visualize → TileBasedShadows groups
Follow project (default), Traditional shadows, Tiled shadows and the independent
TileBasedShadowMap checkbox. The render thread attaches the lower-left overlay
only for a tiled request. An unavailable atlas shows a reason. Switching to
traditional temporarily hides it. Following the project clears the viewport
override. Opening another scene resets the preview and overlay. No game
project or J3O was edited. The user owns SDK export, build and launch.

Isolated checks passed for 7 engine tests, SDK project settings, Swing menu
and TestTiledShadows on four paths each in OpenGL and Vulkan. W1 GL and W2
Vulkan AWT used isolated host adapters. In each run frame 47 (project on,
follow) and 95 (project off, force tiled) with atlas enabled differed at
0/360,000 pixels. Top 64 rows stayed unchanged at 800×450 and 368×220.
Both received 57/57 AWT acknowledgments. W2 logged direct buffer cleanup
warnings and a null graphics warning after the last acknowledgment. Full
NetBeans UI, cleanup and the Windows P0 presentation benchmark remain untested.

Local engine report `build/tb-project-1798513426181/index.html` contains
captures, comparisons, raw timings, class origins and phase controls. R1
Vulkan 640×360, 180 warm-up frames, still → move → rotate, 18 matched frames.
Columns give median still FPS for 861c39dbdc68 core jar off / working tree
off / working tree on. Last two columns count pixel-frames with max RGB8
delta > 2 out of 4,147,200 per adjacent pair.

| R1 scene | Jar off | New off | New on | Jar → off | Off → on |
|---|---:|---:|---:|---:|---:|
| TestSDFGI1 | 111.4 | 93.8 | 106.2 | 0 | 0 |
| TestSDFGI2 | 60.2 | 63.8 | 64.3 | 3815 | 3813 |
| TestScene5 | 144.2 | 116.3 | 133.9 | 0 | 0 |
| JungleFoliage | 74.4 | 61.1 | 54.6 | 11 | 30 |
| TestShadow | 189.8 | 205.1 | 248.6 | 0 | 0 |

Only TestShadow logged an active local atlas at first capture (point
intensity 30 and scene services disabled in memory). TestScene5 lacked external
lightmaps. R2 off/on counts were 50 for TestSDFGI2 and 37 for JungleFoliage.
Same-build variation and independent history controls differ as well. Keep
the outliers. Flicker and performance attribution remain unresolved.

## 2026-12-29 TileBasedShadows and live atlas inspection

Pair engine `dc5b7b0a9941` with SDK `2719b8e5adc2`. Both Visualize
toggles default off and affect the current preview only. Enable
TileBasedShadows on a view with visible shadow-casting point or spot
lights, then TileBasedShadowMap for the depth overlay. Cyan outlines
point faces and orange outlines spot faces. The GUI processor samples
the current depth texture on the GPU. Disable the second option to
remove the pass without changing lighting. Directional-only scenes keep
CSM. No VulkanDrv change. Use a Node as the scene root, since existing
per-face caster collection skips a Geometry attached directly to a view.

Engine example jme3test.light.TestTiledShadows uses T and M. The 26
focused tests, isolated Vulkan and OpenGL four-path checks and targeted
compilation of both viewer files passed. Each of eight toggle checks
restored the initial RGB exactly. Separate OpenGL AWT panel checks
confirmed resize, removal and reattachment with 136 acknowledgments
per run. No SDK build, export, launch or install. The user owns those
steps. Verify the menu and full IDE presentation with the paired engine.

See the engine docs/TileBasedShadows-20261229.md for matched FPS and
image results and build/tbs-10f9/report/index.html for local evidence.
In T6, 960x540 Vulkan offscreen still FPS were 1926 original, 1707 off,
2623 on and 2985 with preview. U6 reverse order gave 3153, 3187, 2290
and 2182. Across T/U the preview scopes took 0.0250–0.0376 ms CPU and
0.0062–0.0097 ms GPU. All 168 pairs had unchanged RGB outside the
preview rectangle. The isolated runs do not establish FPS parity or
Windows P0 presentation. Mixed local shadows have three pixels above
two RGB levels in light rotation frame 44. Four directional-only scenes
show run-to-run timing and temporal variation, including a white-box
outlier in the unmodified engine. Keep the full comparison, repeats and
fresh-process controls. Recheck baked directional shadows with local
lights, fog and complex animated or masked content before broad rollout.

## 2026-12-27 Viewer FPS text with FSR3

Pair SDK `847982bb7aaa` with engine `426801e84f39`. The baselibs viewer
uses the package-local display sampler in the updated jme3-frame-gen JAR.
The device thread reads successful panel presents and generation activity.
The stats text and the EDT toolbar show the half-second present rate with
`(FG)` while active. Requests, warmup, fallback and closure retain the normal
render FPS. Existing frame counters, measured preview FPS, tpf, frame cap,
interpolation and presentation code are unchanged. No frame pacing change.

Targeted compilation of the four viewer classes and eight headless EDT label
checks passed. AW01 and reverse-order AW02 used fresh standalone panels,
600x400, SDK `9e3921aee439` versus the updated classes. After 180 warmup
frames each active run recorded 360 generated and 720 accepted presents in
360 updates. Vulkan with FG showed old/new updates per second of 228.88/234.65
and 179.00/161.91, and accepted rates of 457.75/469.31 and 358.01/323.82.
FG off gave 296.76/376.71 and 215.70/247.20 updates per second. OpenGL did
not switch to FG. RGB was identical across 36 matched version comparisons,
12 switch comparisons and 36 same-version repeats at panel frames 570–572.
Timings varied across runs. These runs do not establish a performance
change or monitor scanout. Keep Windows P0 CPU, GPU and presentation checks
separate. No scene rendering changes or GI benchmarks. The user owns SDK
export, build and launch. A complete IDE run with the paired JAR is pending.
Local diagnostics are in `build/fg-fps-1227` and the offline report is
`frame-gen-fps-1227/index.html` in the session visualizations folder.

## 2026-12-27 Rendering comparison and report verification

Documentation only. The shared acceptance rules now require explicit
version, switch, run and phase labels, matched same-build controls for
anomalies, aligned sliders and a local file check before delivery.
The engine's docs/RayFlux-Serial-Recheck-20261227.md records a fresh
offscreen comparison using the existing SDK libraries. Engine implementation
`74d13337d705` and SDK implementation `83a877b6bef3` were unchanged.
No SDK build, installation or launch was performed. The offscreen checks
do not measure SDK viewer FPS or Windows presentation.

## 2026-12-27 FSR3 viewer callback visibility in NetBeans

Pair this SDK change with the existing engine export `ca1fa5d4f353`.
The user-built IDE reached Fsr3FrameLibrary.createResolver on Vulkan, then
failed with NoClassDefFoundError for org.lwjgl.system.ffm.UpcallBinder.
LWJGL 3.4.3 provides the class under META-INF/versions/25. The previous
SDK module generator skipped it, while the earlier flat-classpath smoke
test could see it. createBaseXml now reads the JDK's multi-release view
of external JARs and tracks the Java feature version. With these 93 JARs
the only new exports are org.lwjgl.system.ffm and its mapping subpackage.
Missing Java classes now report SDK class loading failed (reason 9).

Run tools/tests/ViewerFgModuleSmoke.java using the two SDK module JARs
as arguments after the next user build. The test uses the NetBeans
module system without starting the IDE. The current packaged manifest
reproduced the failure. An isolated metadata fixture using the new Groovy
scan passed both module resolution and a DeviceProc native callback.
The isolated AWT viewer passed Vulkan 1.3 enable, resize, sRGB suspend,
restore, re-enable and OpenGL fallback. Deliberately hiding the package
with the new bridge reproduced reason 9. English and Chinese locale
checks resolved the English status text.

Windows RTX 5080, 600 x 400 moving box and fixed HUD, FSR3 at 2/3 scale.
Independent uncapped AWT runs measured 360 panel acknowledgements after
warmup. Readbacks followed timing. These rates include panel waits.

| Configuration | Original FPS | Generated | Paired presents |
|---|---:|---:|---:|
| Previous exports, FG requested, failed | 251.76 | 0 | Inactive |
| Corrected exports, FG off | 256.08 | 0 | Inactive |
| Corrected exports, FG on | 200.08 | 360 | 720 (400.15/s) |

Three matched original frames had zero differing RGB pixels in all
three configurations. Red object centroid X was 311.59, 314.48, 317.60
px for real, intermediate and real. The 440-pixel HUD stayed in place
and was absent from the clean input. These are single-run throughput
samples, not monitor scanout or a GPU-only benchmark. CPU submission
and GPU work were not timed separately. Logs and raw captures are under
`build/fg-module-check-1227` on this machine. The lwjgl3-awt 3.4.2 versus
LWJGL 3.4.3 warning persists. The fix changes package exports and the
failure label only. No renderer, scene, engine or VulkanDrv changes.
No SDK build, export, installation, launch or push. User rebuild and
full Scene Composer acceptance remain outstanding.

## 2026-12-27 RayFlux distance transition controls and new validation policy

Pair SDK `7443498c0e89` with engine `3e9cc299227e`. The project Render
panel and scene RayFlux overrides expose Smooth distance transition
(`sdfgi.smoothDistanceTransition`, default off). Select independent GPU
distance fields and Open boundary. An active CPU far field keeps its
existing sampling. The scene can explicitly disable the project preference
or inherit it again. The ordinary motion fade is independent.

Isolated compilation and SdfGiSettingsSmoke, SdfGiSceneSettingsSmoke,
SdfGiScenePreviewSmoke and RenderPropertiesSmoke passed in en-US and
zh-CN. These cover preferences, J3O reload, overrides, undo and preview
state. The engine's docs/RayFlux-Distance-Retest.md records new Vulkan
measurements using the original baseline and incremental changes. Both
AGENTS.md files require image consistency and FPS in development reports,
including the previous build and both switch states when applicable.
Full IDE acceptance remains open.
No SDK build, export, installation, launch or push. Preserve the unrelated
local nbproject/project.properties edits.

## 2026-12-26 Viewer Vulkan version and FSR3 inspector correction

Pair SDK `c90758f76341` with unchanged engine `41f6577e828b`. SDK build and
launch remain with the user. No engine edit, SDK build, installation or push.

Reproduced the disabled FSR3 checkbox on an RTX 5080. Reapplying application
settings before opening a viewer could leave Vulkan-1.0 as the renderer name,
which overrides the negotiated integer. Reapplying the frame limit after
opening could reset the reported version from 1.3 to 1.0. Both gave reason 3.
The viewer now prefers 1.3 on the selected GPU, preserves explicit overrides,
keeps both version fields aligned and checks the actual instance and device
capabilities after attachment. Frame Generation uses the same EditorMessages
bundle as Upscaling, including status text and tooltips.

Windows targeted compilation and independent AWT tests passed. Run ViewerFgSmoke
without a Vulkan version override on a 1.3-capable GPU to exercise negotiation
and reapply settings before opening and during 60/120 FPS switches. Both auto
and pinned 1.3 produced 12 generated frames and 24 successful presents per
active sample, with no validation errors. Pinned 1.0 and OpenGL stayed inactive.
The standalone EditorPostProcessing harness also exercised J3O reload, FSR1
and FSR3 switching, and sRGB suspension. English and Chinese locale Swing checks
verified the entire four-row group and eight reason strings in English.
Six J3O persistence checks passed. Full IDE acceptance remains outstanding.

## 2026-12-26 FSR3 frame generation in the main 3D Viewer

Pair SDK `66a508070421` with the unchanged engine `41f6577e828b`.
The SDK build belongs to the user. No SDK build, export, installation, launch
or push was performed. The existing local engine export was used for diagnostics.

In Scene Composer select FSR3 (Vulkan) under Upscaling and enable Frame
Generation. The default is off. The checkbox writes only the preference to
WorldSettings editor options. Runtime status and successful generated / total
present counts stay in the UI. Native SDR presentation requires shader sRGB,
lit FPP, and Vulkan 1.3+. Without a version override the main viewer selects
1.3 if the loader and all candidate GPUs support it. Explicit version overrides
still win. Clearing the checkbox keeps FSR3 upscaling. Other modes suspend the
request. Standalone games still need their own frame-generation API setup.

The SDK baselibs bridge shares the loader of the Vulkan and frame-gen extension
JARs to reuse their package-private inputs and FidelityFX API. Keep those versions
paired. The panel still owns surface acquisition and presentation. Its SDR
encoder captures the scene before editor tools and GUI, then the composed frame.
The existing panel presents the generated image followed by the original.
Incremental exports here contained stale duplicate upscaling classes. The SDK
module generation now puts frame-gen first. All 24 required frame-gen entries
including the five native bundles were checked in the local JAR.

Windows RTX 5080 isolated checks passed with targeted javac. The Swing tests
used simulated status snapshots in English and Chinese. Six J3O cases covered
absent, enabled and disabled preferences and excluded runtime metadata.
`tools/tests/ViewerFgSmoke.java` passed for native Vulkan, disabled generation,
explicit Vulkan 1.0, repaint and OpenGL 4.3. Automatic 1.3 with Vulkan validation
had 12 generated and 24 successful presents per active 12-frame sample, including
after resize, sRGB restore and re-enable. No validation errors were reported.
An additional real EditorPostProcessing + Vulkan panel harness with stand-in
application and scene owners restored the saved J3O request and suspended/resumed
on FSR1/FSR3 switches. GPU readback measured a moving object's center at
364.000, 368.000 and 371.997 px across a real/generated/real sequence. A fixed
440-pixel HUD stayed in place and was absent from the clean input.

The toolbar measures application frames. Present counts do not measure scanout,
frame pacing or FPS gain. Full NetBeans integration and other platforms remain
untested. The local lwjgl3-awt build reports a 3.4.2 versus 3.4.3 LWJGL version
warning. Verify the assembled module classpath and live inspector on the next
user-built SDK.

## 2026-12-26 FSR4 capability and saved selections

Pair SDK `e460a59e91cc` with engine `03b99617cd4b` including the matching
frame-gen and Vulkan JARs. The user owns SDK builds. No SDK build, installation,
export or launch was performed.

The Upscaling menu keeps FSR4 (Vulkan) visible in gray when unavailable.
Mouse and keyboard selection are blocked. A scene already saved with mode 5
keeps that preference while preview is suspended. Selecting Off restores native
resolution. Existing algorithm IDs are unchanged. The default Vulkan 1.0 preview
does not qualify. For supported AMD hardware use `-J-Djme.sdk.previewVulkan=1.2`
or higher and a compatible driver. The options query checks the active device
on the render thread and caches its result per RGI backend. An explicit device
check may use the adapter without suspending a render pass. Game activation on
unsupported devices throws UnsupportedOperationException.

Isolated Swing checks exercised the menu code with simulated capability flags
and passed gray styling, keyboard and mouse rejection, saved selection restore,
Off and available selection. On the RTX 5080 the engine rejected FSR4 with
zero native dispatches. Still pending are full SDK preview and save/reopen
checks, and real 4.x upscaling on compatible AMD hardware. Frame generation is
outside this change.

## Optional jme3-frame-gen library, FSR3 and SGSR2 preview

Use engine `06d0a3afc87d` with SDK `68a08dd46f31` for this module split.
The export script includes `jme3-frame-gen` when the engine declares it.
The SDK uses the export manifest to include the JAR in the viewer runtime
and the JAR and sources in project libraries. The new module owns
`com.jme3.post.filters.UpscalingPass` and its engine tests. SDK imports stay
unchanged. Projects using this filter must include the new library when
updating to the split engine. Older exports without this module keep their
existing dependencies. The local engine verifier checks the filter class,
both FSR1 material definitions, the temporal upscaling service descriptor,
FSR2 OpenGL and Vulkan providers, the FSR3 Vulkan provider and representative
shader resources, including both SGSR2 material definitions and fragments.

SceneComposer keeps Off/FSR1/FSR2 at 0/1/2. Upscaling mode 3 selects FSR3
when the active Vulkan provider supports it. Mode 4 selects the two-pass
SGSR2 fragment implementation on desktop OpenGL or Vulkan with GLSL 4.30,
RGBA16F color targets and half-float texture filtering. Menu entries carry
their saved IDs so hiding FSR3 on OpenGL leaves SGSR2 at 4. Both modes
share the FSR2 velocity selector and AA bypass. SGSR2 disables the RCAS
control and preserves its value. These settings do not enable frame generation.

The editor queries support on the render thread. A saved FSR3 or SGSR2
selection on an unsupported renderer shows Disabled in viewer and temporarily
suspends the filter, preserving the saved algorithm and enabled preference
with the matching engine. A legacy engine without the enum can retain the
editor's numeric setting but cannot write an active filter with that algorithm.
Use the matching export before editing those scenes. Games still need a
supported renderer when replaying an active filter.

Isolated javac passed for EditorPostProcessing and EditorPostProcessingPanel
against both the previous FSR1/2 libraries and current engine classes. No
SDK export, build, packaging, installation or launch was performed. The
next user-owned build should refresh the matching engine export and SDK
together. Verify Add Library, live FSR2/FSR3/SGSR2/Off switching, velocity and
AA restoration, J3O save/reopen on both backends, and unsupported preview
handling in the SDK.

## Paired SDK and engine revisions for Cinematics and foliage

Use SDK `ba189376b0a7` on `master` with engine `cff0d5dba2c0` on
`dev_feature_rendering_mats`. Update the matching engine libraries when
building the SDK. The local pre-update Cinematics JAR lacked the FPP and
WAV extensions. Avoid overwriting FirstLightTrail with that version. Confirm
all 12 tracks and the WAV path before saving a copy with the rebuilt SDK.
TestForest movies remain in the separate project. No SDK build or launch
was performed for this handoff.

## 待办：Cinematics 与 3D Viewer 实时联动

仅登记后续 SDK 优化，保持引擎代码不变。当前可在已绑定的舞台上用
`Path → Edit in Viewer` 拖动路径点，也可从 Viewer 采集机位。电影预览使用
独立场景副本，修改轨道后会停止播放并释放预览会话。

- [ ] 让时间线拖动、播放和暂停同步驱动 3D Viewer 中的角色、镜头和后处理。
  支持自由视角与电影相机切换，退出预览时恢复原机位、场景状态和操作工具。
- [ ] 在视口用 Gizmo 调整物体、相机、路径点和贝塞尔手柄。拖动时实时显示
  角色与取景变化，松手后提交一次可撤销的编辑，支持在当前帧采集或更新关键帧。
- [ ] 同步当前舞台的布景、灯光和材质修改。复用预览会话，避免每次编辑重载
  Jungle 大场景。区分临时预览、舞台保存与电影保存，保留独立导出能力。
- [ ] 保护版本兼容性。旧模块可能仅显示 01–03、11–12 轨，另存可能丢失
  04–10 的 FPP 轨、输出画幅和 WAV 引用。对无法保留的字段提示并防止误覆盖。
- [ ] 用 `Movies/FirstLightTrail/Stage.j3o` 和 `FirstLightTrail.j3o` 验收拖动、
  跳帧、切镜、撤销重做、退出还原和保存重开，核对全部 12 轨及音轨引用。
  对比修改前后的交互延迟、内存、场景重载次数和导出画面。

## 2026-12-26 Jungle Tour 128

Separate TestForest assets/Movies/JungleTour128/JungleTour128.j3o and Stage.j3o,
with the silent 1440p60 film, comparison viewer and edit guide in
JunglePreview/JungleTour128. Original JungleTour and JungleFoliage are unchanged.
Matched SDK c8fbed447 and engine 5b094b266 with existing local changes. No new
SDK or engine product code and no SDK build or launch.

- All 9,000 camera samples matched the prior tour after reopening TestForest.
  Five grass layers (1,442,862 instances) use 104–128 m fade and 128 m cull.
  The STEP transform track positions Mist - distant ridges once per shot.
  Move its keys with the camera cuts. The far fog density is 0.011 with a
  435 m global fog range. Kept TAA enabled and reduced DOF BlurScale keys
  to 20% of the original. Terrain and instance positions are unchanged.
- Verified TAA at all eight shot starts, seven cuts under black, 150 s full
  H.264 decode, eight chapter titles and nine isolated Vulkan seeks from
  delivered assets with no missing filters. The local Edge check covered
  playback, seeking, eight A/B pairs, slider, loop toggle and mobile width.
  The comparisons include changes in coverage, fog, optics and encoding.
  Editor UI playback remains untested.

## 2026-12-26 First Light trail

TestForest now has a separate assets/Movies/FirstLightTrail/FirstLightTrail.j3o
and sibling Stage.j3o, stereo mix and Foley stem. Open the movie in Cinematics.
JunglePreview/FirstLightTrail contains the MP4, edit guide, grass comparison,
stills and Jaime_Trail.blend. Only the project uses MatDefs/FirstLightTrail.
Kept prior movies and JungleFoliage intact. Validated with SDK c8fbed447 and
engine 5b094b266 including the existing worktree changes. No additional engine
or SDK product code changes.

- The first 23.3 m run follows the sunlit glade and jumps a log. Keep PATH
  keys 565 and 566 adjacent and align the camera cut to 566. The second run
  covers 10.4 m at the original lookout. These locations are about 250 m
  apart. Avoid subframe interpolation across the cut.
- Reopened the delivered Blender 3.6.5 action Trail_Bound (165 bones, 48 fps,
  frames 0–1151). The extra JME contact track lifts both interactors during
  the jump. Recheck contacts and Foley when retiming. Some hand slip remains
  and the lowest right middle fingertip joint sample was 11 mm below terrain.
- Explicitly saved InteractionBend and InteractionPress on five grass and four
  clover materials. The previous contact texture check alone did not establish
  visible displacement. Matched Vulkan off/on/off captures now show blades
  bending at ground contact. Verified 1,443,155 grass instances and 128 m cull.
- Replayed all 1,152 frames from TestForest. Reopened frames 0, 138, 392, 485,
  535, 1080 and 0 in an isolated Vulkan movie session with no missing filters.
  Decoded the complete 24 s 1920 × 810, 48 fps H.264 film with stereo AAC.
  No SDK build or launch. Editor UI and live audio playback remain untested.

## 2026-12-26 First Light revised

TestForest asset revision using the matched worktrees described below (SDK
c8fbed447 and engine 5b094b266 with their existing local changes). No further
engine or SDK product code changes. Open assets/Movies/FirstLightRevised/
FirstLightRevised.j3o in Cinematics. Its sibling Stage.j3o uses the project's
MatDefs/FirstLight material and the original FirstLight WAV remains required.
JunglePreview/FirstLightRevised contains the film, edit guide, comparisons and
Blender 3.6.5 action source. Preserve the original movies and JungleFoliage.

- Replayed all 1,152 frames from the delivered project. Verified 165 tracks in
  Ridge_Run, 1,442,862 grass instances across five layers with a 104–128 m
  fade, and independent bird motion. Nine ground-cover materials bound the
  contact texture in the isolated interaction test. Foot correction is baked
  for this route. Toe joints reached about 1 cm below the terrain at extremes.
- In Vulkan, the screen-space shadow filter was disabled. Isolating the distant
  fog volume and reducing global density restored canopy contrast. The original
  dense black outlines were not reproduced reliably. Keep the six local fog
  ellipsoids aligned to the sun when changing light direction.
- Verified full MP4 decode at 1920 × 810, 48 fps, 24 seconds with stereo AAC.
  Reopened the installed assets in an isolated Vulkan session at frames 0, 368,
  534, 1080 and 0 with no missing FPP bindings. No SDK build or launch. Editor
  UI and live audio playback remain untested for this asset revision.

## 2026-12-26 Jungle Tour

Same matched local revisions as First Light below. No engine or game source
changes for this tour. TestForest assets/Movies/JungleTour/JungleTour.j3o
references Scenes/JungleFoliage.j3o directly. JunglePreview/JungleTour contains
the silent chaptered MP4, looping local HTML viewer and edit guide. The game
entry point and First Light remain unchanged.

- Sampled the local Jungle demo's camera cinematic in Godot 4.1.dev.custom_build
  at 60 Hz. The SDK CAMERA track has 375 keys, including seven cuts under black.
  Replayed the saved sequence through MovieAppState. Max error at 8,869 sampled
  shot frames was under 1.85 mm and 0.0086 degrees. Replaced the remaining 131
  fully obscured transfer frames with holds and cuts. DOF is an approximation.
- SDK Output.FadeToBlack affects only preview and output readback. See
  [Cinematics](docs/CINEMATICS_EDITOR.md) for the runtime limitation. Isolated
  Vulkan and OpenGL output/rewind tests and Swing fixture passed. Verified
  seven cuts, natural completion and skip restoration in an isolated Java test.
  Rendered Vulkan 1920x1080, 9,000 frames, 150 s. Verified full MP4 decode,
  black intervals, eight chapters and local Edge playback/seek. The SDK product
  was not built or launched. Full editor validation remains with the user.

## 2026-12-26 Cinematics playback, post-processing and First Light

Matched worktrees are SDK c8fbed447 plus the existing local PATH edits and
this SDK work, engine 5b094b266 plus the retained local MovieAppState runtime.
Neither base revision alone is sufficient. Further implementation after the
runtime checkpoint was SDK-only. Preserve the existing uncommitted work.
No SDK product build, packaging, installation or launch was performed.

- See [editor and Java usage](docs/CINEMATICS_EDITOR.md). MovieRenderSession
  uses engine MovieAppState for frame evaluation and binds the foliage state
  when an interactor is present. SDK extension tracks drive FPP automation,
  project-relative WAV preview and output aspect. Core v1 ignores these extras.
  Game code must schedule audio and any desired filter automation separately.
- TestForest assets/Movies/FirstLight contains a separate stage, movie and four WAVs.
  JunglePreview/FirstLight contains the edit guide and muxed MP4. Original assets
  unchanged. Vulkan offscreen rendered 576 frames at 1920x810 and 24 fps.
  The MP4 used external FFmpeg muxing and extra history warmup at cuts.
- Isolated javac, five runtime tests, SDK-written game playback and restoration,
  graph handoff, filter interpolation and restoration, foliage binding, PATH and
  PNG smoke passed. OpenGL had intermittent native exits when reopening contexts.
  SDK now waits for render thread exit. Serial OpenGL, Vulkan, OpenGL passed
  after this change. Check repeated use in the full user-built editor next.
- Reopened the delivered files via the isolated Java runtime and Vulkan preview.
  Verified movement and return to the initial pose, grass interaction state,
  59 available channels, no missing bindings and matching rewind values at
  frames 0 and 64. Actual SDK menu actions and audio device playback remain
  untested. Local logs are under build/firstlight.

## 2026-12-26 Fast layer viewport editing and G

Use SDK master c8fbed4471ca and engine dev_feature_rendering_mats 4a7378b5c566
with both sets of local changes. The SDK requires the new engine ray query
and renderFastOverlay methods. No SDK build, packaging or launch was performed.

- See [usage](docs/FAST_VEGETATION.md) and [serial FPS and validation](docs/FAST_INSTANCE_SELECTION_PERFORMANCE.md).
  Select a fast layer in Explorer, then pick a slot. Properties keeps the
  layer and slot fields separate. W/E/R use a detached transform target,
  Delete acts on the slot, Esc returns to the layer. G removes the selection
  processor while helpers are hidden and preserves the selection and preference.
- Picking uses static triangles and can differ at alpha holes, wind-deformed
  edges and simplified LODs. The editor tint uses the SDK mask material.
  It does not implement the foliage shader's animation.
- Isolated javac, FastInstanceEditingSmoke and TransformGizmoSmoke passed,
  including real G key events, Delete and undo against an in-memory scene,
  nearest slot, foreground clipping, cross-cell transforms and Esc.
  FastInstanceHighlightSmoke passed Vulkan and OpenGL with GPUScene on/off.
  Pixel restoration was exact in the controlled fixture. Jungle moving
  screenshots showed small differences. Full desktop property sheet editing
  and presentation remain unverified pending the user's paired build.

## 2026-12-26 Project extensions and isolated Java scene previews

SDK c8fbed447 plus local changes requires engine 4a7378b5c plus local
jme3-foliage-materials changes. User owns SDK builds. No SDK build or launch.
Both wizards now use the Java index for source and library implementations.
Project controls and AppState previews on a separate J3O model run against
a runtime branch. Gizmo changes are mirrored, structural edits can recreate
the branch. Check memory for large worlds and cached state references after
structural edits. A custom Java class can still affect external assets or
global state. GPU contact updates are submitted on the viewer render thread.

Isolated compilation, JavaScenePreviewSmoke and a native OpenGL/AWT rotation
check passed. Check actual NetBeans indexing, object picking, undo/redo and
save/reopen in the rebuilt SDK. The general SdkPreviewSmoke secondary-view
assertion failed with and without the changed SDK classes. See the sibling
engine docs/FOLIAGE_INTERACTION_20261226.md for results and limits.

## 2026-12-26 Fast vegetation brush

SDK master c8fbed4471ca57765c71204435628ed78555ef91 plus local editor changes
requires the local FastInstancedNode API on engine dev_feature_rendering_mats
4a7378b5c566e003f093a2e081d3331e362e6b03. Both changes are uncommitted.

- See [Fast vegetation](docs/FAST_VEGETATION.md). Normal instances remain the
  default. The brush supports single opaque instancing-capable static meshes
  without per-instance collision. Use J3V types or target an existing layer.
  New-layer cell size defaults to 16. Resize existing layers explicitly in
  the instance editor. RayFlux voxelization is pending in the engine roadmap.
- Isolated javac and serial smoke tests passed for FastInstanceEditing,
  FastVegetation, VegetationInputLifecycle, VegetationEditorPanel, VegetationStroke,
  VegetationTerrainSurface, VegetationCollision and VegetationTypeDataObject.
  Mixed strokes added 311 placements and erased 82. The direct-layer fixture
  added 20. J3O reload and undo were covered.
- Loaded TestForest JungleFoliage.j3o in memory, found nine fast layers,
  erased 14 and painted 45 grass instances. Undo restored 288544. Cell size
  16 to 8 to 16 produced 4027 to 15988 to 4027 cells. No project file changes.
  The user owns SDK builds. The full desktop UI and packaging remain untested.

## 2026-12-25 Cinematics PATH and Vulkan movie readback

SDK master c8fbed4471ca57765c71204435628ed78555ef91 plus the local
jme3-cinematics changes. Engine checkout dev_feature_rendering_mats
4a7378b5c566e003f093a2e081d3331e362e6b03. No engine changes required by
PATH. Isolated native tests used the existing SDK cluster engine libraries
reporting e6f7579. The separate Jungle data check used local engine classes
with FastInstancedNode. No full SDK build, launch, installation or push.

Window → Cinematics → Add track → PATH. See docs/CINEMATICS_EDITOR.md for
the Jaime and output camera workflow. Scene node search, editable world
points, linear/Catmull-Rom/Bézier curves, tangent or preserved orientation,
camera LOOK_AT, optional unrotated TerrainQuad height plus clearance, distance
keys and outgoing easing share the movie J3O, undo/redo and absolute frame
evaluation. One PATH per destination. Avoid physics writing the same transform.
The temporary AWT tool edits only a render-thread overlay and commits copied
points to the EDT on release. Stop editing to restore normal primary clicks.
No TestForest scene was changed.

Serial JDK 25 diagnostics via tools/verify-cinematics.ps1 -Native with
-Backend Vulkan, then -Backend OpenGL -Ui, using the existing native library
directory. Fixed Vulkan rejecting BGRA8 reads from an RGBA8 target by reading
RGBA8 and converting to ARGB with vertical flip. The new idle test locates
MovieRenderSession on the thread stack. Both backends passed 256×144 native
motion and reverse seek, guide line pixels, tracking, export, cancellation,
idle and teardown. All three corresponding fixture PNG hashes matched.
Declared module dependencies, registration, J3O round trip, terrain, gestures,
graph playback and Swing edit/history/search passed. One earlier GL process
exited during repeated session creation without a diagnostic. Two subsequent
full GL runs passed. Watch for a recurrence. Ignored engine evidence under
build/cinematics-check/{path-vk.log,path-gl.log,jungle.log}.

An isolated read-only check attached Jaime to the loaded JungleFoliage scene
in memory, played Run and tracked it over a 41 m route with 393 samples and
two reverse seeks. Ground height error was zero, maximum XZ difference from
the rounded CSV was 0.000587 m. This checked transforms, not rendered Jungle
performance. After the user's next SDK build verify live AWT editing alongside
the scene composer, focus changes and primary mouse restoration in the product.

## 2026-12-25 FastInstancedNode scene tools

SDK master c8fbed4471ca57765c71204435628ed78555ef91 plus the local
FastInstanceAction, InstanceSceneAction, ToolPopup and message bundle changes
requires the matching local FastInstancedNode engine changes on
dev_feature_rendering_mats (tested engine build base e6f7579c581b92251b63323d46261c856d07e1a4).
Those two base revisions alone do not include the feature. The user owns the
SDK build. No SDK build, package, install or launch was performed for this work.

In a writable SceneExplorer scene, select a static opaque Geometry and use
Tools to create an empty FastInstancedNode sibling. The original stays in
place. Select a fast layer to edit instances by ID in local coordinates.
Add, read, update, delete and undo/redo use the scene thread. IDs of surviving
instances remain stable. A deleted ID can be reused on the next insertion.
There are no individual Geometry children for the instances. In TestForest,
the nine grass and clover layers are under JungleFoliage.j3o > GroundCover.
Rebuild with the matching engine before opening that file.

Isolated compilation and tools/tests/FastInstanceEditingSmoke.java passed
(FAST_INSTANCE_EDIT_PASS). Live SceneExplorer menu, dialog and save/reopen
interaction in a rebuilt SDK remain untested. Engine-side binary round trips
and Vulkan culling were tested separately. See the engine handoff and
build/grass-layout/FastInstances.md in the engine workspace.

## 2026-12-25 SceneComposer volumetric fog resolution

SDK master c8fbed4471ca57765c71204435628ed78555ef91 plus local panel and
smoke changes requires engine dev_feature_rendering_mats at
e6f7579c581b92251b63323d46261c856d07e1a4 plus the matching local WorldSettings,
renderer and fog material changes. Use both together on the next user build.

Scene Composer > Volumetric Fog now exposes Grid pixel size (0 automatic,
1 to 64 explicit) and Depth slices (8 to 128, default 48). Apply and save
the scene. Set 0 and 48 to restore only the grid. Restore defaults resets
the entire panel. The existing scene-edit action handles dirty state and undo.
Isolated compilation and FogColorSmoke on OpenGL/AWT passed for pending
fields, color, 8/65, undo, redo, J3O reload and restore defaults. Engine-only
Vulkan checks covered live grid changes and all four paths. No SDK build,
installation, launch, or interactive Vulkan editor verification.

## 2026-12-25 Common materials integration

Engine dev_feature_rendering_mats at 96dc3283c6fd2937401b4876794fca439a5c796f
pairs with SDK master at 79f89b96577c726b928a605fce8653ef2457f13a (nbm.revision 3061).
The engine includes jme3-common-mats by default. After switching machines,
run build-local-engine-sdk.bat run in the SDK checkout to refresh the export.
Add jme3-common-mats once in each Ant project's Libraries. Use FurControl
on the geometry to render shells. See jme3-common-mats/DEV_HANDOFF.md in
the engine for examples, motion history limits and OpenGL test results.

The local export manifest and SDK library descriptor include jme3-common-mats.
The existing user build has the binary JAR in both cluster/libs and
cluster/modules/ext. Interactive SDK preview and Vulkan fur remain unverified.

Older engines without the module skip registration. The SDK checks classes
and shader assets when the module is listed. A Gradle 9.2.1 isolated check
verified both library registration and the fallback on older manifests.
The SDK-only launcher reuses the previous export. No editor control action
was added.

## 2026-12-25 Compatible engine and SDK revisions

Engine `dev_optimize_rayflux` at `3c7e69959b4717c8af88395e10ddb2bde545dc5f`
pairs with SDK `master` at `135565748892640eab4514b262a59a36240117b1`
(nbm.revision 3059). Use this engine for the SDK's Distance Cull, RayFlux
Mode and GPUScene LOD controls. The multi-root TAA fix is in the engine.
The user owns the SDK build. Interactive verification remains pending.

## 2026-12-25 Distance Cull in SceneExplorer

SDK worktree on 94dd6cccc, engine worktree on baa516e67 with
Spatial.getLocalDistanceCull and setDistanceCull. Select an object in
SceneExplorer and edit Properties > Spatial > Distance Cull. The local
value defaults to -1 (inherit, off at the root). Zero disables the
inherited limit. Positive values are in world units. Configure the
instancing node for all its instances. Save the J3O to persist changes.

Isolated javac and headless JmeSpatial property-sheet checks passed for
Node, Geometry, InstancedNode and ClusteredInstancedNode. Checked the
read-only flag, inherited 200, zero, restored inheritance and 32 after
a binary round trip. The test called the property binding directly.
Interactive editing, dirty state and undo/redo still need a live check
after the user's SDK build. No SDK build, install or launch performed.

## 2026-12-25 RayFlux Mode

SDK worktree on 94dd6cccc requires the matching engine worktree on
baa516e67 with com.jme3.scene.RayFluxMode. SceneExplorer exposes the
local policy beside Mobility using the standard editable Spatial property.
Save the J3O to persist the choice. Inherit resolves to Static on ordinary
meshes without an override. Particle emitters, skinned meshes and skeleton
roots default to Disabled. Use Dynamic for moving rigid occluders.

JmeSpatial passed isolated javac with the matching engine. Engine tests
cover J3O inheritance and runtime membership. No SDK build, install or
launch. Verify the property dropdown, undo and save/reopen interactively
in the user's next SDK build.

## 2026-12-24 GPU Scene LOD Threshold Scale

Pair SDK worktree on a483bbe7d with engine worktree on baa516e67.
Project Properties > Render > GPU Scene LOD writes the enabled flag and
positive threshold multiplier to Render/project.properties. Off uses 1.
SceneComposer > GPU Scene LOD > Override scale writes a WorldSettings
override on Apply. Save the J3O to persist. Uncheck to inherit. Explicit
1 keeps the original thresholds even if the project uses another value.
The preview resets project scale when switching scenes and applies the
async snapshot only to the current request. Base pixel lists still follow
the engine's priority rule. No global project scale is baked into a J3O.

Isolated javac and RenderPropertiesSmoke passed for en_US and zh_CN.
Engine JUnit and single-batch Vulkan/OpenGL scale checks passed. No SDK
build, install or launch. Verify interactive Apply and save/reopen in
the user's next SDK build with the matching engine.

## 2026-12-24 3DViewer resize and Vulkan target retirement

SDK fc833e0da (master, nbm.revision 3057) with engine baa516e67 (dev_optimize_rayflux).
SDK only. The viewer layout coalesces live splitter drags for 120 ms on
the EDT before changing native canvas bounds. First layout is immediate.
Vulkan's legacy import table held disposed AWT and post-process targets.
PreviewVulkanTargets observes explicit disposal and uses Renderer deletion
on the rendering thread, framebuffers before images. The device owns GPU
retirement. It does not evict by size or enumerate material textures.
Temporary dependency on read-only reflection of VulkanLegacyAdapter.targets
because no public enumeration exists. If inaccessible, the bridge logs a
warning and resizing still coalesces. Remove the bridge when the backend
handles disposal itself. OpenGL keeps its own object manager.

Native standalone Windows AWT check with a PBR box, shader sRGB output,
12 size changes (320x240 to 490x310 and back), 24 intermediate layouts
per change. The same layout harness against the original compiled preview
and patched preview gave these settled framebuffer / texture counts.

| Backend and path | Original start to finish | Patched start to finish |
| --- | --- | --- |
| Vulkan Forward FXAA | 6/4 to 42/28 | 5/3 to 5/3 |
| Vulkan TiledDeferredGPU TAA | 12/26 to 96/218 | 11/25 to 11/25 |
| OpenGL Forward FXAA | 3/2 to 3/2 | 3/2 to 3/2 |
| OpenGL TiledDeferredGPU TAA | 7/17 to 7/17 | 7/17 to 7/17 |

For retest, compile the four changed preview sources plus tools/tests/
ViewerResizeHost.java and ViewerResizeSmoke.java with JDK 25, -proc:none,
existing local engine jars, SDK classes and NetBeans dependencies. Put the
isolated output first on the classpath. Run com.jme3.gde.core.scene.ViewerResizeSmoke
with -Djme.sdk.previewRGI=Vulkan and OpenGL separately, once with defaults
and once with -Dtest.path=TiledDeferredGPU -Dtest.taa=true. Check VIEWER_RESIZE_PASS.
Counts are Vulkan import entries or GL renderer statistics, not VRAM or FPS.
No SDK build or launch. Full editor scene FPS, docking and mixed-DPI moves
remain manual checks after the user rebuilds.

## 2026-12-24 RayFlux paired revisions

Use SDK 0efda7a33 (master, nbm.revision 3055) with engine cf3d40f99
(dev_optimize_rayflux). Keep the engine shaders and SDK settings in sync.
No SDK build or launch at commit time.

## 2026-12-24 RayFlux manual limit correction

Pair SDK worktree on 5742a2619 with engine worktree on 10c994ebe.
Supersedes the extra steps described below. With automatic steps off,
the configured manual limit is shared across all levels without additions.
Open boundary accepts normal exhaustion as sky for probe and diffuse
sky rays. Closed retains unknown. Updated English and Chinese hints.
Isolated SdfGiSettingsSmoke, SdfGiSceneSettingsSmoke and RenderPropertiesSmoke
passed in both languages. No SDK build or launch. See engine report
docs/RayFlux-Manual-Steps-Performance.md for the offscreen regressions.

## 2026-12-24 RayFlux automatic trace steps

Pair the SDK worktree on 5742a2619 with the engine worktree on 10c994ebe.
Project Render and scene overrides expose sdfgi.automaticTraceSteps.
Off by default, manual steps add 16 per GPU distance level beyond two.
Enable to derive limits per ray. Uncheck to restore the saved manual
budget. Clear the scene override to inherit. Open boundary now also
accepts step exhaustion on probe and sky rays, which can leak light.

Isolated settings compilation and headless SdfGiSettingsSmoke,
SdfGiSceneSettingsSmoke and RenderPropertiesSmoke passed in English
and Simplified Chinese. No SDK build, installation or launch. Use the
paired engine libraries and shader resources. Check Apply, reopen and
probe visualization in the live editor after the user builds it.
The engine report is docs/RayFlux-GI-Fade-Performance.md.

## 2026-12-24 RayFlux distance field cascades

Pair the working changes on SDK 5742a2619 with the matching engine changes
on 10c994ebe. Neither base revision alone contains this feature. Project
Render and scene RayFlux overrides accept 1–8 probe and GPU distance field
levels. The GPU count defaults to 2. Link distance field cascades defaults to
off and retains the manual count while following Probe cascades. The existing
8 cells per probe switch controls spacing independently. For matched coverage
use GPU near field, 128 cells, both switches, 0.2 m finest cell and five
probe levels. To restore manual control uncheck the count link. Apply and
save scene overrides, or clear the override to inherit project values.

Headless SdfGiSettingsSmoke, SdfGiSceneSettingsSmoke and RenderPropertiesSmoke
passed in English and Simplified Chinese. Isolated Vulkan Jungle diagnostics
loaded the updated NearSurface material across all eight counts, including a
return to two levels. SDK build and interactive editor testing remain with the
user. See docs/RayFlux-Distance-Cascades.md in the paired engine tree.

## 2026-12-23 Optional fast deferred GI receiver

Pair these SDK sources with engine 7a1567663 or a compatible later build.
Project Render and the per-scene RayFlux inspector expose Fast GI reconstruction
(`sdfgi.fastReconstruction`). Off by default, independent of Half resolution.
For native resolution enable only the new option. In the scene inspector keep
the override selected and clear the value to force off, or remove the override
to inherit. Apply before saving the scene.

Targeted javac and isolated headless SdfGiSettingsSmoke, SdfGiSceneSettingsSmoke
and RenderPropertiesSmoke passed in English and Simplified Chinese. No SDK
build, install or launch. The user builds the SDK with the matching engine.
See the engine report in docs/RayFlux-Fast-Reconstruction.md.

## 2026-12-23 Apply baked GI preview lifetime

SDK bfdcf024b (base 2892d87e) with engine 82c7164d5. No engine source or
project asset changes. GiPreview indexes volumes, Lightmap controls and
dynamic receivers on scene changes. No baked source means no probe pool.
Lightmaps update independently. Published pages keep their material bindings
across draws. Scene commands, saves, hidden previews and VT source reads
restore original parameters. Use enqueue for scene edits and copies. Keep
enqueuePreviewTask limited to detached work and viewer settings. A multi-frame
world save suspends preview bindings until the snapshot finishes.

JDK 25 tools/verify-probe-display.ps1 passed isolated compilation, EDT and
native AWT/OpenGL checks including GiPreviewBindingSmoke (60 stable updates,
material replacement, mobility, VT source restoration, J3O round trip, volume
removal and scene switch). The isolated harness logged native-directory and
NetBeans warnings but reached the native pass markers. A read-only load of
TestForest JungleFoliage.j3o ran 600 GiPreview updates without allocating a
streamer or changing any of 287 material revisions. This measures preview
logic only. The user builds the SDK. Recheck Vulkan 3DViewer FPS, VT plus
baked probes and multi-frame save in the live editor. Engine follow-up is in
RENDERING_QUALITY_ROADMAP.md under geometry Pass material binding changes.

## 2026-12-23 RayFlux incremental transform settings

SDK 54371b158 pairs with engine 058eeda26. Project Render and scene RayFlux
overrides expose Incremental transform updates (sdfgi.incrementalTransforms).
Missing values default to true. The setting applies to GPU near field with
GPU material voxelization and One color per triangle. Disable it to restore
full snapshot updates. It does not change the sampler or turn on async compute.
Changes to membership, unsupported transforms or geometry can still rebuild.

Isolated javac and headless SdfGiSettingsSmoke, SdfGiSceneSettingsSmoke and
RenderPropertiesSmoke passed. No SDK build, install, launch or live UI test.
Use matching engine libraries and resources for the TestForest terrain motion
changes documented in the engine handoff. The user handles SDK builds.

## 2026-12-23 Render project option for a second Vulkan queue

SDK implementation 398cf6339 pairs with engine 5d2385fb1. Render → Async
Compute saves vulkan.asyncCompute to the project's Render/project.properties.
Off by default. The game reads the classpath asset on next Vulkan startup.
An explicit AppSettings override wins. Devices without a second compute
queue retain single-queue operation. No live preview restart or RayFlux
pass migration. This is independent of the CPU far-field worker option.

Targeted javac and isolated headless RenderPropertiesSmoke passed in English
and Chinese for category registration, overview and property merging with
depth and GI edits. Engine offscreen checks included a JAR project setting
and a forced override on RTX 5080. No SDK build, installation, launch or
interactive UI test. The user owns the SDK build.

## 2026-12-23 SDK build number 3046 and engine pairing

SDK implementation d352c2b44 includes the RayFlux material, triangle color
and open boundary settings. Pair it with engine implementation 166dcb18d
(353dbc142 adds roadmap notes only). The build number reflects the local
nbproject settings. No SDK build or launch was performed for this sync.

## 2026-12-23 RayFlux open distance field boundary

SDK change on f338bd0ef requires engine 759919b42. The user builds the SDK.
In Render > RayFlux, Open distance field boundary defaults off. For a large
outdoor scene, enable the corresponding scene override and its value, apply
and save the J3O. Clear the override to inherit the project value. Out-of-field
occluders can leak light. Existing scene and project settings remain unchanged
until edited. The sky contribution still needs a usable environment light.

Targeted javac and headless SdfGiSettingsSmoke and SdfGiSceneSettingsSmoke
passed, including inheritance and J3O round-trip checks. The engine's isolated
Vulkan runs confirmed open/closed switching with Jungle's original distant
terrain. No SDK build, launch, packaging or live editor validation performed.

## 2026-12-22 RayFlux per-triangle color option

SDK change in this commit on 40d424104, paired with engine 48ec3104f.
After rebuilding against the matching core, plugins and terrain, open
Project Properties > Render > RayFlux. Enable GPU near field and GPU
material voxelization. Leave One color per triangle unchecked for
per-fragment material colors and cutouts. Check it for GPU centroid
sampling with terrain layer blending and solid static triangles. Apply
between frames. The scene RayFlux panel can override sdfgi.triangleColor.
Clear the override to inherit project settings again. CPU sampling ignores
the saved choice. The new key defaults to false. Existing CPU opt-outs
are preserved. The SDK defaults to GPU sampling for absent project keys.

Isolated settings, scene overrides, render property and OpenGL/Vulkan AWT
preview tests passed. SDK build, packaging, installation and launch are
reserved for the user. See engine DEV_HANDOFF.md for the visual replay
and the limits of the offscreen performance results.

## 2026-12-22 RayFlux GPU material voxelization switch

SDK implementation in this commit on 45cd800f2. Requires engine 2ee1d54f8.
No SDK build, packaging, launch or installation. After rebuilding with
the matching engine, open Project Properties > Render > RayFlux. With
GPU near field enabled, toggle GPU material voxelization and Apply.
The scene panel can override this flag locally. Clear its override to
inherit again. Saving a scene preserves only selected overrides.

SDK presets, legacy project pages and the preview default to GPU material
voxelization when sdfgi.shaderVoxelization is absent. Reading a project
does not rewrite it. A saved false restores CPU triangle sampling.
The application loader defaults to CPU unless configured. Shared grids
are unavailable with shader sampling, with the stored choice preserved.
Missing techniques fall back per mesh. Card-only surfaces stay baked.
This switch is separate from choosing CPU or GPU distance fields.

Targeted JDK 25 javac and isolated SdfGiSettingsSmoke,
SdfGiSceneSettingsSmoke and RenderPropertiesSmoke passed. Native
SdfGiPreviewSmoke passed on OpenGL and Vulkan AWT with the existing
cluster and updated sources. The fixture checks a half-metallic PBR
box, its expected diffuse, normal and emission, switches back to the
original material and verifies restored lighting. No full IDE visual
acceptance or other operating system tested. Lemur, dual-GUI and Agent
backlogs remain pending.

## 2026-12-22 RayFlux continuous distance previews

SDK 5eb33d9dae9a with engine 7244679fa. The viewer's
NearSurface.j3md now declares PagedSurface, its PAGED_SURFACE define and
the OuterSurfaces storage buffer used by SdfGiTrace. Mesh hits bind the
boolean even for a single batch. Missing it caused a PostFrame exception
in mesh albedo and could affect cascades and mixed card previews too.
No engine, driver, project settings or baked asset changes are required.

Reproduced the original exception in the standalone Vulkan AWT test.
SdfGiPreviewSmoke now requests cards explicitly for the source-switch
fixture. The meshless streaming case checks the unavailable GPU diagnostic
then selects CPU/cards in the test to verify proxy lighting. This does
not change viewer fallback behavior. Both OpenGL and Vulkan AWT runs
passed with JDK 25 and the existing SDK cluster, loading SDK resources
from source. The single-mesh test validates the paged declarations but
does not render a multi-batch outer page. No SDK build or launch.
After rebuilding the SDK, check Visualize > RayFlux in the original
scene, then restore Use scene / project settings.

## 2026-12-22 Native library settings for SDK game launches

SDK changes against f8fb84cc3, engine 7244679fa. GameNativeStartupExtender
uses NetBeans Run and Debug startup arguments for JME J2SE Ant projects
using SDK desktop libraries. It reuses SdkNativeLibraries directory lookup.
The child JVM gets com.jme3.ExtractNativeLibraries=false and the platform
directory in com.jme3.NativeLibraryExtractionFolder. Nothing is written to
project properties or releases. Explicit project overrides, mismatched
libraries or JDK architecture, and missing binaries leave loading unchanged.
Gradle and external launches retain their own configuration.

Windows x86_64, JDK 25. Targeted javac with the NetBeans startup annotation
processor generated the module layer. tools/tests/GameNativeStartupSmoke.java
used that layer, BasicGameTemplate and the existing testuserdir properties.
Run, Debug, exclusions and the Minie child JVM's JmeSystem.initialize passed.
An isolated call to the local ProjectRunnerImpl.computeProperties also
preserved -Xmx1g and included both flags for quick run and debug. No SDK
build or launch. After the user rebuilds, verify Run Project, Run File and
Debug in the IDE with an SDK Minie project. Other platforms remain untested.

## 2026-12-22 Asset Browser thumbnail resource lifetime

SDK 91a051502 with engine 7244679fa. This resolves the retained Bistro
thumbnail resources reported in the previous entry. The private offscreen
device stays alive. Each capture owns its render manager and tracks GPU
bindings through warmup and readback. Cleanup runs on the context thread
on completion, failure and shutdown. Keep this scope private to thumbnails.
The private J3O loader also avoids retaining the last importer object graph.
No forced GC, resolution reduction, viewer or engine changes.

Targeted compilation and isolated Windows tests passed. Run
tools/tests/ThumbnailLifetimeSmoke.java with an Assets directory followed
by relative J3O/J3M paths on the SDK module classpath. On JDK 27, open
java.base/java.nio, java.base/sun.nio.ch and java.base/jdk.internal.ref
to ALL-UNNAMED for the direct buffer allocator. The latter two removed
the buffer destruction warnings seen in the first TestInstance1 run.

- Vulkan on RTX 5080. Three uncached renders each of Bistro, a generated
  PBR material, SheenChair, TestInstance1 and TestScene1. Identical pixels
  across repetitions. Bistro matched the original cached thumbnail hash.
  Adapter maps returned to their initial sizes after every job and a
  forced abort before readback. Only the device default target remained.
- Windows process dedicated GPU memory started at 12.7 MiB. Three Bistro
  jobs sampled peaks of 1292.9, 1381.2 and 1422.9 MiB and settled at 13.5,
  15.5 and 16.0 MiB. JVM direct memory can still be high until collection.
  A separate post-GC diagnostic fell from about 1419 MiB to 10 MiB.
- Native OpenGL/AWT AssetThumbnailModelSmoke passed for four models,
  including preview comparison, cache reuse and cancellation.

No SDK build, installation or full SDK launch. The tests used the converted
Bistro asset. Cold GLTF import followed immediately by opening in 3DViewer
remains to be measured in the editor. No claim about total import time.

## 2026-12-22 SDK settings and preview checks

Engine 7244679fa with SDK 42c22ced2 (RayFlux preset), 2b21b7a7a
(fog color) and d55e290d0 (existing build revision 3032). Project and
scene panels can load the software tracing preset. Existing settings
retain their loading path. Confirming a fog color updates the preview
without applying other pending fields.

Targeted compilation and isolated RenderPropertiesSmoke, SdfGiSettingsSmoke,
SdfGiSceneSettingsSmoke and FogColorSmoke (OpenGL/AWT) passed. No full
SDK build, installation or launch. Fog color was not retested on Vulkan.

Open issue from isolated Vulkan Bistro thumbnail diagnostics. Two forced
generations in one AssetThumbnails renderer left 274 then 548 imported
images after preview close, cache clear and GC. Whole-GPU usage rose from
2700 to 4101 then 5358 MiB and returned to 2690 MiB on renderer close.
Another run still retained the resources after 30 idle jobs. Investigate
thumbnail resource lifetime and direct memory separately. Full editor
stutter attribution remains unverified. No fix applied.

## 2026-12-22 Material editor render-state labels

SDK 6abf44710 with engine 7244679fa. In the J3M editor, Additional
RenderState now preserves the measured widths of the built-in names.
A 32767 px preferred spacer and zero-width label minima left checkbox
names only 3 px wide at a 1320 px panel width in the 125% FlatLaf check.
The spacer now expands from 8 px and checkbox rows follow their controls'
height. Selection and text labels no longer request a fixed 100 px.
Material values and rendering are unchanged.

Isolated MaterialUiSmoke passed with all eight state rows after filtering
and resizing to 1320, 320 and 560 px. Headless FlatDarkLaf widget renders
at 125% and 200% showed full names at all three widths. At 320 px and
200% the value fields have little room and may abbreviate their contents.
No SDK build, installation or launch. Check the docked tab in the next
user-built SDK. Engine and VulkanDrv untouched.

## 2026-12-22 Keep VT pages resident when rotating the editor sun

SDK base 40d540553, engine 7244679fa. Only the SDK VT preview and its
regression test changed. No SDK build, deployment or launch. The user
builds the SDK. No changes to game assets, VulkanDrv or RayFlux.

VirtualTexturePreview used to snapshot the sky even though the engine's
VirtualTextures.scan ignores materials without VtTable. Updating the linked
sun changed Sky.j3md SunDirection. The next validation dropped the live
session and rejected subsequent snapshots while the sun was moving.
Snapshot only materials that declare the page table. A render change that
replaces an untracked material with a VT-capable one invalidates discovery.
Keep beforeSceneTask for edits and saves. Parking still exposes original
materials temporarily and retains the page pool.

VtPreviewBindingSmoke passed isolated native OpenGL 4.3 and Vulkan runs
with an animated sky, Lit/VT Pages toggles, J3O round-trip, real material
edit, replacement and draw failure cleanup. A separate OpenGL AWT panel
host also passed. In the video camera reproduction (TestSDFGI2, Vulkan
Forward, 1649 x 735, RayFlux on, SSGI off), 189 of 250 frames had no VT
bindings before the fix and zero after it with simulated editor commands.
With only the light moving the corresponding counts were 172 and zero.
The fixed preview retained 103 bindings even while turning. Native OpenGL
Forward and Vulkan TiledDeferredGPU also retained all 103 in this check.

The Vulkan offscreen matrix covered Forward, Deferred, TiledDeferredCPU
and TiledDeferredGPU at 1386 x 614 with RayFlux on, SSGI off, VT on/off.
With light rotation alone, the preview kept all 103 bindings in TestSDFGI2
and all 683 in TestScene5 over each 350-frame window. Before the change
there were 299-320 and 292-305 frames without bindings respectively.
TestScene5 has no page packs in the project. Its VT test used separate
packs generated from 24 verified DDS copies. TestSDFGI.j3o has no mapped
textures. Its ordinary fallback was checked separately from a diagnostic
copy with four materials using a white DDS, which kept all four bindings.
Five readbacks per path and scene were compared. VT off bypassed both
preview implementations, but only 9/60 image pairs were bit-identical.
Mean absolute RGB differences per image were at most 0.219 on the 0-255
scale. No claim of pixel equality or desktop presentation throughput.

Initial independent FPS runs overlapped other desktop and SDK activity.
After SDK shutdown, in-process old/new/new/old trials with TestSDFGI2,
RayFlux on and VT enabled showed 0.950 vs 0.949 ms static GPU medians
for TiledDeferredCPU and 0.941 vs 0.942 for TiledDeferredGPU (means
of two medians). Each trial measured 300 fixed-view and 300 turning
frames. The old path fell back to ordinary textures during rotation.
Local diagnostic reports and raw logs are under the engine's ignored
build/forest_work/matrix directory. They are not SDK build inputs.

With the SDK closed and RayFlux and SSGI disabled, TestSDFGI2 and the
ship both kept 36.12 MiB VT page pools. No bindings dropped in any of
the 24 fixed-version rotation windows (includes the white DDS fixture).
The TestSDFGI2 stationary follow-up measured 4,000 frames per version
per path after warmup. FPS changes in the path order above were +9.2%,
-2.1%, -4.0%, +2.9%. GPU medians differed by at most 0.005 ms. The
earlier TiledDeferredGPU slowdown did not reproduce. This does not
isolate model import as a cause. Both variants emitted direct-buffer
cleanup warnings during isolated runs. No memory lifetime claim.

## 2026-12-22 External import publication on Windows

SDK master based on cc5424eab (implementation 51fe56c13fa1) with engine
6d17aa671f1d (handoff 6ae521bf3). SDK-only change. No SDK build, launch,
deployment or changes to TestGame. The user builds the SDK.

The Bistro log showed a sharing violation moving a temporary file under
Assets to Bistro.j3o during NetBeans MIME probes. The lock owner is unknown.
ExternalAssetImport now moves completed files from the existing sibling
staging directory without creating temporary files inside Assets. Windows
move and rollback operations retry transient sharing or access failures up
to five times (1.55 seconds total backoff per file). Existing different
files still abort publication. Failed moves and rollback clear their watch
markers immediately. Successful moves retain five seconds of suppression.

JDK 25 isolated tools/verify-external-asset-import.ps1 passed on Windows
(EXTERNAL_ASSET_PUBLICATION_PASS and EXTERNAL_ASSET_IMPORT_PASS dialogs=13).
Covered a real deny-delete handle, retry, rollback, marker cleanup, existing
files, cancellation, clipboard and disk import, and a small J3O reload.
The check excludes jBullet and source archives and isolates its classes.
The full Bistro import was stopped at the user's request and the isolated
model copy removed. Bistro validation in the rebuilt SDK remains with the user.

## 2026-12-21 RayFlux mesh admission and managed shadow LOD

SDK master 51fe56c13fa1 (includes 900fb6f090ee and 242a14e8fe2f) with
engine dev_feature_opt_sdfgi 6d17aa671f1d. Local implementations. The
user owns SDK builds. No IDE startup, packaging or TestGame file changes.

Project and scene panels expose RayFlux automatic LOD (limit triangles),
Near triangle budget, and RayFlux LOD Bias. The switch defaults on with
Prioritize. Turning it off processes all eligible geometry in GPU batches.
Bias remains active in either mode and defaults to 0. Large snapshots cost
memory and time. CPU near and far fields require explicit settings. In
particular a missing sdfgi.farField key now defaults false. A nonzero light
Shadow LOD bias affects all cascades. At zero, instanced shadows use the
light camera and ordinary meshes keep the existing level unless Shadow
camera LOD for ordinary meshes is checked. No change to exposure settings.

Isolated JDK 25 compilation including JmeLight and headless SdfGiSettingsSmoke
and SdfGiSceneSettingsSmoke passed. Engine DEV_HANDOFF.md records offscreen
forest, TestSDFGI, TestSDFGI2 and TestScene5 results including unresolved FPS
variance. Interactive verification awaits the user's SDK build.

## 2026-12-21 Expose the existing HDR exposure filter enable state

SDK master 99febb91c867 with engine dev_feature_opt_sdfgi 8a7c2e0957aa.
The user owns the SDK build. No SDK build, launch, packaging or installation.
No changes to the existing filter, FPP chain, defaults, options or scene files.

Scene Composer Post processing > Exposure > Enable reflects the existing
Exposure key. Missing means enabled as in EditorPostProcessing.create().
Explicit zero bypasses the filter. Automatic exposure chooses metering
versus compensation only when enabled. Changing modes preserves values.
Keep Global HDR / FPP on and Legacy reference off for the HDR chain.

Targeted JDK 25 compilation and isolated headless HistogramFilmPanelSmoke
passed. Loaded 21 TestGame Scenes/*.j3o files read-only and replayed the
exposure flags into an isolated panel. 17 had an enabled saved filter,
3 had no filter and only GreenwayForest explicitly set Exposure=0.
Enable and save that scene manually if desired. In an engine-only VT and
RayFlux replay the dark frame became readable with automatic Legacy metering
at 0 EV. See the paired engine handoff for details and remaining GI issues.

## 2026-12-20 Foliage receivers, material tools and legacy sky settings

Paired engine dev_feature_opt_sdfgi 10e6ead3759d and SDK master 1fd6c0becac2.
These extend a8e456113939 and be1519b1478a including optional sky matching.
New RayFlux configurations default to unified sky SH. Project snapshots
with sdfgi.enabled and no sdfgi.unifiedSkySH retain separate sky. Explicit
project and scene choices win. No user assets or VulkanDrv files changed.

Material Browser Open targets a project .j3m without assigning it. Ok and
double click still assign. Search properties filters all three material tabs.
The SDK checks Texture2D GiStaticLightmap and Float GiLightmapAtlasInset.
Direct and directional maps require their respective texture parameters.
Custom shaders must implement the atlas sampling. Terrain uses grid UV2
and a full-detail bake proxy. Wind uses the rest mesh for static lightmaps.

Custom RayFlux receivers use the typed ForwardSdfGi or DeferredSdfGi
switches and matching defines. The first eligible custom ID per deferred
batch uses the PBR-compatible half guide. Other IDs can fall back to full
sampling for invalid taps. Built-in receivers skip custom technique checks.
Ray tracing, probe updates and bounce algorithms were unchanged.

137 focused engine tests passed. The offscreen foliage card passed Vulkan
and OpenGL across Forward, Deferred and both tiled paths, with full vs half
within one RGB level and exact restoration. 24 OpenGL probe comparisons
passed. Standalone SDK checks covered search, mock OpenCookie on the EDT,
project and scene settings in English and Chinese, typed custom receivers
without the optional library, native terrain recomposition and undo/redo.
No SDK build or launch. Live editor verification remains with the SDK owner.

Local build/foliage-ab/compare.html covers 83e94bdb3 vs 10e6ead3759d.
Vulkan offscreen RTX 5080, TiledDeferredGPU, 1386 x 614, saved post effects.
Against the first baseline, TestSDFGI, TestSDFGI2 and TestScene5 matched
exactly at frames 60, 190 and 585 in both saved full mode and forced half
mode with unified sky on. Repeat captures are not bit deterministic. At 585
the baseline itself varied in the ship and courtyard. A separate courtyard
repeat differed by at most one level in 151 pixels.

After 2000 warmup frames and 4800 timed frames per run, room and ship FPS
went from 931.6 to 951.8 and 262.0 to 265.4. Courtyard went from 578.7 to
509.9, then 547.7 to 549.8 in reverse order. Combined 562.8 to 529.1 FPS
remains a 6 percent gap despite similar GPU medians (1.506 to 1.501 ms).
A two-process run and a run overlapping the vegetation test were excluded.
Windows presentation and the remaining CPU variance need separate P0 checks.

## 2026-12-20 RayFlux optional sky intensity matching

Engine dev_feature_opt_sdfgi a8e456113939 and SDK master be1519b1478a.
Enable environment light and unified sky SH in RayFlux, then select Match
legacy sky intensity (sdfgi.matchSkyIntensity, default false). The option
retains 25% of primary escape radiance in the joint SH projection. Normalized
receiver sky with the original visibility supplies 75% inside coverage.
Surface hits, emission, specular visibility and outside IBL keep their weights.
Disabled variants compile out both matching operations. A live mode change
invalidates history. Changes to the parent option's default in the working
tree were kept separate from these commits. VulkanDrv was untouched.

113 sdf and 11 receiver tests passed, plus OpenGL and Vulkan roof smoke.
Isolated SDK project and scene smoke passed for English and Chinese, including
the paired revisions. No SDK build or launch. Verify in the user-built editor.
The RayFlux-Matched-Sky.html local report compares Vulkan offscreen captures
with scene post effects. At frame 190 mean absolute RGB differences to separate
sky fell from 8.061 to 1.550 in TestSDFGI2 and 9.477 to 3.042 in TestScene5.
The TestSDFGI sky-only seam darkens relative to ordinary unified sky. Leave
matching off when smooth corners matter more. The disabled path matched 11/12
captures exactly. At frame 585 in the asynchronous courtyard 322 pixels varied
by one level. Eight disabled preprocessor comparisons matched. Six live test
segments gave median GPU render times of 1.561 ms off and 1.556 ms on in
the courtyard. P0 Windows presentation remains unmeasured.

## 2026-12-20 RayFlux unified sky SH

Engine dev_feature_opt_sdfgi e79129410466 with SDK master 547f8c7fd861.
Project Render or scene WorldSetting > RayFlux > Software Ray Tracing.
Enable environment light and Unified sky SH (sdfgi.unifiedSkySH, default false).
Scene overrides can force either value. A ready diffuse EnvironmentLight with
SH9 and a prefiltered cube supplies directional radiance for confirmed probe
misses. Probe RGB includes these rays and surface transport. Keep sky visibility
for reflections and use ordinary diffuse IBL outside coverage. Missing input
keeps separate sky. Live transitions invalidate probe history and cached
bounces on the next unfrozen update. VulkanDrv and LPV were untouched.

112 plugin sdf tests and OpenGL/Vulkan roof smoke passed. Reproduce with
gradlew :jme3-examples:sdfGiVulkanSmoke -PsdfgiRoof=true "-Psdfgi.unifiedSkySH=true".
Isolated project and scene settings smoke passed in English and Chinese.
No SDK build or launch. Manual editor verification remains with the SDK owner.

Vulkan offscreen, 1386 x 614, original scene exposure and tone mapping.
TestSDFGI.j3o (sky only and sun), TestSDFGI2.j3o and TestScene5.j3o (ship)
matched the pre-change build with the option off in 11/12 sampled frames.
The asynchronous courtyard differed in 147 pixels by at most 2 levels at
frame 585. Baseline repeats differed in 102 pixels. Synchronous far updates
matched at frames 60, 190 and 585. After on then off in the sky-only room,
frame 1800 differed by 0.420 RGB levels on average, max 4. With automatic
exposure and TAA disabled it matched at 930, 1300 and 1800. Do not reset
unrelated post effects. Inspect brighter ship shadows and courtyard tint
before considering a default change. GPU render median delta was -0.0041
to +0.0029 ms across the four runs. P0 Windows presentation remains unmeasured.
Local interactive review artifact RayFlux-Unified-SH.html has 19 comparisons.

## 2026-12-20 Scene Composer instance transforms

SDK master e3e02c834d29 with engine dev_feature_opt_sdfgi 0eb0b13ab61f.
Only SDK code changed. Composer drags arrive after the early physics flush.
Flush pending edits again before scene controls, and consume Minie's pending
world pose on a detached node for offline or static parented world-space
bodies. This avoids rewriting child offsets under rotation and nonuniform
scale. Simulated dynamic bodies still drive their spatials. Scaling a group
keeps each child's authored local scale and scales offsets about the pivot.

Targeted javac and native Minie InstanceBatchPhysicsSmoke and EditorPhysicsSmoke
passed, including INSTANCE and CLUSTERED edits, static preview, undo and redo.
An isolated 1,000-frame check regrouped Box and Box Copy Copy from the
ungrouped TestInstance1.j3o in memory. All three tool markers followed the
pivot, local transforms stayed unchanged through J3O reload and its first
logical update. No scene file was written. Existing saved drift is not
automatically reversed. Live mouse dragging remains to check after the
user's SDK build. No SDK build, installation or launch was performed.

## 2026-12-20 SDK material preview readback and viewer resume

SDK master dc589bddf8b8, compatible with engine dev_feature_opt_sdfgi
b8b79f821c4b and the following foliage revision 0eb0b13ab61f. No runtime
engine or VulkanDrv changes. The SDK thumbnail processor now reads its RGBA8
attachment as RGBA8 and converts to Swing ABGR without changing row order.
The shader graph preview copy binds the built-in fallback to an unassigned
texture mapped to the same node input. Explicit textures win. J3M preview
retains unrelated cached assets. Closed or superseded requests are skipped,
with cleanup after readback even on failure. Empty definition searches restore
the current choice instead of treating the assets directory as a definition.

Targeted javac and isolated MaterialReadbackSmoke passed on native Vulkan
and OpenGL with the real SDK processor, Swing icon delivery, resize, PBR,
cancellation and cache checks. Fragment output showed green fallback and
red explicit texture without writing to the source material. With project
assets and -Dpreview.definition=MatDefs/TestMatDef.j3md -Dpreview.expected=-1
both backends produced identical 100x100 white sphere PNGs. The original
Vulkan BGRA8 exception was reproduced. Testing only the RGBA fix first gave
a black sphere on Vulkan because the sampled ColorMap was unset. FlatLaf
definition search (window placed off desktop) and OpenGL preview DPI at
1/1.25/1.5/2 passed. The older DPI test bypassed SDK image readback.

Isolated Vulkan AWT TiledDeferredGPU with the fir tree and generated material
measured about 521 ms first reload and 1392 ms first preview render including
synchronization, then 1.2 and 6.1 ms warm. Presentation acknowledgments took
6-11 ms from showing the panel AFTER preview work. These are wall times,
not GPU timings or full editor close latencies. The multi-second blank
interval in the video was not reproduced in isolation. In-flight rendering
can still finish. No SDK build or launch. Pending full user-built SDK check
of editor close during cold preview, tab activation, render queue and AWT
first paint. Keep the P0 Windows presentation baseline separate.

## 2026-12-20 Properties divider follow-up

SDK master d68f6598bf1f, compatible with engine dev_feature_opt_sdfgi
955e2968340d and the subsequent b8b79f821c4b. No engine implementation change.
The previous layout test used a placeholder instead of the NetBeans property
sheet. Its description separator resized only the help area. When embedding
Model Detail the SDK now hides that area on this sheet using the public API,
leaving the continuous outer split with a centered visible grip. The native
property popup can restore the description. No preference is written by this
change. Divider position is retained across model card changes within the dock.

Targeted javac and isolated ModelDetailScrollSmoke using the actual NbSheet
and a populated PropertySheet. The old code failed with two dividers. The
updated test dispatched mouse events to the component under the grip, checked
live movement 190 pixels down and 250 up, model card restoration, and all
240 layout combinations at FlatLaf 100% and 150%. Both runs passed. No full
SDK build or launch, OS mouse automation or persistence across restarts.

## 2026-12-20 Properties live drags and Model Detail layout

SDK master 7a7264a2ea33 pairs with engine dev_feature_opt_sdfgi 955e2968340d.
No engine code change. Local Translation, Rotation and Scale drag previews
coalesce pending values on the scene queue. Release commits one undo step.
Esc, returning to the starting value and row removal cancel the preview.
Model Detail uses one width-tracked scroll area for title, selected tab,
actions and status in the lower Properties split. Bake/Regenerate UV2 and
Cancel stack when the row is too narrow. Long labels may still ellipsize.

Targeted javac and isolated diagnostics passed. TransformDragSmoke used
Swing events and an isolated SceneApplication queue on native offscreen
OpenGL and Vulkan. All three transforms changed pixels before release.
Checked coalescing, one edit and dirty event, undo/redo and cancellation.
The fixture bypasses SDK startup using Unsafe and reflective field setup,
which warn on JDK 27. TransformRowsSmoke and PhysicsPanelLayoutSmoke passed.
ModelDetailScrollSmoke exercised the actual split in a test TopComponent
at widths 220/280/380/640 and heights 96/120/250/460/800, all six tabs,
FlatLaf 100% and 150%. All 240 combinations passed including scrolling,
button reachability and tab sizing. No SDK build or launch. Full docked
interaction in a user-built SDK is still unverified.

## 2026-12-20 Physics preview and editor batching

SDK master 87614dde5371 pairs with engine dev_feature_opt_sdfgi 955e2968340d.
No engine code change. Scene Explorer and the viewport use the same action.
On the scene thread, prepareSceneBatch checks all groups without touching
the preview. First sceneRedo resets Play or Pause synchronously before
building any outputs. Undo and redo stop a restarted preview as well.
Cancel and rejected plans leave simulation intact. Unexpected runtime errors
after the reset do not resume the old simulation. Detached imports do not
reset editor physics.

Batch accepts static collisions and rejects dynamic and kinematic bodies.
Instance and ClusteredInstanceNode keep individual bodies. English and
Chinese warnings identify the object and failed check or an example
mismatching pair. Automatic instance searches still skip unmatched sources.

Isolated InstanceBatchPhysicsSmoke passed all three modes in Play and Pause,
including pose and velocity restoration, invalid later groups, collision
transfer, rejection messages, undo and redo. InstanceSceneEditSmoke,
InstanceEditingSmoke with Bullet, EditorPhysicsSmoke, InstanceImportSmoke
and OpenGL/Vulkan InstanceViewerSmoke passed. JVM direct buffer release
warnings persisted. No SDK build or launch. Actual popup layout and toolbar
interaction in the full editor remain unverified.

## 2026-12-20 Instance motion capture, inspector selection and RayFlux defaults

Engine dev_feature_opt_sdfgi 49cb877b04e3 pairs with SDK master efaef82a4c09.
Motion fix 158926f74e37 and list selection 2ded6c812c1d are included.

- TemporalScene skips non-drawn grouped sources and generated InstancedGeometry
  during CPU pose capture. GPU Scene still registers native packet history.
  Legacy draws without previous instance transforms do not supply velocity.
  Standalone misuse of UseInstancing still fails validation.
- Clicking Instance List rows publishes the actual source objects to the viewer
  and explorer. The active row leads Ctrl selections. Table refreshes suppress
  feedback and a scene change cancels pending row events.
- RayFlux near surface cards default off for new settings and absent keys.
  Existing explicit choices and CPU far cards are unchanged.

Reproduced the Box exception before the fix with TestInstance1.j3o on Vulkan.
Isolated offscreen runs using the SDK edits passed Instance, Clustered and
Batch with undo and redo on TiledDeferredGPU and Forward with temporal active.
The original boxes have controls and used the legacy instance path. Removing
controls in memory confirmed GPU Scene ownership for both instance modes.
The source asset was unchanged. The diagnostic JVM logged direct buffer
cleanup warnings. No long-run memory or motion quality measurement was made.

Engine tests passed for temporal, GPU Scene and instancing (61) and the SDF
plugin (106). Examples compiled. Targeted SDK javac and isolated
InstanceListSelectionSmoke, Vulkan InstanceViewerSmoke and English/Chinese
project and scene settings checks passed. The list event test and outline
pixel test ran separately. The user owns SDK builds. No SDK build or launch
was performed. Full editor focus and gizmo interaction remain unverified.

## 2026-12-20 Asset Browser model import time

Engine dev_feature_opt_sdfgi d4b367d89e6b pairs with SDK master 0b574feab614.
LodGenerator indexes exact positions and maintains collapse order with a stable
tie breaker. Isolated staged imports with source materials and UV2 or LOD work
on multicore machines can encode DDS alongside mesh preparation. Only the
detached sampler bindings go to the encoder. It stops before capture, physics,
publication or staging cleanup. Direct project conversion stays sequential.
No changes to import defaults, native codecs or texture quality.

Isolated Windows x64 conversion with separate fresh copies of dead_tree_trunk_4k
(101802 triangles and three 4K JPEGs) and the SDK render component measured
109.255 s before and 59.005 s after, one run each. Included UV2, five LODs,
SDF, surface bake and mesh collision. Excludes loading, dialogs, save/reload,
publication and thumbnails. Reloaded the J3Os and verified identical SHA-256
for the model and all three DDS files between runs. Without surface/physics,
90.850 s became 52.453 s. DDS encoding and xatlas remain expensive. Concurrent
work can increase peak memory. No historical release regression attribution.

Four engine LodGeneratorTest cases passed. Isolated ModelConversionSmoke,
InstanceImportSmoke, ExternalAssetImportSmoke and ModelTextureMappingSmoke
passed. The latter passed three consecutive runs including failure propagation
and cancellation after giving the standalone NetBeans interceptor a temp user
directory. Isolated render logs include unrelated missing NetBeans action
resources. Local logs are in engine build/tree-import. No full SDK build or
launch. Verify interactive drag-to-publish time in the user-built SDK.

## 2026-12-20 RayFlux local mesh fallback and SDK transform rows

Engine dev_feature_opt_sdfgi a65c4c589367 pairs with SDK master aa71d9abee82.
Use matching jme3-plugins code and shader resources. RayFlux uses Off or
Software Ray Tracing in project and scene settings. Existing sdfgi keys,
explicit overrides and the opt-in enable flag are preserved. New defaults
include spacing 2, finest cell 0.5, distance and visibility 128 with 64 to
128 propagation, GPU near, near cards, voxel visibility, async CPU far,
and one bounce with caching selected. Hardware tracing remains future work.

Near cards used to select only baked sources, leaving a Spawn-only scene
waiting for geometry. Local GPU near now uses supported rigid opaque meshes
where card coverage is absent. A mixed field tags baked hits for card sampling.
Fully baked scenes retain the compact field. No baked sources means dormant
CPU far updates without editing settings. Explicit streaming proxies with
near cards still require baked data. Mixed fields store extra mesh attributes.
No performance or full convergence comparison was run.

Offline examples compilation and 106 sdf tests passed. Isolated TestInstance1
with its saved settings went from no binding in lit and four debug modes to
four meshes and zero cards on Vulkan tiled deferred. OpenGL Forward also
bound all five views. TestSDFGI with an added mesh used 24 cards plus mesh
and returned to cards after removal. TestSDFGI2 exercised the baked path.
English and Chinese project/scene settings checks, render properties, scene
layout, scene preview and isolated AWT OpenGL/Vulkan preview checks passed.

The approved transform mockup is implemented for local Spatial properties.
Header toggles each row, arrows step, drag commits once on release, and the
clipboard accepts three numbers with optional brackets. Native editors remain
for unsupported rows. Isolated TransformRowsSmoke passed including narrow
layout, rotation and vector paste. Verify live selection and undo in the
user-built SDK. No SDK build or launch, project changes or scene writes.

## 2026-12-20 Scene-wide instancing and static Batch

Engine dev_feature_opt_sdfgi c6dacae3b9b6 pairs with SDK master a38b6b00ba39.
Tools / Instance on a single regular node scans its descendants by parent
and draw signature. A geometry scopes the search to matching geometry
siblings. Multi-select stays explicit. Matching whole subtrees take precedence.
One clustered configuration and one undo cover all groups. Singletons stay put.
Manual invalid selections are rejected before mutation. Automatic scans skip
ineligible branches. No cross-parent flattening. Scene trees show the original
source children under the new group and hide generated draw packets.
Batch now moves static rigid bodies onto transform-only nodes next to one
merged mesh. Move the group to move both. Dynamic and kinematic bodies still
require Instance. This supersedes the earlier blanket Batch control rejection.

Isolated tests passed for mixed signatures, single geometry, root and branch
scope, multi-part source hierarchies, undo/redo and ClusteredInstanceNode
settings. TestScene1 root grouped all three Gold bodies in both modes, kept
the scene loadable and restored the original objects on undo. TestInstance1
on disk had only the sky and lighting. A reproduction using three default
PBR boxes and SDK primitive static shapes verified 36 merged triangles,
three independent colliders with original positions, J3O reload and undo/redo.
InstanceSceneEditSmoke, InstanceEditingSmoke with native Bullet, generated
glTF InstanceImportSmoke and Vulkan/OpenGL InstanceViewerSmoke passed.
No full SDK build, live NetBeans menu walkthrough or installation. User owns
the SDK build. Transform property layout remains a mockup pending review.

## 2026-12-20 Import Model preview and instance editing

Engine dev_feature_opt_sdfgi c6dacae3b9b6 pairs with SDK master 766d15bda55b.
OffScenePanel reads the native RGBA8 attachment into a reusable Swing image
with sRGB writes. The old BGRA8 request failed in Vulkan. ImportPreview fits
the current skinned pose on a private clone so preview culling stays local.
SelectionHighlight keeps the single yellow outline and thickens all selected
outlines in green for two or more objects.
Instance and ClusteredInstanceNode retain independent rigid bodies and user
data. The shared instanced material copy drops its external J3M key so reload
keeps UseInstancing. Changes to the external J3M will not update this copy.
Mesh merge still rejects controls. Undo restores original materials and objects.

Isolated Windows tests passed on native Vulkan and OpenGL with Swing.
InstanceWizardSmoke exercised real Sackboy glTF, PBR, orbit, zoom, fit and
tear-down. InstanceViewerSmoke checked outline colors before and after
grouping, movement, removal and undo. InstanceEditingSmoke with native
Bullet verified mixed masses, absent body, differing user data and independent
motion after reload. InstanceSceneEditSmoke and InstanceImportSmoke passed
(including generated glTF). TestScene1 Gold and both copies retained their
three mass-5 bodies in both modes through in-memory J3O reload and undo.
Isolated JVM logs included direct buffer cleanup warnings. No full SDK
build or launch. User rebuilds core, scene composer and model importer.
The expandable local transform inspector is only a proposed layout.

## 2026-12-19 Normal texture import performance

Engine dev_feature_opt_sdfgi eb810da9cf22 pairs with SDK master b3d5bde6cd47.
Custom Toksvig mips use installed JNI BC3 with Squish fallback for CLI or
missing auto libraries. The existing native codec lock remains. Large levels
overlap the next reduction with encoding. Keep the JNV1 profile for old caches.
Cache hits reuse the source revision within a single registry lock.
Windows isolated synthetic seeded PNG runs (single samples, not full Bistro)
measured 1024 and 2048 normal conversions at 10.287 / 40.688 s before and
1.195 / 4.856 s after, with 6 / 15 ms warm hits after.
NormalVarianceSmoke passed on JNI and portable fallback. The loader warns
about 10 vs 11 levels on 515x513, with all 10 floor-halved levels readable.
ModelTextureMappingSmoke passed including corruption, source change and glTF
reload. NormalDdsConversionSmoke passed with VT in isolated headless mode
excluding NetBeans versioning and asset browser startup services.
No SDK build or launch. User rebuilds both texture tools and core modules.

## 2026-12-19 Model texture filtering

Engine dev_feature_opt_sdfgi eb810da9cf22 pairs with SDK master a68c23f8fede.
Convert to J3O defaults to Override texture filtering with trilinear minification
and bilinear magnification. Clear the override to retain source filters.
Reused J3O materials bypass this option. Reconvert old exports to apply it.
Isolated ModelConversionSmoke and ModelTextureMappingSmoke passed, including
nearest glTF + external PNG to embedded J3O with mipmaps, GLB normal texture
round trips for all presets, source preservation and batch dialog checks.
No SDK build, launch or Bistro visual test.

## 2026-12-19 Model normal variance import

Engine dev_feature_opt_sdfgi eb810da9cf22 pairs with SDK master a8b561eec8f3.
Convert to J3O now exposes Normal variance mipmaps (Toksvig) under Import materials,
enabled by default for eligible NormalMap bindings. Packed alpha is preserved.
SDK extraction handles unkeyed embedded glTF images. PNG/JPEG detection includes
NormalDX and NormalGL and supports manual override.
Isolated ModelConversionSmoke, ModelTextureMappingSmoke (including GLB normal
DDS and J3O reload), NormalVarianceSmoke and headless PNG/JPEG dialog checks
passed. SDK build and launch belong to the user. Bistro still needs visual verification.

## 2026-12-19 Viewport Ctrl selection and clustered instance naming

Engine dev_feature_opt_sdfgi eb810da9cf22 pairs with SDK master a23101ddb855.
This SDK-only follow-up supersedes the clustered option label below.

- In the 3DViewer hold Ctrl and click a scene object to add it or toggle it
  off. Ctrl-click on empty space keeps the selection. A plain click replaces
  it. Ctrl-click picks through transform handles and skips double-click
  framing. Instance selections still require compatible sources in one group.
- The viewer had filtered out Ctrl itself and dropped the AWT mouse modifier.
  Each press now carries its own position and Ctrl state through input
  dispatch, including when focus arrives after Ctrl. Selection compares the
  source Spatial by identity and updates before the next queued click.
- Tools / Instance, Convert to J3O and the legacy Import Model wizard display
  ClusteredInstanceNode in English and Chinese. New clustered groups use the
  same name. The engine class remains ClusteredInstancedNode. Existing assets,
  leaf capacity and CPU culling behavior are unchanged.

Targeted javac checks passed on Windows. ViewportSelectionSmoke fed eight
clicks through AWT and InputManager in one frame with three same-name spheres.
It checked the camera click callback, picking and selection logic, including
Ctrl before focus, deselection and ordinary replacement. InstanceEditingSmoke
and the isolated OpenGL/AWT InstanceWizardSmoke passed, including the shared
label and cluster controls. The separate SdkEditorSmoke width assertion failed
both before and after this change. A diagnostic copy laying out the parent
panel before its fields passed the width and shortcut checks. No inspector
layout or SdkEditorSmoke changes were made.

The user owns SDK builds. No full SDK build or launch was performed. In the
next interactive SDK run check viewport outlines and Scene Explorer selection
together while toggling objects across focus changes and inspect the Convert
to J3O dropdown.

## 2026-12-19 Scene instancing and Import Model preview

Engine dev_feature_opt_sdfgi eb810da9cf22 pairs with SDK master b6da918c554c.
The implementation is SDK-only. It uses the existing InstancedNode and
ClusteredInstancedNode, renderer and material definitions.

- In a writable scene use Ctrl-click to toggle selection in the viewport or
  Scene Explorer. Use W/E/R for translation, rotation and scale with the
  active object's pivot. Selected descendants follow their selected ancestor.
  A right click on a multi-selection exposes Batch and Instance. In the
  explorer these entries are under Tools. Right drag still navigates.
- Batch combines compatible static geometry. Instance matches sibling groups
  by mesh streams, material state, LOD and shadows. Keep unmatched pieces in
  place. Choose ordinary or HISM. HISM defaults to 32 per leaf (4 to 1024)
  and CPU culling on. Rebuild Tree invalidates the derived CPU tree until the
  next CPU culling pass. GPU Scene uses its own per-instance culling.
- Click a source to edit one instance, or select the group in the tree.
  Ctrl-select matching sources in the same owner. Shift-drag a W handle for
  one copy per source. Delete removes selected sources. The Properties
  Instance List edits local translation, rotation in degrees and scale.
  Add copies the chosen or first row at its current transform. After removing
  all instances the template survives only in the current editing session.
  Group nonuniform scaling projects onto each local TRS basis without shear.
- FBX and glTF conversion and the legacy Import Model destination page share
  opt-in instancing, off by default. The detached export copy skips dynamic
  models and incompatible sources. Conversion serializes before replacement.
  Local moves have a backup-based fallback. Virtual file stream replacement
  is non-atomic. The legacy preview loads on a worker. Drag left to orbit,
  use the wheel to zoom and Fit to reframe at the current angle. Key light,
  ambient light and the PBR environment live on the preview root.

Verified by targeted javac and standalone tools/tests programs on Windows.
InstanceSceneEditSmoke and InstanceEditingSmoke covered picking, merge,
shuffled selections, nested transforms, duplicate drag, cancellation, undo,
deletion, J3O reload and HISM settings. InstanceImportSmoke covered an
embedded two-node glTF and two copies of Brown Ammo Box.fbx through export
and J3O reload in all three modes. The FBX fixture lacked its texture and
used neutral materials. Collision, SDF and surface baking were off for this test.
InstanceViewerSmoke and InstanceWizardSmoke passed AWT and native OpenGL 4.3
readback on RTX 5080, including instance deletion/undo, CPU tree rebuild,
wizard settings, Lighting/PBR shading, camera input, Fit and preview cleanup.
No SDK build, install or launch. Next verify NetBeans focus and menu routing,
live property edits, full wizard file copying and Vulkan during user testing.

## 2026-12-19 Existing DDS normal conversion and VT

Engine dev_feature_opt_sdfgi eb810da9cf22 pairs with SDK master a898c48731d0.
Select one or more SDK DXT5 normal DDS files in Asset Browser or Project Assets.
Convert to Toksvig / Normal Variance Mipmaps checks open 3D, material, image
and scene editors and model previews. Close them and choose Check again.
Cancel before confirmation writes nothing. No forced editor closure.
Worker preserves BC3 level zero, skips occupied alpha and already tagged chains,
updates managed hashes and replaces existing .dds.vt using project settings.
Publication and recovery are per file. No new VT for loose unpaged DDS.
VT catalog, coarse preview and material variants now retain JNV1 semantics.

Isolated javac and NormalDdsConversionSmoke passed with synthetic viewer lists,
multi-selection, logical key resolution, pack preview, alpha rejection, repeat
conversion and a failed VT build preserving old files. SDK build and interactive
window checks remain with the user. No production assets converted.

## 2026-12-19 Temporal stability and specular filtering

Engine dev_feature_opt_sdfgi e5f8421719b6 pairs with SDK master 16452e484b71.
Refresh engine classes and shader resources together. SDK build stays with the user.

FPP TAA HDR weighting defaults on. Directional Source Angle (full degrees) and
local Source Radius (world units) default to zero. Reimport models to generate
JNV1 BC3 for opaque NormalMap-only PNG/JPEG bindings. Standalone imports detect
normals per file and offer Normal variance (Toksvig). Packed alpha keeps the
ordinary mip chain. Older DDS assets remain usable without variance.
Isolated Java checks PostAntiAliasingSmoke and NormalVarianceSmoke passed.
No SDK build, launch or production model conversion performed. Check batch
import and the user's Windows viewport after rebuilding with the paired engine.

## 2026-12-19 SSGI resolution and denoising

SDK master f59764c39445 pairs with engine dev_feature_opt_sdfgi d49bb268b790.
Update engine Java and shader resources together, including ForwardDiffuse.
Half resolution defaults on for diffuse GI and deferred SSR. Forward SSR
stays in the material. Diffuse denoise passes now accept 0..8, default 1.
The Forward diffuse path also uses the temporal switch. Targeted panel
compilation and headless Swing settings test passed with eight passes and
half resolution off then restored. Engine offscreen GL and Vulkan tested.
No SDK build, launch or live scene save test. User owns SDK builds.

## 2026-12-19 Deferred SSGI history switches

SDK master b338448bcfdc pairs with engine dev_feature_opt_sdfgi 310c6b9747e9.
Temporal diffuse and Temporal reflections default on for single-batch
deferred. Explicit saved panel values override defaults. Both are independent
of Hi-Z. Compute is automatic on supported devices. The SDK panel sources
compiled in isolation and a headless defaults test passed. User builds SDK.
No SDK build or launch.

## 2026-12-19 Screen lighting controls

Pair SDK master 185bec2ec9b7 with engine dev_feature_opt_sdfgi 30e6a9c3e10b.
No SDK build, install or launch. User owns SDK builds.

- Modern FPP SSGI needs Diffuse GI or Specular GI enabled. Deferred
  diffuse denoise 0..3 defaults to 1. Intensity accepts nonnegative
  float values above 4. Feedback is still bounded. Temporal reflections
  default off, for single-batch deferred SSR. Forward uses previous
  scene data and does not use these deferred reconstruction options.
- Screen Space Shadow still requires participating lights and receivers.
  Forward uses separate depth history only when SSGI is unavailable.
- Targeted source compile and isolated headless panel readback passed
  with intensity 8, denoise 3 and temporal enabled. No live editor test.
  Engine GL/Vulkan tests cover Forward, fallback and tiled rendering.
  TestSDFGI.j3o had both SSGI lobes off. Its saved directional light
  opted into contacts. Independent Vulkan toggles showed visible changes.

## 2026-12-19 Screen Space Shadow and optional SSR Hi-Z

Pair local SDK master 23151f0a92c7 with engine dev_feature_opt_sdfgi
59d50ce05606 and matching shaders. No SDK build or launch. User builds SDK.

- Modern FPP → Screen Space Shadow and light → Shadows → Contact Shadows
  both default off. Directional, point and spot lights, perspective deferred
  receivers. Ray length 0.5, thickness 0.1, strength 1, 12 steps by default.
  FPP → SSGI → Hi-Z acceleration is optional for SSR. Default off based
  on the small scene benchmark recorded in the engine handoff.
- Targeted compile, standalone EDT panel and light property checks,
  native AWT/OpenGL probe display smoke and engine binary roundtrips
  passed. Next verify interactive scene save and reopen in user-built SDK.

## 2026-12-19 SSGI in FPP

Pair local SDK master 4443af7b0450 with engine dev_feature_opt_sdfgi
ad43b18a1a66 including matching materials and shaders. User builds SDK.
No SDK build, installation, launch or asset edits.

- Modern FPP → SSGI defaults off. Both lobes default on. Clear Diffuse GI
  to use only SSR. Scene options persist with WorldSettings. Use perspective
  deferred opaque Lighting or PBR, one sample. Forward bypasses the effect.
- Targeted javac, isolated EDT option restore and defaults, and standalone
  native AWT/OpenGL ProbeDisplaySmoke with SSGI in the chain passed.
  Engine smoke checked separate lobe response and Vulkan TestLPV replay.
  Check scene save/reopen and motion in the user-built SDK next.

## 2026-12-19 Baked probe residency in SceneComposer

Pair local SDK master 6b1a994e7dbb with engine dev_feature_opt_sdfgi
49399147a2f2. Use matching engine classes and ProbeSampling.glsllib.
The user builds the SDK. No SDK build, export, launch, install, SDFGI,
VulkanDrv, saved project or bake changes.

- WorldSetting → GI streaming → Probe mode. Full Resolution uses the
  original baked grid and is the default, including old untagged scenes
  except those with zero fine budget. Keep the GI/Streaming files.
  Coarse Only uses the embedded fallback. Streaming enables independent
  fine load/unload radii, transition distance, transition seconds and
  fine sample budget. Atlas budget applies to all modes. Apply, then
  save the scene to persist. Changing modes rebuilds the pool. Missing
  bricks or insufficient space may cause coarse fallback. TestLPV used
  one full page with 3375 samples and 128 MiB atlas in engine replay.
- Isolated javac of the changed panel, preview and two test classes passed.
  Standalone Swing validation and native AWT/OpenGL ProbeDisplaySmoke passed
  with 64/512/181/64/512 markers. Updated the stale reflection signature
  and assertions for existing light-blue coarse and green fine markers.
  Engine tests covered serialized settings and GL/Vulkan rendering.
  GiInspectorBakeCheck compiled only. Full IDE interactions remain to be
  checked on the user's build. See engine handoff for measurements.

## 2026-12-19 Optional cached SDFGI bounces

Pair SDK master b0410498a97e with engine dev_feature_opt_sdfgi
41765e452b3f. Refresh engine classes and shaders together. The user
owns SDK builds. No SDK build, export, install or launch here.

- Project Render and scene WorldSetting SDFGI expose Cached bounces
  (sdfgi.cachedBounces), default off. Enable the scene override and
  value or inherit the project setting. Apply and wait for updated
  probe batches to propagate. In this mode count 0 uses two hits,
  2-4 set the limit, one hit or zero strength bypasses caching. Turn
  the value off and Apply to release cache resources and resume traced
  continuations. Independent engine sky and occlusion fixes apply in
  both modes.
- Isolated javac plus English and Chinese headless project/scene
  Swing smoke passed. On the engine's isolated TestSDFGI2 test,
  off/on/off restored identical raw RGB after convergence. No changes
  to scene assets or unrelated project settings. See engine handoff
  for measurements and the pending small-spacing motion investigation.

## 2026-12-19 SDFGI linked spacing in project and scene controls

Pair the SDK master implementation containing this entry with engine
dev_feature_opt_sdfgi 84335484d823. SDK baseline 1c65d00f6b5b. The
engine settings class and shader resources must be refreshed together.
The user owns SDK builds. No SDK build, packaging, install or launch.

- Project Render and scene WorldSetting SDFGI expose the same optional
  8 cells per probe switch, sdfgi.linkProbeSpacing. Default off. When
  enabled, edit Finest cell size (0 uses 0.125). Show eight times that
  value as read-only horizontal spacing, disable the manual spacing
  override and the two distance dialogs, and suspend shared voxelization.
  Switching off restores the stored manual interval and sharing request.
  Scene overrides still merge with project defaults. The occlusion tip
  explains that disabling bounced-light weights keeps sky masking.
- Targeted javac of the two field panels and isolated headless EDT tests
  SdfGiSettingsSmoke and SdfGiSceneSettingsSmoke passed. No scene or
  asset edits. The engine handoff records offscreen room and Sponza
  results. After the user's SDK build, check the toggle, inheritance,
  save/reopen and manual restoration in the running editor.

## 2026-12-18 SDFGI preview sources, field levels and settings help

Pair the SDK master implementation containing this entry with engine
dev_feature_opt_sdfgi 1ff440817f5f. Update the engine classes and shader
resources together. The user builds the SDK. No SDK build, launch or
installation was performed.

- Project Render and WorldSetting SDFGI controls have English and Chinese
  names and wrapped explanations on both the label and the value. Scene
  overrides also explain inheritance. The storage keys are unchanged.
  Fine cascade coverage sets the first horizontal radius. GI range sets
  the final horizontal width. Both match spacing and distance pitch.
  Editing spacing alone preserves a manual pitch. At spacing 1 with
  three probe cascades these distances are 8 and 64. Intensity scales
  bounce light independently of sky occlusion until zero disables GI.
- Visualize → SDFGI → GPU distance field cascades shows actual distance
  hits in cyan (fine) and amber (second GPU grid). It excludes the CPU
  far field. Probe cascades visualizes a different set of grids.
  Mesh albedo, normals, emission and the continuous mesh surface temporarily
  request the mesh source. The separate card surface requests baked cards.
  Source changes can rebuild history and resume frozen updates to allow
  card uploads. Choose Use scene / project settings to restore the
  latest configuration and drop the diagnostic material. No debug pass
  remains in normal lighting. The four-record smoothing is preview only.
- Targeted Java compilation and isolated SdfGiSettingsSmoke and
  SdfGiSceneSettingsSmoke passed in en and zh-CN, including sparse
  overrides, undo and persistence. Native SdfGiPreviewSmoke passed on
  OpenGL/AWT and Vulkan/AWT. In TestSDFGI2.j3o the two grid colors were
  visible at 0.125 pitch. Mesh surface, albedo and normal views resolved.
  The emission view was black as expected for the inspected materials.
  Gray-blue missing card hits are still possible. The local engine
  build/sdfgi-scroll/SDFGI-contrast.html compares the sources and coverage.
  Next check complete user-built SDK interaction and window performance.

## 2026-12-18 SDFGI surface view, independent grids and GI controls

Pair the SDK implementation containing this entry with engine
dev_feature_opt_sdfgi at 4a17c365a28d. Update the engine classes and
resources together before the user builds the SDK. No SDK build, packaging
or launch, and no edits to user projects.

- Project Properties → Render → SDFGI and WorldSetting → SDFGI now expose
  64/128 distance and visibility grids, independent half propagation,
  distance limit (6 by default, 0 for full), occlusion weighting, sky,
  bounce count and feedback, probe bias, Y scale and timing controls.
  Coverage buttons edit spacing and cell pitch, without persisting aliases.
  Shared voxelization requires 64 visibility and unit Y scale. The full
  grid and multi-hit options can be expensive. Convergence controls
  history decay. Light update frames target one probe sweep in 1–16
  frames subject to GPU throttling. Restore 0 for the previous budgets.
- Visualize → SDFGI → GPU distance surface (albedo) traces the two live
  near fields while selected. The SDK material projects to a surface,
  filters four mesh records using plane and normal agreement or resolves
  a card hit. Switch to GPU mesh albedo to inspect raw cells with near
  cards off, or restore Use scene / project settings to remove the pass.
  Blurred edges and sparse triangle colors in the view remain approximate.
- Isolated SdfGiSettingsSmoke and SdfGiSceneSettingsSmoke passed in default
  and zh-CN locales with project and sparse J3O round trips. Native AWT
  SdfGiPreviewSmoke passed on OpenGL and Vulkan, including surface view,
  mode changes and a synthetic emission texture. TestSDFGI2 has black
  emissive factors and no emission maps on 103 inspected geometries.
  Next visually check the complete user-built SDK and other materials.

## 2026-12-17 SDFGI distance-field controls and near-field inspection

Use this SDK change on master (based on `337e7f18ffce`) with engine
`dev_feature_opt_sdfgi` at `2bd4ae88fdc8`, including the Cells, Voxelize,
Distance and Update resources. The user owns SDK builds. No SDK build or
launch was performed.

Project Properties → Render → SDFGI and WorldSetting → SDFGI both expose
Min cell size (`sdfgi.minCellSize`, 0 for automatic sizing) and GPU grid size
(`sdfgi.gpuGridSize`, 64 or 128 per axis, default 64). CPU grids stay at 64.
Active shared voxelization locks both controls to its fixed layout and retains
the requested values. Clear a scene override and apply to inherit that value
again. Save the J3O to keep checked overrides. Try spacing 1, 128 and 0.125
with GPU near field and Voxel visibility enabled, Near surface cards and
Shared voxelization disabled in the small room. No rebake for these changes.

Visualize → SDFGI separates Visibility cells (8) from GPU near field
distance cells (9). With GPU near field on and Near surface cards off,
modes 10–12 display mesh albedo, encoded world normals and compressed
emission. They read the live GPU distance rings and triangle records.
The viewer reports unavailable settings without changing the project.
Restore Use scene / project settings to leave diagnostics.

Independent Java 25 SdfGiSettingsSmoke and SdfGiSceneSettingsSmoke passed
with en-US and zh-CN settings, including project file round trips,
conditional controls, J3O persistence and undo/redo. SdfGiPreviewSmoke ran
on OpenGL 4.3 AWT and Vulkan AWT at 1600×900, using a generated box.
Checked both 64 and 128, shared fallback to 64, menu dispatch, distance
overlays, mesh attributes and restoration. Full IDE interaction remains
untested. The paired engine handoff records separate scene replays,
performance and remaining shadow issues.

## 2026-12-17 Scene Detail grouping and SDFGI preview resources

Local implementation pair: SDK `master` at `b00c46ba7d2d` and engine
`dev_feature_opt_sdfgi` at `e5136f9a68ff`. No push. The user owns SDK
builds. Use the paired engine classes and resources together. The compute
material now includes the ProbeHistory buffer and requires its matching shader.

Scene Detail groups GI streaming, SDFGI and Terrain surface under WorldSetting.
Post processing contains nine indented sections. Nested frames use the theme's
border color. Collapsing a parent preserves its children and field values for
the current panel. Fold state is UI-only. WorldSetting and Post processing
start open with their child groups collapsed. No scene format change.

Isolated Java 25 checks passed for SceneDetailLayoutSmoke (FlatDarkLaf,
FlatLightLaf and Metal at widths 252, 310 and 440), Histogram Film post controls
and SDFGI scene settings. No SDK build, installation or IDE launch. Full docked
IDE interaction and live preview with the updated engine remain to be verified
after the user's build. Preserved unrelated nbproject/project.properties and
Textures/ changes. The engine handoff records rendering and timing results.

## 2026-12-16 Scene-level SDFGI overrides and preview

Local implementation pair: SDK `master` at `4ddc7a98c211` and engine
`dev_feature_opt_sdfgi` at `cf94eaa6c0df`. These commits have not been
pushed. The user owns SDK builds. Refresh the local engine export when
building the SDK because this panel uses new WorldSettings and SDFGI APIs.

- SceneComposer > World Settings / SDFGI can override any of the 20
  project values individually. Check a row, edit the value, Apply, then
  Ctrl+S to persist it on the scene. Clear the row and Apply to inherit.
  Inherit all, undo and redo are supported. Visualize > SDFGI > Use scene /
  project settings restores the merged preview. Project edits affect
  inherited values. See docs/SDFGI.md for the recommended starting preset.
- Isolated Java 25 checks passed: SDFGI_SCENE_SETTINGS_PASS,
  SDFGI_SCENE_PREVIEW_PASS and SDFGI_SETTINGS_PASS. Covered inheritance,
  project changes, overrides, undo/redo, enabled state and J3O round trips.
  SDFGI_PREVIEW_OPENGL_AWT_PASS used the real preview bridge with a test
  box in an isolated 1600x900 offscreen OpenGL/AWT context. Changing the
  spacing, disabling and re-enabling the scene changed and restored the
  expected preview. The SDK was neither built nor launched.
- The matching engine keeps the independent near grid finer and preserves
  voxel visibility during the distance-moment sweep. Grid layout changes
  still require convergence. The two TestSDFGI scenes were checked in
  standalone engine replays. Fast-motion brightness lag and a bright seam
  in the lit room remain. See the engine handoff for timings and limits.
- Next: verify the panel and scene switching in the user's full SDK build.
  Existing local nbproject/project.properties and Textures/ changes were
  left untouched.

## 2026-12-16 Fork branches and SDFGI setup

Use `lm165678/jmesdk` branch `master` together with `lm165678/jmonkeyengine`
branch `dev_feature_opt_sdfgi`. The compatible implementation pair remains
SDK `ee9646fa9b8f` and engine `56e349b36065`. The SDK build metadata is
tracked separately at revision 2953. The root DDS is a diagnostic copy
identical to the tracked terrain template and remains local.

See `docs/SDFGI.md` for the ten recommended project settings, the Java
switch and Forward probe views. Both guides agree on the preset. The Java
examples compiled against the engine, and an isolated settings check passed
for loading, switching and restoring. No SDK build or launch in this pass.

## 2026-12-16 Forward SDFGI markers and shared voxelization

Local SDK `ee9646fa9b8f` on `master` pairs with engine `56e349b36065` on
`dev_feature_opt_sdfgi`. The user owns SDK builds.
Use `build-local-engine-sdk.bat` for the next build to refresh the engine
export. Reusing the earlier engine plugin misses the new settings API.

- Render → SDFGI stores `sdfgi.sharedVoxelization` (default false). GPU near
  field and voxel visibility enable the control. The requested value survives
  disabling prerequisites. Near surface cards remain independent. Independent
  passes were faster in the single-axis crossing test on TestSDFGI2.
- Lit → Visualize → SDFGI positions, irradiance and moment spheres now work
  in Forward as well as deferred. Wait for the moment view to populate under
  the probe budget. Restore Use project settings to leave the override.
- Isolated settings round trip and OpenGL and Vulkan 1600x900 AWT checks
  passed with the new engine. No IDE launch. See engine `docs/SDFGI.md`
  for real scene results, remaining seam and return-motion limitations,
  perf baselines and opt-in comparison steps. Keep build metadata and the
  untracked terrain texture separate from this work.

## 2026-12-16 Remove duplicate project Render registrations

SDK `f478a23c43b2` uses the same engine API as SDK `c8238c22a6d7`
and engine `15f6e46d69bd`. The current local export identifies the following
engine documentation revision `db409689cdba`.

- The old core module JAR and generated layer still registered PSO, Vt
  and Render under Build. The next SDK build invalidates the core module
  classes and layer once. Reprocessing all providers retains Build > Assets
  and the single top-level Render group. No user profile reset is needed.
- An isolated Ant fixture with the old layer and NetBeans annotation processor
  reproduced the three obsolete entries, passed the migration and preserved
  the clean result on a second incremental pass. RenderPropertiesSmoke now
  accepts the path to jme3-core/build/classes/META-INF/generated-layer.xml.
  It rejected the stale layer and passed in English and Chinese on the new one.
- No SDK build or launch. Check the real Project Properties dialog after the
  next user build. Concurrent SharedVoxelization edits require a fresh engine
  export. Isolated javac found two missing methods with the existing plugin
  JAR and passed with the corresponding local SDFGISettings source.

## 2026-12-16 SDFGI project controls and Viewer

Use SDK `c8238c22a6d7` with engine `15f6e46d69bd` from
`dev_feature_opt_sdfgi`. This local pair has not been pushed. It includes
the previous Forward preview change in `6e5929c18bd0` and the Render
customizer organization in `a481f3957ac0`. Keep the animation editor work
below and any unrelated local build counter or texture changes.

- Render → SDFGI selects GPU near distances, near cards, CPU far + cards,
  async far updates, voxel visibility and SDF contact shadows. CPU levels keep
  baked cards. Defaults preserve the previously selected CPU and moment path.
  See engine `docs/SDFGI.md` for all modes and fallback conditions.
- In the Lit Viewer use Visualize → SDFGI → Voxel cells to inspect actual
  occupied cells, including in Forward. Visibility visualizes the active
  estimator. Probe sphere overlays still require Deferred. Choose Use project
  settings to restore the saved mode. The game and Viewer use the same settings.
- Isolated javac and SdfGiSettingsSmoke passed. SdfGiPreviewSmoke passed
  in GL and Vulkan 1600x900 AWT contexts, including Forward cells, settings
  reload, hidden tabs, streamed proxy fallback and detach. No SDK build,
  packaging, installation or launch. Full NetBeans UI, display transfer
  precision and end-to-end project reload still need testing after a user build.
  The example HDR capture does not change the Viewer output format.

## 2026-12-16 Animation preview and project Render pages

SDK `b47af76128f9` includes the Render pages in `a481f3957ac0`. The engine
checkout was on `dev_feature_opt_sdfgi` (through `9be384ef1c37`) with
concurrent SDFGI work. Checks used existing local classes and native libraries.
Neither change requires a driver edit. No engine sources changed for this work.

- Standalone editor viewports target their own panel on OpenGL and Vulkan.
  Normal AWT reparenting, EDT repaint and explicit dock visibility keep the
  preview inside the active document when switching between animation, IK
  and code. Hidden documents keep their loaded scene and pause updates.
- Run `tools/verify-animation-editor.ps1 -SkipConversion -RigScreen -RigRenderer Vulkan -AssetRoot <assets> -Model Models/FuturisticRobot/Crouch_Idle.j3o`
  on an interactive desktop. Use `OpenGL` for the other backend, or `-Rig`
  instead of `-RigScreen` for offscreen checks. Both backends passed visible
  checks for Idle and Crouch_Idle, IK handles and three round trips to a
  mock code tab per model. A separate two-preview window confirmed both
  clips keep moving after switching back. Graph, layers, IK save/reload
  and the OpenGL preview suite also passed.
- Project Properties now lists Render between Sources and Libraries.
  Register additional rendering pages in `RenderPropertiesProvider.Page`.
  DepthPrePass and SDFGI merge their edits into Render/project.properties.
  The NetBeans registration check, RenderPropertiesSmoke, VtPoolPanelSmoke,
  SdfGiSettingsSmoke and isolated English and Chinese panel checks passed.
- No SDK export, build or launch. After the user's next SDK build, confirm
  actual IDE tab switching and the four Render pages in Project Properties.

## 2026-12-15 Merged development baseline

Use SDK `506132bc7b6b` with engine `0bd52303dd58` on `master`. Start new
branches from the updated master of each fork. Earlier pairs below refer
to the features before integration.

- The SDK combines the local SDFGI controls and preview with shared FBX
  rigs, Foot IK, character physics and VT controls from `d576406cf5f0`.
  SceneApplication closes the SDFGI preview and resets physics on the
  render thread before stopping the fake application.
- A targeted javac check of 25 sources passed. Standalone checks passed
  for SDFGI settings, VT project controls and persistence, AWT/OpenGL
  SDFGI preview and editor physics including character modes. The paired
  engine passed 174 selected tests plus OpenGL and Vulkan SDFGI room and
  terrain checks.
- No SDK export, build, installation or launch. Refresh the engine before
  the user builds the SDK. Keep the matching Minie patches for editor and
  game. Check project Apply, viewer shutdown and Vulkan presentation in
  the IDE next. External TestGame assets are separate from these forks.

## 2026-12-15 SDFGI project controls and 3DViewer

Pair SDK `2407e727a75d` with engine `9b82a6deab42` on
`dev_feature_sdfgi`. See `docs/SDFGI.md` in both repositories.

- Java SE Project Properties → Build → Render edits 13 `sdfgi.*` options in
  the asset root's Render/project.properties. Defaults are off and full
  resolution, spacing 1, three cascades and 256 probes with 64 rays per
  update. Apply refreshes the current project's viewer asynchronously.
  The game reads the file on startup through the jme3-plugins provider.
  For external proxies enter the relative index key and ship all chunks.
  Proxy export is an offline engine API. Empty keys keep embedded bakes.
- Use Deferred and Lit, then Visualize → SDFGI. Temporary lighting, seven
  diagnostic modes, freeze and reset use a single SDFGIAppState on the
  loaded root and main view. The default follows the project. Viewer-only
  controls do not write J3O or properties. Hidden views keep their grid.
  Forward or a diagnostic material pauses GI. A final close removes the
  state before releasing the Vulkan device. Baked GI can take precedence.
- Targeted javac and standalone SdfGiSettingsSmoke passed field edits,
  invalid values, defaults and asset-manager reload. SdfGiPreviewSmoke
  passed real AWT/OpenGL 4.3 on RTX 5080, 320×240 offscreen, with a baked
  box, seven modes, distinct frozen sphere images, half-resolution request,
  pause, restoration and removal. Replacing the embedded bakes with one
  streamed proxy reported one active placement and zero load failures.
  The final engine settings, template and offscreen AWT checks passed
  again after changing the default spacing to 1 and adding GPU feedback.
  Use a short writable temporary path on Windows. The final run used the
  pre-extracted natives and omitted the optional SaferAllocator after its
  native load failed locally.
- Headless startup of a subclass of the SDK BasicGameProject.zip Main with
  matching standalone engine JARs found SDFGI before simpleInitApp body
  completion. Checked missing settings, directory and JAR assets, and both
  plugin orders with VT enabled. Keep both service entries in custom fat
  JARs. The SDK and project libraries already distribute independent JARs.
- No SDK export, build, launch or installation. In-IDE project Apply/OK,
  Vulkan editor presentation, large project interaction and timing remain
  unverified. These checks do not measure displayed FPS.

## 2026-12-15 Character implementation pair

Use engine d23d745383a8 (dev_opt_12_15) with SDK ec345e7d05a1 (master).

## 2026-12-15 Shared FBX rigs, legacy foot placement and character collision

Refresh the engine before the user builds the SDK. No SDK product build or launch.
The SDK groups FBX skins by source bone identity and preserves per-mesh inverse
bindings. Existing J3O files stay split. The engine mirrors legacy ground chains
only across matching animated skins. Use + Foot IK to author the full set.
See SDK docs/ANIMATION_RIG_IK.md for Enabled, Simulate Physics, Capsule bottom Y
and Max Penetration Depth. Both editor and game need the patched Minie classes.
An initial incline check adapts the fitted capsule tolerance at activation only.

Windows checks passed 27 engine tests, native ufbx shared/independent skeleton
and J3O round trips, AWT/OpenGL rig and physics previews, collision-only dynamic
contact, mode switching, reset and capsule offsets. On a private TestIK scene
copy, collision-only drift was zero over 600 frames. Simulated slope drift
stopped after settling. The sampled Idle soles were within 2 mm at the saved
pose. Place the root close to the floor. IK cannot correct arbitrary height.
External TestGame assets were unchanged. Full IDE interaction remains untested.

## 2026-12-15 Compatible engine and SDK revisions

Use engine `1e0db10c04b4` on `dev_opt_12_15` with SDK `a881542d28be` on
`master` for Foot IK, character import, the VT pool settings and profiling.
These are the implementation commits for the entries below. Later handoff
commits only record the pair. On another machine, select the engine branch
before refreshing the local engine export and building the SDK. The user
owns both steps. The TestGame assets and backups are outside these forks.

## 2026-12-15 Character import and legacy Paladin repair

SDK working tree based on `3a1771a85960` with the matching engine working
tree based on `15c188672aff`. See [the Rig / IK guide](docs/ANIMATION_RIG_IK.md).

- Generate collision > Mesh / automatic character defaults to One root
  CharacterControl. Clear this option for separate skinned actors. Static
  body splitting is independent. Preserve authored physics and skip adding
  a parent controller if a child already has a physics owner.
- The converter fits a Minie MultiSphere capsule from posed skinned vertices
  in owner space. Its bottom follows the bind foot pivot. New controls start
  disabled so transforms stay editable before Play. Enable explicitly in
  CharacterControl properties or after registering the game physics space.
  The Physics panel preserves the imported capsule's bottom and scale.
- No additional checkbox is needed for FBX unit conversion with the default
  ufbx backend. Imported J3O files do not change retroactively. On this PC,
  four external TestGame Paladin files were repaired from verified backups
  without their original FBXs. Retained four armatures, one root controller,
  the Idle rig and all three animation links. No meshes, textures, scenes
  or backups belong in the SDK repo. Transfer game assets separately.
- Windows JDK 25 isolated checks passed ModelConversionSmoke (dialog,
  batch and preflight), CharacterImportSmoke (root/split, owned subtrees,
  save/reload and floor), and CharacterCapsulePanelSmoke (offset capsule,
  shape guards and round trip). The last two accept the absolute path to
  the desktop Minie native library as their sole argument. The four repaired
  files passed loading, animation sampling and Minie ground checks. OpenGL
  4.3 showed Idle equipment with normal culling. The 60 Hz test floor left
  the pivot roughly 0.013 m below the plane. No SDK product build or launch.

## 2026-12-15 Rig / IK automatic foot placement

Use SDK working changes based on `3a1771a85960` with the matching engine
working changes based on `15c188672aff`. The editor requires the updated
jme3-core CharacterRig.GroundMode and FootIkSetup. See
[the authoring guide](docs/ANIMATION_RIG_IK.md) before configuring a character.

- **+ Foot IK** reads the preview pose and adds missing ankle pairs in one
  undo step. Split FBX meshes can have several matching armatures. The
  generated copies of each ankle share Ground Mode and the custom path.
  Previously saved explicit paths use Custom Node. New foot pairs use Auto.
- Place the saved actor near a ray-testable surface and allow logical
  updates. A standalone character preview contains no external terrain
  or physics world. Inspect shoe height and knee direction for each rig.
- JDK 25 isolated compilation and a native AWT/OpenGL rig check passed for
  pair creation, duplicate prevention, five modes, custom path editing,
  undo/redo and clipless J3O save/reload. The Paladin Idle copy retained the
  hand constraint and eight new foot constraints across four armatures after
  reload. The check also verified per-side custom ground paths across skins.
  The complete NetBeans drag-and-drop and in-product scene save workflow
  remain user checks. No SDK build or launch.

### SceneComposer foot contacts during Minie preview

Physics Play installs a shared ground query on the private viewer root.
Auto and Physics can use it immediately, including for characters attached
after Play. It tests world-space rigid bodies with contact response and a
Spatial owner, skipping the character and its attached colliders. Pause
keeps the frozen world available. Reset, save, scene close and shutdown
release it. Outside preview Auto can still use scene surfaces. Physics
needs a live query supplied by the host application.

- Isolated JDK 25 compilation included SceneApplication. On Windows x64,
  EditorPhysicsSmoke passed in a native AWT/OpenGL context with Minie 9.0.3
  (EDITOR_PHYSICS_PASS, FOOT_MINIE_AWT_PASS, three offscreen frames).
  It checked a nested character added after Play, rejection of its own boot
  collider, a collider-only floor in both modes, Reset and J3O restoration.
  This checks pose values and lifecycle, without a visual foot-contact review.

## 2026-12-15 Shared VT pool settings

Use the SDK changes based on `3a1771a85960` with the matching engine
changes based on `15c188672aff` on dev_opt_12_15. The user should refresh
the engine export before building the SDK. Both jme3-core and
jme3-virtual-texturing changed. No SDK build or installation was run.

Project Properties > Build > Virtual Textures now exposes the initial pool
edge (32 pages), shared atlas budget (256 MiB), uploads per viewport per
frame (8), optional growth (off) and maximum edge (64). Format overrides
shows per-atlas estimates including borders. Linear and sRGB pools allocate
separately. Inherit clears an override. Only page size changes regenerate
existing DDS and lightmap packs. Other VT properties are preserved.

The game and preview read the same assets/VT/project.properties but retain
separate enable switches. After Apply, restart the game. To reload Viewer
settings, select Lit, turn VT preview off, then re-enable it or select VT
Pages. The latter keeps a session alive even without the preview checkbox.

Targeted javac and isolated Swing checks passed for English and Chinese,
including resizing, invalid limits, overrides and persistence. Native
VtPreviewBindingSmoke passed on Windows OpenGL 4.3 with a temporary DXT5
fixture and game startup disabled. The engine sample verified pool growth
with profiling on and off. Full IDE interaction and Vulkan remain untested.

## 2026-12-15 Retained virtual textures in 3DViewer

SDK `d198cf655890` uses the VT session APIs from engine `489db93ceece`,
also present in `04c739b1ccbf`. Only the SDK changed for this feature.

- Lit with preview enabled and VT Pages keep the current bindings while
  drawing. The SDK owns the adopted session until park or close. It no
  longer calls renderPreview on each frame. Disabling, suspending, changing
  scenes and failing a draw restore the originals. Discovery proxies can
  be collected after adoption.
- Use SceneApplication.enqueue for commands that work with scene assets.
  The first such command parks active VT. Queued saves, undo, clipboard
  operations and material editing see originals. A multi-frame world save
  holds the session parked. Properties resolve the original material.
  Only use enqueuePreviewTask for detached assets or viewer controls.
  Direct serialization from a draw callback is unsafe. An editor command
  every frame can still cause repeated park/resume work.
- Targeted javac and PreviewMaterialSmoke passed. Run the new
  com.jme3.gde.core.scene.VtPreviewBindingSmoke with an existing packed DDS
  path, optionally followed by vulkan. Both 1600x900 windowed backends
  passed binding continuity, J3O round trips, source edits and draw failure.
- Separate 960-frame visible diagnostics compared the prior SDK with this
  change. In each uninterrupted 80-frame Lit and VT Pages interval, scene
  RENDERING notifications dropped from 9600 to 0 for 60 OpenGL/AWT objects,
  and from 16480 to 0 for 103 Vulkan TestScene6 VT surfaces. Eight sampled
  OpenGL frames matched, including VT Pages. Minimize/restore passed.
  TestScene6 used the project's Sponza and 103 linked lightmaps. With
  retainedGeometry and preparedDrawDiagnostics enabled, Vulkan reported
  44209 vs 1052 submissionBuilds, including warmup and transitions. These
  are counters, not FPS or GPU or presentation times. Direct-buffer cleanup
  warnings remain. No SDK build or launch. Full NetBeans save/undo, world
  streaming and prolonged memory-pressure tests remain to be run.

## 2026-12-15 Animation editor Rig / IK

Pair engine `04c739b1ccbf` with SDK `32c3fd1fd756`. Read
`docs/ANIMATION_RIG_IK.md` for authoring and the loadModel example.

- The original five tabs remain. Rig / IK docks the live preview above the
  ordered constraint list between the skeleton and inspector. The editor
  supports draggable Target and Pole handles, shared parameters, undo/redo,
  temporary prop previews and imported/exported CharacterRig J3O snapshots.
  Save J3O embeds the draft. Reapplying preview clears temporary props.
  Linked instances can own different rigs and driving graphs in each scene.
- Ran `tools/verify-animation-editor.ps1 -SkipConversion -Rig -Preview -Layers`
  with an asset root and `-Model Models/FuturisticRobot/Idle.j3o`. Isolated
  javac, headless editor, native AWT, OpenGL, layer and rig checks passed.
  The optional rig fixture expects a joint ending in LeftHand. It loads a copy,
  writes a test snapshot, reloads through loadModel and checks hand placement
  (error 1.61e-7 model units). Also tested repeated docking, two handle drags,
  undo/redo, order/delete, temporary attachment cycles and clearing, and a
  clipless saveSnapshot round trip. The diagnostic image under
  `build/animation-smoke/rig/robot-ik.png` combines the tested Swing tabs
  with the preview's OpenGL framebuffer.
- No product launch, build, export or installation. Native NetBeans drag
  delivery and the complete Save J3O workflow in a running world editor
  remain product checks. The user owns those builds. Minie physics blending
  and an advanced control graph are later design stages.

## 2026-12-15 Viewer diagnostics, VT fallback and minimizing

Pair engine `489db93ceece` with SDK `3b3aa0c372c4`.

- Normals, Unlit, Wireframe and LightmapMip now select a forced material in
  the viewer's postQueue hook and release it after drawing. No per-geometry
  debug clones or writes to the original scene. Normals and wireframe share
  plain and instanced variants. Unlit uses weak source material keys and only
  updates changed inputs. Shadow and GPU batch resource fixes are in the engine.
- View → VT Pages requests a lit overlay. Lit uses the preview checkbox.
  Non-lit views pause an initialized session. The toolbar reports pending,
  active, paused or ordinary textures, with streaming details in the tooltip.
  Temporary GI parameter binding no longer invalidates unchanged snapshots.
  Draw failures propagate once outside discovery. Iconified AWT frames skip
  viewer rendering. Covering a window alone may leave it visible to AWT.
- Standalone javac passed. Run tools/tests/PreviewMaterialSmoke.java with
  a packed DDS to check an Unlit J3O round trip, zero source rendering events,
  GI add/restore and a persistent edit. An isolated 50k-geometry CPU check
  dropped 100k scene notifications per frame to zero for all three basic
  views. It measured processor callbacks only, excluding drawing and present.
- Separate 1600x900 visible diagnostics passed. OpenGL/AWT minimized/restored
  and produced repeatable fixed-camera sampled pixels for Unlit and VT Pages.
  Vulkan TestScene6 loaded the project Sponza asset without the same-named
  testdata fixture. 103 geometries had VT table and overlay bindings, Lit
  kept the 103 tables without the overlay, and recreating VT restored both.
  This used an isolated host with automatic game scene services disabled.
  No SDK build or launch. Full SDK reopen under memory pressure remains
  unverified. Only the user builds the SDK.

## 2026-12-15 VT pages, conversion progress and project Render settings

Pair engine `2b53fae18431` with SDK `e181a77902cf`.

- View or Visualize → VT Pages in 3DViewer selects the same lit diagnostic
  and temporarily requests VT preview. Return to Lit to restore the previous
  preview flag. No project or J3O settings change. Virtual textures (preview)
  streams existing packs only. Missing packs keep ordinary materials and
  report status in the tooltip. Cloned probe lightmap controls preserve the
  real bake metadata and valid preload distance.
- Asset Browser → Build virtual textures reports scan and per-file progress
  on the NetBeans status bar. After rebaking, save and rebuild the scene J3O
  packs and restart preview. Shared paths are deduplicated. Source size and
  modification time determine freshness along with layout and page checks.
  If both are preserved while replacing content, update the source timestamp.
- J2SE Project Properties → Build → Render → Depth PrePass offers Auto and
  five modes. Apply/OK publishes Assets/Render/project.properties and reloads
  the current project view. Games read it on startup. A Java viewport override
  takes priority. Auto restores the processor default.
- Verified isolated javac of changed sources and a no-pack preview with
  ProbeLightmapControl. Visible 1600x900 GL/AWT standalone preview checked
  MaskedOnly on startup, 3,100 debug bindings on and zero off while VT
  continued streaming, and restoration of originals after draws. SDK build,
  launch and in-IDE checks of progress, project Apply and menus remain with
  the user. No installed modules, project assets or SDK revisions overwritten.

## 2026-12-15 GBufferWorldNormal fragment terminal

Pair engine `67a05d97b116` with SDK `770a20903aa2`.

- On a custom GBuffer / DeferredSurface graph with no output writer,
  right-click GBufferWorldNormal. Connect signed worldNormal and optional
  gbuffer1W. The engine provides the node asset. GBufferOutput remains
  available for arbitrary layouts. Both use the same graph edit transaction.
- Add `GBufferNormal WorldSpace` at MaterialDef scope only if all variants
  use that layout. Remove it before switching to an incompatible layout.
  It is an explicit author decision and is preserved during editor saves.
- Targeted javac and two isolated checks passed for the menu, round-trip
  of both input connections, loader and duplicate output rejection. Engine
  examples verified both backends. No SDK build, installation or launch.
  Verify the full IDE workflow and undo/redo on the user's next SDK build.

## 2026-12-14 Project VT and terrain streaming controls

Pair engine `1abc6184726f` with SDK `674b76b7b24d`.

- Java SE project Properties > Build > Virtual Textures stores the
  project defaults in `VT/project.properties` under the asset root.
  Changing page size and applying stages a rebuild of existing packs
  off the EDT. Check that the source assets are present. Reopen active
  previews after changing packs. Asset Browser uses the project page size.
  Keep the VT module and its service provider resource in the game runtime.
- SceneComposer has separate VT preview and Game virtual textures settings.
  Save the latter to the J3O with the scene settings. Use Terrain Editor >
  RVT / AVT for an eligible normalized surface slot and optional separate
  source subtree. Save and restart preview. See TerrainStreamingPanel and
  the engine's VirtualTerrain and TestVirtualWorld for the coordinate rules.
- Isolated javac checks passed. A standalone visible 1600x900 OpenGL/AWT
  harness used the preview twice with 65 page sources and one adaptive
  surface and checked material restoration. The canvas logged an SDL
  initialization warning for the sRGB query. No SDK build, installation,
  packaging or IDE launch. The user builds the SDK. Verify the actual
  project panel, Apply/OK and error handling, asset actions, terrain save
  and reopen, game launch and deployment in the integrated IDE.

## 2026-12-14 Engine material and terrain update

Pair SDK `72ab29045f7d` with engine `f740689cf136`.

The SDK local-engine check follows the new engine packaging. Verify
Common/ShaderLib/VirtualTexture.glsllib in jme3-core and the VT runtime,
Compact.comp and Encode.comp in jme3-virtual-texturing. There is no longer
a generated VirtualTexture/Common material tree or Slots.glsllib. Update
both repositories and refresh the matching local engine artifacts before
the user builds the SDK. No project J3M conversion is needed.

This SDK change is limited to the package check and handoff guidance.
The engine now declares VT in the original J3MD and GLSL sources and
supports shared deferred probe lighting and SceneDepth for all five
terrain materials. See the engine's TestTerrainDepthGi and
docs/virtual-texturing/VT_IMPLEMENTATION.md for windowed validation and
remaining OpenGL timing variance. Verified the engine JAR entries directly.
The SDK was not built, installed or launched. The integrated editor check
remains for the user's next SDK build.

## 2026-12-14 Material coverage for SceneDepth

Pair SDK `cb1e44016de0` with engine `87afb0d19901`.

Use the matching engine with material-owned SceneDepth and IsOpaqueMasked.
The material editor exposes States → IsOpaqueMasked. Auto omits the J3M
header and follows AlphaDiscardThreshold. On and Off persist per instance.
Blended materials stay excluded. Classification does not synthesize a
shader or an alpha threshold. Custom cutouts must provide a SceneDepth
technique with matching displacement and coverage. See the engine example
jme3test.texture.TestDepthPrePass and its WindCutout material.

Isolated compilation of the five changed editor files and an in-memory
On/Off/Auto widget and file round trip passed. No SDK build or launch.
Verify interactive saves and reloads in the next user-built SDK. Active
VT previews inherit the engine's full depth policy unless overridden.

## 2026-12-14 Scoped virtual textures in 3DViewer

Pair SDK `747d015b2212` with engine `dcc6a2fc76fe`.
Build relative DDS page packs in Asset Browser. In Scene Composer open
Post processing and enable Virtual textures (preview). The default is off.
Discovery runs on detached copies. Materials are restored after each draw.
Toggle off and on to reload modified page packs. The option is editor-only.
Isolated javac and tools/tests/ViewerVirtualTextureSmoke passed with 21
resident pages, zero failed pages and mean channel error 0.00481 on a
1600×900 OpenGL window. Material identity and processor removal were checked.
The user owns SDK builds. Full IDE menu and project switching checks remain.

## 2026-12-14 Asset Browser virtual textures

Use SDK `d223e146042f` with engine `e756264ba8e2`.
The local engine module list and dependency verification
include jme3-virtual-texturing and its generated shader resources.
See the engine's `docs/virtual-texturing/VT_IMPLEMENTATION.md` for the
runtime APIs, performance tables and caveats.

Asset Browser now offers **Build virtual textures** for a selection of DDS,
mapped PNG/JPEG and J3O assets. Generation runs on a worker and writes
sidecars. Rebuild old page packs to include the BC mip tail in format v2.
Model Preview has an opt-in VT toggle and residency tooltip.
Closing the private preview releases the session. The editor's main
viewport and saved materials remain unchanged.

Four changed Asset Browser classes and tools/tests/AssetVirtualTextureSmoke.java
compiled with isolated javac. The 1600×900 native OpenGL v2 check streamed six
pages, compared the AWT preview with the ordinary image (63,504 visible
pixels, mean channel error 0.035), and verified material and view cleanup.
The user owns SDK builds. No SDK export, build or launch was performed.
Check the full IDE menu, multi-selection, project switching, error reporting
and packaged shader lookup after the user's next paired build.

## 2026-12-14 Paired Vulkan viewer revisions

SDK `ed2974a04` uses engine `08e1194c8` for native Vulkan presentation,
viewer device lifetime and RenderDoc capture. Use that engine revision
for the SDK build. Git diff checks passed. No SDK build or launch was
performed for this pairing. Windows viewer checks below remain pending.

## 2026-12-14 Local specular gain in the ReflectionProbe inspector

SDK `7d3e64d30` pairs with engine `6be6575ed`. ReflectionProbe now exposes
Local specular intensity through the normal SceneExplorerProperty binding.
The inherited Light field already persists in J3O. Default 1, zero retains
coverage, disabling the probe removes its influence. Dynamic probe GI with
EnvironmentLight scales local and sky reflections together. The volume
tooltip documents the static-lightmap exception. No recapture or rebake.

Isolated JDK 25 compilation passed for both inspectors. An isolated headless
EDT check found a single writable property and synced values 1 and 20.
Engine J3O round trips passed for default, zero and 20. No SDK build, export,
installation or launch. The owner can verify live editing and undo after
rebuilding with the matching engine.

## 2026-12-13 Viewer3D native Vulkan presentation and final close

- SDK `03749fdfa` plus local changes pairs with engine `e92035658` plus
  VulkanPanelContext, AwtPanel and RGIRenderer changes. The owner builds and
  launches the SDK. Engine compilation and 41 focused engine tests passed.
  SDK integration and actual presentation have not been exercised yet.
- Supersedes the partial release below. The main Vulkan panel now requests
  native presentation on its AWT peer. It uses the existing SDR composition.
  A transient resize or surface loss retries. Unsupported native presentation
  and explicit `-J-Djme.sdk.preview.repaint=true` retain the AWT transfer.
  Remove the flag and restart to restore native presentation.
- Hiding a tab retires its swapchain and surface, preserving the scene.
  Confirming a final close releases the viewer device, including its cached
  resources and workers. A clean offscreen device serves editor tasks and
  thumbnails. The editor process can therefore retain some GPU memory.
  Close and reopen tasks run in order even if the EDT has published a new
  request. A direct scene switch keeps the active device.
- Before this change 12 of 25 samples in the visible Scene6 viewer at Cap
  120 without injection were in VulkanDrv.readTarget at output.put(pixels).
  The user also reported stutter at Cap 60 and growth on repeated opens.
  Do not equate stack frequency with GPU duration.
- Pending Windows verification with the user's build. Compare identical
  TestScene6 views and SDR output at 60/120, dock and resize, then close
  and reopen at least five times. Record dedicated memory, process private
  bytes and worker counts after each close. Check thumbnails, canceled
  saves, capture after reopening, and TestGame Main.java before and after
  with and without injection. Separate CPU submission, GPU work and
  presentation under P0. No performance or memory result claimed yet.

## 2026-12-13 Viewer3D idle rendering and Vulkan release (earlier build)

- SDK `03749fdfa` plus local changes pairs with engine `e92035658` plus
  the capture changes below. No VulkanDrv or game startup changes in this fix.
- Hidden AWT viewers skip main drawing on GL and Vulkan. Queued tasks,
  thumbnail requests and independent offscreen views can still run. Showing
  the panel resumes drawing. Vulkan applies toolbar cap changes at the next
  offscreen restart boundary. The default is 60. A cap is not a measured FPS.
- A confirmed final Vulkan close releases the main pipeline, shadows, sky,
  fog, static mesh buffers and asset textures with CPU data. Keep the device,
  shared caches and panel alive. The editor alone requests the LWJGL allocator
  when the JDK hides the direct-buffer cleaner, respecting an explicit setting.
- User rebuilt and ran SDK and TestGame Main.java on RTX 5080. Verified
  the SDK jar contains the idle and release methods. With automatic injection
  on, a fresh SDK before Viewer3D used 25 MiB dedicated and the game ran fast.
  After opening and closing TestScene6.j3o in the injected Vulkan viewer, the
  SDK retained 2262 MiB and the user saw ~100 FPS. SDK 3D time did not advance
  in the sample. The game saturated 3D and whole-card PCIe RX/TX rose from
  ~200/15 to ~10000/4300 MB/s. After disabling injection and restarting,
  repeating open/close retained 2026 MiB in the SDK but the user saw 600+ FPS
  with RX/TX ~203–271/14–16 MB/s. Leave injection off for ordinary profiling.
- Only the injected SDK loaded renderdoc.dll. No sampled game did. The
  non-injected run also loaded Tencent CrossVulkanLayer64.dll in both processes.
  PCIe traffic is adapter-wide. These observations do not isolate a particular
  transfer, memory spill or driver fault. Retained allocation ownership,
  repeated close/reopen, thumbnails, Cap 60/120 and P0 CPU/GPU/present
  breakdown remain to be checked. SDK builds and launches remain user-owned.

## 2026-12-13 Windows Viewer3D Vulkan capture

- Pair the SDK changes based on `03749fdfa` with the engine changes based
  on `e92035658`. The SDK needs the matching VulkanOffscreenContext methods.
  Build and verification of the actual SDK remain with the user.
- Select Vulkan in Viewer3D, configure qrenderdoc.exe in Tools → Options →
  RenderDoc, enable automatic injection and restart. Click the camera in the
  viewer. A successful capture opens the new .rdc from renderdoc-captures in
  the SDK user directory. To restore normal operation disable injection and
  restart. The active preview backend stays fixed until restart.
- WGL lookup runs only on OpenGL. The Vulkan button uses the
  instance dispatch pointer and synchronizes the offscreen work at explicit
  capture boundaries. With injection off at startup the preview skips the
  request check. No independent game loads the SDK integration.
- On this machine another profiler registered the same Vulkan layer name.
  The loader discarded RenderDoc's manifest. For Vulkan injection the SDK
  temporarily prepends the selected RenderDoc directory to the process
  VK_ADD_IMPLICIT_LAYER_PATH, restoring it on initialization or startup error.
  An explicit VK_IMPLICIT_LAYER_PATH takes precedence. No registry changes.
- An isolated engine process with RenderDoc 1.42 and JNA 5.19.1 verified
  layer selection, environment restoration, save/discard/save and clean exit.
  The SDK was not compiled, launched or tested. After rebuilding both parts,
  verify the actual toolbar, automatic replay, closing the SDK and switching
  back to OpenGL. Earlier SDK shutdown caveats still require that check.

## 2026-12-13 J2SE project PSO settings

- Matching implementation revisions are SDK `388e64df6c29185bcabf8f63046e5dc2e2554c1c`
  on `master` (nbm.revision 2912) and engine `656af0a3c1c62ed7320fe50eedbe11b9c920368d`
  on `dev_feature_rgi`. Documentation commits follow this pair.
- The PSO category, controls, hints and messages now use the same installed
  window-system language lookup as the world editor. With an English SDK on
  Chinese Windows the category stays "Pipeline State Objects (PSO)". A
  localized Simplified Chinese SDK uses "管线状态对象 (PSO)". No changes
  to project data, engine settings or the JVM locale. Source only, pending
  user verification in the SDK.
- SDK base `e1c9a590e` and engine base `98c430581` plus the local PSO
  implementation. These are source bases. Keep the matching engine
  `RGIPSOSettings` classpath and unpacked-development configuration support.
- In a J2SE project with `assets.folder.name`, open Properties → Build →
  Pipeline State Objects (PSO) next to Assets. Both options default off.
  With collection enabled, run the Vulkan game and exit normally to write
  the selected list. Local collection takes precedence over project startup
  preloading. Disable collection and enable loading to use the startup lists.
  Leave that field blank for loading from game code. Relaunch the game to
  apply changes. Existing list and object files survive disabling both options.
- The SDK writes UTF-8 `PSO/project.properties` under the configured asset
  folder, including `load=false` for a collection-only run. The optional
  `preload` value uses comma-separated list IDs. Development `collect` lives
  only in `.jme-pso.dev.properties` beside the asset folder. Keep this local
  file out of releases. The page leaves JVM arguments, scene files, preview
  rendering and tile-loading logic unchanged.
- Source changes only. No SDK compilation, tests, export, build or launch.
  User verification remains open for the localized page, save/reopen,
  collection, disabling and packaged startup. Use a writable local asset
  folder inside the project. Each file requires atomic replacement. A
  failure on the second file can leave the first updated. Reopen properties
  to inspect both settings after a reported save error.

## 2026-12-13 Viewer3D RGI selector visibility

- SDK base `e1c9a590e`, engine `df5c7424c`. The final overflow toolbar now
  groups the RGI label and selector between Render and View. Previously the
  temporary toolbar contained the selector but the final grouping dropped it.
  Selecting the active backend cancels a pending change. Other selections
  still take effect on SDK restart.
- Targeted javac passed before the user took over SDK verification. No SDK
  export, build or launch. The user will build and verify the toolbar and
  preference after restart. No engine or PSO changes.

## 2026-12-13 RGI implementation pair

- Engine `dev_feature_rgi` at `132fd9fc57cbf644c16be66f1ec13876415fda15`
  and SDK `master` at `ec90a7ef97c42040d5d872ab56e927b15604323a`
  are the matching source revisions. SDK metadata records nbm.revision 2910.
  Earlier references to uncommitted RGI work describe the prior checkpoints.
- Offline engine preflight passed. The examples compile task was up to date.
  The selected core RGI and OpenGL suites ran 1,401 tests with no failures
  or skips. Gradle reused passing results for Vulkan (240) and the AWT
  dialog (11). Engine validation reports and scripts passed JSON and
  Python syntax checks. This preflight did not export, build or launch
  the SDK. Full editor acceptance and the previously listed rendering
  limitations remain open.

## 2026-12-13 Scene output documentation

- SDK base `1173df65a` and sibling engine base `a9ad63029` with local changes.
  EditorPostProcessing comments now describe the engine's consumption of
  saved ShaderSrgbOutput and SrgbOutputDithering. No SDK behavior changed.
  The engine's isolated TestScene6 comparison matched SrgbPresentation on
  identical linear input. Full Viewer3D verification remains pending.
  No SDK export, build, installation or launch was performed.

## 2026-12-12 Fork sync and local engine preflight

- SDK `master` fast-forwarded to `1173df65a` (nbm.revision 2908), paired
  with engine `dev_feature_rgi` at `a9ad63029`. Both worktrees retain local
  RGI edits. The SDK migration archive is in docs/NETBEANS_EDITOR_MIGRATION_DISCUSSION.md.
- The build-local-engine-sdk.bat check mode detected JDK 25 and the sibling
  jmonkeyengine. The user can close any SDK instance and run
  `build-local-engine-sdk.bat run` to export current engine libraries,
  build the SDK and start it. No SDK export, build or launch was performed.
  The Viewer3D backend preference takes effect after restarting the SDK.

## 2026-12-12 RGI preview targeted compilation and native AWT verification

- Five edited integration source files compile with the current engine, using
  tools/rgi/compile-sdk-preview-check.py in the sibling engine (output
  build/rgi-sdk-preview-durable-check). This is targeted javac, not an SDK build.
- Actual PreviewPanelsContext ran inside an isolated SimpleApplication. Historical
  GL/current GL/Vulkan scene and own-window client RGB match exactly in
  engine build/rgi-sdk-panels-native-r2. GL4.3 default preserved; VK1.0 selected.
  This does NOT launch SDK, validate editor interactions, or provide native Vulkan
  AWT WSI/HDR. No SDK export/build/package/install/start was performed.
- Viewer3D RGI combo beside Render and preference are implemented. They apply at
  next SDK start; the current shared device/session is unchanged. Live switching
  is not implemented. The optional preference question remains unanswered and
  restart was the stated assumption. Read readme.md for process overrides,
  per-backend versions, recovery and matching-engine export requirement.
- The engine recorder is exact v67, excluding v71 pooling, plus later compatibility
  and Present work. Original-options7class equality proof is recorded in engine
  handoff. New GPU example readback fix and pending wider coverage are engine-side.
- No commit/push; implementation is the current uncommitted engine+SDK pair,
  not git HEAD86c712f65/601734618. Full SDK build/packaging/editor acceptance is
  still user-owned. Preserve unrelated modifications and Lemur/dual-GUI/Agent backlog.

## 2026-12-12 RGI preview selection source work (historical checkpoint)

- User requests RGIPresent/native Vulkan WSI first, purpose-specific example
  checks next, then Viewer3D OpenGL/Vulkan choice and startup backend/API versions.
  SDK export/build/install/start remains user-owned; none performed here.
- Engine recorder restored exactly to v67, excluding v71 snapshot pooling;
  later compatibility and new Present work remain. See sibling engine handoff.
- Added PreviewRgi preference and Viewer3D RGI combo beside Render. Labels only
  OpenGL/Vulkan. Default OpenGL retains existing previewOpenGL selection:
  GL4.3 Windows/Linux, GL3.3 macOS. Process property jme.sdk.previewRGI overrides
  preferences; forced controls are disabled. Vulkan API property defaults1.0.
- An optional async preference question about restart vs live switching is still
  pending. After a reasonable wait, implementation proceeds with an explicitly
  stated assumption: changes apply on SDK restart, preserving the active session.
  Live device migration is NOT implemented. Revise if the user chooses live switching.
- PreviewPanelsContext now uses the engine AwtPanelsContext.selectRenderer SPI;
  actual host settings receive the resolved backend. Vulkan uses generic AWT
  panels, preserving the GL Canvas preference for later restoration and avoiding
  the Windows GL/D3D HDR-only panel. This is not native Vulkan AWT WSI or HDR.
- local-engine-export.gradle adds jme3-vulkan. SDK corelibs includes it only when
  advertised by the exported manifest, including its bundled SDL/shaderc runtime
  dependencies. No SDK build/export was invoked. Packaging still needs review.
- Source changes have NOT yet received targeted SDK compilation or native AWT
  verification. Engine performance comparisons currently run from frozen compiled
  paths; do not compile/test GPU work concurrently with that queue.
- Lemur/dual-GUI and coding/scene Agent backlog remains pending; this uses the
  existing preview structure. No additional backlog work is authorized here.
- No commit/push. Preserve unrelated SDK and engine working-tree changes.

## 2026-12-11 NetBeans editor migration discussion archive

- Correct repository for the SDK editor migration discussion is this SDK fork. docs/NETBEANS_EDITOR_MIGRATION_DISCUSSION.md contains both complete responses verbatim, including toolkit comparison and effort estimates. Copied byte-for-byte from the mistakenly published engine archive and verified matching SHA256 before removing that misplaced copy in a separate engine correction commit.
- Future standalone-editor/NetBeans migration discussions should first revisit this archive and the existing unimplemented Lemur/dual-GUI/Agent backlog. Estimates are not completed features or authorization to begin migration. Introductory metadata and section labels are separate from the original responses.
- Documentation only; runtime compatibility revisions unchanged. No source-code edits, dependency migration, SDK build/export/install/start or user asset edits. User requested publication to the SDK fork; verify remote SHA before reporting success.

## 2026-12-04 Foliage engine update compatibility checkpoint

- Engine implementation revision: b718db1a9acacd3fd489bc6d8f508e18c6b538a2 on dev_feature_rgi. SDK functional source baseline: 6017346185e8fb0365ec388dcb82fad4dd419095, with generated nbm.revision2907 at the initial checkpoint. A subsequent local build regenerated revision2908 during publication; that metadata increment is included in the follow-up commit. No SDK functional code edits were required for the foliage repairs.
- Engine changes include scale-safe/Z-up wind, two-mesh spatial tree wind and deferred GI integration, associated tests and the SDFGI reference archive/reminder. Full usage, limitations and validation are in engine jme3-foliage-materials/DEV_HANDOFF.md; configureTreeWind operates on distinct foliage LEAF/BARK materials with a shared local height frame. User game scenes/materials were not edited.
- Engine module4 unit tests,11 existing native foliage cases,24 deferred GI parity cases and the new spatial-wind GPU regression passed. Actual Linden two-mesh motion/freeze passed. These are engine diagnostics, not SDK UI or cross-platform acceptance. Existing SDK/Lemur/Agent backlogs below remain plans and are not implemented by this checkpoint.
- After pulling both repositories on another machine, close SDK and run build-local-engine-sdk.bat to export current engine dependencies and build SDK. A SDK-only build against an older export will retain the old foliage JAR. This publication did not export/build/package/install/start SDK or ship generated JARs/logs/game assets.
- User requested pushing current engine and SDK modifications to their forks. This checkpoint accompanies nbproject/project.properties revision/timestamp changes. Exact publication pair is recorded in the engine handoff after commits; remote verification pending. Existing local stash for the earlier generated revision remains untouched.

## 2026-12-04 Fork publication checkpoint

- Compatible complete source pair: engine `6f933c376` / SDK `1d98ae420`.
  This includes terrain detail authoring, independent foliage and the pending
  world-editor/cinematics fixes documented below. Documentation commits follow.
- Publication targets: lm165678/jmonkeyengine `dev_feature_rgi` and lm165678/jmesdk
  `master`. Push verification is pending at this checkpoint; do not infer success.
- This publication performs no SDK build/export/install/start and adds no new test
  claims. Keep the existing foliage CPU-tiled FPS acceptance limitation below.
- SDK root Textures/TerrainTemplates/v3/gravelly_sand-color.dds is an untracked
  diagnostic copy with the same SHA256 as the tracked template; excluded from Git.

## 2026-12-04 Terrain detail authoring and global policy

- Compatible implementation pair: engine `e76434972224a11152db1e9a0230fa8f34a3ba7f` / SDK `7e460b883ec35381b93d384665f24e651cd72b29`.
  Documentation-only commits may follow. No push performed.
- Added default-off WorldSettings / ViewPort terrain detail policy, selected by
  compile-time shader defines without traversing materials. Sharper stochastic
  crossfade, RNM/slope normal blending, roughness floor, independent near-only
  packed microdetail and optional independently tiled height/POM. Disabled and
  auxiliary techniques skip new detail texture bindings; no new pass/framebuffer.
- SDK Terrain editor > Surface layers > Generate detail maps creates deterministic
  Soil/Gravel/Rock/Sand normal+roughness-variation, standalone roughness and PNG16
  height in new UUID folders. Worker generation/IO, scene-thread atomic material
  edit, undo/redo/removal and stale-scene checks. Preview captions fixed to separate
  labels. Global World Settings / Terrain surface applies without per-material setup.
- Core tests4 pass. Native30 cases x ordinary/array x Forward/Deferred pass.
  SDK targeted compile and durable tools/verify-terrain-detail.ps1 pass CPU/image/
  persistence/undo/incompatible-array and isolated Swing checks. TestScene11 original
  hash unchanged; old/new-disabled final FPP PNGs match exactly in both paths,
  including attached generated detail maps. Experimental frame-loop numbers and
  scope are in engine docs/TERRAIN_DETAIL_AUTHORING.md; no GPU-only or universal FPS
  claim. Some child JVM starts failed with0xC0000005; rerun/direct checks pass.
- User owns SDK export/build/install/start; none performed here. Full SDK workflow
  and other platforms remain user acceptance. Optional POM replacement may reject
  incompatible existing compressed height arrays atomically, retaining output files.
  Synthetic texture generation is not scan reconstruction or real vertex displacement.
  Global detail off does not undo an explicitly replaced original HeightMap; use Undo.
- Preserve unrelated pending World/Cinematics/foliage/shadow work below. Lemur/dual-GUI
  and Agent backlog remain plans and are not authorized by this terrain change.

## 2026-12-04 Optional independent foliage library integration

- Added `jme3-foliage-materials` to the local engine export list; corelibs includes
  it only when the exported manifest advertises it, preserving old-export builds.
  BuiltinShaderNodeAssets conditionally lists six Foliage J3SN assets only when
  the optional resource bundle is available. Existing PBR/Probe GI/Lightmap files
  are untouched. User must export the matching engine and rebuild SDK themselves.
- Targeted javac plus FoliageNodeCatalogSmoke pass without/with the bundle:0/6
  entries. No SDK product export/build/install/start was performed and no user
  assets saved. Engine native tests cover standalone material rendering, not full
  SDK editor interaction. Existing Lemur/dual-GUI and Agent backlog remains plans.
- Engine tests3,18 auxiliary shader preloads,20 exact lighting comparisons and
  actual motion/fade/cutout checks pass. Read-only TestScene6 has103 Lightmap
  controls/205 complete references. Fullscreen four-path old/new images match;
  FPS ±5 passes in that group for Forward/Deferred/GPU tiled, but CPU tiled is
  still inconclusive because the same version fluctuates heavily. Do not claim
  all performance acceptance passed. Details: sibling engine
  `docs/FOLIAGE_MATERIALS.md`; isolated checks in `tools/verify-foliage.ps1`.
- Source pairing: engine39b97778647cb146b8cfdd7381fa6ac9f3013e75 and
  SDK2b480a634895b571f8c621154af21aa26deb2ded plus uncommitted foliage changes.
  No feature commit/push. Preserve other concurrent SDK/engine edits.

## 2026-12-03 Missing managed shadows investigation — reopen check pending

- User reports missing terrain/vegetation shadows in TestTerrain2 after an error
  or possible undo/redo. Read-only saved-scene inspection confirms root
  CastAndReceive, both lights enabled, directional castShadow/independent shadow
  enabled and strength1;1448 geometry entries inherit CastAndReceive and only Sky
  has explicit Off. No user asset, light/GI implementation or shader was changed.
- Actual SDK log build/testuserdir/var/log/messages.log records a SEVERE
  ShadowAndPostQueue/ManagedShadows failure caused by IllegalStateException:
  Managed shadows exceed the configured byte budget (ShadowManager.java:459).
  Default managed viewport budget is128MiB. This proves the budget error occurred;
  it does not yet prove undo caused it or explain the current live missing shadow.
- Asked user to close/reopen the scene to distinguish live viewport state from
  saved settings. User replied they will check; result pending. Do not claim a
  fix, recovery, or native shadow regression pass. No SDK build/start was performed.

## 2026-12-03 World map gestures, inline models and repeated terrain adds

- SDK fixes: map right-click now opens save/load and save/unload actions, preserving
  a rectangle selection. Middle drag or left+right chord pans; a chord cancels the
  provisional left selection and never opens a release popup. Double-click moves
  the camera to the cell center while preserving local altitude/orientation. Busy
  saves disable map actions. Initial NxN extent is documented as extensible by
  explicitly adding terrain cells; it is not a fixed world boundary.
- Compatibility migration now externalizes ordinary inline render models as well
  as terrain. Sky-bucket objects stay global. Root attachment notifications trigger
  migration; unchanged frames do not rediscover the graph. New regression verifies
  model placement, index-only disk save, actual scene detachment on unload and
  joint model/terrain reload. Existing content must be saved before unload.
- Repeated add/remove of occupied/absent cells now produces an empty plan and no
  undo edit instead of an operation error. Other validation failures are preserved,
  including per-operation area/memory limits and incompatible neighbour grids.
  The user's unspecified Add Tile Terrain exception is not fully diagnosed without
  its message; this fix covers the reproduced occupied-selection case.
- Targeted javac and four isolated suites pass: ui (including actual native Swing
  popup visibility and transformed-world camera coordinates), terrain-ownership,
  edit (75 vegetation placements and 16-region bounded save), world-regions
  (negative expansion, independent coverage, undo/redo, disk reopen and limits).
  SDK product build/install/launch remains user-owned and was not performed.
- Read-only inspection of local TestGame Scenes/TestTerrain2.j3o finds two
  VegetationInstancedNode collections, both named SheenChair, with118 and238
  placements;8 generated InstancedGeometry groups (four parts per collection).
  Names in Scene Explorer are not Java class labels. This is saved-scene group
  inspection, not a live SDK draw-call capture or a whole-scene draw-count promise.
- No protected lighting or engine runtime implementation was changed. No feature
  commit/push in this follow-up. Preserve concurrent Cinematics changes and local
  generated SDK files. Earlier full-workflow acceptance limits still apply.

## 2026-12-03 Cinematics Project API dependency fix

- User's full SDK build failed at MovieEditorPanel.java:201: SceneApplication implements org.netbeans.spi.project.LookupProvider, but jme3-cinematics did not declare org.netbeans.modules.projectapi. Added its build/compile/runtime dependency (release 1, specification 1.60.2, matching sibling modules). Earlier Nifty Observer/Observable and framebuffer deprecations in the attached output are warnings, not this compilation failure. No Cinematics rendering, export or document behavior changed.
- Reproduced the exact missing-LookupProvider error by compiling against the module's declared dependencies without Project API; adding the dependency compiled all Cinematics sources and generated context-action registration successfully on JDK25. Added tools/tests/CinematicsModuleDependencies.ps1 to tools/verify-cinematics.ps1 so broad diagnostic runtime classpaths can no longer conceal missing direct compile dependencies. The durable check resolves declared module JARs and the two directly declared library modules' class-path extensions and passes CINEMATICS_MODULE_DEPENDENCIES_PASS. Evidence: SDK ignored build/cinematics-dependency-check/{before,after}.args/log and engine ignored build/cinematics-check/module-dependencies.
- Source baseline SDK 2b480a634 plus these changes. No SDK build/export/install/launch, native rendering retest, user asset modification, commit or push. Preserve generated nbproject/project.properties and untracked terrain Textures. User should rerun their SDK build; no engine export requirement added.

## 2026-12-03 Cross-machine pull and merge

- Pulled engine `origin/dev_feature_rgi` to `6c19515ac` by fast-forward and merged
  SDK `origin/master` (`ea18bc015`) with local Cinematics commits `03510597e` and
  `f8a1baeae`. Only this handoff document conflicted; both feature histories were
  preserved. The engine implementation under its documentation commits is
  `ecd65b950af0067e7d9e072b66d83be559cfc20a`; the SDK now combines remote world
  implementation `05f98a6d1` with Cinematics implementation `03510597e`.
- This operation synchronizes source only. Existing test results below belong to
  their recorded snapshots; merged-runtime behavior has not been newly certified.
  No SDK build/export/package/install/launch or remote push was performed.
- Local generated SDK project configuration and untracked terrain DDS are
  preserved separately, not included in the merge commit. Read the newest entries
  before older historical wait-for-upload or incomplete-validation checkpoints.

## 2026-12-03 Cinematics editor — implementation and scoped verification

- Compatible source snapshot: engine `ef7061dda4a15de2bf21982bc51e76ed4288455b`
  (unchanged by this feature), SDK implementation
  `03510597e9684004d9e03217e7eadbfdc27600f3`. The older world-feature implementation
  pair below still describes that separate feature's incomplete acceptance.
- Enabled the former Cinematics stub at **Window -> Cinematics**, initially docked
  in editor mode, and added **Open in Cinematics** to project J3O actions. Ordinary
  scenes create a referenced sequence; movie documents restore their sequence.
  Documents remain ordinary Node J3O with versioned String metadata, no SDK Savable.
- Delivered frame-based camera position/rotation/FOV/cuts, node transforms, absolute
  clip playback, animation-graph Float/Boolean/Trigger tracks, scrubbing, key dragging,
  undo/redo, protected atomic movie save, and fixed-step SDR PNG export with warmup,
  inclusive ranges/prefix replay, cancellation and overwrite protection. Parameter
  tracks drive the existing general animation graph/layers, not an Aim/Fire special case.
- Toolbar glyphs use antialiased 16 logical pixel vectors, SDK-style colors and
  native LAF; menu icon has 16/32 pixel variants. Labels ellipsize with tooltips.
  Source scenes are not modified, preview/export use their own ProjectAssetManager
  and OpenGL context. Idle contexts wait on requests; starting export closes cached
  preview. No engine lighting, FrameGraph or shared Sync code was changed.
- Verification actually run: `tools/verify-cinematics.ps1 -Native -Ui` with JDK 25
  and existing native libraries on RTX 5080, OpenGL 4.3 / NVIDIA 621.01. Targeted
  compilation includes NetBeans Action/NbBundle processors and verifies generated
  J3O context-action registration. Native dependency JARs report engine `fd1d4a8`
  (2026-12-03), distinct from source HEAD; no engine export was performed here.
- Passed: J3O roundtrip/invalid-save preservation; linear/step/backward evaluation;
  camera cuts; Float/Boolean/Trigger graph transitions and backward reset; clip
  sampling; actual red fixture PNG pixels; same-warmup single-frame rerender
  byte-identical to the corresponding full export; refusal to overwrite; cancel
  preserves only completed frames; native context fully released. The measured
  private render thread CPU delta was 0 ms over a 500 ms idle window, a scoped idle
  check rather than a production frame-time benchmark. Native Swing verifies real
  key drag, undo/redo, camera-key UI and icon generation under FlatDarkLaf.
- Existing LWJGL Unsafe/deprecated framebuffer and empty-direct-buffer allocator
  warnings occurred; they did not fail diagnostics. No SDK build, export, package,
  install, replacement of modules, or SDK launch was performed. User owns that step.
- Remaining acceptance: rebuild SDK and verify menu/docking/context actions and
  real-project saved WorldSettings/Forward/Deferred output in the full application.
  Movie controls currently cover cameras, transforms and animation parameters;
  no production-quality override controls, EXR/AOV, audio mux, nested sequences or
  Bezier editor. Arbitrary physics, random particles/custom Controls and asynchronous
  GI/world streaming are not certified as deterministic/scrubbable; warmup does not
  replace reset/seed/cache support. Do not claim general film-production acceptance.
- Usage and verification: `docs/CINEMATICS_EDITOR.md` (Chinese + English). Preserve
  unrelated local `nbproject/project.properties` and `Textures/`; neither was committed.

## 2026-12-03 Core Markdown publication follow-up

- User requested uploading HAIR_AND_SKIN_DEVELOPMENT_NOTES.md and all core Markdown documentation. The Hair/Skin planning note is included in this documentation commit; it records proposals, not implemented Hair/SSS features.
- Audited both repositories: AGENTS.md, DEV_HANDOFF.md, engine RENDERING_QUALITY_ROADMAP.md, the engine todo/discussion documents and SDK core Markdown files are tracked and were already synchronized with the forks. No other pending core Markdown file was found. Generated/ignored build reports remain excluded.
- This is documentation-only. Compatible engine implementation ecd65b950af0067e7d9e072b66d83be559cfc20a and SDK implementation05f98a6d1f080f587a76be09960cfdfe306aa685 remain unchanged. Prior validation/acceptance limits still apply. Remote publication is checked after pushing; local generated SDK project.properties remains untouched.

## Compatible implementation snapshot — 2026-12-03 consolidated upload

- Engine implementation: `ecd65b950af0067e7d9e072b66d83be559cfc20a` (`dev_feature_rgi`).
- SDK implementation: `05f98a6d1f080f587a76be09960cfdfe306aa685` (`master`). Use these source implementations together; documentation-only commits follow.
- User explicitly authorized the consolidated commit/push on 2026-12-03, superseding the earlier wait-for-upload instruction. This checkpoint includes world services/editor/deletion and vegetation collision/clean-model fixes, plus12 Forest meadow DDS (41,944,776 bytes, all manifest checksums verified).
- Existing validation and remaining acceptance limits below still apply. This upload is not a claim of full installed-SDK/world workflow acceptance. No SDK product build/export/install/start was performed. Excluded and preserved locally: SDK generated nbproject/project.properties revision/timestamp and unrelated engine HAIR_AND_SKIN_DEVELOPMENT_NOTES.md. Ignored build products, original downloaded images and local Mars pixels are not included.
- Remote push verification is performed separately after these commits; do not infer successful publication from this document alone.

## 2026-12-03 Vegetation WorldSettings exception and baked-lighting rejection

- Fixed an overly strict SDK validation rule exposed by Models/Chair/SheenChair.j3o: SDK saves attach WorldSettings to otherwise ordinary model roots. Only this known configuration control is now ignored by validation and removed from detached instance prototypes, with or without collisions. Original model controls remain unchanged. No changes to WorldSettings itself or scene saving.
- Added explicit rejection with node/key details for ProbeLightmapControl, GiProbeVolume, local LightProbe, actual material LightMap/static/directional/direct GI/probe texture bindings, GiEnabled/UseLightMap and serialized jme.gi./jme.lightmap. metadata. Shader declarations without bound data are not rejected. Existing Sky/light/animation/empty/collision-only guards remain.
- Important compatibility: glTF occlusion textures use the LightMap slot with LightMapAsAOMap=true (PBRMaterialAdapter/PBRLightingMaterialFactory). This explicitly marked material AO remains allowed; it is not baked scene lighting. The actual SheenChair carries this AO slot. Do not remove model AO to satisfy the scene-lightmap guard.
- SDK targeted javac and native VegetationCollisionSmoke passed after this change. Fixture includes WorldSettings retention on originals, removal from collision-on/off prototypes and saved placements; actual Cornell Box and SheenChair both pass preparation, Chair with collision both off/on. Negative tests cover bound LightMap/GiIrradiance, lightmap control, reflection probe, GI volume and GI metadata; positive tests cover an unbound PBR material and explicitly marked AO. Log: engine build/world-ui-isolated/vegetation-settings.log. Existing full collision/undo/reprojection/automatic-physics checks run inside this smoke. No engine/shader implementation changes in this follow-up.
- No SDK product build/start, no user assets saved/changed, no commit/push. Rebuild and interactive SDK verification remain user-owned; keep all other pending working changes. Matching source bases and previous broader acceptance limits remain as recorded below.

## 2026-12-03 Vegetation collision option and clean-model validation — isolated checks passed

- User requested an optional independent collider for every painted instance. VegetationType now saves collisionEnabled (default false for new and legacy assets); renaming/settings preserve it. The shared add/drop/edit form exposes the option in English/Chinese. It affects subsequent strokes, not previously authored placements.
- SDK VegetationCollisionSupport validates before the add-model dialog and again before preparation: ordinary static Node/Geometry with actual triangles only. Rejects local lights (including environment lights), Sky bucket/known sky materials, overrides, custom/special spatials, animation/morphs, unsupported controls, dynamic/jointed/undefined colliders, empty and collision-only models. Reports the offending node and reason. Authored assets/materials/controls are never modified. Actual TestGame Models/cornell_box/cornell_box.j3o passed read-only preparation with the SDK's patched Minie dependency.
- Enabled preparation retains authored static shapes (groups/friction/restitution) in collision-only VegetationCollisionNode branches, with spatial-driven mass-zero bodies. If no collider exists, generates a static mesh shape. Disabled preparation strips physics only from the detached render copy. Each new placement has independent controls and independently copied shapes, including different random scales. Collision branches have no geometry and remain siblings of render geometry, so renderer instancing guards need no changes. No PBRLighting/GI/lightmap/environment shader changes.
- SceneServicesState's existing SimpleApplication physics bridge automatically discovers/removes attached vegetation controls when Bullet is available; this bridge itself was NOT modified. LegacyApplication/manual physics hosts retain explicit addAll/removeAll ownership. WorldPhysicsLifecycle no longer skips the vegetation subtree, so authored collision branches participate in admission/unload. No new automatic physics feature was added to generic InstancedNode.
- Passed: engine core vegetation tests6, JBullet automatic scene physics3, world physics lifecycle8 (17 total, zero failures/errors), including new vegetation payload admission/unload test. Engine compile passed. SDK targeted javac passed against patched Minie9.0.3. Native isolated VegetationCollisionSmoke passed actual independent bodies/scales, ray hits, disabled/generated/authored cases, persistence, automatic scene registration/removal/restoration, brush undo/redo, erase/restore, reprojection/undo, checkbox value and invalid-model reasons. Existing VegetationStrokeSmoke passed56 placements and VegetationEditorPanelSmoke passed360/720/1280 widths. Logs: engine build/vegetation-engine-tests.log and build/world-ui-isolated/vegetation-collision.log, VegetationStrokeSmoke.log, VegetationEditorPanelSmoke.log. SDK test runner now prioritizes its existing patched Minie to avoid accidentally running engine JBullet/old native Bullet classes; no SDK product build.
- Supersedes the earlier failed WorldCreationLocationSmoke fixture: switched to real TemplateWizard and actual NetBeans projectui provider, entered a filename on EDT. Assets source group, Name/Location validation, Next, target-folder retention and boundary checks now PASS. Earlier fake WizardDescriptor omitted the actual template/provider. This verifies the target chooser, not installed-SDK UI or an end-to-end Finish/save interaction. Source group/icon/menu masking changes remain as previously documented.
- No SDK build/export/package/install/launch, no user project writes, no commit/push. User still requires a later consolidated upload. Compatible bases remain engine ef7061dda / SDK f1ab4f5b plus matching working changes; unrelated world/runtime/terrain/DDS and hair/skin work preserved. Final installed-SDK interactive acceptance and previously recorded broader world/editor work remain pending.

## 2026-12-03 World wizard location and grid icon follow-up

- Fixed CreateWorldWizardIterator passing an empty SourceGroup array: it now supplies the selected project's actual Assets folder as a dedicated source group, keeping targets within Assets and excluding private world data. Ordinary Empty Scene templates unchanged. Targeted wizard source compilation passed on JDK25.
- Replaced the terrain/grass file-type icon with a rasterization of existing MIT Feather EditorToolIcon("world") grid paths. world-template.png is16x16, world-template@2x.png is32x32, both transparent. No external icon or new license. Generated with the existing Java vector renderer, not an image generator.
- Static terrain layer masks Loaders/folder/any/Actions/com-jme3-gde-terraineditor-CreateWorldAction.shadow_hidden. The old @ActionReference had already been removed, but existing generated-layer.xml still held the old folder-menu registration from incremental builds. Asset Browser standalone popup entry remains removed. New File/Scene is the intended single creation entry.
- WorldCreationLocationSmoke was added but its standalone fake-project wizard fixture still returns false from Name/Location isValid; this is NOT a passing end-to-end creation test. Latest Java compilation retries again hit unrelated unreadable JARs and process startup denial. Do not claim installed-SDK creation has passed. Need complete the fixture with a real TemplateWizard/valid file-name UI interaction and rerun, plus inspect merged-layer menu masking after the user's SDK build.
- No SDK build/export/install/launch, no user scene changes, no commit/push. User requests consolidated upload later. Preserve all existing world/deletion/terrain/resource changes and unrelated notes.
## 2026-12-03 World asset cascading deletion resumed — targeted verification passed

- Supersedes the earlier disabled-deletion checkpoint only. WorldAssetDeletion is now connected through AssetDataObject.handleDelete; ordinary non-world assets call the original deletion path. Only the entry's sibling .world-data and .world-lock are removed. Shared external models/textures are retained. Open SDK world sessions are rejected with a close-first message; prepare refuses new opens while deletion is registered. Concurrent WorldFileStore writers are protected by the existing lock.
- Shared world aliases are checked using bounded class-table inspection and streamed UTF8 reference matching. No full payload deserialization or 64MiB scan cutoff. Data is atomically staged in a reserved .j3o.world-data directory; failed entry deletion restores data and restores a missing entry from a backup captured under the save lock. Cleanup failures retain staged leftovers and propagate an error. This is not a crash-safe filesystem transaction or a guarantee against external writers ignoring SDK locks.
- Targeted final compilation of AssetDataObject, WorldEditorSupport, WorldAssetGuard, WorldAssetDeletion and WorldAssetDeletionSmoke passed on JDK25. Actual temporary-filesystem regression passed: cascade, rollback, partial entry deletion, shared world reference refusal, active writer lock and survival of shared DDS. No actual TestGame asset was deleted, saved or modified. Logs/args: engine build/world-ui-isolated/delete-compile.args and delete.args; command output WORLD_ASSET_DELETE_PASS cascade rollback partial-failure shared-world-reference writer-lock shared-asset.
- Python/Java startup recovered, but the broad SDK isolated compile still hit access-denied reads on19 unrelated source files. Do not describe the entire world/editor follow-up as validated. Earlier template registration, final map/root/ordinary-scene integrated checks and installed Asset Browser interaction remain pending. No SDK product build/export/package/install/launch. User builds SDK; preserve all other pending terrain/runtime/resource changes and unrelated hair/skin notes.
- No commit or push. User explicitly requires waiting for a later consolidated upload. Compatible base remains engine ef7061dda / SDK f1ab4f5b plus matching working changes.
## 2026-12-03 Active world/editor follow-up: NOT COMPLETE, do not push

- User explicitly said to wait for a later consolidated upload. No commit or push performed. Bases: engine ef7061dda / SDK f1ab4f5b.
- Engine adds WorldServicesState to SimpleApplication, per-world streaming IDs and optional WorldStreamingExtension/WorldTerrainExtension. getWorldServices().getStreaming(world) and getService(world, WorldTerrainState.class) configure lazy automatic runtime services. SDK LegacyApplication retains manual region mode. Full terrain suite and examples Java11 compilation passed in engine build/world-auto-final-tests.log; AutomaticWorldServicesTest four lifecycle tests include early queries, disable/restore, multiple worlds and manual-state precedence. Check final XML counts rather than older three-test logs.
- SDK working changes: New File/Scene World template wizard replaces folder popup entry; terrain cursor double-click gate cancels camera drags, keys, wheel and focus loss; Node menu exposes Vegetation Editor; region map adds bounded CPU height thumbnails and live camera/cell/heading; world terrain insertion uses selected cell placement/grid resampling and independent payloads. Inline legacy root terrain is externalized in memory, preserving transforms, on next explicit save. Duplicate-cell preflight precedes new terrain resource creation. Ordinary parent nodes retain direct attachment.
- Earlier isolated compile/input/panel/ownership runs passed. engine build/world-ui-isolated/ownership-approved.log passed actual migration, placement, index-only terrain save and unload/reload. Later changes (root legacy shortcut guard, ordinary-scene regression extension, map image assertions, preflight/resampling and template registration) still require a complete final rerun. Do NOT claim final SDK validation or installed SDK acceptance. New template annotation-layer verification did not complete.
- Read-only actual user World1 audit succeeded: 256 indexed tiles (16x16, cell span256), plus one inline TerrainQuad257 at origin/scale1 and Sky. No user file saved or changed. Compatibility migration does not split/move/delete that extra tile or replace existing index tiles; overlaps are preserved, not silently resolved. Map previews are shaded height data, not PBR material renders. Shared palette/regional authoring acceptance remains incomplete from earlier handoffs.
- Root canDestroy/canCut/canCopy guards already existed; legacy DeleteShortcut bypass was patched and WorldRootGuardSmoke added, pending final test. Runtime world detach remains allowed and releases automatic services.
- Forest meadow: user explicitly authorized bundling twelve DDS (41,944,776 bytes) and future fork distribution, then explicitly prohibited uploading now. Narrow local-materials ignore removed, notice/manifest provenance retained, label becomes Forest meadow (Poliigon). All12 existing DDS sizes/SHA256 verified. Original large images and local-mars remain excluded. These DDS are untracked local preparation, not uploaded.
- World cascading asset deletion is NOT enabled. WorldAssetDeletion.java was drafted; its AssetDataObject handleDelete hook was removed pending tests. The engine build/world-delete-check.py preparation script (streamed shared-reference checks and temporary-directory deletion tests) DID NOT run because Python startup failed. Revisit that script, transactional rollback, shared aliases/UTF8 references, open-session refusal and writer lock tests before enabling anything. Never delete actual World1 for a test.
- Local environment repeatedly denied jar/class reads and later Python/Java process startup even with approved exec. A detached source/dependency diagnostic cache exists at engine build/world-ui-isolated. Node REPL timed out/reset while copying classes; do not assume its bindings or a complete snapshot. Final compile/test attempts were blocked; do not change OS permissions/security settings. No SDK product build/export/install/launch or engine export performed.
## Compatible source revisions — 2026-12-03

- Engine implementation: `2a3eddfe37720f7b3014ae5e9a4c0bc04e2d6704` (`dev_feature_rgi`).
- SDK implementation: `4078dbb165aa25508d5ab5815713fa12e90c504e` (`master`).
- Use these implementations together. Documentation-only commits may follow.
- Acceptance remains incomplete as detailed below; a remote push does not change
  that status. Local generated SDK revisions/assets are not part of this pair.

## 2026-12-03 Fork source snapshot — acceptance remains incomplete

- This is a source checkpoint requested by the user, not final acceptance of the
  five-stage world/editor task. CDLOD remains excluded. No SDK product build,
  export, installation or launch was performed.
- World terrain creation now records a reusable surface/grid profile. Sparse
  region add/remove and its optional editor service are implemented and pass
  targeted compilation, but their dedicated atomicity, persistence and seam
  regression is still pending. Do not treat these new region actions as accepted.
- World-wide terrain rebuild, cached edge-normal topology, vegetation type asset
  opening and real controller input/close diagnostics were added. Latest targeted
  SDK compilation, rebuild and world-edit/session tests pass; the session test
  includes 75 mixed vegetation placements and a 16-region bounded-save case
  (maximum 3 captured payloads / 50,331,648 estimated reserved bytes).
- Recorded engine checks: assertion-enabled core/world tests (45, followed by a
  separate 46-test run including budget stress), terrain 14 tests, JBullet 20
  tests; native 64-tile world lifecycle/seams; 100k clustered/vegetation rendering;
  100k existing lightmap/environment bindings; 8192 baked probe-volume instances.
  The latter verifies probe residency. These are scoped checks, not full-suite or
  production-world performance acceptance. Latest complete feature-suite rerun,
  full SDK interaction, regional authoring regression and real content resource/
  frame-time measurements remain open. Shared palette authoring and automatic
  distant-proxy cooking are not delivered; auto material strokes bake weights.
- Full-core baseline issues remain documented below: 33 failures reproduced in
  independently compiled HEAD baseline. Do not alter protected lighting to mask
  them. Current SHA-256 audit: all 115 protected lighting files unchanged.
- This snapshot also includes previously present terrain macro-map/Mars-support
  sources and fog sampling edits. No new validation claim is made for those edits.
  Proprietary Mars/material pixels and generated assets stay local. SDK generated
  nbproject/project.properties changes stay local. Matching implementation revisions are recorded above. Remote publication is
  checked separately by querying the fork refs.

## 2026-12-03 World service readiness, bounded saves and distant tier — acceptance active

- Continue the same five-stage task; CDLOD remains excluded. Do not claim full SDK
  workspace or production-world performance acceptance from isolated diagnostics.
- Added WorldContentLifecycle: worker preparation, detached staging, bounded scene
  activation and service readiness before resolution/logical updates/rendering.
  WorldPhysicsLifecycle integrates SEQUENTIAL JBullet, authored controls plus cooked
  terrain heightfields; enqueue completion gates admission. Parallel Bullet is
  explicitly rejected. Cancellation, unload/reload and whole-application shutdown
  are tested. Fixed PhysicsSpace double-poll task loss and destruction cancellation.
- WorldDistantState streams optional static proxies with independent budgets,
  retains proxies while near services wait, then removes them without duplicate
  drawing. Proxies cannot own controls/lights; existing world lighting is inherited.
  Content saves invalidate stale proxies. Authoring/cooking proxies remains manual.
  Runnable TestDistantWorld and distantWorldCheck are available; no CDLOD or VT.
- SDK saves now use a bounded producer/consumer queue and commitStreaming. Captured
  geometry/image payloads are released after serialization; key publication retains
  only weak originals. Actual16region test retained at most3 payload snapshots,
  and capture cancellation left the entry unchanged. A single large tile capture
  still has a soft, nonpreemptible frame cost (observed small fixture ~18ms); no
  hard2ms promise or production-sized upload-memory benchmark.
- Actual world vegetation integration passes75mixed placements: local collections,
  cross-region insertion, persistence, unload, undo-save and redo after saved deletion.
  Fixed TerrainPatch ray-query bypass by picking through TerrainQuad. Reprojection
  preserves nonuniform scales. Intentional SDK copies renew vegetation namespaces.
- Fixed stale terrain selection after unload; Node invalidation releases logical
  update cache immediately. Fixed world activation ancestor ordering found by full
  Gradle assertions; all isolated/runtime diagnostic argument files now enable -ea.
  New SceneGraphUpdates refreshes actual ancestors before immediate SDK queries.
- Validation:45assertion-enabled core/world/GPU-instance/cluster/vegetation/cache/
  distant tests pass; isolated SDK compile, brush/diagnostic/instance/vegetation/UI/
  selection/save tests pass. Native64tile world + unique bridge, seams, nonblank
  framebuffer, teleport/unload/reload and native near/far proxy checks pass with -ea.
 18isolated Jupiter/JBullet tests passed before the final assertion strengthening;
  full Gradle core/terrain/JBullet rerun and strict100k GPU cases are being checked.
- Full core suite initially1655tests/45failures/1skip. Twelve world assertion failures
  were fixed. The other33failures reproduce against independently compiled HEAD
  baseline781core sources:29Jupiter failures plus4JUnit4 failures (material default
  GI uniforms/sort, Environment/Sky defaults, GI define count, headless ViewPort).
  Do not modify protected GI code to hide this existing baseline. Raw evidence:
  engine build/world-{complete-regression,baseline-core-comparison,
  baseline-junit4-comparison,core-assertions-check,strict-sdk-native-check}.log.
-115protected rendering hashes remain unchanged. SDK product build/export/install/
  launch remains user-owned and was not performed. No world implementation commit
  or verified push yet; compatible bases remain engine fd1d4a8feeefa79e06f79980fbbdc8b6ccb3aae0
  and SDK3ba118a9691c4858b07bb24cfb21829f41b17d4c plus matching working trees.
- Pending: full workspace input/close lifecycle and annotation-layer registration;
  world-wide terrain rebuild and shared palette authoring (single-tile world resize
  is guarded); bounded cached normal repair; dedicated vegetation type asset opening;
  performance/resource measurements. Preserve unrelated fog/Mars/SDK configuration.
  exec shells intermittently crash0xC0000005; persistent Node fs/child_process works
  for workspace diagnostics. Global Gradle cache needs approved exec escalation;
  do not bypass sandbox writes or change OS/security settings.

## 2026-12-03 Instance tools and independent vegetation — acceptance still active

- Continue all five requested stages; none of the remaining acceptance gates are
  waived. CDLOD excluded. No WorldPartition naming. All new UI follows installed
  SDK language. Protected PBRLighting/Lightmap/Probe/Environment implementations
  remain unchanged; engine protected115hash audit passed before new instance/type
  sources, and no protected file was subsequently edited.
- Scene-tree Merge / instances action supports same-parent static objects with
  ordinary/clustered instancing and geometry merge. Sources/materials/order restore
  on undo; merge preserves UV2 and transforms normals correctly under nonuniform
  transforms. Controls/local lights/local overrides/animated/transparent/grouped
  sources are rejected; direct merge additionally requires identical mesh/material,
  no source metadata/meshLODs and at most250k vertices. This is a conservative first
  tool contract, not arbitrary animated-model/light binding consolidation.
- Independent vegetation workspace has scene-tree entry/exit, project J3O drag,
  type configuration/private .j3v asset storage, multi-check types, brush camera and
  local collections. Runtime VegetationInstancedNode extends ClusteredInstancedNode.
  Mixed painting, mesh/terrain/tag/height/slope filters, spacing, stable IDs, erase,
  reprojection and ordinary-object conversion/undo have actual isolated passes.
  Collision queries skip whole vegetation subtrees. Remaining: world-specific
  save/unload/undo integration, input/close lifecycle and platform registration QA.
- Latest isolated SDK javac passed all new sources. Numeric merge/picking/UV2/light
  inheritance/J3O/exact undo passes; vegetation numeric/type-assets operations pass
  with56actual placements; real EDT360/720/1280 and220/480-height layouts, scrolling,
  multi-check and SDK drag flavor pass. Ordinary AnimationEditorSmoke also passes
  with the minimal standalone NetBeans runtime. See build/world-editor-check logs.
- Engine Java11/examples compilation, terrain14tests and core32tests pass. Native
 100k PBR clustered and vegetation GPU/legacy image/count/lifecycle checks pass.
  World64tile/native seam/light inheritance/readiness and nonblank frames also pass.
  These do not establish65km performance, resource cleanup, installed SDK acceptance
  or full five-stage delivery. No SDK product build/export/install/launch, engine
  export, world commit or verified push. Compatible bases engine fd1d4a8... / SDK
 3ba118a... plus matching uncommitted work; preserve unrelated Mars/fog/nbproject files.
- Terrain additions now reject a cross-tile dab with different layer definitions
  before changing pixels, invalidate unloaded targets, clear stale texture maps,
  use world-root brush outlines and block legacy renaming of world-owned immutable
  weights. Pending: full palette management, world-wide rebuild, budgeted normals,
  per-object save capture and full workflow acceptance. Collision/far scheduling
  and performance gates still require implementation.

## 2026-12-03 Earlier world/editor checkpoint — superseded by the entry above

- Continue all five user-authorized stages to acceptance; CDLOD excluded. World
  J3O/terrain integration remains active. Clustered merge tools, independent
  vegetation and collision/far/budget acceptance are not delivered. Current evidence
  ledger: sibling engine docs/WORLD_EDITOR_IMPLEMENTATION.md, latest checkpoint.
- New WorldEditorSupport/EditSession/Panel/RegionMap/TopComponent accompany Scene
  Composer. CreateWorldAction generates indexed terrain on a worker. Asset Browser
  offers creation and hides private trees. World close/save waits for atomic
  publication; concurrent edits retain dirty. World children inherit root lighting.
- Cross-tile brush/settings/tool and read-only diagnostics exist. Numeric masks,
  falloff/stamp/slope-height filters/weights/atomic-dab/exact-undo checks pass;
  diagnostics reject mixed revisions. Automatic material brush bakes a slope blend.
  Shared FeatherMIT20px icons back TerrainIcons and world tools. Region layout
  passes360/720/1280 actual drag/action/paint/busy tests. Snapshot/session tests pass
  concurrent height/paint edits, PNG independence, immutable history and failures.
- Matching engine WorldTerrainState joins LOD/neighbours and reconciles boundary
  frames before displaying new tiles; native64tile world test and14terrain tests
  pass. GPU InstancedNode100k PBR parity passed earlier. Protected115source/resource
  hashes unchanged; never modify existing light/GI/PBR/environment implementations.
- Latest source moves world PNG weights under entry .j3o.world-data, excludes
  private trees from the import watcher, and uses strict entry loading. Recompile
  and rerun watcher/session/UI checks for these latest changes before claiming pass.
  Installed SDK workflow remains untested; do not build/export/install/launch SDK.
- Preserve prior Mars/fog/nbproject work. Compatible bases engine
  fd1d4a8feeefa79e06f79980fbbdc8b6ccb3aae0 / SDK
  3ba118a9691c4858b07bb24cfb21829f41b17d4c plus matching uncommitted work.
  No new world commit, verified push, SDK product build or engine export.

## 2026-12-03 World/editor implementation IN PROGRESS

- Active five-stage scope and required acceptance gates are in sibling engine docs/WORLD_EDITOR_IMPLEMENTATION.md. World J3O, terrain tools, instancing, independent vegetation and joint runtime validation are NOT delivered yet. Continue until acceptance. CDLOD explicitly deferred; no WorldPartition class/editor names. Agreed instance names: InstancedNode, ClusteredInstancedNode, VegetationInstancedNode. All new UI follows SDK language configuration, including English-only SDK distributions on Chinese Windows.
- User's strict protection applies to ALL stages: do not modify existing Lightmap, Light Probe Volume, PBRLighting or EnvironmentLight implementation/shaders. Integrate with existing APIs and retain/split incompatible geometry. Engine environment/light/PBR source hash check reports115files unchanged. Existing Lemur/dual-GUI and coding/scene Agent backlog remains a separate plan, not part of this implementation.
- SDK work so far: AssetDataObject.loadAsset checks world-owned J3O class-table marker before instantiation. WorldAssetGuard inspects a bounded8MiB header, including copied payloads outside reserved directories. AssetDataNode uses a cheap reserved-directory hint for actions; header IO is not performed while constructing EDT popup/preferred actions. New WorldEditorMessages uses existing installed-SDK locale selection with English/Chinese bundles. Isolated WorldAssetGuardSmoke source/compile added; compile and execution still pending at this checkpoint. No claim that every editor route has completed acceptance.
- Engine foundation has eight passing world tests and22passing GPU Scene tests; standard InstancedNode groups now feed GPU per-instance culling with atomic legacy fallback, and basic8192-instance native image/count/clone/J3O checks pass. Extended dual-view/shadow diagnostic pending. Existing gpuSettingsCheck and terrainIndirectLightingSmoke pass. See engine DEV_HANDOFF for actual logs and limits.
- Next required SDK work: safe world creation/open routing and manual region workspace; preserve ownership, source assets, dirty state and undo; save detached scene-thread snapshots via engine WorldFileStore on workers, preserve concurrent edits, pin unsaved content; prevent standalone internal-payload edits. Do not simply open a runtime root and let ordinary entry-only save discard edits. Terrain/instance/vegetation tools and complete joint scheduling acceptance remain pending.
- Compatible bases: engine fd1d4a8feeefa79e06f79980fbbdc8b6ccb3aae0 / SDK3ba118a9691c4858b07bb24cfb21829f41b17d4c plus matching work. No SDK product build/export/package/install/launch, engine export, world implementation commit or verified push. Preserve Mars assets/templates and unrelated nbproject/project.properties.

## 2026-12-03 Local Mars terrain conversion and whole-tile surface maps

- User supplied Mars Environment v1.5.unitypackage and requested a detailed terrain template without a usable Unity Editor. Read the package without running Unity or executing its scripts. Source TerrainData is Unity5.0.2f1, 4097x4097 samples, 1200x1200 horizontal units, height normalization100; three2K ground sets and4K coverage/color/normal maps. Original Blinn-Phong shading is approximated as nonmetallic PBR; no claim of identical Unity lighting, sky, particles or post effects.
- Engine terrain-only optional TerrainColorMap/sRGB and TerrainNormalMap/linear use whole-tile mesh UV independently of repeated layer maps. Strength defaults1, absent maps compile out, requires TerrainSurfaceFeatures; zero strengths restore original layer values. Ordinary and array Forward/Deferred share the path. No geometry, shared PBR/GI/renderer or Vulkan changes. Full usage and restoration in TestTerrainSurfaceFeatures Javadoc and docs/TERRAIN_UNIQUE_SURFACE_MAPS.md.
- SDK adds an optional Mars environment (local) template only when all resources exist. Three paintable layers preserve normalized source coverage; copies project-owned DDS and editable PNGs, retains original height proportions at width1200/gain1. Built-in template label no longer promises four layers. Macro maps follow tile UV and do not rebake on sculpting. Texture usage includes the extra maps. Asset root now resolves through FileUtil.toFile instead of relative FileObject paths. tools/terrain/prepare-mars.py and pinned requirements reproduce conversion; all original/derived Mars pixels, heights, previews and manifests live in Git-ignored templates/local-mars. No redistribution authorization established; do not push these pixels or distribute SDK builds containing them without asset rights.
- Diagnosed original height X-major axis ordering and image/normal direction using height.bmp correlation0.99966 and unique normal slope correlations0.812/0.823 after axis/orientation correction. Converter transposes heights and reflects image rows/tangentY together for jME UVs. Independent check of all16,785,409 source heights: max reconstruction error0.00076294 world units; coverage RGB sums255 exactly;14 DDS hashes/sizes pass, total75,499,504 bytes. Normalized blending and triplanar cliff projection approximate the source custom blend/XY projection; roughness0.92-0.2*sourceAlpha is an explicit approximation, not measured PBR data.
- Actual verification: final isolated SDK compilation, EDT choice/previews/resampling pass; all six available templates pass ordinary and array OpenGL4.3 DDS/mips/linear-data/J3O checks, including Mars at1025 samples across1200 units and preserved4K macro maps. Expanded runnable engine example compiles at Java11 source level;38 surface cases each Forward and Deferred pass, including known macro color/normal values and zero-strength restore. Native diagnostic PNGs now encode linear offscreen readbacks to sRGB. No full4097-mesh interactive/installed-SDK acceptance, cross-platform GPU or performance claim. Initial diagnostics lacked a real NetBeans filesystem; explicit LocalFileSystem now isolates writes in generated test projects, and template assetRoot rejects nonlocal roots. Stray assets from earlier diagnostic attempts moved from engine/Textures to ignored engine/build/mars-diagnostic-stray-textures.
- Evidence: SDK build/mars-inspection/{prepare-oriented.log,conversion-validation.json,final-ui.log,final-ordinary.log,final-advanced.log}; SDK build/terrain-templates-9c8ea4537f074068a1d4224342268cd8 contains native images/classes/args. Existing native libraries reused with ExtractNativeLibraries=false because this Windows session rejects default extraction-directory ACLs. Sources and generated private resources remain local, uncommitted. Compatible bases: engine fd1d4a8feeefa79e06f79980fbbdc8b6ccb3aae0 / SDK3ba118a9691c4858b07bb24cfb21829f41b17d4c plus this matching work. User must refresh engine export then build SDK. No SDK build/export/package/install/launch or engine export; unrelated fog edits and SDK nbproject/project.properties preserved.
- Large-world answer: existing TerrainGrid/TerrainGridTest demonstrate camera-driven tile loading/cache;64x64 tiles of1024 units span65.536km. That is not a complete SDK large-world authoring/save/collision/far-field system. No65km world generation or VT/Vulkan work implemented in this task. Do not obtain new world content merely by stretching the1200-unit Mars template.

## 2026-12-02 Fork submission source checkpoint

- Compatible implementation revisions: engine eecaea481e24c7620b9f44157383a87aceb664f0; SDK 5cf909dfdc8d54e250e2a8f783719517fe93294e. Documentation-only commits may follow these revisions.
- Terrain reopen/cache-clone normal restoration is verified by the full terrain test suite (9 tests, zero failures), examples compilation, read-only inspection of TestTerrain2.j3o and native before/after captures. Existing scenes can be reopened after updating the engine binaries; no recreation or rebake is required for this fix.
- SDK product build/export/install/launch was not performed. The user must refresh the engine export and rebuild SDK. Proprietary local Poliigon pixels and generated diagnostics are excluded from both commits.
- These source revisions are committed. Remote publication is pending verification; do not infer successful publication from this checkpoint alone.
## 2026-12-02 Terrain reopen/cache-clone seam repair and requested fork submission

- Fixed TerrainQuad only: read and cloneFields now schedule one-time normal restoration after the complete hierarchy/world bounds update. TerrainPatch mesh regeneration lost repaired border normals; the previous eager read repair ran before final hierarchy and did not repair the later model-cache clone. Elevated terrain could also be excluded by the old finite restoration box. Root restoration resets neighbour caches and updates every patch/edge before rendering. No serialization-format, height, UV, texture, collision, PBRLighting, shared renderer or GI/Lightmap change for this fix.
- TerrainNormalRoundTripTest adds actual normal-buffer regression cases for unit/nonuniform scale, elevated terrain and direct cache-style clone. Elevated/clone failures were reproduced before their fixes. Final full terrain suite9tests/0failures/0errors and actual examples Java11 compilation pass. The user's TestTerrain2.j3o was read without modifying it: reconstructed vs reopened normals match all66049 unique vertices exactly (max0); boundary deviation reduces1.3687 to fresh-terrain0.1087, not claimed universally zero. Native same-camera before/after images show the central seam removed. See engine docs/TERRAIN_REOPEN_SEAMS_2026-12-02.md and ignored build/terrain-seam evidence.
- The user explicitly requested SDK and engine code pushed after the fix. Existing SDK Android/import/terrain changes will be preserved in submission. Diagnostic assets/logs/cache files and the proprietary local Poliigon pack are excluded. No SDK product build/export/install/launch or engine export performed. Push and compatible source SHAs must be verified and recorded in a follow-up checkpoint before claiming completion.

## 2026-12-02 Local forest meadow, distant detiling and detailed-normal regression

- Completed a local optional Forest meadow (Poliigon local) template using user-provided GroundForest003 and GrassPatchyGround4585. Four paintable layers, shallow procedural256-unit meadow,2K/12mip DDS, correct Gloss-to-Roughness conversion, linear OpenGL normals, BC4 microheight, source-keyed arrays and8x anisotropy. Twelve local DDS total41,944,776 bytes. Proprietary pixels/manifest are narrowly Git-ignored; template availability checks the complete pack. It is not CC0 or authorized for public fork redistribution. Reproducible SDK tools/terrain/prepare-forest-meadow.py accepts a source root and optional CLI path; Python is preparation-only. No user source image or scene was changed.
- Added optional terrain-only TerrainDetileFar (false by default; requires TerrainDetile), enabling stochastic rotation/offset/triangular blending for both near/far scales. Local meadow opts in and uses reduced-range POM12steps/12units; other public preset defaults retained. TerrainMaterialSupport carries source anisotropy into rebuilt arrays. Existing shader variants do not gain extra stochastic reads while disabled.
- TerrainNormal's UV derivative basis now normalizes its axes orthonormally with handedness, avoiding axis attenuation under nonuniform scaling. Terrain already has3-component Tangent/Binormal buffers; current terrain shading uses derivatives/signed triplanar frames instead of inTangent. No shared PBRLighting, GI/Lightmap, post or renderer code was modified. Godot Terrain3D shader/samplers/dual scaling and local UE5.6 landscape compiler were inspected read-only; UE4.27 docs distinguish normal mapping, height blending and optional geometric displacement. See engine docs/TERRAIN_FOREST_MEADOW_2026-12-02.md / SDK docs/TERRAIN_FOREST_MEADOW.md for exact findings/files/usage.
- Corrected only the diagnostic PNG display encoding: offscreen reports framebuffer sRGB=false with linearized textures. A known linear0.5 gray probe read127 and now encodes187 for an sRGB viewer. This explains dark diagnostic captures, not proven user-SDK display behavior; no exposure was changed. Eleven local captures include normal/POM/detile on/off, overview/near/mid/far and gray probe.
- Validation: actual engine Gradle examples compilation with Java11 source passes; isolated SDK compile/settings/wizard passes with6local choices; native local template DDS/J3O/keyed-array/BC4/anisotropy passes. New TestTerrainTexturedParity compares every64x64pixel in36cases under direct/sky/combined lighting, horizontal/vertical/nonuniform transforms against an independent PBR quad with analytic tangents; legacy and optional terrain paths pass max2/255, mean0.05/255 (observed last max1/mean0.009). Isolated old derivative-frame resource fails (first direct max4/mean0.280), establishing regression coverage. Initial TerrainPatch-based PBR reference was replaced rather than treating its tangent lifecycle as a shared-renderer bug. Forward/Deferred surface variants and terrain EnvironmentLight/GI/Lightmap regressions pass. Runtime examples/documentation contain Chinese usage steps. Raw evidence: engine build/forest-meadow and build/terrain-template-src/forest-meadow-screens.
- User must refresh engine export and rebuild SDK for the new terrain shader flag/basis; no SDK product build/export/package/install/launch, engine export, commit or push performed. Compatible source remains engine d065de0b7 / SDK080e210e plus current terrain changes; unrelated working-tree work preserved. Installed SDK, otherhardware/OS/mobile, measured performance and matching reference-game art remain unverified. Grass/tree geometry and true tessellation/displacement remain outside this template.

## 2026-12-02 Terrain table asynchronous thumbnail invalidation

- TerrainTexturePreviews now installs an icon property listener per renderer button and invokes the owning JTable repaint callback on EDT. A table renderer is a paint stamp, not a live child; setIcon alone updated cached buttons without invalidating the displayed cells, so resize/focus changes previously revealed the thumbnails. Remove/clear detach listeners before cancelling previews. No timer, polling, engine shader or shared TexturePreview change.
- TerrainEditorTopComponent supplies textureTable::repaint. Source compilation and tools/verify-terrain-texture-previews.ps1 passed: 12 concurrent real DDS icons, EDT JTable dirty-region invalidation, actual AWT table painting and listener cleanup. Diagnostic script writes UTF8 argument files without BOM for Windows PowerShell. Evidence: engine build/terrain-template-src/preview-refresh-test.log and SDK build/terrain-dds-refresh.png. No SDK product build/export/install/launch; user rebuilds SDK. This fix is editor-only and does not require another engine export.
- Terrain visual quality remains open. The user's screenshot is not accepted as reference-quality art. Main grass_ground source is sparse/brown; do not assume every Poly Haven asset suits lush grassland. GBuffer terrain normals are world-space, so +Y ground is green; SDK GBufferPreview.frag displays abs(value)/(1+abs(value)), not tangent-normal RGB encoding. That does not prove normal detail/lighting quality. Read-only disk inspection currently finds TestGame Scenes/TestTerrian.j3o is still a Yosemite template (last saved17:47), unlike the shown grassland; user was asked to save/provide current scene before diagnosing parameters or editing it. No user scene modified. Preserve the ongoing terrain quality request.
- Source files in this fix: jme3-terrain-editor/src/com/jme3/gde/terraineditor/{TerrainTexturePreviews,TerrainEditorTopComponent}.java; tools/tests/TerrainTexturePreviewsSmoke.java; tools/verify-terrain-texture-previews.ps1; this handoff. Engine base d065de0b7 and SDK080e210e plus existing uncommitted work remain the pair; no commit/push performed.

## 2026-12-02 Terrain surface features and fifth grassland template

- Optional terrain-only surface path now exposes fixed world tile size, per-layer normal/detail/roughness/AO controls, normalized/height blending, macro color variation, distance dual scale, near stochastic tiling and bounded near POM. Existing materials keep TerrainSurfaceFeatures=false and legacy ordered weights. New templates opt into world/height/macro/dual/detail; POM and detiling default off because they add reads. No geometry displacement, grass/tree instances, POM silhouette or self-shadowing. Shared PBRLighting, GI/Lightmap libraries and renderer unchanged. Full usage, defaults, fallback and exact file inventory: engine docs/TERRAIN_SURFACE_TEMPLATES_2026-12-02.md.
- SDK terrain module adds Height texture column, height-array authoring, per-layer world-unit scaling, scrollable surface controls and settings undo/redo that preserve unrelated lighting parameters. Grassland basin is a fifth four-layer procedural height preset with a nearly flat center and outer hills. Original new grass_ground/aerial_grass_rock 2K maps are in D:/MyDowns/TerrainTextures/*_2k/textures; official API MD5 and local SHA-256 validated. Only processed 36 DDS (9 sets x color/normal/packed/height), ~120MiB, are bundled with notices/source manifests. New project copies use Textures/TerrainTemplates/v3. Editable weights remain PNG. Old scenes are not automatically migrated.
- Windows JDK25/OpenGL4.3 isolated validation passed: current editor source compile; five-template EDT choice/previews/resampling; surface values/defaults/undo; all36 DDS terminal mip texels and hashes; all five ordinary and Advanced templates with four DDS channels and J3O/keyed-array round trips; 30 surface-feature cases each Forward/Deferred with known blending/fallback/material values and ordinary/array parity. TestTerrainSurfaceFeatures is a runnable example and Gradle smoke task. Installed SDK, other hardware/OS/mobile and reference-quality art/performance remain user acceptance; captures are functional checks, not a beauty-render guarantee. The user builds SDK after refreshing the engine export; no SDK product build/export/package/install/launch or commit/push performed. Engine d065de0b7 / SDK080e210e plus matching uncommitted work remain the compatible source pair; unrelated local changes preserved.

## 2026-12-02 Advanced terrain default, terminal mip repair and normal frames

- Creation now offers Use AdvancedPBRTerrain, checked by default in both terrain creation entry points. Uncheck for ordinary PBRTerrain; Use legacy material takes precedence and temporarily disables the Advanced checkbox. Template height data/weights remain identical. Advanced layer color/normal/surface selection, adding/removing layers and scalar/painting paths use the existing controls. Array replacement is atomic on compatible inputs; mismatched size/format/mips are reported without partially replacing the material. Normal/surface inputs are cloned into linear data space. Existing saved materials are not automatically converted.
- Arrays use the new engine TerrainTextureArray, which retains keyed source Texture2D layers and rebuilds array pixels on J3O load. DDS compression/mips and per-source keys are preserved without embedding a second giant pixel payload in J3O. This requires a refreshed engine export including that terrain class before the user rebuilds SDK. No SDK product build/export/package/install/launch performed.
- Confirmed black-stripe cause: the generated BC1/BC3 2x2 mip had a black padding row. CPU decoded gravelly_sand-color mip10 as two brown pixels plus two black pixels; GPU readback R minimum was 0. Both the original shadows-disabled scene and isolated ordinary/Advanced terrain reproduced stripes at minification. Normal UV sampling/fixed valid mips eliminated stripes during diagnosis. All 21 bundled DDS terminal mips were re-encoded as edge-replicated 4x4 blocks, preserving the 2K base and 12 levels; SHA-256 manifest and NOTICE were updated. The final GPU mip10 had minimum R145 (no black texels) and the regular stripe pattern disappeared. This corrects earlier shadow-acne/missing-control-PNG hypotheses for this particular artifact.
- New textures copy to Textures/TerrainTemplates/v2 so other-machine v1 caches are not silently reused. Blank terrain uses a bundled DDS base directly instead of generating dirt.jpg, avoiding a separate source-removal/import prompt. Independently, 15 TestGame assets/Textures/TerrainTemplates/v1 DDS files matching old template hashes were repaired in place; original bytes are backed up under .before-terminal-mip-fix in that folder. Edited/nonmatching assets were left untouched. Restart/reload the scene to discard already-uploaded old mips; lost alpha PNGs from the earlier importer bug still require template recreation or an original backup.
- Terrain-only shader fix: signed, right-handed world triplanar projection frames and per-plane normal reorientation replace mixing unrelated tangent-space normals. UV normals use a derivative frame with a finite fallback instead of the negative-Z singularity. Neutral normal maps preserve geometry normals under rotation/nonuniform scale. This changes triplanar tiling to continuous world-space coordinates, including across patch boundaries; existing triplanar scenes may need tiling adjustment when world scale is not one. PBRLighting, shared PBR/TriPlanar/Tangent libraries and renderer source were not edited for this work. disp/parallax remains unsupported by these changes.
- Validation: JDK25 isolated source compilation and EDT default/legacy-disable/restore/selection/preview checks passed. All 21 DDS 2x2/1x1 color blocks pass the black-padding regression. Four Advanced templates pass real OpenGL4.3 rendering, source DDS/J3O restoration, linear normal source restoration, array layer removal/replacement and small serialized-size checks. TestTerrainMaterialParity passes 36 PBRLighting/ordinary/Advanced comparisons (direct/sky/combined; horizontal/negative-Z; UV/triplanar; nonuniform scale) within 2/255 per channel. The existing terrainIndirectLightingSmoke passed all Forward/Deferred sky, probe and Lightmap cases after changes. Installed SDK interaction and non-Windows hardware remain user acceptance. Test commands: tools/verify-terrain-templates.ps1; engine :jme3-examples:terrainMaterialParitySmoke and :jme3-examples:terrainIndirectLightingSmoke.
- Source pair: engine d065de0b7 and SDK 080e210e plus current terrain work. Full file inventory is in the engine docs/TERRAIN_ADVANCED_FIX_2026-12-02.md. No commit/push was requested or performed. Other local Android/import/editor changes are preserved.

## 2026-12-02 Terrain layer concurrent DDS thumbnails

- Root cause of almost-empty Surface layers thumbnails: all table buttons shared one TexturePreview, whose latest-selection contract cancels each previous request. TerrainTexturePreviews now owns one preview per button; replacing a texture cancels only that button's request. Table rebuild, layer removal and editor closure clean up previews. No shared preview/rendering implementation changed.
- Surface layers now displays wrapping RGBA packed-map guidance. Surface map holds R AO, G roughness, B metallic, A emission mask; scalar columns multiply these channels. Templates use roughness from supplied maps, nonmetallic B=0 and neutral AO=1 where absent. Material disp maps are not sampled by ordinary PBRTerrain; terrain R16 geometry heights are independent.
- JDK25 isolated compilation passed. CPU/EDT test loaded twelve real bundled DDS images concurrently and verified all twelve buttons received icons (TERRAIN_DDS_PREVIEWS_PASS). Reproduce with tools/verify-terrain-texture-previews.ps1 against available SDK dependency JARs/tool resources. No SDK build/install/launch. This is SDK-only and does not need a new engine export beyond the earlier terrain shader work.
- User tested the terrain black stripes with shadows disabled, so the prior shadow-acne hypothesis is unconfirmed and should not be repeated as a diagnosis. Stripes remain unresolved; further reproduction should isolate terrain LOD, normals, texture minification/triplanar sampling and duplicate geometry without presuming DDS compression is responsible.

## 2026-12-02 Preserve editable terrain weight PNGs

- Confirmed the reported TestGame template-st-helens UUID has only three .png.dds outputs left under Textures/terrain-alpha, while the material refers to .png. The external filesystem import watcher mistook generated weight maps for external image imports and removed the sources after conversion. This is not the R16 template height data or bundled DDS PBR surfaces.
- The automatic watcher now excludes the terrain tools' reserved Textures/terrain-alpha subtree, including delayed folder scans. Explicit import actions and ordinary image conversion are unchanged. ModelTexturePreparation already excludes terrain AlphaMap parameters. Regression coverage creates a terrain weight PNG under an active watcher while a normal external PNG still converts. JDK25 isolated compilation and verify-external-asset-import.ps1 -ClipboardOnly passed (INTERNAL_ASSET_COPY_PASS), checking terrain PNG retention, absence of its DDS output and ordinary PNG-to-DDS conversion.
- Existing removed PNGs are not reconstructed by this source change. Recreate the affected template after the user rebuilds SDK; manually painted masks require their original PNG backup for exact restoration. DDS files are preserved. No engine export is required for this watcher fix; no SDK build/launch or external project mutation was performed.

## 2026-12-02 Offline multi-layer terrain templates and Paint target

- Heightmap now offers Built-in template: Desert dunes, Grand Canyon, Mount St. Helens and Yosemite Valley. Each installs four ordinary PBRTerrain layers with slope/height/noise weight masks, 2K color/normal/packed-surface DDS and 12 mip levels. The first three named geographic landscapes use cropped USGS DEM; Desert dunes is procedural. Module resources live under jme3-terrain-editor/src/com/jme3/gde/terraineditor/templates. See NOTICE.txt and both SHA-256/source manifests. Height previews are shaded elevation overviews, not target-quality beauty renders.
- Shared DDS add about 75 MiB; height data/previews add about 2 MiB. Creation copies used textures to project assets/Textures/TerrainTemplates/v1 and creates editable PNG weight masks in Textures/terrain-alpha. Source JPG/EXR and raw DEM downloads are not bundled. The layer texture chooser already accepts DDS. Templates use triplanar mapping; size/spacing come from Terrain Size, and Height gain scales relief. Templates require ordinary PBRTerrain and override the legacy checkbox. Original Flat/Image/Hill paths remain available.
- In Surface layers select a row before painting. The selected row and its texture buttons stay highlighted, and the bold Paint target label names the selected layer or requests a selection. This changes editor presentation, not renderer code.
- Isolated JDK25 compilation and EDT checks passed for selected row/button highlight, deselection hint and all four height/preview choices. NVIDIA OpenGL4.3 checks passed for four materials, DDS mip chains/linear data and J3O save/reload; the final rerun also checks all overlay channels are used. Reproduce with tools/verify-terrain-templates.ps1 after updating engine exports. No SDK build/package/install/launch was performed. Installed-SDK creation/painting and appearance acceptance remain user-run; examples are artistic layered presets and do not claim to reproduce reference screenshots exactly.
- Compatible source baseline: engine d065de0b7 plus the uncommitted PBR terrain indirect-lighting/packed-map changes described below; SDK baseline plus this change. A refreshed engine export is required for those terrain material slots, and the user builds the SDK. No commit or push performed for this work.

## 2026-12-02 Apply import options to the same asset type in a batch

- External file drop/paste and disk-watch import retain choices only inside the current import invocation. The optional Apply to Same Type button reuses validated model, standalone DDS texture, or audio/media options for the remainder of that category; OK still affects just one file. Texture output dimensions, mipmaps and source retention are reused exactly. Linked model dependencies stay in the model conversion path.
- Explicit multi-model Convert to J3O also reuses confirmed options within that action and project, respecting project-relative material sources. Model editor auto-detection remains per model unless the checkbox is explicitly changed. Existing cancellation and overwrite behavior is preserved.
- Targeted JDK 25 compilation and ExternalAssetImportSmoke passed, including a mixed model/texture batch, unchanged OK behavior, two independent batches, cancel, and destination conflict. A separate native MP3/texture fixture verified the audio category and a fresh second invocation. No engine revision or JAR export required. No SDK build or launch performed.

## 2026-12-02 PBR terrain surface parameter authoring

- Ordinary PBRTerrain Surface layers now exposes a linear RGBA Surface map (AO, roughness, metallic, emissive mask). Optional maps count toward the texture budget and are cleared with the layer. Roughness and metallic sliders multiply texture values. Narrow workspaces scroll the action row and table.
- Layer settings exposes linear HDR emission and per-layer triplanar projection. Material / help exposes environment lighting, normal convention and specular AA controls. Material changes run on the scene thread and mark the scene dirty.
- JDK 25 isolated Java compile and native Swing at 360/720/1280 px passed. Offscreen engine smoke verifies all packed channels. SDK builds belong to the user. Refresh the engine export with the updated PBRTerrain.j3md before building the SDK.

## 2026-12-02 Terrain workspace sidebar and brush cursor

- Terrain actions now occupy a width-adaptive left sidebar with independent vertical scrolling; tabs fill the right side.
- The terrain-following primary brush outline preserves tool colors, accounts for translated terrain height, draws without reading or writing scene depth, and hides on an invalid hit. Isolated JDK 25 compilation, native Swing dock layout (360/720/1280 px and short heights), and brush hit/miss, translated height, color and overlay state checks passed. Installed SDK viewport acceptance remains user-run.

## 2026-12-02 Terrain wizard help scrolling

- Terrain Size and weight-map help wrap to the available width and scroll vertically when clipped by the NetBeans wizard. Input controls stay in view. Verified on JDK 25 Swing at constrained and standard panel sizes, including scrolling to the last line. SDK build remains user-run. No engine change or JAR export required.

## 2026-12-02 Android module compile dependency

- AndroidBuildUpgrade uses OpenProjects and ProjectOpenedHook from the NetBeans projectuiapi.base module. Declare the direct module dependency so the SDK compiler resolves both classes and the ProjectServiceProvider processor can register the project-open hook.
- Reproduced missing classes with the previous declared classpath. Isolated JDK 25 compilation of the entire Android module and generated ProjectOpenedHook registration passed with the dependency present. Full SDK build remains user-run. Engine revision d065de0b7 requires no source or JAR changes for this SDK-only fix.

## 2026-12-02 Verified fork submission checkpoint

- SDK implementation 5b83d7518944bbbc715683e70f4539854879ed40 on master and engine source 9e6e3b285f56f646b7408991c39ed985cd017ade on dev_feature_rgi were pushed to https://github.com/lm165678/jmesdk and https://github.com/lm165678/jmonkeyengine. Their exact origin branch SHAs were read back and matched. Documentation-only checkpoint commits may follow these revisions.
- SDK includes the terrain workspace/rebuild/language/standard-material work, cursor and Spawn fixes, and the preserved Android dependency/local-Gradle/API requirement work. Engine changes in this submission are discussion archives and handoff notes; its runtime source is unchanged from 99f67125407d164fd30454cdc4a5ce066dfa0028. Existing engine exports support this SDK work; no new engine export is required for these editor changes.
- Read the SDK handoff's terrain sections for actual validation and constraints, including standalone TerrainQuad assets needing a stable enclosing scene Node for resize, unsupported custom child/control cases, unchanged advanced material-array authoring status, and installed-SDK Rebuild/Exit acceptance still pending. Isolated JDK25, Swing, native OpenGL/Bullet, persistence and resampling/undo checks passed. No SDK product build/export/package/install/launch was performed. The user rebuilds SDK.
- Included all then-current authored tracked and nonignored local files in both repositories, including independent Android work and the foliage/RHI archives. Generated build/log/native-cache outputs remain ignored. Initial Windows Git/helper process failures were recovered; push success here is based on verified remote SHAs, not on those failed attempts. No credentials were placed in source or this handoff.
## 2026-12-02 Terrain completion constraints and submission scope

- Final rebuild guard also rejects a standalone TerrainQuad that is itself the saved asset root: first add it under a normal scene Node and rebuild the terrain child there. This keeps the asset/request root stable through undo instead of leaving save bindings pointing at the detached old object. No silent standalone-root replacement is claimed. Resize remains a normalized resample/stretch of one tile, not cropping/extending adjacent world regions.
- Final UI labels use TerrainMessages for the legacy checkbox/tooltip and resize dialog, following installed SDK translations with English fallback on English-only SDKs. UI checks cover both resource strings and the English-only-on-Chinese-OS selection rule. The language resolver and resources do not alter the JVM locale.
- Final full isolated compilation, generated bridge registration, Swing and native rebuild/persistence checks passed at ignored build/terrain-workspace-98d97fdca39f4d5db5eec8c0e058b533. A subsequent UI/compile rerun covers the additional standalone-root guard. Native rebuild assertions include known height-ramp up/downsampling, rebuilt Bullet shape, dimensions, placement, layer material/metadata, parent order, undo/redo identity, disabled LOD state and invalid-input preservation. Packaged SDK modal Rebuild/Exit flows and non-Windows remain user acceptance after rebuild.
- User explicitly requested committing/pushing the local SDK and engine to their origin forks after completion. Submission includes the pre-existing Android configuration/dependency changes and source tests, SDK version metadata and engine discussion archives as well as this terrain work; generated build/runtime outputs remain ignored. No SDK product build is authorized or performed by that submission request. Verified source revisions are recorded in the submission checkpoint.
## 2026-12-02 Terrain workspace, standard materials and reversible rebuild

- Creation defaults to Common/MatDefs/Terrain/PBRTerrain.j3md (dirt base layer, roughness 0.85, metallic 0). User requested neutral UI wording: Create terrain, without PBR labels. The only material opt-out is Use legacy material / 使用遗留材质, unchecked by default; it creates TerrainLighting with WardIso=false and Shininess=32 (Phong workflow). Both Explorer creation and the terrain-editor wizard propagate the option. Existing scenes are not automatically converted. TerrainMessages follows the installed SDK window-system locale, including branding, with English fallback for English-only SDKs on Chinese Windows; it does not change global locale. Chinese and English label resources and locale selection are checked.
- Wizard adds resolution presets, positive finite vertex spacing, footprint/LOD explanations, valid power-of-two terrain/patch inputs, a clearer height-source page and a weight-map resolution page with memory/coverage explanations and validation. The height-source step now publishes its newly selected/generated heightmap rather than the prior value. Terrain/texture keys are project-relative (no leading slash), allowing the normal J3O portable-texture saver to accept them. New layers reuse a project base texture instead of an SDK-only dirt key.
- Terrain editor now has responsive, uniformly sized 20px Feather-style MIT Java2D tool icons and Brush / Surface layers / Material-help tabs. The original meaningless editable blank table column is a read-only layer label. Texture buttons show Choose/Embedded rather than empty controls and rebuild previews after scene/layer changes. The table adds tiling, roughness and metallic; legacy terrain keeps its diffuse/normal naming and disables unsupported scalar cells. Ordinary PBRTerrain supports albedo/normal textures and scalar roughness/metallic; this is NOT an AdvancedPBRTerrain texture-array/MRAO authoring implementation. Sampler availability reserves alpha maps and the standard material's BRDF/reflection inputs. New scalar edits are render-thread undo operations. Texture updates and row snapshots are queued rather than blocking EDT.
- Exit terrain routes the same live root and asset back through an optional SceneComposerOpener service; no disk reload. The new service registrations were generated in isolated annotation processing. Re-entering the terrain editor while its old request closes no longer cleans the replacement controller. Material/brush targeting uses the selected terrain root rather than a first-found terrain elsewhere in the scene. Full installed-window switch/close behavior still needs user acceptance.
- Resize / Rebuild is an editor action for TerrainQuad roots: choose mesh quads, patch quads, local width and depth. Bilinear height resampling retains normalized layer coverage and the existing material/weight textures; placement, root metadata, lights and supported controls are preserved. LOD and static collision are rebuilt. Undo/redo swaps complete terrain objects at the original parent/index, retaining the original high-resolution mesh for undo. Disabled LOD state is restored. Reducing resolution loses detail in the new mesh; increasing resolution does not invent detail. Baked lighting should be regenerated. This is a single-tile resize, not crop/extend, streaming, or partitioning. Extra non-terrain child objects must be moved outside the terrain root first; dynamic rigid bodies are rejected. Unsupported custom control cloning fails before replacement. Rebuild button/modal interaction and other editor integrations remain packaged-SDK acceptance, beyond the tested geometry operation.
- Brush preview now uses 96-segment outer/inner contours sampled against terrain height rather than a low-poly wire sphere; stroke algorithms/falloff remain the existing tools. Missed/null/non-finite picks leave the cursor/camera unchanged, and queued cursor positions are copied. Paint/remove-layer pixel buffers no longer modify the global ColorRGBA.Black constant. Dirty alpha images are tracked per asset across editor cleanup/reopen, and the old premature dirty-flag reset is fixed. Installing the terrain save cookie preserves existing scene dirty state. Saves retain pending weight writes on failure. Terrain AlphaMap/AlphaMap_1/AlphaMap_2 data is excluded from automatic BC3 preparation so new saved weights remain lossless and pixel-editable. Pre-existing generated DDS sidecars for old weight maps were not migrated by this work.
- Validation: tools/verify-terrain-workspace.ps1 performs isolated JDK25 compilation, optional editor bridge ServiceProvider processing, native Swing layout at 360/720/1280, neutral title/legacy default/language checks and wizard validation. Its native AWT/OpenGL diagnostic uses real AddTerrainAction output for both material choices, weight painting, visible rendered pixels and unchanged black background, scalar undo/redo, J3O round-trip, actual SaveCookie scene/PNG persistence after controller cleanup/reopen, legacy/PBR parameter names, invalid cursor picks, and contour geometry. Rebuild checks cover up/downsampling of a known height ramp, center/corners, dimensions/footprint/placement, material/metadata preservation, a new Bullet collision shape, original-parent placement, exact source-object restoration through undo/redo, disabled LOD state and invalid-input no-mutation. Final run passed: ignored build/terrain-workspace-98d97fdca39f4d5db5eec8c0e058b533; consolidated log build/terrain-workspace-check/final-verification.log. Native image and UI PNGs are under that run. Isolated NetBeans settings/profiler/service warnings remain; this is not installed-product or non-Windows coverage. No SDK build/export/package/install/launch was performed.
- Source pair at completion: SDK HEAD 880c4a485043890f8bbe5e8bb0b8d8a568116f35 and engine 99f67125407d164fd30454cdc4a5ce066dfa0028 plus the preserved working trees. All terrain work remains uncommitted; no push claimed. No engine source/API/export change is required. Separate Android and other shared changes remain intact.
- Design research (planning, not implemented): Unity separates world dimensions, heightmap resolution and shared TerrainLayer assets across neighbor tiles; UE Landscape separates sections/components/scales and integrates World Partition; Godot Terrain3D is an addon using region data and a camera-centered clipmap. Recommended progression for this TerrainQuad-based SDK is Unity-like independently saved tiles/shared layer assets first, UE-like world-cell ownership/loading/dirty-state UI second, and optional clipmap rendering later. Require seam-safe cross-tile strokes/undo, shared border samples, asynchronous IO/render-thread installation, separate collision/foliage/GI/texture budgets and large-coordinate policy; keep alignment with the engine roadmap's pending large-world surface-card work. Vegetation authoring remains pending. Do not describe the new resize UI as world streaming.
  References: https://docs.unity3d.com/6000.0/Documentation/Manual/class-TerrainLayer.html ; https://docs.unity3d.com/6000.0/Documentation/Manual/terrain-CreateNeighborTerrains.html ; https://docs.unity3d.com/6000.0/Documentation/Manual/terrain-OtherSettings.html ; https://github.com/Unity-Technologies/UnityCsReference/blob/master/Modules/TerrainEditor/TerrainInspector.cs ; https://dev.epicgames.com/documentation/en-us/unreal-engine/creating-landscapes-in-unreal-engine ; https://dev.epicgames.com/documentation/unreal-engine/landscape-ui-reference?application_version=4.27 ; https://terrain3d.readthedocs.io/en/stable/docs/introduction.html ; https://terrain3d.readthedocs.io/en/stable/docs/texture_prep.html . UE World Partition resize tools differ by version/configuration; no claim that every UE5 partitioned landscape can be resized freely.
## 2026-12-02 Scene Explorer terrain editor menu

- Editable JmeNode/JmeSpatial context menus now include Open in Terrain Editor immediately after the animation editor entry. Non-terrain selections show an informational prompt. The optional terrain module is resolved through a core TerrainEditorOpener service; unavailable module, missing/read-only scene and stale selection have explanatory prompts. Terrain selection must implement Terrain and Node, matching the existing editor's supported terrain root contract.
- The terrain service opens the current full scene and AssetDataObject without loading from disk or detaching the selected terrain. The selected terrain primes the existing controller's terrain cache so scenes with multiple terrain roots target the selected object. Existing file-based terrain opening retains its default behavior. Menu invocation and editor installation use EDT. Usage comments are in TerrainEditorOpener.
- JDK25 isolated compilation of the five changed/new production classes passed with existing SDK/engine/NetBeans JARs and processing disabled. Separate ServiceProvider annotation processing generated the expected META-INF/services entry. tools/tests/TerrainEditorMenuSmoke.java passes on EDT for label/enabled state and null/ordinary-node informational prompts through the real core action and terrain provider. The test does not start SceneApplication, SDK or renderer. Valid terrain opening, painting/saving and switching away from a dirty scene remain installed-SDK acceptance after the user's rebuild; source review is not runtime validation. Evidence: ignored build/terrain-menu-check. No SDK build/export/package/install/launch performed.
- Source bases remain SDK 4c6782a3e5d326f1d4718c42c478bb2ea7b09909 and engine 99f67125407d164fd30454cdc4a5ce066dfa0028 plus preserved local changes. No engine API/export change required. Changes uncommitted; no push performed. The broader terrain/vegetation tools backlog remains pending.
## 2026-12-02 Spawn expanded content height correction

- SceneSpawnPanel now invalidates its BoxLayout measurements after replacing the command groups and before computing the enclosing section's minimum height, then revalidates that section. Previously the cached empty/previous-scene height could clip the default-expanded palette above World Settings. Spawn remains expanded by default; the existing inspector scrollbar exposes the full palette.
- Isolated EDT Swing diagnostic reproduced the stale 54px height after adding 18 buttons, then measured 612px after explicit invalidation. Last-button bounds, collapse/reopen and scene-clear sizing passed. Evidence: ignored build/spawn-layout-check/SpawnLayoutCheck.java. This checks the layout mechanism with synthetic buttons, not installed-SDK interaction or actual scene creation. No SDK build/export/package/install/launch was performed; user rebuild and installed UI acceptance remain required.
- Source bases: SDK 4c6782a3e5d326f1d4718c42c478bb2ea7b09909 and engine 99f67125407d164fd30454cdc4a5ce066dfa0028, plus existing working-tree changes. No new engine API or export is required. Unrelated Android/settings changes are preserved. This fix is uncommitted; no push performed.
## 2026-12-02 AAR compile SDK requirement

- The user's TestAndroid app.properties selects compileSdk=35, while the SDK's bundled jme3-android-native-3.10.0-xt16kb-alloc.aar declares minCompileSdk=36. The installed Android SDK currently has platforms through 35. This causes checkDebugAarMetadata to fail; Gradle ZIP/proxy configuration is unrelated. The AAR is a prebuilt dependency in SDK build.gradle, not built from a local jme3-android-native engine module.
- The generated Gradle template now computes effective compileSdk as the maximum of the selected API and metadata requirements from all local AARs, retains selected targetSdk and existing minSdk=30, and reports the missing platform with an actionable SDK Manager message. Install Platform 36 alongside existing platforms before building this AAR. Existing exact SDK-generated templates (including CRLF) are migrated on project open or project Android configuration; customized scripts are preserved and require manual integration. Source upgrade uses staged replacement with the existing atomic-move/non-atomic replacement fallback convention. No user project was modified in this session.
- Isolated JDK25 Android module compilation and generated-template migration/custom-script preservation tests pass. tools/tests/AndroidCompileSdkSmoke.groovy evaluates the actual template selection block using Gradle8.13's Groovy3 on JDK21 and the actual bundled AAR: minCompileSdk=36, selected target35, effective compile36, unchanged target/minimum and missing-platform message pass. It uses dummy platform fixtures, not an APK build. Groovy3 on JDK25 was unsupported; the successful check used JDK21, consistent with Android tooling requirements. No SDK build/export/install/launch, platform download, full AGP build or installed SDK acceptance was performed. User must rebuild SDK and install API36; custom old build.gradle can instead explicitly set compileSdk=36 while retaining targetSdk=35.

## 2026-12-02 Automatic global ZIP selection during Android Build

- Supersedes the manual project-properties refresh requirement below. Mobile Apply publishes the selected ZIP path and escaped file URI (including an explicit empty value) to the existing machine-local ~/.jme-sdk/android.properties. The version gradle-2 Ant extension reads that file on every Android Build, checks file presence and the pinned Wrapper version before writing, preserves the original URL and SHA-256, and restores the original URL when the global selection is cleared. Missing ZIP fails before launching Gradle. Android-disabled/no.android.build paths do not change Wrapper configuration. Older global files without a ZIP selection preserve existing Wrapper settings.
- A J2SE project-open service upgrades only existing marked SDK Android projects with nbproject/mobile-impl.xml. Options Apply also queues refreshes for already open projects on a dedicated worker; no bulk filesystem scan or manual Android property save is needed. Fresh Android configuration now installs gradle-2 as well. Project-open upgrade uses the project write mutex, and Apply publication precedes the refresh request. A build already in progress keeps its previously loaded Ant settings; the next build uses the newly published choice. Unmarked/custom Android projects remain untouched. Command-line Ant uses the same global settings once its generated extension has been upgraded by this SDK.
- JDK25 isolated Android source compilation passed. Durable tools/tests/AndroidGradleAutoSelectionSmoke.ps1 runs only the selection targets through the real bundled Ant with a fixture project and fake home; it passes first selection, switching to a second ZIP without project configuration, clearing/restoring, missing-file no-write/failure and Android-disabled preservation. No Gradle download, APK/SDK build or user-project modification occurred. Generated service activation and real NetBeans project-open upgrade remain installed-SDK acceptance after the user's rebuild; broad-classpath javac with processing disabled does not verify service registration. Existing API35-versus-native-AAR-minCompileSdk36 failure reported by the user is a separate unresolved task, deferred at their explicit request to finish this ZIP change first.

## 2026-12-02 Optional local Android Gradle distribution

- Mobile Options now exposes Local Gradle ZIP (optional), stored as a machine-local preference. Apply saves it; Cancel leaves preferences unchanged. Check SDK validates the selected file on its worker. Choose the unextracted Gradle 8.13 all ZIP. Its contents are verified by the Wrapper's existing pinned SHA-256 during execution, not by the lightweight file check.
- New SDK-generated Android projects and existing marked projects apply the selection when their Android project configuration is saved. Options Apply alone does not rewrite previously created projects; reopen Properties > Application > Android and save once before Build. The local file URI is escaped for spaces/Unicode. The original distribution URL is retained in Wrapper properties and restored when the option is cleared and project settings saved again. Unrelated custom Wrapper settings and checksum are preserved. A different pinned Wrapper version is rejected. Arbitrary unmarked Android projects remain protected by existing configure guards. Android plugin/Maven dependency downloads still require network access; moving machines requires selecting an accessible ZIP again.
- Isolated JDK 25 compilation of all Android module Java sources passed (annotation processing disabled; existing broad NetBeans/core/base-library classpath). Durable tools/tests/AndroidGradleDistributionSmoke.java passes default byte preservation, existing-Wrapper selection, encoded paths, repeated application, original-property restoration, missing-file no-write and version guard. Fixture ZIP is a placeholder; no archive extraction, checksum/download or Android APK build is claimed. Default sandbox temporary storage rejected atomic replacement, so the successful run used ignored build/android-dependency-check as java.io.tmpdir. UI preference/Cancel behavior was source-inspected, not exercised in the installed SDK. No SDK build/export/install/launch or user project modification was performed. User rebuild required; changes uncommitted.

## 2026-12-01 Android module engine dependency correction

- The user's SDK build failed in MobileCustomizerPanel.java:56: ProjectAssetManager inherits DesktopAssetManager, but jme3-android did not declare the core.baselibs module. Added its build, compile and runtime dependency using the existing 3.10.0 / release 1 convention. The subsequent local-variable inference errors were consequences of the missing superclass. No Android deployment or SDK runtime behavior was changed.
- Confirmed the original errors in the local Gradle daemon log. XML dependency inspection and isolated JDK 25 compilation of all Android module Java sources passed with existing NetBeans/core/base-library JARs and annotation processing disabled. This broad-classpath check does not constitute a NetBeans harness build or annotation-registration check. Evidence: ignored build/android-dependency-check/compile.args and compile.log. No SDK build/export/install/launch was performed; the user should rerun their SDK build. Change is uncommitted.

## 2026-11-30 Bilingual animation editor user manual delivered

- Completed the initial animation graph / masked-layer / Java-driving manual backlog as a self-contained bilingual HTML guide: docs/animation-editor-user-guide.zh-en.html. A byte-identical requested copy is on the user's Desktop as 动画编辑器使用手册_中英文.html. This supersedes earlier notes saying that the initial user manual was pending; future manual maintenance remains ongoing work.
- Fifteen chapters cover controller ownership, parameters, base graph navigation, layers and masks, the legacy one-per-Composer override, Empty, every layer state/transition column, manual authoring, aim/fire with and without the template's direct-fire edge, 1D/2D blends, preview/save/links, Java lifecycle, root motion and troubleshooting. Includes an embedded user-provided layout screenshot, offline contents, Chinese/English/both display modes and browser printing. Content is scoped to engine cd88187fd and SDK 2c7edee82; no runtime changes or SDK build/export/install/launch were made.
- Verified valid links for all 15 chapter anchors, no external image/script dependencies, desktop byte equality, and actual Chromium rendering in bilingual and English modes. Runtime limitations are stated explicitly, including single-condition edges, non-interruptible fades and Joint-only masked layers. HTML was chosen because no managed document runtime or Word render components were available in the session. Unrelated working-tree changes are preserved; no push performed.
## 2026-12-01 Modern Android Gradle builds in SDK

- Tools > Options > Mobile saves the local Android SDK path, detects installed SDK tools and accepts an optional Gradle JDK. Project Properties > Application > Android retains the enable checkbox, installed API 35/36 and application ID. A normal Build runs Gradle assembleDebug and copies the APK to dist. Disabling Android skips Gradle and retains generated and legacy project files. Legacy projects can reopen Android properties and save to refresh the existing mobile build extension.
- The generated android directory shares the project's source and asset roots, uses AndroidHarnessFragment and copies the matching bundled jme3-core, jme3-android and Android native AAR from the SDK. No local engine checkout is required. Extra Android-compatible dependencies belong to the generated Gradle project. The official Gradle 8.13 wrapper JAR and distribution are pinned, with the Apache license bundled. AGP is 8.13.0 and requires a compatible JDK. The removed module install hook no longer registers the legacy NBAndroid update site.
- Machine-specific SDK, JDK and build-tools settings are published under the user's .jme-sdk folder. Ant prefers that configuration over the project's previous local paths. Move the game plus its generated Gradle project, configure Mobile on the destination machine and make its chosen Android platform available.
- Targeted JDK 25 compilation with NetBeans annotation processing passed. Using a copy of TestAndroidProject, Android SDK D:/MyInstalls/AndroidSDK, API 36, Build-Tools 35.0.1 and JDK 17, the project Ant jar target and AGP assembled a signed 13,822,137-byte debug APK with arm64-v8a and x86_64 libraries. A simulated second machine replaced stale local SDK/JDK/build-tools paths and built successfully. The disabled path built the desktop JAR without running Gradle. Verified with the current bundled engine, based on export 143b5037a. No installed SDK rebuild or on-device app launch was performed. Logs and APK are under the engine's ignored build/sdk-android-modern directory.

## 2026-12-01 EnvironmentLight creation and Spawn

- Spawn starts expanded. Its Light group and the Scene Explorer Add Light menu offer EnvironmentLight in place of Ambient Light. Existing AmbientLight assets still load. Sky... and EnvironmentLight share the existing Sky wizard, creating one authored sky and its paired light under the target node. A right click on a geometry uses its editable parent node. The drop point does not translate the sky.
- Targeted JDK 25 compilation and isolated Windows AWT/OpenGL verification passed for the two Explorer entries, the two Spawn payloads executed as drop events, paired creation/removal and the default expanded/collapsible Spawn state. The isolated test sends drop events directly and does not launch or build the SDK. Uses the existing exported engine.

## 2026-12-01 New-scene sky preset

- Tools > Options > jME Presets includes a default-on setting for the Empty jME3 Scene template. After Apply or OK, newly created J3O files store an authored Preetham procedural Sky with its paired FollowSky EnvironmentLight. Disabling the option copies the original empty template. Existing assets and the viewer's preview toggles are independent.
- The new options tab uses an original 32px JME cube icon. RenderDoc now uses its existing artwork at 32px in Options.
- Isolated JDK 25 verified NetBeans layer registration, both 32px assets, default-on / Cancel / Apply / re-enable, and FileBuilder-to-J3O round trips. The baked-in root name and Static mobility were preserved, and the reload registered exactly one paired light. Off produced the original template bytes and neither setting modified prior assets. Tested with engine 143b5037a and SDK 7c2d6538 plus local changes; no SDK build or launch.
- Build follow-up: Scene Composer now reads `ScenePresetPreferences` from the exported core package. Its module classpath does not include Options API. The previous direct use of `ScenePresetOptions` reproduced the reported `cannot access OptionsPanelController` error with that API omitted. Separate JDK 25 core and Scene Composer compilation passed after the split, and the isolated options/J3O smoke passed again. The preference key and SDK module are unchanged.
- New File follow-up: the global binary copy handler now yields to the registered per-template handler. The previous behavior was confirmed on TestScene10.j3o, which matched the empty template byte for byte. The isolated BinaryModelFileLoader and DataObject.createFromTemplate path with the global handler registered reproduced the failure before the fix. Afterward, default-on, off, re-enable and ordinary J3O copying all passed. Existing scenes are not modified.
- Mobile and Asset Packs now register dedicated 32x32 Options icons derived from their existing artwork. Targeted compilation and generated-layer/Swing label baseline checks passed. No full SDK build or launch.

## 2026-12-01 AlphaDiscard output and legacy upgrade

- The node picker lists fragment-only AlphaDiscard variants with a same-type value and result. Connect a value to AlphaDiscard and route result into the output graph. The node discards if alpha is below cutoff and forwards the value otherwise. Set alpha separately from the forwarded data.
- Existing graphs can still load the original standalone AlphaDiscard. Right-click its card and choose Upgrade AlphaDiscard to select a value type. The upgrade preserves alpha and renames the threshold input mapping to cutoff. Reconnect the value and route result into a downstream node to activate the new path. The original discards at equality; the typed variants use a strict less-than comparison.
- Isolated JDK 25 compilation and Windows OpenGL checks with engine 143b5037a passed all 19 fragment port signatures and a Swing legacy-to-uvec2 upgrade, J3MD save/reload and shader link. The SDK build remains user-owned.

## 2026-12-01 Shader Node branches and title bounds

- Typed VS/FS If, IfElse, SwitchCase and StaticSwitch nodes accept value ports for booleans, numeric scalars, vectors and matrices. SwitchCase uses integer cases 0 through 3 and a fallback. Fragment-only AlphaDiscard passes through the chosen value and discards below cutoff when its output participates in the shader. Samplers and arrays remain outside these value-selection nodes.
- The StaticSwitch checkbox edits an ordinary J3MD Boolean default bound in the technique Defines block. The associated GLSL selects its assignment at preprocessing time. Independent upstream graph nodes retain their existing evaluation semantics. NodePanel reserves a right margin and bounds header text to the node.
- Targeted compilation and isolated Windows OpenGL passed for 171 node snippets, both static macro branches, and linking an authored J3MD with the switch off and on. Swing validated the checkbox, serialized define, and header bounds. Evidence is in engine build/shader-node-fixes/branch-*.log. This SDK change uses the current engine export.

## 2026-12-01 Automatic numeric Shader Node conversions

- Wire compatibility and search now accept conversions between float, int, uint and their 2/3/4-component vectors. Connecting different numeric ports inserts one ordinary J3SN conversion into the existing graph transaction. Scalars broadcast, smaller targets take leading components, and larger vectors receive zero fill and a new w of one. GLSL constructors define component conversion. Existing float-only conversion assets remain reusable.
- Unsigned adapters use GLSL150. Integer types remain excluded from the graph's smooth VS-to-FS varying interface. The new conversions use the existing engine API.
- Native Windows OpenGL RGBA32F readback matched all 288 type and stage combinations with zero measured error. The actual graph path connected SplitVec2.x to ConstructIVec2.x via ConvertFloatToInt, and Undo/Redo restored the full graph document. Eight publication failure and retry cases also passed. Evidence is in engine build/shader-node-fixes/auto-cast-*.log.

## 2026-12-01 Signed integer vector Shader Node built-ins

- The built-in library offers ivec2/ivec3/ivec4 constants, constructors, component extraction, arithmetic, signed remainder, sign, absolute value, clamp, bitwise operations, shifts and float-vector conversions for both stages. Signed vector constants use plain decimal integer literals. Operation nodes declare GLSL150.
- Isolated Windows OpenGL compiled the 132 signed snippets and linked a J3MD that connects signed constants, construction and extraction in both shader stages. Diagnostics and the targeted compile log are in engine build/shader-node-fixes. This is an SDK change using the current engine export.

## 2026-12-01 Unsigned Shader Node ports and built-ins

- The custom Shader Node wizard offers uint and uvec2/uvec3/uvec4 in Inputs and Outputs. When an unsigned port is used, it keeps selected GLSL130+ variants and uses GLSL150 if only legacy variants were selected.
- The built-in library offers Vertex and Fragment unsigned constants, arithmetic, remainder, clamping, bitwise operations, shifts, float conversions and vector construction/decomposition. Constants accept decimal values across the full uint32 range and serialize GLSL literals with the u suffix. Generated unsigned built-ins declare GLSL150. Signed ivec port types remain available.
- Isolated Windows OpenGL verified all 148 new stage-specific snippets and compiled/linked a J3MD that uses the unsigned constant, construct, split and cast chain in both stages. The wizard lists and unsigned literal bounds were also checked. Evidence is engine build/shader-node-fixes/unsigned-native.log. This SDK change uses the existing engine API.

## 2026-12-01 Shader graph port dragging and window docking

- Shader ports extend their clickable area inward by eight model pixels and by two vertically. Ports take precedence over overlapping row labels. The displayed dot and the wire anchor keep their layout.
- The zoom glass delivers transformed left presses and drags directly to graph listeners. Forwarded node-label events also stay local. NetBeans' global window-drag listener sees the physical press and drag positions only, so model-space coordinates cannot be interpreted as a tab gesture.
- Targeted compilation and isolated Windows AWT tests passed for ordinary and interpolator port hit testing and wire drag starts at 60%, 100% and 175%. A global AWT listener received only original press and drag events. The test verifies graph and viewport positions during wire drags. A full installed NetBeans docking interaction was outside the isolated test.
- Logs are in the engine checkout's ignored build/shader-node-fixes directory. The current engine export remains compatible with this SDK change.

## 2026-12-01 Shader graph popup placement and DitherMatDef thumbnail

- The zoom layer opens node context menus at the original pointer position on the glass pane. Add Material Parameter uses the visible graph viewport from both the context menu and search. Comment editing and other shader graph dialogs also center on that viewport. The original graph coordinates still determine placement of new nodes.
- The isolated ProjectAssetManager uses the absolute asset root for disk-backed FileObjects. RootLockingFileLocator rejects parent-directory segments and accepts consecutive dots inside a filename. This restores DitherMatDef.j3md thumbnail rendering, which loads the existing generated subtractFloat..frag dependency.
- Targeted compilation passed. Isolated Windows AWT validated menu coordinates and dialog centering at 60% and 175% zoom with viewport panning. The complete Asset Browser request rendered the user's unmodified DitherMatDef.j3md on RTX 5060 Ti with OpenGL 4.3. Diagnostic logs are in engine build/shader-node-fixes. The engine export at 143b5037 was reused.

## 2026-12-01 SDK revision metadata follow-up

- User requested another full local/fork check. Engine dev_feature_rgi remains clean at 143b5037aba227c2053d09c145de4bab47feece0 and matches the remote fork. The only new SDK change is nbproject/project.properties: nbm.revision 2883 -> 2885 and its generated timestamp. This commit preserves that metadata; implementation remains SDK 3aae17556ffc23fb09a2e6bd6e4400e2d120908c paired with engine e96e74e0cdb357eb7a5742c0460ad30472be8b36.
- No application source changes, builds or runtime tests were needed for this metadata-only submission. No SDK build/export/install/launch was performed. Prior feature status and validation limits remain below.

## 2026-12-01 Verified fork handoff checkpoint

- Compatible implementation pair: engine `e96e74e0cdb357eb7a5742c0460ad30472be8b36` on `dev_feature_rgi`, SDK `3aae17556ffc23fb09a2e6bd6e4400e2d120908c` on `master`. Both were pushed to the lm165678 GitHub forks and their exact remote branch SHAs read back successfully. Documentation-only commits follow this implementation pair.
- All current tracked modifications and nonignored authored files are included: engine RGI/OpenGL/Vulkan subset, KTX, HorizonAO, examples/tests/tools, roadmap/todo/flowcharts and SDK ShaderNode/texture/thumbnail changes. The seven pinned shaderc binding/native JARs, notices and hashes are tracked under engine native-bundles/shaderc/3.4.3; completeness/checksum verification passed during handoff.
- On the other machine fetch origin, switch engine to dev_feature_rgi and SDK to master, then pull each branch with --ff-only. Read AGENTS.md -> DEV_HANDOFF.md -> engine RENDERING_QUALITY_ROADMAP.md. Export the paired engine before the user rebuilds SDK/project dependencies. No SDK build/export/install/launch was performed here; no full runtime test suite was rerun for this push.
- Ignored Gradle/build/dist caches, generated/exported JARs, extracted test templates and temporary diagnostic output are not source handoff payloads. External TestGame scenes/models remain outside these repositories and need their own transfer. Prior validation scope and known baseline failures remain documented below.


## 2026-12-01 Cross-machine source submission

- User authorized committing and pushing all current SDK and engine work. This SDK checkpoint includes ShaderNode texture defaults/typed previews, graph/LIVE fixes, integer ports/constant naming, thumbnail idle rendering and the current project revision metadata. Existing unrelated local work is preserved in the checkpoint.
- Pair with engine branch dev_feature_rgi containing RGI/OpenGL migration, the minimal Vulkan subset, KTX and HorizonAO fixes. Export the matching engine before the user rebuilds SDK/project libraries. No SDK build/export/install/launch or repeat runtime tests were performed for this submission.
- Existing validation and limits remain in the entries below; final compatible implementation hashes are recorded in the following handoff checkpoint after commits. External TestGame assets and reproducible ignored caches/build outputs require their normal separate transfer/rebuild.

## 2026-12-01 Asset Browser thumbnail idle rendering

- The private offscreen renderer waits for queue notifications after finishing each batch. Enqueue wakes the render thread, and browser close requests context shutdown and wakes an idle thread. The context stays available between batches.
- Targeted compilation and an isolated Windows SDL/OpenGL 4.3 check on RTX 5060 Ti passed. The idle thread accumulated zero CPU time over 600 ms, then processed a 100-job burst and read back an OpenGL framebuffer. Both idle and active shutdown tests completed. Logs are in the engine checkout's ignored build/shader-node-fixes/thumbnail-idle.log. No installed SDK FPS measurement was taken.
- SDK source base c8eab7d8 plus local edits. This fix uses the existing engine API and builds with the current exported engine JARs.

## 2026-12-01 Shader Node integer ports and constant names

- The New Shader Node wizard offers ivec2, ivec3 and ivec4 in the shared Inputs and Outputs type list.
- Right-click a built-in constant and choose Rename Constant to save a display name in the material graph's technique metadata. An empty name restores the original title. The graph uses the original shader identifier and supports Undo/Redo.
- SDK base c8eab7d8 plus local editor changes. Targeted compilation and isolated Windows Swing verification passed for both type lists, rename, Undo/Redo, reload and clearing the name. Evidence is in the engine checkout's ignored build/shader-node-fixes/constant-names.log. These changes use the existing engine API.

## 2026-11-30 ShaderNode texture defaults and LIVE viewport fixes

- Selecting or dropping a Texture2D on a node commits the default to MaterialParameters. Flip and Repeat use the same edit path, shared and legacy repeated parameter declarations update together, and Clear removes the default. Existing scalar/color preview promotion still works. Newly created J3M files snapshot saved defaults, including texture options. The instance editor recognizes the exporter's WrapRepeat_S and WrapRepeat_T without altering filenames or stripping mixed-axis wrap options.
- Texture3D selects a project KTX 1 or a DDS volume that the engine supports. TextureArray selects an uncompressed KTX 1 array, or Create Array publishes one independent RGBA8 KTX from same-size PNG/JPEG files, ordered from layer 0. Choose Linear data for normals or masks. Clear removes the binding. Array sampling takes vec3(UV, layer); volume sampling takes normalized XYZ. One-layer arrays are supported. Source image edits require regenerating the array. KTX2 and compressed KTX assets are outside this implementation.
- Marquee selection includes fully enclosed comment frames so dragging a selected node moves those frames. An inner marquee only selects enclosed nodes. LIVE FS Output tests visibility in scaled viewport coordinates and retains pending-request and offscreen culling.
- Compatible working-tree bases are SDK c8eab7d8 and engine fd0e1c268. Targeted whole materialeditor compilation and Windows RTX 5060 Ti/OpenGL 4.3 isolated diagnostics verified comment movement, zoomed/panned Time animation, Texture2D default and modifiers written to J3MD and restored on the widget, typed material instance reload, and GPU sampling of a KTX array and volume. Evidence lives in the engine's ignored build/shader-node-fixes directory. NetBeans standalone keymap warnings do not prevent the test. The user owns engine export and the full SDK build. The KTX path requires the matching new engine export and the concurrent RGI work was excluded from the tests.

## 2026-11-30 Verified full-workspace implementation checkpoint

- Compatible implementation pair: engine 6a8be5e1aaa48cd43b8e824136b5a5737d83f288 (dev_sky_fog_sytem), SDK 1866278eb97f7e02f35f3a63ea5044e8df79c557 (master). Both implementation commits were pushed and read back from https://github.com/lm165678/jmonkeyengine and https://github.com/lm165678/jmesdk. Documentation-only commits may follow this pair.
- This includes all authored local modifications and prior local commits, including animation, Sky, volumetric fog, shader/editor/assets and the Lightmap/preview fixes. Reproducible ignored build/export caches are not source deliverables. User builds the matching engine export and SDK on the next machine; no SDK product build/export/install/launch was performed here.
- Read docs/LIGHTMAP_REGEN_AND_LINKS.md in the engine for the new feature workflow and tested limits. Older no-push or pending-Regen entries describe earlier checkpoints and are superseded by this entry.
## 2026-11-30 Lightmap Regen, linked-instance persistence and live preview gain

- Implemented Apply / Regen Lightmaps under Baked Lightmaps. Existing embedded/streamed Probe data and current Volume GI intensity are recomposed using the original baker, once per rigid receiver. No Probe rebake, layered Lightmap data, runtime gain parameter or new shader sampling. Dynamic authoring keeps Mobility; switch Static to inspect, Ctrl+S to save. Missing UV2 uses the existing generator. Skeleton/Morph/particles are excluded. Existing direct/shadow data and directional mode are retained. Queued cancellation, reconstruction restoration, input guards and scoped undo/redo are tested.
- Matching engine AssetLinkNode now saves scene/instance-local baked receivers, split UV meshes and controls. Two scenes/two instances can share a source model yet use separate Lightmaps. J3M/source model is not written. Reload, clone/refresh isolation, clear, nested links, caster identity, source material updates and source geometry/deformation invalidation are tested. Baking overrides may increase J3O size. Old already-lost references require another Regen and save.
- Fixed the SDK GiPreview live environment specular gain update. The inspector feature introduced by SDK 2a8ef7313 on 2026-11-29 initialized the streamer but omitted later synchronization. Native baseline reproduces stale 0.05 after setting 1; fixed preview state passes 0.05/1/0 without rebaking. The old rod zero-coverage observation remains a separate incomplete GPU diagnosis.
- Java 11 engine compilation and SDK targeted compilation pass. Native OpenGL4.3 tests cover original-baker byte equality at unit/changed gains, unchanged Probe data hashes, direct texture/shadow ID preservation, missing UV2, Dynamic, deformable exclusions, cancel/input guards, streamed sources, undo/redo and button action/layout. Durable harness: tools/tests/LightmapRegenerationSmoke.java; tools/verify-lightmap-regeneration.ps1 uses JDK25 and the user's rebuilt matching SDK. Isolated NetBeans service/Headless warnings are present; installed-product acceptance and complete window FPS tolerance are not claimed. No SDK build/export/install/launch was performed.
- See ../jmonkeyengine/docs/LIGHTMAP_REGEN_AND_LINKS.md. User explicitly requested ALL local modifications committed/pushed, including other agents' animation, Sky/fog, ShaderNode and editor work; these are retained. This round did not edit animation. Generated test JAR, native export copies, .lwjgl cache and test-template copies identical to engine sources are ignored and recreated by build/export tasks; authored source/resources and formal native bundles are included. Final compatible implementation/fork revisions follow in the checkpoint entry.

## 2026-11-30 Animation layer source checkpoint

- Compatible implementation pair: engine `cd88187fdf5f0cd6a8c5245846c44d79b222c11c` and SDK `2c7edee824fc1e28338f35a32df084167afcd190`. Documentation-only revisions may follow. Commits are local; no push was performed. Engine core export and the user's SDK rebuild are required before installed-SDK acceptance. Separate working-tree changes remain intact.

## 2026-11-30 Empty animation layer and node text fixes

- Add layer initially contains only Empty. A valid selected joint mask can now be confirmed and saved before assigning clips, using the paired engine's corrected empty-layer validation. Existing populated layers still reject clips that do not animate any selected joints. New/reopened layer dialogs initialize temporary mask focus from their saved selection; close/apply/cancel still clears it.
- Layer graph titles and captions now fit within a 130-pixel inner label width with trailing ... and a hard graphics clip, so text cannot escape the 150-pixel node. Hover over the node shows its full name and Empty explanation or referenced clips, with HTML escaping. Outside nodes no tooltip is shown. This affects editor painting only.
- Validation: targeted SDK compilation; native AnimationLayersSmoke first creates an Empty layer with the selected Chest subtree, then reopens it and applies Aim / Fire, performs delete/undo/redo/save/runtime checks. It also paints long titles and the Empty caption, checks no pixels escape the node, verifies width-bounded ellipsis and complete escaped hover text. All passed, as did existing AnimationEditorSmoke/MaskedBlendSmoke and 19 engine graph/layer tests. Durable command: tools/verify-animation-editor.ps1 -SkipConversion -Layers (after engine export). No SDK build/export/install/launch or original asset modification performed. Full packaged SDK and non-Windows acceptance remain user/release checks. Compatible implementation pair is recorded in the paired source checkpoint; unrelated work and the pending animation manual remain intact.

## 2026-11-30 Dependency navigation, audio transport and scene-tree selection

- Source HEADs at final inspection: SDK `44670d7e6` / engine `b139d8e9a`, plus the preserved shared working trees. Scoped compilation used the user's exported 3.10.0-local-SNAPSHOT engine (`9bf48a4` in its runtime banner); this work adds no engine API/export requirement. No animation-editor files were changed in this round; that area belongs to the other active agent. No SDK build/export/install/launch, commit or push was performed.
- Dependencies now has References (direct and indirect) and Referenced by (saved project assets) tabs. Forward rows locate with a right arrow; reverse rows locate with a left arrow. Paths still open their normal editors. Both scrollbars use 24-pixel unit increments. Locating disposes the owned dialog before selecting/revealing in Asset Browser and brings its existing owner window forward. The former dialog.toBack() could lower the SDK behind unrelated applications. Modeless windows retain their actual Window owner and dispose on close.
- Reverse inspection runs only when explicitly opening Dependencies, on a separate single background worker. It scans saved supported project assets, not unsaved editor state, and shows a loading status until complete. Per-source closures are cached with source/dependency stamps, bounded to 512 entries. Changes, deletions and project-root switches invalidate relevant entries. Close/project switch cancels between assets and suppresses stale UI completion. Failed loads produce an incomplete-results notice rather than an unqualified no-reference claim. Source scanning now includes J3SN and GS/TCS/TES aliases and recognizes quoted paths with spaces. Existing per-thumbnail invalidation/versioning is retained; ordinary saves do not start this project scan.
- The six geometry/tessellation New File templates explicitly register the existing 16x16 vertIcon.png. These are vertex-processing stages and now use exactly the same graph-node palette/size as VS, rather than a generic document icon. Existing template contents and names are unchanged. The GI creation palette text is GI Light Probe Volume (removed the extra Add).
- AudioNode Status used AudioNode.setStatus(), a renderer bookkeeping setter that never starts a channel. The property now uses a public reflection adapter through the normal thread-safe SceneExplorerProperty path and invokes play/pause/stop on the scene render thread. An old Playing status without a channel is repaired. The audio listener follows the editor camera for positional/directional audition. Closing/switching scenes stops managed audio before FakeApplication detaches it, with an explicit outgoing-root check. This is preview transport, not a serialized autoplay setting; original volume, positional, looping, asset and other audio parameters are retained.
- SceneExplorer selection now resolves duplicate explorer wrappers to the displayed scene by Spatial identity (not names), ignores stale-scene requests, queues off-EDT callers and scrolls/expands the selected path without requesting keyboard focus. Current canonical nodes take the existing fast path. Existing empty selection and multi-selection are preserved. This addresses unreliable reveal after a tree rebuild/collapse; the precise historical commit responsible for the user's screenshot was not established.
- Validation: targeted javac passed. AssetReferenceIndexSmoke passed transitive/repeated queries, changed references, new/deleted sources, space-containing paths and cancellation. The existing AssetDependencyRefreshSmoke still passes. SdkUiNativeSmoke passed two overlapping native windows, SDK owner foreground restoration after locate, both arrow directions, actual wheel scrolling, canonical nested selection, same-name multi-selection, clear selection and stale-scene rejection. SceneAudioPreviewSmoke uses the actual inspector property with native OpenAL Soft: a real channel is allocated and playback time advances; pause/resume/stop and close cleanup pass, including old phantom status. Tone gain is zero, so this validates transport/backend progression, not a subjective listening test. Template annotation processing passed; all six generated iconBase registrations resolve to the existing 16x16 image. Tests are in tools/tests/{AssetReferenceIndexSmoke,SceneAudioPreviewSmoke,SdkUiNativeSmoke}.java. Evidence/argfiles are in engine build/sdk-ui-followups. Native coverage is Windows; full packaged SDK and other OS verification remain user/release work. Diagnostic native DLLs are isolated in the engine test directory.
- Separate user bake diagnostic: Fine probe field exceeds the lightmap atlas budget is thrown by engine ProbeLightmapRegion.offer when GiPagePool refuses a coarse/fine field. The SDK's ProbeLightmapAssets uses WorldSettings GI streaming atlas MiB as the temporary GPU field budget (source loading has a 2x budget). The error combines width, root/brick slot and page-allocation limits; increasing budget can help page capacity but cannot bypass every size/slot limit. It skips the affected receiver's Lightmap generation and is distinct from UV island packing/resolution. No baking algorithm was changed for this question.
## 2026-11-30 Animation layer source checkpoint

- Compatible implementation pair: engine `192b4422b63e84df715e193eb579e5c4728ca307` and SDK `ecf766362149925742acbc7adfe9d493940e58e6`. Documentation-only revisions may follow. Commits are local; no push was performed. Engine core export and the user's SDK rebuild are required before installed-SDK acceptance. Separate working-tree changes remain intact.

## 2026-11-30 Masked layers with independent state machines

- Animation Editor adds Animation layers with layer order/weight/mode, shared Parameters, a selected joint-subtree mask, an editable state graph, state/blend table and ordered transition table. Nodes can move and right-dragging between nodes creates a transition. Clip cells offer a picker and accept pipe-separated blend clips. Empty clip states contribute no pose; Exit=-2 waits for clip/blend completion. Each layer supports OVERRIDE or ADDITIVE (initial local pose reference). The runtime remains entirely in the engine; J3O does not require SDK classes.
- Aim / Fire template: create IsAiming BOOLEAN plus Shot TRIGGER (or held IsShot BOOLEAN) in Parameters; Add layer, select Chest including descendants, select Aim and Fire clips and the corresponding parameters. Template creates Empty/Aim/Fire with shooting priority and completion returns controlled by IsAiming. Apply the dialog, Apply preview, then Save J3O. Keeping IsAiming=true during Fire returns to Aim. Empty leaves base Idle/Run untouched. Later layers override earlier layers. Legacy Masked Override remains readable and can be explicitly converted to a layer preserving parameter, clip, mask and fade; the legacy field is cleared by conversion and editor Undo restores it.
- Layer commit/remove/reorder and legacy conversion use existing editor undo snapshots. Layer definitions survive reload, preview parameter-default substitution, J3O persistence and Java startup. Live-parameter reference checks include all layers. Mask-dialog focus uses the existing render-thread queued subtree overlay and always clears on close/apply/cancel. Related prior mask-focus changes are included in this checkpoint; independent wheel/footer edits remain in the shared working tree.
- Tested: targeted Java compilation, 18 engine graph/layer test methods and the asset-free engine example; actual native Swing dialog automation selects a mask, applies Aim / Fire template, removes/undoes/redoes a layer, saves J3O and plays the loaded graph through Aim -> Fire -> Aim. Existing AnimationEditorSmoke and MaskedBlendSmoke passed. Durable check: tools/tests/AnimationLayersSmoke.java; tools/verify-animation-editor.ps1 -SkipConversion -Layers runs it without starting the SDK. Evidence: engine ignored build/animation-layers. Full SDK build/export/install/launch were not performed; user must export the paired engine core and rebuild SDK. Current native coverage is Windows; full installed SDK and other OS acceptance remain pending. The animation graph/Java-driving user manual backlog remains pending.
- Compatible source revisions are recorded in the following checkpoint entry. Preserve unrelated material, texture-browser, thumbnail, FBX, fog/shadow and other working-tree changes. No push performed.

## 2026-11-29 ShaderNode texture drag regression after zoom

- Source bases: SDK `87f954096` / engine `9bf48a434` plus their existing working trees; unrelated changes and the shared index are preserved.

- Root cause: DiagramZoomLayer shows an event glass when zoom differs from 1.0. Its inverse mouse-event dispatch did not forward native AWT Drag-and-Drop, so the existing TexturePanelSquare DropTargets were unreachable at their painted positions. Confirmed with the pre-fix ShaderGraphZoom and a real Robot/JList AssetTransferable drag at 50% zoom: source transfer started, texture property stayed empty and no change callback fired.
- ShaderGraphZoom now installs a ShaderGraphDropTarget on its glass in native mode and restores the previous glass DropTarget on UI uninstall. The delegate resolves the painted position using the current zoom, finds the existing active child DropTarget and forwards enter/over/action-change/exit/drop with transformed widget coordinates and the original native transfer context. One accepted drop invokes the original widget assignment callback once. Headless behavior and zoom=1 native child delivery remain intact. Runtime changes are confined to these two material-editor files; no core Diagram, Asset Browser, texture widget, renderer or engine behavior was changed.
- Validation: targeted compilation and native AWT tests passed at 100%, 50%, 150%, 200%, then 100% again. The real TexturePanelSquare with a ProjectAssetManager receives the texture and asynchronously displays the synthetic red PNG. At every scale, cross-project files, string-only transfers and drops on empty canvas are rejected without changing the property. Durable harness: tools/tests/ShaderTextureDropSmoke.java (main, native AWT, SDK/engine classpath, no SDK launch). Existing ShaderGraphEditorTest passes selection/comments, whole-viewport input, texture flags and preview/runtime defaults; ShaderGraphZoomMotionTest passes scrolling at 72px/notch and cursor anchoring with <=0.5px error. Evidence: engine build/shader-texture-drop. Native coverage is Windows; full packaged SDK and other platforms remain user/release verification. No SDK build/export/install/launch or push performed. The user must rebuild SDK to use this fix; no engine export is required for this change.
## 2026-11-29 Masked Override selection focus and footer clipping

- Masked Override joint-tree selection now temporarily focuses all selected joint subtrees in the existing preview overlay. Selected joints, descendants and internal bone links are yellow; unrelated branches are subdued. Ctrl multi-selection forms a union. Preview updates are queued on its application thread. Dialog Apply/Remove/Close/cancel clears temporary focus in finally and restores the previous skeleton visibility and Root Motion focus. This does not change model bones, animation tracks or saved mask settings.
- The footer had no extra semicolon: right alignment clipped the beginning of "Check motion". It now uses left alignment and four-pixel horizontal insets; the existing full-text tooltip remains. Corrected the stale English Guide sentence claiming skeletal masking was unimplemented; one Boolean-controlled subtree override per Composer is supported.
- Usage: choose Boolean IsAiming, the linked Rifle_Aiming_Idle clip and Spine (including descendants), Apply, then Apply preview. IsAiming=true overrides the upper body independently of the current Idle/Run base state; false fades back. Save J3O persists the mask. Selecting Hips/root also includes the legs.
- Validation: targeted compilation passed. An isolated native AWT modal-tree check passed selection, descendants, disjoint multi-selection, clear/close restoration and footer alignment. Actual offscreen OpenGL4.3 rendering on Windows/RTX5080 produced 109 yellow focus pixels. Existing AnimationEditorSmoke and MaskedBlendSmoke passed. Durable subtree regression: tools/tests/AnimationMaskBranchesSmoke.java; native diagnostic evidence: engine build/animation-mask-focus. No SDK build/export/install/launch was performed; full installed SDK and other OS verification remains with the user/release workflow. No engine runtime masking changes are needed.
## 2026-11-29 Model thumbnails, independent rendering and animation wheel

- Reproduced FuturisticRobot/Idle.j3o as a blank thumbnail with the installed AssetThumbnails/AssetPreviewScene (foreground=0), while the model preview can render it. The thumbnail path removed SkinningControl/animation/morph controls and used bind-space bounds. Model thumbnails now share AssetModelPreview preparation/rendering: retain deformation and appearance controls, strip unrelated application/physics controls, sample the initial clip and frame the current pose through SkinnedPreviewBounds. Preparation runs on the existing single worker, with no redundant extra model clone. Only model cache keys advance to v11-model-pose so old blank captures regenerate; unrelated texture/source caches keep their existing versions.
- Profiling the intermediate same-context fix found first thumbnail drawing occupied the editor render thread for 272-550 ms. Final source adds lazy ThumbnailRenderer with a private OffscreenSurface context, serialized GPU jobs, gamma-correct RGBA8 captures and seeded time uniforms. Model, material, filter and GUI GPU work no longer queues on SceneApplication. No additional shader compilation/rendering is performed for cached images. Browser close stops the context asynchronously and cancels pending completions without an EDT wait. Each private context uses its own GPU assets; diagnostics explicitly clear model caches before transferring reference captures to the editor context.
- Native Windows RTX5080/OpenGL4.3 AWT regression passes for FuturisticRobot, Paladin, Chair and room models. All four nonempty thumbnails are pixel-identical to same-size/same-camera AssetModelPreview reference images in the editor context. The normal request/cache path passes with a synchronous memory hit around 1 ms. Blocking the private renderer for 500 ms leaves main-queue replies at 17-33 ms; close with queued work takes about 0.86 ms. During real thumbnail requests the first private-context startup has a 164 ms main-queue latency peak, and subsequent model cases peak at 33-77 ms. These are CPU queue/GL-call wall-clock diagnostics, not GPU timer or end-to-end frame-time measurements. Shared GPU/driver contention is not eliminated. The roadmap P0 distinction between submission, GPU work and Windows presentation still applies.
- Existing AssetSkyPreviewSmoke also passes actual TestScene8 sky thumbnail, material/HDR thumbnails, scene-inspector captures, main camera/view lifetime and unchanged source hash. Independent context initialization now seeds RenderManager time bindings so authored sky/material shaders using g_Time work. Durable new harness tools/tests/AssetThumbnailModelSmoke.java; evidence in engine build/thumbnail-pose-check/{baseline,final,sky2}.log and output/*.png. Existing inspector loading behavior is retained. Only Windows native coverage was run; full packaged SDK and other platforms await user verification.
- Animation State graph JScrollPane now sets both scrollbar unit increments to 24 logical pixels, matching the live-parameter scroll area. The new Swing test verifies 72 pixels per standard 3-unit wheel notch and that Shift still zooms without scrolling. tools/verify-animation-editor.ps1 -SkipConversion passes ANIMATION_GRAPH_WHEEL_PASS and the complete ANIMATION_EDITOR_SWING_SAVE_RUNTIME_PASS. Evidence engine build/animation-wheel-check/verified.log.
- Verified with current source bases SDK 87f954096 / engine 9bf48a434 plus existing working trees and the user's exported engine JARs. SkinnedPreviewBounds received an ownership/threading Javadoc clarification only. No SDK build/export/install/launch, source asset edit or push performed. Preserve concurrent asset-browser, ShaderNode, sky/fog and other changes.
## 2026-11-29 Texture Browser CPU previews and duplicate texture parameters

- Scoped SDK source base 87f954096 and engine source base 9bf48a434, plus these local changes. No engine API/export requirement is added. SDK build/package/install/launch remain user-owned. Original TestGame assets, unrelated source changes and the shared index are untouched. No push performed.
- Core TexturePreview no longer creates a SceneApplication, materials or geometry in its constructor. Local supported DDS/ASTC and PNG/JPEG/BMP/GIF use a bounded two-worker CPU queue, suitable mip selection, aspect-preserving fitting and a 16-entry per-preview image cache keyed by physical path, size, modification time and requested dimensions. The existing generated-DDS selection policy is respected, with on/off/on routing verified against a synthetic registry alias. Large browser requests have higher queue priority than small node thumbnails. Unsupported/dependency-only/cube/volume assets retain lazy renderer previews.
- Each selection invalidates previous work. CPU publication and renderer images/labels check the active request; folder selection cancels pending work. Browser dispose always cleans up, including OK/Cancel/No Texture, and closed previews reject late results. Renderer fallback failures show status instead of leaving an unreported blank preview. Borrowed textures are not disposed or recolored.
- Actual TestMatDef.j3md contains repeated Texture2D ColorMap declarations. The old preview updated only the first; the runtime retained the later declaration without its value. The regression reproduces that lost texture parameter. ShaderGraphPreviewMaterial applies one shared preview value to every legacy declaration; new same-name parameters are reused and conflicting types are rejected. For linear texture overrides, the isolated preview definition declares -LINEAR without mutating the source image or saved J3MD. Quoted paths plus Flip/Repeat options remain intact. This is preview state, not an automatic save of user preview values.
- Targeted whole-materialeditor compilation, annotation registration and existing EDT/preview checks pass. Exact native test uses the real SkinLut and SkinNormals DDS, PNG rewrite/cache invalidation and a forced stale-publication ordering. No SceneApplication exists during CPU tests. Latest exact-published request-to-icon measurements: LUT cold 113.4 ms, cached 10.7 ms, BC DDS cold 42.9 ms; earlier cold LUT runs were 83-105 ms. These are not an installed-SDK benchmark. Actual OpenGL 4.3/RTX 5080 rendering of the user's graph binds SkinLut, preserves the Linear requirement and Flip/Repeat, and produces red-channel variation 0..0.87841797 rather than fallback white. No SkinLut/ColorMap color-space warning occurs in the corrected path.
- Durable regression: jme3-materialeditor/test/manual/TextureFastCheck.java. Evidence and runnable targeted scripts: engine ignored build/texture-browser-fast/{run.ps1,material-final.log,published-native-final.log}; run run.ps1 -Published for the durable test. Native diagnostics use task-owned Bullet/LWJGL copies and exit normally (confirmed exit 0); installed cluster DLLs were not replaced. Other platforms and the full installed Texture Browser UI remain for user-build acceptance. Existing rendering/Lemur/scene-Agent plans remain unchanged.
## 2026-11-29 Material editor checkpoint revisions

- Tested source checkpoints: engine `c621b9e9341b12369ceeaa17a8bebfa9e6efd558` and SDK `2d37651168b0be6f9775194bd12b4719edce610f` on local branch `codex/shader-editor-assets-20261129`. Subsequent test/document-only checkpoints may follow. The current branch and shared index were preserved; matching scoped implementation remains in the working tree alongside independent changes. These checkpoints have not been pushed. See the following entry for feature behavior, verification commands/fixtures, engine export requirement and platform limits.

## 2026-11-29 Material shader workflows and Asset Browser responsiveness

- Scoped source checkpoint: `codex/shader-editor-assets-20261129` in the SDK and engine repositories, based on SDK `0f99a54cf` and exported engine `1382da690` (implementation `b23e9eaf4`). It includes the pending ShaderNode workflow sources required by these editor fixes. Current shared working-tree Fog, shadow, FBX, physics and packaging changes are separate work; preserve them. The checkpoint is created with an isolated Git index and does not switch the current branch or stage other chats' changes. Exact source checkpoint hashes are recorded by the following checkpoint note when present. No push is implied.
- Asset Browser publishes shallow folders/files before recursively indexing search results. Directory browsing and indexing have independent workers and stale-request guards. Native Explorer/DataObject discovery and recursive watch registration run away from EDT. Both native asset-node constructors schedule project-watch setup asynchronously; pending requests are deduplicated and project admission is checked after watch publication. General standalone `watch()` semantics remain available. Project close/registration races, partial failure/retry, first-listing events, navigation during indexing, project switch and stop are covered. Standalone actual TestGame timing changed cold choose from about 3.54 seconds to 14.1 ms and first folders to 69.4 ms; the asset set changed during concurrent editing. This is not an installed-SDK startup benchmark.
- Scene thumbnail/inspector copies retain sky/environment appearance controls, exclude infinite sky bounds from framing and keep caller-owned sky captures alive until physical preparation settles. Private managers are reused and capture resources are released on clear/close. Ordinary model/material/HDR images matched baseline exactly. Scene8's tested snapshot SHA was `62085f44603731b7079c1bbfa16be18b9371e84f34652a384b9baec183d446ba`; its file was subsequently edited externally, so do not describe that snapshot as the current scene. Shader cards display VS/FS/GS/TCS/TES/CS; `.geo/.geom`, `.tsctrl/.tesc`, `.tseval/.tese` are recognized. Shader-card cache v10 is separate from scene/model cache v9.
- `Create Material Instance...` is available in native Project Assets and Asset Browser for J3MD/J3M. J3MD creation copies every non-null supported default, including texture/color defaults, into explicit J3M parameters. Later J3MD default edits do not overwrite those values; shader logic continues referencing the definition. J3M creation copies saved parameter/render-state text once and has no parent-instance link. Cancel/no-overwrite/invalid-name/invalid-definition/EOF-comment behavior and actual native node actions are tested. Unsaved source editor changes are not copied. Unsupported definition defaults fail before publication rather than silently losing data.
- J3M's material-definition chooser accepts name/path keywords. Typing only filters; explicit selection/Enter commits, Escape restores. Graph tooltips follow the painted node at fractional zoom and describe purpose and GLSL ports. Time is elapsed engine seconds, not a normalized value; use Frac(Time*frequency) or Sin for cycles. Graph warnings follow installed SDK UI language, including English SDK on Chinese Windows. FS/FragmentShader display terminology is consistent; legacy search aliases and serialization keys remain accepted.
- LIVE is on by default, with an original BSD vector icon. An EDT timer redraws cached output cards and the expanded backdrop without per-frame asset reloads, source edits or saves. Hidden/clear/close pause or dispose work; reopening the same editor instance rebuilds private previews and resumes. Native Time->Frac pixels animate, pause and resume; cache-clear counts and dirty state stay unchanged during animation.
- VS and FS each provide float/int/vec2/vec3/vec4 literal nodes, with editable components, ordinary expression mappings and one-step undo/redo/save/reopen. The math/texture library provides 300 stage/type definitions for trigonometry, range operations, rounding, exponentials, vector utilities, UV panning/rotation, Fresnel and TextureSize2D. TextureSize2D queries mip-zero dimensions of the bound texture and outputs size, width, height and reciprocal texel size; it requires GLSL150. Sin/Cos use radians. Round preserves large integral float inputs and rounds ties toward positive infinity. Generated resources under `Shaders/ShaderNodeBuiltins` must ship with the project.
- Explicit VS/FS Global Reads menu/search entries read current stage globals. Global.position initially equals vec4(inPosition,1), may be overwritten, and is ultimately used for gl_Position; inPosition is the raw vec3 mesh attribute. Its incorrect vec4 preset/destination-based inference is fixed. Other saved/custom attribute widths and explicit swizzles are preserved. On first visual open, old invalid unswizzled inPosition mappings receive an undoable constructor repair in the document; opening does not rewrite disk. Save once to persist repair before loading that material in an application. All 32 supported float/vector stage/type conversion combinations link and render correct pixels; arrays/matrices/samplers retain conservative type checks. Failed conversion-resource writes clean up owned files and can retry.
- Dragging an input/output wire to blank canvas opens searchable compatible additions, identifying the selected typed port. Creation and connection are one undoable edit; reverse dragging, existing-wire cancel, sampler binding, numeric adaptation and stage restrictions use the same validation as manual wiring. Nested comments move their nested frames and contained nodes together, without implicitly selecting contents for deletion; saved movement endpoints include all moved frames/nodes.
- Saving J3MD refreshes exact matching materials in the current scene and independently open J3M previews. Parsing uses official preprocessing and a virtual terminal LF on workers; GL preload precedes transactional publication. Explicit values, texture identity, material sharing, keys, flags and render state survive. Invalid shader/type changes retain the last valid scene/preview, and a subsequent valid save recovers. Newer saves and scene switches supersede queued work. Custom Material subclasses retain their original behavior instead of being copied to base Material. No J3M/scene file is automatically rewritten. Cold text saves do not initialize GL. SceneApplication's new read-only getExistingApplication accessor supplies lifecycle-safe discovery.
- Code-only J3MD opens Text/Shader/History without graph Editor. Node or mixed-technique definitions retain Editor; blank/malformed definitions conservatively retain it. A full reopen reclassifies the current document while preserving canonical file MIME, normal editor/save/undo support and native file actions.
- GLSL New File contains six installed-engine source templates: Lighting/PBRLighting/Unshaded VS and FS. Creation copies exact installed source, imports and license text; use the matching original J3MD parameters/defines/world bindings/GLSL versions. Triangle pass-through and empty Geometry `.geo`, triangle and empty TCS `.tsctrl`, and triangle and empty TES `.tseval` are included. Geometry examples require GLSL150; tessellation requires GLSL400, Mesh.Mode.Patch and patch size 3. The engine General.cfg adds `.geo/.tesc/.tese` loader aliases and retains canonical suffixes. Export this engine configuration before the user's SDK build.
- Validation: isolated JDK25 compilation of 186 SDK sources passed against the exported engine and the already compiled scoped SceneApplication accessor. Current unrelated Fog source calls newer engine APIs, so a whole SDK build was neither performed nor claimed. Native OpenGL/AWT checks cover scene previews, LIVE reopen, real EditorCookie hot saves (macros/EOF/failure/recovery/rapid saves/stale scene), literal nodes (10 pixel +10 document combinations), 32 conversions, 300 math definitions, both-stage nonsquare texture queries and same-material texture replacement, geometry/tessellation rendering and template linking. Real FileBuilder copies and 14 template registrations passed; new suffixes resolve to GLSL DataObjects. Durable tests are in materialeditor test/manual and tools/tests; ignored evidence is under build/catalog-startup-check, asset-watch-lifecycle-check, asset-scene8-preview-check, shader-tooltip-audit, material-instance-check, material-definition-view-check, material-definition-reload-check, shader-live-preview-check, shader-template-check, and engine build/shader-{constant,math}-check. Native coverage is Windows/RTX5080; installed SDK and other OS checks remain user/release verification. No SDK build/export/install/launch was performed.

## 2026-11-29 volumetric fog controls and preview

- SceneComposer has a Volumetric Fog section saved through WorldSettings. The default is off. Enable for live preview, then apply density, height falloff, base height, distance, anisotropy, and scattering color. A global density of zero retains local Fog Volumes. Changes use one scene undo step. The preview's wrapper viewport binds the actual J3O settings separately from the existing post-processing controls, with the same settings lookup already used by GI.
- Add Spatial and the Spawn palette expose Fog Volume as a normal undoable node. Its enabled state, shape, density, scattering color and edge fade appear on the selected node. Translation, rotation and nonuniform scale place and shape the volume. Bounds display through the editor helpers and are not saved. Directional, point and spot light properties expose volumetric intensity and an independent managed-shadow request. Keep the regular Cast Shadow option on to obtain a managed shadow map.
- Matching engine source is required for WorldSettings, Light, FogVolume and ViewPort.setVolumetricFog. No SDK export/build/install/launch. Targeted JDK 25 compilation and action annotation registration passed. Isolated native AWT / OpenGL 4.3 SDK fixture on RTX 5080 verifies global default, enable and disable viewport binding, undo/redo, zero global density, local and light property edits, invalid input rejection, wire ellipsoid placement/scale and J3O roundtrip. Evidence: build/volumetric-fog-sdk-check/{sdk-compile,registration,smoke}.log. The isolated SDK check validates editor wiring; renderer image correctness and performance are tracked with the engine's separate checks.

## 2026-11-29 SDK SDR dithering default

- SDR output dithering now starts checked in the Post processing panel. EditorPostProcessing uses the same enabled fallback and seeds new scene options with 1 so normal post-processing persistence stores the default. Existing saved values override the seed, including explicit 0. The default applies to new scenes and files without a saved value; the preview still follows the existing shader-sRGB/output path.
- Source and diff checks pass. This is a default-value change using existing APIs; no new tests or SDK build/export/install/launch performed. User-requested mitigation note remains in the engine roadmap under SDR output dithering and automatic-exposure transitions.
## 2026-11-29 FBX declared texture fallback and primitive dialog width

- SDK-only follow-up; no engine API/export change or SDK build/install/launch. Existing unrelated source changes and original assets are preserved.
- Real source-folder Idle.fbx works with sibling textures. Copied FBX-only imports additionally need the still-valid absolute texture paths embedded by the exporter. ExternalAssetImport now scopes that fallback to its owning staging manager/worker, copies only declared regular image files into portable model-relative textures paths, and clears the scope in finally. UfbxLoader prefers every local candidate first; ordinary preview/runtime loading does not gain arbitrary absolute-path access. Staging registers its canonical restricted root explicitly. Successful FBX texture fallbacks clear earlier search-candidate misses with the same filename, instead of rejecting an otherwise loaded model.
- Native copied-file regression loads the user's Idle.fbx with one mesh, two textures and one animation clip. It stages only base-color and normal images. Tests use restricted canonical staging roots and the import scope, not an extra unrestricted FileLocator. Full import-dialog/output-publication acceptance remains for the user after SDK rebuild. Durable harness tools/tests/FbxDeclaredTextureCheck.java; evidence engine build/fbx-reimport/final.log. Ordinary loading without the import context remains a negative case.
- Primitive material discovery is asynchronous. Long project material names could enlarge JComboBox preferred size after the dialog was packed and clip the whole form, including spinners. AbstractNewGeometryPanel now uses its standard PBR path as a font/DPI-aware display prototype and exposes the complete selected path in a tooltip. All primitive dialogs reuse it; material discovery/selection and geometry values are unchanged.
- Native AWT PrimitiveWidthCheck passes fonts 14/18/24, adding and selecting a roughly 470-character path after packing. Preferred dimensions stay constant, spinner bounds fit, and tooltip text is complete. Evidence engine build/fbx-reimport/width.log; durable tools/tests/PrimitiveWidthCheck.java. Targeted source compilation passed; installed SDK/dark theme acceptance remains user-owned.
## 2026-11-29 final first-edit and save implementation checkpoint

- Compatible implementations: engine `b23e9eaf4c63d420c1ee009defd71c64af03c834` (including static-GI fix `168b0d9ca`) and SDK `d123a09a65490c05047d13b53e3222c1626e0078`. Later handoff-only commits may follow. Both source sets are required for the measured first-edit and save improvements; export the engine before the user rebuilds the SDK. No SDK build/export/install/launch or push was performed by the agent.
- Final read-only actual saveAsset after adding/moving Box and Quad is 479-535 ms in the workspace-copy/JFR fixture, versus 701-750 ms before the array writer change. Source TestScene2 and texture-registry hashes are unchanged. Disk-specific E: latency remains separate. The entries below distinguish rendering, encoding, UI discovery and BVH ownership changes and record their regression coverage.

## 2026-11-29 first primitive dialog and collision-BVH save safety

- AbstractNewGeometryPanel installs the same PBR/Lighting/Unshaded defaults immediately, discovers project/dependency material definitions on its existing-purpose worker, then updates Swing on EDT. Late results preserve the current selection and stale project requests are ignored. Discovery refreshes on each invocation; failure retains built-ins. Cold getMatDefs takes about 415-440 ms in the fixture and now runs off EDT. Native prepareCreateSpatial measured 1721 ms before and 1.46 ms after, but fixture initialization differed, so the entire difference must not be attributed solely to enumeration. The delayed-loader regression deterministically fails with the old EDT implementation and passes with the change.
- Actual scene save regression exposed a separate native BVH lifetime defect. Upstream MeshCollisionShape.setScale replaced an owned imported BoundingValueHierarchy with an untracked view even when the native BVH address was unchanged. Once GC collected the owned wrapper, the still-used native BVH could be freed; current patched Compound scaling exposed this on TestScene2. The retained licensed MeshCollisionShape patch replaces the wrapper only when the native address changes. It retains default BVH serialization, collision shapes, scale and simulation behavior. The existing related Compound read/clone/scale patch and Gradle distribution wiring are included as required delivery dependencies; both class entries are excluded from the upstream JAR before overlay, and SDK/project libraries receive the same patched JAR.
- Java 8 patch compilation, forced-GC/no-op-scale ownership and real-BVH-replacement tests pass. Full read-only TestScene2 survives three save/reload cycles with all 108 controls, three rigid bodies and 103 mesh shapes, preserving native bounds/masses/scales; final export samples are 759/637/583 ms. The old JAR fails the owner-retention assertion. All 19 existing collision roundtrip cases also pass. An earlier isolated export outlier was 7.8 seconds and is not claimed fixed as a general I/O limit. No physics controls were stripped from these persistence tests and no native binaries were changed.
- ModelTexturePreparation now checks existing DDS save dependencies using one GeneratedTextures registry snapshot instead of reparsing the registry per key. Missing entries still use the original per-key path and its current ownership/race checks. Existing/manual DDS files are not overwritten, no registry state persists across calls, and failures still abort before J3O replacement. Source comments include defaults, fallback and a step-by-step batch-save example. This is a modest metadata optimization, not an asynchronous scene writer or a guarantee of zero save latency.
- New PrimitiveMaterialChoicesSmoke, CollisionBvhOwnershipSmoke and GeneratedTextureSaveBatchSmoke pass. Existing GeneratedTexturesSmoke, AnimationEditorSmoke (locked replacement/rollback) and native AssetSaveProgressSmoke (queued wait, success, failure and direct retry) also pass with the new texture classes. Root actual saveAsset after adding/moving Box and Quad takes 701-750 ms in workspace copies with JFR; source/registry hashes are unchanged. Largest recorded GC pause is 17.34 ms and largest workspace write is 76.50 ms; these phase timings are not E: end-to-end promises. Reproduction: build/{minie-bvh-audit,texture-save-batch-check,scene-edit-stall}; first-edit GI link work is recorded in the sibling engine handoff.
- Original TestScene2 SHA-256 remains 7be4569ec45870c3ae8218ee136f2b12023c62df51a203fb12213f3baa1c61b3. Compatible engine implementation is 168b0d9ca; SDK base is 4960d15e4 plus these scoped edits; final paired implementation revisions follow. No SDK build/export/install/launch, user scene modification or push. Preserve unrelated ShaderNode, FBX, collision-view/layout, generated artifacts and handoff/roadmap working-tree changes.

## 2026-11-29 ShaderNode canvas edge expansion

- Source bases SDK `4960d15e4` and engine `ab961686c`, plus the scoped materialeditor edits. This is an SDK editor-only change; it introduces no engine API/export requirement. Full SDK build/package/install/launch remains user-owned. Unrelated engine/SDK changes and original project assets are preserved. These edits have not been committed or pushed.
- The supplied QQ20261129-052314-HD.mp4 (23.97 seconds) was actually decoded with an isolated installed Chrome headless instance. Sampled frames show connected nodes repeatedly clipping/stopping at the bottom at about 4/12/16/20/22 seconds. The shared DraggablePanel clamps every member to its current parent bounds, and the canvas only recomputes content size on release; there was no edge scrolling. The video alone does not demonstrate all four edges; separate native tests do.
- New module-local ShaderGraphDrag snapshots one entire moving selection and bypasses the shared fixed-parent clamp. Ordinary, output/interpolator and parameter nodes, selected groups and comment-contained nodes move together without independently clamping or changing their relative positions. The canvas expands during dragging and retains opened space, with no configured fixed canvas maximum. A stationary pointer within 36 screen pixels of any viewport edge continues scrolling via an EDT timer (30 ms, up to 24 logical screen pixels per tick).
- Left/top expansion inserts space before the existing origin and translates all graph items and the viewport by the same amount. Unselected items stay visually stationary; persisted model coordinates remain nonnegative. Pointer travel and viewport travel are combined so the grabbed header stays under the cursor through scrolling and repeated origin changes. Release commits every changed position, including unselected rebased items, with one layout Undo/Redo. Reader layouts are refreshed after restoration. Shader/J3MD semantics are unchanged. The timer stops on release, canvas clear and component removal; changing zoom during a drag commits that gesture instead of silently losing its positions.
- Targeted whole-materialeditor javac, template annotation registration and existing EDT/preview checks pass. Native AWT regression `test/unit/.../ShaderGraphCanvasBoundaryTest.java` passes 72 edge cases (single/mixed/comment group, four directions, 50/100/200% zoom, overshoot and stationary-edge hold), three repeated origin paths, zoom-interruption persistence and single commit for ordinary, mixed and comment groups, and clear cancellation. Group offsets, metadata for all rebased items, unselected screen stability and release timer shutdown are checked. The pre-fix baseline fails the right-edge clamp (requested 1786 logical pixels, actual 1276 at 50%). Published headless tests separately pass non-timer cases. Existing zoom/wheel regression still passes with at most 0.5 logical pixel anchor quantization and 72 pixels per ordinary notch.
- Actual NetBeans/AWT ShaderGraphWorkflowCheck passes left parameter-reference, top interpolator, right PBR and bottom output-card dragging. One Undo/Redo restores all 24 node positions; reference/channel encodings, fresh independent disk reads and close/reopen positions match. J3MD text stays unchanged, and existing shader/wire/source-caret checks pass. The test keeps DataObject-owned metadata and waits for close-save: injecting replacement Lookup metadata leaves a stale captured file-listener writer, which is not the real lifecycle. No production metadata or parameter-loader change was made. Evidence: build/shader-unified-search-check/workflow-boundary-final-lifecycle2.log.
- Exact published test commands from the engine workspace: `build/shader-canvas-boundary-check/run.ps1 -Published -Native` and `-Published` for headless cases; targeted compilation uses `build/shader-node-selection-check/verify.ps1 -Annotations`. Evidence: engine ignored `build/shader-canvas-boundary-check/{baseline.log,published-native-release-final.log,published-headless.log,module.log,zoom-regression.log,video-contact-sheet.png,assets/expanded-bottom-group.png}`. Native screenshots were inspected. Full installed SDK and other desktop platforms still require user-build acceptance.

## 2026-11-29 Physics tab width and compound clone offsets

- Physics tab content now uses the existing InspectorColumns.WidthTrackedPanel. Long owner/status labels can no longer enlarge its vertical-only scroll view beyond the Properties viewport. Isolated JDK25 compilation and PhysicsPanelLayoutSmoke pass headless and native AWT at widths 200/280/340/600 and heights 140/400, with long values and vertical overflow. Test preferences are in memory. Other tabs and shared layout code were not modified.
- User TestScene8 exposed a path omitted by the previous collision round-trip test: ordinary AssetManager.loadModel clones the loaded model. Minie CompoundCollisionShape.cloneFields creates an already scaled native parent, then attached children with unscaled offsets. The patch now scales child offsets when attaching to that cloned parent; read retains its separate unit-parent path. On the actual Plane, native collision center changes from (-2.1306677, 0.06740014, 2.131236) to (-0.19326901, 0.06740014, 0.1938374), matching mesh center within 1e-4. Box/Sphere and any offset compound can be affected independently of mass.
- Collision view now uses DebugShapeFactory.getDebugShape instead of flattening every shape with getDebugMesh, preserving compound child structure. CharacterControl now contributes its PhysicsCharacter debug shape. Source only; normal full SDK rebuild remains user-owned.
- Extended CollisionShapeRoundTripSmoke passes 19 cases at mass 0 and 3 where supported through four BinaryImporter/Spatial.clone/ordinary AssetManager.loadModel cycles. Checks include native centers, shape geometry and Character capsule scale/radius/height. Mesh broadphase extents can tighten by margin during clone, so native mesh padding has a documented allowance while geometry comparisons stay at 1e-4. The installed prior dependency fails the new mass-0 compound Box clone assertion (center becomes 1/2/3 instead of its scaled position). EditorPhysicsSmoke also passes falling/copy/reset/J3O regression. Patched Minie source separately compiles with --release 8.
- Actual TestScene8 plus an in-memory Character marker pass native OpenGL 4.3 offscreen rendering. Four save/ordinary-load cycles keep all final collision pixels byte-identical and all 6 objects visible. Output collision-{0..4}.png was inspected. Durable harness tools/tests/CollisionViewSmoke.java uses project scene read-only; the scene SHA256 remains 47EC19110965FBD45D8B722845AA8269760EEE283305C3B212C4E1C8002160E8. Evidence engine build/collision-scene8-check and build/physics-panel-layout-check. Tests use source bases engine ab961686c / SDK 4960d15e4 plus working trees. Full installed-editor acceptance and other OS natives remain unverified. No SDK build/export/install/launch or original asset writes performed.
## 2026-11-29 Minie JavaCompile task validation

- Fixed compileMinieFix missing sourceCompatibility and targetCompatibility. The Ant-based SDK root does not apply the Java plugin, so the standalone JavaCompile task must set both to 1.8 explicitly in addition to options.release=8. Patch bytecode target remains Java 8.
- Source/diff checks pass. Attempted isolated Gradle 9.2.1 task verification in engine build/minie-task-validation using the exact task block and installed dependency JARs. Gradle fails during native service startup loading native-platform.dll, before project/task validation, including a retry with native integration disabled. This is separate from the user's reported validation failure. No SDK build/export/install/launch performed. Prior isolated javac/native collision regression results remain recorded above.
## 2026-11-29 GI Volume environment specular multiplier

- Compatible implementation pair: engine `1b3148a1bf788f5adc029fe3b581b1f61bd0e620` and SDK `2a8ef73132c2be771b09fb9964d65877954f60a4`. Later documentation-only commits may follow. Use the matching engine for SDK runtime and project libraries; the user owns export and rebuilding.
- GI Light Probe Volume Properties now exposes EnvironmentLight specular GI intensity, default 0.05. The value uses the existing scene-property render-thread queue, dirty tracking and single undo/redo. Default restore is 0.05; finite nonnegative values including values above one are allowed. Invalid/null inputs are rejected before queueing and cannot dirty the scene. Read-only properties remain read-only. The engine applies it automatically after ordinary J3O loading; there is no per-material application setup or GI rebake.
- The multiplier affects only distant environment specular within usable GI coverage. Setting it to one restores the old mirror-lighting calculation at the same EnvironmentLight intensity. Sky creation now uses environment intensity 1.0 for solid/analytic/physical modes and 0.65 for HDRI/Cubemap/SixFaces through the engine factory; existing saved values and manually authored values after mode changes remain intact.
- Only SDK production source `JmeGiProbeVolume.java` and durable test `tools/tests/GiEnvironmentSpecularIntensityUiSmoke.java` changed. Java 11 targeted compilation and clean native AWT/SceneApplication property tests pass mutation, dirty/undo/redo/defaults, 0.05/0.25/1/1.5, invalid input, read-only, unchanged baked-data identity, J3O/reopened property and source-specific sky creation defaults. Diagnostic classpath uses matching current core/effects/desktop resources; the final run has no FrameGraph/render failures. Evidence: `build/gi-environment-specular-ui-check/{compile.log,native.log,native.args}`.
- Matching engine behavior, shader macros/global uniforms, solar flicker fix and rendering/performance validation are documented in the engine handoff. The local implementation pair is recorded above. No SDK build/export/package/install/launch or push was performed; the user owns matching binaries. Preserve unrelated ShaderNode, physics editor, FBX, preview and handoff changes.

## 2026-11-29 scene save feedback and thumbnail preparation

- Compatible scoped implementation revisions: SDK `69d4f42b3ec2af6f0b1a91a3c3d116276abf9e5b` and engine `06c90d298bd440b643281f850829f58cecfb0c1f`. Later handoff-only commits may follow; the user builds the SDK.
- Ordinary SaveCookie requests start one bottom progress handle immediately, including `Waiting for scene thread`, then reuse it through scene preparation, texture checks, serialization and destination replacement. Direct/save-on-close calls own their handle and remain synchronous. Thread-local handle ownership is cleared on success/failure. J3O serialization still runs against the stable render-thread scene, with the original atomic replacement, Windows reader fallback, backup/rollback and dirty-state behavior retained; no asynchronous writer or shared-mesh snapshot was introduced.
- Asset Browser model thumbnail load/clone/control stripping now runs on its existing private single worker, leaving only GPU rendering/readback on the scene thread. Lights, probes, materials, framing and target cleanup are retained. Native actual TestScene2 request A/B reduces render-thread thumbnail work from 1315/384/240 ms to 1175/242/167 ms; total request times are 5860/3183/2909 ms versus 6200/2904/2688 ms. This is a modest responsiveness improvement, not proof that the full 5-15 second wait is removed. Two PNGs are identical; one differs at three pixels by one byte, RGB MAE 0.0000153.
- Current AssetDataObject and AnimationEditorSupport compile in isolation. New `tools/tests/AssetSaveProgressSmoke.java` calls the real SaveCookie with a blocked native render queue, checks one live handle while queued/serializing, success completion, failure preserving file bytes/dirty state, and a direct retry after failure proving handle cleanup. Existing AnimationEditorSmoke passes, including Windows locked replacement and rollback. Evidence is under ignored `build/save-path-audit`.
- Actual-scene serialization alone is 0.44-0.61 seconds after native rendering/edits; temporary project-build copies on E: take 0.51-1.10 seconds to write/replace. The separate Reflection Probe freeze is reproduced in the engine diagnostics: new live-GI PBR reflection variants spend about 7.7-8.0 seconds each in NVIDIA glLinkProgram, two common variants per new probe-count combination. It is not a demonstrated per-material upload loop. Shader/capture/physics behavior remains unchanged; that first-use stall is still unresolved by these scoped SDK fixes.
- Compatible source bases: SDK 0dff6f989 and engine 06c90d298 plus the scoped engine ByteBuffer bulk-write change and these SDK source edits. TestScene2 SHA-256 remains `7be4569ec45870c3ae8218ee136f2b12023c62df51a203fb12213f3baa1c61b3`. No original project asset modification, SDK build/export/install/launch or push. Preserve unrelated active sky, FBX, collision and ShaderNode work; Lemur/dual-GUI and scene Agent plans are unchanged.

## 2026-11-29 Single FBX external texture dependencies

- SDK logs identify Idle.fbx failing on an absolute authoring path to Robot_Tex_baseColor.jpeg. The texture exists beside the supplied source under textures, but isolated import staged only the FBX. ExternalAssetImport now stages requested FBX dependencies from the source directory as the loader requests asset keys, preserving subdirectories and limiting resolved files to that source tree. UfbxLoader additionally resolves absolute/stale references through sibling textures/Textures directories before the existing basename fallback. Embedded textures keep their existing path.
- Import error dialogs now include cause-chain messages, exposing the missing texture rather than only the outer AssetLoadException. Source comments document the sidecar lookup behavior.
- SDK source base 0dff6f989 plus working tree. Isolated JDK25 compilation and native ufbx tests load the user's E:/MyFiles/Resouces/Models/GLTFs/FuturisticRobot_mk-1/Idle.fbx. Both Models/FuturisticRobot/Idle.fbx and root Idle.fbx staged layouts pass FBX_DEPENDENCY_PASS with 1 mesh, 2 texture references and 1 animation clip. Only the requested base-color/normal sidecars are staged. Test uses ProjectAssetManager with an explicit isolated file locator, not the full import options/publication UI. Durable harness tools/tests/FbxDependencyCheck.java; evidence build/fbx-dependency-check. No SDK build/install/launch or original project/source asset edits performed. Full conversion UI and generated-output publication await user verification after rebuild.
## 2026-11-29 Sky and EnvironmentLight editor integration

- Compatible implementation pair: engine `cf8839a0be60d22a1c1071b743f3e30d257abb09` and SDK `d4f8f118a9e448ec4b619ca6a3f8649c522e4510`. Later handoff-only checkpoints may follow. Use the same engine for SDK runtime and project libraries in the user's next engine export and SDK rebuild; these are source revisions, not newly installed binaries. No SDK build, export, package, installation or launch was performed; no scene asset was rewritten, and no push was performed.
- Right-click Add Spatial and the SceneComposer Spawn palette share `AddSkyboxAction`'s new `Sky...` command. A new SkyWizardPanel collects Solid color, Texture, Preetham procedural sky and Hillaire physical atmosphere settings. Texture remains the creation default and requires an asset. HDRI, packed Cubemap and six independently selected +X/-X/+Y/-Y/+Z/-Z sources use the engine's Savable SkySettings. The legacy Terrain Editor wizard uses the same new panel/factory path; historical wizard classes/configurations remain available for compatibility. New creation does not translate the sky to the spawn drop point.
- Sky geometries expose mode-specific source and atmosphere properties. Source rotation, intensity, color, texture layout and six authored face references are stored in the engine settings rather than SDK-only metadata. Cubemap assignments retain or resolve a CubeMap TextureKey on the scene thread. Sun binding defaults to Automatic; an explicit DirectionalLight picker lists same-name objects separately and stores the exact reference without cloning it. Manual binding exposes elevation, azimuth, direction, color and intensity. The creation wizard offers Automatic/Manual; selecting a particular existing light is done afterwards in Sky properties. Property mutations use the established render-thread property/undo path, and dependent sheets refresh on EDT after the queued mutation, excluding initialization notifications.
- The explorer displays EnvironmentLight for both new EnvironmentLight objects and historical SkyLight objects. JmeSkyLight is a deprecated compatibility wrapper that retains the original engine light identity. Source mode exposes Off, FollowSky and Custom; Custom offers HDRI/Cubemap/SixFaces authoring, while Off retains the component, parameters and binding. Environment intensity, diffuse enablement, capture resolution and Refresh maps remain available. New source UI does not turn local reflection probes into environment lights or introduce per-material scene setup.
- Deleting a bound Sky or EnvironmentLight removes the paired object by control/light identity, never by name. One scene edit restores the original sky/light objects and child position, and leaves same-name unrelated pairs intact. Initial creation/deletion is enqueued without waiting for GPU/render work on EDT; stale queued deletions are rejected when the current SceneRequest changes. Read-only light nodes cannot be deleted. The shared AbstractUndoableSceneEdit undo/redo contract remains unchanged, including its existing synchronous render-queue wait. Existing J3O saving and its serialize-before-replacement/backup fallback are reused; this integration does not replace the common save implementation.
- Tools -> Textures -> SkyLutTool uses the same real SkyLutGenerator as the engine, on a SwingWorker. It exposes optical coefficients, integration quality and table dimensions, previews sampled transmittance/multiple-scattering float payloads with display conversion, and selects an open project's Assets through the existing SDK selection bridge. Export serializes a `.sky-lut.j3o` and matching `.sky-settings.j3o` before publication; the settings retain PhysicalAtmosphere mode, optical parameters and the asset-relative LUT path. Explicit replacement keeps rollback backups; atomic moves are preferred, ordinary moves are the non-crash-atomic fallback. Closing cancels generation; a publication already underway completes or restores its files. The tool does not modify a live scene or save an existing scene automatically.
- JDK25 targeted compilation of the changed SDK sources and required engine API classes passed. NetBeans annotation processing separately produced the EnvironmentLight node service, Sky creation service and the SkyLutTool menu/action layer. `SkyPropertySmoke` passed real EDT property construction for all sky modes/layouts, six individual face fields, explicit/manual sun fields, Custom/Off grouping and the legacy explorer wrapper. `SkyLutEditorSmoke` passed required-texture validation, default optical-value preservation, real small-resolution LUT generation, finite/ranged payload checks, both J3O round trips, ordinary AssetManager/AssetKey loading, matching parameters/relative keys, refused replacement preserving original bytes, mismatched-parameter rejection and path-escape rejection.
- The final SDK-only targeted compile also passed against the engine's unified clean `../jmonkeyengine/build/sky-system-check/classes` snapshot, with a separately pinned final snapshot and empty source path; no earlier environment/sky diagnostic class overlays are used. It explicitly compiled 22 SDK Java sources including the three isolated checks and produced 91 classes; it did not build SDK modules, implicitly compile engine source or replace installed libraries. Final arguments and output are `final-stable-sdk.args` and `final-stable-sdk.log`; earlier results remain in `stable-sdk.log`.
- `SkyPairingEditorSmoke` passed in an isolated native AWT/SceneApplication window at Windows 125% DPI on RTX 5080 / OpenGL 4.3. It blocks the render queue before requesting deletion to verify EDT returns; covers deletion from each side, one undo/redo, exact object/child-index restoration, same-name unrelated pairs, Off persistence, J3O reload followed by immediate detach, same-name directional-light picker/reference undo and real six-face DDS loading with a typed Cubemap key. The fixture deliberately culls its sky geometry: this is editor/lifecycle/serialization evidence, not a sky-image, physical-atmosphere accuracy or performance claim. Full installed SDK UI appearance, other OS/GPU backends, and forced interruption during multi-file publication were not verified. Engine rendering/capture validation and remaining rendering issues belong to the engine handoff.
- Durable checks are `tools/tests/SkyPropertySmoke.java`, `SkyLutEditorSmoke.java` and `SkyPairingEditorSmoke.java`. Evidence and exact diagnostic javac/java arguments are under ignored `build/sky-editor-check`: `compile.log`, `sdk-final.log`, `stable-sdk.log`, `property.log`, `run.log`, `native.log`, `registration.log`, and `registration/META-INF`. Native diagnostics used already bundled Windows Bullet/LWJGL libraries from a task-owned directory, with the supported no-extraction override; no dependency was downloaded or installed. Preserve the unrelated ShaderNode, collision, deployment and project-metadata changes and all handoff sections below. Lemur/dual-GUI and scene Agent backlogs remain unimplemented plans outside this work.

## 2026-11-29 ShaderNode selection, navigation, search and source editing

- SDK-only local changes on source base `0dff6f989`, confined to jme3-materialeditor and this handoff. No new engine API/export is required for these editor fixes. Final native tests use the existing local 3.10.0-local-SNAPSHOT export from dev_sky_fog_sytem/ab93b0b (engine source base ab93b0b31). Full SDK build/package/install/launch remain user-owned; installed modules and original TestGame assets were not replaced. Preserve unrelated engine/SDK work. These edits have not been committed or pushed.
- Marquee selection now includes ordinary nodes, parameter views, VertexShaderOutput, PixelShaderOutput, interpolator readers and global-read cards, using the same selectedItems/drag path as Ctrl selection. Dragging either an ordinary node or a reader moves the mixed selection and saves all positions. Reverse/partial rectangles, Ctrl addition, Shift removal and blank clearing remain supported. Comment backgrounds do not absorb node marquee selection. The change is module-local; shared core Diagram/DraggablePanel are untouched.
- Delete is bound at canvas/descendant focus scopes and handles all graph node/card types. Text editors keep text Delete. Ordinary-node/edge handlers consume the key so one cancellation does not open another prompt. Reader deletion removes that view and its incident mappings while retaining shared channel declarations and other readers; output/global cards use optional hiddenCards layout metadata to stay deleted after reload and can be re-added. Existing atomic interpolator edit machinery is retained. Actual NetBeans document Undo of the new deletion cases was not separately exercised.
- ShaderGraphZoom replaces only this editor wrapper's wheel handlers. Exact anchor coordinates plus scoped protection against the shared wrapper's delayed callbacks prevent rapid zoom/ordinary-scroll sequences from pulling the viewport back. The ordinary wheel unit is 24 logical pixels (72 per notch with the tested scroll amount of 3), including fractional movement and horizontal fallback. Prior nested-buffer/dirty-region paint fixes remain. Tests also cover resize and mixed Shift release before queued callbacks drain.
- The Add popup now starts with a text field. Nonempty queries list all matches grouped as WorldParam, MaterialParam, Attribute/Input, ShaderNode and actions; empty queries restore the original menu. Matching covers names, GLSL/material types and aliases, node ports, paths and documentation. Up/Down/Enter/Escape work, category headers and disabled unique outputs are not activated. Project/dependency J3SN indexing runs in the background and results are not arbitrarily truncated. Typed material results open creation with that type selected; references retain shared parameter behavior.
- Source editing now checks both the owning J3SN and each referenced file. Engine Common/MatDefs/ShaderNodes, SDK-generated Shaders/ShaderNodeBuiltins (including writable project copies), and external dependencies are read-only. Project-owned custom definitions and their project-local source files remain editable. Read-only tabs use detached snapshots. ShaderEditPanel detaches the prior live document before inserting a snapshot, preventing built-in text from modifying the previous project file. Each editable source document keeps its own Undo manager across tabs; focus-aware toolbar/menu routing keeps source and graph histories separate. Viewing a built-in no longer discards the J3MD graph Undo history. Source histories/listeners are cleaned up when the editor closes. Resetting the old caret before document replacement prevents NetBeans row-highlighter offsets from leaking into an empty document; final actual workflow asserts no BadLocationException on close.
- Replacing an input wire now removes the previous incoming mapping/wire inside one atomic graph/document/layout edit. Previously the drag appended a second wire and left the old mapping. Nested parameter/interpolator changes share the transaction; one Undo/Redo restores source and reference/channel metadata. Rejected links preserve the old graph and pending Redo. Actual NetBeans workflow checks cover replacement, source-pane read-only viewing, rejection, Undo and Redo.
- Numeric float/vec2/vec3/vec4 links insert visible, ordinary typed conversion ShaderNodes, rather than relying on the engine's partial component assignment. Scalar expansion broadcasts, shrinking takes leading components, and vector expansion fills z=0 and w=1. Explicit stored swizzles remain intact; arrays, matrices and samplers are not auto-converted. Generated J3SN and stage-specific .vert/.frag assets live under content-addressed Shaders/ShaderNodeBuiltins/Conversions and must ship with the material. Existing files are never blindly overwritten. The normal engine generator retains dependency ordering and runtime loading; no engine generator change is needed. One Undo removes the inserted adapter and restores the prior input; Redo and actual driver compilation pass. The 32 source/target/stage cases (float/vec2/vec3/vec4 in VS and PS) are saved and loaded through fresh ordinary DesktopAssetManagers, rendered to RGBA32F, and match expected pixels with zero measured error.
- Audited the full engine ShaderNode library: 90 original definitions (47 VS/43 PS), including 26 Math pairs and six BasicColor pairs. ConstructColor (r/g/b/a -> vec4) and ConstructVec4 already have Fragment versions. Added four SDK-owned PS variants of genuinely stage-neutral VS-only helpers: FragmentMat3Vec3Mult, FragmentTransformPosition, FragmentPerspectiveDivide and FragmentReflect. All 94 definitions driver-compile on RTX 5080/OpenGL 4.3. Engine built-in resources are unchanged; the picker materializes portable project-local definitions when selected. Skinning, vertex outputs and vertex pipeline helpers retain stage restrictions.
- Both node selection and unified Add search show [VS]/[PS] stage labels and accept stage aliases (VS/vertex and PS/FS/pixel/fragment). Search still matches names, paths, documentation, ports and material types. Repeated BaseColor search/context additions create independent node views of one parameter; actual workflow verifies three views, synchronized previews/default, deleting one view, metadata reload and a single GLSL uniform declaration.
- Fresh graphs without authored positions auto-layout once, excluding legacy default positions from the authored-layout check. Existing stored layouts stay intact. Creating a GBuffer technique explicitly requests auto-layout after graph construction, including when old GBuffer metadata exists. DefineBlock serializes unmapped constants as native bare names (for example DEFERRED_GBUFFER), accepts legacy empty-colon constants and no longer warns that intentional constants lack material parameters. This does not add a new material parameter or change the intended macro value.
- Final JDK25 whole-module targeted compilation, template annotation registration and existing ShaderGraphEditorTest pass. All 12 DefineBlockTest cases pass. Native AWT ShaderGraphSelectionTest passes mixed six-node selection/group movement/persistence at 50/100/200%, actual Delete confirmation/cancellation and mixed ordinary/reader/terminal deletion. The retained baseline selects only two of six at 50% and fails. Settled native screenshots were inspected; early screenshots captured during Windows fade-in are not the final visual evidence.
- ShaderGraphZoomMotionTest passes rapid five-event zoom, 20 round trips, mixed ordinary wheel, resize, horizontal fallback and precise scrolling. Old first-event anchor error is 92.5 logical pixels; fixed maximum is 0.5 (integer viewport quantization). Native toolbar/border sentinels stay intact. ShaderNodeSourceFilesTest uses real NetBeans EditorCookie documents to edit/save custom .frag and .j3sn files, switch to built-in snapshots and return without source contamination; protected generated files remain unchanged. These checks use a visible desktop toolkit, not a headless preview claim. The supplied MP4 was not decoded; no video-specific observation is claimed.
- ShaderAddSearchTest passes grouped Tex/type/AND queries, disabled selection/keyboard behavior, 258 matching entries without truncation and actual temporary-project asynchronous J3SN indexing/selection. ShaderGraphWorkflowCheck uses a fresh template and actual NetBeans/AWT/OpenGL: first open has 20 nonoverlapping panels without manually invoking layout; authored positions survive disk metadata reload; newly created/re-created GBuffer has 21 nonoverlapping panels; GBuffer shaders driver-compile; legacy constant editing, text Undo, undoing GBuffer creation and re-adding it all pass without Define warnings. Saved source equals the active document after native LF/CRLF normalization (the platform changes line endings only).
- Durable tests are module test/unit editor ShaderGraphSelectionTest, ShaderGraphZoomMotionTest, ShaderNodeSourceFilesTest, ShaderAddSearchTest; fileStructure/DefineBlockTest; and test/manual/{ShaderGraphWorkflowCheck,BuiltinShaderNodeSweep,NumericConversionNativeCheck}. Evidence in the engine ignored build directories: shader-node-selection-check/{baseline.log,mixed-delete-native.log,module-final.log,define-parser.log,assets/*.png}, shader-zoom-motion-check/{mixed-fixed.log,zoom-native.log,readonly-native-clean.log,source-undo-native.log,source-caret-native.log,native-zoom.png}, shader-unified-search-check/{final.log,workflow.log,workflow-reference-native.log,workflow-final-source-caret.log,search-final.log,grouped-search.png}; shader-node-selection-check/{stage-labels.log,library94-published-native.log,numeric-published-native.log}. Isolated NetBeans runs retain platform keymap/SLF4J warnings, not shader/Define failures. Full installed SDK interaction and other desktop platforms still require user-build verification.
- Re-run isolated diagnostics from the engine workspace using build/shader-node-selection-check/verify.ps1 -Annotations, numeric-native.ps1 -Published and library-native-published.ps1 (under that same diagnostic directory). The durable manual test class Javadoc lists required capabilities and inputs. Exact published library/numeric sources were compiled and executed; the library test writes its own fixtures. These are targeted checks, not SDK build/export tasks.
- Declarative material RenderPasses/Repeat remains a separate unimplemented plan in the engine `multpass.md` and rendering roadmap. Lemur/dual-GUI and scene Agent backlogs are also unchanged; none were implemented as part of these editor fixes.

## 2026-11-29 Collision dimensions after J3O reload

- Reproduced upstream Minie 9.0.3 CompoundCollisionShape.read applying the serialized parent scale to children whose saved scale already includes that factor. The failure occurs at mass 0 as well as dynamic bodies. Box model-bounds and sphere model-bounds use compound wrappers, so this affects both and any other scaled compound child.
- Retained licensed upstream Java source plus a local fix under patches/minie. Read restores saved child scales after parent/offset scaling and recalculates AABB. Compound scaling also refreshes MeshCollisionShape BVH wrappers, fixing a native crash reproduced when saving a scaled mesh child. Default BVH serialization remains enabled.
- build.gradle now creates one patched Minie dependency for both editor base libraries and distributed project libraries. SDK build remains user-owned and was not run. Gradle task integration is source-reviewed, not executed. External games fetching original Maven Minie must use the patched dependency too. Previously persisted corrupted shapes require Rebuild after installing the new SDK, because original dimensions cannot be inferred reliably.
- Paired source bases engine ab93b0b31 / SDK 0dff6f989 with current working trees. Isolated JDK25 compilation and bundled Windows Libbulletjme 22.0.3 regression pass COLLISION_SHAPE_ROUNDTRIP_PASS cases=19. Four successive J3O cycles compare native bounds for direct/compound Box, MultiSphere, Capsule, Hull and static Mesh at mass 0/3 where supported; CharacterControl verifies scale/radius/height. Unpatched binary fails on the first mass-0 compound Box reload. Full editor Rebuild/save UI, other OS natives and Gradle packaging await user builds. Evidence build/collision-roundtrip-check. No user scene modified or SDK built/installed/launched.
## 2026-11-28 deferred GI specular occlusion integration

- Requires engine implementation `f8a2c8fce4f75621468cc35d5b9a8a645dbb8b01` for the SDK runtime and project dependencies. Documentation-only engine checkpoints may follow. The user owns engine export and the SDK rebuild.
- The existing World Settings / GI streaming `GI specular occlusion` checkbox and 0.1/0.3 roughness controls now also drive the matching engine's Deferred, TiledDeferredCPU and TiledDeferredGPU PBR paths. The SDK-only source change updates the tooltip; Apply/save/reopen/ordinary Java J3O attachment use the existing scene-owned policy. No new UI control, material iteration or J3O migration is introduced. No rebake is needed.
- The engine reuses existing deferred storage and incident GI instead of adding buffers/textures/passes or moving dynamic Probe GI into GBuffer. Disabled macro variants preserve the old layout, shader IDs/sort keys and batching. TestScene2's three deferred paths, Static/Dynamic and full/half GI combinations pass new-OFF versus old-OFF and OFF restoration at zero pixel tolerance, with unchanged targets/pass lists. The engine handoff contains native numerical and performance evidence. A separate `Inherit` routing fix also makes the saved setting work when a game leaves its viewport path inherited.
- The user owns engine export and SDK/project-library builds. No SDK build, package, installation, launch or scene-asset rewrite was performed. Preserve concurrent ShaderNode work and its handoff sections; Lemur/dual-GUI and scene Agent backlog items remain pending. Compatible implementation revisions and final runtime/performance results are recorded with the engine change.

## 2026-11-28 ShaderNode native zoom repaint correction

- The two user screenshots were reproduced in a visible native AWT frame at Windows 125% DPI. The earlier offscreen BufferedImage/printAll checks did not exercise live RepaintManager double buffering and were insufficient to validate interactive zoom.
- Direct transformed Diagram.paint bypassed JLayer's ancestor-buffer propagation. The nested diagram then reused the active window buffer, causing gray strips, clipped nodes and painting outside the graph. Descendant dirty rectangles also used model coordinates and could be discarded against unscaled ancestor bounds before reaching the zoom layer.
- ShaderGraphZoom now disables nested buffering only inside its graph subtree, tracks added/removed descendants and restores original flags when detached. It forwards visual properties, document/caret changes and focused caret blinking to canvas invalidation, while normal paint preserves editable text/carets. ShaderNodeDiagram forwards model-space repaint requests to the scaled wrapper. The material editor viewport uses SIMPLE_SCROLL_MODE to avoid stale blit copies. Zoomed updates redraw the whole graph canvas. No shared core graph, engine renderer, shader generation or material asset code was changed for this correction.
- Source changes are in jme3-materialeditor only. JDK25 targeted compilation of the whole module, annotation/template registration and existing EDT/preview checks passed. The isolated native material preview test passed 17 consecutive wheel/scroll/child-update states at 125% DPI, including previews and text beyond the unscaled boundary at 50%, scrolling and caret updates at 160%. Toolbar pixels and an external border sentinel stayed unchanged in every state. Flat node/control interiors matched full repaint in all states. Non-wheel updates matched every pixel. Small fractional-DPI text/stroke edge differences on wheel states are excluded from the flat-interior assertion.
- Durable regression is test/manual/ShaderGraphLivePaintCheck.java, invoked by MaterialPreviewLegacySmoke with -Dshader.zoom.live=true. It targets wheel events to its own native frame and uses Robot only for screen capture, with no global keyboard/mouse injection. Evidence is in the engine checkout's ignored build/shader-node-preview-smoke/live-published.log and assets/live-*-frame.png. The exact published helper and fixture passed. The pre-fix native baseline shows the same visible corruption and fails the flat-interior oracle with 6527 damaged pixels at zoom 0.564, versus zero after this fix. Test assets are copies and original project files are untouched.
- This SDK-only correction uses the already exported engine JAR dev_sky_fog_sytem / 5aebfee85. No new engine API or export is required for it. Full SDK building, installation and launch remain user-owned. The fix is local and has not been committed or pushed. The existing Lemur/dual-GUI and scene Agent backlog remains pending and was not implemented here.

## 2026-11-28 ShaderNode 实际预览修复与自定义插值读取节点

- 本轮在现有 ShaderNode 工作区上逐项修改，源码范围为 jme3-materialeditor。用户保留 SDK 构建与启动。测试使用当前本机已导出的 engine JAR，记录 dev_sky_fog_sytem / 5aebfee85，不代表重新构建的 SDK。未提交或推送本轮修改。
- 实际 TestGame/MatDefs/TestMatDef2.j3md 引用旧内置 PBR 定义。旧定义在 SDK 预览路径编译失败；初次打开图编辑页会生成兼容资源并将 Definition 引用作为可撤销的文档修改，保存后供游戏使用。原文档在用户保存前保持磁盘内容。另修复 portable PBR 对方向光错误应用聚光衰减造成黑色预览球的问题。
- VertexShaderOutput 保留 Position 写入入口。自定义通道通过 Add Interpolator 声明名称、float/vec2/vec3/vec4 类型，再连接同类型顶点输出。空白处右键可重复添加 VsToPsInterpolator，每个读取节点同时显示已声明通道和片元的 Screen Position／Depth。读取节点只连接附近片元输入，无跨画布的输出节点→片元连线。所有副本同步新增、改名、改类型和删除。名称和副本位置存到每个 Technique 的编辑器元数据；运行时使用标准 J3MD 映射，不依赖 SDK 元数据。
- 名称修改保留连接，同类型提供者替换保留消费者、条件及 swizzle。改类型时清除旧类型提供者与消费者，可用一次撤销恢复。未绑定顶点输出的通道会禁止片元连接并给出提示。Screen Position 对应 gl_FragCoord，Depth 是它的 z 分量；如需插值裁剪空间坐标，可声明 vec4 通道连接自己的投影位置输出。顶点 Global 旧输入显示为独立 Global Reads，避免画成位置输出反馈。默认通道采用 worldPosition、worldNormal、viewDir 等源端口名，重名才加数字。编辑操作仅在 VertexShaderOutput，读取节点中的通道为只读。
- 端口颜色按活动连接更新，反向线走近侧通道。Auto Layout 保留备注组及组内节点位置，备注拖动包含输出／读取卡，布局和通道元数据独立保存。ShaderNode 专用缩放绘制修复了缩小时背景裁剪和空白命中，未修改共享节点组件。
- Create PBR GBuffer 显式从终端 PBRLighting 的 Default 图生成独立可编辑的 GBuffer Technique 与 PbrSurfaceOutput，使用引擎 ShadingId／DeferredSurface 契约。Forward 与 GBuffer 图各自编辑。带任意最终颜色处理或不兼容透明／深度状态的图会提示原因；无 GBuffer 的普通材质继续使用引擎 Forward 回退。GBuffer 编辑页缩略图明确使用 Forward 表面预览。该入口覆盖基础 PBR 表面、环境项与自发光，不等同引擎标准 PBR 的所有扩展功能自动映射。
- 新节点外观沿用原有 NodePanel 的灰色主体、字号、边框、阶段图标及黄色 VS／蓝色 FS 标题渐变。VertexShaderOutput、PixelShaderOutput、GBufferOutput 可从右键菜单添加；相应终端已存在时置灰。旧输出布局键兼容。GBufferOutput 是五路原始 MRT 终端，PBR 打包节点通过标准端口连接它。它按材质的 ShadingId 写入共享头，记录内容必须与对应解码器一致。
- 材质参数支持 Add Parameter Reference。同一个参数可有多个独立布局的来源节点，各自连接附近消费者。值和默认值同步更新，删除视图及其连线保留共享参数。通过明确的 Remove Material Parameter 才删除定义。所有视图按 Technique 保存在元数据，J3MD 中仍是一份参数定义及标准 MatParam 映射。
- Add Node 增加搜索框，按路径、节点名、阶段和说明匹配多个关键字，保留目录分类。Up／Down 选择，Enter 确认，Escape 关闭；元数据后台索引。沿用原有按定义文件添加节点的行为。
- 验证实际运行。JDK25 全 materialeditor 定向编译与模板注册通过。实际 AWT 搜索弹窗通过异步索引、名称/说明过滤及键盘确认。EDT 测试覆盖自定义 UserNodes.j3sn、新增端口重载、多读取副本同步、原生映射重载、近距和反向路由、备注组、缩放视口四角与搜索。真实 NetBeans 文档与 SDK SceneApplication／MatPanel／MaterialPreviewRenderer 复现旧红叉并验证修复后的有明暗球体、一次 Undo／Redo、保存重开及通道复合撤销。实际编辑器 100%／50% PNG 已检查。RTX5080／OpenGL4.3 的 DeferredPipeline 对三组金属度／粗糙度与标准 PBR 像素匹配，并验证自定义上游 Tint、Screen Position／Depth。真实 FileBuilder 创建模板与资源、用新 AssetManager 加载通过。另以六种阶段节点与连线顺序保存 J3MD，实际 OpenGL 像素一致；两份参数视图与两份通道读取视图保存重开后，GLSL 各阶段只声明一个共享 uniform/varying，1024 像素与原图逐个相等。
- 证据位于引擎 ignored build/shader-node-preview-smoke/actual-preview.log 和 assets/legacy-graph-zoom-{1.0,0.5}.png，build/shader-node-verify/deferred-native.log；持久回归代码在模块 test/unit 与 test/manual。完整 SDK 的用户安装环境与其他 GPU 后端仍需用户重建后检查。



## 2026-11-28 shared SDK/runtime generated-texture preference

- Requires engine implementation `0e2b3f9c4`. Ordinary DesktopAssetManager loadModel now automatically resolves valid SDK-generated DDS for PNG/JPG logical keys. ProjectAssetManager shares its parent preference instead of maintaining a separate flag. Disabling SDK generated-texture preview stays off when delegation reaches the parent, while SDK repair, aliases, texture-revision invalidation and same-value setter refresh remain intact. No normal application material setup or GI rebake is needed. Package source images, generated outputs and the root registry together; missing/stale/undecodable variants fall back to source. Already attached resources need scene reload to switch. The runtime path is read-only and requires BC3 support.
- Targeted SDK compilation passed. The updated ModelTextureMappingSmoke adds parent-reference toggling and same-value model-cache refresh assertions; it compiles, but the full conversion toolchain was not rerun. A separate read-only actual-project CPU run passed SDK/runtime default/on/off/on payload equality, explicit DDS while off, same-value refresh and unchanged registry (`build/runtime-texture-policy-check/run.log`). Engine 16-case CPU tests, native runnable example and ordinary-Java TestScene2 pixel checks pass; details are in the engine handoff.
- No SDK build/export/deployment, original project asset write or ShaderNode change was performed for this integration. The user's next SDK build must use the new engine API and matching SDK sources. The previous texture-policy gap below is now addressed in source; installed binaries do not update automatically.

## 2026-11-28 TestScene2 runtime/preview texture audit

- Actual deployed cluster-JAR diagnostics show saved GI specular occlusion, resident Lightmaps and post-processing all apply in ordinary Java. The scene explicitly selects SDR, overriding the application's saved HDR request. The initial build-only PNG comparison incorrectly disabled gamma and added Reinhard after FPP; corrected captures use identical gamma, camera, exposure and GPU sRGB presentation. Do not interpret that old PNG as the actual game's display.
- Current TestScene2 embeds PNG/JPG logical texture keys and no AssetLinkNode. The Sponza node's `.gltf` name does not cause external glTF reloading. ProjectAssetManager transparently selects registered DXT5 DDS while retaining those logical keys; ordinary DesktopAssetManager loads the original PNG/JPG. CPU inventory found 311 of 312 parameter slots differ in actual format/mips/data, with matching key, color space and sampler. Using the same SDK texture selection in a build-only Java diagnostic makes pre-FPP pixels byte-identical; final display images are almost equal, with small TAA-history differences. See engine `build/skylight-default-check/game-parity-generated-clean.log` and SDK `build/post-restore-audit/texture-run-inventory.log`.
- SDK logical-key remapping dates to `ebf74c16c` (2026-11-16); `217d403bc` (2026-11-22) adds direct DDS references for FBX while retaining glTF logical references, and `7fa7f2835` (2026-11-24) adds direct-key export. Explicit `.png.dds` keys still load DDS in both managers; remapping does not turn them into PNG references. The earlier 80 MB scene is unavailable, so its past keys cannot be established. The current GI changes did not alter this texture-loading chain. No source scene/manifest was changed, no SDK build was run, and no production runtime/preview texture-policy fix was added. Treat this consistency gap separately from GI tuning; do not require NetBeans-dependent ProjectAssetManager in game code as a fix.

## 2026-11-28 scene GI specular roughness range and SkyLight default

- Requires engine implementation `40a6d0a6d` (which also includes PBR ShaderNode helper fix `7d8e4c030`). Matching engine export and SDK rebuilding remain user-owned; no installed module was replaced here.
- World Settings / GI streaming now exposes GI specular occlusion roughness start/end, default 0.1/0.3. Below start, preserve reflections; above end, apply the existing full GI attenuation estimate; interpolate smoothly in between. These are scene settings, not a low-metallic reflection cut-off. The controls follow the checkbox, and Apply validates finite `0 <= start < end <= 1` values before one atomic render-thread update. Defaults, scene reopening and J3O persistence retain the range. GiPreview propagates it even when GI preview is disabled; the engine applies it automatically in Java after scene attachment.
- Targeted compilation and `tools/tests/GiSpecularOcclusionUiSmoke.java` isolated real AWT checks passed custom 0.2/0.6 Apply/save/reopen, feature on/off persistence, defaults, invalid input rejection without world mutation, viewport propagation and absence of authored feature material parameters. Evidence: `build/gi-specular-settings-check/run.log` (`GI_SPECULAR_OCCLUSION_UI_PASS`). The engine's 32-case pixel regression and performance checks are recorded in its handoff. No full SDK build or deployment.
- New engine SkyLight/Control lights now use 0.05. Both SDK Sky and SkyLight property views read that value directly. Saved intensities and historical omitted fields remain unchanged, and studio/material legacy conversions keep unit intensity. `JmeGeometry`'s usage comment is updated; no new SDK runtime intensity override was added.

## 2026-11-28 ShaderNode 编辑器与 PBR 默认材质

- SDK 源码基线为 87f692d0c。本轮源码在 jme3-materialeditor，尚未提交。定向验证使用已导出的 3.10.0-local-SNAPSHOT 引擎，JAR 记录 dev_sky_fog_sytem 的 5aebfee85。完整 SDK 的重建与启动由用户执行。
- 顶点与片元同画布，VSOutput／FSOutput 展示实际输出。可从顶点输出直接连到片元输入，也可先添加 VSOutput 插值行，再把它连到多个片元输入。只在存在消费连接时写入标准 J3MD 映射。未接出的临时插值行在当前图中保留。依赖顺序来自映射，现有全局读写顺序保留。
- Shift+滚轮缩放，空白拖框选择，Ctrl+点击添加，Shift+点击移除已选节点，C 创建备注。备注与对应移动支持撤销重做和独立元数据写入。图编辑先序列化和校验，再更新文本及预览。
- Shader Nodes 新建模板使用 PBRLighting。加入内置节点时生成有类型的默认输入与必要的项目资产，真实连线优先。生成依赖位于 Shaders/ShaderNodeBuiltins，运行时从项目资产读取。颜色、纹理等参数改值先作为编辑器会话预览，右键 Use Preview as Material Default 写入 MaterialParameters。清除纹理值后执行同一动作可移除纹理默认值。
- JDK 25 对 materialeditor 定向编译和模板注册注解处理通过。Swing EDT 回归覆盖近距离和反向连线、插值扇出和删除、条件映射、重命名、缩放框选、C 备注及预览值。RTX 5080 OpenGL 4.3 验证覆盖逆序 16 节点链、菱形图、多插值扇出、保存重载与像素读回，另逐个验证 90 个内置定义接入后的 shader 编译、空端口、PBR 新建模板及 2D／Cube 纹理回退和重连。完整 SDK 界面与其他 GPU 后端尚待验证。

## 2026-11-28 scene-owned GI specular occlusion switch

- Compatible implementation pair: SDK `495fadbf48c953a7a203a353a4806e731e2f6197` and engine `104007383`. Documentation-only checkpoints may follow. Use this engine for both the SDK runtime and project libraries in the user's next build; no full SDK build/export was run here.
- SceneComposer's existing World settings / GI streaming panel now includes **GI specular occlusion**, default off. Apply changes the scene's WorldSettings on its render thread and marks the J3O dirty; saving persists the choice. Defaults and reopening restore the checkbox. The name is path-neutral; the current paired engine implements Forward PBR first, with Deferred support awaiting user acceptance of the Forward result.
- GiPreview applies the enabled World's policy to ViewPort before its GI-preview early return. The policy remains active with diffuse GI preview disabled and resets when the scene closes. The paired engine automatically applies the saved setting after normal J3O load/attachment in SimpleApplication. Users do not set per-material Booleans. Technique selects `GI_SPECULAR_OCCLUSION` from the viewport policy without source material writes, scene overrides or GPU Scene batch rebuilds. No new buffers, textures or rendering passes are introduced by this integration.
- Targeted SDK compilation and isolated real Swing/AWT `tools/tests/GiSpecularOcclusionUiSmoke.java` passed default off, Apply on/off, dirty marking, J3O on/off round trips, reopen, defaults, scene close, and ViewPort application while GI preview is disabled. Authored material parameters remain untouched. Log: `build/gi-specular-world-check/run.log` (`GI_SPECULAR_OCCLUSION_UI_PASS`). The engine handoff records the runtime macro, serialization and pixel checks. This is not a full SDK build or deployment; use matching engine/SDK sources for the user's next build.
- Engine read-only TestScene2 scene-policy tests restore both curtain and lower-corridor RGBA32F frames byte for byte, matching the pre-feature baseline. GPU registration/batch-build counts remain unchanged through switching; the earlier per-material edge discrepancy is avoided. The full-resolution automatic-policy benchmark adds about 0.029 ms GPU time (0.45%) when enabled, with matching draw/texture/batch counts between modes. See the engine's `build/gi-specular-scene-check/world.log` and `build/gi-specular-direction-check/world-perf-run.log`; presentation is excluded.
- Preserve concurrent material/shader graph work, generated deployment/applet archives, nbproject revision metadata and extracted directories. Lemur/dual-GUI and scene Agent backlog items remain plans and were not implemented here.

## 2026-11-28 simplified spherical Reflection Probe outline

- Spherical Reflection Probe influence outlines use three great circles, one horizontal and two perpendicular vertical rings, with 64 segments per circle. During rendering the spherical outline turns around world Y toward the current camera, keeping a vertical ring facing the camera and the other edge-on. Perspective views use the probe-to-camera direction, orthographic views use the viewing direction, and looking straight down/up uses the camera's horizontal basis. The radius remains authored in world units.
- The orientation is editor-only on the spherical outline geometry. Box outlines use the authored area rotation, including after switching from a sphere. The reflection capture and probe transform continue to use their authored values.
- SDK base `dc294428b`. This editor mesh uses the existing engine APIs. Targeted JDK 25 compilation and the isolated OpenGL render check passed. Ten real render states cover perspective yaw 0/45/90/180, offset orthographic views, vertical-axis views and sphere/box switching. The checks verify perpendicular vertical rings, horizontal alignment, camera facing, finite pole fallback and the authored probe/box values. The mesh has 192 line segments. Screenshots and `facing-run.log` are under ignored `build/probe-outline-check`. No SDK build or deployment.

## 2026-11-28 Reflection Probe transforms in SceneComposer

- Select a Reflection Probe in Scene Explorer or click its visible center marker. W moves the world-space capture point. R changes a spherical probe's radius. In Properties, switch **Influence shape** to **OrientedBox** for independent half extents and E rotation of the influence volume. Moving a probe keeps its captured environment until **Refresh maps** is requested. Save the scene to persist the edits. New probes retain their spherical default.
- The old translation callback read the previous world position before applying the drag. The marker now writes the requested position through its parent's transform, and its wire outline follows the actual authored shape. Shape switching and transform undo/redo preserve center, extents and box orientation. The center marker respects scene hit depth and helper visibility.
- SDK baseline `11fd1049d` with engine `5aebfee85`. On the old path the isolated W drag snapped back for a probe while Point and Spot passed. Targeted JDK 25 compilation and the isolated AWT/OpenGL `TransformGizmoSmoke` passed W/R for spheres, W/E/R for boxes, picking, undo/redo, J3O round trips, and the existing gizmo checks. The NetBeans property-sheet check also passed shape and property undo/redo across area replacement. Logs: `build/reflection-probe-gizmo-test` and `build/probe-inspector-check`. No full SDK build or deployment.

## 2026-11-27 opaque motion-vector pass for TAA and FSR2

- SceneComposer Post processing now exposes Opaque velocity pass alongside the global controls. GBufferPass is the default. Separate Pass draws opaque motion separately. In JME discussions, the user also uses BasePass to mean GBufferPass. The selector is available with TAA or supported FSR2 and respects the global HDR/FPP and legacy-reference switches. It writes the same preference to both filters and saves it with the scene's WorldSettings.
- Existing scenes without a shared choice keep their old TAA preference and the original FSR2 integrated opaque velocity behavior. The selector reflects the active temporal mode until the first shared edit. Other TAA controls stay in the Anti-aliasing section. Use engine implementation `4907ce1c5a5d8ca44990da4f0c7c39b437086b04` on `dev_sky_fog_sytem`, which exposes the FSR2 velocity-pass setting.
- Targeted JDK 25 compilation and isolated PostAntiAliasingSmoke passed for shared and legacy settings, J3O round-trip and Swing selector states. Log in the engine checkout at build/sdk-opaque-velocity-check/smoke.log. No SDK build, export, install or launch. The subsequent GBufferPass wording update was verified against the bundle and selector wiring.

## 2026-11-27 paired engine and SDK revisions

- SDK implementation `bd1d544b8e1d7d6f3fab16a7b06325bde3170668` on `master` pairs with engine implementation `e5de03810df9a059d5c9e9b109259df2a5325fd9` on `dev_sky_fog_sytem`. Use the matching engine export for both the SDK and game libraries.
- This pair includes SDR output and Lightmap defaults, desktop display selection fixes, and SDK ANGLE staging. The handoff below records the isolated checks. SDK builds remain user-owned, and generated build outputs and local version metadata stay outside these commits.

## 2026-11-27 default SDR game display output

- The Post processing Game display output selector and editor owner start new scenes at SDR. The paired engine WorldSettings constructor uses SDR. Saving an untouched new selection writes SDR to the scene. Existing explicit HDR/SDR/Application and the old missing-field fallback keep their behavior. Global HDR / FPP and the preview sRGB/dither controls are independent.
- Targeted JDK 25 compilation and isolated PostAntiAliasingSmoke passed. The check covers initial SDR, restoring UI defaults, explicit HDR restoration, and J3O round trips for all three modes. Log: `build/sdr-default-check/test-with-netbeans-flags.log`. SDK base `53beae8f3`, engine base `6b128e37c` plus the local edits. No SDK build or launch.

## 2026-11-27 ANGLE in the pre-extracted SDK native directory

- The SDK configured the engine to load pre-extracted natives as soon as it located Bullet. The build populated that directory with Bullet only, so changing to ANGLE failed even though its dependency JAR was present. The same Gradle Sync now stages both from the resolved engine runtime and checks the ANGLE payload for Windows, Linux and macOS on x86_64 and arm64. The EGL and GLES basenames are kept, with Windows compiler DLLs and the upstream notices beside them.
- The isolated `prepareSdkPhysicsNatives` task ran successfully, including all six ANGLE targets and the existing Bullet files. Windows x86_64 was copied into the existing SDK build cluster after checking every file against the deployed ANGLE JAR by SHA-256. A standalone probe using that exact cluster classpath and native directory with engine extraction disabled initialized SDL/ANGLE on the RTX 5080 and presented 12 frames. Logs under ignored `build/angle-native-check`. Other targets were checked for staging only.
- SDK source change works with the existing local engine export. Run the existing SDK again to use the repaired build cluster. Future builds pick up the Gradle change. No full SDK build or module replacement is needed for the existing cluster. A running SDK that already failed initialization should be restarted.

## 2026-11-26 default-on Lightmap playback and directional bake

- Use Lightmap mipmaps, Directional indirect Lightmaps and Bake directional indirect Lightmaps now start checked. The paired engine WorldSettings defaults both playback flags and missing serialized fields to true; no-WorldSettings runtime and editor paths use the same defaults. Explicit false remains saved/restored. Volume bake user-data choices remain per-volume, including false. Existing base-only/RGB-only assets retain fallback; enabling playback does not generate missing bake data.
- Engine three-case mip/default serialization test passed. The isolated AWT/OpenGL GiInspectorBakeCheck supports -Djme.test.lightmapDefaultsOnly=true: both playback toggle/reopen markers and LIGHTMAP_THREE_DEFAULTS_AND_OFF_RESTORE_PASS passed. This includes per-volume explicit bake-off restoration and J3O persistence. The earlier full bake harness timed out at Bake while hidden, so full rebake/queue acceptance was not re-established. Build-only logs/argument files: build/lightmap-defaults-check. No SDK build/export/install/launch or original asset writes; local uncommitted source changes require the matching engine/SDK when the user rebuilds.

## 2026-11-26 PBR defaults for new SDK geometry

- The shared SceneComposer Spawn and SceneExplorer right-click actions preselect PBR Lighting for Box, Cylinder, Line, Quad and Sphere. The creation dialog offers the built-in definitions and the current project's discovered .j3md files, including dependencies, with duplicates removed. Built-in PBR materials for these surfaces start at Metallic 0.5 with white BaseColor (1, 1, 1, 1). Selecting random color uses a random BaseColor. The other selected material definitions use their authored defaults. Line is included because its mesh supplies surface normals. WireBox, WireSphere and specialized scene helpers keep their original creation paths. Existing scene materials retain their authored values.
- Read-only TestScene2 pixel A/B on the saved dynamic Cube isolated the baked diffuse contribution. The old material's Metallic 1 suppressed it even with probes bound. At Metallic 0.5 the cube read linear RGB 0.031816 / 0.025378 / 0.019226 with GI, and zero with GI off. The fixture changed materials in memory, leaving the scene and material assets untouched. Log: engine build/spawn-gi-check/cube-half-metal.log.
- Targeted JDK25 SDK compile and isolated Swing/Minie check covered all five creation dialogs, WireBox, custom definitions, fallback choices, static colliders and the PBR material export/reload at Metallic 0.5. The isolated harness invoked the creation actions with a test DialogDisplayer. Full installed SDK interaction remains for the user build and restart.
- Follow-up isolated Swing/Minie verification checked white BaseColor on all five PBR primitives and after J3M reload, random color opt-in, and the existing colors of Phong and Unshaded choices. Log: engine build/sdk-cube-gi/primitive-white.log.

## 2026-11-26 directional indirect Lightmap controls

- Compatible implementation revisions: engine `8e2c63fe9ae54028bd87f79948d121e6555e4c91` and SDK `8e95dd2d4e260c22561a3ecfcde2e5ec219922e4`. Use the matching engine for the editor and game. The optional direction data is separate from direct light and static shadow baking.
- In Bake & Apply, enable **Bake directional indirect Lightmaps** and bake. Each submitted volume saves its own setting, default off. Built-in PBR static receivers with tangents, UV0 and a normal map get an optional signed direction companion in the same Lightmap revision folder. Base maps remain usable when a companion bake or write fails. Save the J3O to persist both asset references.
- In SceneComposer / Baked Lightmaps, use **Directional indirect Lightmaps** to compare playback. This scene setting defaults off and saves to J3O. Enabling it lets the editor preview request companion residency. Disabling releases companion resources on the transition and restores the RGB path. Existing receivers without direction data use their RGB maps. The generated file preview and thumbnail display **Indirect Direction**, using signed RGB.
- Isolated AWT/OpenGL `GiInspectorBakeCheck` passed playback toggles, reopen and J3O persistence, bake option persistence and queued volume isolation. It wrote exactly one 64×64 RGBA16F companion for the enabled job and verified cancellation. No full SDK build, install or launch. Runtime pixel and performance results are measured by the paired engine diagnostics.

## 2026-11-26 direct Lightmap soft shadow controls

- Pair this SDK change with engine 2bbca552c or its descendants. In Bake & Apply, enable direct lighting and static shadows. Lightmap shadow radius is in shadow-map texels (0..8, default 0). Soft shadow samples per axis is enabled for positive radii (2..8, default 3). Rebuild with the matching engine, rebake and save the scene. Each queued volume keeps the values submitted with its job.
- Passed the isolated GiInspectorBakeCheck on this host: row alignment, enablement, reopening, volume isolation, save/reload and queued bake checks. The paired engine GPU smoke measured the filter effect. Full SDK installation and the user scene have not been tested.

## 2026-11-26 GI bake inspector row alignment

- Removed the extra cell that pushed the Lightmap shadow size spinner onto the following row. The rebake hint remains in the seam option tooltip. Verified the 23 source-defined row pairs, including Lightmap shadow size and maximum refinement bricks. Installed SDK UI verification is pending.

## 2026-11-26 paired direct-Lightmap and skin source checkpoint

- Compatible implementation revisions: engine `a8b493ba028e374a700996fa99d86857735b0f00` on dev_fix_lightprobe_issue and SDK `1f9470e16bd8bc91d919fcedd4c7febececc6b4b` on master. Documentation-only commits may follow these revisions.
- This pair contains the direct diffuse and static shadow bake, independent probe and Lightmap shadow sizes, skin thickness filtering and live material binding, and Java 11 LUT source compatibility. See the work-specific entries below for targeted validation and remaining SDK UI coverage.

## 2026-11-26 skin surface export binding and filtered thickness

- Local source changes paired with engine working tree based on f93c8d8d5; SDK base06680208e. Not committed/pushed. Keep concurrent Java11, direct-Lightmap, archive and project-metadata edits. No SDK export/build/install/launch or external asset writes.
- Export and assign now publishes committed surface parameters to matching open J3M editors. Their source/model/control refresh merges only generated fields and preserves other unsaved changes without triggering saveImmediate. Replaced texture widgets release preview workers; closing unregisters the listener. The Core bridge invalidates generated texture cache entries and applies fields to matching materials in the active scene on its render thread, scoped to the selected project's manager. Changed J3O is marked modified, not auto-saved. The material editor now declares its texture-tools dependency.
- Thickness baking uses a conservative five-ray vertex field and connected smoothing rather than independent per-texel exits. RGBA16F thickness R is normalized millimeters and A is resolved exit coverage. Open/out-of-range regions remain opaque in the shader. Opaque-alpha authored maps/constant thickness retain their prior behavior. Source model buffers, curvature math, shared shadows and Lightmaps are untouched by this feature. SkinSurfacePanel tooltips distinguish millimeters/world-unit from actual thickness.
- Curvature and thickness exports contain full linear DDS mip chains and bind MinTrilinear. Thickness mips weight distances by coverage and average alpha; curvature uses scalar averaging. TextureToolchain's new caller-filtered mip overload preserves the original single-level numerical LUT export. No new JNI. Old generated thickness assets require Bake surface maps plus Export and assign again to include validity and mips.
- tools/verify-skin-lut.ps1 additionally compiles the material-editor consumer and runs surface export/EDT notification, unsaved-state/save preservation, linear mip/coverage and EditableMaterialFile snapshot parsing checks. -VerifyGpu optionally checks native live binding, replacing DDS, thin/thick attenuation and unresolved-exit rejection; -NativeRoot can point at the user's bundled native directory. JDK25 hosts SDK dependencies; skin/tools/test sources remain checked with --release11. Final markers: SDK_SKIN_LUT_PASS, SKIN_SURFACE_BAKE_ASSIGN_PASS, SKIN_MATERIAL_EDITOR_STATE_PASS, SKIN_SURFACE_LIVE_BINDING_GPU_PASS. Engine core compilation passed.
- Read-only TestGame Models/SkinSSS/LeePerrySmith.j3o was rebaked at1024 into ignored build/skin-lut-check candidates and rendered at the supplied ear camera without shadows. Old per-texel bands were reproduced; the connected field reduces them. This is still approximate normal thickness, not complete volume transport. Actual full SDK project/window lifecycle and production-scene quality are not established by isolated CPU/EDT/OpenGL checks. User owns the matching engine export/SDK rebuild/restart; save changed scenes to persist embedded material updates.

## 2026-11-26 independent probe and Lightmap shadow sizes

- Bake & Apply keeps saved shadowMapSize as Probe shadow map size (default 512). The existing Capture shadows switch enables it. The separately saved lightmapShadowMapSize defaults to 2048 and is editable when Bake direct lighting and static shadows is enabled. Use the same Lightmap shadow size across volumes to reuse valid snapshots. Set the Probe value back to 512 if a scene saved an oversized value under the old shared setting. The queue snapshots both.
- TestScene2 offscreen reproduced 1024 and 2048 probe capture failures with three cascades and the 64 MiB limit. An eight-probe capture at 512 followed by 2048 direct depth and a 512 UV2 Lightmap bake passed with the same engine. The SDK panel now shows the underlying cause and writes the stack to its log. Targeted source compilation passed. No SDK build or full UI run. Requires the already matching engine with direct Lightmap support. See engine DEV_HANDOFF.md.

## 2026-11-26 direct Lightmap and static directional shadow bake

- In GI Light Probe Volume Bake settings, Bake direct lighting and static shadows defaults off and saves per volume. Bake & Apply snapshots the setting. The existing Capture shadows checkbox still controls probe capture. Use the same shadow-map size across volumes to share valid snapshots for the same lights.
- For opaque Static PBR receivers with authored Receive or CastAndReceive, store per-light direct diffuse with static occlusion and UV2 coverage in the external Lightmap. The scene's GiProbeVolume stores the shared world-space visibility snapshots. Runtime skips duplicate direct work and saved casters per light, keeps dynamic shadow reception, and uses saved visibility for moving receivers. No authored shadow modes change. Disable the option and rebake to return to indirect-only maps and realtime shadows.
- Compatible bases: engine f93c8d8d5 / SDK 3a5837b76 plus the coordinated direct-light changes. Targeted SDK compilation and native engine bakes/pixel smokes passed. Desktop OpenGL, four static shadow-casting directional lights, opaque PBR direct receiver, no baked view-dependent highlight. Full SDK build and scene-level UI acceptance remain pending. Existing local Java 11 LUT changes are separate and preserved.

## 2026-11-25 skin/LUT Java 11 source compatibility

- Based on SDK3a5837b76 with paired engine f93c8d8d5. Replaced SkinProjectAssetSelection's private record and pattern variables, SkinTextureInput's file pattern, TextureToolchain's retry pattern, and CompressedTexture/NativeTextureCodec switch expressions with Java11 equivalents. Project/asset selection, DDS/ASTC format IDs and retry behavior remain unchanged; JNI ABI and all bundled binaries are unchanged.
- tools/verify-skin-lut.ps1 now compiles every Skin source plus its provider, codec helpers, DDSLoader and the engine skin utilities with javac --release11, then compiles existing smoke sources separately. The existing JDK25 host requirement remains for SDK/NetBeans dependencies; this is source/API/bytecode compatibility, not a claim that the full SDK can run on Java11.
- Passed release11 compilation and checked58 related class files: major version55. Existing LUT export/CPU/EDT, project/texture-drop/DDS migration, and thickness/curvature bake/export smokes passed. DDS workflow was run with an isolated64x64 RGBA16F normal fixture; undersized diagnostic fixtures were rejected before the successful run. Original tests and external assets remain unchanged. Logs are under engine build/lut-java11.
- No SDK build/export/package/install/launch, original project writes, commit or push. Preserve unrelated generated archives, nbproject revision metadata and extracted directories. Full interactive SDK and actual JDK11 runtime acceptance are not claimed.

## 2026-11-25 paired source checkpoint

- Engine dev_fix_lightprobe_issue: 4fe932851eded2e4341794e1e08034f6398755d3. SDK master: 6c0ca7c6c4d1e67a2b12b3daaece95ec8e1040d8. This pair includes lightmap mip playback, skin transmission and the SDK authoring tools. The engine skin baker uses Java 11-compatible syntax. Complete SDK build and end-to-end validation remain pending.

## 2026-11-25 skin project pickers, texture drops and floating DDS LUT

- Both Skin Tools export-root Browse buttons now select from currently open SDK game projects and resolve the actual ProjectAssetManager Assets root. Source Browse keeps its button and first chooses an open project, then a lazy asset tree; no Windows file/directory picker for these three buttons. Cancel keeps previous values. Core supplies SkinAssetSelection via Lookup to avoid the existing Core -> texture-tools dependency becoming cyclic. Profile-file import remains a separate file picker.
- Source normal field, source Browse/row and preview accept one texture dropped from SDK Asset Browser (actual AssetTransferable/AssetNameHolder), Projects nodes, external file lists and absolute file URIs. Disabled/busy fields and invalid/multiple drops preserve the current input. DDS/PNG/JPEG/BMP plus other supported ImageIO/engine textures are decoded on the generation worker without sRGB-to-linear conversion of vector channels. BC5 XY reconstructs positive Z. ASTC/KTX use the existing compressed CPU decoder; unsupported formats fail explicitly. Compressed formats may use installed codecs/CLI fallback, not a renderer. Source bytes remain unchanged and are copied as the detail normal, including DDS.
- LUT export now calls TextureToolchain.linearHalfDds for uncompressed linear RGBA16F DDS (alpha1, no mips), preserving every original RGB half-float bit rather than applying lossy BC compression. Material references .dds. Prefiltered normals remain PNG, original detailed source retains its format. CompressedTexture can preview floating DDS on CPU and rejects LDR mip replacement for it. Engine DDSLoader FourCC113 2D/mip/cube reads raw half-float rows instead of broken 8-bit mask decoding, honoring FlipY; no new JNI or native binaries. Compatible engine and SDK source must both be rebuilt by the user.
- Confirmed replacement migrates an old generated Image J3O inside the same backup/rollback transaction; generator metadata and serialized root Image are checked before removal. Unrelated same-name files/DDS remain protected. Original .j3o was valid serialized Image, but model-thumbnail loading used ModelKey/clone cache and caused the reported ClassCastException. New exports are texture assets and no longer enter that model path.
- Passed isolated JDK25 annotation-processed compilation (menu and SkinAssetSelection service registration), SkinLutSmoke exact half-float value/orientation roundtrip and CPU preview, preservation/overwrite/rollback, two/four-normal export, async EDT generation. SkinTextureWorkflowSmoke passed mocked project-picker routing/cancel, actual SDK drag payloads, OS file/URI input, invalid/multi/busy rejection, PNG/JPEG/BMP, real TestGame BC3 DDS decode/filter/export and legacy Image migration. RTX5060Ti/OpenGL4.3 standalone reference-vs-DDS LUT rendered a visible gradient and pixel-identical output. Full SDK interactive project dialogs/drag gestures, other hosts/codecs and float DDS3D are not validated. No SDK build/export/install/launch or remote push.
- Repaired the user's existing TestGame/assets/Textures/Skin/SkinLut export: .j3o -> .dds, retained other J3M parameters, exact RGB preserved at256x128. Original three files backed up under engine build/skin-tools-fix/project-lut-backup. No source normal/model/Lightmap was modified. Isolated logs under build/skin-tools-fix. Source bases follow the preceding publication pair plus these working trees; preserve concurrent GI/Mobility/UV edits.

## 2026-11-25 source publication pairing

- Compatible implementation pair: engine 3c0f5779a47c8fcbbd8b77b12bd50c240874200c (dev_fix_lightprobe_issue), SDK 9c95440ad8c98e9cbb864fa117ad760b952ea117 (master). Documentation-only commits may follow. Both include isolated skin work and the dependency/UV/bake reconstruction changes below; prior uncommitted-state notes are historical.
- User requested publishing the local source to the lm165678 forks. Local generated deployment/applet ZIPs, nbm revision metadata, extracted templates/baselibs/testdata and logs are excluded and preserved locally. Existing tracked native-bundles and licenses remain unchanged; no new JNI ABI/binary package was needed.
- Validation is the targeted Java11/SDK/JNI/Swing/OpenGL work already recorded below, plus publication diff/index checks. No new SDK build/export/install/launch or original-project writes. Export the matching engine before rebuilding SDK; verify remote branch tips after push before reporting success.

## 2026-11-25 pure-Java skin LUT and normal-prefilter tabs

- Added Tools / Textures / Pre-integrated Skin Tools to texture-tools through its own Action registration. LUT generation and Normal prefiltering share immutable snapshots of editable Gaussian weights/RGB distances. Reference fit is attributed to GPU Gems3; light/medium-warm/dark presets are artistic starting points, not measured population standards. Skin color still uses BaseColor/BaseColorMap. Profile changes invalidate/cancel stale normal results.
- LUT tab supports dimensions, integration quality, curvature range, editable Gaussian table, named presets, profile import and export. Normal tab reads true-color RGB PNG/JPEG without gamma-transforming vector data, resizes in vector space, adjusts density, and offers exact Gaussian or fast approximation with clamp/wrap. Outputs support original detail + one smooth basis, or detail + separate R/G/B normals. Preview shows vector RGB or lighting, supports cursor-centered wheel zoom, drag and Fit, and runs expensive image work off EDT. Source image is copied byte-identically for the specular normal; diffuse outputs are8-bit PNG. This assumes uniform local texel density and padded UV charts, not mesh-aware filtering or curvature baking.
- Exports stay under the selected asset root and include matching LUT Image/J3M, coefficient/settings file and generated-file ownership manifest. They refuse unrelated assets, prepare all payloads before publication, back up/restore replacements and publish J3M last. Memory-only ImageIO caches avoid changing global image settings. No native codec, CLI process, model-save hook, DDS mapping or Lightmap logic was added/modified by this feature. Existing shared PBR/GI/Lightmap engine files were untouched.
- Added engine-baselibs compile/runtime dependency to texture-tools. The new com.jme3.material.skin package is discovered by the SDK's existing createBaseXml after exporting the matching engine; generated baselibs metadata is not a tracked source change. User still owns engine export/SDK build/restart. No full SDK build, deployment or launch was performed.
- tools/verify-skin-lut.ps1 -JdkHome <JDK25> compiles only tool sources/test into build/skin-lut-check, with menu annotation processing. Passed CPU/EDT two-tab creation, background generation and normal previews, profile save/reload/invalidation, material loading with correct linear/no-mip LUT and linear normal maps, two/four-normal bindings, source preservation, overwrite/root/collision protection and failed-publication preservation. Optional -NormalSource tests an external normal; the provided Infinite-Level_02_Tangent_SmoothUV.jpg passed, and its exported four-normal material was independently rendered on LeePerrySmith in the engine smoke. Full installed SDK look-and-feel/modal interaction remains unverified.
- Engine tests passed6 LUT +5 normal/preset +12 material +3 Lightmap ownership cases; native skin and existing Lightmap bake/stream smokes passed on RTX5080/OpenGL4.3. Deferred skin uses forward fallback. No native deferred skin, colored shadow-penumbra scattering or thickness transmission. Do not infer mobile/GLES, skeletal/temporal or complete SDK UI acceptance from these checks. Test assets/logs remain ignored; original external assets are read-only and uncommitted. Compatible implementation pair: engine `1f74f41f78cddccd7f8f43696e567801523cfae2`, SDK `6f4acb49183c4aba8669dd4969395fc1cb7aa5e8`; documentation-only revisions may follow. Both implementation commits are local; no push was performed. Preserve concurrent dependency/UV/Lightmap and generated SDK changes below.

## 2026-11-25 fresh dependency refresh, bounded UV2 and reconstruction suppression

- Reimplemented on clean SDK master1922914c11184d59393bb475c05d8590b69a4f34 with engine8f2aa1d37ddd6837083c84e4e25ac86f78c65ff2, using targeted changes rather than restoring backups. New implementation is in the working trees and not pushed. Preserve parallel skin/LUT tooling, project metadata and generated archives.
- Asset Browser records per-preview dependency closures (private asset loads, serialized J3O references, shader imports, DDS mapping), persists cache fingerprints, and refreshes affected assets. File saves do not trigger full catalog walks; folder changes rescan metadata without a global thumbnail revision. Dependencies... opens a modeless reference list: path opens the existing project editor route, arrow reveals/selects the file (including normally hidden sources), closing browser/switching project closes dialogs. Built-in/missing references remain listed but cannot be revealed in project Assets. Discovery does not promise procedural runtime references that neither load nor serialize.
- Lightmap UV now applies to a selected Geometry or Node subtree as one undoable edit. Minimum resolution defaults512; layout grows for capacity and >=4-texel positive-island density, capped by2048/GPU two-band limits. Missing UV2 during GI bake starts at256 with the same policy; existing UV2 is preserved. Clear UV2 removes UV2, size/padding overrides and stale Lightmap bindings; the next bake sizes static receivers automatically. Recreated output directories are published through the known NetBeans asset root.
- FINAL USER CORRECTION: do not generate, clear, clone/edit or otherwise change skinned/Morph objects or their owner subtrees. The collector skips them before snapshot creation; generator, conversion UV eligibility and static Lightmap gate exclude them too. Ordinary Dynamic rigid meshes still support manual UV edits. No mobility/animation/skeleton/Morph/Control changes on excluded objects. Particle, sky, audio and GI helper subtrees are skipped. Triangle/float-buffer format constraints remain.
- GiBakeReconstructionGuard acquires transient engine Filter scopes for all UpscalingStage filters and TAA when actual work starts, not while queued. A preview frame settles native render dimensions. Scope covers both Probe and Lightmap stages; complete/cancel/error/scene-close restores current user preferences and fresh history. Preferences serialize normally even during suspension. New/replaced processors are detected before capture. Private linear bake does not copy exposure/Bloom/tone mapping/grading. Original bake/export order is unchanged; no FSR seam-root-cause claim.
- Engine GPU Scene fix uses a surviving member when the original batch source changes mesh, preventing UV2 format incompatibility during regrouping. Java11 compilation and focused three engine tests passed via direct runner. Native TestUpscaling passed28 stages/four paths with capture suspension/resume.
- Verified independent dependency/indirect-shader invalidation and cache fingerprint tests; real Swing dialog/open-button wiring/reveal/cleanup; native xatlas bounded sizing, unchanged excluded actors, rigid subtree Clear/undo/redo/cancellation/stale rejection/J3O; existing inspector/undo and UV0 OpenGL before/after image identity. The full SDK preferred editor startup and original production-scene bake remain unverified. Fixture filesystem and event-lock setup are explicit because the standalone test is not the full NetBeans application.
- Reproduce with tools/verify-asset-gi-uv.ps1 -EngineRoot <engine> -JdkHome <JDK25> [-SkipVisual]. SkipVisual entry passed; separate Swing/OpenGL cases passed. User owns SDK build: no export/build/package/install/launch performed. Export the paired updated engine before rebuilding SDK because this guard requires Filter.suspendForCapture. JNI ABI/binaries unchanged. No original project/model/bake assets or remotes changed.

## 2026-11-24 per-Geometry Lightmap UV2 regeneration and independent view

- Model Detail (Properties lower pane, alongside LOD/SDF/Surface) adds Lightmap UV. Select ONE rigid triangle Geometry, set target resolution64..4096 (default512), margin per island0..64 (default4), atlas border0..64 (default2), then Regenerate UV2. Nodes are inspection-only for this operation. View UV2 opens an independent editor view showing UV2/LOD0 triangles, UV axes and grid; zoom dropdown or Ctrl+wheel, scroll to inspect. Missing UV2 is reported; this view does not alter scene rendering. UV2 capture belongs to render thread, Swing to EDT.
- Existing xatlas JNI creates charts, then Java conservatively repacks chart rectangles with uniform scale into a square target atlas. Margins reserve texel space around EACH chart and the atlas edge; they do not change the baker's pixel-color dilation. Rectangle packing may be less dense than native shape packing. Native ABI and all six tracked binaries remain unchanged; no new native package is required. Existing generate(mesh) preserves existing UV2 and its previous missing-UV behavior; only explicit regenerate(snapshot, settings) overwrites UV2 in a new mesh. UV0, normals, positions, other supported vertex buffers and LOD indices are remapped; skinned/morph/non-triangle/interleaved unsupported inputs fail without installation.
- Work uses private snapshots and rejects changed selection/scene/source fingerprints or cancellation before commit; in-progress native unwrap itself is not interruptible. Only the selected Geometry receives the new mesh, even when others share its original. One undo edit replaces UV2, stores resolution/padding/border metadata and removes stale ProbeLightmapControl/resident maps. Undo restores the old mesh/settings/control; redo invalidates again. No external Lightmap files are deleted. Ctrl+S saves J3O. Rebake GI/static Lightmaps after regeneration. ProbeLightmapAssets uses the stored target size for subsequent bakes; unmarked receivers keep256. Per-island margin may need to exceed the existing color-dilation width; baking color dilation is not a new setting in this feature.
- Verified JDK25 targeted compilation; real tracked Windows x64 xatlas tests cover requested atlas/chart margins, parameter changes, impossible packing preservation, UV0/normal/position/LOD/source preservation, shared-mesh isolation, Geometry-only UI state, no-LOD and LOD undo/redo, J3O reload and actual Java2D UV2 preview. RTX5060Ti/OpenGL4.3 UV0 render before/after was pixel-identical. Run tools/verify-lightmap-uv.ps1 -JdkHome <JDK25>. Preview artifact is engine build/lightmap-uv-check/artifacts/uv2-preview.png. Full SDK interactive docking, large production meshes and a complete GI rebake at the overridden size remain unverified. User assets untouched; no SDK build/export/install/launch or remote push.
- Compatible source bases: SDK aac3d301e98d + these working-tree changes, engine4f48e027b004 + existing workspace. This feature changes SDK source only; prior pending first-presentation changes separately need the paired engine desktop API. Preserve concurrent physics/GI/normal-aware-Lightmap work. Pending directional Lightmap/normal-response quality work in the engine handoff/roadmap remains separate; UV regeneration does not claim to repair that lighting mismatch.

## 2026-11-24 scene opening waits for first presentation

- Opening progress previously finished after scene attachment, before cold shader compilation, uploads and rendering. SceneApplication now arms the owning request after scene-listener setup and waits for a successful frame plus AwtPanel presentation. Superseded/closed scenes, attachment or render failures and application shutdown release/cancel the old operation. An old image repaint cannot acknowledge a newly requested frame. Valid black/empty scenes complete normally; this does not wait for all GI/Lightmap streaming or guarantee monitor scanout. Legacy direct Canvas falls back to successful render completion.
- Paired source changes: SDK SceneApplication/SceneOpenPresentation/AssetOpenProgress and engine jme3-desktop AwtPanel.awaitFramePresentation. Rebuild/export the paired engine when the user builds SDK; do not mix the new SDK classes with an older desktop JAR. No SDK build/export/install/launch or user-asset writes were performed. Existing unrelated working-tree changes remain.
- Verified isolated JDK25 SDK compilation and Java11 desktop compilation. Native RTX5060Ti/OpenGL3.2 standalone test passed Accelerated/Repaint/OnRequest presentation, valid black frames, attachment-only waiting, cancellation/cleanup and replacement progress ownership. Existing AssetOpenProgressSmoke passed duplicate click, real modeless Swing dialog, retry and cleanup. Run SDK tools/verify-scene-presentation.ps1 -JdkHome <JDK25>. Actual cold large-scene switching in full SDK and native HDR presentation remain unverified; the native HDR success hook uses the existing presenter contract. This fixes progress lifetime, not cold rendering cost.

## 2026-11-24 sphere fit and Collision-view physics feedback

- Sphere (model bounds) now measures maximum mesh-vertex distance from the owner-local bounding-box center instead of enclosing the box corners. A unit Sphere now has radius 1 rather than sqrt(3); box corners remain enclosed. Child transforms are included, owner transform is excluded, missing positions fall back to mesh bounds. Existing saved shapes require Physics / Rebuild collision and scene save; no assets automatically rewritten.
- EditorCollisionSync separates rendering-only notifications from transform/attachment changes. Collision view hides/restores the scene each frame; these cull changes previously resynchronized every registered body's old displayed pose into Bullet. Rendering-only updates now register new controls without overwriting registered simulation poses. Explicit transform edits retain synchronization.
- Native JDK25/Minie regression with per-frame cull toggles failed before the repair (dynamic body did not fall), passed afterward. EditorPhysicsSmoke retains clone/delete/reset/J3O checks. SphereBoundsSmoke passed unit sphere, owner-scale exclusion, translated/scaled child and box corner coverage. Targeted compilation only; no SDK build/install/launch, full editor AWT visual acceptance or frame-time benchmark. Engine sources unchanged; same implementation bases as preceding physics repair plus these working-tree changes.
## 待办：独立 unityPlugin Feature——Unity 资产转换与自定义 Shader（2026-11-24）

用户决定本轮先不修改，以下作为独立 Feature 后续开发。现有导入器、运行时和 Simple Fog 实验的历史验收范围保持不变；本清单不表示功能已实现，也不授权立即开始开发。

- [ ] 统一 Asset Browser 与 Projects/Assets 树的右键入口：支持 Unity 包、场景、Prefab，并支持独立选择 Unity `.shader`、`.mat`、`.cs` 进行对应转换或导出。保持文本源码可打开。目标产物已存在时先提示是否重新转换；取消不写文件，失败保留原产物，保护手写 Java 代码。
- [ ] 自定义 Shader 的目标产物是 `.j3md` + 对应 `.vert/.frag`；转换 Unity `.mat` 时生成引用该材质定义的 `.j3m`，恢复属性、贴图及渲染状态。不能把未知自定义 Shader 静默替换成普通 PBR 后宣称效果转换成功。明确区分完整支持、近似转换、尚不支持，并显示源文件及原因。
- [ ] 优先以 Tzar Vertical Fog 的 Simple/Advanced/Even Fog 建立可验证转换路径，再扩展 ShaderLab/HLSL 子集。迁移属性类型与默认值、纹理 scale/offset、sampler 与色彩空间、透明混合、深度写入、剔除、关键字/变体，以及时间、矩阵、屏幕坐标和相机深度等内置接口。多 Pass、GrabPass、Surface Shader、Shader Graph、VR/URP/HDRP 专用接口逐项评估，不承诺任意 Shader 自动等价转换。
- [ ] 深度雾优先复用现有 FilterPostProcessor、透明队列与 FrameGraph 接口，为材质提供正确分辨率、坐标和深度约定的场景深度，安排透明排序和后处理顺序，避免采样正在写入的深度附件。先验证 SDK 预览与独立游戏的生命周期、启停和清理，再决定是否需要少量引擎接口扩展；当前不计划大改渲染器或重写 GBuffer/光照路径。
- [ ] 完善 C# Behaviour → Java Control 导出入口与支持范围。现有转换器只支持受限语法/API；本资产 `FixMobileDepth.cs` 使用 `[ExecuteInEditMode]`、`GetComponent<Camera>()` 和 `depthTextureMode |= DepthTextureMode.Depth`，需要明确映射为 JME 的深度需求与运行时接入，不能仅忽略语句。诊断定位到源码位置；不支持的脚本保留字段和被动绑定，不假装已执行。已有 UnityBehaviourState 生命周期与 Prefab 引用能力应复用并做回归。
- [ ] 排查材质 GUID `0000000000000000f000000000000000` 的 Unity 内置资源识别，以及纹理 GUID `4ac847aa57391ca4392e8822871ef907` 缺失的实际原因；区分包内确实缺失、索引/路径错误和 PNG→DDS 转换后资产键失效。补齐依赖提示与重导行为。BoxCollider、MeshCollider、AudioListener、Behaviour、天空盒及 packed metallic/smoothness 贴图分别记录支持状态，不把全部警告视为同一故障。
- [ ] 实际回归资产：`D:/MyWorks/Jme3/Projects/TestGame/assets/Models/u3d/Advanced_Vertical_FogHeight_Fog.unitypackage`。测试先复制/解包到临时目录，不改原始项目。覆盖 Advanced Fog Demo Scene、单独 shader/material/script、两处右键入口、重复转换确认/取消、失败恢复、生成 Java 编译与生命周期、J3O 保存重载和仅含产物的干净 AssetManager 加载。验证雾交界、深度、透明排序、纹理与颜色；源码生成或编译通过不能替代实际 OpenGL 画面验证。
- [ ] 独立 Feature 开发时同步记录 SDK/引擎兼容版本、使用示例、限制和已验证平台；继续由用户构建 SDK，未经请求不导出、打包、安装或启动 SDK。如新增 JNI，遵守 AGENTS.md 的 Bullet 式六平台二进制、许可证和校验清单交付规则。

提醒约定：下次继续 Unity 导入、unityPlugin Feature、自定义 Shader 转换、Unity 材质或 C# Behaviour 导出时，主动提醒用户本清单，并先确认本次要推进的范围。当前仅记录后续工作提醒，没有设置定时通知，没有修改转换器或引擎渲染代码，也没有推送远程。

## 2026-11-24 cloned rigid-body owner repair

- EditorCollisionSync rebinds RigidBodyControl to its containing Spatial before pose synchronization. Minie 9.0.3 clone regression reproduced a copy that did not fall; the same native regression passes after rebinding. Covers original/copy falling, Reset, J3O restoration, deletion of the copy and replay, plus a separate copy/delete-before-first-Play scenario. EditorPhysicsSmoke reports EDITOR_PHYSICS_PASS with JDK25 and installed native Minie. No SDK build/install/launch or full editor AWT interaction test.
- Both context-menu primitives and Spawn use AbstractNewGeometryPanel.handleGeometry, which already creates a mass-0 static collider; installed Core bytecode also contains this logic. No missing-collider reproduction yet. Static objects do not fall until positive mass is configured; User confirms Controls actually lacks RigidBodyControl and copying precedes the first Play/Pause. Isolated invocation of the installed AbstractNewGeometryPanel with Box/Sphere returned one RigidBodyControl each (PRIMITIVE_DEFAULT_CONTROL_PASS). Missing-Control UI behavior remains unresolved; do not attribute it to mass 0. Do not claim the user's complete UI scenario was reproduced.
- Bases: SDK aac3d301e98dbd3f77fdfffb63ec95964471c71f, engine 4f48e027b00429460fa90614e657213ed3354726. Engine unchanged. Other concurrent SDK edits preserved. User builds SDK.
## 2026-11-24 probe marker status colors
- Auto/Coarse/Fine control layers. Valid ordinary probes use light blue on the coarse layer and green on the fine layer; relocation is yellow, invalid is red, unloaded/unbaked placeholders are gray, and valid surface-layout markers retain orange. No probe assets or material lighting behavior changed. No SDK build or deployment.

## 2026-11-24 probe display, single hardware lookup and complete tracked JNI package

- Compatible engine implementation: `e944a0694a9a7a782891b31cea96b0f24c4f9a81`; SDK implementation is this commit based on `097cff240d33d4faec384d80ada90990545722b7`.

- Visualize -> Probe display adds Auto (default), Coarse only and Fine only. Auto uses GPU-published fine coverage and coarse elsewhere. Fine marks unloaded nominal positions cyan without forcing I/O. Halo points are deduplicated, coarse decimation offsets no longer appear as physical relocation, adaptive child helpers obey the layer mode, and old single-layer bakes retain their layout. This is editor-only and does not dirty or serialize scene data.
- New GI settings and Restore defaults prefer single visibility and octahedral irradiance. Existing serialized choices remain. Single visibility now uses one hardware-linear texture lookup, with runtime mirrored gutters and stable-variance lower bound; Off retains the old probability path. Switching rebuilds atlas pages and can temporarily use coarse coverage. Source bakes are unchanged. Pair with the engine changes recorded below; rebuild/export that engine before packaging this SDK.
- User requires Bullet-style delivery for all future JNI work. The repository now includes native-bundles for ufbx/xatlas/SPIRV-Cross on all six desktop targets, licenses and pinned SHA-256 manifest. Gradle verifies and stages this package by default. Fork workflow45323017392 at SDK097cff240d passed six jobs; five native hosts passed JNI loading/smokes, Windows ARM64 is cross-compiled. Import tool validates architecture and JNI exports before publication. Do not leave binaries only in CI artifacts or ignored release/build directories.
- TestScene2.j3o was read, not modified:103 Static PBR geometries, all intersect the volume, no UV2 or ProbeLightmapControl. This machine had no installed xatlas package. With the built/tracked Windows x64 library, one actual Sponza mesh(3640 triangles) generated UV2, baked a temporary coarse-field256x512 Lightmap and exposed active m_GiStaticLightmap sampler location37. Full real-scene rebake and image acceptance remain. A separate streamed fine-field trial hit the64MiB atlas admission limit; do not claim full fine-field bake validation from the isolated binding test.
- Bake completion now includes the first Lightmap failure reason when receivers fall back to live probes. Installing binaries does not add UV2/maps to existing user J3O; rebake and save. Original project assets were not written.
- Verification: tools/verify-probe-display.ps1 compiled current SDK classes and passed EDT mutual exclusion and native RTX5060Ti AWT/OpenGL coarse64 -> fine512 -> mixed181 -> coarse64. Engine gutter, page pool and persistence tests plus native Lightmap and brick streaming smokes passed. Full engine export passed; first full SDK build stopped at an existing Windows lock on Bullet DLL, whose source/installed SHA-256 are equal. Await closing SDK/TestGame before retrying. Preserve unrelated generated ZIPs, nbproject revision and extracted test/base libraries.

## 2026-11-24 SDK 资源复制与粘贴

- Assets 树和 Asset Browser 的 SDK 内部文件剪贴板使用 NetBeans 原生复制或移动。NetBeans 同时附带的系统文件列表不会再把这类操作送进外部导入。自动导入监听器也会跳过 SDK 自身复制或移动的输出，避免把原样复制的 PNG 等资源转换成其他格式。外部系统文件导入保留。
- SDK 基线 da858683，现有依赖引擎 9bd8a386c。JDK 25 定向编译与 INTERNAL_ASSET_COPY_PASS 验证两条入口的导入分流、NetBeans 真实剪贴板粘贴、PNG 内容保持及磁盘新增图片仍可转换。完整导入 smoke 在原有 Editor.ConvertLightmapUv 资源键缺失处停止。未构建或启动 SDK。可用 tools/verify-external-asset-import.ps1 -ClipboardOnly 重跑专项验证。

## 2026-11-24 Continuous Lightmap coverage under temporal jitter

- Engine `3d16f2729` blends partial baked coverage with live probes at runtime. Existing baked maps work after restarting the SDK. Native pixel, streaming, FSR2 and upscaling checks passed. Visual confirmation in TestScene2 is pending.
- The installed local Core engine JAR contains the matching shader. The full suite build stopped at a Windows lock on Bullet's DLL. The source and installed DLL checksums matched after the attempt.

## 2026-11-24 Lightmap chart gutters

- Engine `9bd8a386c` extends newly baked chart edges into two empty texels, keeping both atlas bands aligned and preserving uncovered geometry. SDK unwrap still uses the existing xatlas padding. Imported UV2 needs room between charts at the bake resolution.
- Engine export and SDK `buildSdk` passed. The local SDK's runtime core JAR matches the exported binary. The RTX 5080 smoke passed. TestScene2 was not rebaked during verification, so existing Lightmap assets need a new bake.

## 2026-11-24 Static mobility for new scenes

- The empty-scene J3O template now explicitly sets Scene Root to Static so inherited rigid receivers remain eligible for Lightmap baking when attached under another node. Existing assets retain their saved policy. Explicit child mobility and animation inference follow the engine's existing rules.
- Reloaded the template and checked an inherited child and a Dynamic child under a Dynamic parent. Rebuilt the local SceneComposer module. This uses the existing engine Mobility API and does not require a new engine build.

## 2026-11-24 SceneComposer resource lookup

- TestScene2 loaded successfully, but SceneComposer construction failed when the GI panel requested `Editor.GiSingleVisibility`. Both new GI labels now use the `Editor.` prefix used by EditorMessages.
- Rebuilt the local Core module with Ant. The GI panel and full SceneComposer constructor passed on the Swing EDT using the installed module JARs. The scene was not reopened in the full SDK during verification. The change is SDK-only and has no new engine dependency.

## 待办：3DViewer 多选变换与 Merge（2026-11-24）

2026-11-26 排期更新：右键 Merge → Instance 在 SkyLight、天空大气和体积雾全部完成并验收后开始。

- [ ] 在 3DViewer 中 Ctrl + 点击加入选择，Shift + 点击移除该物体。视口与 Scene Explorer 同步多选。变换手柄显示在最后一个仍选中的物体上，拖动手柄时对整组选中物体应用平移、旋转或缩放，以手柄位置为旋转和缩放的枢轴。验证不同父节点下的世界变换、父子同时选中时不叠加变换，以及整组操作的撤销和重做。
- [ ] 多选后从 Scene Explorer 节点树或 3DViewer 右键菜单进入同一个 Merge 配置对话框，选择 Batch 或 Instance。执行前显示参与对象、预计结果及无法合并的对象。
- [ ] Batch 合并顶点和索引。必须显式选择目标材质，即使源物体材质及参数不同。按目标材质的纹理槽自动生成图集并重映射 UV，依据目标材质默认值和纹理通道语义补齐缺失参数。无法可靠映射的材质参数应在确认前提示，避免合并后才发现外观丢失。
- [ ] Instance 只将同类网格且使用同一材质实例的物体分组。一次选择可生成多组，例如 A/B 合成一组、C/D/E 合成另一组。各组的 Instance 节点挂在对应源物体的父节点下。跨父节点时按父节点分别分组，保留各对象原来的世界变换。成功后在节点树显示 Instance 节点并移除该组源节点，未成组的对象保留。
- [ ] 验收两个右键入口、取消或失败不修改场景、合并可整组撤销和重做，以及保存并重开 J3O 后层级、外观和变换正确。下次继续 SceneComposer 多选、变换手柄或对象合并时，提醒本节待办。当前只登记计划。

## 2026-11-24 GPU Scene LOD

- SceneComposer → GPU Scene LOD edits the decreasing projected diameters in pixels. Apply marks the scene modified. Save J3O persists an override under WorldSettings. Use defaults restores 80, 30, 10 and 3. A blank field followed by Apply also restores defaults.
- Pair with engine implementation `00e02fdb1`. Targeted SDK Java compilation passed. The GPU example verified defaults, J3O override and detaching on RTX 5080. Full SDK packaging and interactive editor acceptance remain to be run.

## 2026-11-24 tagged Lightmap assets and read-only preview

- Pair with engine `6f6f25694ec61a7dc6942bb9198dd103d300ab8f`. New bake outputs have a `ProbeLightmapAsset` root and publish by atomic rename when supported. Geometry's control still stores only the external asset path and streaming settings. Runtime unwraps the texture or reads the previous bare `Texture2D` files. Linear RGBA16F remains the transport format; there is no Android ASTC conversion for this asset type.
- The dedicated MIME loader looks at the J3O root without deserializing it. Renamed/moved tagged assets still open in Lightmap Preview. Existing bare textures are identified in `GI/Lightmaps/`; a model with nested texture/lightmap data keeps its model editor. The desktop preview displays irradiance with exposure, coverage, sky visibility and signed bent direction. Browser thumbnails are decoded on the CPU.
- Overlapping volumes and embedded or external fine bricks participate in the baked field. Bounded source reads stay on workers. Failed or oversized regions retain live probing. Scene previews and production game assets were not modified during validation.
- Verified targeted SDK compilation with annotation processors, the NetBeans MIME and DataObject OpenCookie lookup, CPU preview pixels for all four channels, and native OpenGL baking/streaming on RTX 5080. Complete SDK distribution and interactive editor load were not run. Windows ARM64 xatlas remains missing locally; standalone LLD failed to launch with AccessDenied.

## 2026-11-23 xatlas UV2, dual probe GI and static Lightmaps

- Pair with engine implementation `985834fb2` on dev_fix_lightprobe_issue. Export that engine when rebuilding the SDK. SceneComposer persists separate single-Chebyshev and octahedral-irradiance toggles (both off initially), and the scene inspector edits persistent Mobility on spatials and lights.
- Convert Model defaults Generate lightmap UVs on for rigid models and off when skinning is detected. Existing UV2 is retained. Generated UV2 remaps chart seams while retaining UV0, vertex attributes, and existing LOD indices. Runtime uses live probes for simplified LODs, whose triangles can cross UV charts.
- The xatlas JNI bridge pins upstream revision `16ace528acd2cf1f16a7c0dde99c42c486488dbe`. The ufbx native workflow builds and stages xatlas beside ufbx for Windows, Linux, and macOS on x64 and ARM64. Release preparation checks all six targets and bundles the MIT license. Native hosts run an xatlas JNI unwrap smoke in CI; Windows ARM64 is cross-compiled. The SDK locates its bundled native library by OS/architecture, with `-J-Djme.sdk.xatlas.library=` for local verification.
- After a complete regular volume bake, SceneComposer creates external Lightmaps in `GI/Lightmaps/` for supported rigid static PBR/Phong receivers, generating missing UV2 through xatlas. Coverage fallback, distance unloading, and supported material/volume limitations are recorded in the paired engine handoff. No production project assets were changed during verification.
- Targeted compilation of the changed SDK classes passed. The Windows x64 JNI smoke generated UV2, preserved existing LODs and reloaded the resulting J3O. The engine OpenGL smoke passed on RTX 5080. Full SDK packaging and interactive SceneComposer acceptance were not run.
- Windows x64, Linux x64/ARM64 and macOS x64/ARM64 libraries and licenses were staged in Core release and checked for binary format, architecture and JNI symbol. Windows x64 additionally passed runtime loading and UV2/J3O smoke. Windows ARM64 is still missing locally: the installed MSVC lacks the ARM64 toolchain, and substitute linkers failed with host access or COFF errors. The six-target CI workflow was configured and not dispatched. A full SDK distribution build was not completed.

## 2026-11-23 paired half-resolution GI implementation checkpoint

- Compatible implementation commits: SDK `51cd1dc39190cb3de4ce6806d022f93e9172fb4e` (master), engine `2e3021957b0054f1e65402fa899e950fb2748f08` (dev_fix_lightprobe_issue). Documentation-only commits may follow. Export/rebuild the paired engine before SDK packaging; this checkpoint does not install newly built SDK modules.
- Future static/dynamic/local-dynamic classification, static Lightmap caching, optional spatial SH caching and dynamic DDGI update/storage plans are in the engine RENDERING_QUALITY_ROADMAP.md; they are not implemented by these commits. Preserve local generated archives, nbm revision and extracted resources; they are excluded from the source push.

## 2026-11-23 half-resolution GI and independent full-query fallback

- Paired engine2f2e18698 / SDKe32e9a63 plus working trees. EditorGiStreamingPanel adds Half-resolution GI (default Off) and Full GI fallback (quality, default On); fallback editable only with half GI, preserves explicit choices, defaults restore Off/On. Apply mutates WorldSettings on render thread, marks scene modified on EDT; both options persist in J3O. GiPreview applies them before rendering. No bake format changes or rebake required.
- Full fallback Off removes its engine FrameGraph pass/targets; rejected pixels use nearby half samples and may leak/miss light. Keep default quality policy. Half GI Off restores original path with no added GI passes. Source usage examples and defaults are documented; see engine GI_HALF_RESOLUTION_REPORT.md for actual dimensions/FPS/GPU/quality results and earlier coverage-rate correction.
- Targeted GiPreview/EditorGiStreamingPanel compilation and SDK_HALF_GI_FALLBACK_EDT_PASS succeeded (initial/default, toggle, saved-state refresh, enablement linkage and restoration). Engine persistence and native odd-size/four-path/visibility restoration tests passed; default-protected comparison max1/restored0, no-fallback regional worst102. This is not universal quality certification. Old compact absolute assertion fails identically in original and protected paths.
- Full SDK build, paired engine export, module installation and interactive SceneComposer acceptance were not done. Current installed SDK does not yet contain these source options; rebuild paired dependencies before use. User J3O/GI assets untouched; no push. Preserve unrelated generated deployment/applet archives, nbproject version and extracted baselibs/templates/testdata. Existing Lemur/dual-GUI and Agent backlog remains pending, not part of this work.

## 2026-11-23 two-texel SH prototype withdrawn

- Repeated idle-preview A/B testing still showed no speedup on RTX5060Ti. At user request reverted GiPreview, EditorGiStreamingPanel and bundle changes; no two-texel option remains in SDK source. Engine codec/runtime/API/example changes were also reverted. No SDK build/deployment or user asset writes occurred. Preserve unrelated generated archives, extracted libraries/templates and local revision changes. Earlier implementation details are superseded by this withdrawal; diagnostic logs remain under engine build/gi-cost-check.

## 2026-11-22 Animation toolbar overflow menu

- Both animation-editor toolbar rows now fold trailing action buttons into an ellipsis menu when available width is insufficient. The menu stays at the right edge and restores buttons when widened. Root Motion, links, export and playback/save/history actions use the original button listeners and current enabled state. Composer/Entry/preference remain inline; at extremely narrow widths these fields can clip, but hidden action buttons remain available in the menu.
- JDK25 targeted compilation and AnimationToolbarSmoke passed repeated narrow/wide layouts, Root Motion invocation through overflow, disabled Undo and restoration. Existing AnimationEditorSmoke passed including graph interaction, history and J3O save/reload. Exact Core candidate passed both checks and was installed into build/cluster/modules with matching SHA-256; restart SDK. Backups/logs are build/toolbar-overflow-check. No 3D rendering behavior changed, full SDK packaging and interactive docking were not tested.
- Pending animation behavior-state-tree manual chapter remains below; include toolbar overflow usage when that manual is written. No engine change or user asset writes. SDK implementation base 54b1a3a8 plus this change; engine compatibility follows the preceding paired handoff records.

## 2026-11-22 多动画预览与多骨架分支高亮

- 各动画标签页的 OpenGL 预览独立拥有网格、LOD、纹理和材质定义的 GPU 资源。旧的普通场景克隆复用缓存的着色器及原生资源，在第二个 GL 上下文会把模型渲染成错误的三角片。每个预览继续在自己的渲染线程安装克隆。
- Root Motion 的关节选择在所有显示的 SkinningControl 中按路径查找对应关节，覆盖 ufbx 按身体和配件建立的多个骨架。选中关节、后代和分支内部的骨骼连线用黄色显示，分支之外用深灰色。
- JDK 25 定向编译通过。开启断言，用 TestGame 实际 Paladin.j3o / Walk.j3o 和两个 RTX 5080 AWT/OpenGL 视口复现并验证两个打开顺序。实测 Hips、LeftArm 的所有匹配骨架实例及黄色顶点。未写入用户资产。配套 SDK e811bbe3 / engine 86a9556b4。
- 候选 JAR 已验证。本地 Core JAR 已更新并核对 SHA-256，需要重启 SDK。 候选、备份和截图位于引擎的 build/multipreview-check。未执行 SDK 完整发行打包。

## 2026-11-22 Scene opening feedback and duplicate-click guard

- J3O preferred Open starts a compact modeless activity dialog before background loading/routing, showing the file name and an indeterminate progress bar. A shared per-FileObject token prevents repeated clicks (including a separate explicit SceneComposer/View Model action) from starting another load. Routing to SceneComposer transfers the same token rather than treating the handoff as another click. English/Chinese labels follow the existing SDK UI locale policy.
- Scene loading retains feedback through EDT editor setup and the render-thread attachment/post-processing future. Failure, unavailable renderer, cancelled scene switch and failed save-before-switch release the token and dialog. Animation routing releases it after opening the animation editor; it does not wait for that editor's separate preview initialization. The dialog is modeless and does not offer cancellation of an in-flight asset loader. It reports activity, not byte progress or a measured speed improvement.
- JDK25 targeted compilation passed. AssetOpenProgressSmoke verified the real Swing dialog, duplicate begin rejection, background completion, idempotent cleanup, retry and completion before queued dialog display. Exact Core/SceneComposer candidates passed this test; native RTX5080 AWT/OpenGL animation preview regression also passed. The latter is preview regression coverage, not full SceneComposer save-prompt/slow production J3O testing. User assets were not modified.
- Local candidates/backups/logs are build/scene-open-check; Core and SceneComposer installed hashes were checked. Restart SDK to use. No full SDK build or new push; implementation starts from SDK e811bbe3 / engine 86a9556b4. Pending animation manual chapter remains recorded below.

## 2026-11-22 Compact root-motion chooser and branch highlighting

- Root Motion chooser uses a bounded prototype width and short leaf names, with complete track paths in the selected-field and dropdown-row hover tooltips. Long leaf names are truncated. Selecting a joint highlights that joint and all descendant joints/bones in yellow, with a larger cross at the selected root and dimmed unrelated skeleton. Node selections highlight descendant node markers/links and their skeletons. Selection is applied on the preview render thread and does not alter saved model materials or animation definitions.
- While the dialog is open the overlay is temporarily visible; Apply, Disable, Cancel or window close restores the prior skeleton visibility. Preview replacement retains the temporary focus. This is skeleton/target highlighting, not recoloring skinned mesh vertices.
- JDK25 targeted compilation, AnimationEditorSmoke (including long-path labels/full hints and existing save/reload tests), and native AWT/OpenGL AnimationPreviewSmoke passed. RTX5080 320x240 framebuffer verified yellow pixels, descendant selection and hidden-overlay restoration (ROOT_MOTION_BRANCH_HIGHLIGHT_PASS). Core candidate passed both Swing and native tests and was installed in build/cluster/modules with matching SHA-256; restart SDK. Backup and logs: build/root-motion-ui-check. Full interactive Paladin dialog/hover was not manually tested; no user asset writes or full SDK distribution build.
- Paired bases remain SDK 7b4f4b1b / engine 44031b02e plus working trees. No engine code changes. Unrelated changes remain unstaged.

## 待办：编辑器使用手册——动画行为状态树（2026-11-22）

- [ ] 编写编辑器使用手册，将状态图、状态内 1D/2D 混合及 Java 参数驱动列为动画行为状态树章节。
- [ ] 说明 States / 1D and 2D blend 的 Name 与 State Graph 节点同步改名，并更新连线引用和 Entry；不修改源 Clip 名称，单纯改名不会自动配置混合。
- [ ] 使用单节点 MoveState 示例：设为 Entry，声明 Float 参数 Speed，配置 Idle=0、Walk=1、Run=3 的 1D 采样点。改变 Speed 在同一状态内混合相邻 Clip，无须 Idle/Walk/Run 状态间连线；解释端点、插值和超出范围时的行为。
- [ ] 对比 1D 单参数与 2D 双参数（左右/前后）的混合，区别于 MoveState → Attack / Jump 等状态转场；参数变化只有满足已配置的转场条件才会切换状态。
- [ ] 提供 Save J3O、加载模型、查找 Composer 所在节点、AnimationGraphPlayer.attach、setFloat/setBoolean/trigger 和 restart 的完整 Java 示例；解释参数名称/类型、Entry、默认值及游戏更新线程要求。
- 用户要求记得提醒：以后继续动画编辑器、动画状态图或编辑器使用手册工作时，主动提醒补充此章节。这是会话交接提醒，不是定时通知；当前无可用自动提醒工具。本次仅登记手册计划，尚未编写完整手册。

## 2026-11-22 Paladin 连续动画关联与转换时复用材质

- 勾选 Show skeleton / targets 后，首次关联或 Apply preview 会在挂接预览模型后提前刷新子树，触发 `Illegal mat param update`，右下实时参数无法启用。骨骼叠加层现在只读世界变换，由预览根按父到子更新场景；应用失败时显示异常。打开已有 J3O 的旧预览取景改进继续使用。
- Animation Links 可在动画图有未保存修改时继续添加剪辑或库。刷新 Composer 数量，保留草稿，并立刻单独预览新剪辑（优先有运动的剪辑）。需要预览现有图时点 Apply preview。移除链接仍要求先保存图，并在按钮操作时明确提示。剪辑选择框中单剪辑资源显示文件名（如 Idle），有多个剪辑时显示文件名和剪辑名，内部 ID 继续用于绑定与存档。
- Convert to J3O 与外部拖入的每个转换对话框都可选项目内已有 J3O 作为材质来源，默认空白、继续导入源材质。按网格及材质名匹配，无法唯一匹配时报错；复制现有材质并沿用纹理键，跳过源模型 DDS 和 .j3m 的生成。拖入批处理逐文件询问，复用对象须已存在于项目。目标材质参数后续变化时重新转换可取得新副本。
- SDK 576ecbe6 / engine db8ab1149 加当前工作树。RTX 5080 AWT/OpenGL 加断言使用实际 Paladin.j3o + Idle.j3o 验证骨骼叠加层开启时立即重建预览，切换 Test 后 Idle 骨骼旋转改变。Swing 保存/重载、草稿保留、按钮启用及剪辑标签通过。使用本地 SDK 当前 ufbx 二进制验证 Idle.fbx、Walk.fbx 复用 Paladin 的 DDS，重载和依次关联两个动作通过，未修改 TestGame 文件。实验用新 ufbx 与现有旧产物混用仍可能遇到严格绑定姿势校验，此次本地 SDK 候选模块不变更 JNI 二进制。
- 候选模块 `build/skin-preview-check/core-animation-material-candidate.jar` 已验证。尝试更新本地启动模块时 Windows 报 JAR 正由其他进程使用，等待退出 SDK 后更新。

## 2026-11-22 Paladin Idle FBX / J3O 预览取景

- 实测 TestGame 的 `Models/Paladin/Idle.fbx` 与现有 `Idle.j3o` 都包含 `mixamo.com` 剪辑（约 1.95 秒，358 条轨道）。旧 ufbx 导入的静态包围盒高度约 172.5，蒙皮后约 1.7 米，动画编辑器和资产浏览器按静态范围取景会让角色看不清。
- 两个预览均以首帧蒙皮后的模型范围取景，在预览副本的蒙皮分支上跳过过时的包围盒剔除。新 ufbx 导入将网格顶点与骨架统一转换到米。已有 J3O 可直接预览，之前生成并保存的碰撞体尺寸需要单独重建或重新导出。用户的 FBX、J3O 和纹理未写入。
- SDK 576ecbe6 / engine db8ab1149 加当前工作树。JDK 25 定向编译及 Windows x64 ufbx JNI 构建通过。RTX 5080 AWT/OpenGL 开启断言验证两个实际文件的动画编辑器取景与资产浏览器播放，像素回读确认显示与动作变化。原始 FBX 还经过纹理处理和 J3O 保存重载，生成两个 DDS，新 J3O 也通过取景和播放检查。未覆盖完整 SceneComposer，临时 DLL 与测试类均在 `build` 下，未替换启动模块或重打 SDK，其他平台 JNI 待重新构建。

## 2026-11-22 默认 HDR 与场景保存

- 用户确认内嵌 3DViewer HDR 效果正常。没有 WorldSettings 的场景默认 HDR (scRGB)；已有场景恢复原有选择。保存和关闭时保存都会写入游戏输出，即使没有手动操作下拉框。显式选择跟随应用也保存控制器，避免下次打开被当成新场景。
- 引擎新 WorldSettings 默认 Hdr；旧文件缺字段仍跟随应用。SimpleApplication 加载并挂载 J3O 后自动配置，不支持 HDR 时回退 SDR。配对基线 engine db8ab1149 / SDK 576ecbe6 加当前工作树。
- 本次只检查源码和改动文件的 diff 格式，遵照用户要求未编译引擎或 SDK，未运行新默认值的运行时验证。引擎和 SDK 其他工作树文件已有空白检查问题，未改动。
## 2026-11-22 StateName 与混合播放时长

- 状态名称列改为 StateName 文本输入，禁止空白和重复名称。改名只更新状态名、入口和转换引用，不替换 Clips；支持撤销。Blend parameter 和 Clips 的选择方式保持不变。Core 模块 jar 构建成功，本地启动模块已更新，AnimationEditorSmoke 通过。
- 引擎修复最长片段拖慢整个混合的问题：按当前权重计算周期，积累归一化相位，根运动使用同一相位。动画图单测、ROOT_MOTION_J3O_PASS、AWT/OpenGL AnimationPreviewSmoke 通过。新引擎仅编译及测试，需运行 build-local-engine-sdk.bat 更新正式导出和 SDK 引擎库；配对基线 engine db8ab1149 / SDK 576ecbe6 加工作树。

## 2026-11-22 纹理窗口导航

- 压缩纹理窗口和普通纹理编辑器默认 Fit，提供 Fit 按钮；窗口尺寸变化时保持完整显示，手动缩放退出 Fit。滚轮缩放，中键/右键拖动滚动视图；压缩窗口及普通编辑器未启用工具时也可左键拖动。超出视口的图像通过平移查看，视图边界仍受滚动范围约束。
- 普通编辑器裁剪只响应左键，取色为左键前景色、Shift+左键背景色；右键专用于导航。缩放/平移不修改图像内容。
- JDK 25 两个模块 jar 构建成功，已更新 build/cluster/modules 的 texturetools 和 textureeditor JAR。texturetools 完整 netbeans 目标的 release 复制被运行中的 JNI DLL 文件锁阻止，随后只用 jar 目标更新 Java 模块，未强制关闭 SDK 或替换 DLL。
- TextureNavigationSmoke 使用实际模块 JAR 在 Swing EDT 验证默认 Fit、滚轮缩放、右键平移、恢复 Fit 及裁剪模式右键不触发裁剪，TEXTURE_NAVIGATION_PASS。未在完整 SDK 中目视验证，重启后加载新模块。配套基线 SDK 576ecbe6 / engine db8ab1149 加当前工作树。

## 2026-11-22 动画图相向端口确认与本地模块更新

- 用户确认：允许 Walk 左侧拖到 Idle 右侧，禁止 Walk 右侧绕回 Idle 左侧。横向分开的节点只接受相向端口；返回线不再要求先有正向过渡。已有返回过渡也在节点之间绘制，节点上下交错时保留中间空隙的绕线。过渡 From/To、条件及资源保存格式未更改。
- JDK 25 Swing 回归覆盖外侧连接拒绝、返回优先创建、删除正向边后的返回路由、撤销/重做及保存重载，通过 ANIMATION_EDITOR_SWING_SAVE_RUNTIME_PASS。仅用当前 SDK runtime JAR 依赖定向编译动画编辑器成功，更新 Core JAR 中该编辑器类及中英文提示，并将生成的 JAR 放在测试 classpath 首位重跑通过。
- 已更新 run-sdk.bat 使用的 build/cluster/modules/com-jme3-gde-core.jar，备份位于 build/warrior-graph-check/core-before-facing-ports.jar；安装文件与测试 JAR SHA-256 一致。运行中的 SDK 需要重启。未构建完整 SDK，也未重建其他 HDR 开发中的代码；未手动操作完整编辑器。兼容基线仍为 SDK 576ecbe6 / engine db8ab1149 加当前工作树。

## 2026-11-22 动画图反向连线与 Minotaur Idle 剪辑

- 相对两侧的蓝点支持双向开始拖动，过渡方向跟随拖动起点，禁止同侧连线。已有正向边时，返回过渡在相向端口之间走下方弧线；节点移位使端口无法相向时仍可按普通路线绕行。扩大鼠标吸附范围。单剪辑状态从 Name 下拉框选择剪辑名时同步 Clips，撤销同时恢复剪辑和引用。混合状态仍单独配置样本。
- TestGame 的 Minotaur J3O 中 Warrior_Idle 原先绑定 Warrior_Walk。已备份原文件并只修复这一条绑定。原文件重载后的 WARRIOR_BOOL_AND_POSE_PASS 覆盖 ToWalk 的 false → true → false 三段、过渡完成和实际骨骼旋转。Swing AnimationEditorSmoke 通过。已尝试重建本地 Core 模块，当前引擎导出缺少另一项开发中的 WindowsHdrAwtPanel，旧的运行模块尚未更新。

## 2026-11-22 Paladin FBX 硬件蒙皮预览

- 根因是首次预览内存中的 ufbx 网格时，Mesh.prepareForAnim(false) 假设 J3O 加载时创建的 GPU 骨骼缓冲已存在。引擎现在从有效的 CPU 骨骼索引和权重按需构建硬件缓冲。FrameGraph 的 SceneQueue 只是异常传播位置。
- RTX 5080 的 AWT/OpenGL 动画预览中，用 TestGame 的 Paladin 原始 FBX 及经 SDK DDS 流程保存重载的临时 J3O，验证四个 SkinningControl 都能启用硬件蒙皮。未打开完整 TestScene2，未改动用户资源或重建最终 SDK。配套引擎基线 db8ab1149、SDK 基线 576ecbe6。

## 2026-11-22 3DViewer 原生 HDR 预览

- Windows 上用默认 AWT 3DViewer，选择 Post processing → Game display output → HDR (scRGB) 会即时请求内嵌原生 HDR，同时保留这个场景的游戏输出配置。选择 SDR 或跟随应用设置恢复 SDR 预览。内嵌 HDR 直接呈现共享的 FP16 纹理，Windows HDR 或 GPU 互操作不可用时走现有 AWT 路径。可选的 LWJGL Canvas 路径继续用 SDR。
- 配套 SDK 576ecbe6 / 引擎 db8ab1149 的当前工作树。独立探针在 RTX 5080 和 125% Windows 缩放下验证 HDR 子窗口可见，系统命中仍落在原 AWT Canvas。遵照用户要求，本轮未构建 SDK 或引擎；集成后的真实鼠标操作、拖靠和 TestScene2 目视效果待确认。

## 2026-11-22 场景游戏输出与 Film LUT 开关

- SceneComposer → Post processing → Game display output 提供跟随应用启动设置、SDR 和 HDR (scRGB) 三项。保存到场景根的 WorldSettings，旧 J3O 默认跟随应用。修改游戏输出不会重建或覆盖场景的 FPP 序列化数据。配套 SimpleApplication 在挂载场景后自动应用，移除后恢复启动设置。内嵌预览行为见后续「3DViewer 原生 HDR 预览」条目。
- 修复 Film / combined LUT 开关自身被 Film 参数依赖禁用的问题。选中后可编辑 Film 参数，关闭后可以再次启用。
- SDK 576ecbe6 / 引擎 db8ab1149 加当前工作树配套，定向编译通过；POST_AA_SETTINGS_PASS、POST_DISPLAY_SETTINGS_PASS 验证 Swing EDT 下选择状态、三个输出选项和 Film LUT 的 J3O 往返及原有 FPP 数据保留。RTX 5080 独立游戏窗口通过 WORLD_DISPLAY_OUTPUT_J3O_OK，Film LUT 的原生 OpenGL 回归通过 HISTOGRAM_FILM_POST_GPU_PASS。
- 本地引擎导出成功，SDK 打包通过本地引擎配套检查后按用户要求停止。最终 SDK 打包由用户执行。

## 2026-11-22 新增灯光的视口选中

- 修复点光和聚光灯用 W 拖动后回弹。平移回调发生在节点应用新位置之前，因此用目标局部坐标经父节点转换后写入灯光的世界位置。已重建本地启动用的 Scene Composer 模块。开启 `-ea` 的 AWT/OpenGL 测试在旧模块复现点光回弹，新模块的 GIZMO_LIGHT_DRAG_PASS 覆盖两种灯光的拖动、释放、撤销和重做。未打包完整 SDK。
- Scene Explorer 新选中的灯光会在渲染线程取得或创建可编辑对象，初始化位置和方向后显示当前变换手柄。拖放与右键添加使用同一条选中链路。后续选中会使旧的异步回调失效。环境光没有空间手柄。
- SDK 576ecbe6 和引擎 db8ab1149 当前工作树的 JDK 25 定向编译和 RTX 5080 AWT/OpenGL 4.3 测试通过。GIZMO_ADDED_LIGHT_SELECTION_PASS 走新增灯光的 Explorer 选择入口，验证视口没有焦点时方向光、点光和聚光灯显示手柄，点光和聚光灯使用落点。测试未模拟系统级拖放，未打包 SDK。
- 修复 SDK 启动默认开启断言时的 `Illegal light list update`。灯光手柄创建时只初始化逻辑状态，几何状态由场景根按父到子更新。使用同一个 AWT/OpenGL 测试并开启 `-ea`，旧代码复现方向光断言，修复后 GIZMO_DIRTY_PARENT_LIGHT_PASS、GIZMO_ADDED_LIGHT_SELECTION_PASS 和 TRANSFORM_GIZMO_PASS 均通过。未重新打包 SDK。
- 重建了 `run-sdk.bat` 使用的 `build/cluster/modules/com-jme3-gde-scenecomposer.jar`。旧 JAR 的第 661 行仍包含直接更新子节点的调用，可触发灯光列表和材质参数两条断言。已检查新 JAR 字节码，并用该 JAR 开启 `-ea` 重跑 AWT/OpenGL 手柄测试。Q 选择模式恢复三轴箭尖，仍只用于选择，W/E/R 继续负责变换。旧 SDK 进程需要重启才能加载新模块。

## 2026-11-22 动画连线与视口手柄

- 动画状态图从右侧出口拖到左侧入口创建过渡。挪动节点会重算连线，纵向错开的节点优先走中间空隙；双向过渡各自保留源和目标端口。图的运行时数据和保存格式沿用现有实现。
- 平移和缩放轴杆使用实体网格，旋转环和端部手柄加粗。命中测试优先使用鼠标下的网格，再在周围 4 个视口像素内查找当前工具可操作的手柄。
- Directional 和 Spot 的箭尖用沿局部 +Y 定向的锥体，跟随灯光方向并避开不同引擎包中 Cylinder 半径顺序差异。箭身总长 108 逻辑像素。
- 基于 SDK 576ecbe6 和引擎 db8ab1149 的当前工作树，JDK 25 定向编译通过。AnimationEditorSmoke 验证双向过渡的端口、禁止同侧端口及上下错位的绕线。RTX 5080 OpenGL 4.3 AWT 测试验证 W/E/R 的近边缘命中、灯光箭尖方向及尺寸。未重打包 SDK。

## 2026-11-22 动画 2D 混合和骨骼遮罩覆盖

- States / 1D and 2D blend：给同一状态选择两个 Float 作为 X/Y，双击剪辑或阈值编辑每个样本的 X,Y 坐标。第一版采用 Cartesian 权重，坐标唯一，支持 2–64 个样本。清空 Y 恢复 1D，并按当前样本顺序重建递增阈值。
- Masked Override：选 Boolean 开关、循环骨骼剪辑、淡入淡出秒数和骨骼树的一个或多个分支。在移动图保留全身跑步，从胸椎选择子树覆盖持枪姿势；不选根、骨盆或腿即可保留下肢。Apply preview 后开启骨骼显示可看到绿色覆盖分支，并在 Live parameters 操作两个 Float 和 Boolean。保存写入 J3O，支持撤销。第一版是一个覆盖层，无叠加和独立层状态机；根运动仍在待办。
- Windows JDK 25 定向 SDK 编译、AnimationEditorSmoke 和 RTX 5080 AWT/OpenGL AnimationPreviewSmoke 回归通过。MASKED_2D_BLEND_PASS 验证真实 J3O 保存重载、双参数权重、淡入淡出、腿部姿势独立、重置和旧 1D 定义兼容。配对基线 SDK 576ecbe6、engine db8ab1149 加本次工作树。未手动操作新增对话框，未重打包整个 SDK。

## 2026-11-22 Automatic LOD and DDS repair

- Convert to J3O exposes Desktop/Mobile start LOD, defaulting to 0. Each geometry with usable generated LODs gets an engine LodControl. Model Detail and the legacy LOD action also attach a control on bake and include it in undo with the mesh. Compatible engine base db8ab1149 and SDK base 576ecbe6, with the paired working-tree changes.
- Ordinary J3O save and opening in the SDK fill in missing PNG/JPEG DDS sidecars with the bundled Java BC3 encoder. Existing DDS files survive unchanged. Output is relative to the source, e.g. `Textures/Wall/brick.png` -> `Textures/Wall/dds/brick.png.dds`. Multiple models or materials share it. SDK preview uses the source if generation fails. A legacy direct DDS key can be repaired at the old output path if the registry and source survive.
- SDK moves update logical texture keys and reuse existing generated bytes. Legacy registered outputs may keep their original path for direct J3O references. J3O copies in the same asset root share textures. Generated DDS directories cannot be copied, renamed or deleted separately. Single DDS deletion keeps the mapping for repair. Moves done outside SDK file operations do not update the registry.
- Targeted JDK 25 compilation and MODEL_LOD_AND_DDS_PASS cover per-geometry LOD with shared meshes, external J3M save, DDS reuse and deletion followed by J3O reopen, same names in different folders, source moves and reload after copying the J3O. GeneratedTexturesSmoke also passed through NetBeans FileObject operations, including single-file deletion and generated path protection. The full SDK package and visible editor workflow were not run.

## 2026-11-22 Scene, assets and animation editor

- States / 1D blend uses dropdowns for state names and Float/Boolean parameters. Clips or Thresholds opens the ordered sample editor with one clip dropdown and one numeric threshold per Float sample. Boolean and empty parameters use one clip at threshold zero. Renaming keeps the entry and transition references and is a single undo step. The JDK 25 AnimationEditorSmoke passed, including dropdown selection, threshold validation and undo. Full SDK packaging was not run for this edit.

- Scene Composer keeps transform handles at the viewport scale on Q/W/E/R, even with a stationary pointer. W uses the projected local/world axis. Drag vertically to change depth when an axis points almost directly at the camera. A blank click clears selection on release. Model removal clears the wireframe, handle and active drag. Other selected models stay selected.
- Selection, snapping & cursor has a default-on Selection highlight. The tools viewport uses scene depth and draws a 1.5 logical pixel orange outline from the selection mask. The model surface is unchanged. Light and audio viewport markers use Feather SVGs at 36 pixels. Directional and spot arrows are 86 pixels long with a solid shaft. Spot angles are displayed in degrees and stored in radians. The paired engine adds a separate Light Intensity property, default 1.
- Physics & effects can play, pause/resume, or Reset physics. The preview snapshots physics-controlled poses and Bullet values. Scene saves and Save on Close reset the preview before writing. Conversion to J3O has an off-by-default Separate collision bodies option for static triangle geometries, using the selected Mesh/Box/Sphere shape. Existing controls, skinned character collision and terrain handling are preserved.
- Asset Browser raster previews decode through the image editor without a project asset manager. Double-click opens the image window. Properties shows the file or folder path, name and disk size with KB/MB/GB. The dialog shows a preview memory estimate when available. A failure to read or write the thumbnail cache leaves the decoded image usable.
- Opening the Animation Editor, Apply preview and Reset initialize live Boolean controls to false. The authored defaults in Parameters and J3O remain available for runtime. Transitions use the source right port and destination left port at every layout position, including return links.
- Compatibility bases SDK 576ecbe6 and engine db8ab1149, plus the current working-tree changes. JDK 25 targeted compilation, native Minie/J3O round trip, Sponza JPEG thumbnail/folder size, RTX 5080 OpenGL 4.3/AWT readback and the Swing animation graph/save smoke all passed. The full Gradle SDK build is blocked by daemon loopback access in this session.

## 2026-11-22 动画根运动

- 动画编辑器 Root Motion 选择基础动画中的根骨骼或节点，启用自动移动或仅提取。Apply preview 后勾选 Preview root movement 可对比实际移动和原地姿势。Save J3O 保存；关闭根运动再保存恢复普通播放。预览只操作副本，Reset 会重装预览姿势。
- 勾选自动移动后，加载 J3O 并加入正常更新的场景即可，无需手动 attach。首次逻辑更新会启动已配置的动画图并应用 XZ 位移和 Y 轴转向。仅提取模式保留角色控制器的移动决定权，Java 通过 AnimationGraphPlayer.setRootMotionConsumer 接收局部增量。垂直动作保留在姿势中，物理墙体碰撞仍待项目级验证。
- ROOT_MOTION_J3O_PASS 已验证合成的移动和转向剪辑、1D/2D、过渡、循环、暂停/重置/时间跳转、带旋转缩放的骨架父节点、外部关联和内嵌 J3O 重载。Windows 定向编译、Swing 动画编辑器及 AWT/OpenGL 预览回归通过。配对基线 SDK 576ecbe6 和 engine db8ab1149 加工作树。未手动操作新增对话框，未运行完整 SDK 打包。

## 2026-11-22 Animation editor linked clips and embedded export

- Open in Animation Editor accepts a rigged J3O with zero clips. It uses the selected node as composer owner when a rigged subtree has no composer with clips; existing double-click defaults are retained. Animation Links adds a single external clip or a whole library, removes/reloads links and can preview a source clip on a different compatible J3O. Link changes validate and save as an asset operation; save other graph edits first. Saved graphs must remain valid when removing links. Deleting the last saved state can clear the graph so an obsolete reference can be removed. Ordinary saves keep external clip references.
- Export Embedded J3O creates a new file and preserves the source model. Uses AnimationLinkResolver.embed on an isolated copy, with no requirement that the composer and skinning control occupy the same node. No dependency on external animation J3Os remains in the export. Materials may still reference external DDS or other assets. The legacy Merge Animations action was not changed.
- JDK 25 targeted compilation against the companion engine, plus AnimationLinksSmoke verified disk J3O references, cycle recovery, multi-level deduplication, updated source clips, separate instance poses and independent ufbx animation files associated with a same-rig model. Windows test uses tools/tests/AnimationLinksSmoke.java and the upstream Maya fixtures from the local ufbx checkout. Source bases SDK 576ecbe6 + working-tree changes and engine db8ab1149 + this feature. Full SDK rebuild and deployment pending.
- On Windows, both ufbx fixture clips changed the exported actor's skin matrices after reloading from an asset directory containing only the actor J3O. AnimationEditorSmoke (headless Swing/save) and AnimationPreviewSmoke (RTX 5080 OpenGL 4.3/AWT) passed, including mounting an inactive model before installing a playback graph. The new link dialogs were not exercised interactively.

## 2026-11-22 Asset Browser previews

- The Preview pane has an independent model viewport. Drag to orbit, scroll to zoom, or use Fit. Models with animation clips have a clip selector and Play/Pause. The preview keeps animation and deformation controls but removes other controls from its own model. Closing the pane or changing assets stops playback and releases the viewport.
- Textures support zoom, pan and Fit with dimensions and zoom shown beside the file size. DDS/ASTC thumbnails use the compressed texture decoder. HDR goes through the texture editor's display conversion. Existing texture error cards use the old cache revision and are regenerated. The audio pane shows the waveform, duration and Play/Stop for WAV/OGG. Other audio formats need a registered project loader.
- The pane and status bar show file size and a preview memory estimate in KB/MB/GB. The estimate counts decoded texture or PCM data, or distinct model vertex/texture buffers. It does not measure GPU residency or complete object overhead. The bottom right also shows the current and maximum JVM heap.
- JDK 25 targeted compile and `tools/tests/AssetInspectorSmoke.java` passed against SDK 576ecbe6 and the exported engine db8ab11. The smoke decoded the three TestGame room DDS files and Path.hdr into thumbnails, checked Swing zoom and WAV controls, and used RTX 5080/OpenGL 4.3 offscreen to check orbit, zoom, animation, pause and viewport cleanup. Full SDK build, visible editor interaction and audio output were not verified.

## 2026-11-21 Optional SDR output dithering

- AppSettings.SrgbOutputDithering defaults Off. LWJGL3 shader sRGB blit and SDK 3DViewer can opt in to a fixed 4x4 ordered pattern after sRGB encoding, within one 8-bit output code. Alpha and the linear image are unaffected. Separate scene preview option is off by default and applies live when shader output is enabled.
- Targeted Java 11 engine and Java 25 SDK compilation passed. RTX5080 native SRGB_PRESENTATION_GPU_PASS covered unchanged RGB/alpha in the presentation path, a quarter-code near-black input becoming a subpixel pattern when enabled, and a return to uniform black when disabled. This verifies output quantization only. Visible TestScene2 HDR comparison and SDK deployment remain pending.

## 2026-11-21 ufbx JNI FBX → J3O

- SDK 的 Autodesk 模块通过 AssetManagerConfigurator 注册 ufbx 作为默认 FBX 加载器。现有 Convert to J3O、模型预览和 SDK 项目中通过 AssetManager 加载 FBX 共用该加载器。ufbx 0.23.1 原生代码解析 ASCII/二进制 FBX，Java 直接创建 JME 模型，无 glTF/GLB 中间文件。模型、骨骼和动画以普通 JME 对象保存，游戏运行时不依赖 ufbx。
- 使用 `tools/build-ufbx-jni.ps1 -UfbxSource <本地 ufbx 源码目录>`，可传 `-CMake <cmake.exe>`。本地 Windows x64 构建把 DLL 和许可证放进 Autodesk 模块的 release 目录。CI 固定 ufbx v0.23.1 源码提交，预编译 Windows/Linux/macOS 的 x64、ARM64 库，SDK 构建从同次运行的产物汇集至 lib/ufbx/<平台>-<架构> 并由 NetBeans 模块打包。正式 CI 检查六个平台的库和许可证；用户运行时无需下载或编译。`-J-Djme.sdk.fbx.backend=legacy` 加重启恢复旧导入器，`-J-Djme.sdk.fbx.library=<绝对路径>` 用于本地测试。缺库时报告安装提示。
- 保留节点层级、几何枢轴、三角化、法线、UV0、材质槽、基础 PBR 贴图、线性蒙皮及节点/骨骼 TRS 动画。按动画堆栈生成 AnimClip，以 60 Hz 采样并保留末帧，蒙皮保留归一化的四个最大权重。Blend Shape、复杂材质网络、附加 UV、非线性/多重蒙皮及独立动画文件重定向尚未实现。尚未用生产资产对照枢轴、复杂蒙皮或渲染结果。
- FBX 内嵌图片提取至模型名.textures，DDS 生于相邻 dds 目录。项目内外置 PNG/JPEG 在原图同级 dds 目录生成。优先用 Texture Tools 的 BC3 与完整 mip，自动模式在没有平台编码器时复用 SDK 自带 Java Squish 写 BC3。J3O 材质保存直接 DDS 资产路径。已有 glTF/GLB 逻辑 PNG 键与 DDS 映射保留。编解码失败在打开 J3O 目标前终止。
- 验证：Windows x64 CMake/MSVC JNI 构建通过，JDK 25 定向编译通过，Autodesk NetBeans 模块在独立 cluster 构建并打包 DLL、许可证和服务注册。UfbxConversionSmoke 验证静态 12 三角面模型、ASCII 刚性动画、二进制蒙皮动画重载后骨骼矩阵变化、外置与内嵌纹理生成 DDS 后仅复制 J3O 和 DDS 即可由独立 DesktopAssetManager 加载，以及 7×5 图片通过 Java Squish 生成三层 mip 的 BC3 DDS。其余目标的 CI 构建、完整 SDK 构建及可视验证待执行。兼容基线 SDK 576ecbe6 + 本次工作树，Engine db8ab1149，无引擎 Java/C 源代码改动。
- 本机 Gradle 验证受守护进程回环连接限制，未验证完整 CI 汇集流程。持续规则已写入 SDK/引擎 AGENTS.md：新增 JNI 按 Bullet 方式提前构建并随 SDK 打包，发布时检查目标齐全。
- 回归检查发现现有真实 GLB 样本在纹理准备前已丢失内嵌图片的 TextureKey。已用改动前的 SDK/引擎 JAR 复现同样失败。模拟内嵌图片及逻辑键/DDS 映射用例通过。此已知问题与本次 ufbx 路径独立，真实 GLB 的自动提取仍需修复。

## 2026-11-24 Unity 行为运行时、脚本生成与链接 Prefab

- 配套引擎实现 `b03115aad484658bb1c41b0f559922d58d64edc5` 新增 `jme3-unity-runtime`。SDK 可通过本地引擎导出装载它。游戏依赖同版本模块，并在应用线程挂载 `new UnityBehaviourState(importedRoot)`。固定步由游戏线程转发；SDK 默认预览、J3O 加载和克隆不会自行执行行为。临时移除与销毁走不同回调。
- 右键文本 `.unity` / `.prefab` 使用 **Export Unity J3O with Controls**，填写项目包名，在工程 Java 源码组下生成 `<项目包>/controls/`，在资产根新建 `UnityExport-*` 保存场景和它引用的 Prefab J3O。旧 Convert Model 继续保存快照。首版生成标量、Transform/GameObject 引用、条件块、赋值、Time 和基础 Translate。未支持的脚本保留被动绑定和字段，现有 Java 不覆盖。新建导出目录避免替换原有 J3O。
- 文本 Prefab 复用独立 J3O，支持同资源内的变换、名称、激活、材质和脚本字段覆盖。脚本绑定用稳定 fileID，实例自己的对象引用经克隆或加载恢复。支持实际 FPS Framework 中以 FBX 为源的根变体，并复用现有 DDS 流程。还需扩展 stripped 和跨实例引用、复杂变体、二进制解析、任意 C# / Unity API 和真实项目完整渲染。重新导出生成新资源目录；更新已有场景引用的 Prefab 时，应在原键处更新该 J3O。
- 本机真实验收：Learn2022s 的 TestScene1.unity 和 Point.prefab、Vergo_android 的 Block.prefab；实际 Point 由两个链接实例复用，共享资源更新后，两者保留独立 X 覆盖并继承新的 Y。Block 重开保留 9 个脚本绑定。LakeSideCabin、FPS Framework 和高性能体积雾包解包成功，修复了 FPS 包的元数据条目与 pathname 尾标。旧 LakeSideCabin 二进制 Prefab 按预期报告限制。
- 指定资源目录实测：LakeSideCabin 门、岩石、木墙三个 FBX 由 ufbx 转 J3O，独立 J3O+DDS 目录重载并验证压缩贴图。FPS Framework 的 Door Variant.prefab 通过源 FBX 和材质转换，重开含一个链接实例、240 三角形。JDK 25 生成菜单注册，运行时 --release 11 编译通过，生成的 DoorControl 经 javac 后验证两个实例各自的字段、对象引用、Fixed/Late 回调、临时移出及销毁。完整 Gradle 导出受本机守护进程/构建锁及 Groovy worker 0xC0000005 阻塞，未安装或重打 SDK。
- 高性能体积雾实验用实际 Tzar/VerticalFog 和 Simple Fog.mat，手工映射着色器逻辑、自动读取材质数值，产出 SimpleFog.j3md、SimpleFog.j3m 和 GLSL。RTX 5080 / OpenGL 4.3 测到近深度黑像素与远深度亮像素 0 → 208。实验以显式提供的场景深度验证交界淡化。Advanced Fog、自动 FrameGraph 深度接入、Unity 雾/VR 变体和通用 ShaderLab/Shader Graph 翻译仍待做。临时资产和日志在引擎 build/unity-runtime-check。

## 2026-11-23 Unity 导入插件分阶段计划（V1 已交付，扩展项见上方）

目前可恢复标准 `.unitypackage`，并将部分文本 `.unity` / `.prefab` 转成 J3O 快照。计划优先建立 MonoBehaviour 对应的 Java 运行契约，再生成脚本子类，最后实现独立 Prefab J3O 和场景引用复用。

### 已有基础与待补验收

- [x] SDK 使用 ufbx JNI 直接导入 FBX，输出 J3O 和外置 DDS。复用这条通路；分离式 glTF 从 Unity 导入计划移除。
- [ ] 在 Unity 导入场景验收 `.meta` / `.mat` 引用、单位和轴向、层级和枢轴、材质槽及蒙皮和动画，避免 FBX 转换与场景组装重复翻轴。
- [ ] 验收 Unity 导入复用现有 DDS 流程后，贴图外置、DDS 资产键、次级 UV、贴图变换、独立 sampler、透明度、色彩空间及失败保留旧产物符合预期。用仅含产物的资产目录和新 AssetManager 重载。这是 Unity 路径的整合与验收，已有 FBX 转 DDS 能力直接复用。

### 1. 优先实现 MonoBehaviour 对应的 Java Control 基类

- [ ] 新增继承 `AbstractControl` 的 `UnityBehaviourControl`，沿用 JME Control API 和序列化契约。明确 `Awake`、`OnEnable`、`Start`、`Update`、`LateUpdate`、`FixedUpdate`、`OnDisable`、`OnDestroy` 的签名和调度顺序。Unity 消息由调度器调用，对应 Java 中可覆写的回调。
- [ ] 区分组件 enabled、对象 activeSelf 和父级激活状态。先恢复字段与引用，再启动生命周期。晚更新和物理固定步独立调度，区分暂时移出场景和销毁。加载、克隆和默认 SDK 编辑预览保持被动，游戏运行时激活。
- [ ] 先用手写 DoorControl 验证两份 J3O 对象各自引用门板、保存不同速度、独立触发和销毁，测试保存重载以及旧 J3O 兼容。

### 2. 导入时生成 Java Control 子类

- [ ] SDK 默认将生成的 Control 子类写入游戏工程 Java 源码根目录下的 `<项目包路径>/controls/`。例如 `src/main/java/mygame/controls/DoorControl.java` 对应 `package mygame.controls;`。沿用工程实际配置的源码根目录，使生成类参与游戏编译；记录已生成文件，重导保护手写源码。
- [ ] 按 `m_Script` GUID 和 `.cs.meta` 定位 C#，用语法树与类型分析生成 Java。每种脚本生成一个可编译的子类，每个组件实例的字段与引用由 J3O 单独保存。记录生成来源与目标目录，重导保护手写扩展。
- [ ] 首批支持字段、基础控制流、Transform、Time、组件查询和简单交互。缺源码或遇到超出支持范围的语法/API 时，保留序列化字段与引用并报告具体位置，SDK 仍可查看资产。输入、碰撞、动画、协程后续逐项评估。
- [ ] 用最小文本场景验证 `.cs` 自动生成、项目编译、J3O 重载与生命周期执行。复用现有文本 YAML 解析，留出 GUID/fileID 引用解析接口供 Prefab 复用。

### 3. Prefab 独立保存与场景复用

- [ ] 先从文本 `Door.prefab` 生成独立 `Door.j3o`，建立稳定的 GUID/fileID 与节点、组件 ID 映射。场景 J3O 保存资源键和每个实例的变换、材质及受支持的组件字段覆盖，评估以 AssetLinkNode 为底层。
- [ ] 实例化时先建立实例内 ID 表，应用覆盖、修复同实例对象引用，再启动 Control。验收两个门共享一份资源、覆盖互不影响，更新 Prefab 重载后仍保留各自覆盖。记录缺失资源的来源和目标。
- [ ] 再扩展嵌套 Prefab、变体、stripped 对象、跨实例引用和重导稳定性。Unity 5.1.1f1 二进制资源的解析或重序列化路径单独评估。

## 2026-11-21 In-process texture codecs

- The Texture Tools module loads an installed JNI library for BC1–BC5, BC7 and ASTC. Java handles image input, mipmaps and DDS/ASTC/KTX1 containers. Encode, preview and mip replacement use no encoder subprocess in this mode. The native timeout is checked when control returns, not enforced by killing a child process.
- The Windows x64 build links Compressonator 4.6.0 and astcenc 5.7.1 and has no runtime source download or extraction. The build script caches and verifies source archives, compiles the library and stages the platform ZIP, including upstream notices. Gradle can collect matching platform ZIPs from an artifact directory; generated binaries remain outside source control. Use `-J-Djme.sdk.texture.backend=jni` to fail if the library is absent. The default uses CLI only on a host without a JNI build, or when selected explicitly.
- Windows x64 compilation passed with VS 2022/MSVC 14.44 and CMake/Ninja. Gradle's offline `prepareTextureTools` imported the platform ZIP. The JDK 25 smoke passed with only the JNI DLL available, and again using the isolated Ant-built module and cluster. It covered all six BC formats and ASTC, mip previews/replacement, sRGB metadata, odd dimensions, channel order, timeout output retention and strict missing-library behavior. Linux/macOS/ARM builds, the full SDK installer and visible editor UI were not tested. Source bases SDK 576ecbe6 and engine db8ab1149; this change adds no engine dependency.

## 2026-11-21 Select newly added scene objects

- Successful scene creation or insertion selects the new object in Scene Explorer and publishes the selection to Scene Composer. This covers right-click creation, the Spawn palette, model drops/imports and Scene Explorer drops. Undo/redo keep their existing refresh path. Selection uses object identity after the parent refreshes on the EDT and ignores parents outside the active scene.
- Targeted JDK 25 compilation and an isolated Swing/NetBeans smoke check passed. The check covered a new object with a duplicate name under a nested parent, a new light, and a delayed selection from a replaced scene. Full SDK build/deployment and visible native drag-and-drop verification remain pending.

## 2026-11-21 Game native cache repair helper

- repair-native-cache.bat preserves an existing ordinary C:\JmeNativeCache directory as a dated backup, then calls setup-native-cache.bat to create the private replacement. Run elevated as the game user; the game itself can run normally with its existing VM option. Check mode is read-only.
- Check mode confirmed the current directory still inherits permissions, and invalid arguments were rejected. The elevated repair was not run. The game JVM failed cache validation; the SDK launch method alone does not establish the cause.

## 2026-11-21 Start and editor collision transforms

- Spawn / Spatial and Scene Explorer / Add Spatial expose Start. Priority ID persists in J3O. The tool-only gizmo uses a position cube, cyan forward +Z and green up +Y arrows at screen-relative size. Move/rotate the underlying node using the standard tools. SDK editing does not jump the camera; standard SimpleApplication uses the runtime Start service from the paired engine.
- Both creation menus share primitive collision creation. Box/quad and wire box use finite bounds, sphere variants use a spherical shape, line uses a thin oriented box, cylinder uses native static triangles, and Terrain uses the existing Minie mesh factory. All default to mass zero; the existing Physics panel can replace the shape. This remains the SDK's Minie asset format.
- Scene change notifications coalesce transform work before physics stepping and before save. Rigid bodies, ghosts and character controls follow scene edits, including ancestor edits and undo/redo. Native scaling restrictions use the largest axis when a shape requires uniform scale. Scaling clones shared shapes before editing. Active preview adds/removes new colliders on scene attach/detach. Collision selection meshes use native shape scale once.
- Targeted Java 25 SDK and Java 11 engine compilation passed. Isolated native Minie smoke passed primitive/terrain creation, transformed rigid bodies, capsule pose/scale, shared-shape isolation, preview registration/removal and re-attachment. Start J3O and camera selection also passed. No complete SDK build/deployment or visible viewport interaction test.

## 2026-11-21 SceneComposer Spawn palette

- Spawn exposes the existing Spatial and Light creation commands as draggable Swing buttons, including optional terrain, skybox and NavMesh commands when their modules are enabled. Existing configuration dialogs, scene dirty state, and undo/redo are reused. Drops target the editable scene root; scene switches cancel pending drops.
- The viewer queues one world-space ray on drop with HiDPI conversion and a camera-depth fallback on misses. Drag motion performs no collision checks. Hidden geometry is skipped. Spatial placement converts to parent-local space; positional lights and reflection captures use the world point. Skyboxes, NavMesh and global lights retain their placement rules. Targeted compilation and a headless check passed for nested drag buttons, transfer data, nearest visible hit, hidden hit exclusion, and the miss fallback. Native drag/drop validation remains pending.

## 2026-11-21 Histogram and film naming

- Exposure and tone mapping use descriptive UI, API, shader, and example names. The original serialized enum values and editor keys are migrated on load. New saves use the renamed settings. Targeted engine/SDK compilation, legacy J3O enum migration, and the Swing post-processing panel smoke test passed. Export the engine and rebuild the SDK together. No full build or deployment.

## 2026-11-21 GI bake settings and portable compiled SDK launcher

- `setup-native-cache.bat` is a Windows helper for native extraction failures caused by replaceable ancestors. Run it elevated as the game user to create a fresh `C:\JmeNativeCache` with a private ACL. It prints the VM option to add to the game project. Existing directories are left alone.
- The GI Probe Volume bake inspector saves all 15 bake-only controls as per-volume spatial user data in the scene J3O. Reopening restores saved values. Old scenes keep the same defaults. Editing the recipe marks the scene modified and keeps existing bake data. Multiple bounces with adaptive refinement are rejected before disabling the controls.
- run-sdk.bat resolves JDK 25 using the build script's existing override/config/discovery precedence and starts the local compiled suite. JDK resolution for this mode does not require an engine checkout. Existing local --check passed without building or launching. GI source/diff checks only; rebuilt SDK save/reopen verification remains pending.
- TestScene2 dark patches reported with Windows display HDR enabled, including with FSR2 and shader sRGB output disabled. Both output routes still present through the SDR Java2D AWT image. User confirmed SDK starts with -J-Dsun.java2d.d3d=false and the black patches persist. Added an opt-in main AWT preview comparison using -J-Djme.sdk.preview.repaint=true. It uses EDT repaint instead of BufferStrategy and the same 8-bit readback. Omit the option and restart to restore Accelerated mode. Source/diff checks only. Rebuilt SDK HDR-on comparison and a confirmed fix remain pending.

## 2026-11-20 compatible shader presentation / FSR publication revisions

- Engine implementation: 85039d25e10b7f5237cf39f084c0e62366483d1f on dev_fix_lightprobe_issue; SDK implementation: 6d2c12e1dcc5154e33f68fac118832cf4ab9052c on master. Documentation-only commits follow. Export/rebuild this pair together; validation limits below remain applicable. No full SDK deployment for publication.
- Generated SDK archives, extracted/exported libraries/templates and local build revision are excluded and retained locally. Render scale remains bounded to [.25,1]; the user has raised a separate .1-scale question, not modified in this publication.

## 2026-11-20 default presentation / FSR integration (local source)

- Supersedes the opt-in note below: shader sRGB output defaults On in the engine's LWJGL3 window/application AWT policy and SDK main AWT preview. Explicit stored preview Off remains respected; it is a preview override, not game window configuration. Raw offscreen/explicit targets remain linear. Requires the paired new engine; existing deployed binaries are unchanged.
- Post processing > Upscaling offers Off / FSR1 / FSR2, Render resolution scale (.25..1, default2/3), and Sharpness (default.2). Upscaling starts Off. Scene/depth/velocity scale internally; final output, tools and GUI stay native. FSR2 disables the active AA controls and bypasses engine TAA/FXAA without losing their saved choice/parameters; Off restores native scene dimensions and prior AA. FSR1 retains prior AA.
- FSR1 runs after AA/Tonemap; FSR2 before exposure/Bloom/Tonemap. GUI is composed before the final shader sRGB encode. The actual UpscalingPass and parameters serialize through WorldSettings FPP, including its explicitly selected float format. Standard SimpleApplication SceneServices restores them when the loaded scene is attached to rootNode; loadModel alone does not configure rendering. Custom/manual FPP precedence remains as documented by the engine. The window output default is AppSettings-based, independent of J3O's preview switch.
- This is the FP32 OpenGL4.3 FSR2 implementation using AMD kernels and GL-port references, not a TAA substitute. Optional render-size reactive/composition textures are available through the engine API; auto transparent-color difference capture is not integrated. Invalid motion gets a safe reactive adapter. See engine handoff for exact source provenance, modes/limits, native entry points and resource ownership. Other RHI/Vulkan/GTAO/frame-generation plans remain pending.
- Validation: changed SDK classes compiled independently; the post-processing panel smoke test passed for output defaults, old-scene Off default, FSR2 AA card bypass/restoration and scale controls. PostAntiAliasingSmoke passed POST_AA_SETTINGS_PASS for WorldSettings/J3O round-trip through FSR1/FSR2/Off, scale, sharpness and original AA parameters. Engine native 20-stage four-path test plus moving/disocclusion/alpha/GUI/finite-output checks and eight static-edge cases pass on RTX5060Ti. Native default window path at1x/4x MSAA, core48/effects1 targeted tests and existing TAA/postprocessing regressions pass.
- No full SDK build/export/deployment, actual visible editor runtime check, AMD/Intel/second-machine validation or performance claim. Source bases engine967c43bcc / SDKe18bf330 plus paired local edits; rebuild/export together. No commit/push or external asset edits. Existing generated archives/libraries/project version changes are preserved. New local evidence is in the engine build/fsr-sdk-{compile,panel,settings}.log and build/upscaling-*.log files.

## 2026-11-20 opt-in explicit shader sRGB preview output (local source)

- Post processing adds Shader sRGB output (preview), default Off. On uses an owned float linear composition buffer and a final shader sRGB encode into ordinary RGBA8 before AWT readback; Off restores the previous hardware-sRGB target. Texture decoding, exposure/Tonemap, TAA and GI parameters are unchanged. All main-panel overlays/transparent rendering precede encoding. This is SDR, not HDR display support or an FSR implementation.
- Selection follows scene editorOptions persistence/replay, and close restores Off. Only the main editor AWT panel is affected; thumbnails/material previews and standalone game window configuration are not changed. New engine SrgbPresentation/AwtPanel/FPP APIs are required. Source pair: engine967c43bcc + local edits, SDKe18bf330 + local edits. Export/rebuild together before use; no deployed binaries changed.
- Independent compilation of SceneApplication, EditorPostProcessing and EditorPostProcessingPanel passed. Extended the post-processing panel smoke test passed on Swing EDT. Engine offscreen native SrgbPresentation smoke passed numeric transfer, alpha, resize and AWT+FPP on/off/on checks. Full SDK/AWT visible interaction, two-machine comparison and performance are unverified; no full SDK build/deployment or push. See engine handoff and local build/srgb-* logs for details. Existing generated archives/libraries/project version modifications are preserved.

## 2026-11-20 global FPP anti-aliasing selector (source only)

- Replaced the FXAA checkbox with Off / FXAA / TAA selection. Only the selected method's parameters are shown; switching preserves values. TAA controls: current-frame weight, base-pass velocity, transparent velocity and alpha threshold. Uses the existing SDK message bundle.
- EditorPostProcessing creates a single-sample HDR chain with TAA first, before AO/fog/DOF/exposure/Bloom/tone mapping; FXAA remains after tone mapping. Mode selection enables exactly one or neither and resets TAA history. Legacy reference still uses fixed ToneMap+FXAA; modern selector is disabled and retained while comparing legacy.
- WorldSettings stores the actual filter chain plus editor options through the existing scene-save flow. Old FXAA flags migrate to Off/FXAA; explicit new AntiAliasing takes precedence regardless of map iteration order. Scene switching creates independent filters. Needs paired engine TemporalAAFilter and temporal renderer/shaders (engine baseline 5bdf1e4e8 plus current local TAA changes; SDK baseline 7e32d6a5 plus these changes).
- Validation: source/diff review only. First isolated javac attempt failed because its classpath lacked NetBeans LookupProvider. A retry with dependencies was rejected by automatic approval review as conflicting with the user's no-SDK-build instruction; no further compilation attempted. HistogramFilmPanelSmoke now covers card switching/legacy restoration; PostAntiAliasingSmoke covers filter exclusivity and WorldSettings parameter round-trip, but these new checks have NOT run. Native AWT/GL preview, scene switching, compilation and runtime save/reload remain unverified. No SDK build/deployment, commit or push.

## Pending: code comment style review

- User requested a future review of comments introduced in previous AI-assisted edits. Match the surrounding author style; explain purpose, non-obvious reasons and constraints concisely. Remove template-like narration and redundant commentary without losing API/lifecycle requirements. This is a backlog item, not a completed repository-wide rewrite. Apply this style to new edits now.

## 2026-11-19 compatible implementation revisions for GI/performance publication

- Engine implementation: 45b41e76afab9172c0932cf45518f7d8ac16587b on dev_fix_lightprobe_issue; SDK implementation: 89566b32 on master. Documentation-only commits follow this pair. Export this engine before rebuilding SDK; no full SDK deployment was performed.
- Focused engine publication tests passed 69/69. Expanded baseline failures and performance limits remain in the engine handoff. These implementation revisions supersede earlier working-tree pairing notes for this publication.

## 2026-11-19 GI opt-in and engine performance publication checkpoint
- Publish GiPreview/JmeGiProbeVolume integration for Curved receiver correction, default Off. Requires the paired engine changes; see the existing validation and unavailable TestScene3 limitations below.
- Paired engine also includes exact-declaration FrameGraph compilation reuse, material-watch/sort-ID CPU optimizations and zero-duration animation fixes. Graph declarations remain dynamic each frame. CPU microbenchmarks improve, but three controlled Sponza pairs fluctuate substantially; no stable whole-frame FPS gain claimed. See engine handoff for test failures reproduced on baseline and performance figures.
- No full SDK build/deployment in this publication. Generated ZIPs, exported engine/test-data libraries, extracted templates and local nbm.revision updates are retained locally and excluded from commits. Lemur/dual-GUI/Agent and neutral physics backend plans remain pending, not implemented. Compatible implementation revisions will follow in a documentation commit.
## 2026-11-19 compatible publication revisions
- Engine implementation: fbc68bd0d on dev_fix_lightprobe_issue; SDK implementation: dc5d1ec2 on master. Use this pair for WorldSettings, histogram and film post-processing and preceding sky composition changes. Documentation-only commits follow. Validation limits below remain applicable; no full SDK build for publication.

## 2026-11-19 publication checkpoint
- Publish current WorldSettings, editor lifecycle and histogram and film post-processing source changes together with the existing sky-composition commits. Validation and limitations are recorded below; no full SDK build or deployment for publication.
- SDK also includes binary Unity input diagnostics and conversion load-failure handling. Generated archives, extracted libraries/templates, crash logs and local build revision changes are excluded.
- User IDE startup used Android Studio Java 11 despite Gradle using JDK25; runtime selection needs JDK25. IDEA module tree recovered after Gradle synchronization; no IDE configuration was changed.

## 2026-11-19 GI sky bake mode selector
- BakeGiProbeVolumeAction exposes Separate sky visibility, default unchecked. Off requests total diffuse including sky; on preserves separated bounce/sky-visibility data. Choice is copied at bake start; changing the control alone never relabels existing data. Rebake and save scene/GI files to switch. Source usage and tooltip explain outside/disabled-GI fallback and independent sky reflections.
- Paired engine change defaults GiSceneBaker.Settings.separateSky=false and corrects total-mode bounce composition/sky-pixel intensity. Targeted SDK action javac passed via engine build/sdk-bounces-check.args. Engine native tests cover both formats, all four paths and Lighting/PBR; TestScene3 fixed-view outputs identical. Full NetBeans UI, SDK build/deployment/restart were not run.
- Sky intensity/exposure are not modified by this UI change. Original project scenes untouched; comparison candidates/logs remain under the engine build directory. Distance-field sky occlusion remains pending; this changes composition, not that feature. Preserve concurrent post-processing and WorldSettings work.

## 2026-11-19 histogram and film SDR exposure / Film / CombineLUTs (working tree)
- Added AutoExposureFilter.Mode.SceneHistogram with brightness limits (.03..2), configurable log histogram (-8..4), soft adjacent bins, 18% grey and linear/exponential transition (1.5 stops). In this mode Speed Up means brighter scene / lower multiplier; Legacy retains old direction and multiplier EV bounds. Portable 32x32 metering differs from UE compute histogram; no EV100 camera, pre-exposure or metering mask.
- ColorGradingFilter now uses the viewport FrameGraph. Neutral/Filmic retain their prior equations; Curve.FilmLut adds AP1/D60 film response with .88/.55/.26/0/.04 controls, glow/red shaping, blue correction, bright saturated gamut expansion, Bradford white balance, grading gamma/offset and tonal gains. CombineLUTs generates a 32^3 log-input atlas only when parameters change; ApplyColorLUT samples it into linear SDR, alpha preserved and framebuffer encodes sRGB once. LUT GPU state is never serialized and is freed on cleanup.
- Optional external N*N by N LUT (16/32/64) via setColorLut: raw Linear texture data whose RGB values represent sRGB display colors; blends during LUT generation. SDK exposes procedural controls, not an external-LUT file picker. Tint is approximate; full per-range saturation/contrast/gamma/offset vectors and HDR/PQ output are absent. This is histogram and film SDR, NOT pixel-identical UE or full ACES output-transform parity.
- SDK Exposure adds scene histogram toggle, brightness/log ranges/percentiles/transition; ToneMap adds Film / combined LUT toggle/curve/white balance/gamut controls; Combine LUTs section adds gamma/offset and tonal gains. All numeric settings round-trip through existing WorldSettings editor options. Old scenes default to old modes; explicitly enable HistogramExposure and FilmLutTonemap to opt in. Inapplicable controls are disabled. No full SDK build/deployment/restart or push.
- Validation: targeted JDK25 filter/example and SDK class compilation passed. Native RTX5080 GL4.3 legacy CINEMATIC_POST_PASS; the histogram and film example GPU smoke test passed for 1x and 4x MSAA, with exposure direction, grey/black/HDR, alpha, LUT insertion/removal, FPP detach/re-attach and serialization. Final 1x adds saturated RGB checks. No side-by-side same-scene UE image comparison or measured performance claim. Initial command processes intermittently crashed 0xC0000005 and were retried.
- Runnable example: jme3test.post.TestHistogramFilmPostProcessing, --verify for offscreen numeric checks; -DhistogramFilm.samples=4 for MSAA. Non-verify demo varies HDR background luminance. SDK tools/tests/the post-processing panel smoke test passed on EDT (independent headless Swing test, -Xint retry); checks legacy/new control enablement and resource lookup, not full NetBeans integration.
- Source pair: engine base a0d07893a + this working tree; SDK base d8a6ff1f + working tree. Preserve concurrent GI/SkyLight/Unity edits and earlier WorldSettings work; not part of this feature validation. TAA and Lemur/dual-GUI/Agent backlogs remain separate pending work.

## 2026-11-18 scene-owned FPP and editor lifecycle (working tree, not deployed)
- Paired bases: engine a0d07893a, SDK d8a6ff1f. New WorldSettings control snapshots serialized FPP configuration and editor options; no GPU histories are serialized. SimpleApplication SceneServicesState uses cached discovery, highest priority (ties traversal order), one main viewport chain, manual FPP precedence, and releases on disable/detach/cleanup. Loading alone has no viewport side effects: attach the loaded J3O to rootNode. Filter classes/assets must ship with game.
- SDK explicit global post-processing edits snapshot configuration into active root WorldSettings and mark scene dirty; normal J3O save retains it. Scene switch rebuilds preview defaults/settings and independent histories. Exposure bounds replay independent of option insertion order. Old scenes retain default preview unless edited. SDK currently reconstructs its known editor chain from options; arbitrary externally authored filter chains are not editable through this panel.
- Preview environment changes now use scene-owner checks on render queue, clear on scene close, and reset sky/camera buttons. Thumbnail probe cache is separate. Removed asynchronous preview sky/probe completion races.
- Visualize adds independent ReflectionProbe/Directional/Point/Spot gizmo switches (session scope, default visible). Hidden markers detach from tool tree/picking without disabling actual lights. Marker iteration only when visibility mask changes; new markers apply current mask.
- DPI mitigation initializes AWT toolkit/display transform before native renderer startup and logs transform; no fixed scale override. Intermittent Windows startup behavior still needs actual repeated SDK launch verification.
- Validation: JDK25 targeted compilation of 4 engine classes, example and 5 changed SDK classes passed (no full SDK build). TestWorldSettings --smoke passes WORLD_SETTINGS_ROUND_TRIP_LIFECYCLE_PASS: binary round trip, independent filters/clones, unchanged-config reuse, disable, manual precedence, detach. Native --verify attempted but blocked before rendering by native extraction directory safety rejection; one normal JVM attempt also exited 0xC0000005. No native visual success claimed. No SDK replacement/restart, no commit/push. Preserve unrelated generated archives/project.properties.
- Performance investigation paused at user request to resume features. Two JFR recordings under SDK build/ show AWT transform/readback and FrameGraph compile hotspots; second contained active GI baking confirmed intentional by user, not evidence of leak. SDK log confirms RTX5080. FPP off changed little; cap120 failure not established. Need idle no-bake controlled capture if resuming.

## 2026-11-18 paired source revisions

- Engine: `caa5af33978f9818516485d86134aa49a6db5461` on `dev_fix_lightprobe_issue`.
- SDK: `42ef57e85ca789daaf92625f7dd07de07889f2f0` on `master`.
- Use this source pair for the changes below; documentation-only commits may follow. Full SDK integration/build verification is still pending, as documented below.

## 2026-11-18 fork publication checkpoint

- Publish current SDK source changes: Unity importer, material graph interaction and comment deletion fix, texture import/editor changes, asset-browser folder rename, GI inspector layout and exposure integration. Historical uncommitted labels below describe earlier checkpoints.
- Preserve the validation distinctions below: targeted compilation/smoke checks for Unity, graph zoom, comment deletion and exposure are recorded; the complete SDK and the other pending UI/native scenarios have not been validated for this publication. No full SDK build was run.
- Generated engine JARs, extracted templates/test assets, crash/build logs and regenerated deployment archives remain local and are excluded. Exact paired implementation revisions follow in a documentation-only commit.
- Sponza marked-view single-bounce rebake was accepted visually by the user; baking quality comparisons are left to the user. Do not claim all dark regions or TestScene3 visuals validated.

## 2026-11-18 材质备注删除保护（工作区修改，未提交）

- ShaderNodeDiagram.selectComment 不再自动把框内节点加入 selectedItems，普通点击备注会清除其他选集。Delete 使用显式选集，因此单选备注只删除备注；Ctrl/Shift 手动多选节点仍保留原多选语义。
- ShaderCommentPanel 将框内未显式选中的节点起始位置单独记录，拖动时按备注实际位移移动，释放时保存节点坐标及排序通知；缩放备注框不移动节点。包含关系不再等同删除关系。
- JDK 25 独立编译通过。tools/tests/MaterialCommentSmoke.java 的 EDT 鼠标/键盘回归输出 MATERIAL_COMMENT_DELETE_DRAG_PASS，退出码 0：单选、拖动、坐标保存、Delete 后节点仍在。测试只绕过删除确认弹窗，没有运行原生预览或完整 SDK。未提交或推送。

## 2026-11-18 Unity importer 全模块复查与材质编辑器检查（工作区修改，未提交）

- Unity 插件此前没有经过完整模块编译：除上一轮重复资源键外，UnityMaterialReader 将 loadAsset(String) 的 Object 返回为 Material；改用 loadMaterial。原 smoke 对 Spatial 调用 Node.getChild 的两处编译错误也已修复。
- 通读全部 9 个生产 Java 文件、测试及模块配置。修正 .meta 数字键被强制转为 String 的问题、禁用 Renderer 仍生成网格、循环父子关系、没有 Unity YAML 文档却返回空场景、并发共享 YAML Load；内置 Cylinder/Capsule 轴向和 Plane/Quad 中心修正。
- JDK 25 全插件源码和测试含注解处理独立编译通过。扩展 UnitySceneImporterSmoke：真实材质/Prefab 覆盖、J3O 保存重载、两种数字网格 ID 表、已有 J3M、原点/轴向、禁用 Renderer、循环层级、非法场景；运行输出 UNITY_SCENE_IMPORTER_SMOKE_PASS。独立 NetBeans 运行需 java.net add-opens 和临时 netbeans.user；测试断言结束后 NetBeans 后台线程不退出，手工结束测试进程。命令进程仍偶发 0xC0000005；未修改全局 JVM 参数。
- 材质编辑器全部 Java 源码与共享节点组件独立 javac 编译通过（不运行注解处理）；未执行完整 SDK 构建或 UI/原生预览验收。新备注的撤销未接入，且仅改备注时元数据保存依赖 J3MD 文件变更事件，仍需后续解决独立保存流程。复杂 Unity 嵌套 Prefab/stripped 父引用、完整骨骼重映射、真实项目渲染不在本次通过的用例范围。

## 2026-11-18 Unity importer 注册编译修复（工作区修改，未提交）

- SDK daemon 日志确认 `UnitySceneDataObject` 的实际错误为 `Key LBL_UNITY_LOADER is a duplicate of one from Bundle.properties`。删除重复的 `@Messages` 注解及 import，保留 Bundle.properties 的资源键和现有显示名称引用。
- JDK 25 单文件编译启用完整注解处理（`-proc:full`）通过，输出到 build/unity-registration-check；生成的 NetBeans layer 保留 Unity scene/prefab MIME、DataObject 和动作注册。未构建或启动完整 SDK，未提交或推送。
- 首次普通 javac 进程以 Windows 0xC0000005 退出；仅此次验证增加 `-J-Xint` 重试成功，仍有一个无关注解处理器 source 版本警告。未修改全局 JVM/构建参数；进程偶发崩溃原因仍未确定。

## 2026-11-18 Shader Node 缩放层编译修复（工作区修改，未提交）

- 从 Gradle daemon 编译日志确认 3 个错误均在 `DiagramZoomLayer`：继承 final `JLayer`、玻璃面板不是要求的 `JPanel`、`LayerUI.paint` 覆盖签名错误。旧动画 API 的 deprecation 警告不是此次失败原因。
- 改为 `JPanel` 包装 `JLayer<Diagram>`，使用透明 `JPanel` 接收缩放后的鼠标事件；修正绘制覆盖签名并按缩放比例布局内部 Diagram，保留现有 getView 调用方式。
- 使用本机 JDK 25 对 core/editor/nodes 全部源码进行独立 javac 编译通过。新增 `tools/tests/DiagramZoomSmoke.java`，无窗口 Swing EDT 测试通过 `DIAGRAM_ZOOM_COMPOSITION_PAINT_INPUT_PASS`：2 倍绘制、逆变换鼠标坐标、恢复 1 倍事件处理。输出仅在 build/diagram-zoom-check。
- 未执行完整 SDK 构建、部署或启动；实际 NetBeans 编辑器交互仍待用户重建后验证。现有 SDK 缓存类为 Java 25 class version 69，不能使用 JDK 21 编译器读取。未更改全局 JDK 或引擎源码，也未提交或推送。

## 2026-11-17 材质定义 Shader Node 编辑器完善（工作区修改，未提交）

- 标准 `position`/`color` 输出总线在加载每个 Technique 时显式补齐并去重，不再依赖残留连接。修正底部输出总线的画布宽高、默认元数据回退和标题字体，保留黄/蓝总线及预览交互。
- 端口跟踪全部连接，删除单条扇出连接不会把仍有连接的端口变灰；断线清理选集、临时拖拽状态和旧曲线区域。非法连接仅在鼠标释放时弹出一次英文或简体中文警告。
- 紧密节点使用稳定 S 曲线，反向连接使用底部动态通道；修正曲线命中区域及删除节点时重复移除连接的问题。
- 支持 Shift+滚轮以光标为锚点缩放（25%–300%），普通滚轮仍滚动。缩放层通过玻璃面板反变换并重新分派事件，保证节点、端口和框选命中；拖拽连接时独立更新悬停端口。
- 空白拖拽框选、Ctrl/Shift 多选和整组移动可用，移动后保存全部节点坐标及空间顺序。框选后按 C 创建备注框，双击编辑，拖动备注框移动完全包含的整组节点，右下角仅调整框大小。备注以独立 `.properties` 元数据按 Technique 保存，不改变 J3MD；文本输入时 C 不触发备注。
- 修正 Shader 页工具栏对齐和源码分割比例，`.java`/`.form` 已同步。切换 Technique 清理输出总线预览，关闭编辑器清理背景预览。
- 未获构建授权，未编译或启动 SDK。两轮只读静态复查发现的问题已修复，IDE 诊断无错误。仍需实际 SDK 验证缩放后连线、框选/C、备注和输出条保存重开及多语言弹窗。

## 2026-11-17 GI inspector horizontal growth fix
- Root cause: ModelDetailTopComponent wrapped the GI root in a default JScrollPane. The ordinary root JPanel requested 360px, so the nested InspectorColumns width tracking never reached the viewport. Narrow docks/vertical scrollbars plus asynchronous grid/status relayout could produce horizontal scrolling and left-clipped labels.
- Added InspectorColumns.WidthTrackedPanel: standalone dialogs still pack at 360px, while direct scroll views request zero preferred viewport width and always track actual viewport width. Long content affects height only. BakeGiProbeVolumeAction uses it; the GI Properties host now explicitly disables horizontal scrolling, uses vertical-as-needed scrolling and has zero minimum size/border.
- SdkEditorSmoke adds SDK_GI_INSPECTOR_WIDTH_PASS with repeated 240/180/260px resizes, long changing grid/diagnostic text and vertical overflow, asserting exact root/field viewport widths and no horizontal scrollbar.
- Validation: read-only host-chain review and IDE diagnostics clean. No build/compile/smoke/SDK run per user preference; actual NetBeans dock timing and visuals require rebuild/restart verification. Not committed or pushed.

## 2026-11-17 GLB/glTF embedded texture extraction and DDS
- Source-model conversion now passes the actual FileObject into ModelTexturePreparation. Root-level glTF imageN.png/jpg/jpeg keys are normalized from loaded pixels into `modelName.textures/imageN-fullSHA256.png`; this handles bufferView/data-URI images and prevents an unrelated root image0.png from capturing the J3O reference. Other external paths are unchanged; an ambiguous external root imageN URI is also safely normalized from its own pixels.
- Stable TextureKeys retain mip/anisotropy/type hints and use flipY=false because extracted PNG rows already match decoded pixels. Equal content reuses the PNG/DDS; changed content gets a new hash and preserves old bytes. Writes use temporary files/no-overwrite moves and asset-root checks. J3O stores the stable logical key, and existing GeneratedTextures creates BC3/full-mip DDS beside the extracted source.
- Supported extraction is non-compressed 8-bit luminance, luminance-alpha, RGB and RGBA. Compressed, missing-pixel, 16-bit, WebP/KTX2 and other unsupported cases retain their original key with warnings; no DDS success is claimed. Extraction/compression I/O failures abort before opening J3O output. Ordinary J3O saves and engine GltfLoader are unchanged.
- ModelTextureMappingSmoke now covers root-name collisions, orientation/key flags, reuse/non-overwrite, per-model isolation, gray-alpha channels and a real generated minimal GLB through GltfLoader/Stb -> extraction -> DDS -> J3O reload. These tests are written, NOT run.
- Validation: two read-only review passes; the root imageN collision found by review was fixed. IDE diagnostics clean. No build/compile/smoke/SDK run per the user's standing preference, so native encoding, actual GLB/J3O round trips, visible orientation and real-world assets remain unverified. Not committed or pushed.

## 2026-11-17 texture editor PNG/JPG/TGA/HDR viewing
- JmeTextureDataObject now registers hdr/HDR and always supplies OpenTexture; the malformed Loaders/image/image/x-jmetexture action path was corrected and unrelated text/plain registration removed.
- IOModule now closes ImageIO streams, rejects null/corrupt images with IOException, reads TGA through a closeable MemoryCacheImageInputStream, and decodes HDR with StbImageLoader without texture-coordinate flipping. core.baselibs/core.libraries dependencies were added for Stb.
- HdrImageConverter supports half-float RGB/RGBA/luminance images with 0 EV exposure, Reinhard tone mapping and linear-to-sRGB display conversion. HDR is explicitly read-only and cannot overwrite its source through IOModule.
- File decoding runs on RequestProcessor with EDT UI updates. Loading/failure states disable editing; both TopComponent constructors share full component/Lookup initialization. PNG/JPG/TGA retain editing, while HDR disables filters/transforms/crop/save and shows the tone-mapping mode.
- Added TextureEditorSmoke for PNG/JPG/TGA round trips, corrupt files, a real Radiance HDR decoded through Stb, half-float tone mapping and HDR write-back rejection. Static review findings (DataObject import, empty constructor initialization and loading-time null editing) were fixed.
- Validation: IDE diagnostics clean. No build/compile/smoke/SDK run per the user's standing no-build preference, so native HDR decoding, actual file opening, Swing state and visual output remain unverified. Not committed or pushed.

## 2026-11-17 independent Unity scene/prefab importer
- Added suite module `jme3-unity-scene` (`com.jme3.gde.unityscene`). No existing module business code was changed; only the suite module list was extended. The module depends on core/engine public APIs and NetBeans SnakeYAML Engine, never the reverse.
- AssetManagerConfigurator registers `.unity`/`.prefab`; the DataObject reuses core Open Model and Convert Model actions. Users copy Unity assets with `.meta` sidecars into the JME asset root, preview the YAML scene, then save a J3O snapshot with Convert Model.
- Implemented YAML documents, GUID indexing, old/new material property layouts, imported mesh fileID names, GameObject/Transform hierarchy, built-in meshes, external model reuse with baked ancestor transforms, Standard/URP Lit/Legacy/Unlit materials, alpha cutout/blending, basic lights and prefab instances with grouped transform/name/activity/material overrides. Coordinate conversion is `(x,y,-z)` and `(-x,-y,z,w)`.
- Explicit limits: no C# behaviour conversion, terrain/UI/physics/baked lighting/arbitrary component overrides, packed metallic-smoothness map conversion or Unity-identical rendering. Missing references produce `[Unity import]` warnings and a fallback/skip, not silent success. Cameras are metadata only.
- Added headless `UnitySceneImporterSmoke` for real YAML-to-scene conversion and J3O round trip, including PBR, prefab quaternion/material overrides and alpha blending. Two read-only review passes were performed and their concrete findings fixed.
- Validation: IDE diagnostics clean. No build/compile/smoke/SDK run per the user's standing no-build preference; preview, real-world Unity compatibility and rendering remain unverified. The generic same-version build-impl was included after diff confirmed only its project name differed; NetBeans may generate genfiles.properties later. A final git diff --check attempt hit the known 0xC0000005 shell crash and is not recorded as passed. Not committed or pushed.

## 2026-11-17 manual preview exposure
- Main scene EditorPostProcessing now owns ExposureFilter after DOF and before scene Bloom/ToneMap; default 0 EV preserves brightness. Post processing > Exposure > Compensation (EV), range -16..16, step .25. Reset to 0 restores brightness. Existing render-thread enqueue, Global HDR/FPP, diagnostic-view, unsupported-HDR and scene-owned-FPP bypass rules apply. Does not change J3O/GI capture or automatically add the chain to animation previews.
- Engine ExposureFilter and shader/resources required, based on engine 25d2b714d / SDK a116cf8d plus these local changes. Targeted javac of panel/processor/helpers passed (build/exposure-sdk-compile.log); engine serialization and real ANGLE GPU HDR/alpha/bypass checks passed. Additional desktop-MSAA run blocked by host JVM/toolchain failures, not claimed passed. No running SDK UI validation, SDK build/deployment or push. Full color pipeline and automatic exposure remain future work.

## 2026-11-17 asset folder rename with generated DDS guard
- Asset Browser tree/grid folder context menu now offers Rename folder. Tree right-click targets the right-clicked folder; grid right-click targets a single selected folder. The asset root is excluded.
- Rename validates a single name, rejects existing names, runs on the background RequestProcessor via FileObject.rename, and updates the current browse path when it is inside the renamed folder before rescanning.
- GeneratedTextures.isGeneratedOutputDirectory(Path) detects a folder that directly holds registered DDS outputs from the ownership manifest, without relying on the "dds" name. Rename is disabled with an explanatory tooltip for such folders, and fail-closed if the registry cannot be read. The NetBeans masterfs move/rename interceptor still keeps the registry consistent for allowed moves.
- jme3-assetbrowser now has a compile dependency on com.jme3.gde.texturetools; Bundle strings and a GeneratedTexturesSmoke assertion were added.
- Validation: IDE diagnostics clean; no build/compile/smoke run/SDK restart per the user's standing no-build preference, so visible behavior and reference integrity after rename remain unverified. Rebuild/restart SDK and test ordinary folder rename, the dds disable message, and J3O/texture resolution. Not committed or pushed.

## 2026-11-17 paired implementation revisions
- Engine implementation: `6f31fb125635c32e85184576f514dbf353aff27b` on `dev_fix_lightprobe_issue`.
- SDK implementation: `029771dd08dc37e05ecc88ee012d2e7a9fdf8404` on `master` (also includes the preceding offline texture-tool archive commit).
- These paired revisions include the rendering/performance, project asset lookup and Nifty changes described below, plus all three agents' context Markdown files across the repositories. Documentation-only commits follow these implementation revisions. User reported normal SDK behavior before handoff; this commit/push task did not build SDK.

## 2026-11-17 user verification and fork handoff
- User reports the SDK/model preview and performance are now normal after local rebuilding/testing. This is user verification; no new SDK build was run during the commit/push task.
- Include all pending source fixes and other agents' code_buddy_agents*.md context files. Keep workstation proxy settings and generated engine exports/templates/packaging outputs local. The updated versioned Nifty editor dependency is part of its source integration fix.
- Earlier entries describing uncommitted changes or unverified Sponza behavior are historical checkpoints; this entry records the subsequent user result. Remaining unrelated roadmap and RenderDoc replay/shutdown caveats are not claimed resolved.

## 2026-11-17 GI preview repeated GPUScene rebuild fix in engine
- Sponza slowdown was sampled in the running SDK: no renderdoc.dll loaded, SDK dedicated GPU-memory counter around 14 GiB, render thread repeatedly allocating/uploading GPUScene buffers. GiPreview frame-scoped bind/restore advances material revisions even when next-frame draw values are identical.
- Engine GpuScenePipeline now compares effective parameter snapshots on revision changes before structural invalidation. Keep GiPreview bind/restore: original materials must remain clean for save/undo. Do not replace this with persistent edits to saved materials.
- Engine unit/eligibility regression passed 11 tests. Native offscreen Tank test on RTX 5060 Ti passed 240 frames: builds stay 1 through repeated bindings, actual material edit raises to 2 and then stabilizes. No full Sponza FPS/VRAM soak test or SDK deployment yet. Export the rebuilt engine and rebuild/restart SDK before verifying. See engine DEV_HANDOFF for commands/logs. No commit/push.

## 2026-11-17 project Sponza shadowed by SDK testdata resource
- Root cause reproduced: SDK classpath jme3-testdata.jar contains Models/Sponza/Sponza.j3o. Default ClasspathLocator preceded project files. It loads a 9,539,478-byte single-geometry Unshaded model with no texture bindings/bakes instead of TestGame assets' 57,372,472-byte model (103 PBR geometries, 307 texture bindings, SdfVolume and SurfaceBakeData). Direct glTF works because no same-key source exists in the dependency.
- ProjectAssetManager now registers the primary folder before configurators, moves default ClasspathLocator behind project file locators, and does the same for standalone files. Engine resources remain classpath fallbacks. No game asset was modified or rebaked.
- Targeted compilation passed. Isolated lookup regression passed for standalone and project constructors (project-service updateClassLoader disabled only in test), verifies disk file size plus engine material fallback. Added tools/tests/ProjectAssetPrioritySmoke.java; run with SDK/NetBeans JARs plus testdata.jar and the asset directory argument. No full SDK build/deployment or native preview verification; rebuild SDK and reopen model. Physics deserialization not validated by this lookup test.
- Compatible source baseline: engine 2bba6193b, SDK a0ff9c98 plus existing local changes. Not committed/pushed.

## 2026-11-17 versioned texture encoder archives for offline builds
- All seven official archives were already present in build/texture-tool-downloads. Their published SHA-256 digests matched; copied the 106881664-byte set into versioned third-party/texture-tools.
- prepareTextureTools no longer downloads. It verifies and unpacks those repository archives, with URLs retained only as provenance. Extracted module resources remain ignored; buildSdk and both texture verification scripts use the same task. readme now documents clean/offline behavior.
- Validation passed: gradlew prepareTextureTools --offline --rerun-tasks with the actual jmonkeyengine sdk-engine-repository completed in 4s and checked all seven executable layouts. An initial direct invocation without localEngineRepository failed during configuration because the default sibling JMESources export was absent; unrelated to texture archives. No full SDK build or model conversion run. No push.

## 2026-11-17 RenderDoc icon and FrameGraph capture groups
- RenderDoc Options no longer reuses opengl-48.gif. Added the official RenderDoc 48px icon derived from qrenderdoc/Resources/icon.ico plus MIT license/source notice. The camera capture toolbar icon is unchanged.
- Missing capture groups were not caused by SDK in-process injection bypassing FrameGraph. Engine FrameGraph.execute already wraps executed passes with renderer push/popDebugGroup, but GLRenderer suppresses them unless GraphicsDebug=true and Caps.GLDebug exists. SDK SceneApplication previously never enabled GraphicsDebug.
- SceneApplication now enables GraphicsDebug before preview context creation only when RenderDocSupport is loaded, enabled and valid; ordinary previews keep it off. RenderDocSmoke now checks the Options icon resource and enables GraphicsDebug for its native capture so replay can be inspected for ViewPort/Pass groups.
- Official icon download/conversion, image inspection, git diff --check and IDE diagnostics completed. No SDK build/compilation/restart, native capture or RenderDoc replay inspection was run. Rebuild core/SDK, restart, capture again and inspect actual Event Browser groups. Engine sources unchanged; no commit/push.

## 2026-11-17 model conversion missing texture tool resources
- Converting TestGame Models/Chair/SheenChair.gltf failed at TextureToolchain.installed because neither jme3-texture-tools/release nor installed build/cluster texture-tools resources existed. This is missing SDK tooling, not a damaged game model.
- Added Gradle prepareTextureTools to download the seven official Compressonator 4.6.0/astcenc 5.7.1 platform archives, verify their published SHA-256 digests, unpack the existing release/texture-tools layout and verify all expected executables. buildSdk now depends on it; cleanSdk removes the generated tools. Generated tools and download caches remain unversioned.
- Texture verification scripts prepare resources before direct Ant builds; readme documents the workflow. Missing-resource IOException now names prepareTextureTools and SDK rebuild. Conversion still aborts rather than silently skipping compression.
- Static source/diff inspection only. git diff --check and IDE diagnostics passed. No archives were downloaded or unpacked; no Gradle configuration/build, Java compilation, native encoding or live conversion was run. Package layout and end-to-end repair remain unverified. Close SDK, run build-and-run-sdk.bat, then retry conversion. TestGame assets were not changed. No commit/push.

## 2026-11-17 Sponza texture encoder native crash handling
- User conversion of Models/glTF/Sponza.gltf failed inside Compressonator with exit-1073741819 (0xC0000005), empty output. Read-only input audit encoded all69 referenced images successfully to ignored build/sponza-encoder-audit using BC3/full mip chains, matching GeneratedTextures. Installed and release encoder SHA256 both9E3B1EF89A57C85B194CF45A86D2C22013FB7A4BA0CF0AA487224E9FAA44AEBC. No deterministic bad texture reproduced; SDK-process environment/crash root cause remains unconfirmed. Original assets/J3O untouched.
- TextureToolchain now retries native access violations once for encoding as well as decoding, using typed exit codes and fresh per-attempt temporary files. No retries for other failures/timeouts/interruption; repeated failures keep original as suppressed exception. Error includes hex exit, executable, input/output, full argument list and explicit empty-output marker. This is bounded fault tolerance and diagnosis, not a proven native root-cause fix or silent compression fallback.
- Targeted compilation passed. Real BC1/BC3/BC5/BC7/ASTC encoding, four mip previews/replacement, truncated-input rejection passed. Broader TextureToolsSmoke stopped later at unrelated MIME routing because FileUtil returned null in minimal standalone runtime; do not claim full suite pass. New TextureFailureSmoke passed real invalid-input diagnostics and preservation plus timeout preservation. Transient-crash retry branch not deterministically forced. No module deployment/full SDK rebuild; rebuild and restart required.

## 2026-11-17 RenderDoc button retained in overflow toolbar
- User configured E:/RenderDoc/qrenderdoc.exe and Options correctly reported connected, but capture button was absent. SceneViewer's final OverflowToolbar.install removes all earlier children and repopulates explicit groups; RenderDoc was missing from those groups. installButton now returns its JButton and SceneViewer includes it in the first group alongside light/filter/sky toggles. Configuration/injection logic unchanged. Rebuild core and restart SDK to load source changes.
- Targeted compilation of RenderDoc classes and actual SceneViewer passed. tools/tests/RenderDocToolbarSmoke.java verifies hidden unconfigured state, capture ownership after actual OverflowToolbar regrouping, visible layout when available is simulated, and hidden-state ownership. Passed RENDERDOC_TOOLBAR_REGROUP_PASS (isolated broad-classpath run also logged NetBeans startup reflective-access warnings). No new GPU capture or full running-SDK UI acceptance for this adjustment. No live deployment.
- Separate reported Java editor right-click/Shift+F10 failure had no matching log exception; project-tree context menu worked. User subsequently confirmed both editor context menu and line numbers recovered together. Cause remains unconfirmed, possibly transient editor initialization; no production popup fix made. Temporary diagnostic test source removed; abandoned isolated launcher artifacts under ignored build/ only. Do not claim a proven menu root cause or repair.

## 2026-11-17 toolbar icon color correction
- User reported global toolbar icons looked disabled. EditorUiStyle.CompactIcon explicitly recolored every enabled icon to label-foreground grayscale; this was visual styling, not evidence of missing modules. Removed recoloring and raster cache; paint original icons each time through aspect-preserving16px Graphics2D scaling, retaining dynamic theme/state changes. Swing/FlatLaf still owns disabled presentation. Existing dropdown exclusions and compact spacing retained.
- Targeted javac passed. Source-only change: no running SDK restart or module replacement; rebuild and restart to see the correction. Actual toolbar/UI appearance after reload remains to verify. No engine API changes.

## 2026-11-17 direct compiled SDK launcher
- Added run-sdk.bat: invokes bundled nbexec64.exe directly, with the same branding, clusters, build/testuserdir profile, assertions and JVM access flags as the existing build/run workflow. No Gradle, Ant, engine export or compilation. Missing JDK/core/launcher/clusters fail with instructions. SDK_JAVA_HOME optionally overrides this machine's JDK25 path. Keep copied run.args.extra flags aligned with nbproject/project.properties when changing runtime JVM requirements.
- Usage: first build normally; afterwards double-click run-sdk.bat to reuse compiled artifacts and saved settings (including RenderDoc/module enablement). After source changes rebuild normally. run-sdk.bat --check validates required paths without launching; passed on this machine. No new live SDK was opened during this launcher-only change. Existing implementation revisions unchanged.

## 2026-11-17 RenderDoc duplicate dependency startup repair
- User startup log build/testuserdir/var/log/messages.log identified the exact failure: duplicate org.netbeans.libs.jna/2 dependency caused NetBeans InvalidException while parsing core, cascading into missing-core errors. Removed the duplicate project.xml declaration. Ant jme3-core netbeans rebuild passed in21s; packaged core JAR updated. Added tools/tests/ModuleDependencySmoke.java: verifies unique source dependencies and uses actual NetBeans Dependency.create on the built manifest; passed with exactly one JNA dependency. This catches what isolated javac missed.
- User selected Disable Modules in the warning dialog. Restored enabled=true for20 com-jme3 module overrides under build/testuserdir/config/Modules, only where installed cluster defaults enable the module. No remaining disabled overrides in that folder. Preserved all other profile content. Backups: build/module-enable-backup-20261117-024254. No user Java/SDK process was observed at restoration time. Restart SDK to load the repaired core and restored modules.
- Gradle full build attempt blocked by wrapper lock permissions; used bundled Ant successfully instead. This repairs module loading, not the separate RenderDoc shutdown issue below. Original engine/SDK compatibility remains unchanged.

## 2026-11-17 built-in RenderDoc capture integration
- Added core-integrated/default-enabled RenderDoc settings (Tools > Options > RenderDoc). Auto-inject defaults true; empty executable defaults inert. Enter saves both fields and asks Yes/No restart via NetBeans lifecycle; No retains settings for next launch. Browse, Apply and Cancel supported. Windows/WGL only; configure qrenderdoc.exe with adjacent renderdoc.dll. User installation verified E:/RenderDoc, version1.42. No machine path hardcoded into production preferences.
- Before SceneApplication graphics initialization, load native RenderDoc through platform JNA module (explicit dependency), negotiate API1.4.0 and retain its library. No late injection/unload. Toolbar Feather camera icon (MIT license included, Java2D adaptation) appears only for enabled, valid, successfully loaded current configuration. Capture explicitly brackets renderPreviewFrame on owning GL thread/current HGLRC, discards failed frames, prevents duplicate requests, saves to SDK userdir/renderdoc-captures, launches qrenderdoc.exe with the exact saved file asynchronously. Errors retain captures and report replay-launch.log. JVM keeps crash reporting ownership.
- Targeted compilation of all new classes plus Installer/SceneApplication/SceneViewerTopComponent passed against existing SDK cluster and engine classes. tools/verify-renderdoc.ps1 checks default/options/Cancel/Enter restart prompt (mock No), invalid paths/disabled availability, native API and actual PreviewPanelsContext AWT/OpenGL4.3 RTX5080 capture. Generated real211-217KB .rdc files and observed qrenderdoc.exe launch. Does NOT verify the complete running SDK UI or RenderDoc replay contents.
- UNRESOLVED: test JVM shutdown produces EXCEPTION_INVALID_HANDLE in RenderDoc1.42 native cleanup (hs_err_pid2268/34512/46148.log). Even OS exit0 can accompany this crash; verifier now treats fatal-error output as failure. Disabling RenderDoc crash handler did not fix it. Unsandboxed verification command could not start (host0xC0000005). Do not claim full lifecycle/production acceptance. Need external normal-desktop run to establish whether sandbox-only, and address shutdown if reproduced. No full SDK build, deployment, restart of user's SDK, or push.
- Compatible source bases: SDK067a2f80 / engine788a35774 plus existing local changes. Integration uses existing engine APIs and does not alter engine sources, GI, Lemur/dual-GUI or coding/scene Agent backlog. Unrelated changes preserved. Native tests use isolated in-memory preferences/userdir and bundled physics natives. Build captures/logs/native installations are not versioned.
- Explicit JDK25 annotation processing also passed and generated the RenderDoc OptionsDialog registration. Final verification.log records successful native capture/replay process followed by the shutdown failure, correctly reported as failed by the script. Git staging command itself exited0xC0000005; index remains empty, changes uncommitted. No push attempted.

## 2026-11-17 per-light shadow strength
- Added Shadows > Shadow strength (0..1) to directional/point/spot light properties, default1/full occlusion;0 removes this light's direct occlusion and .5 partially restores occluded direct light. Existing embedded property path persists scene changes. Does not modify GI or other lights; engine GI capture forces full occlusion independently. Restore1 for baseline diagnosis.
- Requires sibling engine LightShadowSettings.get/setStrength plus ShadowManager record/shader update. Targeted JmeLight compilation passed; engine GPU four-path/two-material and 3 JUnit tests passed. No SDK build/package/deployment/UI test. Existing unrelated SDK and pending GI edits preserved. This is not a fix for the unresolved Sponza GI darkness.
- Commit attempt could not execute: elevated shell exited 0xC0000005 before running the prepared isolated staging script. HEAD/index verified unchanged; source and handoff edits remain uncommitted. No push attempted.

## 2026-11-17 animation editor SDK language correction
- Compact editor chrome: removed playback-toolbar shortcut text and the separate top guidance row. Guidance now sits right-aligned beside playback status in the existing bottom row; labels truncate within their columns and expose full text on hover. Top toolbar now has two rows. Isolated editor verification recorded in build/animation-footer-layout.log; no SDK build/deploy.
- Live parameter name labels now share a measured column width, aligning checkboxes/spinners/buttons while retaining compact row heights and scrolling. Skeleton links retain parent-child centerlines and add tapered wire outlines. Ordinary Spatial targets now have purple dashed links to parents within the preview model, explicitly distinguished from skinning bones in localized guide text. Overlay mesh bounds refresh after updates; overlay remains preview-only.
- `tools/verify-animation-editor.ps1 -SkipConversion -Preview` passed (build/animation-alignment-links.log): unequal-name control alignment, parent-child bone counts, node-only parent links, actual overlay pixels and prior editor/save/native checks. No SDK build/deployment.
- Previous NbBundle default-locale lookup followed Chinese Windows even when the SDK window system had only English resources. AnimationEditorMessages now checks installed window-system locale/branding resources, falling back to English when absent. Editor ResourceBundle lookup disables JVM-default-language fallback; explicit English cannot select OS Chinese. No global locale change or saved graph change.
- Regression now covers Chinese OS + English-only SDK, installed Chinese/branded parent-language pack detection, explicit English resource fallback, and graph persistence. `tools/verify-animation-editor.ps1 -SkipConversion` passed all editor/Swing/save regressions (build/animation-sdk-language-editor.log).
- Full verifier currently fails compiling unrelated ModelConversionPreparation against non-public SurfaceBakeData.prepare; left unchanged. Added opt-in -SkipConversion to isolate editor checks. No SDK build/package/deploy or push, and no live running-SDK verification. Rebuild/restart remains user-controlled.

## 2026-11-17 GI follow-up verification
- Disk cluster engine jar now contains bounce override and rollback shader (no giPlaneMoment); running JVM not inspected. External Sponza still has old 8x8 bake. User confirms static dark patches; upper-gallery investigation and exact-camera request recorded in engine handoff. No new production fix or deployment in this follow-up. Original-path save retry again failed in elevated process startup (0xC0000005); original remains unchanged.

## 2026-11-17 optional GI diffuse bounce operation
- BakeGiProbeVolumeAction adds Diffuse bounce passes, default 1, range 1..8; reopening resets to 1. Progress reports completed probe passes. Multi-pass plus Adaptive local refinement is rejected before starting; use regular volume, or restore 1 for adaptive. Runtime probe count and GI intensity are not changed. Engine stages all passes and cancellation keeps old data; save the J3O after completion.
- Requires sibling engine GiSceneBaker.Settings.bounceCount/GiBakeBounce implementation (local changes based on engine 788a35774, SDK 067a2f80). Engine rolls back the receiver-plane shader regression and adds TestGiMultipleBounces. Targeted SDK javac passed; no full SDK build/package/deploy or push. Unrelated editor/thumbnail edits are preserved.
- Original Sponza path confirmed; candidate is ../JMESources/build/sponza-fixed-placement3.j3o (3 bounces, 16x16 distance moments, original 975-valid/5-offset layout, eight-probe sampling). Geometry/material/light/transform persistence audit and separate reload/render passed. Original external path not overwritten: external backup copy EPERM; elevated Windows exec repeatedly crashed 0xC0000005. Commit attempt also failed before execution; local uncommitted changes. Engine DEV_HANDOFF records hashes, diagnostics and remaining direct-shadow contrast. GI-off dark-side pixels are nearly black, so matching silhouettes do not rule out abnormal GI transitions. GI-only fixed-gain controls are recorded in engine handoff; do not claim the user corridor report is fully resolved.

# Development handoff — 2026-11-16

## 2026-11-16 asset thumbnail cache validity
- Existing memory/disk caching retained. AssetContentPanel revisions now exclude directory timestamps and use deterministic path ordering; standalone texture/audio/shader tiles no longer invalidate on unrelated project edits. Composite assets retain conservative project-wide dependency invalidation. Hidden importer metadata remains skipped; visible .bin/.j3odata sidecars now contribute to revision without appearing as tiles.
- Legacy PreviewHelper compares preview lastModifiedTime (not Windows creationTime), avoiding repeated regeneration after a cache file is overwritten. File watchers/debounced scan and explicit Refresh remain active. Asset content changes normally use modification time and size; same-size edits preserving timestamps are not detected and need explicit Refresh.
- JDK 25 module ant netbeans build passed, output build/cluster/modules/com-jme3-gde-assetbrowser.jar. No live UI/native render verification or timing measurements in this task. Restart SDK to load module. SDK base 067a2f80 / engine base 12f5239be unchanged; local edits, no push. Follow up with directory round trips, edited textures/models and referenced .bin changes in a running SDK.

## Animation editor beginner workflow and static-clip diagnosis
- Localization: animation editor labels, menus, guidance, full tutorial, enum/Boolean renderers, routing actions and graph validation diagnostics use AnimationEditorMessages English fallback and zh_CN resources via NbBundle (SDK locale). Saved enum names, model/clip names and user data stay unchanged; reopening after SDK language change uses the chosen language. Isolated verifier copies resource bundles alongside classes.
- Transition references: From/To are noneditable dropdowns from current states; Parameter is a noneditable dropdown from current declarations, filtered by condition type. Missing/unknown/type-invalid parameter references identify the transition row and endpoints and select it; unknown source/target states are also contextual. New End Boolean parameter alone is valid; defining parameters never auto-binds transitions.
- Live parameter definitions now immediately show a pending list with Apply preview after edits; this intentionally does not silently restart the running graph. Applying recreates working controls. Parameter rows have bounded preferred heights, top alignment and vertical scrolling as needed. Single-clip nodes are labelled Clip even when an unused blend parameter is filled.
- Validation: build/animation-localization-final.log passed locale/persistence, End parameter validation, noneditable reference dropdowns, pending parameter list, save rollback, conversion and native preview/overlay tests. Layout follow-up is recorded in build/animation-localization-layout.log. No SDK build/package/deploy or push; only isolated compilation/tests. English/Chinese resources must ship with the module.
- Added optional preview-only skeleton/target overlay (off by default): cyan skeleton, orange joints directly referenced by any clip in selected Composer, magenta Spatial transform targets. Uses modern SkinningControl armatures; does not visualize morph vertices or imply inherited joint influence. Updates on preview thread, hidden overlay stops rebuilding, replaced with each preview model; never saved to J3O. Guide explains each graph is Composer-scoped; cross-Composer orchestration and layered/masked Run+Attack remain unimplemented.
- Overlay validation: headless editor/save/conversion regressions passed; final native run build/animation-overlay-verified.log passed mounted AWT, boolean pose, 108-joint selection, orange rendered-pixel assertion, hide and full-model replacement checks. Screenshot build/animation-smoke/skinned-preview.png inspected. Fixed test RGBA/BGRA screenshot mismatch; earlier failures remain in intermediate logs. Tests compile only isolated sources, no SDK build/package/deploy. Host still intermittently exits 0xC0000005.
- Boolean parameter follow-up: defaults display/edit true/false while retaining numeric legacy serialization compatibility. Live checkbox labels reflect their value. Unreferenced live parameters show an explicit no-effect hint; schema changes require Apply preview. Live controls stay disabled until the matching asynchronous preview installation succeeds, preventing input from being sent to the previous player during loading.
- Validation: tools/verify-animation-editor.ps1 -Preview passed editor/save/conversion/native regressions; additional -PreviewOnly run verifies BOOLEAN TRUE/FALSE transitions change and restore actual pose. Logs: build/animation-boolean-tests.log and build/animation-boolean-native.log. Targeted test compilation only; no SDK build, packaging or deployment.
- Added Guide / 新手教程, source-clip preview independent of the state graph, per-clip duration/track/target/static-transform diagnostics, and Composer maximum track counts. Track references define control scope, not owner hierarchy; multiple composers can conflict on shared targets.
- Empty graphs now give inline guidance on Apply preview / Save, stop the graph preview, and preserve the original saved asset. Adding the first state selects its entry in the same undo transaction. New unsaved graphs and state creation prefer nonconstant clips; saved graphs are not silently changed. Preview clone composer speed resets to 1.
- Actual external buster_drone.j3o: 55 composers; RootNode/RootNode is 25 seconds with one constant transform track, while RootNode/Start_Liftoff has 34 changing tracks. Full-model native preview proved Start_Liftoff moves nodes over its timeline. No source model changes. Two states referencing the constant clip cannot produce motion; unconditional reciprocal transitions can also repeatedly restart clips.
- Headless empty-draft/first-entry/undo and prior graph/save regressions passed. Native mounted AWT, skinning, nested composer and real asset motion passed (build/animation-guide-native.log). Some earlier runs were interrupted by host 0xC0000005 or Java launcher errors. Native test now updates from application root and samples the complete clip duration; directly updating an attached child Node does not traverse its descendants.
- tools/verify-animation-editor.ps1 -PreviewOnly supports isolating native validation. User explicitly requested no SDK build after these edits: do not build/package/deploy the SDK. Earlier engine export attempt failed (engine build/animation-guide-engine-export.log); no SDK build was started for these editor edits. No push performed for this work.

## 2026-11-16 compressed texture preview performance
- Editor caches decoded mips in a per-window 128 MiB LRU, cleared on successful reopen; oversized levels are displayed but not cached. First visits still invoke native decoding. Visible pixels now use a packed raster and one drawImage instead of per-pixel Color allocation/fillRect calls.
- Read-only native decoding retries Windows access violation exit -1073741819 once. Other failures propagate; encoding/saving is not retried. This mitigates intermittent failures, NOT a root fix to the host/native crash.
- Validation: tools/verify-texture-tools.ps1 passed under local Adoptium JDK 25: module build, BC1/3/5/7 and ASTC four-mip decode and replacement, truncation, timeout preservation, MIME routing. Initial default JDK 11 build failed version compatibility; rerun used explicit JAVA_HOME. Live UI performance/cache interaction and the user's exact DDS remain unverified; no measured speedup claim.
- SDK implementation base 067a2f80; engine compatibility unchanged (12f5239be baseline). Module built into build/cluster; restart SDK to load it. No full SDK build or push. Preserve unrelated working-tree changes.

## 2026-11-17 Nifty preview binding and serialization
- Confirmed duplicate root currentLayer XML and null nElement in both drop/picking logs. Added shared GUIWriter source replacement filtering editor-only currentLayer for saves and legacy preview reloads, correcting schemaLocation and removing stdout dumping.
- Input cleanup removes old currentLayer debris and adds missing default style/control imports used by palette defaults. Owning GUI is activated before frame actions; runtime bindings refresh after model changes/load, not every frame.
- Source changes only, no build/compile/UI tests per user preference. Actual rendering and picking are NOT confirmed fixed. Next verify panel/button display, picking, undo/redo, reopen and two-file switching. No new engine API; recorded base engine 12f5239be / SDK 067a2f80. No commit/push. Command-process crashes required retries.

## 2026-11-16 eight-probe engine integration
- GI Properties adds `27-probe quality mode`, default off. GiPreview forwards the persistent volume option to the new engine streamer overload; saved scenes restore via engine automatic services. No rebake needed. Requires matching engine commit adding setWideProbeSampling (see sibling DEV_HANDOFF).
- Changed SDK sources passed targeted javac against updated engine classes. Full SDK build and live UI interaction were NOT run; no runtime JAR export or push. Engine GPU regression and timing evidence is recorded in sibling handoff.

这是开发状态摘要，不是完整聊天记录。以源码、测试和实际运行结果为准。

## 配套仓库与恢复
- Engine fork: https://github.com/lm165678/jmonkeyengine ，分支 `dev_feature_lightprobe`。
- SDK fork: https://github.com/lm165678/jmesdk ，分支 `master`。
- 配套实现基线：engine `1fc6e64e3a5874e004247759f76151c05606c66e`；SDK `ebf74c16cce9d4b11542c845107c6462d7632ef1`。
- 2026-11-16 已通过 GitHub API 确认两个实现提交都在对应 fork 分支；之前 SDK 推送失败的记录已过时。本文档的提交在基线之后，不改变实现。
- 新电脑无需交接 ZIP：克隆两仓库并保持相邻目录，再读各自 AGENTS.md 和 DEV_HANDOFF.md。

```powershell
git clone -b dev_feature_lightprobe https://github.com/lm165678/jmonkeyengine.git JMESources
git clone -b master https://github.com/lm165678/jmesdk.git jmesdk
```

已有工作区先检查 `git status`，处理本地修改再 `git pull --ff-only`。不要强制覆盖未提交工作。构建依赖需要重新下载，GitHub 登录在各电脑单独设置。
外部游戏项目 TestJmeNewFeature 和 buster_drone 模型不在这两个仓库，需另行迁移。生成的 release 运行库、模板解压资源、日志和构建 ZIP 不作为上下文提交。

## 下一步与切换流程
- 动画编辑器最后一轮功能修复和 SDK 构建已完成；按用户新反馈继续迭代，不重做已实现功能。
- 新电脑先适配脚本 JDK 路径、导出本地引擎，再构建 SDK 和运行相应测试。
- 原电脑 Git/终端随机崩溃尚未定位；不要宣称已修好，也不要把凭据读取失败直接归因于缺少账户权限。
- 每次结束开发更新本文：变更、测试、待办、配套实现版本，再 commit/push。另一台电脑 pull 后让助手读取。文档不会自动同步。
- 用户偏好直接执行已授权工作并测试；推送目标是自己的 fork，不是 upstream。不在文档或聊天中存放凭据。

当前文件属于 **SDK** 仓库。下文保留跨仓库关联信息，联动修改时同步检查另一仓库交接文档。

## 用户目标
在 SDK 中实现类似 Unity 动画状态机的可视化编辑器；统一 .j3o，不拆分 .j3oskinned。Java 游戏逻辑提供参数，由动画图控制状态。V1 包含参数、状态机、定时过渡、1D 混合、实时预览。分层遮罩、事件和复杂打断尚未实现。

## 已实现的引擎功能
- jme3-core/src/main/java/com/jme3/anim/graph/AnimationGraph.java：版本化 String 用户数据 jme.animationGraph.v1；FLOAT/BOOLEAN/TRIGGER 参数，Clip/1D 状态，转换条件、淡入淡出秒数、退出时间。
- AnimationGraphPlayer.java：AnimComposer 默认层运行，Transform/Morph 动画采样，1D 混合、触发器消费，close 恢复原状态；过渡不可打断。
- jme3-examples/src/main/java/jme3test/anim/TestAnimationGraph.java 为示例。
- jme3-desktop AwtPanel：修复未初始化 RenderManager/FrameBuffer 就收到帧回调造成 rm=null 的崩溃。
- 本次引擎提交还有 GI 探针、SkyLight、托管阴影、SceneServices、渲染整合等原先未提交代码和测试；这些更早开发的完整聊天不可见，具体以源码/Javadoc/测试为准。

## SDK 实现位置
jme3-core/src/com/jme3/gde/core/assets/：
- AnimationEditorTopComponent.java：图、表格、撤销、独立原生预览。
- AnimationEditorSupport.java：打开路由、完整模型克隆、保存。
- AnimationGraphComments.java：备注元数据 jme.sdk.animationGraph.comments.v1。
- ModelConversionAnalysis/Options/Preparation.java：转换预检和选项。

## 编辑器行为与操作
1. 文件和场景节点右键 Open in Animation Editor；也可右键在场景编辑器打开。旧文件缺少偏好时默认场景；AUTO 按 AnimComposer 片段识别，SCENE/ANIMATION 显式覆盖。骨骼蒙皮和存在动画片段分开识别；旧 AnimControl 模型需迁移。
2. 转换含动画/蒙皮/morph 的模型，默认关闭 Bake SDF 和表面属性。不支持的表面捕获跳过，不让整个转换失败。
3. 状态左右蓝色圆点均可拖线，方向是起点到目标。双向转换分别建立；相向端点走线，曲线分开。点击箭头定位 Transitions 行，悬停高亮，右键 Delete transition 删除。
4. 框选，Shift 增选，Delete 删除状态并清理关联连线。删除入口状态后选首个剩余状态。空图允许草稿，但必须有入口才能预览/保存。删除状态不删除源动画片段。
5. Ctrl+Z 撤销；Ctrl+Y 或 Ctrl+Shift+Z 重做，支持创建/删除、连线、移动、备注文字修改。
6. 框选按 C 建备注，Ctrl+Enter 确认，双击编辑；拖标题移动完全包含的状态，右下角调框大小；删除备注保留状态。备注随 J3O 保存。
7. Shift+滚轮围绕鼠标缩放 25%–300%；中键拖动平移。仅影响视图，不改保存坐标或撤销记录。
8. Apply preview 显示在右侧上方。主场景线程克隆完整模型，用子节点索引定位选中 Composer 的副本，避免同名节点和兄弟几何体丢失；预览线程安装模型，其余 Composer 禁用。拖动旋转，滚轮缩放。
9. 预览使用 SDK pbrenv.j3o 环境探针，使金属材质可见。预览副本移除非动画、蒙皮、morph 控制器；灯光不写回原模型。
10. Save J3O 先完整序列化后尝试原子替换。Windows 文件允许写但拒绝 rename 时，备份后通过 NetBeans 锁定流写入；失败恢复原字节，恢复失败保留备份并报告路径。流回退不保证断电原子性。

## 验证和构建
SDK tools/verify-animation-editor.ps1 验证无界面 Swing 交互、状态图运行、保存重载、GLTF 转换预检。加 -Preview 验证 OpenGL/AWT 原生预览。可选 -AssetRoot 路径 -Model 相对路径，只读测试指定模型。
已通过：双端拖线、悬停/删除、撤销重做、框选/备注、保存恢复、缩放平移和变换后节点拖动。Windows NOSHARE_DELETE reader 验证禁止 rename 时保存成功，模拟部分写入后异常验证原文件恢复与 dirty 状态保留。
原生测试通过 108 关节模型、嵌套 Composer 与兄弟几何体完整预览。只读加载用户 buster_drone.j3o，选择 Turbine_L，获得完整模型截图；未修改用户原文件。
最近 SDK buildSdk 成功，耗时 1m51s。这不代表完整引擎所有其他功能都经过全面验证。

旧电脑命令参考，先适配 JAVA_HOME：
```powershell
$env:JAVA_HOME='C:/path/to/jdk-25'
# 在 SDK 目录，先按 build-local-engine-sdk.bat 导出引擎
./gradlew.bat -PuseLocalEngine=true -PlocalEngineRepository=../JMESources/build/sdk-engine-repo buildSdk
./tools/verify-animation-editor.ps1 -Preview
```
测试脚本也硬编码旧 JDK 目录，新电脑要适配。旧电脑 python 默认 Python 2，操作脚本需 py -3。先阅读仓库 AGENTS.md；公共 API 要更新 Javadoc，包含中文步骤用例，Java/GLSL 四空格，不压缩控制流。不要回滚其他用户修改。

## 当前 Git/Windows 故障
- Git 2.34.1.windows.1 随机崩溃：cmd/git.exe --version 10 次失败 1 次，mingw64/bin/git.exe 10 次失败 3 次。退出码 -1073741819 = 0xC0000005。
- Git Bash 报 dofork child died unexpectedly / 0xC0000005 / Resource temporarily unavailable；用户还报告 Git 终端无法关闭，该问题尚未处理。
- 可靠性报告为 StackHash_0000、PCH_84，没有可确定故障 DLL。不能据此认定注册表损坏、安全软件或内存故障。PowerShell 查询事件日志也曾同码崩溃。
- 临时 MinGit 2.47.1 尝试过，未做充分重复对比。凭据管理器读取失败可能是 Git 崩溃后果，不可直接认定没有账户权限。
- 未清理注册表、关闭安全软件或重装系统。下一步是稳定新版对比或捕获崩溃转储。新电脑可能不存在此问题。


## 2026-11-16 Nifty palette drop follow-up
- User reports components remain invisible after dragging. Latest inspected log has no Nifty drop exception; live reproduction is not verified. Bytecode inspection of bundled PaletteDropTarget found no dragEnter/dropActionChanged acceptance, global GUI targeting, and duplicate dropComplete on one branch.
- Added SDK GuiDropTarget: explicit palette COPY/internal MOVE negotiation, target editor activation before commands, current-layer fallback, single completion, command-based undo, and visible/logged failures. Visual lookup now explicitly publishes its palette. This addresses concrete drag protocol defects, not proof of all rendering issues resolved.
- User explicitly prohibits builds/compilation to save cost: only source and existing bytecode/log inspection performed. No UI/native rendering tests, build, compile, commit or push in this task. Next user verification: Empty GUI -> Visual -> drag Button and Panel -> check preview and XML -> undo/redo -> repeat after switching between two GUI files. If blank persists, capture the new Cannot drop Nifty component stack and resulting XML.
- SDK base 067a2f80; engine base 12f5239be; this GUI-only working-tree change introduces no new engine API requirements. Earlier JAXB implementation dependency and XML/document/template work remain local/unverified by this task. Preserve unrelated changes.

## 2026-11-16 palette transport regression correction
- User confirms all palette components rejected. Current NetBeans DnDSupport bytecode registers CategoryList drag source with ACTION_MOVE only. Previous GuiDropTarget incorrectly required ACTION_COPY for palette payloads; this introduced unconditional rejection.
- Both drag and drop now negotiate COPY when offered, otherwise MOVE. Only POINTFLAVOR selects MoveCommand; a palette payload still executes AddElementCommand.
- No build, compilation or live UI tests per user instruction. Source/platform-bytecode inspection only. SDK base 067a2f80 / engine base 12f5239be, no engine API changes or commit/push. Next verify palette addition, XML, undo/redo and internal moves. First edit attempt crashed before writing; retry applied using PowerShell.

## 2026-11-17 待办：Lemur 与双 GUI 编辑器
- [ ] Lemur 集成后验证 Unity uGUI 导入。先建立与 GUI 后端无关的 Canvas/RectTransform 树，涵盖锚点、pivot、offset、CanvasScaler 和层级。再用真实 Unity UI 样本验证 Lemur 上的文本、图片、按钮、布局与事件，并区分屏幕空间和世界空间。保留 Nifty 作为现有项目的 GUI 路径。Unity UI Toolkit 和复杂控件另外评估。
- [ ] 评估 Lemur 与 Nifty 的自定义样式、控件扩展、复杂游戏 UI 功能差异；用相同 HUD、背包/长列表和动态文本场景比较 CPU/GPU 时间、draw calls 和内存，不能预先宣称 Lemur 更快。
- [ ] 将 Lemur 作为 SDK 默认提供的新项目库，应用显式初始化；保留旧项目的 Nifty 依赖及编辑器，不自动迁移。
- [ ] 为 Lemur 新增独立 GUI 可视化编辑器。先确定界面资源格式、运行时加载器及撤销模型，再实现控件树、拖拽布局、属性/主题/资源编辑、自定义控件、保存重载及运行时预览。运行游戏无需依赖 SDK。
- [ ] 两套 GUI 编辑器并存，按资源类型分别打开；未来逐步扩展复杂 3D 游戏界面能力。
- 用户要求以后提醒：下次继续 SDK GUI 规划或完成当前 Nifty 稳定性修复时，主动提起此待办。本条是后续会话的交接提醒，不是定时通知；当前会话没有可用的 automation_update 工具，未创建自动提醒。
- 状态：仅记录计划，尚未实施 Lemur 集成或编辑器，也没有性能对比结论。文档变更不改变 engine 12f5239be / SDK 067a2f80 实现基线；已有工作区修改保留。未构建、编译、提交或推送。

## 2026-11-17 TODO: SDK coding and scene Agent
- [ ] Build an Agent supporting code generation, project file creation/editing, and editor-driven game scene creation/editing.
- [ ] Evaluate existing NetBeans Agent integrations (Jeddict, BeanBot/ACP); keep model providers replaceable. Compatibility is not verified.
- [ ] Stage 1: project search, code/file editing and diff review. Stage 2: scene queries, nodes/models/lights, transforms, materials, save and preview through SDK APIs.
- [ ] Require stable object IDs, unsaved-state access, EDT/render-thread ownership, grouped undo/redo, dirty tracking, transactions and failure recovery. Distinguish J3O data from Java runtime logic.
- [ ] Stage 3: animation, physics and Nifty/Lemur integration. Stage 4: preview feedback and automated validation.
- Remind the user when resuming SDK Agent planning. Plans only; no implementation or scheduled notification. Preserve the user's default of no builds/compilation. Documentation only; implementation baseline unchanged, no commit/push.


## 2026-11-17 asset operations and Sponza surface budget (partial)
- User requests folder creation/copy/delete, file/folder rename with reference updates and derived compressed-texture rebuild/cleanup. Added explicit New Folder and corrected tree-popup copy/delete target selection (asset root excluded); grid selection clears the captured target.
- Sponza.gltf failure: 526516224-byte payload at 128 pixels/card exceeds 256 MiB. Conversion now preflights actual SurfaceBakeData card count, halves resolution 128..8 to fit while retaining all cards, logs reduction; still fails if minimum cannot fit. This payload limit does NOT bound peak memory. Expected given payload at 64: 131629056 bytes. Engine baker budget remains unchanged.
- NOT complete: dependency-aware rename, delete reference checking and compressed-texture invalidation/rebuild. Existing ExternalChangeScanner.fileRenamed merely detaches listeners. Do not enable a naive rename and claim references are updated. Need transactional reference rewrite supporting textual and binary assets, unsaved scenes, relative GLTF paths and derived-resource ownership before deletion/rebuild.
- No build/compile/runtime conversion or filesystem interaction test per user request. Source inspection only, original external Sponza asset untouched. Existing baseline engine 12f5239be / SDK 067a2f80; no new engine API required. No commit/push. Preserve other edits.

## 2026-11-17 configurable low-resolution bake parameters
- Conversion options now carry Bake settings: SDF XYZ defaults 32/32/32, surface 32 pixels/card, separate 64 MiB payload budgets. User may configure axes, resolution and budgets; SDF limited to engine 64M samples/axes 2..1024 and selected payload budget. Surface 8..2048 and budget hard cap 256 MiB, optional auto reduction (default on), actual card-count preflight before capture. Input spinner edits committed and errors return to dialog. Legacy constructors receive new low-cost defaults.
- These are payload protections, NOT a guaranteed total CPU/GPU peak cap. No build/compile/runtime tests per user preference. Dependency-aware rename work remains active and incomplete; found existing GeneratedTextures registry plus filesystem move/delete interception, which should be reused rather than duplicating ownership logic.
- Current engine SurfaceAttributeAtlas supports whole-card residency, upload budgets and renderer dirty-rectangle upload; SurfaceAttributeData still stores all float arrays in J3O/CPU memory. Disk-backed chunk streaming and automatic incremental rebake must not be claimed.


## 2026-11-17 documentation entry points
- Both AGENTS.md files now specify startup reading order including the engine rendering roadmap and local handoff backlogs. Relevant pending work should be mentioned on resuming its area.
- Documentation only; implementation baselines unchanged. No build, commit or push.

## 2026-11-17 hidden animation preview rendering
- User reports scene-editor FPS drops after opening animation editors. Source inspection found independent editor.SceneApplication previews kept simulating/rendering while hidden: AwtPanelsContext only sleeps 100 ms, then still calls application.update(). Animation UI timer also kept running.
- Embedded editor.SceneApplication now tracks AwtPanel SHOWING_CHANGED on EDT using a volatile flag. Its render-thread update sets paused while hidden, preserving queued task processing; resets the timer on resume to avoid accumulated hidden animation time. Visible split panes keep rendering. Animation TopComponent stops/restarts its Swing refresh timer on hidden/showing and respects visibility after asynchronous startup.
- Scope: independent embedded previews using core.editor.SceneApplication. Does not pause the shared core.scene.SceneApplication or promise zero CPU/VRAM consumption; retained contexts and queued work remain. Simultaneously visible previews still share GPU resources.
- Source/diff whitespace inspection only; no builds, compilation or native/UI performance tests per user instruction. Verify animation -> scene tab switching, multiple hidden animation editors, split views, resume playback and save/close while hidden on the next user-run SDK. Actual FPS gain is unmeasured.
- Inspected HEADs: SDK 067a2f80, engine 788a35774; SDK working-tree change uses existing engine API, no engine source change in this task. Preserve unrelated edits. No commit or push.

## 2026-11-17 surface budget compilation fix
- User-provided build log against engine 788a3577409fb057b452c1435ef8ba76fd101ecb reports one compiler error: ModelConversionPreparation accessed package-private SurfaceBakeData.prepare().
- Replaced that preflight call with public SurfaceCacheLayout.bake(result).getCardCount(), the same layout builder used internally by prepare(). Resolution reduction and payload protections remain unchanged; no engine API change or extra fingerprint computation for preflight.
- Verified public declarations and source diff only. No build/compile run per user instruction; successful SDK compilation is not yet confirmed. Compatible baseline remains SDK 067a2f80 / engine 788a35774 plus working-tree changes. No commit/push.

## 2026-11-17 animation editor width constraints
- Footer diagnostics now request zero preferred width while retaining font-derived height; existing zero label minimum widths and full-text tooltips remain. Long translated diagnostics no longer inflate the footer's preferred width.
- Set both horizontal split children (graph tabs and preview container) to zero minimum size, so skeleton help text/native preview minimum dimensions cannot block divider movement. Narrow labels use Swing clipping; live controls retain scrolling.
- Source/diff checks only, no build or UI verification per user instruction. Next verify divider dragging in both directions and narrow-window tooltip access. No engine change, commit or push; prior baseline and unrelated edits preserved.

## 2026-11-17 Nifty namespace serialization correction
- User reports NAMESPACE_ERR on preview, including after correcting schemaLocation to the namespace/XSD pair. Inspected legacy GUI bytecode: its xmlns field is an ordinary @XmlAttribute. Our GUIWriter direct JAXB-to-DOM path cannot legally create that reserved attribute with no XMLNS namespace.
- GUIWriter now marshals to XML bytes first, parses them namespace-aware with DOCTYPE disabled, then removes currentLayer and serializes as before. Parsing interprets the legacy xmlns field as a proper namespace declaration without modifying model annotations or user XML.
- Source and legacy bytecode inspection only; no compilation/build/live preview per user request. Running SDK cannot see this source change until rebuilt/restarted. Need confirm empty GUI opens, palette addition, save/reload and undo after user rebuild. No claim that all Nifty issues are resolved. Engine unchanged; prior compatible baseline retained, no commit/push.

## 2026-11-17 source snapshot: unresolved capture and conversion
- Sponza conversion still fails with repeated Compressonator 0xC0000005 after retry; this is not a root-cause fix. Standalone comparisons completed five encodes each with and without RenderDoc loaded (HookIntoChildren=0); the injected JVM had abnormal shutdown. SDK environment causality remains unconfirmed.
- The inspected user capture contains desktop OpenGL draw/dispatch events, a 32x32 default backbuffer and an offscreen 1229x469 viewport. Replay logs contain glslang built-in parsing errors. Blank displayed output remains unresolved; no mobile pipeline regression has been established. Investigation paused at user request.
- User requested Git snapshots of both repositories. No new builds or runtime validation for this request. Exclude generated archives, downloaded tools, extracted assets, logs and automatic build revision increments. Pre-snapshot engine base 788a3577409fb057b452c1435ef8ba76fd101ecb, SDK base 067a2f80; paired pending engine changes concern GI/shadows. Verify remote refs before claiming push success.

## 2026-11-17 paired implementation snapshot
- Engine implementation: 4ee85daa4; SDK implementation: e38d71c5. These identify the paired source snapshots, not a newly validated binary release. No additional build/runtime checks for this Git request. Earlier test results and unresolved issues remain as documented.
## 2026-11-16：Windows 构建脚本可迁移配置（本地未提交）
- 两个 BAT 改为调用 tools/build-local-sdk.ps1，不再硬编码旧用户 JDK 路径。
- 自动查找 JDK 25、相邻 jmonkeyengine/JMESources；SDK_JAVA_HOME/SDK_ENGINE_DIR 或被 Git 忽略的 sdk-local.json 可覆盖。提交 sdk-local.example.json 作为格式示例，不提交本机配置。
- 两个 BAT 的 check 模式均验证成功：本机 JDK C:/Java/jdk-25.0.5+8、引擎 ../jmonkeyengine；父进程 JAVA_HOME/PATH 保持不变。
- 临时目录验证相邻 JMESources（含空格 SDK 路径）自动识别成功，错误的显式 JDK 路径被拒绝。
- build-local-engine-sdk.bat：导出引擎后构建 SDK；加 run 启动。build-and-run-sdk.bat：使用同一检测出的引擎仓库构建/运行，不重新导出引擎。
- 代理默认检测 127.0.0.1:7897；JSON proxyHost 为空禁用自动代理。不会修改系统/用户环境或 UE5 JDK。
- 本轮仅测试环境检测与失败处理，未执行完整引擎导出/SDK 构建，尚未 commit/push。配套实现基线仍见前文。

## 2026-11-16：版本参数拆分修复
- tools/build-local-sdk.ps1 的 -PjmeVersionName 参数加引号，避免 Windows PowerShell 5.1 将 3.10.0-local-SNAPSHOT 拆开，导致 Gradle 把 .10.0-local-SNAPSHOT 当作任务。SDK 的 useLocalEngine 参数也统一加引号。
- 保留既有未提交修改；完整导出/构建结果另行验证。
- 验证通过：Windows PowerShell 5.1 cmd echo 对比复现旧参数拆分，引用后完整保留；真实 Gradle 9.8 help 成功，Build Version 为 3.10.0-local-SNAPSHOT（JDK 25）。未运行完整 SDK 构建或启动。

## 2026-11-17 portable launcher submission
- Submitting the previously local portable BAT/PowerShell launchers, example JSON, ignore rule and README instructions. This supersedes the earlier uncommitted status of those launcher changes.
- Both BAT check modes passed after pulling SDK ce898db1 and engine 2bba6193b: detected JDK 25 and sibling jmonkeyengine. Check mode does not compile, download or start SDK. No full build/runtime verification performed for this submission.
- Generated deployment/applet ZIP changes, nbproject automatic build revision and extracted/generated release assets are excluded and preserved locally. No user/system JDK or UE Android configuration changed.

## 2026-11-17 capture failure feedback
- RenderDocSupport now reports discarded captures when preview drawing fails. Engine line-width clamping and exception-safe debug groups address the identified gizmo rendering errors; export/rebuild required. Targeted capture-class compilation passed. Isolated native test exited after GL initialization without a saved capture; actual SDK capture/replay/overlay validation remains outstanding. No full SDK build or deployment; concurrent changes preserved.

## 2026-11-17 CodeBuddy Nifty editor repair
- Used the user-supplied D:/MyDowns/com-jme3-gde-gui.nbm as the functional reference and replaced the bundled Nifty-Editor0.5.7.jar with its more complete legacy model, including effects.
- GUIWriter now merges the current model with source XML so text, interact, effects and unmodeled attributes survive Visual saves. It filters implicit x/y=-1px and removes unused automatically injected default references. Visual loading filters text/interact only for the legacy model and restores text through TextCreator.
- Selection now publishes one component node instead of mixing the DataNode with multiple GElementNodes. Palette drops target the selected container and force binding reload. Invalid property edits restore the previous value and preview; undo/redo failures are caught and synchronized instead of escaping into the EDT.
- Validation: JDK 25 targeted compilation passed for GUIWriter, NiftyGuiVisualElement, GuiDropTarget and GElementNode. NIFTY_XML_ROUNDTRIP_PASS and NIFTY_EDITOR_COMMAND_PASS. The latter used a real J2DNiftyView and verified text preview, width property exposure, selected-parent button insertion, undo/redo and invalid-width recovery.
- Deployed to jme3-gui/build/classes and build/cluster module/ext JARs. Restart SDK before testing. No full SDK build or manual NetBeans interaction yet; no commit/push.

## 2026-11-17 Nifty navigator, property and ID follow-up
- Opening/activating Nifty Visual now opens the Navigator window. Visual selection sets activated nodes on both the multiview TopComponent and the global Properties window, so clicking a component no longer requires selecting it again in Navigator.
- Property sheets expose common size/layout/alignment/visibility attributes. Layout, alignment and boolean values use choice editors; resource fields use the resource chooser. Sizes are validated through Nifty SizeValue and bare numbers become px; colors and malformed values are rejected inside the property panel without escaping to the EDT.
- GElementNode observes its model and immediately refreshes Navigator labels after ID edits. A source-level EditAttributeCommand override validates IDs against the live GUI tree, fixing undo after rename. GUIWriter falls back to hierarchy-position matching so unknown content survives ID renames.
- JDK 25 compilation and both smoke tests passed again, including choice editors, unit completion, size undo/redo, ID tree refresh/undo/redo and post-rename XML preservation. Redeployed the module JAR; restart required. Manual NetBeans interaction remains unverified. No commit/push.

## 2026-11-17 local SDK daemon startup follow-up
- User engine export succeeded (155 tasks); SDK Gradle 9.2.1 then failed to start its daemon with empty process output. No SDK compilation was reached; iOS deprecation notes were not the failure.
- Retried only `gradlew.bat help --offline --stacktrace` with the same local Adoptium JDK 25 path: BUILD SUCCESSFUL in 16s, new daemon 28820, engine export revision 25d2b714d recognized. Startup failure is not reproduced; root cause remains unknown. No JDK/Gradle configuration change or complete SDK build performed.
- Next user action: rerun build-and-run-sdk.bat to reuse the exported engine and build/start SDK. Full SDK compilation and runtime remain unverified by this follow-up.

## 2026-11-17 sky intensity and SkyLight property cast repair
- Added Sky lighting > Sky light intensity (>=0) to Sky geometry carrying SkyLightControl, and the same property on SkyLight. Default1, zero removes contribution, above1 brightens; serialized by new engine API. Existing render-thread embedded property/dirty path retained. Background/local reflection probes unchanged; baked GI not recomputed.
- User screenshot/stack confirms ClassCastException at JmeLightProbe.createSheet: Capture resolution used makeProperty, which casts the control to the node LightProbe type. Changed it to makeEmbedProperty with SkyLightControl.class. Running old SDK requires rebuild/restart.
- HDR linear-color messages are separate Material.checkTextureColorSpace warnings for parameters without an explicit requirement; no evidence that these caused the property exception. No forced sRGB conversion or global warning suppression applied.
- Requires matching local engine changes after25d2b714d and SDK aftera116cf8d. Extended engine smoke example, but no build/compile/native UI/persistence validation run per existing preference. Source/diff checks only; no commit/push. Preserve unrelated concurrent edits.

## 2026-11-18 Unity package import
- Added .unitypackage MIME/data object and Import Unity Package action. Worker restores standard gzip/tar GUID asset/pathname/asset.meta entries into a fresh UnityImport-* sibling folder, preserving Assets paths and metadata. Existing assets are not overwritten. Optional J3O conversion delegates discovered .unity/.prefab files to existing ConvertModel dialogs; packages without scenes can still expose source models for individual conversion.
- Rejects traversal, duplicate entries/paths, links and unsupported tar extensions; checks checksums/truncation and limits import to 100000 entries/4 GiB. Failed restoration removes its new output. Repeated imports prefer GUID references inside the current import directory. Missing dependencies and unsupported Unity components retain existing importer limitations.
- Added standalone UnityPackageImporterSmoke source covering restoration, repeat imports, traversal cleanup and invalid gzip. Not compiled or executed, and no SDK build/deployment or actual user package conversion per existing no-build preference. Manual verification after rebuild: right-click package -> Import Unity Package -> optional conversion; inspect imported metadata, materials and J3O. Extended tar/PAX variants currently report unsupported entries rather than silently importing incomplete data.
- SDK HEAD inspected a116cf8d; no engine API changes. Concurrent unrelated work preserved; no commit/push for this task.

## 2026-11-18 asset menu and SkyLight fixes (local source changes)
- AssetContentPanel uses NetBeans Mnemonics for New File, removing the visible ampersand. Rename now accepts a single file or folder, uses DataObject.rename with unchanged extension, refuses collisions and registry-owned generated DDS outputs/containing folders. Ordinary DDS remains eligible. Existing asset references are not rewritten.
- JmeLightProbe no longer calls attachEnv with null while constructing its editor; NetBeans supplies the environment. ButtonInplaceEditor no longer reinstalls its UI during value access and recognizes its own component. These concrete defects are fixed; the reported Refresh freeze was not reproduced in the thread snapshot (EDT was inside a sky texture selection dialog), so do not claim the entire freeze resolved.
- Deleting a light now removes any sky whose SkyLightControl owns that exact light, on the render thread. Sky deletion already removes the corresponding light via engine parent synchronization. No name matching or new serialized metadata; unrelated lights remain intact.
- Validation: all four changed Java files compiled with JDK25 against current SDK runtime jars, annotation processing disabled. Local ignored .gradle/sdk-ui-fix-check/UiSmoke checks mnemonic display, button lifecycle, editor construction, and Sky removal/light cleanup: SDK_UI_SMOKE_PASS. Actual file rename, reverse deletion through SDK UI, save/reload and native Refresh still require integration verification. No full SDK build/deployment or push; unrelated generated/build changes preserved. Compatible source baseline remains recorded above.

## 2026-11-18 material instance editor compact UI and preview (local source)
- Options, Textures & Colors and Additional RenderState now share one switching tab strip. Width-tracking scroll containers use 32px units, 160px scrollbar blocks; labels can shrink with Swing ellipsis and full-name tooltips. Header fields are flexible; texture controls remain fixed-size beside a flexible name. Runtime layout customization follows initComponents so generated forms remain unchanged.
- Asset browser now exports TextureDataFlavor. Texture row and thumbnail accept copy drops, complete the DnD protocol and reject assets outside the destination primary asset root. Existing click-to-select and widget save/change paths remain. Multiple asset-root drops are currently restricted to the primary root.
- Preview toolbar uses 18px Feather box/square/globe/coffee/sun icons with 28px buttons, neutral/blue states. MIT license and exact source attribution bundled beside SVGs. Coffee denotes the existing teapot mesh.
- Left drag orbits the viewing camera around the model; hold L and drag adjusts a request-local directional light. Key dispatcher is removed with the widget. Environment defaults ON using bundled pbrenv.j3o; sun button disables only this material preview. PreviewRequest lighting is opt-in, so other requesters retain legacy defaults. Shared processor light list is restored after each material capture. No scene light or material asset is changed by preview controls. Missing environment logs a warning and falls back to direct light.
- Coalesced drag refresh retains a pending final frame. Cleanup prevents subsequent refresh scheduling. Material geometry assignment moved to the render-thread portion of showMaterial.
- Validation: nine changed Java sources independently compiled with JDK25 against SDK runtime jars (-proc:none). tools/tests/MaterialUiSmoke.java exercises 3 tabs, width tracking at 1100/560px, scroll increment, 18px SVG icons, default environment toggle, orbit/light state, request vector isolation, real bundled probe readiness and shared light restoration; MATERIAL_UI_SMOKE_PASS. Synthetic Swing screenshots inspected under engine .gradle/material-ui-check; not live SDK GPU screenshots. Compile/run argument files and logs are local ignored artifacts there.
- Remaining verification: actual asset-panel mouse drop/save/reload, native preview orbit/light/PBR visual result, and full SDK rebuild/deployment. No full SDK build or push. Engine source unchanged; prior documented implementation pairing applies plus these SDK working-tree changes. Earlier asset/Sky fixes and unrelated build artifacts preserved.

## 2026-11-18 reflection probe properties and light gizmos (local)
- Removed Legacy diffuse IBL from local reflection-probe property sheet at user request; serialized legacy flag unchanged. This UI removal does not migrate legacy probe lighting, and old diffuseEnabled=true probes can still suppress SkyLight SH (see engine SkyLight audit).
- Refresh editor now tolerates null PropertyEnv and paint no longer refreshes the explorer. Prior removal of eager null attachEnv retained. Requires SDK rebuild for existing session.
- Unbaked probe bounds now use configured radius instead of zero. Probe sphere uses visible unshaded placeholder until a reflection cubemap is ready. Range visualization uses three world-space wire circles with 2px lines instead of one billboard dashed circle. Radius remains real world distance; a camera inside a large 100-unit volume may not see its boundary in a small view.
- New ScreenSizeControl scales bulb/probe icons to 24px and direction arrows to nominal 64px using camera projection and actual parent transforms, not callback parameter-scale getters. Influence radii/cones are deliberately not screen-scaled. Foreshortening still applies to direction arrows.
- Validation: light gizmo package plus two probe property classes compiled against SDK jars with JDK25 (-proc:none); perspective/orthographic pixel-size math and null editor attachment regression LIGHT_GIZMO_MATH_PASS. No native gizmo/selection/picking or rebuilt SDK UI verification. No deployment/push; prior material-editor fixes and unrelated changes preserved.


## 2026-11-18 independent SkyLight / static GI integration
- Engine SkyLight now extends Light with Type.Sky, not LightProbe. SDK has separate JmeSkyLight node/Refresh editor; reflection properties no longer contain sky branches. Scene, material and animation preview global environments explicitly convert bundled legacy probes through SkyLight.fromEnvironment, preserving preview diffuse illumination after local probes become specular-only.
- GI Volume exposes read-only Sky bake status: No bake / Unknown (rebake) / Current / Stale (rebake). Previous baked GI remains live until successful manual rebake. Sky capture/intensity/enabled/diffuse changes invalidate freshness; status persists for embedded and external volumes. Legacy files require a bake to establish freshness.
- Engine/SDK source bases: engine 17df591af, SDK 14dadd89 plus local edits. Must export matching engine and rebuild SDK together; old SDK binaries are not compatible with the changed SkyLight superclass. No full SDK build/deployment in this task.
- Validation: ten SDK source files compiled with JDK25 against updated engine classes and existing NetBeans jars. Engine GPU tests passed all four rendering paths: skyLightSmoke; skyVolumeCompositionSmoke (288 combinations plus 6 directional checks); existing giVisibilityFilteringSmoke and giCompactVisibilitySmoke. Eleven targeted engine JUnit tests passed, including unchanged GI irradiance/moments bytes with different sky payloads and sky freshness/save-load. Actual rebuilt SDK property UI/native previews remain unverified.
- Existing Lemur/dual-GUI and coding/scene Agent backlog remains pending and outside this lighting change. No push performed; unrelated edits retained.
- Additional headless MaterialUiSmoke assertions reached MATERIAL_UI_SMOKE_PASS after SkyLight migration, but mixed-runtime AssetBrowserStartup raised HeadlessException on EDT and sandbox preference warnings. Not a clean full SDK UI pass; actual rebuilt native UI remains unverified.


## 2026-11-18 fork source snapshot
- User requested committing and pushing current engine and SDK source changes to the existing lm165678 forks. Includes lighting/GI, editor/UI, postprocessing source, tests, icons and handoff/roadmap changes. Generated archives, extracted assets/native libraries, automatic SDK version metadata and the local engine proxy remain outside this source snapshot.
- This Git operation does not add build or runtime validation. Earlier per-feature results and limitations remain applicable; not a fully validated binary release. Paired implementation hashes are recorded in a following documentation commit.


## 2026-11-18 paired implementation snapshot
- Engine implementation: 619ed3e24d8c2bc1012d928ee22b46fe97641a06 (dev_fix_lightprobe_issue).
- SDK implementation: 788da869f934480e11e38d612ad5b74117de5929 (master).
- These are paired source snapshots; the following commits only record this pairing. Prior validation results and limitations remain applicable. No additional full SDK build or binary deployment for this Git operation.

## 2026-11-19 binary Unity prefab conversion diagnosis
- User LakeSideCabin RockLarge_A_mdl.prefab inspected read-only: contains NUL bytes and Unity version 5.1.1f1, confirming binary serialization rather than YAML. Archive restoration succeeded; existing Unity scene reader cannot deserialize this binary format.
- ConvertModel now skips analysis/save when loadAsset returns null after logging its loader failure, avoiding the misleading secondary Cannot inspect a model that failed to load exception. UnityYaml reports binary serialization explicitly with text-reserialization instructions; headerless text receives a separate diagnostic.
- Binary Unity deserialization is NOT implemented. To convert this package, reserialize source scenes/prefabs/materials as text in Unity and retain .meta files. Merely selecting Force Text does not rewrite existing assets. External assets untouched.
- Source inspection only, no build/compile/runtime checks per existing preference. Rebuild/restart required. No engine changes, commit or push.

## 2026-11-19 compact GI curved receiver source fix
- Engine working tree after1bce1b485 limits receiver-plane depth extrapolation using unperturbed mesh-normal variation; no SDK code/API change. Export matching engine shader resources and rebuild SDK to adopt; running SDK was not replaced. No scene rebake needed.
- Candidate four-path Lighting/PBR compact visibility, confidence/cell continuity and wide reference GPU checks passed. Actual TestScene2 arch stripe removed, planar-wall ROI max delta1/255. TestScene3 unavailable here and remains unverified. No full SDK build/deployment/push; see engine handoff for exact scope, measurements and limits.

## 2026-11-19 curved receiver opt-in switch (supersedes previous note)
- GI Volume > Curved receiver correction defaults Off, including old scenes. On enables curved projection limiting; Off restores the previous plane algorithm. Scene save retains the flag; no rebake required. GiPreview forwards it through the updated engine streaming API. Requires paired engine export/SDK rebuild; no running SDK replacement.
- Engine defaults/persistence/page toggle tests5/5 passed. Actual TestScene2 off/on/off captures confirm Off matches pre-fix baseline byte-for-byte; On removes the arch strip. Two SDK classes compiled against updated engine. TestScene3 remains unavailable, per user. No full SDK build/deployment, commit/push.

## 2026-11-22 Original asset visibility (partial work)
- Asset Browser has a default-on Hide original assets checkbox, filtering source image/model extensions while retaining folder navigation. No files are removed. Source change only; compilation and UI validation not run. Automatic conversion/import queue and Link/AddTo drop selection remain unimplemented. Existing unrelated working-tree changes preserved. Bases SDK 576ecbe6 / engine db8ab1149 plus working trees.

## 2026-11-22 Asset visibility and model drop checkpoint
- Default-on source visibility filter and Link/AddTo popup source compile passed using JDK 25 and current runtime dependencies (build/asset-import-check). Link wraps the loaded model in AssetLinkNode; AddTo retains the existing embedded insertion. Both use existing undo/dirty state handling. Viewer accepts NetBeans NodeTransfer for Assets tree nodes as well as Asset Browser transfers. Native drag/drop and persistence checks still pending; no runtime JAR deployed.
- Automatic external import/conversion queue, source retention checkbox and mixed model/texture handling remain outstanding. This is not completion of the three-part request.

## 2026-11-22 External drop/paste conversion and model drop choices

- Asset Browser's default-on Hide original assets checkbox hides source images/models and glTF BIN/OBJ MTL sidecars; folders remain navigable. Unchecking restores visibility without deleting files.
- External OS file-list drops and Ctrl+V share ExternalAssetImport in both Project Assets (root and child folders) and Asset Browser (grid, blank viewport and folder tree). A debounced recursive listener also handles newly created files/folders copied directly into the active project's disk Assets directory. Existing files at watcher startup are not converted. Project close detaches registered watchers.
- A serial worker stages the batch outside Assets. Models show the existing conversion options plus default-off Copy original resources to Assets. Referenced textures are consumed with the model; unrelated PNG/JPEG/BMP/GIF images get sequential BC3 DDS dialogs with width/height and optional full mip chains. Models are processed first to identify shared dependencies. J3O material texture keys reference generated DDS directly, so omitted PNG/JPEG originals and the SDK mapping are not runtime requirements. Unsupported texture conversions retain required source dependencies rather than breaking the model.
- Confirmation of all dialogs precedes publication. Cancel discards the staged batch; errors preserve original inputs. Outputs publish via sibling temporary files, reject differing existing files, and roll back new outputs on publication failure. External originals are never deleted. For files just copied into Assets, unretained consumed sources are removed only after successful publication and byte equality checks. Changed inputs abort import. New copied batches are detected after two seconds of filesystem quiet; an incomplete dependency set reports an error and remains intact.
- Viewer model drops expose Link/AddTo and reuse existing undo/dirty state. Link serializes AssetLinkNode, AddTo embeds the loaded model. Both Asset Browser transfer flavors and Project Assets NetBeans NodeTransfer are accepted; J3M uses existing hit-target material application. Popup coordinates now use the drop component; changing scenes before choosing cancels insertion.
- Paired bases SDK 576ecbe6 / engine db8ab1149 plus current working trees. JDK25 targeted compilation passed. ExternalAssetImportSmoke passed EXTERNAL_ASSET_IMPORT_PASS dialogs=9: DDS dimensions/full mips, default source exclusion/retention, cancel, mixed OBJ/image dialogs, J3O loading, linked-model persistence, DDS references after removing source and mapping, real file-list PasteType queue, filesystem-created-image event, and overwrite protection. Source diff whitespace checks passed. Repeat with tools/verify-external-asset-import.ps1 using existing built dependencies; this is an isolated javac/test command, not SDK packaging.
- Per user request, no SDK build, packaging or runtime module replacement. Actual OS mouse drops in the complete SDK, J3M viewport interaction, and FBX/glTF-specific complete imports still need user validation after their build. Tests do not establish native UI behavior or every model codec. Prior partial-work entries are superseded for implemented source paths, not these validation limits.

## 2026-11-22 G visibility, directional arrows and Start camera marker

- G now saves/disables the Editor tools viewport as well as the overlay and existing root/stat cull state, restoring each viewport's original enabled state on the second press or scene close. Fixed-pixel markers use CullHint.Never and could survive ancestor-only hiding in flattened render queues; disabling their dedicated viewport covers Start, lights and newly created helpers without changing game objects.
- Directional light shafts are 1.8x their previous shaft length (total marker roughly 178 rather than 108 screen pixels); shaft/tip thickness and spot arrows stay as before. Start forward/up arrows now use cylinder shafts and cone tips with the same screen-space thickness as lights, retaining cyan +Z, green +Y and the yellow origin cube.
- Start adds a camera-facing 36px camera icon offset above the origin. The original camera.svg and camera.png fallback use the existing editor icon palette/outline weights and the SDK BSD license; this new drawing is not copied from Feather. All markers remain tools-only and follow G.
- SDK base 576ecbe6 / engine db8ab1149 plus working trees. Targeted JDK25 source compilation passed against paired local engine classes. RTX5080 native AWT/OpenGL4.3 helper-only TransformGizmoSmoke passed EDITOR_HELPER_VISIBILITY_AND_START_PASS: viewport hiding/restoration, camera marker creation, solid Start axes and retained colors. No pixel-diff or complete-editor mouse verification. The broader existing transform smoke encountered an unrelated Q-mode missing-arrowhead assertion with the mixed local runtime; it is not reported as passing. Use -Djme.test.helpersOnly=true for this targeted regression.
- Per user request, no SDK build/package/deployment or runtime JAR replacement. Rebuild with the paired current engine/SDK sources. Independent checks used build/asset-import-check/gizmo.args and gizmo-run.args; these local dependency paths are not portable artifacts.

## 2026-11-22 Audio preview isolation and JNI media import

- Asset Browser inspector and standalone sound window now play decoded PCM through a per-preview Java Sound Clip worker instead of adding AudioNodes to the editor's OpenAL renderer. Stop, selection change, window close and replay cancel queued playback and close the device line; natural completion releases it too. This removes the browser playback path from the reported ALAudioRenderer state-0 failure. The underlying cause of invalid source status in arbitrary scene/game OpenAL playback was not reproduced or broadly fixed.
- ExternalAssetImport now queues MP3/MP4/M4A/AAC/FLAC conversion dialogs for both Project Assets and Asset Browser drops/paste and newly copied disk files. Defaults: OGG Vorbis, 44100 Hz, 160 kbps, original retention off. MP4 exports its first audio track, no video; more than two channels downmix to stereo. Output names include the source extension (song.mp3.ogg) to avoid MP3/MP4 basename collisions. Existing source files have Convert audio to OGG in Project Assets/Asset Browser; Browser double-click/inspector also offers conversion. Raw media gets a source card rather than unsupported waveform playback and follows Hide original assets.
- In-process JavaCV/JavaCPP 1.5.12 and FFmpeg 7.1.1 JNI only: no ProcessBuilder, ffmpeg process, executable selection or runtime download. Gradle corelibs declares default LGPL native artifacts for Windows x86_64, Linux x86_64/arm64 and macOS x86_64/arm64. Existing library generation exposes them to SDK modules; copyBaseLibs verifies each target JAR/native payload and distributed notices under jme3-core-libraries/release/licenses/audio-import. Unsupported architectures fail conversion with originals preserved. JavaCPP uses its normal extracted-library cache. No new engine dependency or scene asset format.
- Windows x64 targeted JDK25 compilation passed with downloaded pinned dependencies in build/audio-import-check/lib. JNI_AUDIO_IMPORT_PASS used JNI to generate real MP3 and audio+video MP4, converted them to stereo 48k OGG, decoded output samples, rejected a video-only MP4 and corrupt MP4, and checked failed output cleanup/original retention. ASSET_AUDIO_PLAYER_PASS exercised silent real Java Sound playback, repeated play/stop, line release and queued-play cancellation. Tests are tools/tests/AudioImportSmoke.java and AssetAudioPlayerSmoke.java. Compilation/runtime argument files and logs are local build/audio-import-check artifacts. No general claim about other codecs or audio devices.
- Per user request, no SDK build, packaging, engine export or runtime module replacement. Full Gradle packaging checks and Linux/macOS JNI execution remain untested. Actual complete-editor UI/audio interaction should be checked after the user's build. Compatible bases remain SDK 576ecbe6 / engine db8ab1149 plus current working trees. Engine sources were not changed for this audio work.

## 待办：完善地形编辑器（2026-11-22）

2026-11-26 排期更新：SkyLight、天空大气和体积雾全部完成并验收后，先完善地形，再开发植被画刷。

- [ ] 先盘点现有新建/导入、地形画刷、材质绘制及保存能力，结合实际场景确认最影响使用的缺口和优先级。
- [ ] 优先验收高度与材质编辑的笔刷反馈、撤销/重做和保存重载。再评估大地形编辑性能、分块边缘、碰撞同步及新版渲染路径的预览；将确认的问题拆成独立任务。
- 下次继续 SDK 地形工具、Terrain、画刷或大地形集成时，主动提醒用户这项待办。引擎侧 VT（含 LightProbe 烘焙评估）和 Virtual Shadow Maps 见引擎的 `RENDERING_QUALITY_ROADMAP.md`。本次仅登记计划，无实现或构建。

## 2026-11-22 修复转换后的 OGG 无法播放

- Windows x64 固定 JNI 包缺少 libvorbis，JavaCV 只指定编码器名称时写出 Ogg FLAC。旧产物使用 SDK OGGLoader 复现 `The file has no identification header`。新转换显式选择 Vorbis，必要时使用内置立体声编码器，提交前用 jME3 OGGLoader 检查 PCM。
- Project Assets 和 Asset Browser 的旧转换文件可右键 `Repair converted OGG...`。确认后在后台验证 Ogg FLAC，转为 44.1 kHz / 160 kbps Vorbis，再原位原子替换，保留路径与引用。验证失败保留源文件，已有 Vorbis 不会被重写。
- Windows x64 定向编译与 JNI_AUDIO_IMPORT_PASS 通过。用 SDK 所带 OGGLoader 完整解码测试输出，覆盖单声道 MP3、音视频 MP4、全部界面采样率/码率组合、旧输出修复、拒绝重复修复及无音轨和损坏文件。未构建或替换 SDK，完整编辑器菜单尚未手测。配套基线 SDK 7b4f4b1b、引擎 44031b02e 加工作树，无引擎实现改动。

## 2026-11-22 修复普通纹理编辑器加载后空白

- 图片后台解码完成时，画布可能已经以空尺寸布局过。原逻辑仅从外层面板调用 revalidate，未刷新滚动区内的画布布局。现在由画布发起 revalidate 并重绘视口，加载及失败状态也同步首选和最小尺寸。Fit、缩放和平移共用此更新路径。HDR 继续以只读方式显示并可使用导航控件。
- Windows JDK25 定向编译和真实 Swing 窗口的 TextureNavigationSmoke 通过。回归等待视口先布局，再安装模拟异步解码完成的 HDR 图像，不强制重排，检查画布大小和实际绘制像素。原模块在同一测试中复现空白，新代码通过。现有 Fit、滚轮、右键平移及压缩纹理编辑器导航检查通过。未构建或替换 SDK，未使用用户的 Path.hdr。基线 SDK 7b4f4b1b / 引擎 44031b02e 加工作树。

## 2026-11-22 Physics preview feedback and Reset gravity

- Fixed editor collision synchronization treating dynamic rigid-body/character logical-update pose writes as manual scene edits. Bullet steps after logical controls; feeding the displayed prior pose back on the next frame prevents normal falling. SceneApplication now scopes logical updates through EditorCollisionSync; registered simulated poses are excluded from transform notifications in that scope. Static/kinematic bodies and edits outside that scope retain synchronization.
- Reset temporarily protects gravity while restoring a detached dynamic body, then restores the original protection flag. This avoids Minie's detached/unprotected gravity warning without changing the authored protection policy.
- JDK 25 targeted compilation passed against current engine AppSettings source and SDK dependencies. Native Minie EditorPhysicsSmoke now covers a mass-5 cube with editor frame ordering, reset/J3O state restoration, protection flag and replay. Disabling the new notification suppression reproduces the failed falling assertion. The user's exact scene/upward motion and Rebuild collision UI interaction have not been reproduced; overlapping collision shapes remain a possible additional issue.
- SDK 576ecbe6 / engine db8ab1149 plus current working trees. No asset changes, full SDK build or deployment; local verification files are build/physics-preview-fix. Runtime modules must be rebuilt before user verification.
- AWT/OpenGL preview render-thread execution passed EDITOR_PHYSICS_PASS and PHYSICS_AWT_PASS using a temporary preview window. This validates the native preview context and helper lifecycle, not full SceneComposer button interaction or the reported scene.

## 2026-11-22 动画图剪辑简短名称

- 动画图默认状态、添加 Clip State、源剪辑预览以及状态表的剪辑字段和样本选择，按资产文件名显示单剪辑，例 `Idle.j3o` → `Idle`。本地只有一个默认片段时用当前资产名，例如 `Paladin`。多个本地剪辑仍保留各自名称，多个外部剪辑才附加其剪辑名。已有图中由剪辑 ID 生成的旧状态标题只在显示时缩短。用户改过的状态名、转场、入口和绑定 ID 不迁移，无剪辑资源不生成虚假动作。
- Windows JDK25 定向编译与 ANIMATION_EDITOR_SWING_SAVE_RUNTIME_PASS 通过，涵盖单本地默认片段、嵌入 clip 按原 ID 绑定、Idle 外部状态短名及旧状态显示。未构建 SDK 或修改用户的 Paladin/Idle 资产。配套基线 SDK 7b4f4b1b / 引擎 44031b02e 加当前工作树，无引擎实现改动。

## 2026-11-22 Conversion progress, DDS menus and folder deletion

- Texture import now displays an immediate SDK progress activity with the current mip and dimensions. Java Squish has no within-mip callback, so this is not a fabricated percentage. MP3/MP4 audio-to-OGG conversion reports decoded-time percentage when duration is known, otherwise an activity indicator, then output verification. Compressed Texture Editor shows an activity bar for worker operations. Handles/bars finish on errors and completion; existing option-dialog cancellation remains unchanged. MP4 still imports audio only.
- Added Convert texture to DDS to ordinary PNG/JPEG/BMP/GIF context menus in Asset Browser and project AssetNode, reusing existing dimensions/mips/retention/staged-publication semantics and refusing output collisions. Existing audio conversion and legacy .ogg repair actions are retained.
- Asset Browser deletes a managed folder through GeneratedTextures once, before DataFolder can delete individual children. This validates generated-output-directory protection before deleting any child. Source folders can remove their source/DDS pairs and registry entries together. Directory enumeration closes before unlink; filesystem failures retry up to five times (750 ms total delay per path), then report the exact failure. Permanent failures may still leave a partial tree and retained records for retry. Delete errors no longer say Could not open asset. This protection is based on source/output ownership, not a complete J3O/J3M reference index; deleting J3O/J3M does not itself remove mapping records.
- SDK log identified the user's FBX Import failed after successful J3O publication as DirectoryNotEmptyException while cleaning E:/MyWorks/JmonkeyProjects/TestGame/.jme-import-5492365292293660103/Models. Private staging cleanup now uses the bounded deletion routine. A remaining cleanup failure logs a distinct warning and states that published assets were imported, rather than claiming conversion failed. The exact FBX was not reimported in this change; model/texture import and cleanup regressions passed.
- User authorized deletion of E:/MyWorks/JmonkeyProjects/TestGame/assets/Models/Paladin/Attach1.textures. Backed up its existing files and the registry in build/delete-folder-check. An independent-process DataObject deletion succeeded, so the original interactive error was not reproduced there. Restored only that folder from backup, then verified current ownership-aware deletion: dds-only deletion rejected with all files intact; entire Attach1.textures deleted successfully; unrelated registry entries exactly preserved (ACTUAL_ATTACH1_DELETE_PASS). Folder is now absent by request; backup remains. No other user asset was intentionally changed.
- JDK 25 targeted compilation; JNI_AUDIO_IMPORT_PASS (MP3/MP4, rates, repair and failure cases); CONVERSION_PROGRESS_MENU_PASS (Swing busy/end state, PNG menu, OGG repair retained); GENERATED_TEXTURE_DELETION_PASS (protection before mutation, temporary Windows reader lock, source mapping cleanup, staging root); EXTERNAL_ASSET_IMPORT_PASS (DDS/J3O publication, no leftover staging, retention, cancel, collision, disk watcher) passed. Exact three candidate JARs passed menu/deletion/import regressions.
- Updated local build/cluster/modules Core, Texture Tools and Asset Browser JARs; installed hashes match tested candidates. Backups and logs are build/conversion-progress-check. Restart SDK to load; no full SDK packaging or push. Compatible repository bases at completion: SDK 7b4f4b1b / engine 44031b02e plus working-tree changes. Full interactive drag/drop and permanently locked production files remain outside this validation.

## 2026-11-22 Animation graph ports stay attached when nodes move

- Fixed edgeRoute recomputing source/destination sides from horizontal separation on each paint. Each transition row now retains its source-side flag (the target is the opposite side); port dragging stores the actual chosen side. Node movement changes only routing. Reciprocal stacked routes use distinct lanes/labels and side offsets, with left-edge clearance bounded for positive node positions.
- The editor-only jme.animationGraph.ports.v1 String persists row-aligned L/R choices alongside the graph on its composer owner. History snapshots include the hidden model column; save conflict detection and failed-save rollback include the new data. Transition From/To and runtime graph format are unchanged. Old files infer sides once from loaded node centers; original port choices cannot be reconstructed if an older file already lost that information. Save J3O retains the inferred/edited sides thereafter.
- JDK 25 targeted compile and AnimationEditorSmoke passed: bidirectional port dragging, source/target preservation through stacked and reversed layouts, separate route labels, undo/redo, and J3O reopening with a saved left port overriding current layout. Rendered stacked graph inspected in build/animation-port-check/stacked.png. Packaged Core candidate passed ANIMATION_EDITOR_SWING_SAVE_RUNTIME_PASS, then installed into build/cluster/modules/com-jme3-gde-core.jar with identical SHA-256. Backup core-before.jar and logs remain in build/animation-port-check. Restart SDK to load.
- SDK 7b4f4b1b / engine 44031b02e plus working-tree changes. No engine/runtime transition changes, user model writes, full SDK packaging or push. Graph canvas/Swing and persistence verified; no new 3D preview behavior introduced.

## 2026-11-22 Paired source checkpoint

- Implementation pair: SDK 217d403bc968311e34cb8ab6f5f2bb0ad93c2b7e (master), engine 7b31f949e3bdfb3d1332a6b3abf6034875979869 (dev_fix_lightprobe_issue). Documentation-only commits follow.
- Current sources/tests and prior validation records are collected; no additional full build or full-suite run for this push. SDK generated templates, native libraries, testdata JAR, generated ZIPs and local build counters remain local.
- Fork destinations: lm165678/jmesdk and lm165678/jmonkeyengine. Remote success must be verified after pushing.

## 2026-11-22 分离式 glTF 导入和镜像碰撞

- 从 Project Assets 或 Asset Browser 拖入或粘贴单个 `.gltf` 时，读取 `buffers[].uri` 和 `images[].uri`，按目录布局复制本地 BIN 和图片到导入暂存区。URI 解码与现有 glTF 加载器一致，支持 Godot 的 `%2F`，跳过内嵌数据，外部导入限制在模型目录内，缺失或越界路径在转换前报错。依赖随模型处理，避免单独弹纹理转换框。保留源文件选项包括依赖，项目内已存在但不在本次批次的依赖不会被清理。
- 静态网格含镜像缩放时使用转换专用的几何烘焙，将有符号变换写入碰撞顶点，反射时修正三角形绕序，保持 Minie 缩放为正值。不改渲染网格、编辑器控制器或 Minie；无镜像模型继续走原工厂，盒、球及角色胶囊路径保持原实现。
- Windows JDK25 定向编译通过。GLTF_SIDECARS_AND_MIRRORED_COLLISION_PASS 使用实际 AbandonedSpaceship.gltf 验证从单文件收集一个 BIN 和 24 张纹理、加载、Minie 碰撞生成及 J3O 保存重载，另用正负缩放偏移模型比较射线命中。EXTERNAL_ASSET_IMPORT_PASS 和 EDITOR_PHYSICS_PASS 通过。未运行完整 SDK 的拖放界面及该模型的 GPU 表面卡片烘焙，未构建 SDK。基线 SDK 6687d57d / engine 86a9556b4，无引擎源码改动。

## 2026-11-22 外部模型导入进度窗口

- Asset Browser / Project Assets 共用的外部导入在读取前显示非模态进度窗口，依次显示依赖检查、暂存、模型读取、烘焙、当前纹理、写入 J3O 和发布。转换选项出现时暂时隐藏窗口，确认后恢复，取消或异常时关闭。只有发布和资源刷新完成才显示 Import complete。打开已有资产的进度入口仍沿用原先的去重和窗口流程。
- 用户的 TestGame 暂存目录有 11 张已完成 DDS 和未完成纹理临时文件，原 SDK 日志在此阶段开始关闭模块，尚无 J3O 发布记录。原始 glTF 有六个使用法线贴图且缺 UV0 的片段，导入仍可继续。4152 张表面卡片在 32px 时约 210.8 MiB，预算 64 MiB 自动降至 16px（约 52.7 MiB）。只补反馈，不更改切线、LOD、表面预算、碰撞或 DDS 算法。
- Windows JDK25 定向编译、EXTERNAL_ASSET_IMPORT_PASS 通过。实际 AbandonedSpaceship.gltf 的原生 AWT 测试确认窗口先于选项出现，选项期间隐藏，确认后恢复。未构建或替换 SDK，无引擎源码改动。基线 SDK c4b1926d / 引擎 86a9556b4 加当前依赖。
- SPACESHIP_IMPORT_PASS：RTX 5080 AWT/OpenGL、默认转换选项和已安装 JNI DDS 编码器完成单文件导入，发布 94,319,991 字节 J3O。SPACESHIP_RELOAD_PASS 验证刚体与 24 个外置 DDS 引用。独立测试目录为 build/spaceship-import-check/spaceship-12637236260070702264/assets，用户项目仅只读诊断。

## 2026-11-22 GI Probe Volume 烘焙进度和排队

- GI Volume 的烘焙任务独立于属性面板。选择其他物体、关闭面板或重建面板时继续执行；点回原 Volume 即可查看最新已完成探针轮数或取消。底部 NetBeans 进度条从开始捕获持续到 GI 数据写入及其场景引用提交。完成后仍需保存场景 J3O。
- 依次点击多个 Volume 的 Bake 会按提交顺序排队。每次只运行一个任务；已经排队或正在烘焙的 Volume 不会重复提交。可分别取消等待项或捕获中的任务，已开始保存的任务继续提交。场景切换和移除目标仍受原场景和节点归属校验保护。队列任务沿用提交时的配方，并在开始捕获时快照场景。
- 引擎光照捕获和多次反弹路径无改动。GiBakeJob 首轮捕获关闭已有 GI 的叠加。后续反弹只使用本任务上一轮的完整结果。
- Windows JDK 25 定向编译通过。RTX 5080 原生 AWT/OpenGL 使用两个 Volume 验证面板隐藏后完成并发布、第二项顺序推进、取消等待项不影响当前任务、重开面板恢复进度和 Cancel、取消保留上次数据。回归入口 tools/tests/GiInspectorBakeCheck.java，输出 GI_INSPECTOR_BACKGROUND_PROGRESS_QUEUE_CANCEL_PASS。未构建或替换 SDK。配套基线 SDK 3504301c / 引擎 86a9556b4，无引擎源码更改。

## 2026-11-22 普通 GI Probe Volume 粗层与空间细块流送

- 普通网格 Bake 完成后，后台写入独立的细块资产版本目录；预览保留已有引用至发布完成，避免上传供拆分用的完整网格。发布成功后，场景引用粗层和块目录。保存 J3O 时写入这份引用，游戏资产需包含 GI/Streaming。导出失败保留本次内嵌结果，排队任务等到保存回调后才启动下一项。自适应和表面探针继续走原来的导出路径。
- SceneComposer 的 World Settings / GI streaming 提供预取距离、最大细层驻留探针数和图集 MiB 预算，默认 64、8192、64，0 个细探针使用粗层。Apply 将设置提交给场景并标记待保存；恢复默认或调整运行时预算无需重新烘焙。游戏用配套引擎加载并挂载 J3O 后自动应用。
- Windows JDK25 定向编译及 RTX 5080 原生 AWT 的 GI_INSPECTOR_BACKGROUND_PROGRESS_QUEUE_CANCEL_PASS 通过，覆盖 World Settings 面板提交及 J3O 重载，两个重叠 Volume 独立导出并在重载后保留引用，以及排队、恢复进度和取消。旧场景重叠效果未在完整编辑器中复现。配套引擎基线 86a9556b4、SDK 基线 aea7fdbe 加本改动。未构建或替换 SDK。
- 配套实现提交为引擎 8ba8a08ad 与 SDK 3038dd49。只读核查 TestScene5.j3o 中两份旧压缩资产及解码内容，重放图集分配确认 64 MiB 无法同时容纳，80 MiB 可接纳两份旧资产，无需为了扩容重烘焙。若要使用细块，则应以配套引擎和 SDK 重新普通烘焙并保存。未修改 TestGame 资产。

## 2026-11-24 Lightmap UV2 conversion dialog resources

- Corrected the Editor.ConvertLightmapUv and Editor.ConvertLightmapUvTip keys used by Convert Model. The missing bundle entries stopped the dialog before conversion. Rebuilt the Core module with NetBeans Ant and verified the packaged dialog on the Swing EDT. Unity package extraction, the optional plain J3O snapshot, and Export Unity J3O with Controls remain distinct entries. Plain preview and snapshot material mapping use built-in JME definitions; automatic custom Unity shader translation remains pending.

## 2026-11-24 SPIRV-Cross JNI and GLSL conversion

- Tools / Convert SPIR-V to GLSL invokes the Khronos C API from SDK Core. The Java API selects a SPIR-V entry point, stage and desktop GLSL/GLSL ES version. The SDK does not yet compile Unity ShaderLab/HLSL or generate j3md/j3m from this menu.
- Upstream pinned to 7affe74d77f93a622bb5002789d5332d32e512ee (Vulkan SDK 1.4.328.1). The existing native build matrix checks and bundles the per-target JNI and Apache license in Core release alongside xatlas. Runtime selects the installed library by platform; jme.sdk.spirvCross.library is a test override.
- Win64 was compiled locally with MSVC and staged in jme3-core/release/lib/spirv-cross/windows-x86_64. Java verified desktop/ES output, word order and missing entry diagnostics; glslang validated the emitted text. A separate HLSL fragment named PSMain with separate image/sampler converted successfully. NetBeans menu annotation processing and the six-target workflow schema passed. An experimental macOS ARM64 build passed format/symbol checks only. Other cross-builds were stopped at the Win64 milestone or hit host native process errors. Full SDK packaging and interactive GUI execution were not run; the attempted local Core packaging process did not start. No engine-source change or remote push.

## 2026-11-24 paired local source publication
- Compatible engine implementation is c4b822805d0034b587fd1fcbde30ef1014f65c7d on dev_fix_lightprobe_issue, including Lightmap seam blending, padded fine-probe streaming, mobility fallback and AWT first-presentation tracking.
- SDK includes the per-Geometry UV2 tools, PBR material input forwarding during lightmap baking, green fine/light-blue coarse probe display, first-presentation progress and the recorded physics repairs. User accepted the smoother TestScene2 crop and its local brightness change. Reuse valid UV2 and Probe data and rebake the affected Lightmaps. This publication leaves the reported TAA flicker open.
- Validation is recorded in each feature entry. SDK packaging and installation remain user-owned. Generated archives, extracted libraries/templates and local build version stamps are excluded.

## 2026-11-25 UV2 task progress follows its source scene
- Regenerate and Clear UV2 keep the original scene request and selected subtree. Selecting another object, deselecting, or switching Properties cards in the same scene no longer cancels the operation. Explicit Cancel, scene replacement/close, detached target and stale mesh/subtree checks prevent publishing stale results. Completion still applies one undoable edit to the original target.
- Properties shows preparation, completed/total geometry count, current mesh name and final application. The row underneath the model operation buttons mirrors to a footer when the model card is hidden. xatlas has no in-geometry progress callback and cancellation can take until the current mesh finishes.
- Regenerate UV2 uses a 512-pixel default minimum for a new selection; a Geometry with a higher saved minimum retains that value. A subtree no longer inherits settings from a previously selected Geometry. The minimum remains editable.
- SceneComposer / Baked Lightmaps / Clear Scene Lightmaps removes SDK-baked bindings across the current J3O in one undoable edit. Save to persist. UV2, probe data, authored material textures and on-disk GI assets are preserved. Finish or cancel an active GI bake before clearing. A pending UV edit rejects a changed Lightmap binding as stale. Rebaking replaces bindings for successfully processed receivers with newly generated assets; earlier assets are retained.
- Windows JDK 25 isolated compilation and verify-asset-gi-uv.ps1 -SkipVisual passed with engine 1049475d5 and SDK baseline a16cb9d4 plus these changes. Smoke coverage includes per-Geometry progress, the Swing inspector/footer across card and selection changes, scene replacement cancellation, the default minimum, subtree undo, and clearing/undo/redo/J3O reload. Full SDK packaging and interactive verification in the installed editor were not performed.

## 2026-11-25 Lightmap seam baking option

- In Scene Explorer select GI Light Probe Volume. In Properties / Bake settings use Smooth Lightmap seams directly below Capture shadows. It defaults on and is saved per volume. Bake & Apply snapshots the checkbox for the queued bake, and the result reports on/off when maps were saved. Rebake to change existing Lightmaps and reuse valid UV2. Smooth edge matching does not cover every UV or mesh boundary.
- Paired local engine sources after 1049475d5 supply the boolean bakeField overload and make Static receivers use resident baked Lightmaps at every mesh LOD. Dynamic and LocalDynamic receivers use live diffuse Probe Volume GI. Static receivers lacking a valid resident map do not silently use the live diffuse volume. Export compatible engine sources before user builds SDK.
- Isolated JDK 25 native AWT/OpenGL GiInspectorBakeCheck on RTX 5060 Ti confirmed the default, two volumes with different queued settings, real baked maps and status, reopening, and persisted J3O options. The expanded asset/GI/UV verifier also passed in an isolated output directory. No full SDK build, installation or launch.

## 2026-11-25 Lightmap mip sampling

- SceneComposer / Baked Lightmaps / Use Lightmap mipmaps switches preview sampling immediately and saves with WorldSettings in the scene J3O (default off). Newly baked lightmaps include explicit levels only as far as UV chart and data band boundaries permit. Existing base-only maps continue to display with the original filter and must be rebaked to get mip levels. Toggle leaves bake settings and asset data intact.
- Isolated JDK 25 and RTX 5060 Ti / OpenGL 4.3 GiInspectorBakeCheck passed with the current engine sources, including default off, checkbox changes, dirty state, reopened panel and saved J3O. Engine native Forward/TiledDeferredGPU smoke also verified sampler changes and legacy fallback. Paired sources are engine 111b7dd71 and SDK a16cb9d4 plus local changes. Full SDK build and installation remain user-owned.

## 2026-11-25 Stable transform gizmo dragging at grazing angles

- SceneComposer E rotation uses the picked ring's world axis and freezes the camera/axis frame at mouse-down. For almost edge-on rings it uses a fixed screen tangent scaled by the ring radius. Ordinary views keep ray-plane angular tracking, unwrap through full turns and ignore the unstable radial direction near the pivot. A drag that encounters the plane horizon switches once without a jump. Shift snapping, right-click cancel and one undo on release remain available.
- W uses bounded screen projections for axis and plane drags. Near an edge-on plane, dragging along its projected edge moves the visible direction, and dragging across it moves the collapsed direction. R uses the same frozen axis projection for single-axis scale; drag up to increase scale for an end-on axis. Existing planar scale gestures continue to use their view-facing plane. Chinese toolbar usage is documented in the tool sources.
- Isolated Windows JDK 25 and AWT/OpenGL TransformGizmoSmoke passed, including perspective/orthographic edge-on rotation math, a real picked Z-ring drag with monotonic angle and right-click cancel, near-end-on axis move/scale, planar projection, and existing light-selection/undo tests. Updated a stale directional arrow assertion to account for its already extended shape. Original TestScene5 camera/asset was not opened in the whole SDK.
- Engine baseline 111b7dd71 and SDK baseline a16cb9d4 plus local work. SDK package and installation remain user-owned.

## 2026-11-26 J3M thumbnail HiDPI antialiasing

- J3M MaterialPreviewWidget opts into device-pixel sizing and 2x supersampling on each axis. A multi-resolution icon retains its logical label size and supplies an image matching the monitor scale. Resize and monitor changes request a new preview. Other MaterialPreviewRenderer callers retain the default policy; no 3DViewer or shared preview framebuffer source changed.
- Targeted JDK25 compilation and isolated RTX5080 OpenGL4.3 MATERIAL_PREVIEW_DPI_PASS passed at 100/125/150/200 percent, checking render dimensions, logical icon dimensions, physical variants and blended silhouette pixels. The test also checks that the old constructor does not opt in. Full installed-editor interaction and moving between physical monitors remain unverified. SDK build/install/launch was not performed.
- Source pairing uses the current SDK and engine HEAD shown in this commit's parent history. Local unrelated skin/lightmap edits are retained.

## 2026-11-26 SceneComposer preview near clip

- Camera / Near Plane defaults to 0.01 in the Java spinner and NetBeans form. Opening a scene applies the inspector value to the perspective preview camera on the render thread and preserves its field of view and far clip. Orthographic projection and game cameras are unaffected.
- Isolated JDK 25 Swing and camera math check passed on SDK eaf71114 / engine 497d775fb plus local changes. Full SDK build and launch were not performed.

## 待办：室外渲染完成后的场景制作工具（2026-11-26）

- 前置里程碑：先完成并验收 SkyLight、天空大气、体积雾，再启动本批工作。
- [ ] 完善地形编辑器，沿用本文已有地形待办，优先验证高度与材质画刷、撤销/重做和保存重载。
- [ ] 开发植被画刷，支持选择植被资产、刷入和擦除、密度与坡度约束、随机旋转与缩放。验收成组撤销/重做、J3O 重载和大面积实例化预览。
- [ ] 开发 Scene Explorer 和 3DViewer 多选后的右键 Merge → Instance，沿用本文已有 Merge 待办。按兼容网格和材质分组，保留世界变换，支持整组撤销/重做及 J3O 重载。
- 后续继续 SkyLight、天空大气或体积雾时，验收全部前置功能后再提醒这三项。当前仅登记计划。

## 2026-11-27 Default new J3M material

- SDK New File / Material / Empty Material file now creates a J3M that references Common/MatDefs/Light/PBRLighting.j3md. The template does not set material parameter overrides.
- Isolated JDK 25 loaded the registered template with J3MLoader and confirmed the PBRLighting asset key on SDK 88dcc1a8 plus this edit with engine fc130fc5f. No SDK build or launch.

## 2026-11-27 Sky meshes no longer intercept viewport selection

- The recording showed a click on a visible sphere selecting Sky. SceneComposer now ignores the Sky bucket and explicitly hidden subtrees during viewport picking. Object selection and orbit pivot use the same eligible hit. Select Sky through Scene Explorer to edit it.
- Isolated JDK 25 TransformGizmoSmoke passed the collision fixture (visible model behind sky and hidden geometry, and sky-only empty click) and existing native AWT/OpenGL interaction regressions. Full SDK was not built or launched and the original scene was not modified.

## 2026-11-27 paired local source checkpoint

- Use engine implementation 00aec2ab7 on dev_sky_fog_sytem with this SDK checkpoint on master. It includes the shared opaque velocity pass and the SkyLight/LightProbe mip layout fix. Later engine documentation commits describe validation and the sky/probe comparison.
- This SDK checkpoint includes GBufferPass wording, PBRLighting for new J3M assets and viewport selection that skips sky and hidden meshes. Targeted validations are recorded in the corresponding entries. SDK builds remain user-owned.

## 2026-11-30 Direct rollback of layered Lightmap intensity prototype

- User required restoring the original single-composited-Lightmap implementation and preserving other agents' fixes. ProbeLightmapAssets.java exactly matches its pre-change Git content after newline normalization. Engine contribution arrays, runtime gains and layered shader sampling have been removed. Existing animation, fog, ShaderNode, dependency/audio/selection and other changes remain.
- Apply / Regen using existing Probe data remains pending; no new button or runtime intensity behavior was left by this task. Java 11 core and SDK targeted compilation pass. Eleven old/restored classes match byte for byte. Four TestScene2 runs match all eight RGBA32F TAA phases. The requested <=1-3 FPS tolerance is not verified: repeat baseline timing varies substantially. See ../jmonkeyengine/docs/LIGHTMAP_ROLLBACK_VALIDATION.md for exact files, timing data, native regression checks and the explicit legacy mip-fixture condition. No SDK build/export/install/launch, commit or push was performed.

## 2026-12-02 Legacy Terrain Assets unitypackage compatibility

- SDK implementation: this change on SDK parent 4c6782a3e; compatible engine revision 99f67125407d164fd30454cdc4a5ce066dfa0028. No engine change required.
- Fixed Import Unity Package rejecting GUID/metaData (tar regular-file type 48) in the user-provided Terrain Assets.unitypackage. Legacy binary metadata is preserved byte-for-byte as .unitymetadata; generated .meta files contain the archive group GUID only. Legacy pathname identifier suffixes and pathname-only ancestor folders are supported. Existing tar type, checksum, traversal, duplicate and resource-limit checks remain.
- Import completion reports the legacy limitation: importer settings are preserved, not interpreted. Binary .mat/.prefab conversion still requires Unity text reserialization; successful package extraction does not imply full scene/material conversion.
- Validation: isolated JDK 25 compilation of importer and action passed; UnityPackageImporterSmoke passed legacy suffix/folder/GUID/raw metadata, modern repeat import, traversal cleanup and invalid gzip cases. The actual package was copied to build/unity-legacy-package-check and unpacked there: 122 resource files, 122 raw metadata sidecars and 133 GUID .meta files. Original project assets were not modified.
- No SDK build, export, install or launch. User must rebuild SDK to use the fix; live UI import remains to be checked after that rebuild.
