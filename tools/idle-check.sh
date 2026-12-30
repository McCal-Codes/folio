#!/usr/bin/env bash
# Checks that Folio draws (almost) nothing while Home sits still. A Home that keeps redrawing with nothing moving costs
# battery and heat, and it hides behind smooth-looking frames: an endless animation, a marquee that never rests, or a
# state written every frame by a layout listener. Each of those has shipped once; this catches the next one.
#
#   tools/idle-check.sh [-p com.mccal.folio.dev] [-s ADB_SERIAL] [-d SECONDS] [-b FRAMES] [-i]
#
#   -p  package to check (default com.mccal.folio.dev; use com.mccal.folio for the release app)
#   -s  adb serial, when more than one device is connected (claim it first: tools/device-claim.sh)
#   -d  how long Home sits still for each count, in seconds (default 10)
#   -b  most frames allowed in that time (default 20: a minute tick, the status rail and a late wallpaper fit easily;
#       a nonstop redraw draws 600 at 60 Hz)
#   -i  on a Fold lying closed, also count the inner screen, by telling Android the phone is open for the count
#
# It opens Folio's Home, waits for it to settle, resets Android's frame counter (`dumpsys gfxinfo <package> reset`)
# and reads how many frames Folio drew while nothing was touched. Two things change for the run and are put back
# when it ends, even if it fails: the battery is reported as unplugged (`dumpsys battery unplug`), so a charging phone
# doesn't show StandBy over Home, and with -i the fold state (`cmd device_state state 3`). It wakes the phone and,
# with no PIN, pattern or password set, swipes the lock screen away; with one, unlock the phone first. Nothing is
# installed, no screen is captured and no setting is saved. Use the `fast` build (PRF-2): a debug build draws
# differently.
#
# Exit code: 0 when every count is within the budget, 1 when one isn't or Home wasn't in front, 2 for bad usage.
set -u

package="com.mccal.folio.dev"; serial=""; seconds=10; budget=20; inner=0
while getopts "p:s:d:b:ih" opt; do
  case "$opt" in
    p) package="$OPTARG" ;;
    s) serial="$OPTARG" ;;
    d) seconds="$OPTARG" ;;
    b) budget="$OPTARG" ;;
    i) inner=1 ;;
    h|*) sed -n '2,/^set -u/p' "$0" | grep '^#' | sed 's/^# \{0,1\}//'; exit 2 ;;
  esac
done
for n in "$seconds" "$budget"; do
  case "$n" in ''|*[!0-9]*) echo "-d and -b need whole numbers." >&2; exit 2 ;; esac
done

command -v adb >/dev/null || { echo "adb is not on your PATH." >&2; exit 1; }
adb_() { if [ -n "$serial" ]; then adb -s "$serial" "$@"; else adb "$@"; fi; }
sh_() { adb_ shell "$@" < /dev/null | tr -d '\r'; }

adb_ get-state >/dev/null 2>&1 || { echo "No phone found over adb (check the cable, USB debugging, and -s)." >&2; exit 1; }
home="$(sh_ cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME "$package" | tail -1)"
case "$home" in */*) ;; *) echo "$package has no Home screen installed (is it installed?)." >&2; exit 1 ;; esac

put_back() { sh_ dumpsys battery reset >/dev/null; [ "$inner" = 1 ] && sh_ cmd device_state state reset >/dev/null; }
trap put_back EXIT
sh_ dumpsys battery unplug >/dev/null

failed=0
count() { # $1: the screen's name
  sh_ input keyevent KEYCODE_WAKEUP >/dev/null
  sh_ wm dismiss-keyguard >/dev/null 2>&1 # a lock with no PIN, pattern or password; with one, unlock the phone first
  sleep 1
  sh_ am start -W -n "$home" >/dev/null
  sleep 4 # the wallpaper, widgets and clock arrive on their own coroutines, and opening animations end
  # A Fold has a focus line per screen, so any of them showing this package counts (" pkg/": not a longer id).
  if ! sh_ dumpsys window | grep mCurrentFocus | grep -qF " $package/"; then
    echo "$1: Home was not in front (a lock screen, a dialog or another app?). Nothing counted."; failed=1; return
  fi
  sh_ dumpsys gfxinfo "$package" reset >/dev/null
  sleep "$seconds"
  frames="$(sh_ dumpsys gfxinfo "$package" | awk -F': *' '/Total frames rendered/{print $2; exit}')"
  frames="${frames:-0}"
  if [ "$frames" -le "$budget" ]; then
    echo "$1: $frames frames in ${seconds} s with Home still (budget $budget): ok"
  else
    echo "$1: $frames frames in ${seconds} s with Home still (budget $budget): TOO MANY. Something redraws with nothing moving;"
    echo "    find it with COMPOSE_TRACE (docs/dev-mode.md)."
    failed=1
  fi
}

count "this screen"
if [ "$inner" = 1 ]; then
  sh_ cmd device_state state 3 >/dev/null
  sleep 2
  count "inner screen"
fi
exit "$failed"
