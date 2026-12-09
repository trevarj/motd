> **MOTD upstream triage · 2026-12-08.** Reviewed 567 open and closed issues and PRs updated since 2025-12-08 UTC: IRCv3 GitHub [specifications](https://github.com/ircv3/ircv3-specifications) (82), [website/registries](https://github.com/ircv3/ircv3.github.io) (100), and [ideas](https://github.com/ircv3/ircv3-ideas) (10); soju Codeberg [issues](https://codeberg.org/emersion/soju/issues) (305) and [PRs](https://codeberg.org/emersion/soju/pulls) (70). Codeberg's updated timestamps include old threads touched by migration. Related threads are grouped by app impact. Each checkbox includes a GPT-6.2-Astra opinion and a condition for closing it. No interoperability scenarios were run during this review.

## Act now

- [x] S15 · Prevent failed soju network deletion from removing local data.

  [soju #432](https://codeberg.org/emersion/soju/issues/432) reports a SQLite deletion timeout and rollback. The tagged [IRC BouncerServ path](https://codeberg.org/emersion/soju/src/tag/v0.11.1/downstream.go#L2708) sends command errors as ordinary service PRIVMSGs. MOTD used to treat a received reply burst as success and remove the local child before refreshing.

  **Astra: highest priority.** Require authoritative confirmation for the exact stable network ID, not English service text or the cached discovery snapshot. A regression must retain the child and history on error, unrelated replies, disconnect, or incomplete discovery, and remove it only on confirmed deletion. [soju #437](https://codeberg.org/emersion/soju/issues/437) is separate: MOTD cannot recover a NickServ notice the server never logged.

  **Result:** Guided deletion uses the current listing session and the exact `BOUNCER DELNETWORK` acknowledgement. Only a literal `*` notification can remove stored child history; empty-valued attributes remain valid. App and IRC regressions passed. A disposable soju 0.10.1 account acknowledged the exact ID after deletion; repeating the request returned `FAIL BOUNCER INVALID_NETID`.

- [x] S6 · Apply live netjoin/netsplit state in wire order.

  [IRCv3 #579](https://github.com/ircv3/ircv3-specifications/issues/579) and [#578](https://github.com/ircv3/ircv3-specifications/pull/578) cover state desync and non-JOIN batch contents. MOTD used to wait for the batch to close before applying membership.

  **Astra: concrete ordering bug.** Test that a live MODE sees an earlier JOIN before `BATCH -id`, whether MODE is inside or outside the batch. A live QUIT followed by rejoin must also settle correctly. Keep one condensed timeline entry without applying membership twice; CHATHISTORY and ZNC playback must never mutate the live roster.

  **Result:** IRC and app regressions cover interleaved state, nested response order, delayed NAMES reconciliation, EOF and reconnect, and historical isolation. A valid close emits one summary per affected room without replaying roster changes.

- [x] S7 · Honor changed multiline limits and outbound tag restrictions.

  [IRCv3 #480](https://github.com/ircv3/ircv3-specifications/pull/480) allows `CAP NEW` to update an enabled cap. MOTD refreshed SASL, account-registration and metadata values but not multiline limits. Outbound typing checked `message-tags` but not `CLIENTTAGDENY`.

  **Astra: fix the concrete value update, not speculative CAP rules.** After a new `draft/multiline=max-bytes=…`, the next send must use the new limit. The parser already accepts tags before ACK ([#619](https://github.com/ircv3/ircv3-specifications/pull/619)); [#609](https://github.com/ircv3/ircv3-specifications/issues/609) and [#601](https://github.com/ircv3/ircv3-specifications/issues/601) remain open, and [#600](https://github.com/ircv3/ircv3-specifications/pull/600) constrains server output rather than client recovery.

  **Result:** An active multiline limit update applies to the next send. A denied typing notification neither sends nor consumes its throttle. Both wire regressions passed.

- [x] S8 · Prevent a multiline batch from combining different senders.

  MOTD already used opener tags but could attribute components from different sources to the first sender. [IRCv3 #614](https://github.com/ircv3/ircv3-specifications/pull/614) proposes consistent sources; [#618](https://github.com/ircv3/ircv3-specifications/pull/618) clarifies opener tags, and merged [#583](https://github.com/ircv3/ircv3-specifications/pull/583) counts concat lines toward `max-lines`.

  **Astra: validate provenance, keep the existing splitter.** Test a valid batch, mixed-sender components, and a sourced opener that disagrees. Never combine text from two senders or require a prefix where a valid peer omits it. Do not force negotiation while [soju #372](https://codeberg.org/emersion/soju/pulls/372) and [#196](https://codeberg.org/emersion/soju/issues/196) remain open.

  **Result:** Conflicting sources fall back to separate events. Prefixless legacy cases keep their known source; a completed nested multiline message cannot be overtaken by a later response sibling. Live and history regressions passed.

- [x] S12 · Verify MOTD's public IRCv3 support listing.

  [Website PR #666](https://github.com/ircv3/ircv3.github.io/pull/666) is open and cites a source snapshot. Check the claims against a distributed build, especially metadata versions, limited client batches, and auth scope.

  **Astra: update the existing PR only where release evidence disagrees.** The website's `support.stable` means the client's stable-release column, not that every protocol in it is ratified. Give disputed cells a version and an observable supported path; not every bouncer has to forward each extension.

  **Result:** [v0.28.4](https://github.com/trevarj/motd/releases/tag/v0.28.4) contains the PR's cited revision, passed the [signed release CI gate](https://github.com/trevarj/motd/actions/runs/48034700924), and has a published APK digest matching the release manifest. The [deploy preview](https://deploy-preview-666--ircv3.netlify.app/software/clients) shows METADATA v2/v3 and multiline-only client batches. Tagged code supports SASL PLAIN and EXTERNAL and the conforming text-only `text.ircv3.net` offer. No discrepancy requiring a PR edit.

## Verify compatibility

- [x] S1 · Run the hermetic contract against soju 0.11.1.

  The [0.11.0 highlights](https://codeberg.org/emersion/soju/releases/tag/v0.11.0) add downstream `labeled-response`, `CHATHISTORY AROUND`, and pre-auth ISUPPORT; [0.11.1](https://codeberg.org/emersion/soju/releases/tag/v0.11.1) fixes partial upload files. The compatibility pass compared the old hosted 0.10.1 pin with 0.11.1 before bumping it.

  **Astra: retain one two-version history check.** The same child request must return the correct target/content without labels on 0.10.1 and with labels when advertised on 0.11.1. Keep old no-end-tag regressions and cover both response shapes; [soju #80](https://codeberg.org/emersion/soju/pulls/80) proposes changing response-batch nesting.

  **Baseline:** The pinned 0.10.1 passed native fixture history, FILEHOST and two-client read-marker probes. On the local Android emulator, TLS onboarding/import and the send/reconnect journey with a nonempty Opus upload passed.

  **Result:** With the same seeded Ergo/SQLite fixture and stock soju v0.11.1, both Android journeys passed. The same MOTD client got the same child target and retained text from `CHATHISTORY LATEST` and `SEARCH`: no labels on 0.10.1, matching request/response labels on 0.11.1 after CAP ACK. The uploaded Opus share returned HTTP 200 and all 2,402 stored bytes. Native fixtures were used because containers were unavailable. Before the follow-up, the FILEHOST probe stopped at the first `005`; a probe that waited for the token passed on both versions (row 1 versus row 3).

- [x] S2 · Exercise a FILEHOST served under a reverse-proxy subpath.

  [soju PR #440](https://codeberg.org/emersion/soju/pulls/440) changes success `Location` from `/uploads/image.png` to `uploads/image.png`. `AttachmentUploaderImpl.resolveSojuLocation` already calls `URI.resolve`, and `AttachmentModelsTest` covers other relative URLs.

  **Astra: test only.** POST to `https://host/foobar/uploads` (the advertised endpoint has no trailing slash) and verify that `Location: uploads/id.png` yields a working `https://host/foobar/uploads/id.png` share. No URI rewrite, inferred ingress prefix, or change to credential or redirect policy.

  **Result:** A localhost TLS fixture returned `201 Location: uploads/id.png` to `POST /foobar/uploads`. MOTD's compiled resolver produced `/foobar/uploads/id.png`; GET returned 200 and all 69 uploaded bytes. No resolver or credential-policy change was needed.

- [x] S4 · Check catch-up and read markers against skewed soju history.

  [IRCv3 #604](https://github.com/ircv3/ircv3-specifications/issues/604) and [#540](https://github.com/ircv3/ircv3-specifications/issues/540) explain why TARGETS ties and cross-server cursors cannot prove completeness. MOTD tests saturated ties and consumes the merged [end](https://github.com/ircv3/ircv3-specifications/pull/598) and [context](https://github.com/ircv3/ircv3-specifications/pull/526) tags. The prior device-time-plus-ten-seconds upper bound could hide an otherwise relevant target: [#565](https://github.com/ircv3/ircv3-specifications/pull/565) selects a target by its latest message.

  **Astra: add a bounded regression, not a paging rewrite.** Simulate timestamp-only history with a clock ahead by more than ten seconds; reconnect, catch up and MARKREAD. Check ordering, deduplication and that no cursor or “complete” state advances beyond proven work. [soju #370](https://codeberg.org/emersion/soju/issues/370), [#430](https://codeberg.org/emersion/soju/pulls/430), and [#431](https://codeberg.org/emersion/soju/pulls/431) track server behavior; [#382](https://codeberg.org/emersion/soju/issues/382) still tracks msgid criteria and [#381](https://codeberg.org/emersion/soju/pulls/381) the end tag. Released [AROUND #85](https://codeberg.org/emersion/soju/pulls/85) does not establish msgid support.

  **App regression result:** With timestamp-only history, a DM with an in-window message and a latest message at device time +120 s went undiscovered, and reconnect reported `UpToDate`. A separate room's `LATEST` response advanced the network watermark to +300 s without proving `TARGETS` coverage. Direct room catch-up preserved order, deduplicated replay, and selected the newest stored server timestamp for MARKREAD; an older inbound marker did not rewind it. This reproduces false convergence, not permanent loss.

  **Wire result:** soju 0.10.1 with the SQLite message store omitted `##motdtest` when its latest message was beyond `TARGETS`' upper bound, even though a retained message was inside the interval. Widening only the upper bound returned the target. A separate two-client MARKREAD smoke verified broadcast and persistence across reconnect with an unskewed clock.

- [x] S11 · Check whether soju EXTERNAL can bind ordinary child networks.

  [soju #84](https://codeberg.org/emersion/soju/pulls/84) and [#365](https://codeberg.org/emersion/soju/pulls/365) shipped downstream TLS client auth. MOTD has Android certificate aliases and SASL EXTERNAL, but guided soju onboarding is password-only. Before the follow-up, ordinary children tried to select a network in the SASL username, which EXTERNAL doesn't send; soju derives the user from the certificate.

  **Astra: root sign-in is not child-binding proof.** With an enrolled device certificate on 0.11.1, verify discovery and reconnect of two ordinarily named children to distinct stable IDs, without PLAIN fallback. If this path is needed, fix binding first; defer certificate management ([IRCv3 #584](https://github.com/ircv3/ircv3-specifications/pull/584)) and never send private keys over IRC.

  **Result:** With an enrolled certificate, stock soju v0.11.1 authenticated and discovered `libera=1` and `oftc=2`. Both original MOTD child wire sequences authenticated but had no `BOUNCER_NETID`, including on reconnect. Explicit `BOUNCER BIND <id>` after EXTERNAL and before `CAP END` returned the matching ID for each child and reconnect without PLAIN fallback. This was a wire probe, not Android onboarding.

## Follow-up from compatibility checks

- [x] S1 follow-up · Consume split registration `005` in the FILEHOST probe and bump the hosted soju pin to v0.11.1. Both stock versions and the hosted advertised-host topology passed the native upload probe. The client regression covers unlabeled and labeled history/search; no-end-tag coverage is retained.

- [x] S4 follow-up · Reconnect discovers latest targets beyond device time. Only covered discovery can advance the network checkpoint, never per-room `LATEST`; future, partial, and superseded results cannot advance it. The timestamp-only catch-up and monotonic MARKREAD regressions passed, and the wider selector returned the hidden target on both stock soju versions.

- [x] S11 follow-up · Bind EXTERNAL children by stable ID before `CAP END` and require server confirmation before Ready. Android connection tests cover two ordinary children and reject unresolved parents before dialing; the production IRC client bound `libera=1` and `oftc=2` on stock v0.11.1, including reconnect without PLAIN fallback. Guided onboarding remains password-only.

## Watch upstream

- [ ] S10 · Revisit sleeping per-channel alerts when soju supports them.

  [soju #421](https://codeberg.org/emersion/soju/issues/421) and [#73](https://codeberg.org/emersion/soju/pulls/73) propose `soju.im/notify`; settings and [the push guide](docs/ntfy-push.md) already disclose that ordinary channel traffic requires a live connection for alerts.

  **Astra: no new controls yet.** When deployed, prove one opted-in ordinary message arrives with the socket asleep, default/disabled channels are unchanged, and catch-up doesn't duplicate the notification. Keep socket fallback when Web Push isn't advertised ([#61](https://codeberg.org/emersion/soju/pulls/61)).

- [ ] S9 · Reconcile the profile codec with finalized METADATA v3.

  [IRCv3 #613](https://github.com/ircv3/ircv3-specifications/pull/613) proposes new failure codes and `774`/`775` retry handling. The app already handles `761`/`766` and legacy errors ([clear](https://github.com/ircv3/ircv3-specifications/pull/605), [errata](https://github.com/ircv3/ircv3-specifications/pull/606)). Tagged soju 0.11.1 advertises bouncer-local `draft/metadata-2`; [#416](https://codeberg.org/emersion/soju/issues/416) still tracks upstream relay and [#436](https://codeberg.org/emersion/soju/pulls/436) is a server-side invalid-value fix.

  **Astra: wait for a finalized draft or supported implementation.** Already-covered clears and denied writes don't need a second implementation. Test a genuine mismatch: an authoritative clear removes the value, a refused write preserves it, and unrelated numerics never confirm a write.

- [ ] S3 · Keep standard FILEHOST separate from the soju credential path.

  [IRCv3 #562](https://github.com/ircv3/ircv3-specifications/pull/562) is open; [soju #374](https://codeberg.org/emersion/soju/issues/374) was a request to expose the upstream token, not proof that auth is interchangeable.

  **Astra: watch until a deployed peer advertises it.** Distinct bouncer and upstream endpoints must not share bouncer credentials, including on redirects. A confirmed upload must not silently change its destination.

- [ ] S13 · Track pre-auth ISUPPORT and standardized bouncer discovery.

  soju [#367](https://codeberg.org/emersion/soju/pulls/367) already ships `draft/extended-isupport`; [IRCv3 #612](https://github.com/ircv3/ircv3-specifications/pull/612) proposes a different `-0.2` with opt-in list concatenation. Standardized bouncer discovery [#478](https://github.com/ircv3/ircv3-specifications/pull/478) and soju's `enabled` attribute [#376](https://codeberg.org/emersion/soju/pulls/376) are open.

  **Astra: don't conflate the three wire contracts.** When needed on a deployed peer, prove that renames and pre-bind 005s preserve stable child IDs and distinguish root from upstream values. Disconnected is not disabled; omission is not an explicit removal.

- [ ] S16 · Revisit soju-wide blocking only as an explicit cross-device feature.

  [soju #72](https://codeberg.org/emersion/soju/pulls/72) shipped `soju.im/blocked`; unaware clients benefit from soju's filtering of live messages and invites. Subscribing moves that responsibility to MOTD.

  **Astra: do not subscribe just to display the setting or upload local ignores.** If cross-device blocking is requested, keep local and bouncer-wide scopes distinct and show that two clients don't expose previously suppressed messages, invites, or alerts across live delivery, replay and push.

**Screened out (Astra):**

- **S5 · Account required:** `RegistrationStateMachine` and existing IRC/onboarding tests already handle live `FAIL * ACCOUNT_REQUIRED`, eligible secure `before-connect` signup and exclusion of stale playback. [IRCv3 #585](https://github.com/ircv3/ircv3-specifications/pull/585) / [soju #368](https://codeberg.org/emersion/soju/pulls/368) advertise the requirement, not a signup service. Covered by the existing behavior and S1 smoke, not a second feature.
- **S14 · Speculative drafts:** no separate work for [edits](https://github.com/ircv3/ircv3-specifications/pull/425), [custom emoji](https://github.com/ircv3/ircv3-specifications/pull/586), [auth tokens](https://github.com/ircv3/ircv3-specifications/pull/602), proposed [timezone](https://github.com/ircv3/ircv3.github.io/pull/659) or [language](https://github.com/ircv3/ircv3.github.io/issues/660) fields without deployment or a user need. [Pronouns](https://github.com/ircv3/ircv3.github.io/pull/596) already work. Reopen [relaymsg](https://github.com/ircv3/ircv3-specifications/pull/417) UI only for a concrete missing interaction, such as a fixture showing misattribution.
- **S17 · IRC links/rejoin:** existing IRC/IRCS channel links and bouncer-managed rejoin are not superseded by [IRC URI](https://github.com/ircv3/ircv3-ideas/issues/8) or [JOIN restoration](https://github.com/ircv3/ircv3-ideas/issues/91) proposals. Reopen only for a reproducible wrong target or unwanted rejoin on a supported peer.
- **S18 · WebSocket binary support:** [ratification](https://github.com/ircv3/ircv3-specifications/pull/548) still permits text-only clients; the [both-subprotocol requirement](https://github.com/ircv3/ircv3-specifications/pull/551) applies to standard server setups. Don't add binary support without an affected endpoint, or apply the [510-byte non-tag budget](https://github.com/ircv3/ircv3-specifications/pull/582) to the entire tagged frame.

## Voice and video invitations (Labs)

**Settings → Labs → Voice and video invites** opts in to call cards and ad hoc invites in chat. Off by default and excluded from backup. Channel topics remain ordinary links; Microsoft Teams is out of scope.

- [x] Recognize supported guest links locally: Google Meet, Zoom, Signal, WhatsApp, Discord, Brave Talk, Framatalk, and public Jitsi. Check actual origins and join routes, not brand strings. Don't promote Discord server or text-channel links to voice cards unless explicitly shared as a call invite; label those **Open in Discord**, not **Join voice**.
- [x] Support self-hosted Jitsi, Nextcloud Talk, Element Call, and LiveKit-backed guest web frontends. Let users configure the provider's origin and base path for branded recognition. A raw LiveKit endpoint, room name, or SDK token cannot be joined as a guest link; don't mint tokens or store provider secrets in MOTD.
- [x] Accept credential-free Mumble server/channel links and hand them off to a compatible app. When none is installed, let users copy the address.
- [x] Send ordinary IRC text with the original guest URL and an optional user note. For an explicitly shared call on an unfamiliar HTTPS host, use a plain-text `Call link: <URL>` line so other MOTD users can get a neutral card without configuring the host. This format never grants trust or claims a provider identity.
- [x] Render one compact card in the existing preview slot: call glyph, provider or neutral title, actual host, and **Open**. Use an inline label in compact layout. Replace a bare URL visually without losing Copy original link; preserve prose and additional links. Keep query strings and fragments intact for opening and copying, but don't print passcodes or keys on the card.
- [x] Keep voice quiet: honor the existing link-preview setting and offer **Show call cards** as a separate opt-out. Cards never fetch metadata or thumbnails, including when disabled or replayed. Keep existing ignore, concealment, selection, and notification behavior. No dedicated header button, incoming rings, live badges, or in-app media.
- [x] Put **Invite to voice…** in chat overflow, composer tools, and nick actions, separate from voice messages. Offer **Paste link**, an on-demand **Choose provider…** list with setup hints, and **New Jitsi link** when configured. Android **Share → MOTD** uses the same editable draft and existing destination picker; cancel never posts.
- [x] Make the audience explicit before sending: the current DM, selected nicks as separate DMs, or one post to the channel. No mass mentions or automatic sends. Explain that links in IRC messages may be logged or forwarded. Report send failures without resending successful recipients, and don't truncate or split a guest URL.
- [x] Add external launch shortcuts for supported providers, including Brave Talk as a free small-group candidate. A provider launch is not room creation; only configured Jitsi generates a fresh room URL in MOTD, and that URL is not proof the room is live.
- [ ] Verify recognized routes for every listed provider, plain IRC interoperability, exact invite copying, unknown and lookalike domains, multiple and quoted links, disabled cards, ignored or replayed messages, and no requests on render. Smoke-test Android Share, the configured Jitsi host-to-guest flow, Mumble with and without a handler, and large-font card layouts. Verify that cancelling never sends and the wrong audience never receives an invite.
