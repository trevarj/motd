---
name: motd-chat-wallpapers
description: "Generate, prompt, or review MOTD chat wallpaper artwork: Wallpaper Workshop patterns, matching day/night scenic art, and historical motif-atlas studies. Not for logos, IRC avatars, or unrelated desktop wallpapers."
license: MIT
compatibility: "Requires a MOTD checkout; composition uses its pinned Nix sprite-studies shell (Node 22 and ImageMagick). Image generation requires an actually available imagegen tool."
---

# MOTD Chat Wallpapers

## Locate the contract

Set `MOTD_ROOT` to the verified MOTD repository root and run commands there.
Read its project guidance before changing artwork. Choose the right path:

- **Current patterned wallpaper:** [Wallpaper Workshop](../../../docs/assets/chat-wallpapers/README.md)
  renders patterns from SVG motifs and saved designs, not finished PNG tiles.
  Start with `app/src/main/assets/wallpaper-icons/` and `WallpaperPatternTile.kt`.
  Wrap complete motifs across both axes and corners; prove every join with a
  repeated tile at phone size. Padding or cropping cannot repair a seam.
  Preserve the approved dense mix of medium doodles, small motifs and tiny accents.
- **Scenic wallpaper:** use the [scenic design plan](../../../tools/wallpapers/scenic/revision-02/design-plan.json).
  Plan the animation surfaces before generating a full scene. Keep day/night
  geometry identical. Animate named light, water and star elements with authored
  pixel frames and palette states. Do not warp, displace, roll or crossfade raster
  patches, add scanlines, or simulate motion with synthetic overlays.
  Keep normal playback subtle and very rare: long still intervals, one localized
  event at a time. Provide a labeled event-preview trigger; inspect each triggered
  event at phone size. Pixel differences alone do not prove convincing motion.
  Do not accelerate production playback for review.
- **Custom photo:** preserve the private validated copy, full-color crop and
  intensity control; exclude local images and filenames from backups. Do not tile
  or tint the photo. Failed import or cancellation must preserve the current image.
- **Historical PNG atlas study:** use the process below. It produces study
  exports for the gallery; it does not register a new pattern in the app.

## Historical atlas sources

- `tools/wallpapers/production-prompts.json`: use `periodicAtlasGeneration.themes`
  and `.details` for current prompts; top-level `themes` preserves historical full-tile prompts.
- `tools/wallpapers/prototype-prompts.json`: original Retro Chat/Memes studies;
  Study 02 was selected. `references/` holds approved references, `sources/` historical masters,
  and `atlases/` current inputs, all under `tools/wallpapers/`.
- `tools/wallpapers/generate-wallpapers.mjs` owns extraction, density, wrapping, and export.
  `docs/assets/chat-wallpapers/README.md` describes rendering/import; prefer actual script semantics.
- `output/imagegen/` contains logo/avatar studies, not the canonical wallpaper prompt corpus.

## Generate motifs, not a finished repeat

Reuse the closest saved atlas prompt and reference; retain distinctive subjects
and accurately spelled requested text (especially MOTD's logo and `/motd` wordmark).
Adapt this single template; replace the theme and all sixteen subject slots:

```text
Use case: stylized-concept.
Asset type: transparent motif atlas for a seamless MOTD Android chat wallpaper.
Theme: [THEME]. Create a precise 4 by 4 atlas of exactly 16 SEPARATE COMPLETE motifs, one intact recognizable motif per cell, in reading order.
Subjects: [01]; [02]; [03]; [04]; [05]; [06]; [07]; [08]; [09]; [10]; [11]; [12]; [13]; [14]; [15]; [16].
Style: playful hand-drawn crisp thin rounded MONOCHROME BLACK OUTLINE doodles, legible at phone size, varied silhouettes, sparse internal detail, no heavy solid masses.
Each motif centered in its evenly spaced cell with at least 15 percent genuinely transparent margin on EVERY side. Keep all contours complete and wholly inside the cell, including cables, tails, and text.
Actual transparent RGBA background, gutters, and outlined interiors; BLACK INK ONLY. No white fills, opaque background, checkerboard pixels, paper, texture, shadows, shading, gradients, color, grid lines, cell borders, labels, watermark, UI mockup, overlap, clipping, or art touching cell boundaries. Text only where explicitly specified as a subject; spell it exactly.
Output only the isolated motif atlas. Do not pack a dense wallpaper or attempt seamless edge wrapping; the deterministic compositor will do that.
```

If imagegen is unavailable, provide the adapted prompt, reference/input paths,
and composition/integration handoff; explicitly say no image was generated.
Never invent generation calls, files, dimensions, or successful checks.
With imagegen, save the actual output as `tools/wallpapers/atlases/<theme>.png`;
inspect real alpha and all 16 cells, not a checkerboard-looking proof. Record native dimensions.
Reject opaque/checkerboard backgrounds, white-filled interiors, cut motifs, or missing cells;
do not ship a superficially repaired full-tile image in place of an atlas.

Reuse `atlases/details.png` and its saved prompt for tiny accents unless the
theme supplies its own (System Crafters does). The compositor packs a seeded,
irregular mix: all 16 unique motifs, at least 130 major and 100 tiny placements,
with three-pixel toroidal ink clearance. Imagegen must not create a sparse final
layout, giant centerpiece, or grid; shared details plus composition supply density.

## Pinned export and proof commands

Set `THEME` to a registered hyphenated ID (e.g. `deep-space`); new study IDs
belong in `builtinNames`. Only `--check` and `--preview` are supported.

```sh
cd "$MOTD_ROOT"
# Existing, unchanged study: byte-check and write proofs without replacing the export.
nix develop .#sprite-studies -c env WALLPAPER_THEME="$THEME" node tools/wallpapers/generate-wallpapers.mjs --check --preview
# Changed/new atlas: replace the study export and write proofs; not read-only.
nix develop .#sprite-studies -c env WALLPAPER_THEME="$THEME" node tools/wallpapers/generate-wallpapers.mjs --preview
# After inspecting those proofs: recompute and byte-check the study PNG.
nix develop .#sprite-studies -c env WALLPAPER_THEME="$THEME" node tools/wallpapers/generate-wallpapers.mjs --check
# Export without proofs, when requested.
nix develop .#sprite-studies -c env WALLPAPER_THEME="$THEME" node tools/wallpapers/generate-wallpapers.mjs
```

Omit the entire `env WALLPAPER_THEME="$THEME"` segment to process all registered themes.
Do not overwrite unrelated/user-edited assets. There is no preview-only candidate
mode: `--check --preview` fails on stale/missing exports before writing that theme's
proofs; `--preview` without `--check` replaces exports after validating requested themes.
Inspect `build/wallpaper-previews/export-qa/<theme>-3x3-white.png`, `-3x3-dark.png`,
and `-offset.png`: all horizontal/vertical joins and four-way corner joins must
continue whole contours, with no mismatched halves, blank corridors, visible grid,
touching ink, or giant motifs. Check legibility and dense varied scale at phone size.
The script independently compares every 3×3 pixel and verifies decoded PNG alpha;
this complements, not replaces, visual review. Do not copy opaque proof PNGs into assets.

## Study export and handoff

The study export is a lossless 2048×2048 black/8-bit-alpha indexed PNG, RGBA when decoded, with
the approved alpha unchanged. The pinned Node encoder uses alpha as the 8-bit
palette index, 256 black RGB entries, exact tRNS values 0..255, filter-zero scanlines,
level-9 deflate and standard CRC32 from `node:zlib`. Do not quantize the palette.
The default target is `build/wallpaper-previews/legacy-finals/<theme>.png`;
`WALLPAPER_OUTPUT_DIR` overrides it. Leave it unset for the historical gallery.
Register a new study in `tools/wallpapers/gallery/server.mjs` as well as the
generator. The gallery reads finals by registered filename; drafts need an
entry in `build/wallpaper-previews/manifest.json`, not an export-qa proof.
Do not copy study exports into app assets or add a `ChatWallpaperPreset` for
an atlas. For app changes follow the Workshop, scenic or photo path above.

Record exact used prompts, tool, references, atlas path, and actual native size in
`production-prompts.json` under `periodicAtlasGeneration`; preserve historical prompts,
studies, and masters. Report generated versus handoff-only artifacts and only checks actually run.
