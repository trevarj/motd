# Third-party notices

## Current distribution

This source tree vendors the pinned arm64-v8a libbox AAR used by the embedded
transport:

- Artifact: `app/libs/libbox.aar`
- sing-box version: `v1.13.12`
- Delivery: main Android application APK
- ABI: `arm64-v8a` only; unsupported ABI variants are not built
- SHA-256: `9feeb74fb1312322dd1eb95e45e47f98d4c69b57ec9298d643a1e8dd076f419e`
- Build manifest: `app/libs/libbox-v1.13.12.manifest`
- Source-build tool: [SagerNet/gomobile](https://github.com/SagerNet/gomobile),
  `v0.1.12` at commit
  `b2c30f47825831593d6980af8191527490f9c968`
- Source archive SHA-256:
  `ecbdc425d07884ba2895985d77a1a5fb9c443f93ceb71acaa894ca7609a4322a`

The build retains the full libbox bridge and Clash command APIs with
`with_utls,with_clash_api,badlinkname,tfogo_checklinkname0`. Unused Naive,
Tailscale, QUIC, WireGuard and gVisor features are omitted. Native linking uses
API-23-compatible Android APS2 relocation packing, not RELR; the application's
minimum Android API remains 26.

## Embedded transport: sing-box / libbox

The embedded VLESS + REALITY transport uses libbox from
[SagerNet/sing-box](https://github.com/SagerNet/sing-box). The pinned upstream
source is sing-box **v1.13.12**, commit
[`1086ab2563320e0da0c23b3a491d8dfa0939dff4`](https://github.com/SagerNet/sing-box/commit/1086ab2563320e0da0c23b3a491d8dfa0939dff4),
with its Android submodule at
[`772879ce9cd37c29e377d4d44d0efee12662948d`](https://github.com/SagerNet/sing-box-for-android/commit/772879ce9cd37c29e377d4d44d0efee12662948d).

sing-box is GPL-3.0-or-later. The exact corresponding-source inputs and a
rebuild procedure are documented in
[third_party/sing-box/README.md](third_party/sing-box/README.md), with pins in
[third_party/sing-box/source.lock](third_party/sing-box/source.lock). Any
release that conveys this AAR must also make the complete source snapshot used
for that release available under GPL-3.0-or-later.

Every GitHub release attaches a deterministic `motd-libbox-source-<tag>.tar.gz`
asset, `SHA256SUMS`, the project `LICENSE`, and a rendered release-specific copy
of this notice. The rendered notice records the archive's actual release URL
and SHA-256; use that copy as the provenance record for a particular APK.

## On-device voice transcription: whisper.cpp

Optional Labs voice transcription builds a CPU-only Android JNI library from:

- [whisper.cpp](https://github.com/ggml-org/whisper.cpp) at commit
  [`642b5d3260e020c2fc6f34a9569d10ddd7672963`](https://github.com/ggml-org/whisper.cpp/commit/642b5d3260e020c2fc6f34a9569d10ddd7672963),
  licensed under MIT, for on-device voice-message transcription.

Every GitHub release attaches the deterministic
`motd-ai-source-<tag>.tar.gz` asset containing the pinned source tree, its
MIT license, motd's native/Kotlin wrapper, and the reproducible build lock.
Imported model weights remain user-owned; motd never includes them in the app
or source asset and does not redistribute them.

## Local text runtime: llama.cpp / GGML

The source-built `:ai-text` module uses [llama.cpp v0.5.0](https://github.com/ggml-org/llama.cpp/tree/7fe450e19305b828c199d602c23a8337aaa1f03b),
commit `7fe450e19305b828c199d602c23a8337aaa1f03b`, under MIT.
Its GGML source and upstream copyright/license notices are retained in
`third_party/llama.cpp/source`; the runtime is CPU-only and has no network JNI API.
Build-info patches apply only to a build-directory copy, not upstream source.
The annotated upstream tag is unsigned; the commit pin is not signature verification.

Retained vendor notices include nlohmann JSON (Niels Lohmann, MIT),
cpp-httplib (yhirose, MIT), xxHash (Yann Collet, BSD-2-Clause), and
rotate-bits (William Casarin, MIT), with their license text in upstream
`vendor/` headers/license files. Upstream source also retains notices for
optional image/audio/subprocess components; those features are not enabled
by this text wrapper. Runtime and vendor licenses must remain in source distributions.

The optional, separately installed instruction artifact is
[Qwen/Qwen3.5-2B](https://huggingface.co/Qwen/Qwen3.5-2B) (Apache-2.0),
quantized by [Unsloth](https://huggingface.co/unsloth/Qwen3.5-2B-GGUF).
The selected `Qwen3.5-2B-Q4_K_M.gguf` revision is
`f6d5376be1edb4d416d56da11e5397a961aca8ae`, length `1280835840` bytes,
SHA-256 `aaf42c8b7c3cab2bf3d69c355048d4a0ee9973d48f16c731c0520ee914699223`.
Weights are not bundled in the app or corresponding-source archive.
Model identity and native/toolchain pins are recorded in
[`third_party/ai/source.lock`](third_party/ai/source.lock).

## QR encoding: ZXing

QR invitation generation and decoding use
[ZXing Core 3.5.4](https://github.com/zxing/zxing/releases/tag/zxing-3.5.4),
copyright ZXing authors, licensed under the Apache License 2.0. Camera frames
remain on-device; no ZXing Android application or remote scanning service is
bundled.

## Brand lettering: Roboto

The outlined lettering in the motd wordmark, lockups, and Wallpaper Workshop
uses Roboto Bold 700 v3.015, copyright 2011 The Roboto Project Authors.
The pinned font is licensed under the [SIL Open Font License 1.1](https://github.com/googlefonts/roboto-3-classic/blob/v3.015/OFL.txt).
See the [brand source pin](docs/assets/brand/README.md) and the
[bundled license](app/src/main/assets/wallpaper-icons/licenses/Roboto-OFL-1.1.txt).
Only the glyph artwork is distributed, not the font binary.

## Generated channel marks: Devicons and Guix

The IRC sprite channel renderer embeds monochrome SVG path data generated from
[devicon v2.16.0](https://github.com/devicons/devicon/tree/v2.16.0)
([MIT](https://github.com/devicons/devicon/blob/v2.16.0/LICENSE)) via
`tools/gen-channel-devicons/`, plus two marks retained from
[Devicons v1.1.0](https://github.com/vorillaz/devicons/tree/v1.1.0)
([MIT](https://github.com/vorillaz/devicons/blob/v1.1.0/LICENSE)). No font
binary is distributed and no icon is loaded from the network.

The `#guix` channel badge is a simplified monochrome derivative of the
[Guix logo](https://commons.wikimedia.org/wiki/File:Guix_logo.svg) by Luis
Felipe López Acevedo, from `guix-artwork.git`, attributed under
[CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/).

## Bundled font: JetBrains Mono

The app bundles the variable-weight upright and italic builds of
[JetBrains Mono](https://github.com/JetBrains/JetBrainsMono), pinned at
release **v2.304**. Copyright 2020 The JetBrains Mono Project Authors
(https://github.com/JetBrains/JetBrainsMono), licensed under the
[SIL Open Font License, Version 1.1](https://scripts.sil.org/OFL).

- Bundled files:
  - `app/src/main/res/font/jetbrains_mono_wght.ttf` (from
    `fonts/variable/JetBrainsMono[wght].ttf`)
  - `app/src/main/res/font/jetbrains_mono_italic_wght.ttf` (from
    `fonts/variable/JetBrainsMono-Italic[wght].ttf`)
- License copy: [`third_party/fonts/jetbrains-mono/OFL.txt`](third_party/fonts/jetbrains-mono/OFL.txt)
- Source archive:
  [`JetBrainsMono-2.304.zip`](https://github.com/JetBrains/JetBrainsMono/releases/download/v2.304/JetBrainsMono-2.304.zip)
- Source archive SHA-256:
  `6f6376c6ed2960ea8a963cd7387ec9d76e3f629125bc33d1fdcd7eb7012f7bbf`

## AndroidX Compose Material Icons

The app retains 137 vector definitions from
`androidx.compose.material:material-icons-extended:1.7.8`, limited to used
properties absent from `material-icons-core`. Only source formatting is changed;
vector geometry and RTL behavior are preserved. Copyright 2025 The Android Open
Source Project, licensed under Apache-2.0.

The [license](third_party/material-icons/LICENSE) and
[source attribution and file digests](third_party/material-icons/provenance.json)
are included in the source tree. The app depends on `material-icons-core`,
not the extended catalog.

## Lucide interface icons

The optional Lucide UI icon set bundles 118 icons from
[`lucide-static` 1.69.0](https://www.npmjs.com/package/lucide-static/v/1.69.0),
from [lucide-icons/lucide](https://github.com/lucide-icons/lucide).
Only this used subset is converted to cached native Compose `ImageVector`
geometry; no SVG parser, font, runtime download, or full catalog is shipped.
The 24-unit viewport, 2-unit round strokes/caps/joins and applicable RTL behavior
are retained. The palette icon retains its upstream filled dots.

- Pinned package: `https://registry.npmjs.org/lucide-static/-/lucide-static-1.69.0.tgz`
- Archive SHA-256: `fc9981e0cac51a0baeaaacf669b6faaa0fbd2427df1b46609a858b6a75df6617`
- [Original SVG subset, source digests and conversion provenance](third_party/lucide-static/provenance.json)
- [Complete upstream ISC and Feather-derived MIT notices](app/src/main/assets/lucide-static-LICENSE.txt),
  retained verbatim and included in the APK assets. Copyright (c) 2026 Lucide
  Icons and Contributors; Feather-derived icons copyright (c) 2013-present Cole Bemis.

## Composer typing trails: BlastIRC

The optional typing trail ports Classic, Motion Blur, Blaze, Lightning, Railgun,
Torpedo, and Pixiedust from [BlastIRC’s vendored Noctalia input control](https://github.com/trevarj/BlastIRC/tree/ab52dba4e0798803e633b2de49a5b89ad18208af/vendor/noctalia/lib/ui/controls).
Copyright (c) 2026 Trevor Arjeski and noctalia-dev, licensed under MIT.
The [MIT notice](app/src/main/assets/composer-torpedo-LICENSE.txt) ships in
the APK assets. The port uses Android Canvas with no upstream runtime.

## Wallpaper Workshop outline artwork

The [version-1 wallpaper catalog](app/src/main/assets/wallpaper-icons/manifest.json)
ships original artwork, selected Lucide outlines (with SVG classes removed),
and monochrome outline derivatives of Tux, the Debian Open Use Logo, NixOS,
Guix, GNU Emacs, and Neovim. The System Crafters emblem is adapted with
permission confirmed by the MOTD maintainer. Each motif lists its source
and license or permission notice. The
[APK-bundled artwork notice](app/src/main/assets/wallpaper-icons/NOTICE.txt)
records upstream authors, changes, and license links; the applicable license
texts are bundled alongside the artwork (the existing Lucide notice is shared).
Other distro or game search references identify themes for original motifs;
they are not bundled third-party logos or claims of endorsement.
