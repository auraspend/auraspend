#!/usr/bin/env bash
# Run the Maestro suite against a device.
#
#   tools/run_maestro.sh                 # the whole suite
#   tools/run_maestro.sh 01 02           # only the flows whose names start 01, 02
#   tools/run_maestro.sh --tag smoke     # only the flows tagged smoke
#   tools/run_maestro.sh --no-seed       # skip the demo data (the aggregate
#                                       #   screens will have nothing to show)
#
# The suite is plain Maestro YAML in .maestro/ — `maestro test .maestro` runs
# it directly. This script exists because the suite needs *state* that Maestro
# cannot create for itself:
#
#   1. a clean install, so the onboarding flow starts from nothing;
#   2. the app's locale set to en-IN, because the rupee and the lakh-crore
#      grouping are the app's home territory and the assertions are written in
#      them (the emulator's own locale is usually en-US, which would give
#      dollars and Western grouping). The locale is set **after** the
#      onboarding flow, because that flow clears app state — and clearing app
#      state clears the per-app locale with it;
#   3. the demo data seeded, because Home, Plan and Insights are aggregate
#      screens and there is nothing to assert on an empty ledger;
#   4. the demo data seeded *again* at the end, because the delete-all-data
#      flow is destructive and the suite should be re-runnable.
#
# It never touches com.awbuilds.auraspend (the prod package), which is the
# one with real data on it.
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

PKG=com.awbuilds.auraspend.dev
TEST_PKG=com.awbuilds.auraspend.dev.test
SEEDER_CLASS=com.awbuilds.auraspend.DemoDataSeeder
LOCALE=en-IN

DEVICE="${MAESTRO_DEVICE:-}"
SELECT=()
TAGS=()
DO_SEED=1

while [[ $# -gt 0 ]]; do
  case "$1" in
    --tag) TAGS+=("$2"); shift 2 ;;
    --device) DEVICE="$2"; shift 2 ;;
    --no-seed) DO_SEED=0; shift ;;
    *) SELECT+=("$1"); shift ;;
  esac
done

# ── Preflight ──────────────────────────────────────────────────────────────
command -v adb >/dev/null || { echo "adb not on PATH"; exit 1; }
command -v maestro >/dev/null || {
  echo "maestro not on PATH — it installs to ~/.maestro/bin, so:"
  echo "  export PATH=\"\$HOME/.maestro/bin:\$PATH\""
  exit 1
}

if [[ -z "$DEVICE" ]]; then
  # Prefer an emulator, and never pick a physical device by accident: the suite
  # clears app data, and the owner's phone is attached to this machine with
  # their real ledger on it. A physical device has to be named explicitly.
  # adb devices has exactly two columns — $1 is the serial, $2 the state.
  DEVICE="$(adb devices | awk 'NR>1 && $2=="device" && $1 ~ /emulator-/ {print $1}' | head -1)"
  if [[ -z "$DEVICE" ]]; then
    # Retry once: the emulator can answer adb before it finishes settling.
    sleep 2
    DEVICE="$(adb devices | awk 'NR>1 && $2=="device" && $1 ~ /emulator-/ {print $1}' | head -1)"
  fi
  if [[ -z "$DEVICE" ]]; then
    echo "no emulator attached."
    echo "The suite clears app data, so it only runs on an emulator unless you"
    echo "name a device explicitly:  tools/run_maestro.sh --device <serial>"
    exit 1
  fi
fi
export ANDROID_SERIAL="$DEVICE"

echo "==> device: $DEVICE"
adb -s "$DEVICE" get-state >/dev/null || { echo "device $DEVICE is not ready"; exit 1; }

# The seeding build below leaves the emulator idle for minutes at a time.
# Without this the display times out mid-suite, and the next flow meets the
# lock screen or the quick-settings shade — taps then fail against
# com.android.systemui instead of the app. The emulator is "plugged in", so
# stayon keeps it awake for the whole run; dismiss/collapse clean up
# anything a previous step already pulled down.
adb -s "$DEVICE" shell svc power stayon true >/dev/null

# Three-button navigation, not gestures. Every horizontal drag the suite
# makes ends near the bottom edge — Maestro's own `direction: DOWN`
# scrolls swipe to 10% from the bottom — and on a gesture-nav emulator
# the system occasionally reads one of those as the home gesture: the
# focus timeline showed the app going focused → null → launcher at t22s
# with no crash, mid-scroll. Buttons make an edge-ward swipe inert.
adb -s "$DEVICE" shell cmd overlay enable com.android.internal.systemui.navbar.threebutton >/dev/null 2>&1 || true
adb -s "$DEVICE" shell settings put secure navigation_mode 0 >/dev/null 2>&1 || true

# Close anything the system has pulled down: quick settings, system
# dialogs, keyguard. `cmd statusbar collapse` on its own can leave the
# shade up (other test harnesses hit this too), so CLOSE_SYSTEM_DIALOGS
# goes with it, and a beat is allowed for the animation to finish.
clean_system_ui() {
  adb -s "$DEVICE" shell cmd statusbar collapse >/dev/null 2>&1 || true
  adb -s "$DEVICE" shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null 2>&1 || true
  adb -s "$DEVICE" shell wm dismiss-keyguard >/dev/null 2>&1 || true
  sleep 1
}
clean_system_ui

# A physical device is allowed, but only when it was named — and only the dev
# package is ever touched, never com.awbuilds.auraspend.
if [[ "$DEVICE" != emulator-* && "$DEVICE" != *emulator* ]]; then
  echo "    (physical device — only the $PKG package is touched)"
fi

# ── Recovery: Maestro's own driver and session ──────────────────────────────
# Two failure modes cost a lot of time here, and both look like "the app is
# broken" when they are not:
#
#   * Maestro installs its own driver and server apps on the device. If they
#     are missing, every run fails with "Device <id> was requested, but it is
#     not connected" — which reads like the device is gone. They ship inside
#     maestro-client.jar, so they are reinstalled from there.
#   * A stale session in ~/.maestro/sessions keeps a dead device server, and
#     every later run fails with "Device server died" while reporting
#     nothing. Dropping the session makes Maestro start a fresh one.
if ! adb -s "$DEVICE" shell pm list packages 2>/dev/null | grep -q "^package:dev.mobile.maestro$"; then
  echo "==> reinstalling Maestro's driver and server"
  DRIVER_DIR="$(mktemp -d)"
  ( cd "$DRIVER_DIR" && unzip -o -q "$HOME/.maestro/lib/maestro-client.jar" maestro-app.apk maestro-server.apk )
  adb -s "$DEVICE" install -r "$DRIVER_DIR/maestro-app.apk" >/dev/null
  adb -s "$DEVICE" install -r "$DRIVER_DIR/maestro-server.apk" >/dev/null
  rm -rf "$DRIVER_DIR"
fi
if [[ -f "$HOME/.maestro/sessions" ]]; then
  grep -v "$DEVICE" "$HOME/.maestro/sessions" > "$HOME/.maestro/sessions.tmp" \
    && mv "$HOME/.maestro/sessions.tmp" "$HOME/.maestro/sessions"
fi

# Every maestro invocation replays through this file. The suite loop
# reassigns it per flow; the pre-suite invocations (onboarding) share one.
FLOW_LOG="$(mktemp)"

run_maestro() {
  local -a args=(test)
  [[ -n "$DEVICE" ]] && args+=(--device "$DEVICE")
  for t in "${TAGS[@]+"${TAGS[@]}"}"; do args+=(--include-tags "$t"); done
  # Redirect rather than pipe: with a pipe, Maestro's own log4j appender
  # dies with "Stream Closed" mid-flow and takes the run with it. The file
  # is replayed to the job log afterwards, and a failure can quote the
  # command trace from it.
  maestro "${args[@]}" "$@" > "$FLOW_LOG" 2>&1
  local rc=$?
  cat "$FLOW_LOG"
  return "$rc"
}

# ── 1. A clean install ─────────────────────────────────────────────────────
echo "==> clearing app data"
adb -s "$DEVICE" shell pm clear "$PKG" >/dev/null

# The runtime permissions the app asks for. The flows still handle the system
# dialog if it appears, but granting them keeps the suite from depending on
# which prompt the ROM shows first.
for perm in android.permission.READ_SMS android.permission.POST_NOTIFICATIONS; do
  adb -s "$DEVICE" shell pm grant "$PKG" "$perm" >/dev/null 2>&1 || true
done

# ── 2. Onboarding ──────────────────────────────────────────────────────────
# It clears its own state, so it goes first and alone.
echo "==> onboarding"
if ! run_maestro .maestro/flows/00-onboarding.yaml; then
  echo "ONBOARDING FAILED"; exit 1
fi

# ── 3. The locale, then the demo data ──────────────────────────────────────
# After the onboarding, because that flow clears app state — and clearing app
# state clears the per-app locale with it.
echo "==> setting the app locale to $LOCALE"
adb -s "$DEVICE" shell cmd locale set-app-locales "$PKG" --locales "$LOCALE" >/dev/null
echo "    locale: $(adb -s "$DEVICE" shell cmd locale get-app-locales "$PKG" | tr -d '\r')"

if [[ $DO_SEED -eq 1 ]]; then
  # The seeder writes into the app's real database through an instrumentation
  # test, so the data survives and the app can be driven normally.
  echo "==> seeding demo data"
  # -PciTestAbis: the suite's emulator may be x86_64 while the shipped APKs
  # are arm-only, and installing an arm-only rebuild over the emulator's
  # working copy fails INSTALL_FAILED_NO_MATCHING_ABIS. The property keeps
  # this rebuild installable everywhere the suite can run; it is a debug
  # build either way.
  ./gradlew :app:assembleDevDebug :app:assembleDevDebugAndroidTest -PciTestAbis --console=plain -q || {
    echo "could not build the instrumentation APK"; exit 1; }
  adb -s "$DEVICE" install -r app/build/outputs/apk/dev/debug/app-dev-debug.apk >/dev/null
  adb -s "$DEVICE" install -r app/build/outputs/apk/androidTest/dev/debug/app-dev-debug-androidTest.apk >/dev/null
  RESULT="$(adb -s "$DEVICE" shell am instrument -w -r \
    -e class "$SEEDER_CLASS" -e seedDemoData true \
    "$TEST_PKG/androidx.test.runner.AndroidJUnitRunner" 2>&1)"
  if ! grep -q "OK (1 test)" <<<"$RESULT"; then
    echo "seeding FAILED:"; sed 's/^/    /' <<<"$RESULT"; exit 1
  fi
  echo "    seeded"
  adb -s "$DEVICE" shell am force-stop "$PKG"
  # Re-assert after the long build: something may still have pulled the
  # shade down while the suite was not looking.
  adb -s "$DEVICE" shell svc power stayon true >/dev/null
  clean_system_ui
fi

# ── 4. The suite ───────────────────────────────────────────────────────────
FLOWS=()
if [[ ${#SELECT[@]} -gt 0 ]]; then
  for s in "${SELECT[@]}"; do FLOWS+=(".maestro/flows/${s}*.yaml"); done
else
  FLOWS=(".maestro/flows/0[1-9]*.yaml" ".maestro/flows/1[0-2]*.yaml" ".maestro/flows/13*.yaml")
fi

# Prove the app actually comes up before any flow is blamed for what it
# cannot see: start it through the launcher intent, read the focused
# window, and — if the focus is not the app — annotate the crash log
# instead of leaving every flow to fail mysteriously against the launcher
# or the shade.
echo "==> verifying the app reaches the foreground"
LAUNCH_INTENT="$(adb -s "$DEVICE" shell cmd package resolve-activity --brief "$PKG" 2>/dev/null | tail -1 | tr -d '\r')"
adb -s "$DEVICE" shell am start -n "$LAUNCH_INTENT" >/dev/null 2>&1 || true
sleep 3
FOCUS="$(adb -s "$DEVICE" shell dumpsys window 2>/dev/null | grep 'mCurrentFocus' | head -1 | cut -c1-200)"
case "$FOCUS" in
  *"$PKG"*)
    # App up. One more truth the flows lean on: the seeded hero. Every
    # flow's first Home assert is AVAILABLE — and the dashboard earns it
    # only after the cold start derives the database key and the first
    # aggregates land, which on the CI box can take longer than any fixed
    # sleep. Poll for it; report the visible texts only when it never
    # comes (annotations are capped per level).
    hero=""
    for _ in $(seq 1 15); do
      adb -s "$DEVICE" shell uiautomator dump /sdcard/hierarchy.xml >/dev/null 2>&1
      hero="$(adb -s "$DEVICE" shell cat /sdcard/hierarchy.xml 2>/dev/null \
        | grep -oE '(text|content-desc)="[^"]+"' | grep -v '=""' \
        | sort -u | head -24 | tr '\n' ' ' | cut -c1-600)"
      case "$hero" in
        *AVAILABLE*) break ;;
      esac
      sleep 2
    done
    case "$hero" in
      *AVAILABLE*) : ;;
      *) echo "HIERARCHY[suite] HERO MISSING after ~30s (seed?): ${hero:-none}" ;;
    esac
    ;;
  *)
    echo "HIERARCHY[suite] APP NOT IN FOREGROUND: ${FOCUS:-unknown}"
    adb -s "$DEVICE" logcat -d 2>/dev/null | grep -E 'FATAL EXCEPTION|Process:.*has died' | tail -6 | tr '\n' '|' \
      | sed 's/^/HIERARCHY[suite] crashes: /'
    ;;
esac

echo "==> running the suite"
FAILED=0
PASSED=()
for pattern in "${FLOWS[@]}"; do
  for f in $pattern; do
    [[ -f "$f" ]] || continue
    name="$(basename "$f" .yaml)"
    printf '\n--- %s ---\n' "$name"
    # Every flow starts from a clean system UI: something during the run
    # (a swipe that starts too high, a system prompt) can leave the shade
    # down, and one flow's leak would fail every flow after it.
    clean_system_ui
    # Then bring the app up ourselves and wait for it: Maestro's launchApp
    # restarts the app without waiting for the launch to complete, and its
    # very next tap can match the launcher's own "Home" while the app is
    # still cold-starting — the flow then runs its whole life against the
    # launcher. `am start -W` blocks until the activity is resumed, so by
    # the time the flow starts there is no window to fall into.
    adb -s "$DEVICE" shell am force-stop "$PKG" >/dev/null 2>&1
    adb -s "$DEVICE" shell am start -W -n "$LAUNCH_INTENT" >/dev/null 2>&1 || true
    sleep 1
    pre_focus="$(adb -s "$DEVICE" shell dumpsys window 2>/dev/null | grep 'mCurrentFocus' | head -1 | cut -c1-200)"
    # Watch focus at 1 Hz while the flow runs. A flow can start with the
    # app up and end on the launcher with no crash; without the timeline
    # there is no way to tell whether the app left at second two (before
    # the first tap) or at second forty (mid-scroll).
    FOCUS_LOG="$(mktemp)"
    FLOW_LOG="$(mktemp)"
    # 2 s, not 1: the poller must not become the load that slows the
    # cold start it is watching.
    ( for i in $(seq 1 200); do
        adb -s "$DEVICE" shell dumpsys window 2>/dev/null | grep 'mCurrentFocus' | head -1 | cut -c1-110 | sed "s/^ *mCurrentFocus=Window{[^ ]* [^ ]* //; s/^/$((i*2)) /"
        sleep 2
      done ) > "$FOCUS_LOG" 2>/dev/null &
    POLL_PID=$!
    if run_maestro "$f"; then
      PASSED+=("$name")
      kill "$POLL_PID" 2>/dev/null
      wait "$POLL_PID" 2>/dev/null
      rm -f "$FOCUS_LOG" "$FLOW_LOG"
    else
      FAILED=1
      kill "$POLL_PID" 2>/dev/null
      wait "$POLL_PID" 2>/dev/null
      # Annotations are capped per level, so a failed flow gets a fixed
      # budget of three lines: what it started as, what it ended as, and
      # one diagnosis. Everything more only pushes the next flow's
      # evidence past the cap.
      focus="$(adb -s "$DEVICE" shell dumpsys window 2>/dev/null | grep 'mCurrentFocus' | head -1 | cut -c1-200)"
      echo "HIERARCHY[$name] pre-focus: ${pre_focus:-unknown}"
      echo "HIERARCHY[$name] focus: ${focus:-unknown}"
      # One line of transitions only: first second of each distinct
      # focus window. A single-state timeline prints nothing.
      timeline="$(awk '{t=$1; $1=""; sub(/^ /,""); if ($0!=prev) {printf "t%ss=%.90s; ", t, $0; prev=$0; n++}} END {if (n>=1) printf "\n"}' "$FOCUS_LOG")"
      [[ -n "$timeline" ]] && echo "HIERARCHY[$name] focus-timeline: $timeline"
      # Maestro's last commands, one merged line: the exact step that was
      # running when the focus changed.
      cmds="$(grep -vE '^\s*$' "$FLOW_LOG" | tail -14 | sed 's/^[[:space:]]*//' | tr '\n' '|' | cut -c1-1500)"
      [[ -n "$cmds" ]] && echo "HIERARCHY[$name] last-commands: $cmds"
      rm -f "$FOCUS_LOG" "$FLOW_LOG"
      case "$focus" in
        *"$PKG"*)
          # Ended inside the app: the screen, as distinct visible texts.
          texts="$(adb -s "$DEVICE" shell uiautomator dump /sdcard/hierarchy.xml >/dev/null 2>&1 \
            && adb -s "$DEVICE" shell cat /sdcard/hierarchy.xml 2>/dev/null \
            | grep -oE '(text|content-desc)="[^"]+"' | grep -v '=""' \
            | sort -u | head -20 | tr '\n' ' ' | cut -c1-280)"
          echo "HIERARCHY[$name] visible: ${texts:-none}"
          ;;
        *)
          # Ended outside the app: what is resumed now, and one merged
          # line of crash evidence (or the admission there is none).
          resumed="$(adb -s "$DEVICE" shell dumpsys activity activities 2>/dev/null | grep -E 'topResumedActivity|mResumedActivity' | head -1 | cut -c1-160)"
          # The app's own last words: its pid's log stream at any level.
          # A silent exit to the launcher has no FATAL line for the crash
          # grep, but AuraLog and the framework still wrote something.
          pid="$(adb -s "$DEVICE" shell pidof "$PKG" 2>/dev/null | tr -d '\r' | awk '{print $1}')"
          if [[ -n "$pid" ]]; then
            applog="$(adb -s "$DEVICE" shell logcat -d --pid="$pid" 2>/dev/null | grep -vE '^(-----|========)' | tail -8 | tr '\n' '|' | cut -c1-700)"
          else
            applog="process gone"
          fi
          echo "HIERARCHY[$name] outside app; resumed: ${resumed:-unknown}; applog: ${applog:-empty}"
          ;;
      esac
    fi
  done
done

# ── 5. Put the data back ───────────────────────────────────────────────────
# The delete-all-data flow wipes it, and the suite must be re-runnable.
if [[ $DO_SEED -eq 1 ]]; then
  echo
  echo "==> re-seeding demo data"
  adb -s "$DEVICE" shell am instrument -w -r \
    -e class "$SEEDER_CLASS" -e seedDemoData true \
    "$TEST_PKG/androidx.test.runner.AndroidJUnitRunner" >/dev/null 2>&1
  adb -s "$DEVICE" shell am force-stop "$PKG"
fi

echo
if [[ $FAILED -ne 0 ]]; then
  echo "SUITE FAILED — see ~/.maestro/tests for the artifacts."
  exit 1
fi
echo "SUITE PASSED — ${#PASSED[@]} flows"
