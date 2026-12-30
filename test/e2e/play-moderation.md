# Play moderation reviewer fixture

Use an isolated IRC deployment and operator-owned private mailboxes. Never use public IRC channels, production accounts, real abuse, or real user transcripts for this review. A passing fixture demonstrates that the app and the fixture operator can handle these cases; it does not demonstrate moderation coverage on arbitrary IRC networks.

## Set up the IRC fixture

1. Start two independent Ergo v2.17.0 instances (the version pinned by [the hermetic stack](hermetic/docker-compose.yml)). Copy [`ergo/ircd.yaml`](hermetic/ergo/ircd.yaml) into separate writable data directories. Give each a distinct `network.name` and its own public DNS name under a domain you control. Change `server.name` accordingly. Remove the plaintext listener; configure only TLS on TCP 6697, with the corresponding valid certificate and key. For each instance, replace `server.listeners` with:

   ```yaml
   listeners:
       ":6697":
           tls:
               cert: /certs/fullchain.pem
               key: /certs/privkey.pem
   ```

   Mount the data directory at `/ircd` and the certificate directory read-only at `/certs`; run `ghcr.io/ergochat/ergo:v2.17.0` with `-p 6697:6697` on each host. When running both on one host, give the second a separate external port or address and use that port in its instructions. Do not expose the plaintext listener in the repository's hermetic fixture. Do not reuse its `Libera.Chat` simulation as a reportable identity.
2. Provision three distinct SASL accounts on the first instance: `reviewer`, `testpeer`, `channelmod`. Use fresh, individually generated fixture-only credentials. With an IRC client connected over TLS as an unregistered nickname, `/msg NickServ REGISTER <password> *` registers the current nickname; reconnect using SASL PLAIN and confirm authentication. As `channelmod`, join `#motd-review`, `/msg ChanServ REGISTER #motd-review`, and confirm channel-op status. Provision a separate network staff operator using the pinned [Ergo operator configuration](https://github.com/ergochat/ergo/blob/v2.17.0/default.yaml); never provide these credentials to the reviewer. Create the same `testpeer` account on the second instance, but use different credentials. After provisioning, disable open account registration on both instances. Keep the fixture running and reachable for the duration of review; give the reviewer ordinary-user credentials and connection instructions in **Play Console → App access**, not in this repository.
3. Have the fixture operators staff **different** private mailboxes for `#motd-review` (channel moderator) and DM, network-wide, and channel-moderator complaints (network staff). Publish the fixture service's contact policy at an HTTPS page under the fixture domain. Make the operators explicitly confirm the recipients, authorized scope, test protocol and when they will respond. Record that confirmation separately, with no passwords or message transcripts. Use an email app on the review device that can open `mailto:` drafts and send to the fixture mailboxes.
4. In the exact review build, package `app/src/main/assets/moderation-routes.json` as follows, replacing **every** `.example` value with approved fixture details. This is release-owned configuration, not an import or a network-advertised contact. Entries with no `channel` are for network staff; a channel entry is required for ordinary channel abuse. Do not create an entry for the second network.

   ```json
   [
     {
       "network": "MOTD review fixture",
       "host": "irc.review.example",
       "port": 6697,
       "channel": "#motd-review",
       "email": "channel-operator@review.example",
       "documentation": "https://review.example/irc-reporting"
     },
     {
       "network": "MOTD review fixture",
       "host": "irc.review.example",
       "port": 6697,
       "email": "network-staff@review.example",
       "documentation": "https://review.example/irc-reporting"
     }
   ]
   ```

   For the Soju coverage, connect a reviewer-accessible TLS Soju root with a distinct configured endpoint to the **same TLS Ergo upstream**. Import its bound child in the app. Add two more entries with the same upstream fields and an additional `"bouncer": {"host": "soju.review.example", "port": 6697}` object, replacing the example with the confirmed Soju endpoint. A direct route is not permission to send from an arbitrary bouncer. Require the exact live child binding and a connected TLS upstream. A separate unknown Soju route or UI name that resembles the fixture must not gain reporting.
5. Produce the opted-in build with `-PmotdPlay=true` using the normal release procedure for the agreed track. The fixture asset must be included in the exact artifact tested; do not inject it onto a device. Do not ship any operator entry for a real network without separately confirming and exercising it. Keep the fixture inventory, private access credentials and reference account instructions available to the maintainers and reviewer.

For a private Play Debug smoke test instead of the review bundle, use a temporary `app/src/debug/assets/moderation-routes.json` and remove it after packaging. A direct TLS fixture can run on loopback with an ADB reverse and the certificate fingerprint verified out of band. Do not omit TLS on the upstream when demonstrating the Soju report route; the hermetic stack's default plaintext Ergo listener deliberately does not qualify.

## Exercise on the review build

- **Terms and decline:** Start with a new installation or a previously accepted *older* rules version. Join `#motd-review`, open a DM, and read normally. Try chat, `/msg`, `/notice`, `/me`, a raw server-buffer command, direct attachment upload, voice upload, DCC offer (if enabled by the transport policy), a reaction, notification reply and a scheduled send. Dismiss the rules without accepting; verify no content or file is received, the draft still exists, and a pre-existing queued/scheduled row cannot dispatch. Accept and retry the explicit user action; no denied interaction should silently replay. Verify acceptance survives a process restart and only the current version permits posting.
- **Channel report:** Join `#motd-review` as `reviewer`. From `testpeer`, send `Fixture channel incident A — synthetic test` and a neighboring unrelated line. Long-press only incident A → **Report Message** → choose a reason → **Review Evidence and Recipient**. Verify the channel operator address, target, time and message ID; edit the excerpt and select it explicitly. Open the draft, verify it excludes the unrelated line, and confirm MOTD does not claim delivery. Send it from the mail client only on the controlled fixture. The channel operator verifies receipt, acknowledges via private email and performs an agreed reversible test action such as a temporary testpeer channel ban. Remove it before the next case.
- **DM report:** Send `Fixture DM incident B — synthetic test` from `testpeer` to `reviewer`. Tap the DM peer's nickname/profile → **Report User**. Verify network staff, not the channel operator. The user report must not include any chat history; for **Report Message** on the DM verify that leaving the inclusion control off sends no excerpt. Repeat a message report with a short redacted selection. Network staff confirm receipt of the approved fixture report and demonstrate a separate operator action. Select **Complaint about a channel moderator** and **Abuse across the network** on the channel: both must resolve to network staff.
- **No false success:** Disconnect the active route before opening the draft, use the unconfigured second network, and repeat without a mail handler. Verify no public post, no delivery claim, no MOTD inbox, and local blocking still available. A mail client opening a draft alone is not receipt. For a reviewer, report failure/success in an operator confirmation log using the incident labels, not full evidence.
- **Block and scope:** As `reviewer`, open `testpeer`'s actions after its account has been verified, and **Block User**. Check prior rows, previews, unread counts and mentions disappear; have `testpeer` send new channel/DM messages and a mention while MOTD is in the background. Check no notification or preview, then reconnect and fetch/replay history. Repeat after `testpeer` changes nick while staying authenticated. On the second network, `testpeer` must still be visible. Repeat on the same bound Soju child, then with an unauthenticated nickname to verify the nickname-reuse warning and casemapped fallback. Unblock locally via that user's action or the saved rule in **Network tools**; verify existing retained rows reappear without implying any remote deletion or unblock.

## Before treating reporting as a release gate passed

[Libera.Chat’s private contact guide](https://libera.chat/guides/faq#contacting-staff-privately) documents staff-cloak verification, staff discovery and private communication; channel policy disputes are for the channel moderators. [OFTC’s policy](https://www.oftc.net/Network_Policy/) documents network staff support and explicitly separates channel disputes. Neither a public help channel nor these documents alone confirms acceptance of MOTD reports. `ADMIN`, IRC `NETWORK`, aliases, and bouncer hostnames are not sources for a recipient. Record the actual network operator agreement, private recipient per supported scope and handling demonstrably received on that network before asserting coverage.

A reviewer fixture is not a production allowlist. If effective reporting cannot be demonstrated for unrestricted IRC, decide explicitly whether to restrict a future Play build to vetted upstreams through all connection paths or defer Play. Do not advertise reporting on arbitrary networks, silently remove saved network data, or describe the fixture as Play approval. Independently document substantive moderation, filtering, rating and any required age screening before submission.
