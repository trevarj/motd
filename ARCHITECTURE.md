# Architecture

`:app` is the Android application and `:irc` is a pure-JVM IRC engine with
no Android dependencies. `:ai-whisper` isolates Whisper and TinyASR,
`:ai-nemotron` contains the multilingual dictation runtime with its own
private GGML, and `:ai-text` contains the source-built CPU text engine.
Native modules have no download API
and do not bundle model weights; the text engine also has a host smoke runner.

```mermaid
flowchart TD
    subgraph app[":app (Android)"]
        ui["Compose UI + ViewModels"]
        repo["repositories / preferences"]
        db["Room + FTS"]
        proc["EventProcessor"]
        push["push delivery"]
        upload["previews / uploads"]
        cm["ConnectionManager"]
        androidTransport["Android transport integration"]
    end
    subgraph irc[":irc (pure JVM)"]
        client["IrcClient + extensions"]
        proto["parser / serializer"]
        socket["okio + Socket / SSLSocket"]
    end

    ui -->|state| repo
    ui -->|connection and IRC actions| cm
    repo --> db
    client -->|IrcEvent| proc
    proc -->|IRC-derived writes| db
    push --> proc
    cm --> androidTransport
    androidTransport --> client
    client --> proto
    client --> socket
    ui --> upload
```

## Key invariants

- `EventProcessor` is the only component that writes IRC-derived state to Room.
  Feature-local persistence, such as preferences and upload history, remains
  behind its own repository or preference contract.
- UnifiedPush message broadcasts enter the connector in Android delivery order,
  before decryption, without blocking unrelated registration callbacks. Equal-time
  push-only messages keep that order; no client can recover a different sender
  order if the relay shuffled the only copies without adding ordering metadata.
- Equal-time push-first messages follow socket order when a live copy proves
  an inversion, including when that copy supplies a missing server timestamp.
  Reordering leaves unmatched push arrivals provisional and preserves the
  confirmed playback order and canonical message IDs.
- A labelled server rejection marks the corresponding send failed. Server feedback is
  a separate timeline event, not an echo that can replace the original message.
  `labeled-response` is usable only while `batch` is negotiated. Losing `batch`
  makes new requests use their unlabeled fallback until the dependency returns.
- Live netjoin and netsplit membership changes apply in wire order, including before
  an intervening MODE and before the batch closes. The condensed timeline entry does
  not replay those changes. Historical batches cannot mutate the live roster.
- CAP NEW replaces the current multiline limits. A multiline batch cannot merge
  content from different sources into one attributed message. Outbound typing
  obeys the current `CLIENTTAGDENY` policy.
- History and reconnect playback consume each precomputed chat route even when
  a network ignore drops its message, keeping subsequent authors, bodies and
  self-attribution aligned.
- A late IRC `001` after bouncer fallback Ready updates `IrcClient`'s self nick
  before mapping following JOINs. Exact identity changes publish `Registered`
  with current CAP/ISUPPORT snapshots for persistence; the welcome remains `Raw`,
  and late `005` retains the corrected nick.
  Registration persists identity rules per key: a key not advertised yet keeps its last value,
  because 001 precedes 005 and blanking it would restart every open chat on each connect.
  ISUPPORT tracks explicit `-KEY` removals separately and carries immutable removal snapshots on
  Ready/Registered until re-advertisement. Removing CASEMAPPING/CHANTYPES clears their persisted
  fallback and restores protocol defaults; the ViewModel resolves the same immutable Ready snapshot.
- Soju child sockets inherit the root's endpoint and account credentials. For
  username-based SASL the network selector is the server-advertised name, independent
  of the local display name. Names containing Soju's authcid separators bind by ID.
  EXTERNAL has no username selector, so those children bind by stable ID after SASL
  and require a matching `BOUNCER_NETID` before becoming Ready.
  Root discovery refreshes the selector by stable bouncer network ID; a rename reconnects
  the existing child without replacing its rooms or history.
  “Shown in motd” hides and disconnects a child locally without deleting its chats,
  folder assignments, or history. Showing it again reuses the same child and chats.
  Deleting a network from the bouncer removes its local child only after the
  bouncer confirms deletion of that stable ID. A service reply or stale
  discovery snapshot is not confirmation.
  Soju network notifications patch only the advertised attributes. A complete
  list batch replaces the cache; an interrupted list does not. This preserves
  upstream identity across status-only changes without retaining removed routes.
- A `+channel-context` hint can redirect a private user message only into an
  existing channel on the owning network. Status-targeted channel traffic keeps
  its original destination.
  Plain `/msg` sends to the nick's query without attaching the originating channel.
  A shared labeled-response tag does not identify a NickServ reply; only a self echo
  can use a chat event's label to reconcile an outgoing row.
- UI observes repositories and ViewModel state. Connection and protocol actions
  go through `ConnectionManager` instead of constructing IRC clients in screens.
- Android resources own app-authored interface text and accessibility labels.
  Compose and service presentation use the active resource configuration for
  strings, plurals and formatting. Protocol text, stored identifiers, and raw
  user content stay locale-independent. RTL mirrors logical layout and gestures;
  presentation-only bidi isolation does not change IRC or clipboard payloads.
  Chat-list and header identities follow their own text direction, so a Latin
  channel keeps its leading `#` in an RTL interface.
  Message and reply paragraphs follow their own content direction. Composer
  slash-command tokens keep their leading slash, and mixed-direction mentions
  retain their `@` without changing the nick or copied message.
- Channel discovery stays scoped to one saved IRC network, excluding unbound bouncer roots.
  Bounded LIST results separate the most populated and smaller channels; the field filters loaded names
  and topics locally, and explicit name searches never send JOIN. Switching networks invalidates directory
  and pending action state without mixing results. Room's canonical self-JOIN confirms membership and
  authorizes Open; only an explicit exact-name join opens the chat automatically.
- IRC Sprite channel avatars match exact IRC targets on recognized Libera.Chat
  connections. A direct endpoint or the exact Soju child's advertised upstream
  determines scope. A child cache is usable only for the current root route and
  account; conflicting live network or binding claims suppress the logo.
  Custom and published avatars take precedence; other rooms keep the `#` badge.
  The independent folder icon catalog retains its existing keys and suggestions.
- New conversation keeps a window-constrained sheet of the same height across Join and Message,
  with a scrollable form and fixed submit position. Both modes share one full-width row.
  Browse sits with the network selector; returning restores the selected network, form and
  non-secret drafts, never the channel key.
  The muted optional-key panel reveals a masked input immediately without moving the footer.
  Networks advertising only `#` supply it automatically unless the name already starts with it.
  Other networks require a literal prefix. All names are validated against the selected network's CHANTYPES.
  The sheet stays open until the live client's own JOIN and Room's canonical row agree.
  A bad key opens the masked retry field; retries never persist their keys.
- Fixed theme roles are cached on demand per preset, text-color mode and readability
  policy. `SYSTEM`, `LIGHT`, `DARK`, and `AMOLED` never warm the fixed palette catalog.
- Appearance stores independent light and dark palette identities plus System/Light/Dark
  mode. Legacy single selections migrate to their supported variants; an unsupported
  opposite slot uses Device colors. Only Device colors uses Material You; custom
  palette documents retain authored source colors. Match text to theme independently
  selects authored or neutral reading inks, even with readability corrections off.
  Built-in reading and boundary roles choose legible existing inks without editing
  palette data; changing text mode does not recolor accents or container fills.
  Transparent actions and fields resolve ink against composited fills, preserving
  readable text and visible selection backings. Readability corrections remain
  opt-in; dark-only true black stays independent. Draft/custom derivation is
  remembered by actual colors, text mode and correction policy, never in a global
  slider-value cache.
- The strict UTF-8 palette codec caps each document at 16 KiB. Appearance DataStore
  commits definitions and both selections together, with 64-entry/512 KiB collection
  limits and non-destructive per-slot corrupt-storage recovery.
- Palette editors own bounded saveable drafts and invalid-field state. Native chat,
  chat-list and control samples stay contained, without remote media or system-bar
  changes. Full previews carry validated immutable document snapshots; only explicit
  Save/Apply/Update writes appearance preferences. Preview chrome reserves status
  and navigation bar insets so its actions remain reachable edge-to-edge.
  Palette screens share standard back-arrow bars and inline community-card actions.
- Color pickers share swatches from the active Material scheme and the theme's
  identity palette. Swatches copy exact RGB; existing adaptive bubble roles and
  wallpaper defaults still follow the theme. IRC numeric codes keep their
  standard colors; theme swatches in message formatting use IRC hex colors.
- File intake classifies bounded owned bytes before ordinary chat sharing. Latest
  delivery ownership and source-matched consumption survive recreation; generic
  unmarked JSON shares remain attachments. SAF and narrow FileProvider exports
  preserve authored data without retaining provider URIs as installed palette data.
- Invite identity Back returns to review; exiting waits for rollback before navigating.
  A returned duplicate network is never treated as an invite-created row.
  Enrollment metadata commits atomically before marking onboarding complete, and
  retrying that last write does not reconnect. Exit and completed-buffer navigation
  remain pending until the current screen handles them.
- Community refresh uses explicit direct HTTPS and an atomically replaced,
  validated last-good cache, never an IRC connection's proxy. Only gallery
  installation grants catalog tracking; updates compare the chosen installed
  record within the same DataStore edit.
- Native IRC palette cards reuse owning-network preview consent, routing and
  caching. Card taps pass bounded validated snapshots to full preview without
  refetching or granting catalog tracking. Overlong optional source links are
  omitted from installation metadata without truncating queries or palette data.
- Configuration imports preflight complete palette targets, conflict-ID remaps
  and quotas before any settings/network mutation. Definitions and both selections
  restore atomically; the overall cross-store import is not atomic. Legacy
  backups preserve installed definitions; only modern REPLACE recovers corrupt
  palette storage.
- Utility canvases and unscrolled utility top bars use `surfaceContainerLowest`; grouped
  panels and menus use `surfaceContainerLow`, with primary section headings and meaningful icons.
  Short noninteractive metadata uses the wrapping neutral `MetadataPill`; addresses, fingerprints,
  security disclosures and operational statuses remain readable text, not decorative chips.
  Selected utility rows/tabs use `secondaryContainer`/`onSecondaryContainer` and retain native
  indicators and selection semantics. Tertiary utility fills are reserved for settings-search targets;
  content swatches and conversation colors are not utility chrome.
- Settings navigation uses supporting-size summaries and mirrored chevrons. Home
  dividers align with row titles; Networks separates peer networks and bouncer
  families without splitting a bouncer from its children. Disabled rows mute the
  action label while keeping explanations and current values readable.
- Settings search localizes its catalog only for a nonblank query and reuses it
  while the query changes. Configuration, network, and upload changes refresh it.
  Android Back and toolbar Back close active search before leaving Settings;
  the X action still closes search directly.
- Chat-list and folder previews default to the latest visible message, notice or
  `/me` action; Settings → Chat → Conversation can include system events. Preview text, sender
  and time come from the same row. Unanchored, unpinned chats sort by that preview time.
  The setting does not change unread counts, timeline visibility or history activity.
  When Show typing indicators is enabled, a connected chat row replaces its preview text
  and sender with the live animated typing label until typing clears. The timestamp, unread
  badges and row order continue to use the underlying chat state.
  Cards keep message previews on one line and let conversation names wrap to
  two lines at large text sizes. Network, sender and timestamp labels have
  bounded widths, and count badges can stack when space is tight. Timestamps
  align with the title line and keep their full accessible text when ellipsized.
- The chat-list canvas, section headers and chat rows share theme `surface`; other utility
  canvases keep `surfaceContainerLowest`. The scrolling viewport extends to the Scaffold's
  window top, including the status area. Its initial content padding reserves the measured
  top bar (status inset included exactly once), active-scope chip and complete folder/pinned
  header, preserving resting row and archive-pull positions. Those headers remain sharp,
  stationary overlays at their original coordinates; scrolling cards genuinely pass beneath
  both the title/status area and the folder strip.
  Only a mounted scrolling viewport owns the cached Compose capture layer, including archive
  and no-folder modes; removing the list for an empty state releases its source even if
  folder tabs remain. Title, scope, folder, pinned-Mentions, archive, mini-player and FAB
  overlays are never captured. The transparent top bar's rectangular backing covers its
  full bounds, including the status inset; the folder backing retains its rounded capsule
  and unpainted external gutters. Both replay the same live source at their actual root-relative
  offsets through bounded native blur on API 31+, then add the unread chat-card tint.
  Defaults remain 32dp blur and 60% opacity; Appearance saves independent chat-list opacity/blur.
  API 26–30 keeps the same unblurred tint.
  Sampling extends beyond each backing before its final shape clip. No bitmap copies, redraw loop or foreground
  blur are involved. Title, icons, system status glyphs, tab text and badges stay sharp.
  Selected pills, coverage glyphs and activity dots use the secondary-container pair;
  unread and mention badges retain their independent semantic colors.
- The chat list, conversation and portal share one saveable split-pane width.
  Narrower windows constrain the displayed width without overwriting the preference.
- Anchored channels and queries occupy a manually ordered tier above ordinary pins,
  within the current network/folder/archive scope. Drag handles and accessible moves
  exchange the visible rooms' global slots without shifting hidden rooms; unanchoring
  restores the room's prior pinned state. Room 51 adds nullable anchor order.
  Configuration snapshots include portable chat identities, pins and anchor ranks.
  Deferred identities are indexed in app-state storage and deleted with their
  networks. Newer user edits win over late identity claims. Legacy snapshots
  without placement data leave local placement unchanged.
- Folder editing seeds the draft from the first combined folder and chat snapshot.
  Unsaved names, icons, memberships and filters survive activity recreation and later
  chat changes. A missing folder cannot be saved or deleted; each chat is one labeled checkbox.
- Archive pull hints, the revealed folder and the archive-only route share the chat-card
  8dp horizontal/2dp vertical gutters, 16dp shape, 12dp inner inset and density-scaled
  avatar host/vertical padding. `titleMedium` labels may wrap at accessible font scales;
  their shared measured extent, including gutters, drives both pull geometry and list
  translation. The resting fill matches unread chat cards; armed feedback uses `secondaryContainer`.
  Pull input reads that measurement live, including before the first recomposition, and keeps
  one release observer/nested-scroll connection across card remeasurement and armed feedback.
  Pulling through 85% of the measured row emits the first haptic and “Keep holding…”;
  1200ms continuously above the 70% disarm boundary reveals the folder while still held,
  with distinct confirmation feedback and an accessibility announcement. Disarm/rearm
  restarts the hold but never repeats the first tick within one gesture. Real pointer-up
  and native cancellation stop the timer synchronously; unfinished pulls settle hidden,
  while a completed reveal survives either. Consumed vertical drags finish release at
  nested pre-fling after queued deltas drain; the successful gesture cannot scroll or hide
  its newly revealed card. Remeasurement keeps the hold deadline and uses live geometry. Exposure
  stays 1:1 through one row, then uses 0.2x resistance with a row-scaled 16dp cap. Settling reuses
  `MotdMotion`'s distance-scaled 200–300ms quintic ease-out. Eligibility loss or pointer-lifecycle
  cancellation resets an unfinished pull; card remeasurement does not.
- The drawer keeps native `titleLarge` text and unchanged ceramic artwork. A local
  alignment line centers the resolved font's `motd` ink bounds on the logo's rounded
  body, excluding its speech tail; system/UI font scaling and imported fonts retain it.
- Network/history status lives directly under the contextual title inside the existing chat-list
  TopAppBar, never in a card, extra full-width stripe or the list's flow. The actual `motd`
  wordmark uses original `titleLarge`, vertically centered on the native navigation/actions
  at idle while retaining its start alignment, and `titleMedium` above active status.
  A native full-size measuring sibling reserves title geometry inside a stable header Box;
  only the single accessible wordmark's size/placement changes, never subtitle/actions/viewport.
  Native subtitle visibility keeps the title compact until outgoing status has finished fading,
  so the restored centered wordmark cannot overlap it. Scoped/context titles and selection
  actions retain their existing typography.
  A permanently reserved `bodySmall` subtitle measures the native maximum of localized
  singular/plural issue labels through `Int.MAX_VALUE` (the representable count bound),
  Connecting and Syncing History · 100%. Visible text uses identical native wrapping parameters,
  never count caps, ellipsis, font shrinking or a line cap. At normal font scales the native
  measurement uses only the necessary extent; accessible fonts/narrow panes may wrap.
  The native app bar measures its title and controls together, keeping the minimum height
  and a small vertical title inset. Font, width and contextual-mode changes may enlarge the
  resting header; activity, issue-count digits and percentage changes cannot move actions,
  header or chat rows. Only default wordmark glyph/layout size and placement change with status;
  its full-size host and subtitle origin remain fixed.
  Selection retains all four actions, with the count on their centerline and equal space above
  and below for the compact native ring/warning cue. On leaving selection, only the restored
  title and actions participate in layout. The non-live cue exposes the counted issue label
  when issues own the headline, with details in the inspector.
  Determinate history (`total > 0`) always wins over issues and Connecting: localized
  `Syncing History · n%` uses a primary-colored native done/total ring, a clamped fraction and
  overflow-safe integer-floor percentage, without labeling that ring as an issue.
  Counts are settled history targets, not bytes/messages. Errors remain untouched in raw state,
  overflow attention and the inspector; displaying history progress never acknowledges them.
  Without a positive total, `Network issue (1)` / `Network issues (n)` wins for relevant active
  unacknowledged episodes, never summed occurrences, distinct networks, recent records or
  acknowledged tombstones. Then Connecting wins, then indeterminate `Syncing History` if
  history work exists. An unknown total alone is not an issue and never invents a cause.
  This policy remains global in default/scoped/selection, independent of the seen watermark;
  archive/invitations count connection episodes only and omit header history work.
  Issue-owned cues use theme error; without any live work a small warning replaces the ring,
  including selection. Selection keeps the same category precedence without adding text/actions.
  Existing Connecting and aggregate history anti-flash/minimum-visible timing remain;
  the latter also gates per-row queued cues. Exit retains the last label/ring/warning while
  contents fade, never changing reserved height. A separate localized polite announcement
  speaks only the stable category (Network issues/Connecting/Syncing History), never count/percentage
  ticks. Counted labels stay readable from the non-live native ring/warning cue; changing range
  remains non-live and visual text is excluded from duplicate accessibility speech.
  Idle measuring text has no semantics, and headline/text/range clear immediately on idle,
  with no idle/completion announcement, completion message, snackbar, separate numeric badge
  or resurrected swipe-hide latch. After exit fades, healthy idle has no text/ring/warning.
  Details, recovery actions and independently updating aggregate history progress remain
  in the existing global Material inspector, available outside Archived Chats without replacing it.
  The localized `History sync progress` track keeps native range semantics, clamps engine
  progress to 0–1 and retains zero for unknown totals; no invented total text is shown.
  Waiting/queued work remains in per-network summaries without changing per-row waiting cues.
  Outside Archived Chats, both overflow buttons and their `Network activity` entries show a static
  theme-accent dot for unseen active unacknowledged issues. Screen readers announce the new state
  without changing the label. Invitations keeps its always-available inspector action; Archived Chats
  has no inspector action or inspector-specific overflow attention, including during selection.
  Every inspector entry baselines the navigation-entry VM-owned seen watermark, without acknowledging
  or resolving issues. All-active-clear removes attention even with recent records. There is no hide latch.
- `ChatListViewModel` eagerly captures observed connection/history failures even without screen
  subscribers. Its issue queue and seen watermark belong to the retained chat-list navigation entry.
  A new entry gets a fresh queue/watermark; no process-wide presentation state is shared.
  A small in-memory ledger retains one episode per network connection or history source status-map key.
  A different exact cause replaces the prior episode, honestly marked Replaced in newest-first recent
  activity (capped at 20); acknowledged episodes are discarded on replacement or finish.
  Same-cause retries count reentry, not duplicate snapshots, without undoing acknowledgement.
  Failed/Partial are history severities: switching them updates the same episode.
  A monotonic attention sequence advances only for new causes/episodes or actual severity increases,
  not retries, revisions, names, progress, acknowledgement or recovery; clearing recent cannot erase it.
  The eager unseen derivation requires unacknowledged current issues and resets on a new VM session.
  Acknowledgement is explicit and exact episode/revision guarded, including retry and unknown states:
  it hides promotion, the history error badge and full issue rows, never source status or retries.
  A compact acknowledged-still-active count avoids claiming recovery. Only severity increases or a
  different/new episode re-arm acknowledgement; ordinary same-cause retry remains quiet.
  Current unacknowledged issues precede compact named network/status rows with native action menus.
  Details explicitly expands selectable full reasons and first/last/occurrence metadata from two-line
  previews. Recent is collapsed by default; its Clear action only empties recent and invalidates delayed
  recent navigation, preserving active suppression, source state, attention and the seen watermark.
  Closing the inspector acknowledges nothing; recovery/navigation actions hide it before dispatch.
  Recent records retain their honest disposition and usable navigation; later target deletion disables
  their actions without rewriting the earlier recovery outcome. The inspector remains global outside Archived Chats.
  Ready proves Connected; deliberate offline and deletion mean Stopped/Removed. History disappearance
  means No longer reported, not repaired; Unavailable and unknown connection absence are not recovery.
  History Retry requires the exact current episode and source kind/reason, canonical buffers and the
  current-client guarded reconciliation API. Connect rejects Ready/Connecting/Registering sockets.
  Certificate consent stays separate.
  History issue identity follows the source status-map key even when repository observation returns
  a redirected canonical room; navigation/reconciliation validate that room's network before using
  the issue network's live client. Reconcile accepts a separate `statusOwnerId`: Room writes, cursors
  and coalescing remain canonical, while Queued/Syncing/terminal status and its generation belong to
  the original observed source. Canonical and redirected status owners attach to the same flight,
  replay its current phase or terminal, and settle through the existing guarded session without
  duplicate wire work or resurrecting dismissed generations. Ordinary consumers (including chat's
  operational room, not its stale route) use the canonical room ID as their status owner.
  Reconcile-only publication never takes the network retirement guard; network sessions retain
  retirement-before-session locking. Syncing broadcasts snapshot their owners so synchronous
  observers can attach another owner without invalidating the current iteration.
- A room's `CHATHISTORY MESSAGE_ERROR` is a retryable room failure, not a reason to
  restart reconnect catch-up for the network. The room keeps its stored messages, cursor,
  gaps and advertised activity. Healthy rooms continue. Reconnect discovery searches
  beyond device time so a skewed latest message cannot hide an entire target. Only
  discovery, never a room's `LATEST` response, can advance the network checkpoint.
  A failed historical backfill seed still leaves its page uncheckpointed.
- Startup splash plays the active spark cut without opening or final still holds.
  Once the root local settings/database snapshot resolves, remaining motion is capped
  at a nominal 200 ms without restarting the cut. Handoff and animation share a
  five-second deadline; completion removes both launch covers, and a late platform
  callback cannot restart the overlay.
  Tapping either app-owned cover dismisses it immediately, even before local data is
  ready; loading continues in the app. The OS launch window still waits for the first frame.
  Only a normal launcher start reports fully drawn for the active chat list, after the
  root preferences and local list state load and the cover is gone. An onboarded empty
  list counts; onboarding, incoming content and deep links do not. No IRC or history wait.
- Community discovery offers one inline chat-list invitation across new and existing
  installations, plus a permanent About action for `#motd` on Libera.Chat. The
  invitation is handled only when actually visible or known membership suppresses it;
  a late self-JOIN removes it. Displayed invitations stay available for the current
  visit until acted on, but do not recur. Initial placeholder state is not eligibility.
  Explicit actions reuse an identified direct or bound bouncer route; ambiguous
  routes require user choice, and offline/missing routes use connection/setup UI.
  A persisted joined buffer confirms navigation, not transport write acceptance;
  rejection, disconnection and timeout remain visible. Promotional preset enrollment
  is retired without changing user commands, existing memberships or normal rejoin.
- Preview-bearing preference choices save immediately and stay open for comparison, with one
  prominent selected sample; per-chat layout samples follow the same override/default/global
  inheritance as chat. Fictional examples reuse production renderers with local data and isolated
  avatar, action and theme environments, without remote lookup or real chat actions.
  Native whole-row radio selection owns one selected-state target of at least 48dp; wrapping
  labels and scrollable forms keep choices and editor actions reachable.
  Selected radio labels, supporting samples, and their custom-font action share matched
  container ink; transient search fills remain visible above selection and fit that ink
  through the fade before restoring the normal selected backing.
  Topic editing uses one native field state for raw IRC text, reactive formatting and click-time Save.
- Appearance's emoji-set selection is independent of the general UI font and defaults
  to System. Only pinned Noto/OpenMoji/Twemoji fonts download, on explicit request; bounded
  streaming, digest/platform validation and atomic installation preserve the previous
  font on failure or cancellation. Backups contain the selected ID, not font bytes;
  missing or corrupt installations resolve honestly to System.
  Twemoji's pinned release download permits only bounded redirects to its repository's
  GitHub release-asset path. Bundled notices are accessible from About, outside the picker.
  Bundled Unicode metadata recognizes the longest complete sequence before checking
  set coverage. Shared text/editor renderers preserve raw Unicode, formatting and
  offsets; unsupported sequences retain native fallback. The Compose picker shares
  recents and sticky variants across composer/reactions without bundling artwork.
  Picker search replaces the category strip and grid inline, including variants.
  Closing it restores category and scroll position without changing the draft.
  While searching, the composer keeps the picker visible above the keyboard.
- Receipt-time highlight nick and IRC case mapping persist with each message in Room 52.
  Recorded own-nick body matches share the roster's None/Bold/Chip pipeline, using
  stored case mapping and normal URL/code exclusions without duplicate chips.
  Transformed display text does not reuse source receipt provenance; historical
  unknown or reply-only highlights retain the row cue without fabricated trigger spans.
  Received typing indicators default to the header; Above composer uses a localized
  animated surface rather than timeline rows. One author's arrival clears only
  that author, expiry collapses the surface, and idle layout reserves no gap.
- When a single sender group fills the readable IRC timeline and its native nickname
  has scrolled out of view, a passive nick and avatar overlay follows the group.
  It respects avatar settings and never reserves message space or intercepts gestures.
- Appearance's input style is an IRC-only preference shared by channel, query,
  and server buffers. Floating, Large, and Nickname use one editor/draft path;
  Nickname's network-owned identity is decoration, never submitted text.
  Live nickname roster updates recolor draft mentions without restarting the
  active keyboard input session.
  Ordinary IME dismissal ends the editor's focus session without clearing the draft.
  Losing the window or returning from another app can temporarily hide the IME without ending the
  session. An ambiguous hide during app return waits briefly for Android to restore it; a new
  editor activation or picker handoff supersedes that pending dismissal.
  If Android hides the focused editor's keyboard while the app is away and leaves it hidden,
  the composer requests it once after the resumed window regains focus.
  An explicit picker or color handoff can restore the keyboard; dismissing the
  restored keyboard cancels any remaining picker retry.
  Autocomplete mounts a nonfocusable native popup above the input only while
  entering, visible or exiting. Its scrollable height follows the live anchor
  and safe top inset without moving the timeline. It leaves no window behind
  when idle or when there is not enough room for a full touch target.
  Emoji suggestions remain selectable when a query edit returns the same rows;
  a row from an outdated editor snapshot cannot replace the current draft.
  The input host overlays the full timeline; matching scroll padding keeps the
  newest row clear, and fully covered rows do not advance read state. Floating and
  Nickname keep tools/send/record inside their floating inputs; Large keeps its
  separate action. Stored enum names are unchanged.
  Chat settings independently control IRC microphone-button visibility (default on)
  without changing voice playback, and nickname taps default to Mention with a
  selectable User menu alternative. Mention actions share cursor/selection-aware
  insertion and use the address suffix only at whole-message start.
  Independent named presets control input corners, in-app avatar shape, chat-list
  card corners, and media-preview corners; stored `DEFAULT` preserves each surface/layout's
  heterogeneous geometry, while visible values name the resolved geometry (including the input
  layout's current radius). Theme/time inheritance also names the device's resolved mode;
  notification policy retains effective policy and its global/server source. Notification avatars remain circular.
  Nick mention style is global: None keeps optional nick coloring without added emphasis;
  Bold is the default and also works with nick colors disabled; Chip uses the original
  nick color with contrast-fitted ink and the chat-card tag's rounded shape. Inline
  labels use 85% text size with 4dp horizontal and 1dp vertical padding; long nicks
  split into bounded native fragments. Selecting text temporarily flattens chips to
  ordinary nick text for character-by-character copying, and may reflow the message.
  Literal characters and body offsets stay unchanged. Known mentions and sender names
  follow the configured nickname-tap action and retain their nickname colors instead
  of inheriting URL styling. Mention matching excludes URLs/code. Holding a nickname
  opens its user/WHOIS sheet; holding an HTTP(S) text link or preview card offers
  the default app, a browser, and Copy for that URL. HTTP(S) taps retain native routing.
  Ordinary message holds still open message actions. Concealment and transcript
  selection suppress gestures on the concealed or selected body.
  Gemini, Gopher, IPFS/IPNS, FTP/FTPS, and Telegram profile/post links open through
  Android, with Open with and exact Copy on hold. Only HTTP(S) can feed remote
  previews or media discovery, even when a non-web URI contains a nested web URL.
  IRC(S) channel links open a Motd confirmation, not an external app. Joining uses
  an exact saved host, port and TLS match and waits for current-session membership
  and its canonical row. Unmatched endpoints can prefill network setup without connecting.
  Sender prefixes and composer styling remain separate.
  Comfortable, Compact, and Two-line ACTION rows share one static four-point vector mark,
  separate from the rich-text layout and absent from selection and accessibility labels.
  The bold upright nick and italic rich body flow as `nick action` with no colon. Two-line
  has no separate sender header; short actions fit with trailing metadata and longer actions wrap.
  Comfortable retains its optional inline avatar; Compact and Two-line keep their existing grid
  without an ACTION avatar. Row semantics expose the sender and readable body and a localized
  “Action message” state description. The mark does not change the stored or copied payload.
  Appearance → Transparency and blur owns continuous 0–100 controls for ordinary PRIVMSG, NOTICE, and ACTION
  backings in every layout, with or without nickname tint: opacity defaults to 100%, and independent
  wallpaper blur defaults to Off (0), mapping linearly to 32dp at 100. Zero opacity removes tint,
  not blur; content, child surfaces, and attention markers remain sharp.
  Dimming precedes tint alpha, and contrast uses the fill composited over the known theme canvas,
  not arbitrary wallpaper pixels. Two-line tinted/ACTION fills retain their existing 90%/opaque
  baseline before multiplying opacity; zero tint keeps the existing no-elevation rule.
  Ordinary ACTION keeps its tertiary backing without a rail. Comfortable and Compact
  keep their existing incoming-mention fill and RTL-aware leading rail. Two-line keeps the
  ordinary fill, opacity, and backdrop behavior; ACTION uses the standalone 12dp rounded
  backing at the usual 4dp inset. PRIVMSG, NOTICE, and ACTION share a contrast-fitted 3dp rail
  on the logical leading edge. It has flat ends at the rounded backing's tangent points, and
  the contrast keyline follows the same straight span on translucent backings. Adjacent mentions
  in the same sender turn join flush; the rail stops 2dp short of a square join with an
  unmentioned row.
  Direct mentions (including replies to self) and alert keywords can sweep the backing either
  on live arrival in a followed Two-line chat or on first settled visibility while unread.
  The first-view path checks the canonical read boundary and preserves visible candidates
  before issuing the viewport's own acknowledgement. Both paths share a per-visit one-shot
  set. Read history, silent keywords, and reduced motion keep the static rail.
  Timestamp ink is subdued independently of delivery status and contrast-fitted to 4.5:1
  against the resolved backing in all layouts.
  Live arrival requires a new canonical socket insert, not a push, labelled history batch,
  or duplicate observation. A bouncer that sends unmarked reconnect backlog as ordinary socket
  traffic does not supply enough provenance to distinguish it from live delivery.
  Android 12+ records only the rendered wallpaper and its actual canvas into one raw GPU layer
  and one full-screen blurred layer per chat/preview intensity, shared by message backings.
  Backings sample that layer in live draw coordinates and retain their grouped outlines;
  scrolling, keyboard and entrance movement, and wallpaper frames invalidate drawing,
  not a permanent frame loop. Layers leave with composition; Off and Android 8–11 do no capture
  or blur work. Older Android keeps the explicitly labeled unblurred-tint fallback.
  Global choices preview immediately; each durable chat independently inherits or overrides
  opacity and blur through accepted Room state, separately from density. Search opens the nested
  Transparency and blur page and highlights the requested slider. Room 49 adds nullable blur;
  canonical merges retain each winner's non-null override, including explicit zero.
  Appearance's effects master preserves all saved choices. Off disables blur and forces every nonzero
  final backing alpha to one, after the Two-line baseline; explicit zero remains absent. Independent
  opacity/blur pairs cover chat header/title, input, chat-list chrome, menus/suggestions, sheets,
  both drawers, mini-players and floating buttons/orb. Defaults preserve existing paints.
  The submenu is the last Appearance entry. It groups global message controls with one actual chat
  preview and eight interface pairs with one sticky preview following group selection/focus/edits.
  Independent opacity and blur link flags are UI preferences, not paint fields. Enabling a link
  preserves mixed values until the next edit; each linked edit updates its message scalar and all
  eight surfaces atomically from the latest DataStore state. Unlinking retains current values.
  Chat overrides and fool concealment are never linked. Backup restore writes the exact global
  values and link flags together, bypassing interactive broadcasting.
  `SurfaceBackdrop` records raw page/viewport layers; consumers and native popup windows are outside
  their own sources. Chat headers/input sample the wallpaper plus the live full-height timeline;
  header and bottom-host padding reserve resting content without clipping the scrolling backdrop.
  Visible/read and top-entry alignment exclude the header's occluded area.
  Native sheet/drawer adapters capture their host for nested menus, with parent-page fallback.
  A zero-height sheet marker resolves the native moving Surface so backing includes handle/insets,
  while M3 retains all placement, IME, focus, scrim and gesture behavior. Cross-window consumers
  invalidate only after producer frame commits; no idle redraw loop or bitmap copies are used.
  The composer color sheet applies the app palette's system-bar policy inside
  its own dialog window, including when the palette changes while open.
  Appearance also selects Material (the exact existing Filled/Outlined/AutoMirrored
  variants) or Lucide UI icons. The shared native `UiIcon` leaf resolves cached vectors
  at composition time, so remembered action descriptors and persisted gesture icon
  identities remain independent of the selection. Nested samples inherit the set
  and appearance samples explicitly forward the live draft. Only the used
  `lucide-static` 1.69.0 SVG subset is converted ahead of time to 24-unit native
  geometry with round strokes; there is no runtime SVG/font loader or download.
  New ordinary glyphs need an explicit Lucide mapping before they can render. The
  chat-list regression opens both the overflow and the New conversation sheet under Lucide.
  Avatars, launcher/brand/notification artwork and saved `MATERIAL` folder icons
  remain explicit. Static message-status glyphs follow the set; custom Lottie
  clock/check/cross morphs remain set-independent artwork.
  At ordinary font scale, Floating/Nickname have nominal 52dp/48dp input minima and
  44dp floating primary artwork, retaining 48dp targets and unchanged Large geometry.
  Artwork is inset inside each native button, never around its clickable/semantics host.
  Read/refresh visibility excludes rendered leading grouping gaps, not real content;
  native unclipped row heights preserve partial visibility during bottom-up entrances.
  Opening tools expands the same floating pill around one horizontally scrolling
  row. Markdown and draft upload are direct actions, not an overflow menu.
  Large keeps its separate top toolbar.
  Voice review draws the recorded envelope as a seek control and advances its playhead
  between samples from the local player. Paused and reduced-motion review use
  the reported playback position directly. Upload settings do not send the draft.
  Toolbar long-press shows the action name and purpose, with a Markdown example;
  normal taps perform actions. Voice recording retains its separate hold gesture.
  Swipe toward the leading edge to cancel a held recording (left in LTR,
  right in RTL); the hint follows that direction. Swipe up to lock in either layout.
  The recording strip draws 1.2 seconds of live peaks on demand, separate
  from timer and chat state. The recorder samples the microphone once every
  50 ms and retains quarter-second maxima for the outgoing waveform. With
  system animations disabled, only the current level marker changes.
  All input styles use the selected palette's secondary container for the field
  and tools, with matched content ink; selected tools and send/voice actions keep
  primary emphasis. Editor ink preserves the theme-text preference and is fitted
  to the same painted fill used by IRC formatting. Comfortable incoming bubbles,
  autocomplete, day/system pills, history overlays, and voice panels share the
  secondary container roles; reply previews use primary containers. Outgoing,
  warning, and action/notice bubbles retain their distinct roles and contrast rules.
  Typing trail is off by default. When enabled, its saved style selects Torpedo
  (the default), Classic, Motion Blur, Blaze, Lightning, Railgun, or Pixiedust.
  The composer uses one frame ticker for up to four particle wakes or a single
  settling caret shape. It clips to the editor and masks the native caret.
  Disabled system animations, draft restores, and Send do not emit trails.
- Chat's positive `placeAtTop` entry snaps compact chrome and waits for its measured
  viewport before unread-row alignment. A shallow run that clamps at the effective
  bottom restores expanded chrome and waits for that layout before consuming the target.
  Target consumption preserves the final header, viewport and unread placement; settled
  reader scrolls still animate, and latest stays expanded.
  With Appearance's title-bar collapse disabled, entry placement instead waits for the
  expanded viewport and keeps ordinary toolbar actions; suspended placement reads the live choice.
  The compact bar starts at 48dp with a 20dp resting avatar. Back and More stay in the header;
  Jump to newest sits beside the composer when there is room, or in the header when the editor
  needs its width. The dock opens and closes with the composer instead of snapping its width.
  The controls never cover message text. A docked jump exits in place and the reply and editor
  regain full width; new jumps appear in the header while typing. Inline member counts share the
  title baseline when there is room and keep separate text semantics. Expanded headers stack the count below the title,
  and accessibility text can grow either bar.
  Both typing placements replace the static ellipsis with the same fixed-size dot animation.
  The localized typing label remains accessible, and disabled system animations leave static dots.
  Entry's frozen unread metadata reads only the resolved canonical room, reusing the
  chat-list visibility policy and entry's paging spec rather than awaiting the whole list.
  Fresh anchor reads run sequentially on IO rather than returning through Main after
  each query; the caller retains entry-snapshot and target publication.
  The timeline becomes visible once fresh payload admission and measured entry placement
  permit it. Chat art loads in parallel, but both the viewport and blur captures use a
  neutral theme surface until the first admitted timeline or a terminal empty/failure state.
  A small progress cue fills the wait. Jump-to-newest waits for a usable viewport, not
  server sync. Ready artwork and rows appear without an entry fade; later refreshes do
  not re-hide the art.
  At the existing 1.5-second timeout, an ordinary retained return can restore its freshly
  certified last confirmed viewport. That visit ignores late automatic targets, but explicit
  jumps remain available and reading still waits for fresh metadata.
  Measured window identity wakes the entry fallback only while admission is pending.
  Once placed, surviving keyed timeline rows ease history reflow with native placement-only
  motion, never a refresh fade. Entry alignment, reader scrolling and active live/send gap
  animations retain exclusive placement ownership.
  The reply-jump pulse redraws only the target highlight without recomposing the row.
  Swipe-to-reply keeps its resting row height and draws its indicator only during the gesture or settle.
  History-gap dividers keep the same native content subtree when appearing or closing;
  expanded network batches, invite actions and transfer rows are not remounted by seam changes.
- The conversation gallery pages retained visible events. DCC filenames and their
  source events come from the same Room snapshot; pruning, redaction and room changes
  invalidate the view. Gallery browsing never fetches history or remote thumbnail bytes.
  An explicit source jump rechecks the exact retained identity. Date search uses local
  calendar days and exclusive next-midnight bounds; server searches remain explicit.
- Forwarding destinations observe the whole chat list only while the forwarding picker
  is open. Dismissal cancels that subscription and clears its targets; preview edits do
  not restart it. Confirmation still freshly validates the source, destination and connection.
- Wallpaper Workshop keeps the design-name field mounted when the keyboard
  switches the editor to its compact layout, so typing retains focus.
  Proof compares unsaved and saved artwork without writing preferences.
  Undo keeps bounded recipe snapshots and referenced SVGs in its private staging area.
  A standalone design file has one recipe and its required SVGs, never chat or photo data.
  Incoming design bytes are validated off the main thread; only the delivery token enters
  navigation. Explicit Save or Apply is required to persist a design.
- Chat wallpaper fills the outer Scaffold's unpadded viewport, so header collapse
  and reexpansion cannot translate pattern tiles or resize a cropped image.
  Workshop layouts repeat at 512dp with seeded toroidal placement and a bounded
  vector, geometry and tile cache. Matching ready tiles paint immediately.
  Backdrop gradients span the wallpaper viewport once, independent of the repeated ink.
  Gradient stops, angle and intensity do not invalidate placement.
  Global selection and authored library share one DataStore transaction; canonical
  chat overrides and deferred portable identities are independent from placement in Room 53.
  Only validated outlines enter the renderer. Low pattern contrast uses the existing
  opaque message role backings without recoloring the artwork.
  Normal Two-line message and ACTION fills admit subtle wallpaper while retaining their
  backing tint. Opaque ink is contrast-normalized for wallpaper extremes;
  Dimmed and contrast-limited fills remain opaque.
  Two-line sender turns round only the painted outer corners; each message keeps its own
  full-width layout and hit target. The same outline bounds tint and wallpaper blur.
  Ordinary Two-line message borders are faint and enabled by default. Flush joins share the
  thickness of one border. Appearance → Messages & Input → Message Layout sets the global
  default; the chat's Conversation layout can inherit, show, or hide them without affecting
  mentions. Room 64 adds the nullable override; canonical merges preserve the winner's
  explicit choice, including off.
  The transparent foreground consumes Scaffold and IME padding; only the measured
  composer host reserves the bottom navigation inset. The timeline extends beneath
  the gesture handle while resting messages clear the complete composer host.
  A stationary alpha mask fades scrolling messages only behind the measured title
  and composer hosts, following expanded/mini headers and composer/IME changes.
  The fade draws only the two edge bands unless they meet.
  Wallpaper uses matching boundaries in its fixed viewport; the readable area
  between hosts stays unfaded. Header, composer, and docked controls remain unmasked.
  After Send at the followed live end, the durable outgoing row takes its full height on the
  first visible frame and the rows above it make room without a placement spring. For a live,
  single-row composer send, an overlay moves the real painted bubble from the field to the
  row without fading its text or measuring the list on animation ticks. The row can claim
  the animation within 500 ms of Send, including time spent waiting for local persistence
  and Paging; the deadline does not delay the row or extend its animation. The editor
  clears immediately. Keyboard insets move the viewport independently, and echo and failure
  update the same durable row. Reading history does not jump back to newest. A submitted
  reply stays hidden until draft acceptance or rejection. Updating a room's read anchor
  does not resubscribe to its roster; member queries switch only when the resolved room ID changes.
  Comfortable and Two-line share the overlay transform; Two-line lands on its inset,
  start-aligned backing without moving its metadata or body relative to the row.
  Decode the typed chat route once per back-stack entry so its IRC-link handler stays stable
  across updates that do not change the conversation.
  The root presentation host resolves its chat-list owner from the live back stack.
  Settings Back only pops its own entry; an exiting screen cannot pop the chat list.
  Detail navigation observes canonical routing fields rather than chat-list previews.
  Tracked nick presence is collected by open chat sheets and visible query rows. It does not
  republish ordinary chat state or rebuild the warm chat-list drawer.
  An echo that only retimes a room's local read anchor updates the unread badge without
  republishing the room's chat UI state.
  A bounded batch of newly presented live rows can animate at the followed live end.
  Rows must become readable before advancing MARKREAD.
  Late preview growth owns row placement while its size animates.
  Preview and audio effects observe readiness without passing scroll-state changes into message bodies.
  Plain-text rows skip extensionless audio URL discovery; rows with links retain the usual media checks.
- Outgoing acceptance transfers ownership from the draft to durable transcript rows before
  waiting for transport. Ordered per-network service work retains lifecycle protection;
  immediate-wire consumers explicitly await its outcome. Pending rows show a spinner,
  then confirmation or failure. Failed rows show a status and eligible retry beside local
  inline deletion confirmation. Cancel or Back keeps the row; confirmation only
  removes a row still locally failed.
  Forwarding closes on durable acceptance.
  Ordinary composer sends reuse the current saved draft version after a read-only ownership check;
  an unsaved revision still has to persist before submission. A draft overwritten by a newer
  writer is not restamped. Service preparation runs on IO, and acceptance clears only the
  submitted version, including when the submitting coroutine is canceled.
  Plain editor text keeps its native UTF-16 offsets without IRC formatting serialization or parsing.
- Scheduled text stays in a device-local Room queue, outside the transcript until its
  registered network and current-session channel membership permit dispatch. A
  persisted Android job requests a temporary connection for due timed messages;
  explicit disconnects and the 24-hour overdue boundary suspend automatic sends.
  A durable claim prevents simultaneous dispatch; interrupted or ambiguous writes
  require review rather than automatic replay. A socket write is not delivery.
- Inline reaction chips clip their press indication to the same capsule shape as
  their fill and border, independently of chat-shadow elevation.
  Reaction-window, saved-position and displayed-depth observers follow the current paging-items
  instance when a visibility change replaces the generation.
- Timeline paging subscribes to native `messages` invalidation before reading a Room page.
  A confirmation committed after the first SQL read but before its caller resumes discards that
  generation; the replacement page keeps the canonical event ID and viewport/read anchors.
  This covers Room 2.8.5's initial-load invalidation gap without a separate delivery-status store.
  At the settled live end, the composer can render committed outgoing rows before Paging publishes
  them. The canonical ID keeps the same list key; a row from Paging wins in the same frame.
  Projected rows never count as a measured Room page, and readers in history use Paging alone.
  If confirming an existing send moves it to index zero, an already-following viewport stays
  pinned without replaying its entrance. A reader scroll or explicit jump keeps viewport ownership.
  A settled, measured live-end viewport can refresh from a single native page when the new page
  still covers its unchanged visible rows, the older neighbor or presence run, and the prefetch range.
  If the same lease remeasures the same snapshot during the query, the returned page must prove
  coverage of the newer measurement; a replaced snapshot or revoked viewport cannot qualify.
  One same-position confirmation that changes only delivery metadata may use that page. Changes
  to the timestamp, order, body or other row fields still require the ordinary refresh.
  Cold entry, history, jumps, and other replacements retain the ordinary native window.
  A retained load defers to its room-version bracket while in flight, and table-wide commits
  afterwards only trigger a conflated version recheck, so commits elsewhere cannot restart it or
  discard a page on its way to the screen. Notification deferral and the last concurrent load's
  drain share one short monitor; the ensuing recheck runs outside it and refreshes only if this
  room changed. Rechecks blocked by any entry load remain pending until the last local or mediator
  load ends, including remote failure/cancellation; the drain revalidates source/query ownership
  before reading. A Room source tripped by an unrelated commit is replaced at the next load within
  the same generation.
  Observer registration uses the repository's injected IO dispatcher (`Dispatchers.IO` in production);
  deterministic Paging fixtures supply their test scheduler so draining it also completes registration.
- Chat-list navigation owns a two-room LRU of native `cachedIn` page events. A root UI-only
  host retains each slot's native presenter, list state, header and confirmed viewport across Back;
  it renders no hidden rows and owns no chat effects. A fresh ChatViewModel owns every visit's
  unread snapshot, hidden reveal, drafts, positioning intent and read permission. Retained list
  state is never measured against an artificial empty generation.
  Admission validates canonical room/network/identity, complete visibility and a committed
  per-room revision with its session token, kept by persistent `messages` triggers. The production
  database-open callback installs tracking on existing databases, after migrations and after dev-only
  destructive downgrades; closing and reopening preserves committed revisions and their session.
  Reads that open or browse a chat never take the writer: they run outside transactions, start with `SELECT`
  (Android sends any other leading keyword to the writer's connection), and use plain queries
  rather than one-shot Flows. Every observed table stays tracked for the process lifetime, so no
  observer has to install triggers while a history write holds the writer. Native sources
  bind pages to one cohort; publication acknowledgment requires actual returned references or
  exact complete-window equality, including placeholders and every entity field. Fresh measured
  placement and a final committed-context barrier precede first visibility.
  First-unread entry aligns a visible target directly and measures after scrolling an offscreen target.
  Screen visibility policy tracks custom presence kinds as well as the mode, so changing
  selected kinds cannot leave a fresh matching paging generation behind a stale admission gate.
  Each retained slot is limited to 1500 resident entities and 1,048,576 UTF-16 characters,
  accounting for coexisting native replacement windows rather than cumulative refresh traffic;
  the two-slot logical text bound is 4 MiB, not a total heap cap.
  Coarse Room invalidation does not clear detached presenters or eagerly reload them for unrelated
  rooms. Detached slots pause new local and remote demand; a revoked queued source checks its own
  permission before Room binds count/page SQL. An already-started local load remains accounted.
  Backgrounding evicts detached slots; attached local refreshes retain their existing allowance,
  while remote history requires foreground. Exclusive lease tokens reject stale disposal and
  viewport callbacks. Owner destruction retires slots and awaits structured observer cleanup.
  Slot snapshots publish under the cache lock, preventing an older background eviction from
  overwriting a newly acquired presenter's host list.
  Persistent tracking metadata sits outside Room's versioned entity schema. Native retention reuses
  the existing message renderer and public Room APIs.
  A settled visit may hand its native presenter and viewport to an exact-spec successor for
  a temporary Hidden-fool reveal change. The predecessor loses query/effect authority;
  its current native window counts toward successor residency but never grants publication
  proof. Read, save, displayed-depth and paging effects wait for fresh successor admission.
- Smart presence uses one shared SQL predicate for the timeline, positional counts,
  and anchors: a normalized actor must have sent a conversation message in the same
  room within the preceding five minutes, or at least five within the preceding
  seven days with the last prior speech within one hour. All backward windows include
  their lower time bound and are relative to the presence event, not the current clock:
  historical presence does not expire merely as wall time passes. JOIN additionally
  becomes visible when that actor speaks after it within five minutes (inclusive).
  Same-time speech retains the existing timestamp-inclusive backward eligibility.
  Other presence kinds do not look forward. New speech invalidates Room paging,
  revealing the earlier JOIN in the same positional-count and saved-anchor domain.
  Own presence and netsplit/netjoin aggregates remain visible; Hide all still removes
  every presence kind. Presence never becomes preview, activity, or unread content.
  Speech evidence uses the covering `(bufferId, normalizedActor, kind, serverTime)` index.
  A lazy hour-grace gate skips redundant recent/threshold seeks for silent actors;
  recent speech is a subset of that grace window. Exact counts still traverse room
  candidates, but each evidence seek excludes presence churn before its time range.
- Nickname entries in Fools remain global and editable. Marking a verified IRC account
  from a profile follows that account through nick changes on the same saved network.
  An account mark never applies to someone just because they use the same nickname.
  When an account cannot be confirmed, marking uses the nickname.
  Per-entry preferences inherit or override Dimmed/Blurred/Collapsed/Hidden visibility
  and independently opt into mention/reply or DM notifications. Fresh lists default to
  Dimmed; legacy populated lists retain implicit Collapsed. When both rules apply,
  the more restrictive visibility and notification choices win.
  Dimmed messages and Collapsed placeholders count as ordinary unread; Hidden never
  counts, even during temporary reveal. Mention attention additionally requires its
  category permission. Previews, activity ordering and the ALL feed still exclude fools.
  Explicit jumps reveal Hidden before positional counting and wait for the matching
  paging generation. Show fools and per-row expansion are session-local, not preferences.
  Show fools survives presenter replacement within a chat visit; toggling it off clears
  row exceptions and restores each fool's current explicit or inherited visibility.
  Blurred conceals only original body text, translations and transcripts: authors/avatars,
  timestamps, reply cards, media, audio controls and reactions keep their native rendering/actions.
  Each text renderer uses the row's stable reveal owner. Inline Compact/ACTION paragraphs retain
  one rich-text layout, with the body boundary annotated during construction and native range
  paths handling wraps and bidirectional text. Android 12+ applies bounded 40dp native body blur;
  effects Off and Android 8–11 use an opaque body-range mask, never readable unblurred text.
  Range paths are built only for the matching native paragraph; text/preview changes cannot reuse
  an old layout's offsets. Media-only inline rows retain an explicit empty body instead of masking
  their remaining prefix.
  Concealed body links/selection/semantics are unavailable; the first body tap reveals without
  running its link or row action. Visible sender links remain native, including accessible sender
  actions. Search parent keyboard/accessibility/hold actions also reveal first; independent sharp
  author/avatar/time targets retain origin navigation. Restore conceals immediately without
  outgoing text pixels or remounting media/transcripts.
  Exact jumps still expand only their target, independently of the show-all toggle.
  Show/Restore keeps unaffected rows painted while native fool-only fades and size transitions
  run. Hidden rows finish their visibility exit before Restore changes the SQL filter;
  real redactions and permanent policy/new-visit cutovers have no outgoing-pixel grace.
  Automatic entry repair never reveals Hidden: it reapplies current visibility through the shared
  unread/saved-anchor resolver, preserving offsets only while their row identity remains meaningful.
  Exact jumps accept native short-chat scroll clamping only when the exact measured
  row is fully inside the usable viewport, clear of the composer.
  Dimmed ink uses a known opaque fill and a 4.5:1 contrast floor, not whole-row alpha.
  The shared immediate editor serializes field changes against committed preferences.
- Message actions offer **Select text** for readable, nonblank bodies. The sheet closes
  before the original timeline body receives Android selection handles and partial Copy.
  After sheet dismissal, the current reveal policy is revalidated before selection starts.
  The replacement selectable text must report its own layout and its container
  position before the initial range is applied.
  Selection includes the complete IRC-plain body, including previewed URLs; compact and
  ACTION prefixes are excluded from the initial range. Whole-message Copy retains the
  original payload. Back, outside taps, native Copy, row disposal and live concealment
  end selection, removing its handles and toolbar.
- TLS policy, Android KeyChain integration, proxy selection, and embedded
  obfuscation are injected at the `:app` boundary so `:irc` stays pure JVM.
- Each saved network owns its own ordered post-connect commands. `ConnectionActor`
  runs them once per physical Ready connection after registration; plaintext
  configuration backups omit them because commands can contain credentials.
- IRC TCP/TLS uses okio over `Socket`/`SSLSocket`. App-side WebSocket transport
  uses the pinned OkHttp dependency. Link metadata and attachment uploads retain
  their `HttpURLConnection`-based streaming implementations.
- Hosted uploads and outgoing DCC prepare size-bounded private copies before opening
  a connection or advertising an offer. Each attempt snapshots the shared, default-on
  metadata preference; disabling it skips parsers and preserves original bytes/names
  without bypassing size limits or local-source validation. With stripping enabled,
  byte-sniffed images retain compressed pixels and animation with required presentation
  metadata; native AV remuxing copies allowlisted track fields, and Ogg processing
  removes vendor/user comments. Sanitized names and actual sizes flow through transport
  and history. Unsupported originals require per-attempt consent; malformed supported
  media never automatically falls back. Consent retains the matching file/network
  through screen recreation and never changes the global preference. Voice applies
  the captured policy before encryption, then stages ciphertext as opaque bytes.
  Attempt/error state uses identity so equal retries cannot retain stale consent callbacks.
  Cancellation promptly stops the owning flow and requests HTTP disconnect or closes
  DCC sockets. Temporary files have explicit success/error/cancellation ownership,
  with bounded buffers rather than bitmap decoding, transcoding or whole-file copies.
- Outgoing DCC review shows the staged wire filename and byte count, recipient, owning
  network, and the unencrypted TCP/IP disclosure. Original metadata consent opens
  this review rather than sending. Only confirmation can create a transfer record;
  the offer rechecks the same private chat and live IRC route, and never advertises
  a private address or bypasses a proxy.
  Preparation, metadata consent, and final review survive rotation of the same chat visit;
  navigating to another chat or leaving the app abandons them.
  The first staging operation after a process restart reclaims abandoned direct-send files
  without touching normal upload or media caches.
- Hosted upload confirmation checks the known size against the selected destination and
  requires new consent if the endpoint or storage policy changes before a request or retry.
  Authenticated Soju uploads also recheck the disclosed endpoint on the live IRC route.
  An unstarted shared batch can disclose a previously unavailable Soju endpoint
  when the owning chat receives FILEHOST; disclosure never starts an upload.
  The thumbnail, full-image review, and upload staging read the same private image snapshot.
  Backup-excluded Recent uploads saves the hosting receipt before generating bounded local previews:
  thumbnails, text excerpts, and media duration. History retention owns those previews.
  A hosted image finishing during rotation restores its card beside the exact URL in the
  same chat draft. The preview itself never enters the IRC message.
- After a successful Android Opus stop, the recorder adds a missing Ogg EOS flag
  to the checksum-verified final page before staging. External Ogg files still
  need to pass the strict upload metadata sanitizer without that recorder repair.
- Network-owned images, avatars, icons, video, and image Save use `NetworkMediaHttp`
  with `routeForNetwork`, native OkHttp/Coil caching scoped by network, and Media3's
  OkHttp adapter for streaming/range requests. The route lease lasts through
  response consumption and is released on completion, close, or cancellation.
  Missing/orphaned networks and broken routes fail closed; GET/HEAD requests
  and redirects carry no credentials. HTTPS retains platform validation or
  the route's destination-scoped certificate pin, never blanket trust.
  A voice bubble's details sheet reuses the waveform trace without seek controls or
  starting playback. Link actions keep their original URLs; the expanded
  file details omit the URL fragment.
  Link metadata and extensionless-audio HEAD discovery use that same owning route;
  there is no direct-preview bypass. Global avatars require an unambiguous source
  network, while imported avatar files remain local.
  Explicit avatar URL inspection is optional: consent binds the validated URL to its saved owning
  network/identity snapshot and routed media cache, never the active network; editing, retargeting
  or dismissal invalidates the proposal. Local avatar and image-document proposals accept only
  `content`, `file` and `android.resource` URIs, with avatar imports staged until Use image.
  Inspection preserves explicit Save/Publish/Upload and reversible Cancel boundaries.
  A network's self-avatar editor saves HTTPS URLs locally regardless of connection
  support. Eligible connections try to apply the saved choice; local confirmation
  does not claim the server accepted it.
  Avatar metadata prefers `draft/metadata-3` when advertised with `batch`, and
  falls back to `draft/metadata-2`. Version 3 snapshots preserve wire ordering
  against interleaved updates; local avatar overrides and sharing consent still apply.
  YouTube video links use the public, bounded JSON oEmbed endpoint through that
  same unauthenticated route, preserving the original clickable URL. Missing
  videos are negative-cached; denied or transient endpoint failures remain
  retryable. Watch-page HTML is never used as a fallback because YouTube can
  redirect it to an empty browser-support page.
- IRC profiles keep server values scoped to the live network identity. Explicit
  field writes require a correlated acknowledgment or exact readback; no new
  profile edits are queued for reconnect. Channel writes recheck joined state
  and the live PREFIX rank, and the server remains the final authority.
  Presentation order never changes canonical nicks, channel targets, or mentions.
  Shared avatar publication and device-only conversation overrides remain separate.
- The default GitHub and F-Droid build is Google-free. The opt-in Play build
  (`-PmotdPlay=true`) adds a Google Play services distributor to the same
  UnifiedPush path; it does not add a Firebase Cloud Messaging client SDK or a MOTD push relay.
  Compatible soju connections can use their advertised VAPID key to send
  encrypted push directly. A network stays socket-backed until its current
  subscription is verified. The E2E build is x86_64-compatible and
  intentionally omits the arm64-only libbox JNI.
- TTS Reader is explicitly enabled from a channel/query overflow menu for the
  current resumed chat. `EventProcessor` admits only newly inserted live
  peer messages; history, echoes, ignored speakers, muted rooms and fools do not
  authorize automatic speech. While the reader is enabled, tapping a visible
  message reads it immediately, even paused, including earlier and own messages;
  only that selected row joins the session, with the same room/audio/fools guards.
  Standalone voice-message backgrounds read the sanitized “voice message” label;
  audio playback, seek and details controls keep their own actions.
  `ReadAloudController` owns a bounded, disposable session: previous replays session
  entries, latest selects its newest entry, and leaving or backgrounding clears it.
  Selection stops audio immediately, drains the previous worker, and refreshes
  retained canonical identities and settled timeline anchors before insertion;
  it neither duplicates coalesced events nor loads neighboring history.
  Recording, competing playback and focus loss stop speech. Installed Android TTS
  generates temporary audio for true pause/resume; playback completion precedes
  the configurable inter-message gap. Only installed voices reported as offline
  are offered; third-party speech engines still receive text and are not a privacy
  sandbox. Settings → Chat → Voice and Audio → TTS Reader and the chat's Voice options
  open the same device-local voice, speed, pitch and gap profile. Voice preview
  never enables chat narration. Preference changes stop audio and cancel/drain
  the old worker before replacing speech at the same cursor and pause state.
- Local AI is opt-in. `AiExecutionCoordinator` serializes speech recognition
  and text generation with one resident model, cancels and joins actual native
  workers before unload or deletion, and unloads on backgrounding.
  Imported weights and settings are backup-excluded; transcripts are disposable
  caches and never enter IRC history. Legacy transcription and installed Android
  voice settings survive migration; retired model files/directories remain unused
  in private storage rather than being automatically deleted.
- Chat translation uses one explicit picker: on-device options, compatible
  installed translators, and Android's text-processing chooser. Google Play
  defaults to on-device Google Translate and downloads translation packs only
  on request; the existing MOTD models remain available. External apps
  receive only the selected message's plain text and may use online services;
  SEND-only handlers open externally and do not promise an inline result.
  Returned text is validated and held in the chat entry's ViewModel, bound to its
  canonical source ID, room and unchanged text. Full returned text is natively
  selectable inside a solid reply-like inset in the source's painted bubble,
  dense band, card or pill, including standalone audio players. Grouped system
  results belong only to their exact expanded line. The painted host is
  noninteractive: source click, hold, swipe and Reply accessibility actions never
  wrap returned text. Dismissible results never modify history, drafts or reply
  targets; source deletion/redaction/change removes them. External translation
  requires neither AI Labs nor a model.
  Root layout modifiers remain separate from source-region gesture modifiers.
  The session survives pause, rotation and translator round trips, but committed
  navigation to any other MOTD entry clears it even when the chat remains in the
  back stack; canceled predictive back and effect disposal do not clear it.
  Nothing is persisted across a new process.
- Chats route directly to the ordinary IRC screen regardless of channel topic.
  Search remains keyword-based; there is no semantic index.
- Book search Labs is a local default-off preference. The chat helper appears only in IRC Highway
  `#ebooks`; it starts a plain `@Search` draft. The DCC offers entry shows incoming, non-removed
  offers from the same network. Review sender, endpoint risk, and transfer status there.
  Receive results privately accepts an offered ZIP into app-private cache (16 MiB compressed cap,
  including unknown-size transfers); Save still selects a SAF destination for other files.
  Completed incoming records in chat, DCC offers and Direct Connections have a file overflow →
  Save to Downloads action. It copies the retained original bytes (including unsupported results
  ZIPs) to public Downloads without a picker or changing the source. API 29+ publishes a pending
  MediaStore download only after the copy closes; API 26–28 requests legacy storage write access
  and publishes a completed temporary file without replacing an existing download.
  Private/local endpoints require explicit Allow once consent. Completed ZIPs have View results;
  Open results ZIP remains available for manual selection. Removing a record discards only owned
  cached files; generic SAF destinations and exported Downloads copies are never deleted.
  Bounded text-entry parsing displays
  validated requests. Request sends the selected exact channel message immediately through the
  ordinary composer draft/submit path, only in the eligible joined, ready room with an unoccupied
  draft and no reply. Rejected sends restore the draft. Offers are not correlated to searches and
  transfers are never accepted automatically; users explicitly receive or save them.
- `NotificationSettings` resolves device-local global, exact-network, and canonical-channel
  policies. The first LIVE/PUSH observation freezes each event's eligibility and watch mute
  bypass; HISTORY/REPLAY supply notification context without resolving that decision.
  Watches admit live channel PRIVMSG/ACTION and pushed highlights despite policy or mute;
  ordinary `ALL` policy never bypasses mute or broadens push delivery. Self, ignore,
  foreground and read suppression remain. Fool category permissions restrict delivery
  and foreground sounds without changing frozen eligibility; watches cannot bypass them.
  Hidden can still notify when explicitly opted in, but never gains in-app attention.
  Cached/restored notification bodies reapply current category permissions on their
  next update; preference edits neither replay handled events nor rebuild posted rows.
  The device-local preview choice projects the actual MessagingStyle payload used by
  Android Auto as well as the phone card. Each alert has a private lock-screen policy
  and a separate generic public version. A preview change retires older projections;
  failed settings reads clear full projections and the observer resubscribes.
  Generic requests phone-only delivery and removes native chat shortcut metadata
  without bypassing existing Android conversation channel settings. Named query
  and channel notifications share a canonical chat shortcut across lanes without
  changing which lane bridges to Android Auto. Redaction retires affected active
  cards after the Room commit, including on replay; canonical merges retain the tombstone.
  Interrupted recovery retains the frozen decision and always presents silently.
  Recovery and live message presentation stage canonical reads and lane promotion without holding
  a presentation lock across suspension, including historical refreshes inside Room transactions.
  A shared history revision rejects stale staging; one short synchronous commit validates it before
  constructing PendingIntents, publishing both lane histories and posting/canceling Android rows.
  Read clears and room retirement advance the same revision and cancel within their commit.
  Socket and push message alerts share a fixed 30-second sliding quiet window per full buffer ID,
  across ordinary/mention lanes. Only successfully posted eligible new bodies advance it; duplicate,
  refresh, recovery and suppressed/permission-denied posts do not. New burst bodies remain in the
  notification silently; a gap of at least 30 seconds re-arms the channel-governed alert request.
  Read/dismissal preserves the window; room merges retain the newest valid winner/loser timestamp.
  The history lock guards monotonic elapsed-realtime metadata, persisted in private native
  SharedPreferences scoped to Settings.Global.BOOT_COUNT and pruned on eligible posts/merges.
  Normal process recreation restores recent windows; reboot invalidates them. If boot identity
  is unavailable, persisted windows are ignored and only the notifier's in-memory map is used.
  Native asynchronous persistence is not atomic with Android posting; channel/DND settings still
  govern actual sound/vibration.
  Android Auto support is notification-only in the same Google-free APK: named DMs
  and channel alerts expose no-UI semantic reply/mark-read actions. Generic and ordinary
  `ALL`/watch cards request local-only delivery and retain their phone actions. Each
  lane keeps its latest 25 bodies in canonical timeline order and its own read/open
  anchors. Local-only is a bridging hint, not a security boundary. Channel
  replies use the actual public `ircTarget`, never an internal alias or the mention sender.
  Reply, retry, mark-read, and one-hour mute use explicit PendingIntents to one non-exported
  started service. It stays alive until overlapping actions complete, without a
  broadcast deadline, and does not redeliver actions after process death.
  Notification replies request one reconnect when not Ready and allow five seconds for
  the current client to become Ready and, for channels, self-JOIN; expiry never queues
  a later send. Submission uses the existing durable sender once. Pre-persistence rejection
  preserves text with phone-only manual Retry. Durable acceptance retires an unchanged retry draft
  before awaiting transport and never recreates it on wire failure; uncertain delivery retains
  the durable rows with a phone-only review notice, without text-based Retry.
  Mute gates both notification lanes before waiting for Room's writer and persists a
  canonical, device-local cutoff without marking anything read. Rebuilds use first local
  receipt time to exclude muted messages even after expiry.
- Android Direct Share publishes a bounded set of eligible recent chats on Android 11+.
  MOTD ranks the shortcuts by retained message activity so Android's per-app limit
  favors recent rooms, while the system keeps final control of what it displays.
  The shortcut ID is a destination hint, not proof of consent. A validated text or link
  share opens the exact chat and waits for draft hydration. An empty composer gets focused,
  editable temporary text; Cancel or Back discards it without saving it as a draft, and only
  explicit Send sends it. A populated draft stays unchanged unless the user confirms
  **Add to draft**, which appends the text. Files with explicit URI grants still enter normal
  attachment review. Generic preview mode removes named suggestions.

- Foreground receive sounds follow the exact readable row when the active chat is
  following the live end. The sound may fall back if layout stalls; it never blocks
  ingestion. A parked chat plays the cue immediately. Leaving the foreground chat
  cancels any pending cues from that visit.

## Where to work

- `app/src/main/.../ui/` — Compose screens, components, navigation, and
  ViewModels.
- `app/src/main/.../data/` — Room, repositories, sync, preferences, and feature
  persistence.
- `app/src/main/.../service/` — connection ownership and Android lifecycle.
- `irc/src/main/` — protocol, client state machine, extensions, and transport.

Repository policy and task workflows live in [`AGENTS.md`](AGENTS.md) and
[`.agents/`](.agents/README.md).
