---
name: motd
description: A familiar Android chat interface for modern IRC.
colors:
  ayu-light:
    primary: "#FF8F40"
    secondary: "#86B300"
    tertiary: "#55B4D4"
    surface: "#F8F9FA"
  ayu-dark:
    primary: "#E6B450"
    secondary: "#AAD94C"
    tertiary: "#39BAE6"
    surface: "#0B0E14"
  neutral-reading:
    light: "#171717"
    dark: "#F5F5F5"
  true-black: "#000000"
typography:
  display-large: { fontFamily: sans-serif, fontSize: "57px", fontWeight: 400, lineHeight: "64px", letterSpacing: "-0.2px" }
  headline-small: { fontFamily: sans-serif, fontSize: "24px", fontWeight: 400, lineHeight: "32px", letterSpacing: "0px" }
  title-large: { fontFamily: sans-serif, fontSize: "22px", fontWeight: 400, lineHeight: "28px", letterSpacing: "0px" }
  title-medium: { fontFamily: sans-serif, fontSize: "16px", fontWeight: 500, lineHeight: "24px", letterSpacing: "0.2px" }
  title-small: { fontFamily: sans-serif, fontSize: "14px", fontWeight: 500, lineHeight: "20px", letterSpacing: "0.1px" }
  body-large: { fontFamily: sans-serif, fontSize: "16px", fontWeight: 400, lineHeight: "24px", letterSpacing: "0.5px" }
  body-medium: { fontFamily: sans-serif, fontSize: "14px", fontWeight: 400, lineHeight: "20px", letterSpacing: "0.2px" }
  body-small: { fontFamily: sans-serif, fontSize: "12px", fontWeight: 400, lineHeight: "16px", letterSpacing: "0.4px" }
  label-large: { fontFamily: sans-serif, fontSize: "14px", fontWeight: 500, lineHeight: "20px", letterSpacing: "0.1px" }
  label-small: { fontFamily: sans-serif, fontSize: "11px", fontWeight: 500, lineHeight: "16px", letterSpacing: "0.5px" }
rounded:
  grouped-bubble: "6px"
  tag: "8px"
  compact: "12px"
  card: "16px"
  bubble: "20px"
  composer: "28px"
spacing:
  inline-gap: "2px"
  small-gap: "4px"
  card-gutter: "8px"
  card-inset: "12px"
  page-gutter: "16px"
components:
  filled-button: { typography: "{typography.label-large}", height: "40px", padding: "8px 24px" }
  tonal-button: { typography: "{typography.label-large}", height: "40px", padding: "8px 24px" }
  outlined-search: { typography: "{typography.body-large}", rounded: "{rounded.tag}", height: "56px" }
  metadata-pill: { typography: "{typography.body-medium}", rounded: "{rounded.compact}", padding: "4px 8px" }
  settings-top-bar: { typography: "{typography.title-large}", height: "64px" }
  settings-navigation-row: { typography: "{typography.body-large}", height: "48px" }
  chat-card: { typography: "{typography.title-medium}", rounded: "{rounded.card}", padding: "10px 12px" }
  comfortable-bubble: { typography: "{typography.body-large}", rounded: "{rounded.bubble}", padding: "6px 10px" }
---

# Design System: motd

## Overview

**Creative North Star: "The Modern IRC App"**

motd looks and behaves like an Android messenger. Chat names and messages lead; network, connection, and protocol detail is visible where it helps someone act. Settings group related decisions without putting the weight of a dashboard behind every control.

The interface is calm and familiar. Personality belongs to the matte ceramic mark, conversation avatars, palettes, and wallpapers. Familiar Android controls use quiet styling that keeps the action clear. This records the incumbent app, not a new identity.

**Key Characteristics:**

- Native Material 3 controls, semantic colors, and visible state.
- Readable conversations from compact IRC rows to grouped bubbles.
- Tonal layers first; blur and lift only where controls sit over content.

## Colors

Use the active `MaterialTheme.colorScheme` and motd's semantic roles. The frontmatter's Ayu Light and Dark values are source swatches for the existing [showcase captures](screenshots/), not defaults, a replacement palette, or the complete rendered schemes. The legacy fallback accent trio is not a palette direction for new work. The preferred neutral inks and true-black base document current behavior, not colors to hard-code in components.

- **Primary:** main actions, unread counts, and the active conversation cue. Use the paired on-color on filled controls.
- **Secondary:** selected utility rows and tabs use `secondaryContainer` / `onSecondaryContainer`; received bubbles also use a secondary container. Selection needs its native indicator and semantics.
- **Tertiary:** reserve tertiary *utility fills* for settings-search targets. Tertiary notice and action bubbles are content, not utility chrome. Use semantic warning and error roles for attention, not decorative accent fills.
- **Neutral:** chat-list rows and canvas share `surface`; utility canvases and resting utility bars use `surfaceContainerLowest`. Grouped panels and menus use `surfaceContainerLow`; neutral value pills use `surfaceContainerHigh`. An unread card is a 20% blend from surface toward `primaryContainer`, not a second selection state.

**The Active Palette Rule.** Device colors alone can use Material You on Android 12+ when enabled. Light and dark slots can hold different built-in or custom palettes. Match text to theme, palette readability corrections, and dark-only true black are independent. True black changes the base surfaces, not every raised layer. Use legible foregrounds against the painted fill, including translucent overlays; do not rewrite authored palette data to solve a local contrast problem. Normal bubble text targets 7:1 and dimmed bubble text 4.5:1.

Sources: `@app/src/main/kotlin/io/github/trevarj/motd/ui/theme/MotdTheme.kt`, `@app/src/main/kotlin/io/github/trevarj/motd/ui/theme/ThemeSchemes.kt`, `@app/src/main/kotlin/io/github/trevarj/motd/ui/theme/ExpandedThemes.kt#AyuLightScheme`.

## Typography

Use the selected platform or app font across the Material 3 scale. The frontmatter records a subset of the pinned, unscaled Material 3 base, not a new set of styles. Its `px` unit represents `sp` for portable previews; spacing and shape `px` represent `dp`. Compose stays in native units. The platform sans is the default; optional faces include bundled JetBrains Mono (400/500/700) and imported faces, with platform fallback.

- Use `titleLarge` for utility top bars, `titleMedium` for conversation names, and a section heading role rather than sizing heading text by eye. The chat-list wordmark is a title, not a display heading.
- Use `bodyLarge` in messages, `bodyMedium` in chat-list previews, and `bodySmall` for supporting descriptions. Unread cards strengthen the title and preview; read previews stay subordinate but legible.
- Use label roles for compact metadata, controls, and timestamps. Chat-list timestamps use tabular figures and align with the title line.

**The Density Is Not Type Size Rule.** UI and conversation size each default to 100% and range from 80% to 140% in 5-point steps. Both still honor system scaling. Changing conversation density changes layout, not the message-body role.

Sources: `@app/src/main/kotlin/io/github/trevarj/motd/ui/theme/MotdTheme.kt`, `@app/src/main/kotlin/io/github/trevarj/motd/ui/theme/AppFonts.kt`, `@app/src/main/kotlin/io/github/trevarj/motd/ui/chatlist/ChatListRowItem.kt`.

## Layout

Settings are centered at a maximum of 720 dp, with 16 dp side gutters, 12 dp vertical page padding, and 12 dp between groups. Chat cards use 8 dp side and 2 dp vertical outer gutters and a 12 dp inner side inset. Keep decorative icon size separate from the 48 dp minimum interactive target.

Chat adapts to the safe content width: single pane below 720 dp, then a 280 dp list beside detail. From 840 dp, the list resizes between 280 and 420 dp, starts at 320 dp, and leaves 420 dp minimum for detail plus the 12 dp divider. Use measured window and keyboard insets, not device names or fixed screen dimensions. Preserve Android Back, RTL, and visible keyboard focus.

Comfortable uses grouped bubbles; Compact uses inline `nick: text` rows; Two-line puts the avatar, nick, and time above the message in a compact rounded sender turn. These are three layouts, not three font sizes. The message-spacing setting changes vertical gaps, not the body role or horizontal measure.

Keep messages from the same sender close and give new turns more space: 2 dp in Compact, 4 dp in Two-line, and 8 dp in Comfortable at default spacing. A date, unread marker, or history divider starts a fresh turn without a second gap. Compact puts time beside the first line; Two-line keeps time at the trailing edge of the sender header and aligns continuation bodies with the nickname. Comfortable counts the avatar column as part of the bubble's available width and leaves space on the opposite edge.

Sources: `@app/src/main/kotlin/io/github/trevarj/motd/ui/settings/SettingsComponents.kt`, `@app/src/main/kotlin/io/github/trevarj/motd/ui/nav/ChatWorkspace.kt`, `@app/src/main/kotlin/io/github/trevarj/motd/ui/theme/Spacing.kt`.

## Elevation & Depth

**The Tone First Rule.** Separate resting layers with semantic fills and readable dividers, not shadows. Native overlays may lift; conversation shadows are optional and off by default. Where chat-list chrome replays scrolled content, the blur belongs to the backing, never the text, badges, or system glyphs. The default chat-list backing uses a 32 dp blur and a 60% tint; Android API 26–30 uses the unblurred tint.

When enabled, Comfortable bubble shadows use 2 dp elevation; embedded content uses 1 dp.

Use `MotdMotion` for state feedback. Use bounded, directional motion to show which surface opened: a full-width drawer for phone conversations, a short push for utility pages, and a detail-only cue when the conversation list stays beside the chat. Selection and disclosure can move their own controls; incoming data and reading surfaces should not replay those cues. Honor the Android animator scale and keep scenic wallpaper events sparse and localized.

Sources: `@ARCHITECTURE.md`, `@app/src/main/kotlin/io/github/trevarj/motd/ui/theme/Motion.kt`, `@docs/assets/chat-wallpapers/README.md`.

## Shapes

Use the shared radius vocabulary: compact tags, soft utility panels and chat cards, larger message bubbles, and a capsule for the composer. The sender-facing corner of a grouped Comfortable bubble tightens. Channels default to rounded-square avatars and queries to circles. Use the user's independent input, avatar, card, media, and bubble options rather than flattening them into one global radius. Keep the ceramic mark's shading, including monochrome exports; see the [brand asset guide](docs/assets/brand/README.md).

Two-line mention rails run straight along the leading edge, with flat ends where the backing corners begin. Adjacent mentions in the same sender turn join flush; at a square join with an unmentioned row, the rail stops 2 dp short. On translucent backings, the contrast keyline follows the same straight span.

Source: `@app/src/main/kotlin/io/github/trevarj/motd/ui/theme/Shapes.kt`.

## Components

- **Buttons:** use native filled buttons for primary actions, filled tonal or outlined buttons for secondary actions, and text actions in dialogs. The standard filled button has a 40 dp visible minimum, within the native touch-target treatment. Keep the Material focus, disabled, and ripple behavior; use `UiIcon` so the selected Material or Lucide family applies.
- **Fields and navigation:** use `EmojiOutlinedTextField` for labeled outlined inputs with native focused, disabled, and error states. The settings top bar has a labeled back affordance and context title. Use native scrolling and inset behavior, not CSS dimensions copied back from the specimens.
- **Settings rows and pills:** use `SettingsGroup` and `SettingsNavigationRow` for icon, medium-weight title, supporting text, and mirrored chevron as one action. Dividers align under the text in icon-led groups. Use `MetadataPill` only for short, wrapping, noninteractive values; leave addresses, fingerprints, and security disclosures in readable text. Mute disabled action labels without losing their explanations.
- **Chat cards:** show the conversation name before metadata. Keep previews on one line; let names wrap up to two lines at large text sizes, cap network, sender, and time widths, and let count badges stack. Do not equate history activity with unread counts. Keep active, selected, read, and unread states distinct.
- **Message bubbles:** Comfortable places received and self messages on opposing edges and caps bubble width at 560 dp. Two-line keeps both directions aligned to the same grid: inset the backing 4 dp on each side, round the outer corners of the sender turn to 12 dp, and keep continuation joins flush. The inset changes only paint, not text placement or individual message actions. Both use the same send travel to their own landing positions. Preserve avatar and wallpaper controls, the configured body size, and text-to-fill contrast.
- **IRC actions (`/me`):** All three layouts use the same static, solid four-point star, with a contrast keyline when wallpaper shows through. The mark stays out of selection and accessibility labels. The bold upright nick and italic body form one wrapping sentence without a colon or separate header. Comfortable keeps its optional inline avatar. Ordinary actions have a subtle tertiary backing and no rail; mentions retain their layout’s attention treatment.
- **Two-line borders and mentions:** A faint one-dp outline around each sender turn has no horizontal lines at flush joins. Message layout can disable it globally or per chat. Mentioned PRIVMSG, NOTICE, and ACTION keep their ordinary backing and add the same contrast-fitted 3 dp rail at the logical leading edge. Actions use a standalone 12 dp rounded backing at the same 4 dp inset. A soft band sweeps behind an alerting mention once on live arrival in the followed chat or when it first comes into view unread. Previously read mentions, silent highlights, and reduced motion keep just the rail.
- **Sender names:** When Colored nicknames is on, a custom nickname color wins over the sender’s live IRC profile color, then the active nickname palette is the fallback. Apply the profile color only to the sender label, and fit it against the painted backing. Leave avatars, message text, and mention rails unchanged.
- **Message timestamps:** Keep them quieter than body text in every layout, with at least 4.5:1 contrast against the resolved backing. Preserve the delivery icon's ink.

Sources: `@app/src/main/kotlin/io/github/trevarj/motd/ui/components/EmojiFields.kt`, `@app/src/main/kotlin/io/github/trevarj/motd/ui/components/MetadataPill.kt`, `@app/src/main/kotlin/io/github/trevarj/motd/ui/components/MessageBubble.kt`.

## Do's and Don'ts

### Do

- **Do** pair semantic fills with their foregrounds and verify actual painted contrast in light and dark.
- **Do** test large text on a compact window and in split view; navigation and actions must stay usable.
- **Do** keep chrome familiar and give character to the existing artwork and user choices.

### Don't

- **Don't** turn an example palette or legacy fallback color into a hard-coded brand requirement.
- **Don't** use a value pill as a button, or communicate selection or errors by color alone.
- **Don't** replace themed matte ceramic marks with flat silhouettes or apply neutral export treatment to in-app and launcher artwork.
