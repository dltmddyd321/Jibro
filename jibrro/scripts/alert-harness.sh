#!/usr/bin/env bash
# Destination alert harness: unit tests + on-device scenarios for every alert stage.
#
#   scripts/alert-harness.sh            # all scenarios
#   scripts/alert-harness.sh stations   # one scenario: stations | distance | snooze | lockscreen | speaker
#                                       #   | skipped | silent | earphones
#   (speaker and earphones really ring the alarm sound for a few seconds; silent takes ~2.5 min)
#
# Needs a connected, unlocked phone. Artifacts (logs, notification dumps, screenshots) go to
# app/build/alert-harness/<timestamp>/.
set -uo pipefail

cd "$(dirname "$0")/.."
PKG=com.windrr.jibrro
ADB="${ADB:-$(command -v adb || echo "$HOME/Library/Android/sdk/platform-tools/adb")}"
OUT="app/build/alert-harness/$(date +%Y%m%d-%H%M%S)"
mkdir -p "$OUT"
SCENARIOS=("${@:-stations distance snooze lockscreen speaker skipped silent earphones}")
read -r -a SCENARIOS <<< "${SCENARIOS[*]}"
RESULTS=()
FAILED=0

pass() { RESULTS+=("PASS  $1"); echo "  ✓ $1"; }
fail() { RESULTS+=("FAIL  $1"); echo "  ✗ $1"; FAILED=1; }
check() { # check <description> <file> <extended-regex>
  if grep -Eq "$3" "$2"; then pass "$1"; else fail "$1"; fi
}
record() { # record <notification-id> <dumpsys-file>: that notification's block from `dumpsys notification`
  awk -v id="id=$1 " '
    /NotificationRecord\(/ { inside = index($0, "pkg='"$PKG"'") && index($0, id) }
    inside { print }
  ' "$2"
}
check_flag() { # check_flag <description> <notification-id> <dumpsys-file> <bit> <name>
  # The notification's own flags are on its Notification(...) line, as hex or (newer Android) names.
  local flags
  flags=$(record "$2" "$3" | grep -Eo 'Notification\(channel=.* flags=[^ ]+' | head -1 | sed 's/.* flags=//')
  if [[ "$flags" == 0x* ]] && (( flags & $4 )); then pass "$1"
  elif [[ "$flags" =~ (^|\|)$5(\||$) ]]; then pass "$1"
  else fail "$1 (flags=${flags:-none})"; fi
}
check_record() { # check_record <description> <notification-id> <dumpsys-file> <extended-regex>
  if record "$2" "$3" | grep -Eq "$4"; then pass "$1"; else fail "$1"; fi
}
alertlog() { "$ADB" logcat -d -s JibroAlert:I JibroHarness:I 2>/dev/null; }
wait_log() { # wait_log <regex> <timeout-seconds>
  local deadline=$((SECONDS + $2))
  while (( SECONDS < deadline )); do
    alertlog | grep -Eq "$1" && return 0
    sleep 1
  done
  return 1
}
start() { # start <scenario> [extra am args...]
  "$ADB" shell am force-stop "$PKG"
  "$ADB" logcat -c
  "$ADB" shell am start -n "$PKG/.debug.AlertHarnessActivity" --es scenario "$1" \
    --es station 모란 --es line 8호선 --ei from 5 --ei stepMs 1500 --ei holdMs 8000 "${@:2}" >/dev/null
}

echo "== 1. Unit tests (policy, station counting, texts)"
if ./gradlew -q :app:testDebugUnitTest --tests '*destination*' >"$OUT/unit-tests.log" 2>&1; then
  pass "unit tests"
else
  fail "unit tests (see $OUT/unit-tests.log)"
fi

echo "== 2. Install debug build and grant permissions"
"$ADB" get-state >/dev/null 2>&1 || { echo "No device connected."; exit 2; }
./gradlew -q :app:installDebug >"$OUT/install.log" 2>&1 || { fail "install"; printf '%s\n' "${RESULTS[@]}"; exit 1; }
for permission in ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION POST_NOTIFICATIONS; do
  "$ADB" shell pm grant "$PKG" "android.permission.$permission" 2>/dev/null
done
"$ADB" shell appops set "$PKG" USE_FULL_SCREEN_INTENT allow 2>/dev/null
"$ADB" shell input keyevent KEYCODE_WAKEUP
API=$("$ADB" shell getprop ro.build.version.sdk | tr -d '\r')
if "$ADB" shell dumpsys appwidget | grep -q 'DestinationAlertWidgetReceiver'; then
  pass "destination widget is registered with the launcher"
else
  fail "destination widget is registered with the launcher"
fi
pass "installed on $("$ADB" shell getprop ro.product.model | tr -d '\r') / API $("$ADB" shell getprop ro.build.version.sdk | tr -d '\r')"

for scenario in "${SCENARIOS[@]}"; do
  echo "== Scenario: $scenario"
  dir="$OUT/$scenario"; mkdir -p "$dir"
  case "$scenario" in
    stations|lockscreen)
      start stations
      if [[ "$scenario" == lockscreen ]]; then
        wait_log 'stage=PREPARE' 40 && "$ADB" shell input keyevent KEYCODE_SLEEP
      fi
      if wait_log 'alarm stage=NEXT_STOP' 60; then
        sleep 2
        "$ADB" shell dumpsys notification --noredact >"$dir/notifications-next-stop.txt"
        "$ADB" shell dumpsys activity activities >"$dir/activities-next-stop.txt"
        "$ADB" exec-out screencap -p >"$dir/next-stop.png"
      fi
      wait_log 'trip finished' 60
      alertlog >"$dir/log.txt"
      check "3 stations before → heads-up" "$dir/log.txt" 'stage=HEADS_UP .*stationsAway=3'
      check "2 stations before → prepare" "$dir/log.txt" 'stage=PREPARE .*stationsAway=2'
      check "1 station before → alarm" "$dir/log.txt" 'stage=NEXT_STOP .*stationsAway=1'
      check "arrived → auto stop" "$dir/log.txt" 'stage=ARRIVED'
      check "trip finished and destination cleared" "$dir/log.txt" 'trip finished'
      check "alarm uses an alarm channel" "$dir/log.txt" 'alarm stage=NEXT_STOP channel=destination_alarm_(loud|earphones)'
      check_flag "alarm notification repeats (FLAG_INSISTENT)" 1003 "$dir/notifications-next-stop.txt" 0x4 INSISTENT
      check_record "alarm notification has a full-screen intent" 1003 "$dir/notifications-next-stop.txt" 'fullscreenIntent=PendingIntent'
      check_record "alarm channel is an alarm channel" 1003 "$dir/notifications-next-stop.txt" 'channel=destination_alarm_'
      check_record "tracking notification shows trip progress" 1 "$dir/notifications-next-stop.txt" 'ProgressStyle|android\.progressMax=[1-9]'
      check_record "tracking notification requests a Live Update" 1 "$dir/notifications-next-stop.txt" 'requestPromotedOngoing'
      if (( API >= 37 )); then
        check_flag "Android promoted it to a Live Update" 1 "$dir/notifications-next-stop.txt" 0x40000 PROMOTED_ONGOING
      else
        RESULTS+=("SKIP  Live Update promotion (needs Android 16 QPR2+, device API $API)")
      fi
      if [[ "$scenario" == lockscreen ]]; then
        check "alarm screen opened over the lock screen" "$dir/activities-next-stop.txt" 'DestinationAlarmActivity'
        "$ADB" shell input keyevent KEYCODE_WAKEUP
      fi
      ;;
    distance)
      start distance
      wait_log 'trip finished' 60
      alertlog >"$dir/log.txt"
      check "no station data → distance fallback" "$dir/log.txt" 'fix distance=[0-9]+ stationsAway=null'
      check "2km → heads-up" "$dir/log.txt" 'stage=HEADS_UP .*stationsAway=null'
      check "500m → alarm" "$dir/log.txt" 'stage=NEXT_STOP .*stationsAway=null'
      check "arrived → auto stop" "$dir/log.txt" 'stage=ARRIVED'
      ;;
    snooze)
      start snooze
      if wait_log 'alarm stage=ARRIVED' 90; then
        sleep 2
        "$ADB" shell dumpsys notification --noredact >"$dir/notifications-arrived.txt"
        "$ADB" exec-out screencap -p >"$dir/arrived.png"
      fi
      wait_log 'trip finished' 60
      alertlog >"$dir/log.txt"
      check "snooze silences the next-stop alarm" "$dir/log.txt" 'alarm silenced stage=NEXT_STOP snooze=true'
      check "arrival rings the alarm again" "$dir/log.txt" 'alarm stage=ARRIVED'
      check "dismissing the arrival alarm ends the trip" "$dir/log.txt" 'trip finished'
      ;;
    speaker)
      start speaker --ei holdMs 4000
      if wait_log 'alarm stage=NEXT_STOP' 60; then
        sleep 1
        "$ADB" shell dumpsys notification --noredact >"$dir/notifications-next-stop.txt"
      fi
      wait_log 'trip finished' 60
      alertlog >"$dir/log.txt"
      check "no earphones → loud alarm channel" "$dir/log.txt" 'alarm stage=NEXT_STOP channel=destination_alarm_loud'
      check_record "loud alarm plays on the alarm stream" 1003 "$dir/notifications-next-stop.txt" 'usage=USAGE_ALARM'
      check_flag "loud alarm repeats (FLAG_INSISTENT)" 1003 "$dir/notifications-next-stop.txt" 0x4 INSISTENT
      check "no announcement without earphones" "$dir/log.txt" 'announcement stage=NEXT_STOP earphones=false'
      check "trip finished and destination cleared" "$dir/log.txt" 'trip finished'
      ;;
    skipped)
      start skipped
      wait_log 'alarm stage=ARRIVED' 40
      wait_log 'trip finished' 60
      alertlog >"$dir/log.txt"
      check "3 stations before → heads-up" "$dir/log.txt" 'stage=HEADS_UP .*stationsAway=3'
      if grep -Eq 'stage=NEXT_STOP' "$dir/log.txt"; then fail "next stop really was skipped"; else pass "next stop really was skipped"; fi
      check "skipped next-stop alarm → arrival rings the alarm" "$dir/log.txt" 'alarm stage=ARRIVED channel=destination_alarm_'
      check "dismissing the arrival alarm ends the trip" "$dir/log.txt" 'trip finished'
      ;;
    silent)
      start silent --ei holdMs 3000
      wait_log 'backup alarm observed|no backup alarm' 260
      wait_log 'trip finished' 30
      "$ADB" shell dumpsys notification --noredact >"$dir/notifications.txt"
      alertlog >"$dir/log.txt"
      check "2 stations before → prepare" "$dir/log.txt" 'stage=PREPARE .*stationsAway=2'
      check "location quiet is noticed" "$dir/log.txt" 'location quiet for [0-9]+s'
      check "backup alarm rings without location" "$dir/log.txt" 'backup alarm after [0-9]+s without location'
      check "backup alarm uses an alarm channel" "$dir/log.txt" 'alarm stage=NEXT_STOP channel=destination_alarm_'
      check "trip finished and destination cleared" "$dir/log.txt" 'trip finished'
      ;;
    earphones)
      start earphones --ei holdMs 52000
      wait_log 'alarm escalated to loud|trip finished' 120
      wait_log 'trip finished' 60
      alertlog >"$dir/log.txt"
      check "earphones → quiet alarm first" "$dir/log.txt" 'alarm stage=NEXT_STOP channel=destination_alarm_earphones'
      check "announcement repeats while unanswered" "$dir/log.txt" 'announcement stage=null'
      check "unanswered quiet alarm escalates to loud" "$dir/log.txt" 'alarm escalated to loud after [0-9]+s'
      check "trip finished and destination cleared" "$dir/log.txt" 'trip finished'
      ;;
    *) fail "unknown scenario $scenario" ;;
  esac
  "$ADB" logcat -d -s JibroAlert:I JibroHarness:I | grep -E 'announcement' | tail -3 | sed 's/^/  · /'
done

echo
echo "== Summary ($OUT)"
printf '%s\n' "${RESULTS[@]}" | tee "$OUT/summary.txt"
exit $FAILED
