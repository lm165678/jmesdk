# Local Mars Environment template

The user-provided Mars Environment v1.5 package can be converted without an
installed or activated Unity Editor. The conversion reads named archive payloads
and Unity serialized TerrainData; it never executes package scripts or shaders.

## Prepare and use

1. Install `tools/terrain/requirements-mars.txt` in a Python 3.10+ environment.
2. Run `python tools/terrain/prepare-mars.py --package "<Mars Environment v1.5.unitypackage>"`.
   The bundled Compressonator CLI is used on Windows; on another platform supply
   a compatible executable with `--compressor`. Preparation is not an SDK build.
3. Refresh the engine export with the optional terrain macro-map parameters,
   then build SDK yourself. The agent does not build or start SDK.
4. Create terrain, choose Heightmap → Built-in template → Mars environment (local).
   The choice appears only when all local resources exist at module startup.
5. For the original 1200-unit width, use 1024 quads and spacing 1.171875 for an
   overview; use Custom 4096 quads and spacing 0.29296875 to retain the original
   height sampling. Height gain 1 preserves the source proportions at that width.
   High-resolution creation uses substantially more CPU memory and mesh data.
6. The final wizard page controls editable coverage resolution, separately from
   mesh resolution. The source coverage is 4096²; selecting 512 resamples it to
   512². Use 2048 or 4096 when detailed material boundaries matter.
7. Select one of the three Surface layers and Paint. Project-owned textures and
   editable weight PNGs are saved with the normal terrain material references.

## Conversion and limitations

The original serialized asset is Unity 5.0.2f1, with 4097² height samples,
1200×1200 horizontal units and a 100-unit height normalization scale. This is
not a 65-km world. Its X-major payload is transposed for jME's Z-major height
buffer. Unique maps and repeated maps reflect their image rows and tangent Y
together to match jME terrain UV direction. Source height.bmp and unique normal
gradients were used to diagnose orientation; this is specific to this pack,
not a claim that arbitrary Unity terrain versions share this layout.

Three 2K layer sets retain color, RGB normals, source alpha as microheight, and
an explicitly approximate nonmetallic PBR surface. Original Blinn-Phong gloss
does not provide measured PBR roughness; conversion chooses roughness
`0.92 - 0.2 * sourceAlpha`, neutral AO and metallic zero. The source cliff XY
projection becomes terrain triplanar mapping. Initial RGB coverage is normalized
and stays paintable. Normalized blending does not reproduce the source shader's
alpha-assisted custom color blend exactly. The unused fourth coverage channel
starts at zero; the editor can add further layers normally.

The 4K global color map and tiled sand-color modulation are combined in linear
space, then encoded as sRGB DDS. The 4K whole-tile RGB normal remains separate
from layer detail normals. TerrainColorMap and TerrainNormalMap use mesh UVs;
layer maps retain their own world tiling (20/10/20 units). Macro maps stretch
with terrain resizing and do not regenerate after sculpting. Disable/reduce
TerrainNormalMapStrength if later sculpting diverges from the baked source.
POM, stochastic detiling, procedural macro tint and distance dual-scale are off
in this preset. It does not add tessellation, overhangs or vegetation meshes.

The source Unity sky, particles, camera, lights, ambient setup and post effects
are not imported into a newly created scene. Therefore this conversion preserves
source terrain information but does not claim identical final Unity appearance.

## Local ownership

All source-derived pixels, height data, preview, manifest and notice are under
`jme3-terrain-editor/src/com/jme3/gde/terraineditor/templates/local-mars/`, which
is Git-ignored. No redistribution permission has been established. The public
fork can carry conversion/integration code, but not these source-derived assets.
The generated manifest records the input package hash and DDS hashes.

Project copies go to Textures/TerrainTemplates/local-mars-v1. Editable coverage
goes to Textures/terrain-alpha. Do not publish local SDK distributions or example
projects containing these pixels without the relevant asset rights.

## Validation

`tools/verify-terrain-templates.ps1` compiles isolated editor sources, runs EDT
wizard checks and native OpenGL DDS/material/J3O checks; it does not build SDK.
Native diagnostics may require a valid native extraction directory on Windows.
See DEV_HANDOFF.md for actual runs and remaining limitations.
