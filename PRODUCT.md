# Product

<!-- impeccable:product-schema 1 -->

## Platform

android

## Users

The primary users are people already active on IRC who want to keep up with
existing communities from Android. They need to catch up after time away, notice
what needs a response, and participate in channels and direct messages.

## Product Purpose

Bring IRC up to par with popular messaging apps. Make catching up, replying,
searching, and sharing feel as natural on Android as they do in a modern
messenger, without asking communities to leave their IRC networks.

## Positioning

motd is a native, Google-free IRC client with a familiar, Telegram-style chat
interface. It connects directly to IRC servers or through a bouncer. It
negotiates IRCv3 capabilities automatically: users on supported networks get
richer features such as paged history and synced read markers, while a plain
network remains usable with local history and a persistent connection.

## Operating Context

- A single chat list brings together channels and direct messages across
  networks. Folders, unread filters, mentions, and search help people find where
  to pick up.
- First run supports direct IRC and soju or ZNC bouncers. soju can expose multiple
  upstream networks from one bouncer connection. Users bring their own server
  or bouncer credentials when required.
- Background delivery uses UnifiedPush with a compatible setup, or a persistent
  socket managed by an Android foreground service.

## Capabilities and Constraints

- The app supports Android 8.0 and newer on 64-bit ARM. It ships without Google
  services; push uses UnifiedPush, not Firebase Cloud Messaging.
- Replies, reactions, typing, history retrieval, and cross-device read state
  depend on the relevant server or bouncer capabilities. Local history, search,
  and read state must not be presented as server-backed or cross-device sync.
- Appearance supports independent light and dark palettes, shareable palettes,
  and separate text readability controls. Device colors use Material You where
  supported.

## Brand Commitments

The product name is `motd`; its ceramic speech-bubble mark carries an IRC
slash-command cue. Keep themed matte ceramic for in-app and launcher artwork.
Neutral splash, README, and distribution treatments preserve the ceramic
shading and do not replace the themed artwork. Asset sources and boundaries are
recorded in [the brand asset guide](docs/assets/brand/README.md).

## Evidence on Hand

- The [README](README.md) documents current features, connection choices, and
  distribution. [Showcase captures](screenshots/) show the chat list,
  conversation, and attachment chooser in Ayu Light and Dark. They are published
  examples, not proof of the current build's rendering.
- The project ships under [GPL-3.0-or-later](LICENSE), with releases through
  F-Droid and GitHub. The community is [`#motd` on
  Libera.Chat](https://web.libera.chat/#motd).

## Product Principles

1. Close concrete gaps with modern messengers while keeping the user's existing
   IRC networks and communities.
2. Keep everyday chat familiar. Put protocol detail and controls where people
   need them, rather than making everyone manage them by default.
3. Treat plain IRC as a usable baseline. Enable richer behavior when supported
   and make unavailable features, local-only state, and sync limits explicit.

## Accessibility & Inclusion

Preserve Android font scaling, screen-reader semantics, keyboard access, and
reduced-motion behavior. Light and dark themes and user-selected palettes must
retain readable text and identifiable controls.
