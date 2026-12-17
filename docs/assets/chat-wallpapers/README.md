# IRC wallpaper system

Appearance → Wallpaper → Wallpaper Workshop creates editable, seamless outline patterns.
**Chat Doodles** is the default: irregular clusters of doodles in a wide range of sizes,
with soft theme ink. **Notebook Doodles** and **MOTD Classic** retain their earlier recipes.
**Arcade Doodles** pairs larger gaming doodles with a navy-to-amber gradient.

- **Motifs:** Browse the bundled library by category, search its names and keywords, or import
  your own SVG. Choose **Lead** for the main subjects and **Filler** for the gaps between them.
- **Pattern:** Choose Airy, Balanced, or Dense. Density adds fillers without shrinking the leads
  when fillers are present; without them it changes lead spacing. Overall and fixed motif size
  range from 10% to 800%. A motif in **Auto** varies size and rotation; **Fixed** sets its size
  or angle. **Rotation Only** repeats by turning, not mirroring, the motifs. Kaleidoscope still
  mirrors them. **Freestyle** mixes large drawings, smaller objects, and little accents without
  arranging them in rows. **Line Thickness** ranges from 50% to 300% without moving
  or resizing the motifs. Saved Rings designs render as Scattered.
- **Color:** Use the theme backdrop, a solid color, or a gradient with two to four stops.
  Change stop positions and angle, reverse the gradient, or shuffle colors without moving
  the motifs. Choose theme ink, fixed ink, or **Blend with Background**. An explicit motif
  color takes precedence. Texture sits below the motifs; intensity changes only motif ink.
- **Preview:** Compare against the original or saved design at the same scale. Preview
  with chat bubbles, without messages, or as a repeat with tile edges marked. Try Light and Dark
  before applying, including any readable backing the chat needs.
- **Save and Apply:** Undo draft changes, save an independent copy, or explicitly update a
  linked design. Apply globally or to one conversation. From a channel or DM, open **Wallpaper**
  in the overflow menu. **Inherit** follows the global choice; **None** disables wallpaper
  only for that conversation.

The offline catalog and its licenses live in `app/src/main/assets/wallpaper-icons/`.
Picked SVGs must be self-contained UTF-8 outlines of at most 16,384 bytes. Solid fills,
scripts, external references and unsupported SVG features are rejected. The app owns
validated SVG bytes rather than provider URLs. Share or export a `.motd-wallpaper.json`
file to transfer one editable design and its referenced SVGs. Import opens a preview and
does not apply the design. These files contain no chat assignments, photos, or other
settings. Configuration backups also carry explicit chat choices by network and chat identity.

Freestyle repeats every 896dp in chat and full previews; other layouts repeat every 512dp.
Starter and artwork cards use smaller repeats.
Theme backgrounds use the guarded MOTD gradient (black in AMOLED). Custom gradients
span the viewport rather than repeating with the tile. Solid backgrounds preserve opaque sRGB.
Packing uses circles that enclose each SVG's visible strokes, with clearance across
both seams and at corners. Leads keep their layout anchors. The widest gaps can
fit medium copies of Auto-sized leads; Auto fillers fit to the remaining space
and can shift slightly to fit better. After placement, up to two refinement passes
use a small raster of the actual strokes to move fillers into the largest visible gaps.
Finally, a wrapped stroke mask lets fillers grow into the space between outlines.
Auto fillers may try a radius up to 25% larger than their initial target, subject
to the same maximum radius and clearance. Vector outlines are checked for overlap
independently of the tile's output resolution.
Fixed sizes are never enlarged past their setting. Freestyle places large drawings first,
then fits smaller motifs and accents around them. Chat Doodles preserves its exact
arrangement when you change color, intensity, or line thickness. Editing the layout
or motif choices rebuilds the arrangement from the selected settings.

## Workshop proofs

Render native phone crops, 3×3 repeats, offset joins, and editable recipes without
changing a bundled design:

```sh
nix develop -c bash tools/wallpapers/proof-workshop.sh
nix develop -c bash tools/wallpapers/proof-workshop.sh arcade-dusk
nix develop -c bash tools/wallpapers/proof-workshop.sh --stroke-study
```

Open `build/wallpaper-previews/workshop/index.html` for the gallery. Use `--all` for
all bundled starters, or pass starter IDs and `.motd-wallpaper.json` paths to choose
the proofs. Inspect the joins in the repeated ink separately from the non-repeating
gradient. Check that lettering still reads at phone size.

Historical PNG studies and source atlases are separate from the app's pattern renderer.
The legacy generator writes finished studies to `build/wallpaper-previews/legacy-finals/`
by default, and the historical gallery reads them there:

```sh
nix develop .#sprite-studies -c node tools/wallpapers/generate-wallpapers.mjs --preview
nix develop .#sprite-studies -c node tools/wallpapers/generate-wallpapers.mjs --check
```

The global Appearance sheet still offers None, the five scenic wallpapers, and photo import.
Import/Change copies a validated image into private storage. Photo intensity controls image
opacity, not the retained wallpaper underneath. Remove returns to that retained choice.
Cancelling or a failed import preserves the current image. Photos and their filenames never
travel in configuration backups.
