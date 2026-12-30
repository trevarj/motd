#!/usr/bin/env bash
# test/e2e/runbook.sh — device-driven E2E acceptance run for motd.
#
# Implements the tiered traversal documented in test/e2e/README.md against a
# physical device or emulator and a real soju test bouncer. Drives the app via
# adb + uiautomator using the helpers in lib.sh.
#
# Run inside the project dev shell so adb is on PATH:
#   nix develop -c ./test/e2e/runbook.sh
#
# Config comes from the environment (see .env.example). NEVER hardcode secrets.
# If test/e2e/.env exists (gitignored) it is sourced automatically.
#
# Selectors prefer stable testTags, then content descriptions. Visible text remains only where a
# runtime-id-suffixed tag cannot identify the intended row without knowing its database id.
set -euo pipefail

E2E_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

# --- config / secrets ------------------------------------------------------

# Source untracked defaults, then restore values explicitly supplied by the caller. This makes the
# documented precedence real and prevents a stale .env APK from silently replacing the artifact a
# device-validation command intended to test.
_explicit_config=()
for _name in \
  MOTD_PKG MOTD_APK MOTD_SOJU_HOST MOTD_SOJU_PORT MOTD_SOJU_USER MOTD_SOJU_PASS \
  MOTD_NICK MOTD_TEST_CHANNEL MOTD_BROWSER_CHANNEL MOTD_SECOND_NICK MOTD_RECONNECT_TOKEN MOTD_RECONNECT_STACK_KIND \
  MOTD_RECONNECT_DRILL MOTD_STACK_PROFILE MOTD_STACK_DIR SERIAL E2E_OUT_DIR E2E_SCREENSHOT_DIR E2E_PHASES; do
  if [[ -v "$_name" ]]; then
    _explicit_config+=("$(declare -p "$_name")")
  fi
done
if [ -f "${E2E_DIR}/.env" ]; then
  # shellcheck disable=SC1091 # runtime-provided, untracked file
  . "${E2E_DIR}/.env"
fi
for _declaration in "${_explicit_config[@]}"; do
  eval "$_declaration"
done
unset _explicit_config _declaration _name

# Package + APK.
: "${MOTD_PKG:=io.github.trevarj.motd.debug}"
: "${MOTD_APK:=}"                 # path to a .debug APK; required for install
# Safety: this harness runs destructive pm clear / force-stop against MOTD_PKG. Refuse to touch
# the release install (real account) — only ever the .debug variant.
case "$MOTD_PKG" in
  *.debug) ;;
  *) echo "REFUSING: MOTD_PKG='$MOTD_PKG' is not the .debug variant; would touch the release app." >&2; exit 2 ;;
esac
# Component = <applicationId>/<activity-class>. The debug variant's applicationId carries the
# .debug suffix (MOTD_PKG) but the Activity CLASS name is unsuffixed, so build it from MOTD_PKG
# to guarantee we only ever drive the debug app — never the release install (real account).
MOTD_ACTIVITY="${MOTD_PKG}/io.github.trevarj.motd.MainActivity"

# Bouncer / account. No defaults for non-local credentials.
: "${MOTD_SOJU_HOST:=}"
: "${MOTD_SOJU_PORT:=6697}"
: "${MOTD_SOJU_USER:=}"
: "${MOTD_SOJU_PASS:=}"
: "${MOTD_NICK:=motdadb}"
: "${MOTD_TEST_CHANNEL:=##motdtest}"
: "${MOTD_BROWSER_CHANNEL:=#motd-browser}"

# Optional second identity (drives DM/mention/typing). When unset, those steps
# are skipped without failing.
: "${MOTD_SECOND_NICK:=}"
: "${MOTD_RECONNECT_TOKEN:=motd$(date +%s)}"
: "${MOTD_RECONNECT_STACK_KIND:=native}"
# Phase A step 9 stops and restarts soju to prove onboarding recovers from a
# failed bouncer discovery. That drill is the point of the required gate, but it
# is dead weight for a run that only needs a connected app to photograph — and a
# slow host that misses the reconnect window fails every later step. Set 0 to
# skip it; the gate leaves this at 1.
: "${MOTD_RECONNECT_DRILL:=1}"

export MOTD_PKG

# lib.sh reads MOTD_PKG, SERIAL, E2E_OUT_DIR.
# shellcheck source=test/e2e/lib.sh disable=SC1091
. "${E2E_DIR}/lib.sh"

# --- preconditions ---------------------------------------------------------

require_env() {
  local missing=0 v
  for v in "$@"; do
    if [ -z "${!v:-}" ]; then
      echo "${_C_RED}Missing required env: ${v}${_C_RST}" >&2
      missing=1
    fi
  done
  [ "$missing" -eq 0 ] || {
    echo "Set them in the environment or test/e2e/.env (see .env.example)." >&2
    exit 2
  }
}

require_env MOTD_SOJU_HOST MOTD_SOJU_USER MOTD_SOJU_PASS

# Resolve the switch for the named row, not whichever network happens to be listed first.
# The row and switch share a runtime soju netId. A newly discovered network defaults to ON.
select_libera_import() {
  local row switch
  row="$(bounds_of_tag_prefix_containing_text onboarding_bouncer_row_ libera)" || {
    fail "libera import row not found"; return 1
  }
  switch="$(grep -oE '<node[^>]* resource-id="[^"]*onboarding_bouncer_row_[0-9]+"[^>]*>' "$_E2E_DUMP" \
    | grep -F "bounds=\"$row\"" \
    | sed -E 's/.*onboarding_bouncer_row_([0-9]+)".*/onboarding_bouncer_switch_\1/')"
  if [ -z "$switch" ] || ! tag_enabled "$switch"; then
    fail "libera import switch missing or disabled"; return 1
  fi
  local node="<node[^>]* resource-id=\"[^\"]*${switch}\"[^>]*>"
  if grep -oE "$node" "$_E2E_DUMP" | grep -q 'checked="false"'; then
    tap_tag "$switch" || return 1
    dump || return 1
  fi
  if ! grep -oE "$node" "$_E2E_DUMP" | grep -q 'checked="true"'; then
    fail "libera was not selected for import"; return 1
  fi
  ok "libera selected for import"
}

# Topic editing has a multiline draft and can exceed the generic short-form clear budget in
# lib.sh. Keep this journey-specific helper on the stable field tag, and accept an empty original
# topic so Phase D can restore either seeded or manually configured channels.
input_topic_draft() {
  local text="$1" bounds xy
  dump || { fail "dump failed locating topic draft"; return 1; }
  bounds="$(bounds_of_tag channelinfo_topic_edit_text)"
  if [ -z "$bounds" ]; then
    fail "topic draft field not found"
    return 1
  fi
  xy="$(_e2e_center "$bounds")"
  # shellcheck disable=SC2086 # _e2e_center intentionally returns x y
  adb_shell input tap $xy
  sleep 1
  # The draft wraps across soft lines, so clearing must not assume the caret can be moved to the
  # true end of the buffer; _e2e_clear_field deletes both directions from wherever the tap put it.
  _e2e_clear_field 160
  _e2e_send_text "$text" || { fail "could not type topic draft"; return 1; }
  adb_shell input keyevent 4
  ok "input topic draft <= \"${text}\""
}

topic_text_from_dump() {
  local line text
  # uiautomator often emits the entire hierarchy on one physical line. Isolate one node before
  # extracting text, otherwise a greedy attribute match could read an unrelated trailing node.
  line="$(grep -oE '<node[^>]* resource-id="[^"]*channelinfo_topic"[^>]*>' "$_E2E_DUMP" | head -n1 || true)"
  [ -n "$line" ] || return 1
  text="$(printf '%s\n' "$line" | sed -E 's/.* text="([^"]*)".*/\1/')"
  printf '%s' "$text" | sed \
    -e 's/&quot;/"/g' -e 's/&apos;/'"'"'/g' -e 's/&lt;/</g' -e 's/&gt;/>/g' -e 's/&amp;/\&/g'
}

capture_topic_from_dump() {
  if [ -n "$(bounds_of_tag channelinfo_topic)" ]; then
    topic_text_from_dump
  else
    printf ''
  fi
}

# A draft field also exposes its text to uiautomator, so visible-text polling would falsely turn
# a failed write into an apparent echo. Require both a closed editor and the Room-backed header.
wait_for_topic_echo() {
  local expected="$1" timeout="${2:-12}" waited=0 actual editor=unknown last=""
  while [ "$waited" -lt "$timeout" ]; do
    if dump; then
      if [ -n "$(bounds_of_tag channelinfo_topic_edit_dialog)" ]; then
        editor=open
      else
        editor=closed
        actual="$(capture_topic_from_dump || true)"
        last="$actual"
        [ "$actual" = "$expected" ] && return 0
      fi
    fi
    sleep 1
    waited=$((waited + 1))
  done
  # Report which of the two conditions actually held. This guard was vacuous for weeks: dialog
  # windows exported no test tags, so "editor closed" was always true and the draft field's own
  # text could pass as an echo. A bare `return 1` hid that; naming the state cannot.
  case "$editor" in
    open) note "topic echo timed out with the editor still open" ;;
    closed) note "topic echo timed out; header read \"${last}\", expected \"${expected}\"" ;;
    *) note "topic echo timed out without a usable dump" ;;
  esac
  return 1
}

# --- teardown / summary trap ----------------------------------------------

_device_idle_forced=false
_animation_scales_captured=false
_window_animation_scale=""
_transition_animation_scale=""
_animator_duration_scale=""
_reconnect_restore_armed=false

reconnect_stack() {
  case "$MOTD_RECONNECT_STACK_KIND" in
    native) "$E2E_DIR/local-stack.sh" "$@" ;;
    hermetic) "$E2E_DIR/hermetic-stack.sh" "$@" ;;
    *) fail "unknown reconnect stack kind '$MOTD_RECONNECT_STACK_KIND'"; return 2 ;;
  esac
}

_restore_reconnect_stack() {
  [ "$_reconnect_restore_armed" = true ] || return 0
  if reconnect_stack start-soju; then
    _reconnect_restore_armed=false
    ok "reconnect fixture restored during cleanup"
  else
    fail "reconnect fixture cleanup could not restart soju"
    return 1
  fi
}

_capture_animation_scales() {
  _window_animation_scale="$(adb_shell settings get global window_animation_scale)" || return 1
  _transition_animation_scale="$(adb_shell settings get global transition_animation_scale)" || return 1
  _animator_duration_scale="$(adb_shell settings get global animator_duration_scale)" || return 1
  _window_animation_scale="${_window_animation_scale//$'\r'/}"
  _transition_animation_scale="${_transition_animation_scale//$'\r'/}"
  _animator_duration_scale="${_animator_duration_scale//$'\r'/}"
  _animation_scales_captured=true
}

_restore_animation_scale() {
  local setting="$1" value="$2"
  if [ -z "$value" ] || [ "$value" = "null" ]; then
    adb_shell settings delete global "$setting" >/dev/null 2>&1 || true
  else
    adb_shell settings put global "$setting" "$value" >/dev/null 2>&1 || true
  fi
}

_restore_animation_scales() {
  [ "$_animation_scales_captured" = true ] || return 0
  _restore_animation_scale window_animation_scale "$_window_animation_scale"
  _restore_animation_scale transition_animation_scale "$_transition_animation_scale"
  _restore_animation_scale animator_duration_scale "$_animator_duration_scale"
  _animation_scales_captured=false
}

_final() {
  local rc=$?
  _restore_reconnect_stack || rc=1
  _restore_animation_scales
  if [ "$_device_idle_forced" = true ]; then
    adb_shell dumpsys deviceidle unforce >/dev/null 2>&1 || true
    adb_shell dumpsys battery reset >/dev/null 2>&1 || true
  fi
  if [ "$rc" -ne 0 ] || [ "$_E2E_FAILURES" -ne 0 ]; then
    mkdir -p "$E2E_OUT_DIR"
    adb_ exec-out screencap -p >"$E2E_OUT_DIR/failure.png" 2>/dev/null || true
    adb_ logcat -d -v threadtime >"$E2E_OUT_DIR/logcat.txt" 2>/dev/null || true
  fi
  # Print the tally; preserve a non-zero rc if the run body already failed.
  if e2e_summary; then
    exit "$rc"
  else
    exit 1
  fi
}
trap _final EXIT

# ==========================================================================
# Phase A — clean install & onboard the soju bouncer
# ==========================================================================
phase_a() {
  echo ""
  echo "${_C_CYA}########## Phase A: clean install & onboarding ##########${_C_RST}"

  # 1. Reset + launch.
  step "Reset app state and launch into onboarding"
  if [ -n "$MOTD_APK" ] && [ -f "$MOTD_APK" ]; then
    note "installing APK: $MOTD_APK"
    adb_ install -r -g "$MOTD_APK" >/dev/null 2>&1 || \
      note "install -r failed (already installed?); continuing"
  else
    note "MOTD_APK unset/absent; assuming app already installed"
  fi
  adb_shell pm clear "$MOTD_PKG" >/dev/null
  adb_shell am force-stop "$MOTD_PKG" >/dev/null 2>&1 || true
  clear_crash
  sleep 1
  # -S forces a stop-then-start so a stale task can't be "brought to front" (the pm clear /
  # am start race that left onboarding hidden). Fall back to a plain start if -S is unsupported.
  adb_shell am start -S -n "$MOTD_ACTIVITY" >/dev/null 2>&1 || adb_shell am start -n "$MOTD_ACTIVITY" >/dev/null
  # The runtime POST_NOTIFICATIONS dialog appears on top a few seconds into the cold start (a
  # separate window) and hides onboarding from uiautomator. Poll for EITHER onboarding (done)
  # or the dialog's exact "Allow" button (tap to dismiss), robust to launch/dialog timing.
  _w=0
  while [ "$_w" -lt 30 ]; do
    dump || true
    [ -n "$(bounds_of_tag onboarding_scan_invite)" ] && break
    # AOSP images expose this label as uppercase ALLOW while other devices use Allow.
    if [ -n "$(bounds_of_text 'Allow')" ]; then tap_text "Allow"; sleep 1; continue; fi
    if [ -n "$(bounds_of_text 'ALLOW')" ]; then tap_text "ALLOW"; sleep 1; continue; fi
    sleep 1; _w=$(( _w + 1 ))
  done
  assert_tag_present onboarding_scan_invite
  assert_no_crash

  # 2. Welcome -> Choice.
  step "Advance from Welcome to Choice"
  tap_tag onboarding_forward_button
  assert_tag_present onboarding_choice_bouncer
  assert_no_crash

  # 3. Choose soju.
  step "Choose the soju bouncer path"
  tap_tag onboarding_choice_bouncer
  tap_tag onboarding_choice_soju
  tap_tag onboarding_forward_button
  assert_tag_present network_host_field
  assert_no_crash

  # 4. Server fields (re-dump after each IME open).
  step "Fill server host/port/nick"
  input_tag network_host_field "$MOTD_SOJU_HOST"
  redump
  input_tag network_port_field "$MOTD_SOJU_PORT"
  redump
  input_tag network_nick_field "$MOTD_NICK"
  redump
  assert_text "Use TLS"                  # TLS toggle present (default on)
  assert_no_crash

  # 5. Advance to auth.
  step "Advance to Authentication"
  tap_tag onboarding_forward_button
  assert_tag_present bouncer_username_field
  assert_tag_present bouncer_password_field
  assert_no_crash

  # 6. Auth creds.
  step "Fill soju SASL PLAIN credentials"
  input_tag bouncer_username_field "$MOTD_SOJU_USER"
  redump
  input_tag bouncer_password_field "$MOTD_SOJU_PASS"
  redump
  assert_no_crash

  # 7. Connect.
  step "Start connect test"
  tap_tag onboarding_forward_button

  # 8. The cert dialog exports its own resource IDs. The same buttons also appear on
  # certificate changes, so verify the fixture fingerprint before trusting it.
  step "Handle TOFU cert-trust prompt"
  if wait_for_tag cert_trust_accept 25; then
    if [ -z "$(bounds_of_tag cert_trust_fingerprint)" ]; then
      fail "certificate prompt lacks fingerprint"; return 1
    fi
    if [ "${MOTD_STACK_PROFILE:-}" = showcase ]; then
      local expected shown
      expected="$(reconnect_stack tls-fingerprint)" || return 1
      shown="$(grep -oE '<node[^>]* resource-id="[^"]*cert_trust_fingerprint"[^>]*>' "$_E2E_DUMP" \
        | sed -nE 's/.* text="([0-9A-Fa-f:]+)".*/\1/p' | tr -d ':' | tr 'A-F' 'a-f')"
      if [ -z "$expected" ] || [ "$shown" != "$expected" ]; then
        fail "unexpected showcase certificate fingerprint"; return 1
      fi
    elif [ -z "$(bounds_of_text 'Trust This Certificate?')" ]; then
      # An externally configured bouncer has no local fixture certificate to compare.
      fail "expected a first-use certificate prompt"; return 1
    fi
    tap_tag cert_trust_accept || return 1
    clear_crash                          # reset the expected pre-trust 'not trusted' baseline
  elif [ "${MOTD_STACK_PROFILE:-}" = showcase ]; then
    fail "showcase fixture did not present its certificate"; return 1
  fi
  # Loaded discovery proves that the root session connected and the LIST completed.
  if ! wait_for_tag onboarding_bouncer_discovery_refresh 30 &&
     ! scroll_forward_to_tag onboarding_bouncer_discovery_refresh 6; then
    fail "bouncer discovery did not load after connecting"; return 1
  fi
  ok "bouncer discovery loaded"
  assert_no_crash

  # 9. Discovery failure/retry. This is the real-stack authority for onboarding recovery: stop
  # only the ephemeral soju fixture after its initial empty-or-populated LIST has settled, force
  # a refresh, require the retained-row retry UI and exercise it while the fixture is still down,
  # then restart soju and require discovery to recover on the reconnect alone. No remote network
  # or local child is created until the existing libera fixture is selected below.
  step "Surface failed bouncer discovery and retry after soju restart"
  if [ "$MOTD_RECONNECT_DRILL" != 1 ]; then
    note "MOTD_RECONNECT_DRILL=0 — leaving the connected bouncer session untouched"
  else
    if reconnect_stack stop-soju; then
      _reconnect_restore_armed=true
      # A refresh issued before the app has observed the outage can still be answered from a
      # connection that only looks alive: the socket write succeeds and, through the adb-reversed
      # tunnel, the peer's absence takes a variable amount of time to surface. Rather than guess a
      # settle time, keep asking until discovery admits the bouncer is gone.
      _discovery_failed=false
      for _discovery_try in 1 2 3 4 5 6; do
        scroll_forward_to_tag onboarding_bouncer_discovery_refresh 6 || true
        tap_tag onboarding_bouncer_discovery_refresh || true
        wait_for_tag onboarding_bouncer_discovery_error 15 || true
        scroll_forward_to_tag onboarding_bouncer_discovery_error 6 || true
        dump || true
        if [ -n "$(bounds_of_tag onboarding_bouncer_discovery_error)" ]; then
          _discovery_failed=true
          break
        fi
      done
      [ "$_discovery_failed" = true ] || note "discovery never reported the outage; asserting anyway"
      assert_tag_present_scrolling onboarding_bouncer_discovery_error 8
      # Retry belongs to the Failed state, so exercise it while the fixture is still down. Once
      # soju is back the ViewModel rebinds discovery on the Ready transition, which resolves
      # Failed to Loaded on its own and retires the button before a tap could land.
      assert_tag_present_scrolling onboarding_bouncer_discovery_retry 8
      tap_tag_scrolling onboarding_bouncer_discovery_retry 4
      # The client lookup gives up after 40x250ms, so a re-attempt against a dead fixture lands
      # back on Failed well inside this budget.
      wait_for_tag onboarding_bouncer_discovery_error 25 || true
      assert_tag_present_scrolling onboarding_bouncer_discovery_error 8
      if reconnect_stack start-soju; then
        _reconnect_restore_armed=false
        # Recovery is the app's job, not the user's: discovery must return to Loaded on the
        # reconnect alone, with no further tap. Wait on the control itself rather than on the
        # ready label, which sits at the top of a page the scrolling above has moved out of the
        # dump. The actor reconnects on its own exponential backoff (min(90s, 2s*2^attempt) *
        # 0.7..1.3) and exercising retry keeps the fixture down longer, so budget a full step.
        wait_for_tag onboarding_bouncer_discovery_refresh 150 || true
        assert_tag_present_scrolling onboarding_bouncer_discovery_refresh 8
      else
        fail "could not restart soju after discovery-failure exercise"
      fi
    else
      fail "could not stop soju for discovery-failure exercise"
    fi
  fi
  assert_no_crash

  # 10. Bouncer import.
  step "Import bouncer network 'libera'"
  # The row can appear asynchronously or below the fold on a smaller device.
  wait_for_text "libera" 25 || scroll_forward_to_text "libera" 8 || {
    fail "libera not discovered"; return 1
  }
  select_libera_import || return 1
  assert_no_crash

  # 11. Finish.
  step "Finish onboarding -> ChatList"
  # The forward button label varies (Next/Finish) and "Finish" also appears as the FINISH page
  # heading, so drive it by its stable testTag rather than by text.
  tap_tag onboarding_forward_button      # CONNECT -> FINISH
  sleep 1
  tap_tag onboarding_forward_button      # FINISH -> ChatList
  wait_for_tag chatlist_new_conversation 15 || true
  assert_tag_present chatlist_new_conversation
  assert_no_text "Welcome to motd"
  assert_no_crash
}

# ==========================================================================
# Phase B — chat list, drawer, connectivity
# ==========================================================================
phase_b() {
  echo ""
  echo "${_C_CYA}########## Phase B: chat list & drawer ##########${_C_RST}"

  # 11. Drawer open.
  step "Open the navigation drawer"
  tap_desc "Open navigation drawer"
  assert_text "NETWORKS"
  assert_text "libera"
  assert_tag_present "drawer_add_network"
  assert_tag_present "drawer_open_settings"
  assert_no_crash

  # 12. Network subtitle (Ready as nick, or a state string).
  step "Check libera network subtitle/state"
  # Subtitle text is the nick when Ready; we assert the nick is somewhere in the
  # drawer. Status dot color is unreadable without a state content description.
  if [ -n "$(bounds_of_text "$MOTD_NICK")" ]; then
    ok "libera subtitle shows nick '$MOTD_NICK' (Ready)"
  else
    note "nick not shown; network may be Connecting/Registering (color-only dot)"
  fi
  assert_no_crash

  # 13. Scoped bulk read action. Seeded history normally makes this available; keep the phase
  # useful when a reused fixture is already fully read.
  step "Mark all current-scope chats read"
  dump
  if [ -n "$(bounds_of_tag drawer_mark_all_read)" ]; then
    tap_tag drawer_mark_all_read
    assert_text "Mark all chats as read?"
    # AlertDialog is a separate Compose window; UIAutomator does not expose its button testTag
    # reliably, so use the exact localized label (same constraint as the reactions sheet).
    assert_text "Mark as read"
    tap_text "Mark as read"
    wait_for_desc "Open navigation drawer" 5 || true
    tap_desc "Open navigation drawer"
    dump
    if [ -z "$(bounds_of_tag drawer_mark_all_read)" ]; then
      ok "bulk read action cleared the current scope"
    else
      fail "bulk read action remained after confirmation"
    fi
  else
    note "current scope already read; bulk read action correctly hidden"
  fi
  assert_no_crash

  # 14. Scope to network.
  step "Scope list to libera"
  tap_tag_prefix_containing_text drawer_network_row_ "libera"
  assert_text "libera"
  assert_no_crash

  # 15. Clear scope.
  step "Clear network scope"
  tap_tag chatlist_views_reset_default
  assert_desc_present "New conversation"
  assert_no_crash

  # 16. Server messages buffer.
  step "Open the SERVER buffer via drawer long-press"
  tap_desc "Open navigation drawer"
  long_press_tag_prefix_containing_text drawer_network_row_ "libera"
  if wait_for_text "Server messages" 5; then
    tap_text "Server messages"
    assert_text "Send a command…"        # SERVER composer placeholder
  else
    note "long-press menu did not surface 'Server messages'; skipping"
  fi
  assert_no_crash

  # 17. Back to list.
  step "Back to chat list"
  adb_shell input keyevent 4
  wait_for_desc "New conversation" 8 || true
  assert_desc_present "New conversation"
  assert_no_crash
}

# ==========================================================================
# Phase C — join a channel & chat features
# ==========================================================================
phase_c() {
  echo ""
  echo "${_C_CYA}########## Phase C: join channel & chat ##########${_C_RST}"

  # Message action sheets are separate Compose windows. Re-anchor through the
  # chat list after each action so an unavailable sheet control cannot leave
  # the following action interacting with an overlay or BACK out of the app.
  reopen_seed_chat() {
    reset_to_chatlist || return 1
    tap_tag_prefix_containing_text chatlist_row_ "$MOTD_TEST_CHANNEL" || return 1
    wait_for_desc "Search" 8 || true
  }

  # 17. New conversation sheet.
  step "Open new-conversation sheet"
  tap_desc "New conversation"
  assert_text "Join channel"
  assert_text "Browse channels…"
  assert_no_crash

  # 18. Join seed channel.
  step "Join seed channel ${MOTD_TEST_CHANNEL}"
  # ModalBottomSheet has its own Compose window. UIAutomator can read its visible
  # labels but does not export its testTags as resource ids, so do not use the
  # otherwise-preferred tag selectors here.
  # The join field supplies the first '#'; enter one fewer prefix so the default
  # ##motdtest fixture reaches the intended double-hash channel.
  local join_input="${MOTD_TEST_CHANNEL#\#}"
  tap_text "Join channel"
  input_by_text_label "Channel name" "$join_input"
  tap_text "Join"
  wait_for_text "$MOTD_TEST_CHANNEL" 15 || true
  assert_text "$MOTD_TEST_CHANNEL"
  assert_no_crash

  # 19. Open channel.
  step "Open ${MOTD_TEST_CHANNEL} chat"
  tap_tag_prefix_containing_text chatlist_row_ "$MOTD_TEST_CHANNEL"
  assert_text "$MOTD_TEST_CHANNEL"
  assert_text "Message"                  # composer placeholder
  assert_no_crash

  # 20. Send a message. The composer uses sentence capitalization by design (bug #10, Telegram-
  # style UX), so start the text with a capital letter — otherwise the IME uppercases the first
  # char and the sent/echoed text ("Hello…") would not match a lowercase assertion.
  step "Send a message"
  input_tag chat_composer_field "Hello from e2e"
  redump
  tap_desc "Send"
  wait_for_text "Hello from e2e" 10 || true
  assert_text "Hello from e2e"
  assert_no_crash

  # 21. Nick autocomplete (needs a second member).
  step "Nick autocomplete"
  if [ -n "$MOTD_SECOND_NICK" ]; then
    input_tag chat_composer_field "${MOTD_SECOND_NICK:0:2}"
    redump
    # A dropdown row prefix-matching should appear; assert the second nick shows.
    if [ -n "$(bounds_of_text "$MOTD_SECOND_NICK")" ]; then
      ok "autocomplete lists '$MOTD_SECOND_NICK'"
    else
      note "no autocomplete row (channel may lack other members)"
    fi
    # No BACK here: input_tag already closed the keyboard, so a second BACK would pop the chat
    # screen (and then exit the app). The next step's input_tag clears the composer text itself.
  else
    note "MOTD_SECOND_NICK unset; skipping conditional nick autocomplete"
  fi
  assert_no_crash

  # 22. Command autocomplete.
  step "Command autocomplete"
  input_tag chat_composer_field "/"
  redump
  if [ -n "$(bounds_of_text "/join")" ] || [ -n "$(bounds_of_text "/me")" ]; then
    ok "command dropdown present (/me, /join, …)"
  else
    note "command dropdown not detected"
  fi
  # No BACK: input_tag closed the keyboard already; a second BACK would exit the chat/app.
  assert_no_crash

  # 23. /me action.
  step "/me action"
  input_tag chat_composer_field "/me waves"
  redump
  tap_desc "Send"
  # ACTION exposes the sender and body without the decorative marker.
  if wait_for_desc "${MOTD_NICK} waves" 8; then
    ok "/me action rendered"
  else
    fail "/me action did not render with its sender prefix"
  fi
  assert_no_crash

  # 24. Reaction add.
  step "Add a reaction"
  scroll_to_text "Hello from e2e" || true
  long_press_tag_prefix_containing_text chat_message_ "Hello from e2e"
  if wait_for_text "👍" 5; then
    tap_text "👍"
    ok "reaction quick-row present; tapped 👍"
  else
    note "reaction quick-row not detected"
  fi
  assert_no_crash
  reopen_seed_chat

  # 25. More reactions.
  step "More reactions grid"
  scroll_to_text "Hello from e2e" || true
  long_press_tag_prefix_containing_text chat_message_ "Hello from e2e"
  if wait_for_text "More reactions" 5 || [ -n "$(bounds_of_desc "More reactions")" ]; then
    # ModalBottomSheet is a separate Compose window; its explicit content description is exported
    # reliably to uiautomator even when the parallel testTag is not.
    tap_desc "More reactions"
    note "opened more-reactions grid"
  else
    note "more-reactions control not detected"
  fi
  assert_no_crash
  reopen_seed_chat

  # 26. Reply.
  step "Reply bar"
  scroll_to_text "Hello from e2e" || true
  long_press_tag_prefix_containing_text chat_message_ "Hello from e2e"
  if wait_for_text "Reply" 5; then
    tap_text "Reply"
    if [ -n "$(bounds_of_text "Replying to $MOTD_NICK")" ] || wait_for_text "Replying to" 4; then
      ok "reply bar shown"
    fi
    tap_desc "Cancel reply" || true
  else
    note "Reply action not detected"
  fi
  assert_no_crash
  reopen_seed_chat

  # 27. Copy / Quote.
  step "Copy action (no crash)"
  scroll_to_text "Hello from e2e" || true
  long_press_tag_prefix_containing_text chat_message_ "Hello from e2e"
  if wait_for_text "Copy" 5; then
    tap_text "Copy"                      # clipboard is not asserted through UI
    ok "Copy tapped"
  else
    note "Copy action not detected"
  fi
  assert_no_crash
  reopen_seed_chat

  # 28. Scroll-to-bottom FAB.
  step "Scroll-to-bottom FAB"
  # Swipe down (content up) to scroll history; then look for the FAB.
  adb_shell input swipe 540 800 540 1600 200
  redump
  if [ -n "$(bounds_of_desc "Scroll to bottom")" ]; then
    tap_desc "Scroll to bottom"
    redump
    assert_no_text "Scroll to bottom"    # gone once at bottom
  else
    note "scroll-to-bottom FAB not shown (few messages?)"
  fi
  assert_no_crash

  # 29. Search from chat.
  step "Search within the buffer"
  tap_desc "Search"
  assert_text "Search messages"
  input_by_text_label "Search messages" "hello"
  redump
  if wait_for_text "hello" 8; then
    ok "search returned a result"
    tap_text "hello" || true             # jump back to chat (deep-jump pulse)
  else
    note "no search result (FTS may be async)"
  fi
  # Ensure we're back at a chat-ish screen.
  adb_shell input keyevent 4 || true
  assert_no_crash
}

# ==========================================================================
# Phase D — channel info & moderation surface
# ==========================================================================
phase_d() {
  echo ""
  echo "${_C_CYA}########## Phase D: channel info ##########${_C_RST}"

  # 30. Open channel info by tapping the title.
  step "Open channel info"
  # Reopen the channel to guarantee we're in the chat.
  tap_tag_prefix_containing_text chatlist_row_ "$MOTD_TEST_CHANNEL"
  redump
  tap_text "$MOTD_TEST_CHANNEL"          # title area
  if wait_for_text "Channel info" 6; then
    ok "channel info open"
  else
    note "channel info title not detected"
  fi
  assert_no_crash

  # 31. Topic edit dialog. A successful local write is not server authorization; this checks the
  # later echoed Room/UI update, then restores the exact prior topic for the remaining phases.
  step "Topic edit accepted write and echoed update (restore original)"
  if [ -n "$(bounds_of_desc "Edit topic")" ]; then
    local topic_restore_needed=false
    if ! dump; then
      fail "could not capture the original topic; refusing topic mutation"
      assert_no_crash
      return
    fi
    local original_topic=""
    original_topic="$(capture_topic_from_dump)"
    local topic_probe="motd-topic-${MOTD_RECONNECT_TOKEN//[^[:alnum:]]/}"
    [ -n "$topic_probe" ] || topic_probe="motd-topic-e2e"
    tap_desc "Edit topic"
    wait_for_text "Edit topic" 5 || true
    assert_text "Channel topic"
    if input_topic_draft "$topic_probe"; then
      redump || true
      # Once this is attempted, restoration is mandatory even if the subsequent selector or echo
      # check fails: a tap may have reached the transport before the harness observed it.
      topic_restore_needed=true
      if tap_tag channelinfo_topic_edit_save && wait_for_topic_echo "$topic_probe" 12; then
        ok "topic echo updated Room/UI after accepted write"
      else
        fail "accepted topic write did not echo into the Channel Info Room/UI header"
      fi
    else
      fail "could not enter the topic probe draft"
    fi

    # Restore even after a failed echo assertion so this destructive mutation does not leak into
    # later journeys or a maintainer's shared fixture channel.
    redump || true
    if [ "$topic_restore_needed" = true ] && [ -n "$(bounds_of_desc "Edit topic")" ]; then
      if tap_desc "Edit topic"; then
        wait_for_text "Edit topic" 5 || true
        if input_topic_draft "$original_topic"; then
          redump || true
          if tap_tag channelinfo_topic_edit_save && wait_for_topic_echo "$original_topic" 12; then
            ok "original topic restored after echoed update"
          else
            fail "original topic did not return after restoration write"
          fi
        else
          fail "could not enter the original topic for restoration"
        fi
      else
        fail "could not reopen the topic editor for restoration"
      fi
    elif [ "$topic_restore_needed" = true ]; then
      fail "topic editor unavailable for restoring the original topic"
    fi
  else
    note "Edit topic control not present"
  fi
  assert_no_crash

  # 32. Mute toggle.
  step "Mute toggle"
  if [ -n "$(bounds_of_text "Mute")" ]; then
    tap_text "Mute"
    wait_for_text "Unmute" 5 || true
    assert_text "Unmute"
    tap_text "Unmute"                    # restore
  else
    note "Mute control not present"
  fi
  assert_no_crash

  # 33. Pin toggle.
  step "Pin toggle"
  if [ -n "$(bounds_of_text "Pin")" ]; then
    tap_text "Pin"
    wait_for_text "Unpin" 5 || true
    assert_text "Unpin"
  else
    note "Pin control not present"
  fi
  assert_no_crash

  # 34. Member -> nick sheet.
  step "Open a member nick sheet"
  # We cannot reliably know a member nick without the seed; use second identity
  # if provided, else best-effort.
  if [ -n "$MOTD_SECOND_NICK" ] && [ -n "$(bounds_of_text "$MOTD_SECOND_NICK")" ]; then
    tap_tag "channelinfo_member_${MOTD_SECOND_NICK}"
    if wait_for_text "Message" 5; then
      assert_text "Add to friends"
      # 35. Add friend.
      step "Add member to friends"
      tap_text "Add to friends"
      ok "added to friends"
    fi
  else
    note "no known member nick (set MOTD_SECOND_NICK + seed); skipping nick sheet"
  fi
  assert_no_crash

  # 36. Stop the fixture before confirming Leave. A refused local write must keep the
  # confirmation open with retry feedback; it must not imply that the channel was parted.
  step "Confirmed offline Leave keeps Channel Info open with retry feedback"
  # The action row sits below the member list, so it is off-screen on a tall channel. Scroll to it
  # before deciding the control is missing; Pin above it reported "not present" for the same reason.
  if scroll_forward_to_text "Leave" 6; then
    _reconnect_restore_armed=true
    if reconnect_stack stop-soju; then
      # The listener close is asynchronous at the app boundary. The required assertion below is
      # the transport rejection itself: a stale socket that still accepts PART is not offline.
      sleep 2
      tap_text "Leave"
      wait_for_text "Leave channel?" 5 || true
      assert_text "Leave channel?"
      if tap_tag channelinfo_leave_confirm && wait_for_tag channelinfo_leave_error 12; then
        assert_tag_present channelinfo_leave_dialog
        ok "offline Leave retained its confirmation with retryable feedback"
      else
        fail "offline Leave navigated away or did not show retryable feedback"
      fi
      if reconnect_stack start-soju; then
        _reconnect_restore_armed=false
      else
        fail "could not restore soju after offline Leave check"
      fi
      # The failed confirmation never auto-retries after reconnection; leave the channel joined
      # for the later runbook phases and dismiss it explicitly.
      tap_text "Cancel"
    else
      fail "could not stop soju for offline Leave check"
    fi
  else
    fail "Leave control not present for required offline Leave check"
  fi
  assert_no_crash

  # 37. Back to chat.
  step "Back out of channel info"
  adb_shell input keyevent 4
  assert_no_crash
}

# ==========================================================================
# Phase E — channel browser
# ==========================================================================
phase_e() {
  echo ""
  echo "${_C_CYA}########## Phase E: channel browser ##########${_C_RST}"

  # 38. Open browser.
  step "Open channel browser"
  # reset_to_chatlist (run before this phase) already put us on the chat list; a BACK here would
  # pop it and exit the app, so just re-anchor instead of pressing BACK.
  reset_to_chatlist >/dev/null 2>&1 || true
  wait_for_text "motd" 6 || true
  tap_desc "New conversation"
  wait_for_text "Browse channels…" 5 || true
  assert_text "Browse channels…"
  tap_text "Browse channels…"
  wait_for_text "Browse channels" 8 || true
  assert_text "Browse channels"
  assert_tag_present channel_list_search_field
  assert_no_crash

  # 39. Search the registered browser-only fixture through the IME action. This is intentionally
  # not joined by the app's upstream account, so it proves LIST results rather than recycling the
  # already-open seed channel.
  step "Search channels through IME"
  tap_tag channel_list_search_field
  adb_shell input keyevent 123
  adb_shell input keyevent 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67 67
  _e2e_send_text "${MOTD_BROWSER_CHANNEL#\#}"
  adb_shell input keyevent 66
  wait_for_text "$MOTD_BROWSER_CHANNEL" 15 || true
  assert_text "$MOTD_BROWSER_CHANNEL"
  assert_no_crash

  # 40. Join the unique result and wait for authoritative Room self-JOIN confirmation.
  step "Join from browser"
  tap_tag "channel_list_join_${MOTD_BROWSER_CHANNEL#\#}"
  wait_for_text "Joined" 15 || true
  assert_text "Joined"
  assert_no_crash

  # 41. Back and prove the joined buffer is routed into the chat list.
  step "Back from browser"
  adb_shell input keyevent 4
  wait_for_text "$MOTD_BROWSER_CHANNEL" 10 || true
  assert_text "$MOTD_BROWSER_CHANNEL"
  assert_no_crash
}

# ==========================================================================
# Phase F — settings sweep
# ==========================================================================
phase_f() {
  echo ""
  echo "${_C_CYA}########## Phase F: settings ##########${_C_RST}"

  # 42. Open settings.
  step "Open Settings"
  wait_for_text "motd" 6 || true
  tap_desc "Settings"
  wait_for_text "Settings" 8 || true
  assert_text "Settings"
  assert_tag_present settings_category_networks
  assert_tag_present settings_category_appearance
  assert_no_crash

  # 43. Networks list -> root NetworkSettings. Bouncer roots are rendered before their children,
  # so the first tagged network row is deterministic without knowing its Room id.
  step "Networks list -> NetworkSettings"
  tap_tag settings_category_networks
  wait_for_text "Networks" 6 || true
  assert_tag_present settings_add_network
  tap_tag_prefix settings_network_row_
  wait_for_text "Soju Control Center" 6 || true
  assert_text "Soju Control Center"
  tap_tag_scrolling network_settings_startup
  scroll_forward_to_tag network_settings_autoconnect 8 || true
  assert_text "Connect automatically"
  adb_shell input keyevent 4
  assert_tag_present_scrolling network_settings_bouncer_networks 12
  assert_no_crash

  # 44. Bouncer networks (root).
  step "Bouncer networks (root)"
  tap_tag network_settings_bouncer_networks
  wait_for_tag bouncer_networks_panel 10 || true
  assert_tag_present bouncer_networks_panel
  # `network create` arrives with BouncerServ capability discovery, so the control can still be
  # disabled a moment after the screen opens. A disabled Compose Button keeps its bounds, so the
  # old presence check tapped a dead control and then looked for a dialog that never opened.
  for _bouncer_add_try in 1 2 3 4 5 6; do
    dump || true
    tag_enabled bouncer_add_network && break
    sleep 1
  done
  if tag_enabled bouncer_add_network; then
    tap_tag bouncer_add_network
    wait_for_text "Server address" 5 || true
    assert_text "Server address"
    tap_text "Cancel"
  else
    note "bouncer did not offer 'network create'; skipping the add-network dialog"
  fi
  adb_shell input keyevent 4            # Soju account
  tap_tag_scrolling network_settings_bouncer_channels
  assert_tag_present bouncer_channels_panel
  adb_shell input keyevent 4
  tap_tag_scrolling network_settings_bouncer_upstream
  assert_tag_present bouncer_account_panel
  adb_shell input keyevent 4
  assert_tag_present_scrolling network_settings_bouncer_console 8
  if assert_tag_present_scrolling network_settings_bouncer_admin 4; then
    tap_tag network_settings_bouncer_admin
    assert_tag_present bouncer_admin_panel
    adb_shell input keyevent 4
  else
    fail "admin BouncerServ commands were not discovered"
  fi
  tap_tag_scrolling network_settings_bouncer_console
  assert_tag_present bouncer_console_panel
  adb_shell input keyevent 4            # Soju account
  adb_shell input keyevent 4            # Networks category
  adb_shell input keyevent 4            # Settings root
  wait_for_text "Settings" 6 || true
  assert_tag_present settings_category_appearance
  assert_no_crash

  # 45. True-black modifier on a dark palette (color-only oracle uses a screenshot).
  step "Theme: True black"
  tap_tag settings_category_appearance
  wait_for_tag appearance_settings_theme 6 || true
  tap_tag appearance_settings_theme
  wait_for_tag settings_palette_hub 6 || true
  assert_tag_present settings_palette_hub
  tap_tag settings_palette_hub
  wait_for_text "Search palettes" 6 || true
  input_by_text_label "Search palettes" "Ayu"
  wait_for_text "Ayu" 6 || true
  tap_tag palette_builtin_ayu_dark
  tap_tag palette_back
  wait_for_tag settings_color_mode_dark 6 || true
  tap_tag settings_color_mode_dark
  tap_tag settings_switch_true_black
  screencap_step "amoled_background"   # color-only oracle
  ok "enabled true black on Ayu Dark (background asserted via screencap only)"
  assert_no_crash

  step "Palette: save, share file, cancel import, then apply"
  local palette_file_name="File palette $(date +%s)"
  tap_tag settings_palette_hub
  tap_tag palette_create
  wait_for_tag palette_editor_name 8 || true
  input_tag palette_editor_name "$palette_file_name"
  tap_tag palette_editor_save
  wait_for_tag palette_hub 8 || true
  tap_text "Yours"
  input_tag palette_search "$palette_file_name"
  local palette_preview_action
  for palette_preview_action in palette_preview_cancel palette_preview_apply; do
    tap_text "Share"
    # Real Android chooser + FileProvider stream, not an injected activity result.
    wait_for_text "motd (debug)" 10 || true
    tap_text "motd (debug)"
    if wait_for_text "Just once" 2; then tap_text "Just once"; fi
    wait_for_tag palette_preview_apply 10 || true
    assert_tag_present palette_preview_apply
    screencap_step "$palette_preview_action"
    tap_tag "$palette_preview_action"
    wait_for_tag palette_hub 8 || true
    assert_tag_present palette_hub
  done
  ok "shared a real local palette file; Cancel returned, then explicit Apply completed"
  # Restore the phase's selected family without deleting the saved local document.
  tap_text "Built-in"
  input_tag palette_search "Ayu"
  tap_tag palette_builtin_ayu_dark
  tap_tag palette_back
  wait_for_tag settings_color_mode_dark 6 || true
  tap_tag settings_color_mode_dark
  assert_no_crash

  # Message style Compact is selected in the Messages panel's density picker.
  tap_tag settings_back
  wait_for_tag appearance_settings_theme 6 || true
  step "Message style: Compact"
  tap_tag_scrolling appearance_settings_messages
  tap_tag_scrolling settings_density_picker
  wait_for_tag settings_density_sheet 6 || true
  tap_tag_scrolling settings_density_compact
  adb_shell input keyevent 4            # density sheet
  wait_for_tag settings_density_picker 6 || true
  tap_tag settings_back                 # Appearance directory
  assert_tag_present appearance_settings_messages
  ok "selected Compact"
  assert_no_crash

  # 46. Colored nicknames off/on.
  step "Toggle Colored nicknames"
  tap_tag_scrolling appearance_settings_nicknames
  tap_tag_scrolling settings_switch_nick_colors
  tap_tag settings_switch_nick_colors   # toggle back
  ok "toggled Colored nicknames off/on"
  assert_no_crash

  # 47. Palette.
  step "Palette: Vivid"
  tap_tag_scrolling settings_palette_picker
  wait_for_tag settings_palette_sheet 6 || true
  tap_tag_scrolling settings_palette_vivid
  adb_shell input keyevent 4            # nickname palette sheet
  wait_for_tag settings_palette_picker 6 || true
  ok "selected Vivid palette"
  assert_no_crash

  # 48. Nick color overrides.
  step "Nick color overrides"
  scroll_forward_to_tag settings_nick_color_overrides 4 || true
  tap_tag settings_nick_color_overrides
  wait_for_text "Nick colors" 6 || true
  assert_text "Nick colors"
  input_by_text_label "Nickname" "foo"
  redump
  tap_text "Add" || true
  if wait_for_text "Auto (no override)" 5; then
    ok "hue picker opened for 'foo'"
    # Dismiss explicitly, then wait for the separate Compose dialog window to disappear. Sending
    # BACK twice without this boundary can race recomposition and consume both events in the dialog,
    # leaving the next density checks stranded on Nick colors.
    tap_text "Cancel"
    local _dialog_wait
    for _dialog_wait in 1 2 3 4 5 6; do
      dump || true
      [ -z "$(bounds_of_text "Auto (no override)")" ] && break
      sleep 1
    done
  fi
  adb_shell input keyevent 4            # Nicknames panel
  wait_for_tag settings_nick_color_overrides 6 || true
  assert_tag_present settings_nick_color_overrides
  tap_tag settings_back                 # Appearance directory
  assert_tag_present appearance_settings_nicknames
  tap_tag settings_back                 # Settings root
  assert_tag_present settings_category_appearance
  assert_no_crash

  # 50. Chat category: presence events, friends, and fools.
  step "Presence event mode"
  scroll_forward_to_tag settings_category_chat 4 || true
  tap_tag settings_category_chat
  wait_for_text "Chat" 6 || true
  tap_tag_scrolling chat_settings_conversation
  tap_tag_scrolling settings_presence_picker
  tap_tag_scrolling settings_presence_mode_all
  tap_tag_scrolling settings_presence_mode_smart  # restore the fixture default
  adb_shell input keyevent 4                    # presence sheet
  adb_shell input keyevent 4                    # Chat directory
  ok "cycled presence event mode"
  assert_no_crash

  step "Friends manage screen"
  tap_tag_scrolling chat_settings_people
  tap_tag_scrolling settings_friends
  wait_for_text "Friends" 6 || true
  input_by_text_label "Nickname" "bar"
  redump
  tap_text "Add" || true
  wait_for_text "bar" 5 || true
  if [ -n "$(bounds_of_desc "Remove")" ]; then
    tap_desc "Remove"
    ok "added then removed friend 'bar'"
  fi
  adb_shell input keyevent 4
  assert_no_crash

  step "Fools manage + mode"
  scroll_forward_to_tag settings_fools 4 || true
  tap_tag settings_fools
  wait_for_text "Fools" 6 || true
  adb_shell input keyevent 4
  tap_tag_scrolling settings_fools_mode_picker
  tap_tag_scrolling settings_fools_mode_hide
  tap_tag_scrolling settings_fools_mode_collapse   # restore
  adb_shell input keyevent 4                       # fool visibility sheet
  ok "toggled fools' messages mode"
  adb_shell input keyevent 4                       # Chat directory
  adb_shell input keyevent 4                       # Settings root
  assert_no_crash

  # 51. Push availability (no distributor on CI -> specific disabled string).
  step "Push delivery availability"
  scroll_forward_to_tag settings_category_delivery 4 || true
  tap_tag settings_category_delivery
  wait_for_text "Message delivery" 6 || true
  assert_tag_present settings_unified_push_row
  assert_text "UnifiedPush"
  if [ -n "$(bounds_of_text "Install a UnifiedPush distributor like ntfy to receive push.")" ]; then
    ok "push disabled with expected 'install distributor' hint"
  else
    note "push hint string differs (bouncer webpush state / distributor present)"
  fi
  assert_no_crash

  # 52. Battery optimization (OS intent -> no crash).
  step "Battery optimization intent"
  scroll_forward_to_tag settings_battery_optimization 4 || true
  tap_tag settings_battery_optimization
  assert_no_crash                       # OS settings intent fired
  # The system battery activity opens asynchronously. Fixed consecutive BACK presses can race it:
  # one is consumed before launch and the next merely returns to Message delivery. Back out one
  # settled screen at a time until a tagged root category proves we actually reached Settings.
  local _back_attempt
  for _back_attempt in 1 2 3; do
    adb_shell input keyevent 4
    sleep 1
    dump || true
    if [ -n "$(bounds_of_tag settings_category_delivery)" ] ||
       [ -n "$(bounds_of_tag settings_category_uploads)" ] ||
       [ -n "$(bounds_of_tag settings_category_about)" ]; then
      break
    fi
  done
  assert_tag_present settings_category_delivery
  assert_no_crash

  # 53. About. Find the category by tag because it is normally below the root viewport.
  step "About screen"
  scroll_forward_to_tag settings_category_about 6 || true
  tap_tag settings_category_about
  wait_for_text "Diagnostic logging" 6 || true
  assert_text "Diagnostic logging"
  assert_tag_present about_diagnostic_logging_switch
  assert_tag_present about_export_diagnostics
  scroll_forward_to_tag about_github 4 || true
  assert_text "License"
  assert_text "GitHub"
  # Back out to chat list.
  adb_shell input keyevent 4            # Settings root
  adb_shell input keyevent 4            # chat list
  wait_for_text "motd" 8 || true
  assert_no_crash
}

# ==========================================================================
# Phase G — render-mode verification
# ==========================================================================
phase_g() {
  echo ""
  echo "${_C_CYA}########## Phase G: render modes ##########${_C_RST}"

  # 58. Compact render.
  step "Compact render in chat"
  tap_text "$MOTD_TEST_CHANNEL" || true
  # The chat opens scrolled to the newest message, so an older sent line may be off-screen —
  # scroll it back into view before asserting it renders.
  # Compact mode renders "nick: text" as ONE node, so match that combined form — a bare
  # "Hello from e2e" only exists as its own node in the bubble layouts.
  scroll_to_text "${MOTD_NICK}: Hello from e2e" 8 || true
  assert_text "${MOTD_NICK}: Hello from e2e"
  note "compact vs bubble structure needs chat_message_<msgid> tag to assert"
  assert_no_crash

  # 59. Restore Comfortable through the Appearance category.
  step "Restore Comfortable render"
  adb_shell input keyevent 4             # back to list
  tap_desc "Settings"
  wait_for_text "Settings" 6 || true
  tap_tag settings_category_appearance
  wait_for_tag appearance_settings_theme 6 || true
  tap_tag_scrolling appearance_settings_messages
  tap_tag_scrolling settings_density_picker
  wait_for_tag settings_density_sheet 6 || true
  tap_tag_scrolling settings_density_comfortable
  ok "restored Comfortable message style"
  adb_shell input keyevent 4            # density sheet
  wait_for_tag settings_density_picker 6 || true
  tap_tag settings_back                 # Appearance directory
  assert_tag_present appearance_settings_messages
  tap_tag settings_back                 # Settings root
  assert_tag_present settings_category_appearance
  tap_tag settings_back                 # chat list
  wait_for_text "motd" 8 || true
  assert_no_crash
}

# ==========================================================================
# Phase H — image viewer (conditional on an image message existing)
# ==========================================================================
phase_h() {
  echo ""
  echo "${_C_CYA}########## Phase H: image viewer ##########${_C_RST}"
  step "Image viewer (best-effort)"
  # Requires a message with an inline image (seeded by fixtures/seed.sh). We
  # cannot reliably locate an image node by text; skip gracefully unless the
  # full-screen image CD is already reachable.
  tap_text "$MOTD_TEST_CHANNEL" || true
  redump
  if [ -n "$(bounds_of_desc "Full-screen image")" ]; then
    assert_desc_present "Full-screen image"
    tap_desc "Back" || true
  else
    skip "phase H requires a reachable seeded inline image"
  fi
  adb_shell input keyevent 4 || true
  assert_no_crash
}

# ==========================================================================
# Phase I — teardown
# ==========================================================================
phase_i() {
  echo ""
  echo "${_C_CYA}########## Phase I: teardown ##########${_C_RST}"

  # 61. Archive a chat (swipe). Archive is a local visibility flag; app-data reset below clears it.
  step "Archive-chat swipe"
  wait_for_text "$MOTD_TEST_CHANNEL" 6 || true
  local b
  b="$(bounds_of_text "$MOTD_TEST_CHANNEL")"
  if [ -n "$b" ]; then
    # Swipe end-to-start (right->left) across the row centre to archive.
    # Only the y (row centre) is needed; x endpoints are the screen edges.
    local _cx cy
    read -r _cx cy <<EOF
$(_e2e_center "$b")
EOF
    adb_shell input swipe 980 "$cy" 120 "$cy" 250
    local archived_seen=0
    for _ in 1 2 3 4 5 6 7 8; do
      redump
      if [ -n "$(bounds_of_tag "chatlist_archived_folder")" ]; then
        archived_seen=1
        break
      fi
      sleep 1
    done
    if [ "$archived_seen" -eq 1 ]; then
      assert_tag_present "chatlist_archived_folder"
      assert_no_text "$MOTD_TEST_CHANNEL"
    else
      fail "swipe did not archive the chat"
    fi
  else
    fail "seed channel row not present for swipe test"
  fi
  assert_no_crash

  # 62. Final crash sweep.
  step "Final crash sweep"
  assert_no_crash

  # 63. Reset (leave device clean).
  step "Reset app state for next run"
  adb_shell pm clear "$MOTD_PKG" >/dev/null
  ok "pm clear done"
}

# ==========================================================================
# Phase J — focused Soju control center (safe, non-destructive)
# ==========================================================================
phase_j() {
  echo ""
  echo "${_C_CYA}########## Phase J: Soju control center ##########${_C_RST}"

  step "Open root bouncer tools"
  tap_desc "Settings"
  wait_for_text "Networks" 8 || true
  tap_text "Networks"
  wait_for_text "Bouncers" 8 || true
  assert_text "Bouncers"
  tap_text "$MOTD_SOJU_HOST"
  # Opening settings does not imply that the root IRC session is ready. In particular, a prior
  # run can leave this screen backed by cached state while the app is disconnected. Do not enter
  # the control center until the status action proves the root is ready; otherwise every disabled
  # capability assertion below is a misleading probe failure.
  local connection_attempt
  for connection_attempt in 1 2 3; do
    if wait_for_text "Disconnect" 2; then
      break
    fi
    if wait_for_text "Connect" 2; then
      tap_text "Connect"
    elif wait_for_text "Retry" 2; then
      tap_text "Retry"
    fi
    wait_for_text "Disconnect" 15 && break
  done
  assert_text "Disconnect"
  local attempt
  assert_text "Soju Control Center"
  tap_tag_scrolling network_settings_bouncer_networks
  assert_tag_present bouncer_networks_panel
  assert_no_crash

  step "Wait for server-verified BouncerServ capabilities"
  wait_for_text "Commands verified" 20 || true
  assert_text "Commands verified"

  step "Inspect guided panels and safe create dialog"
  tap_tag_scrolling bouncer_add_network
  assert_text "Server address"
  tap_text "Cancel"
  adb_shell input keyevent 4
  tap_tag_scrolling network_settings_bouncer_channels
  assert_tag_present bouncer_channels_panel
  adb_shell input keyevent 4
  tap_tag_scrolling network_settings_bouncer_upstream
  assert_tag_present bouncer_account_panel
  adb_shell input keyevent 4
  assert_tag_present_scrolling network_settings_bouncer_console 8
  if assert_tag_present_scrolling network_settings_bouncer_admin 4; then
    tap_tag network_settings_bouncer_admin
    assert_tag_present bouncer_admin_panel
    adb_shell input keyevent 4
  else
    fail "admin BouncerServ commands were not discovered"
  fi
  tap_tag_scrolling network_settings_bouncer_console
  assert_tag_present bouncer_console_panel
  assert_tag_present bouncer_console_input
  assert_no_crash

  step "Run safe BouncerServ console command"
  input_tag bouncer_console_input "network status"
  tap_desc "Send"
  for attempt in 1 2 3 4 5 6 7 8 9 10; do
    dump || true
    [ -n "$(bounds_of_tag "bouncer_command_notice")" ] && break
    sleep 1
  done
  assert_tag_present bouncer_command_notice
  assert_no_crash
}

# ==========================================================================
# Phase V — persisted invitation inbox
# ==========================================================================
phase_v() {
  echo ""
  echo "${_C_CYA}########## Phase V: invitation inbox ##########${_C_RST}"
  # Soju keeps upstream channel membership across app reinstalls. Give every journey fresh targets
  # so rerunning against a retained local stack cannot turn an INVITE into ERR_USERONCHANNEL.
  local invite_token="$$-$(date +%s)"
  local ignored_channel="##motd-invite-ignore-$invite_token"
  local joined_channel="##motd-invite-join-$invite_token"

  step "Receive an invitation without opening its notification"
  reset_to_chatlist || return 1
  reconnect_stack invite-check "$ignored_channel"
  wait_for_text "Invitations (1)" 15 || true
  assert_text "Invitations (1)"
  assert_tag_present chatlist_invitations_folder
  assert_no_crash

  step "Ignore from the chat-list invitation inbox"
  tap_tag chatlist_invitations_folder
  wait_for_text "Invitation to $ignored_channel" 10 || true
  assert_text "Invitation to $ignored_channel"
  tap_tag_prefix chatlist_invitation_ignore_
  wait_for_text "Ignored" 10 || true
  assert_text "Ignored"
  assert_tag_prefix_count chatlist_invitation_ 1
  assert_no_crash

  step "Receive and join a second invitation from the inbox"
  adb_shell input keyevent 4
  wait_for_desc "New conversation" 8 || return 1
  reconnect_stack invite-check "$joined_channel"
  wait_for_text "Invitations (2)" 15 || true
  assert_text "Invitations (2)"
  tap_tag chatlist_invitations_folder
  wait_for_text "Invitation to $joined_channel" 10 || true
  assert_text "Invitation to $joined_channel"
  tap_tag_prefix chatlist_invitation_join_
  wait_for_text "Joined" 15 || true
  assert_text "Joined"
  assert_text "Ignored"
  assert_no_crash

  step "Keep resolved invitations dimmed and retain the joined channel"
  adb_shell input keyevent 4
  wait_for_desc "New conversation" 8 || return 1
  assert_text "All invitations handled"
  assert_text "$joined_channel"
  assert_tag_present chatlist_invitations_folder
  assert_no_crash
}

# ==========================================================================
# Phase K — opt-in physical-device UnifiedPush verification
# ==========================================================================
phase_k() {
  echo ""
  echo "${_C_CYA}########## Phase K: UnifiedPush + ntfy ##########${_C_RST}"

  if ! adb_shell pm path io.heckel.ntfy >/dev/null 2>&1; then
    skip "phase K requires the F-Droid ntfy UnifiedPush distributor"
    return 0
  fi

  step "Enable UnifiedPush and wait for verified soju registration"
  _settings_open=false
  for _attempt in 1 2 3; do
    tap_desc "Settings"
    if wait_for_text "Settings" 6; then
      _settings_open=true
      break
    fi
  done
  if [ "$_settings_open" != true ]; then
    fail "Settings did not open after three taps"
    return 1
  fi
  tap_text "Message delivery"
  wait_for_text "Delivery method" 8 || true
  assert_tag_present settings_unified_push_row
  tap_tag settings_unified_push_row
  sleep 2
  dump || true
  if [ -n "$(bounds_of_tag 'settings_push_distributor_io.heckel.ntfy')" ]; then
    tap_tag settings_push_distributor_io.heckel.ntfy
  fi
  _push_ready=false
  for _attempt in $(seq 1 60); do
    dump || true
    if [ -n "$(bounds_of_text 'UnifiedPush active')" ]; then
      _push_ready=true
      break
    fi
    sleep 1
  done
  if [ "$_push_ready" = true ]; then
    ok "soju acknowledged the ntfy subscription"
  else
    screencap_step "unifiedpush_not_active"
    fail "UnifiedPush did not reach Active within 60 seconds"
  fi
  assert_tag_present settings_push_status_card
  assert_no_crash

  step "Background past grace period and verify fully protected sockets sleep"
  adb_shell input keyevent 3
  sleep 35
  if adb_shell dumpsys activity services "$MOTD_PKG" 2>/dev/null | grep -q 'IrcForegroundService'; then
    fail "foreground socket service still active after fully verified push hand-off"
  else
    ok "foreground socket service stopped after push hand-off"
  fi

  step "Deliver a channel highlight and DM through public ntfy"
  _token="motd-up-$(date +%s)"
  _push_sender="${MOTD_SECOND_NICK:-motdadb2}"
  "$E2E_DIR/local-stack.sh" push "$_token"
  _found=false
  for _attempt in $(seq 1 45); do
    if adb_shell dumpsys notification --noredact 2>/dev/null | grep -Fq "$_token"; then
      _found=true
      break
    fi
    sleep 1
  done
  if [ "$_found" = true ]; then
    ok "tagged UnifiedPush notification arrived"
  else
    fail "no tagged UnifiedPush notification arrived within 45 seconds"
  fi
  assert_no_crash

  step "Open the pushed conversation and verify reconnect history exactly once"
  adb_shell cmd statusbar expand-notifications >/dev/null 2>&1 || true
  sleep 2
  dump || true
  if [ -n "$(bounds_of_text "${_token}-dm")" ]; then
    tap_text "${_token}-dm"
  else
    note "notification shade did not expose exact text; opening the push-created DM from chat list"
    adb_shell input keyevent 4 >/dev/null 2>&1 || true
    reset_to_chatlist >/dev/null 2>&1 || true
    wait_for_text "$_push_sender" 15 || true
    tap_text "$_push_sender"
  fi
  wait_for_text "${_token}-dm" 30 || true
  assert_text_exactly_once "${_token}-dm"

  step "Verify foreground reconnect, channel history catch-up, and live send"
  input_tag chat_composer_field "Foreground ${_token}"
  redump
  tap_desc "Send"
  wait_for_text "Foreground ${_token}" 10 || true
  assert_text "Foreground ${_token}"
  reset_to_chatlist >/dev/null 2>&1 || true
  wait_for_text "$MOTD_TEST_CHANNEL" 10 || true
  tap_text "$MOTD_TEST_CHANNEL"
  wait_for_text "${MOTD_NICK}: ${_token}-mention" 30 || true
  assert_text_exactly_once "${MOTD_NICK}: ${_token}-mention"
  assert_no_crash

  step "Preserve genuine repeats and follow an account-backed PM nick rewrite"
  _canonical="${_token}-canonical"
  _rewritten_sender="${_push_sender}r"
  "$E2E_DIR/local-stack.sh" canonical "$_canonical"
  wait_for_text "${_canonical}-repeat" 20 || true
  assert_text_count "${_canonical}-repeat" 2
  reset_to_chatlist >/dev/null 2>&1 || true
  wait_for_text "$_rewritten_sender" 20 || true
  tap_text "$_rewritten_sender"
  wait_for_text "${_canonical}-room-after" 20 || true
  assert_text_exactly_once "${_canonical}-room-before"
  assert_text_exactly_once "${_canonical}-room-after"
  assert_no_crash

  step "Verify cold receiver delivery without force-stop"
  adb_shell input keyevent 3
  adb_shell am kill "$MOTD_PKG" >/dev/null 2>&1 || true
  _cold="${_token}-cold"
  "$E2E_DIR/local-stack.sh" push "$_cold"
  _found=false
  for _attempt in $(seq 1 45); do
    if adb_shell dumpsys notification --noredact 2>/dev/null | grep -Fq "$_cold"; then
      _found=true
      break
    fi
    sleep 1
  done
  [ "$_found" = true ] && ok "cold UnifiedPush receiver delivered" || fail "cold receiver delivery timed out"

  step "Verify delivery while the device is in forced idle"
  if adb_shell dumpsys deviceidle force-idle >/dev/null 2>&1; then
    _device_idle_forced=true
  else
    note "device does not permit forced idle"
  fi
  _doze="${_token}-doze"
  "$E2E_DIR/local-stack.sh" push "$_doze"
  _found=false
  for _attempt in $(seq 1 60); do
    if adb_shell dumpsys notification --noredact 2>/dev/null | grep -Fq "$_doze"; then
      _found=true
      break
    fi
    sleep 1
  done
  adb_shell dumpsys deviceidle unforce >/dev/null 2>&1 || true
  adb_shell dumpsys battery reset >/dev/null 2>&1 || true
  _device_idle_forced=false
  [ "$_found" = true ] && ok "forced-idle UnifiedPush delivery arrived" || fail "forced-idle delivery timed out"

  step "Verify each cold-path DM appears exactly once"
  _notification_dump="$(adb_shell dumpsys notification --noredact 2>/dev/null || true)"
  for _payload in "${_cold}-dm" "${_doze}-dm"; do
    _message_count="$(printf '%s\n' "$_notification_dump" \
      | grep 'sender_person=' \
      | grep -Fc "text=${_payload}," || true)"
    if [ "$_message_count" -eq 1 ]; then
      ok "notification contains ${_payload} exactly once"
    else
      fail "notification contains ${_payload} ${_message_count} times (expected exactly once)"
    fi
  done
  assert_no_crash
}

# wait_for_drawer_retrying_connection <timeout_s> — after a fresh app launch while the
# fixture listener is down, prove the connection actor is in its visible retry/backoff state.
# Two consecutive drawer frames rule out an initial, not-yet-observed dial; a process that never
# starts its actor remains Disconnected and cannot satisfy this assertion.
wait_for_drawer_retrying_connection() {
  local timeout="${1:-25}" waited=0 consecutive=0
  while [ "$waited" -lt "$timeout" ]; do
    if dump && [ -n "$(bounds_of_tag_prefix_containing_text drawer_network_row_ 'Connecting…')" ]; then
      consecutive=$((consecutive + 1))
      if [ "$consecutive" -ge 2 ]; then
        ok "drawer network row remained in retrying Connecting state across two polls"
        return 0
      fi
    else
      consecutive=0
    fi
    sleep 1
    waited=$((waited + 1))
  done
  screencap_step "reconnect_listener_down_state_missing"
  fail "app never showed a persistent retrying drawer network state while soju was stopped"
  return 1
}

# ==========================================================================
# Phase R — retained reconnect-history window
# ==========================================================================
phase_r() {
  echo ""
  echo "${_C_CYA}########## Phase R: retained reconnect-history window ##########${_C_RST}"

  case "$MOTD_RECONNECT_TOKEN" in
    ''|*[!A-Za-z0-9]*) fail "MOTD_RECONNECT_TOKEN must be nonempty ASCII alphanumeric"; return 2 ;;
  esac
  local gap_first="${MOTD_RECONNECT_TOKEN} g01"
  local current_last="${MOTD_RECONNECT_TOKEN} c03"
  local baseline="${MOTD_RECONNECT_TOKEN} baseline"

  step "Join ${MOTD_TEST_CHANNEL} and create a unique baseline"
  reset_to_chatlist || return 1
  tap_desc "New conversation"
  tap_text "Join channel"
  input_by_text_label "Channel name" "${MOTD_TEST_CHANNEL#\#}"
  tap_text "Join"
  wait_for_text "$MOTD_TEST_CHANNEL" 15 || true
  tap_tag_prefix_containing_text chatlist_row_ "$MOTD_TEST_CHANNEL"
  wait_for_desc "Send" 10 || true
  input_tag chat_composer_field "$baseline"
  tap_desc "Send"
  wait_for_text "$baseline" 10 || true
  assert_text_exactly_once "$baseline"
  assert_no_crash

  step "Return to the chat list and mark the current scope read"
  adb_shell input keyevent 4
  wait_for_desc "New conversation" 10 || return 1
  tap_desc "Open navigation drawer"
  dump || return 1
  if [ -n "$(bounds_of_tag drawer_mark_all_read)" ]; then
    tap_tag drawer_mark_all_read
    wait_for_text "Mark all chats as read?" 8 || return 1
    tap_text "Mark as read"
    wait_for_desc "Open navigation drawer" 8 || return 1
    tap_desc "Open navigation drawer"
    dump || return 1
  else
    # A self-authored baseline does not necessarily create unread state. In that valid case the
    # drawer deliberately omits the bulk action and is already in the state needed below.
    ok "current scope was already read after the self-authored baseline"
  fi
  if [ -z "$(bounds_of_tag_prefix_containing_text drawer_network_row_ "$MOTD_NICK")" ]; then
    fail "imported drawer network did not show ready nick '$MOTD_NICK' before listener shutdown"
    return 1
  fi
  ok "imported drawer network showed ready nick '$MOTD_NICK' before listener shutdown"
  adb_shell input keyevent 4
  wait_for_desc "New conversation" 8 || return 1
  assert_no_crash

  step "Seed forty older retained rows while motd is absent"
  adb_shell am force-stop "$MOTD_PKG"
  reconnect_stack reconnect-gap "$MOTD_RECONNECT_TOKEN"
  reconnect_stack history-check "$gap_first"

  step "Restart soju while preserving its retained SQLite history"
  _reconnect_restore_armed=true
  reconnect_stack stop-soju
  adb_shell am start -n "$MOTD_ACTIVITY" >/dev/null
  wait_for_desc "New conversation" 15 || return 1
  tap_desc "Open navigation drawer"
  wait_for_drawer_retrying_connection 25 || return 1
  reconnect_stack start-soju
  _reconnect_restore_armed=false
  reconnect_stack history-check "$gap_first"

  step "Verify the imported network returns Ready before opening the channel"
  wait_for_text "NETWORKS" 10 || return 1
  assert_text "libera"
  local ready_waited=0
  while [ "$ready_waited" -lt 25 ]; do
    if dump && [ -n "$(bounds_of_tag_prefix_containing_text drawer_network_row_ "$MOTD_NICK")" ]; then
      break
    fi
    sleep 1
    ready_waited=$((ready_waited + 1))
  done
  if [ -n "$(bounds_of_tag_prefix_containing_text drawer_network_row_ "$MOTD_NICK")" ]; then
    ok "imported drawer network returned to ready nick '$MOTD_NICK'"
  else
    fail "imported drawer network did not return to ready nick '$MOTD_NICK' after soju restart"
    return 1
  fi
  adb_shell input keyevent 4
  wait_for_desc "New conversation" 8 || return 1

  step "Search recovered history globally before entering the channel"
  tap_desc "Search"
  wait_for_text "Search messages" 8 || return 1
  input_by_text_label "Search messages" "$gap_first"
  wait_for_tag_prefix_count search_result_ 1 20 || true
  assert_tag_prefix_count search_result_ 1
  assert_text "$gap_first"
  adb_shell input keyevent 4
  wait_for_desc "New conversation" 8 || return 1

  step "Seed three current rows and require the newest list preview"
  reconnect_stack reconnect-current "$MOTD_RECONNECT_TOKEN"
  # The modern chat-list row renders the sender chip and preview as separate semantics nodes.
  wait_for_text "$current_last" 20 || true
  assert_text "$current_last"

  step "Open within the recovered unread gap before the newest row"
  tap_tag_prefix_containing_text chatlist_row_ "$MOTD_TEST_CHANNEL"
  wait_for_desc "Scroll to bottom" 12 || true
  assert_desc_present "Scroll to bottom"
  dump || return 1
  local visible_gap=false gap_number gap_text
  for gap_number in $(seq 1 40); do
    gap_text="${MOTD_RECONNECT_TOKEN} g$(printf '%02d' "$gap_number")"
    if [ -n "$(bounds_of_text "$gap_text")" ]; then
      visible_gap=true
      ok "entered within the recovered unread gap at $gap_text"
      break
    fi
  done
  if [ "$visible_gap" != true ]; then
    fail "no recovered unread-gap row was visible on entry"
  fi
  assert_no_text "$current_last"
  assert_no_crash

  step "Jump to the newest row and retain exact-once ordering"
  tap_desc "Scroll to bottom"
  wait_for_text "$current_last" 12 || true
  assert_text_exactly_once "$current_last"
  assert_no_text "$gap_first"
  assert_no_crash
}

# ==========================================================================
# Phase S — deterministic public showcase screenshots
# ==========================================================================
# _showcase_apply_theme <row-text> <night yes|no> [restart]
# Pass "restart" only before the FIRST capture pass: the relaunch rebuilds the
# timeline from Room (nick-change pills, sender headers, and the reconnect
# join/mode noise folded into the collapsed summary pill). Later passes must
# switch live — a second restart reconnects the bouncer and appends join/mode
# events only those frames see, changing the conversation between themes.
_showcase_apply_theme() {
  local theme_row="$1" night="$2" restart="${3:-}"

  step "Pin the showcase appearance to $theme_row"
  reset_to_chatlist || { fail "could not reach the chat list before selecting $theme_row"; return 1; }
  # Select a named app preset instead of relying on the emulator's system mode.
  # This keeps the public frames stable across host images.
  local control
  for control in chatlist_more chatlist_open_settings settings_category_appearance \
    appearance_settings_theme settings_palette_hub; do
    wait_for_tag "$control" 8 || { fail "could not reach $control"; return 1; }
    tap_tag "$control" || return 1
  done
  wait_for_tag palette_search 6 || { fail "palette search did not open"; return 1; }
  input_tag palette_search "Ayu" || return 1
  wait_for_tag palette_builtin_ayu_dark 6 || { fail "Ayu palette not found"; return 1; }
  tap_tag palette_builtin_ayu_dark || return 1
  tap_tag palette_back || return 1
  local mode=settings_color_mode_light
  if [ "$night" = yes ]; then mode=settings_color_mode_dark; fi
  wait_for_tag "$mode" 6 || { fail "color mode control missing: $mode"; return 1; }
  tap_tag "$mode" || return 1
  note "selected Ayu family and explicit showcase color mode"
  tap_tag settings_back                 # Appearance directory
  assert_tag_present appearance_settings_theme
  tap_tag settings_back                 # Settings root
  assert_tag_present settings_category_appearance
  tap_tag settings_back                 # chat list
  sleep 1
  [ "$restart" = restart ] && adb_shell am force-stop "$MOTD_PKG"
  # Align the OS night mode with the selected palette (recreates the activity,
  # not the process, so a live switch appends no connection events).
  adb_shell cmd uimode night "$night" >/dev/null 2>&1 || true
  sleep 2
  reset_to_chatlist || { fail "could not return to chat list after applying $theme_row"; return 1; }
  assert_tag_present chatlist_new_conversation
  assert_no_crash
}

# One capture pass over the three public frames. Light uses the base README names.
_showcase_capture_pass() {
  local theme="$1" suffix=""
  if [ "$theme" = dark ]; then suffix="-dark"; fi

  step "Capture the multi-channel chat list ($theme)"
  # Only assert the six most recently seeded channels: the list now overfills
  # the frame on purpose (no empty void), so the oldest rows may sit below the
  # fold and outside the semantics tree.
  for _showcase_channel in '#guix' '#sqlite' '#zig' '#postgres' '#openbsd' '#linux'; do
    wait_for_text "$_showcase_channel" 20 || {
      fail "seeded chat missing from list: $_showcase_channel"; return 1
    }
    ok "seeded chat visible: $_showcase_channel"
  done
  capture_named_screenshot "chat-list$suffix" || return 1
  assert_no_crash || return 1

  step "Capture a seeded conversation ($theme)"
  tap_tag_prefix_containing_text chatlist_row_ '#guix' || return 1
  wait_for_text "See you around the next build." 15 || true
  # Chat bubbles expose the full message as one semantics node, while the
  # sender remains its own node. Assert exact nodes that survive line wrapping.
  assert_text "alice"
  assert_text "See you around the next build."
  capture_named_screenshot "chat$suffix" || return 1
  assert_no_crash || return 1

  step "Capture the attachment source chooser ($theme)"
  input_tag chat_composer_field "A small note for the next build" || return 1
  tap_tag chat_composer_tools || return 1
  tap_tag chat_composer_attachment || return 1
  wait_for_tag attachment_source_sheet 8 || { fail "attachment chooser did not open"; return 1; }
  assert_tag_present attachment_source_photo
  assert_tag_present attachment_source_file
  assert_tag_present attachment_source_text
  assert_tag_present attachment_upload_library
  if ! tag_enabled attachment_source_draft; then
    fail "current draft action missing or disabled"; return 1
  fi
  capture_named_screenshot "file-uploader$suffix" || return 1
  assert_no_crash || return 1

  # Don't let the attachment example replace the seeded preview in the next pass.
  adb_shell input keyevent 4
  input_tag chat_composer_field ""
}

phase_s() {
  echo ""
  echo "${_C_CYA}########## Phase S: showcase screenshots ##########${_C_RST}"

  # A clean, fixed status bar (12:00, full signal, no notification icons) keeps
  # the frames legible and pixel-aligned between the light and dark passes.
  enter_status_bar_demo

  local rc=0
  _showcase_apply_theme "Ayu Light" no restart &&
    _showcase_capture_pass light &&
    _showcase_apply_theme "Ayu Dark" yes &&
    _showcase_capture_pass dark || rc=$?

  exit_status_bar_demo
  return "$rc"
}

# ==========================================================================
# Driver — phases toggled by env (default: all). E2E_PHASES="a c f" runs a subset;
# the public capture workflow uses E2E_PHASES="a s".
# ==========================================================================
main() {
  ensure_device
  echo "${_C_CYA}motd E2E run — pkg=${MOTD_PKG} device=${SERIAL}${_C_RST}"
  echo "${_C_CYA}bouncer=${MOTD_SOJU_HOST}:${MOTD_SOJU_PORT} nick=${MOTD_NICK} channel=${MOTD_TEST_CHANNEL}${_C_RST}"

  # Freeze animations so uiautomator can reach an idle state. Compose's blinking text cursor and
  # ripple/transition animations otherwise keep the window perpetually non-idle, and `uiautomator
  # dump` fails with "could not get idle state" (cascades through later phases). Only mutate the
  # device after all three original values are captured; the EXIT trap restores exact custom
  # values (or deletes an originally absent override) after success, failure, or interruption.
  if _capture_animation_scales; then
    adb_shell settings put global window_animation_scale 0 >/dev/null 2>&1 || true
    adb_shell settings put global transition_animation_scale 0 >/dev/null 2>&1 || true
    adb_shell settings put global animator_duration_scale 0 >/dev/null 2>&1 || true
  else
    note "could not capture animation scales; leaving device animation settings unchanged"
  fi

  # Phases run in order. Phase 'a' owns the expensive setup (install + onboard + connect) and
  # leaves durable device state (networks, joined channel). Every later phase begins from the
  # chat-list anchor via reset_to_chatlist, so a subset run — e.g. E2E_PHASES="c" — picks up
  # where a prior full run left off without repeating onboarding (rapid dev cycle).
  # J, V, and R depend on the connected state from A and must precede I, which clears app data.
  local phases="${E2E_PHASES:-a b c d e f g h j v r i}"
  local p phase_class phase_rc failures_before findings
  for p in $phases; do
    case "$p" in
      a|b|c|d|e|f|g|i|j|r|s|v) phase_class=required ;;
      h|k) phase_class=conditional ;;
      *) fail "unknown phase '$p'"; continue ;;
    esac
    note "phase $p classification: $phase_class"
    if [ "$p" != "a" ]; then
      if ! reset_to_chatlist; then
        if [ "$phase_class" = diagnostic ]; then
          _E2E_DIAGNOSTIC_FAILURES=$(( _E2E_DIAGNOSTIC_FAILURES + 1 ))
          note "phase '$p' unavailable: app is not at the chat list"
        elif [ "$phase_class" = conditional ]; then
          skip "phase '$p' requires chat state from phase A"
        else
          fail "phase '$p': app is not at the chat list (run E2E_PHASES=\"a\" first to set up state)"
        fi
        continue
      fi
    fi
    # Contain a hard early-abort to the current phase so later coverage still runs. Diagnostic
    # findings are reported separately and cannot erase or add to an earlier required failure.
    failures_before="$_E2E_FAILURES"
    phase_rc=0
    case "$p" in
      a) phase_a ;;
      b) phase_b ;;
      c) phase_c ;;
      d) phase_d ;;
      e) phase_e ;;
      f) phase_f ;;
      g) phase_g ;;
      h) phase_h ;;
      i) phase_i ;;
      j) phase_j ;;
      v) phase_v ;;
      k) phase_k ;;
      r) phase_r ;;
      s) phase_s ;;
      *) return 2 ;;
    esac || phase_rc=$?
    if [ "$phase_class" = diagnostic ]; then
      findings=$(( _E2E_FAILURES - failures_before ))
      [ "$phase_rc" -eq 0 ] || findings=$(( findings + 1 ))
      _E2E_DIAGNOSTIC_FAILURES=$(( _E2E_DIAGNOSTIC_FAILURES + findings ))
      _E2E_FAILURES="$failures_before"
      [ "$findings" -eq 0 ] || note "phase '$p' recorded $findings diagnostic finding(s)"
    elif [ "$phase_rc" -ne 0 ]; then
      fail "phase '$p' aborted early (see output above)"
    fi
  done
}

main "$@"
