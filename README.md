<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/assets/brand/motd-lockup-dark.png">
    <img src="docs/assets/brand/motd-lockup-light.png" alt="motd" width="420">
  </picture>
</p>

<p align="center"><strong>A native Android IRC client with a Telegram-style chat UI.</strong></p>

<p align="center">
  <a href="https://github.com/trevarj/motd/releases/latest"><img src="https://img.shields.io/github/v/release/trevarj/motd?logo=github" alt="Latest release"></a>
  <a href="https://f-droid.org/packages/io.github.trevarj.motd"><img src="https://img.shields.io/f-droid/v/io.github.trevarj.motd?logo=fdroid" alt="F-Droid version"></a>
  <a href="https://github.com/trevarj/motd/releases"><img src="https://img.shields.io/github/downloads/trevarj/motd/total?logo=github" alt="GitHub downloads"></a>
  <a href="https://github.com/trevarj/motd/actions/workflows/ci.yml"><img src="https://github.com/trevarj/motd/actions/workflows/ci.yml/badge.svg" alt="CI status"></a>
  <a href="LICENSE"><img src="https://img.shields.io/github/license/trevarj/motd" alt="License: GPL-3.0-or-later"></a>
  <a href="https://web.libera.chat/#motd"><img src="https://img.shields.io/badge/IRC-%23motd_on_Libera.Chat-5555ff" alt="#motd on Libera.Chat"></a>
</p>

motd is built in Kotlin with Jetpack Compose and Material 3. It speaks IRCv3
and works best paired with a [soju](https://soju.im) bouncer — capabilities are
detected over CAP and enabled automatically — but it connects fine to plain
networks too, falling back to local-only history and a persistent socket.

- [Screenshots](#screenshots)
- [Features](#features)
- [Install](#install)
- [Connecting](#connecting)
- [Development](#development)
- [Community](#community)
- [License](#license)
- [Donations](#donations)

## Screenshots

Previews follow your color scheme. Open either theme at full size below, or
[see motd in motion](https://trevs.site/motd/).

<table>
  <tr>
    <th>Chat list</th>
    <th>Conversation</th>
    <th>Attachments</th>
  </tr>
  <tr>
    <td>
      <picture>
        <source media="(prefers-color-scheme: dark)" srcset="screenshots/chat-list-dark.png">
        <img src="screenshots/chat-list.png" alt="Channels and direct messages with pinned Unread Messages and Drafts tabs" width="220">
      </picture>
    </td>
    <td>
      <picture>
        <source media="(prefers-color-scheme: dark)" srcset="screenshots/chat-dark.png">
        <img src="screenshots/chat.png" alt="A reply and a highlighted mention in #guix above the message composer" width="220">
      </picture>
    </td>
    <td>
      <picture>
        <source media="(prefers-color-scheme: dark)" srcset="screenshots/file-uploader-dark.png">
        <img src="screenshots/file-uploader.png" alt="Attachment chooser with photo, file, text paste, current draft, and Upload Library options" width="220">
      </picture>
    </td>
  </tr>
  <tr>
    <td align="center"><a href="screenshots/chat-list.png">Ayu Light</a> · <a href="screenshots/chat-list-dark.png">Ayu Dark</a></td>
    <td align="center"><a href="screenshots/chat.png">Ayu Light</a> · <a href="screenshots/chat-dark.png">Ayu Dark</a></td>
    <td align="center"><a href="screenshots/file-uploader.png">Ayu Light</a> · <a href="screenshots/file-uploader-dark.png">Ayu Dark</a></td>
  </tr>
</table>

## Features

- **Telegram-style chat** — unified chat list, grouped bubbles, day separators, event pills, inline images, and link previews. Use **Views** to find unread chats, chats with drafts, or sends that need attention in the current network and folder.
- **Infinite scrollback** — `draft/chathistory` paging through a bouncer, local-only history on plain networks. A floating date shows the day at the top of the timeline while you scroll. Sending a message while reading older history keeps your place. The timeline jump button names its destination and offers a separate accessible jump to newest when an unread mention is pending.
- **Cross-device read state** — `draft/read-marker` sync
- **Multi-network** — several networks over one bouncer connection (`soju.im/bouncer-networks`)
- **Preferred nickname reclaim**: opt in per direct network to switch back when IRC MONITOR reports your preferred nickname is free after a fallback sign-in. Manual nickname changes take precedence.
- **Private IRC notices**: enable **Show private notices in Server messages** per network to keep notices from new senders out of the chat list. Existing DMs and channel notices keep their usual destinations.
- **Push or persistent socket** — UnifiedPush + `soju.im/webpush` with on-device decryption, or a foreground service. Search Settings for **Test this alert** to post a local Android Messages or Mentions notification without testing IRC or push.
- **Quiet hours and away alerts** — in **Settings → Notifications**, mute message and mention alerts on a daily local schedule or while the IRC server confirms you are away. Both are opt-in; messages and unread counts still update.
- **Mute for 1 hour** — use a chat notification to silence that conversation on this device. Messages and unread counts keep updating, and new alerts resume automatically after the hour.
- **Modern composer** — nick autocomplete, replies, typing indicators, and slash-command suggestions with inline remaining parameters (`<required>` and `[optional]`). In the default composer, tap `+` to attach a file while typing. In channels, `/op` asks ChanServ to grant you operator status if authorized; `/deop` removes it. Supply another nickname to change their status if the server permits it.
- **Hardware keyboard shortcuts** — use `Ctrl+F7` / `Ctrl+F8` to switch chats in the current list, or add `Shift` to skip to unread chats. In the composer, `Tab` / `Shift+Tab` cycle completion suggestions. The Chats and conversation menus list the shortcuts when a physical keyboard is connected.
- **Share multiple files** — share files from Android into one chat, review the upload destination, and retry failed files individually. **Add links** appends successful URLs to the draft in the original order without sending the message.
- **Photo albums** — pick multiple photos, review the uploads, and add them to one draft with an optional caption. Albums appear as a mosaic in Comfortable and Two Line or a filmstrip in Compact; open a photo to swipe through the message's album. Other IRC clients receive ordinary image links. If the album won't fit in one IRC message, shorten it or choose **Use Separate Links** before sending.
- **Direct Share** — on Android 11+, recent conversations can appear in the system Sharesheet. Choose a chat to open it. Shared text or links appear in an empty composer ready to edit; **Cancel** or **Back** discards them. If the composer already contains a draft, **Add to draft** appends the shared text only when you confirm. Files still open for attachment review. motd never sends or uploads automatically. Generic notification previews hide chat suggestions.
- **Upload library** — switch from **New** to **Upload Library** in the attachment chooser to find earlier uploads by filename or URL and reuse their links without reuploading. Star a link to keep it past the recent history limit. **Clear recents** removes only unstarred local records, not files on the hosting service.
- **Edit images before upload** — crop, rotate, draw, or add shapes to a single still image. Use **Cover** for private details; **Blur** is cosmetic. Review the flattened copy before choosing whether to upload it. The original is never replaced.
- **Compress videos to fit** — when a video exceeds the selected upload limit, make a smaller MP4 on your device, review its exact size, and choose whether to upload it. The original is never replaced.
- **Scheduled messages** — hold Send in a channel or DM, or choose Schedule message from the conversation menu with an ordinary text draft, to send when connected or no earlier than a chosen date and time. Edit or cancel from Scheduled messages in the Chats menu, the conversation menu when there's no schedulable draft, or the scheduling sheet. Timed messages can try to reconnect in the background, but Android can delay the attempt. After 24 hours past the chosen time, they wait for your review instead of sending.
- **Message actions** — compact labeled icon grid, quick reactions, and a full Unicode emoji picker with touch scrolling, accessible categories, shared recents, and long-press variants, rendered with the selected emoji set. Messages show up to three reaction types inline; tap `+N` to see who reacted and add or remove any existing reaction the server allows. Share opens Android system sharing.
- **Saved messages** — save a channel or direct message from its action sheet, then open **Saved Messages** from Chats. Filter by the source chat or **My Notes**. Local copies survive history pruning; when motd receives a deletion for the original, it clears the saved text too.
- **Aliases** — tap a nickname in chat or the channel roster to see previous names observed while sharing a channel. When WHOIS confirms an account, motd also includes names from retained account-tagged history on that network. Up to 12 names appear, newest first within each source. Aliases are local clues, not proof of identity.
- **Private nick notes** — write device-only notes from a nick's action sheet. A fresh WHOIS can identify the IRC account; otherwise the note is labelled **Nickname only**. Notes in those two scopes are never merged.
- **Activity** — browse IRC mentions, keyword matches, and new reactions to your messages together or filter by source. Tap a reaction to jump to the original message. Reactions do not trigger mention alerts. In Chat settings, add literal words or phrases and choose case sensitivity and alerts separately for each one.
- **Network-local ignore** — hide new messages from an exact nickname in its action sheet, or add a mask in **Network tools** that keeps messages visible and suppresses only the unread counts, highlights, or notifications you choose. A suppressed arrival doesn’t mark the chat read. Unignoring doesn’t restore dropped messages.
- **Bot identification** — [IRCv3 bot mode](https://ircv3.net/specs/extensions/bot-mode) adds a robot marker to known bots in chat, channel rosters, and nick details.
- **IRC profiles** — edit registered [IRCv3 metadata](https://ircv3.net/registry#user-metadata) in **User profile** for each network. Channel operators can publish a shared avatar and display name in **Channel info → Channel profile**. The server must support metadata and allow the change.
- **Channel avatars** — the IRC Sprite style uses bundled logos for selected Libera.Chat rooms. Custom and channel-published avatars keep priority; unmatched rooms use the colored `#` badge.
- **Channel directory** — open **Browse channels** to see results as the IRC server sends them, sort by name or population, and see when each section was last fetched.
- **Active channel bans** — Channel info → Ban list shows masks the IRC server returns, with setter and time when provided. Operators can confirm removal of an exact mask; the list refreshes from the server afterward.
- **Forward messages** — choose an existing chat on a Ready network and review the exact plain-text quotation before sending. “Include sender” is checked by default and optional; visible `> ` markers keep commands literal. Source and destination drafts stay untouched; saved-but-unsent messages are retried from destination history, not resent by the popup.
- **Read incoming chats aloud** — opt-in Android TTS with installed voice choices, speed, pitch, and message gap in Settings → Chat → Voice and audio → TTS Reader; previous, pause/resume, skip, latest, and stop controls; previews never enable chat reading
- **CTCP VERSION** — identifies motd and the running app version when a request reaches the client
- **Full-text search** — across local history or one buffer, with jump-to-message. Use `in:#channel`, `on:"Network name"`, `from:alice from:bob` (either sender), or an inclusive **From** / **Through** date range. Choose a content type under **Filter** to find images, video, audio, voice messages, files, or links on this device. Filters work with or without search words. Per-chat **On server** search is a separate choice on live connections that support `soju.im/search`. Global search also previews five matching chat names; **See all matching chats** opens the rest.
- **Media, files & links** — browse shared items from messages retained on this device, with sender, time and a jump to the source. Thumbnails use the existing cache and never fetch new media just to fill the gallery. Use **Jump to date** in the conversation menu to open the first retained visible message on that day.
- **Theming** — Material You device colors, curated editor/terminal families (Ayu, Gruvbox, Catppuccin, Modus, and more), and editable, shareable local palettes with independent light and dark choices and System/Light/Dark mode; independent neutral/theme text and opt-in readability corrections; independent input, avatar, chat-card, and media shape presets with live previews; selectable Material (default) or Lucide interface icons
- **Readable menus and settings** — palette-accented headings, neutral value pills, distinct selected options, and contextual notes; adaptive labels show resolved values, including the device’s current time format. The chat overflow groups conversation actions, Read Aloud controls, and chat settings separately.
- **Hardened transport** — TLS with SASL PLAIN/EXTERNAL, client certificates, IRCv3 STS upgrades, and optional SOCKS5/Tor/VLESS obfuscation
- **Recents privacy** — optionally hide chat previews in the Android 13+ task switcher under Settings → Security & privacy; normal screenshots still work

## Install

[<img src="https://fdroid.gitlab.io/artwork/badge/get-it-on.png" alt="Get it on F-Droid" height="80">](https://f-droid.org/packages/io.github.trevarj.motd)
[<img src="docs/assets/badges/obtainium.png" alt="Add motd with Obtainium" height="80">](https://trevs.site/motd/installation.html#obtainium)
[<img src="docs/assets/badges/openapk.png" alt="Get motd on OpenAPK" height="80">](https://www.openapk.net/motd/io.github.trevarj.motd/)

- **F-Droid**: [io.github.trevarj.motd](https://f-droid.org/packages/io.github.trevarj.motd)
- **GitHub**: APKs on the [releases page](https://github.com/trevarj/motd/releases/latest)
- **Obtainium**: [import the official GitHub release source](https://trevs.site/motd/installation.html#obtainium) for direct updates; no catalogue listing is required.
- **OpenAPK**: [existing third-party catalogue](https://www.openapk.net/motd/io.github.trevarj.motd/); its 0.20.3 download was verified against the original upstream APK on 2026-10-11.

F-Droid and GitHub share the same signing key, so either install updates from
the other. Obtainium downloads the original GitHub APK; the verified OpenAPK
download is byte-for-byte identical and preserves that update compatibility.
Requires Android 8.0+ on a 64-bit ARM device (the embedded obfuscation
transport is arm64-v8a-only). Push delivery is UnifiedPush — see the
[ntfy setup guide](docs/ntfy-push.md).
See the [Android distribution runbook](docs/android-distribution.md) for
channel provenance, publication status, and the maintainer checklist.

### App language

motd follows your Android language preferences and falls back to English if
none of them is supported. In motd, open **Settings → Experience → App language**.
On Android 13 and later, this opens motd’s language picker. On Android 8–12, it
opens your device’s language settings because those versions don’t offer a per-app choice.
IRC messages, commands, and server replies are not translated by this setting.

The interface supports Arabic, Bengali, Bosnian, Bulgarian, Chinese (Simplified
and Traditional), Croatian, Czech, Danish, Dutch, English, Filipino, Finnish,
French, German, Greek, Hebrew, Hindi, Hungarian, Indonesian, Italian, Japanese,
Korean, Macedonian, Norwegian Bokmål, Persian, Polish, Portuguese, Romanian,
Russian, Serbian (Cyrillic and Latin), Slovak, Slovenian, Spanish, Swedish,
Thai, Turkish, Urdu, and Vietnamese.
Arabic, Hebrew, Persian, and Urdu use a right-to-left layout.
Translations are AI-assisted; wording corrections are welcome.

## Connecting

First run offers direct IRC or a soju/ZNC bouncer. Optional identity, sign-in
help, connection details, and history choices start collapsed; tap a heading
to expand them. Official account guides stay available without opening help.

**Direct**: add a network with host `irc.libera.chat`, port `6697`, TLS on,
and SASL PLAIN with your NickServ credentials (or SASL NONE).

If a server advertises IRCv3 Strict Transport Security (STS), motd upgrades
the connection before sending IRC credentials. Once verified over TLS, an STS
policy also prevents plaintext reconnects until it expires.

**SASL EXTERNAL**: choose **Import certificate file** to open Android's file
picker and import a PKCS#12 (`.p12`/`.pfx`) containing your private key and
certificate, then authorize motd to use the installed identity. Selecting the
file grants access to that file; no storage permission prompt is needed.
**Use installed certificate** selects an identity already in Android KeyChain.
A certificate-only PEM file does not contain the private key required for EXTERNAL.

motd checks the server's advertised SASL mechanisms. If the server loses your
login, motd can reauthenticate on the same connection when SASL is available.

**Create an IRC account**: On a direct TLS connection, open **Keep this name**
in the network's settings. If the server requires an account before connecting
and supports early registration, choose **Create account** during onboarding.
Complete verification if the server asks for it.

**Through a bouncer**: point the network at your soju bouncer and authenticate
with your bouncer account; motd negotiates capabilities and manages your
upstream networks from a single connection. For CLoak, follow the
[CLoak guide](docs/cloak.md).

For SOCKS5, Tor, or embedded VLESS (TCP + REALITY or WebSocket + TLS), see the
[obfuscation guide](docs/obfuscation.md).

## Development

The Nix flake pins the toolchain (JDK 21 + Android SDK); run everything under
`nix develop`. Quick start:

```sh
git submodule update --init --recursive
nix develop -c ./gradlew :app:assembleDebug
```

- [Architecture](ARCHITECTURE.md)
- [Building and testing](docs/human-developing.md)
- [All runbooks](docs/README.md) — releasing, F-Droid updates, backups
- [E2E harness](test/e2e/README.md#public-screenshot-showcase) — for README screenshots, keep the separate light and dark captures from [runbook phase S](test/e2e/runbook.sh) before the showcase combines them.
- [F-Droid packaging](docs/fdroid.md)

## Community

Questions, bug reports, and feedback: join
[`#motd` on Libera.Chat](https://web.libera.chat/#motd), or open an
[issue](https://github.com/trevarj/motd/issues).

The app offers one dismissible chat-list invitation on new and existing
installations, excluding known channel members. **About → Project → MOTD community**
keeps the join/open action available afterward.

Joining requires your action; selecting the Libera preset no longer joins
automatically. The action reuses your Libera connection, including soju or ZNC,
and opens the channel if already joined. Ambiguous connections require a choice;
offline or missing connections lead to explicit connection/setup options rather
than silently creating a direct connection.

### Palette contributions

Create a palette in **Appearance → Palette**, then export its file from **Yours**.
Local palettes can have one mode; community submissions require complete light
and dark modes. Community refresh uses direct device HTTPS; installed copies work
offline.

Add `palettes/<id>/<revision>.motd-palette.json`, with matching ID and revision.
Never alter or remove published revisions; new revisions must exceed the previous
maximum for that ID. Regenerate and check the index:

```sh
nix develop -c python3 tools/palette-catalog.py --write
nix develop -c python3 tools/palette-catalog.py --check --base origin/main
nix develop -c python3 -m unittest discover -s tools -p test_palette_catalog.py
```

Submit the palette and generated index for review under the repository's existing
license terms, preserving supplied license and notice data. **Contribute** opens
the repository and offers file export; nothing is uploaded automatically.

## License

Copyright 2026 Trevor Arjeski. Licensed under the
[GNU GPL v3.0 or later](LICENSE). Third-party licensing is recorded in
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

This project has been developed with assistance from large language models;
contributions are reviewed, tested, and maintained by the project maintainer,
who remains responsible for the published code and releases.

## Donations

Donations are optional. To support development, use any of these destinations:

- ![Bitcoin](https://img.shields.io/badge/Donate-Bitcoin-F7931A?logo=bitcoin&logoColor=white) `bc1quyz4krs97k5d408kupukdu72pnghaahsuattfz`
- ![Ethereum](https://img.shields.io/badge/Donate-Ethereum-627EEA?logo=ethereum&logoColor=white) `0xBD82C33D5812fb0F712f342f0B2b1394988541BD`
- ![Monero](https://img.shields.io/badge/Donate-Monero-FF6600?logo=monero&logoColor=white) `8462JtvFaUqGEGpsZbToiv22FjSXN3wWrdXU4NPB898aG6zeyxD1xwC8hkVErGHHXnW2XYvmdhd75K3MRdeVizDU1BAENGq`
- [![PayPal](https://img.shields.io/badge/Donate-PayPal-003087?logo=paypal&logoColor=white)](https://www.paypal.com/donate/?business=tmarjeski%40gmail.com)
