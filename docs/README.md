# motd docs

Human-oriented runbooks for working in this repository. Each one lists the
exact `nix develop` commands for one activity.

## Human runbooks

- [`human-developing.md`](human-developing.md) — building, linting, and testing
  motd locally.
- [`human-releasing.md`](human-releasing.md) — cutting a signed release tag and
  the workflow that publishes it.
- [`human-fdroid-update.md`](human-fdroid-update.md) — how a release reaches
  F-Droid, and when the fdroiddata recipe needs a hand-written change.
- [`android-distribution.md`](android-distribution.md) — Google-free Android
  channels, verified release inputs, and the native Appteka publication checklist.

## Packaging reference

- [`fdroid.md`](fdroid.md) — the merged fdroiddata recipe, native libbox source
  build, reproducible signing, and the FOSS boundary. The per-release update
  steps live in `human-fdroid-update.md`.

## Feature and setup docs

- [`cloak.md`](cloak.md) — CLoak bouncer connection guide.
- [`obfuscation.md`](obfuscation.md) — SOCKS5, Tor, and embedded VLESS
  (TCP + REALITY or WebSocket + TLS) transport behavior and validation.
- [`ntfy-push.md`](ntfy-push.md) — ntfy and UnifiedPush setup for Google-free
  push.
- [`theme-sources.md`](theme-sources.md) — editor, terminal, and wallpaper
  palette sources.
- [`../THIRD_PARTY_NOTICES.md`](../THIRD_PARTY_NOTICES.md) — third-party
  licensing and libbox source provenance.

## Clipboard images

Paste an image into the chat input (or insert one from your keyboard) to open
the existing attachment preview and destination chooser. The draft and cursor
stay unchanged; nothing uploads until you tap Upload. Ordinary text pastes normally.
In the full-screen image viewer, Copy image copies the original image bytes as
a readable image URI, not its URL. Copy uses the image's owning network route
and the same 25 MiB streaming limit as Save; Share still shares the URL.

Tap a direct video attachment in chat to watch it in the in-app player using
the owning IRC network's media route. Playback follows redirects from the original
chat link each time it requests the video. Use the fullscreen button to hide Android's
system bars; Back exits fullscreen before returning to chat. Fullscreen controls
honor Android's accessibility timeout. **More actions → Open in browser** opens the
original chat link using the browser's own network connection. Leaving the player
stops playback.

Settings → Uploads links to each selected provider’s website and explains its
retention or security caveats. CrafterBin privacy and Litterbox expiry remain in
Security. Custom services need a 0x0-compatible multipart HTTPS endpoint, with
optional credentials; their link opens only a valid configured endpoint.
The editable size limit is enforced by the app, not a verified service capacity.

File upload → Recents → Clear history confirms before removing local upload records
and saved deletion tokens. Hosted files and active uploads are unaffected.

## Upload privacy

By default, hosted image uploads send original bytes. Other file uploads and
outgoing DCC transfers leave metadata stripping on, including plaintext before
voice encryption. Originals are not modified, and sanitized files use a generated
filename.

Change **Strip uploaded image metadata** or **Strip metadata** in **Settings →
Uploads** or the relevant upload confirmation. Previously saved choices are kept.
The settings are included in configuration backups and captured once per attempt.
Turning it off bypasses metadata parsing and sends original bytes and filenames, which
may expose location, author or device details. Size limits and local-file checks still apply.

JPEG, PNG/APNG, GIF and WebP processing preserves compressed image content,
orientation and animation. Supported MP4/M4A/3GP and WebM audio/video is remuxed,
not re-encoded; single-stream Ogg Opus/Vorbis comments are removed. Presentation
data such as orientation, color parameters and playback timing is retained.
Extended Adobe JPEG headers are accepted, with their extra metadata bytes removed.
Camera JPEGs that use EXIF orientation `0` (undefined) retain their encoded pixels
without an orientation tag.

While stripping is enabled, unsupported files require **Send original** confirmation for that attempt only.
This includes PDFs, Office documents, archives, images with embedded ICC profiles
or unsupported HDR data, deferred-height JPEGs, unknown WebP animation chunks,
and unsupported media codecs or subtitle tracks.
Cancel sends nothing. Malformed supported files, read errors and size-limit
failures stop the upload rather than falling back to original bytes.

Processing uses bounded buffers and temporary private files, removed on completion,
error or cancellation. Native media samples are capped at 4 MiB; Ogg comments at
1 MiB. Device codec/container support can further limit remuxing. This removes
supported file/container metadata, not identifying details visible or audible in
the content, or arbitrary data hidden inside compressed samples.

## Emoji sets

Appearance → Text & Font → Emoji Set offers System (the default), Noto Emoji, OpenMoji, and
Twemoji, independently of the text font. Nothing downloads automatically.
Download & use fetches a verified font from its fixed upstream source; installed
sets work offline. No chat content is sent, but GitHub's download servers receive
your IP address. Credits and licenses are in Settings → About → Emoji credits
and licenses, not in the picker.

The selected set applies throughout the app, including messages, the editor,
reactions, and the Unicode picker. Categories, shared recents, and long-press
variants insert ordinary Unicode, never images. Unsupported sequences use the
device fallback. Backups save the selection, not downloaded fonts; a missing or
invalid restored set visibly falls back to System until reinstalled.

## Notifications

The connection service posts one quiet notification. Its compact view counts
connected, connecting, waiting, offline, and failed networks; expand it for names
and states. **Disconnect** stops the current session without changing auto-connect
settings. Opening the app again can reconnect.

**Settings → Notifications → Notification previews** offers **Full message**,
**Sender and chat only**, and **Generic notification**. Named DMs and channel alerts
can appear in Android Auto. Generic previews request phone-only delivery, so motd
does not offer voice replies without identifying the chat. Phone actions still work.
Changing the setting clears older notifications on the phone.
Android controls lock-screen visibility and alert sounds. Invitations and file
offers request an alert; watch expiry and recovered deliveries are silent.
On Android 11 or later, tap the bubble button on a named chat notification or use
**Open as bubble** in a channel or DM’s conversation menu. The bubble floats over
other apps and opens the chat and composer without leaving the current app.
**Open in motd** opens the full conversation. Android controls which conversations
can bubble. Named conversations may also appear as system shortcuts. Generic
previews disable bubbles, and enabling bubbles doesn’t turn on new message alerts.

**Appearance → Theme → App Icon** defaults to **Mono** when no choice is saved. **Teal
ceramic** and the other variants change the launcher icon. The launcher may take
a moment to refresh, and Android’s themed icons can make color variants look
alike. If the app drawer shows the selected icon but the Home screen does not,
remove the old icon from the Home screen without uninstalling motd, then drag
motd back from the app drawer. Notification small icons use the shared
monochrome shape of the launcher artwork; Android controls its tint and system app badge.

## Chat navigation

In **Settings → Labs → Gestures**, turn on the **Gesture orb**. Tap it to open
labeled shortcuts, hold and slide to choose one directly, or drag before the
hold to move the orb. **Configure menu** can add **Swap chats**, **Recently visited**,
or **Unfinished replies** without replacing the built-in shortcuts.

The drawer's Networks header shows total mentions, not total unread messages.
Per-network unread badges and the scoped Mark all as read action remain available.
Open **Saved Messages** directly from the chat-list menu. Choose **Views → Unread Messages**
to see unmuted chats with unread messages in the selected network and folder.
You can choose this view even when you’re caught up. Use **Manage** to make it
your default, or tap the view’s **×** in the top bar to return to your default.
The fallback three-node server badge fills one node when disconnected or failed,
two while connecting or registering, and all three when connected. It fills left
to right in every language, with only the last filled node using the theme's
status color. Server-provided artwork and bouncer badges keep their corner dot.
Mentions refreshes load newer and older rows around the reader together in one bounded
window, rather than dropping newer rows and then loading them back page by page.

The main chat-list wordmark has holiday artwork every year: a bat on October 30–31,
a Santa hat on December 15–26, and a sparkler on December 31–January 1. Tap the
wordmark to make the bat fly, shake snow across the toolbar, or reveal the incoming year.
In Belarus, Bulgaria, Cyprus, Georgia, Greece, Moldova, Montenegro, North Macedonia,
Romania, Russia, Serbia, and Ukraine, a three-bar cross replaces the `t`
from Orthodox Easter Sunday through Bright Saturday. Tap to reveal a red egg.
In those regions and in Armenia, Azerbaijan, Kazakhstan, Kyrgyzstan, Tajikistan,
Turkmenistan, and Uzbekistan, the Santa hat stays from December 15 through
January 8, including alongside the New Year sparkler. Dates follow the device's
local calendar. Regional eligibility uses the Android system locale's region,
not location permissions.
With system animations off, tapping shows a still effect.
Turn all of these off in **Settings → Appearance → Chat List → Seasonal Easter eggs**.

Comfortable chat sends grow the actual formatted message bubble from the composer
over a 500ms morph, keeping its body and metadata aligned through the landing.
Replies and denser message styles retain their ordinary send-flight presentation.
Flights track picker/keyboard-driven composer movement and hand off at the measured row.
Accepted sends clear the composer once saved to chat. Their bubbles settle while a spinner
shows pending delivery, then show confirmation or failure with Retry and Delete.

Tap **+** to unfold grouped tools above the composer. Swipe the row for more
tools without moving the draft or closing the keyboard. **AI Tools** opens the
available draft actions in the same tray. The Large composer keeps its tools
visible. **Expand** appears only when the draft no longer fits in the collapsed
input. Uploading the draft as text is separate from attaching a file.
Quoted-message accent rails follow the rendered sender and preview height,
including multiline replies and larger fonts.

Chat settings can hide the IRC voice-message button without disabling voice
playback. Nickname taps default to Mention, with User menu as an alternative;
hold a nickname for its user menu, or other message content for message actions.
Mentions insert at the cursor or replace the selection. The `: ` suffix is used
only at whole-message start, never merely because text wraps or follows an
earlier nonblank line.

Use `/whois nick` or open a nick's user menu to view their profile. When the
network has negotiated IRCv3 metadata, the profile shows the fields the server
returns. If there are extra profile details, WHOIS moves under **IRC details**.
Without them, the usual WHOIS details remain visible directly.

On a server that supports IRCv3 metadata, open **User profile** from a channel's
overflow menu or from Network Settings. Publish or remove each field separately:
avatar, display name, bot software, color, homepage, pronouns, and status. These
are shared with the IRC network, not saved as offline changes. A profile status
doesn't set IRC Away.

**Channel info → Channel profile** shows the shared avatar and display name.
Channel operators and higher ranks can edit them when the server permits it.
The channel overflow hides **User profile** unless the connection supports IRCv3
profile metadata. Soju's bouncer-local pin, mute, and block metadata doesn't
provide profile support on its child networks. Network Settings and Channel Info
still show disabled profile settings with an explanation when unavailable.
The chat avatar editor still sets a device-only override.
**Settings → Chat → Conversation** lets you choose whether the real IRC name or
the display name is shown first. Mentions and commands always use the real IRC identity.

Appearance's nickname mention style applies None, Bold, or Chip consistently to
known nicknames and your recorded highlight nickname in message bodies, excluding
links and inline code. The message-level mention cue remains independent.
Older or reply-only highlights without a recorded text trigger keep that cue
without inventing an inline match.

Typing indicator placement offers Header (the default) or Above composer.
The latter appears at the live end, where the next message belongs, then gives
way to that sender's message or collapses on expiry without leaving an idle gap.
It stays out of the way while reading history; returning to latest shows any
still-active typists without moving a reader there automatically.

A chat-list swipe goes from end to start (left in left-to-right layouts).
The action highlights at 40% of the row width or 96dp, whichever is shorter,
with one tick when system touch feedback is enabled. Release to act or pull back
to cancel. A short flick returns the card without acting. Archive and unarchive
slide the card away; other actions let it settle back in place.

Reading older messages animates the chat header from 64dp to a 36dp informational
strip. On the right, 56dp floating buttons stack conversation actions, Back, and
latest from top to bottom with 8dp gaps; Back is separate from the actions menu
and appears only where Back navigation is available. Latest restores the full
toolbar. Large accessibility text can grow the strip rather than being clipped.
Appearance → Messages & Input → Collapse title bar can keep the full toolbar and
its menu in place while reading older messages; the latest-message button remains available.
History refreshes preserve the already-loaded bounded window around a parked
reader, so collapsed presence runs do not replace painted messages with placeholders.

Chat-list tabs use the same theme surface as the title bar and chat rows.
The selected tab retains its distinct pill highlight.

Anchored chats stay in a manually ordered tier above ordinary pinned chats.
Anchor channels or queries from their chat-list actions, then drag the dedicated
handle or use its accessible move actions. Folder, network, and archive filters
still apply; reordering visible anchors does not move hidden ones. Unanchoring
restores the chat's previous pin state. Configuration export/import includes
placement and order, while older backups without placement data leave them alone.

Opening settings search focuses its input immediately. Returning from a result keeps
the query without requesting focus again.

Labs → Dickord mode provides Discord-style navigation for the
[Dickord Discord-to-IRC bridge](https://github.com/trevarj/dickord). Its project link
stays available with the mode off; the private repository requires authorized GitHub access.

Dickord audio attachments render one inline player instead of a redundant URL
bubble. Captions and unrelated links remain; the complete signed audio link and
conversation details stay available in the player's Details sheet.

Inline audio uses a play-led action, a flat track until real waveform data is
available, and a details menu beside the timestamp. Loading can be cancelled;
seeking is available only for prepared audio. HTTP playback still requires consent.

Long-press a Dickord conversation → Delete chat to confirm local removal. The chat
hides immediately; leaving waits for reconnect when offline, and local history
is purged after the server acknowledges the IRC leave. Discord channels and remote
messages remain intact. Bridge refresh/discovery can rediscover a closed chat.

## Local AI

In Labs → Local AI, set up Dictation, Voice Transcription, AI Editing and Translation
separately. Features that require a MOTD model are off until enabled. The Google
Play build also offers Google Translate by default. Download the recommended
Whisper or Qwen model, or
import a compatible file, then choose **Use & Enable**. For English-only voice
messages, choose **English Fast** (TinyASR) instead. It always transcribes in
English; switch back to Whisper for other languages or automatic detection.
Explicit model downloads contact Hugging Face, GitHub, Mozilla, or Google,
depending on the provider. Built-in AI processes drafts, translations and audio
on your device. Opening a tool never downloads weights. Use Manage Models or
Translation to remove installed models.

Under **Dictation → Model**, choose **English Fast** (TinyASR) for lightweight
English dictation or **Nemotron 3.5 ASR** for 32 language variants. Nemotron
downloads about 496 MB and can use around 1 GB of memory. After installing,
choose **Use & Enable** or **Switch model**. Leave the language on **Auto-detect**
or choose a language and region. Switching dictation models leaves your voice
message model and saved transcripts alone.

Under **Voice Transcription → Model**, browse additional Whisper models offline.
**Refresh** contacts GitHub directly to check for a signed catalog update. If it
cannot be verified, the last verified list or the list bundled with the app
remains available. Memory and storage checks happen on your phone. Downloading
a model does not switch models or enable transcription; choose it separately.

For eligible audio, tap the three-bar **Transcribe** badge next to the elapsed
and total playback time. When a message has multiple attachments, use the badge
on the player for the audio you want. The transcript appears below that player,
where you can expand it. Transcription may first need to retrieve the original
audio from its host. The limits are 15 minutes and 100 MiB. You can turn off
transcript caching or clear saved transcripts in Local AI. Transcripts for
encrypted audio are not cached.

The message's send time appears at the lower right of the player when timestamps
are enabled. Press and hold the player outside its controls to open Details.
Use **Message actions** there for actions on the chat message itself.

Press and hold the microphone to record a voice message. A quick tap does
nothing. The composer reshapes around the microphone and its edge reacts to
your voice. Release at the microphone to open the recording preview.
To keep recording hands-free, slide up to the lock. It locks as soon as your
finger reaches the button. To discard, drag left and release on the trash
button. You can slide back to the microphone to clear the discard selection
before releasing. The directions mirror in right-to-left layouts. Lock and
discard work even when Voice Transcription is off or English Fast is unavailable.

After you lock, the controls stay in place, the closed lock pulses red, and
the microphone becomes **Stop**. Stop opens the recording preview without
sending it. Use the waveform to review the recording, and check the upload
destination and encryption before tapping **Send voice**. The separate trash
button discards the recording.

With **Dictation** enabled and its model ready, the microphone
badge shows the last mode you used: a waveform for voice messages or text lines
for dictation. Press and hold to start that mode. Release at the microphone to
finish dictation or review a voice message, or slide up to the lock to continue
hands-free without lifting your finger first. Drag diagonally while holding,
or tap the other mode’s icon once locked, to switch. Switching discards the
current capture but keeps any text you typed before dictating.

With a screen reader, keyboard, or D-pad, activate the microphone to start
hands-free. When both modes are available, screen readers also offer an action
to start the other mode.

Dictation works offline, even if you use Whisper for voice messages. The composer
grows a shoulder around the capture controls while the
draft and keyboard stay in place. The trash control replaces the attachment
button. **Stop dictation** puts the result in your editable draft; **Cancel
dictation** keeps the original draft. Dictation does not send a message or retain
a voice recording.

For a nonblank draft, tap the **AI Tools** icon in the composer tools to see
the available **Fix**, **Rewrite**, and **Translate** actions. **Show Tools After
Dictation** opens those actions in the same tray after dictation. Turning it
off keeps the actions available through the normal composer tools. Rewrite
includes Formal, Business, Silly, and your saved styles.
Custom styles and the AI Editing model's language defaults survive disabling or
deleting that model.

The Google Play build uses [Google Translate](https://cloud.google.com/translate)
on-device by default for new setups. Choose which offline languages to download under
**Local AI → Translation**. No downloadable packs are installed automatically.
Select **motd (Firefox or Qwen)** there to use MOTD’s own models instead.
GitHub and F-Droid builds use MOTD’s models.

Under **Local AI → Translation → Add Languages**, search for the Firefox language
directions you need and review their download size. No packs are bundled, selected,
or downloaded automatically. English works in both directions with Arabic, Bengali,
Chinese (Simplified and Traditional), French, Hindi, Indonesian, Japanese,
Portuguese, Russian, Spanish, and Urdu.

Enable Translation separately and set independent directions for **Incoming
Messages** and **Drafts**, or turn either off. Picking a different direction in
chat does not change your defaults. With Firefox packs off, the enabled AI Editing
model can still translate. **Benchmarks** measures first and repeat translations
with built-in samples, not your chat history.

Review the original and result before applying. Apply only updates the current
draft, never sends it, and can be undone. Editing, sending, or changing the room
or reply invalidates the preview. Incomplete results cannot be applied or copied.
Results are plain text and lose IRC formatting. The model can change meaning or
facts, including times, counts, and who is assigned an action.

Long-hold an actual message to translate it. In chat, Translate opens one picker
with compatible installed translation apps, Android's text-processing chooser,
and an on-device option when local translation is available.
External translation requires neither AI Labs nor a model, including in SERVER
buffers. Selected apps receive only that message's plain text and may send it to
an online service. Apps labeled **Opens externally** do not return an inline result;
other apps produce one only if they return text.

Long-hold a system-event pill to see Message info and actions such as Copy,
Share, Quote, and Translate. For a grouped pill, expand it and hold the
individual event.

Returned chat text appears in a solid reply-like inset inside its original bubble,
dense row, card or pill in every layout. It wraps naturally without a two-line
limit, remains selectable, and has its own dismiss button. The original message's
click, hold, swipe and Reply actions do not apply to the returned text.
Concealed fool/quiet rows and grouped system runs must first be expanded;
grouped translations appear only under their exact expanded source line.
Invitation, file-transfer and audio controls retain their existing behavior:
translation does not accept an invitation or transfer, read a file, or fetch media.
External results never modify drafts, replies or history. They survive pause,
rotation and translator round trips, but source deletion/redaction/change removes
them and committed navigation away from the chat clears the visit. Nothing is
stored across a new process.

On-device AI in the chat picker retains its separate read-only result sheet.
Feed, mentions and local/server search retain their local translation action.
Source and selectable Result offer Copy and Close,
never Apply, Quote, Send, draft insertion, or history replacement. Redaction, source
changes, search replacement, leaving the screen, or disabling the feature clear
this local preview. No translation result cache is
stored. Language coverage and factual preservation are experimental, not guarantees.

## Removed Labs feature

Agentwire has been removed. Previously marked channels now open as ordinary IRC
chats; their server topics and stored history are preserved. Prepared agent
context is not converted into a draft or message. The old private Labs store is
left inert and remains outside configuration exports.

## Note on agent docs

[`../AGENTS.md`](../AGENTS.md) and [`../.agents/`](../.agents) are mandatory
policy and task guides for AI agents working in this repository. They are not
human runbooks; the files above are.