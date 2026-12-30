#!/bin/sh
set -eu
umask 077
cd "$(dirname "$0")"
session=localfrontier-benchmark
export ANDROID_SERIAL="${ANDROID_SERIAL:-192.168.4.26:42153}"
case ${1:-start} in
start)
 if screen -S "$session" -Q windows >/dev/null 2>&1; then echo "Already active. Use screen -x $session"; exit 1; fi
 adb forward tcp:18765 tcp:8765
 export TMPDIR="$(mktemp -d /tmp/localfrontier.XXXXXXXX)"
 echo "$TMPDIR"
 cat >"$TMPDIR/screenrc" <<RC
startup_message off
hardstatus alwayslastline "%{= kG} LocalFrontier %{-} %w %= %c"
screen -t harness /bin/sh "$PWD/sprint.sh" run
screen -t engine /bin/sh "$PWD/sprint.sh" engine
screen -t phone /bin/sh "$PWD/sprint.sh" phone
screen -t results /bin/sh "$PWD/sprint.sh" results
select 0
RC
 exec screen -DmS "$session" -c "$TMPDIR/screenrc"
 ;;
run)
 echo "Evidence in $TMPDIR"
 set +e
 python3 -u phone-humaneval.py --key-file "${S26_KEY_FILE:-/tmp/qwen-benchmark-key}" --dataset "${HUMANEVAL_DATA:-/tmp/emmanuel-humaneval.jsonl.gz}" >"$TMPDIR/harness.log" 2>&1 &
 worker=$!
 tail -f "$TMPDIR/harness.log" &
 monitor=$!
 wait "$worker"
 status=$?
 echo "$status" >"$TMPDIR/exit"
 sleep 2
 kill "$monitor"
 echo "Harness exit $status"
 exec tail -n 0 -f "$TMPDIR/harness.log"
 ;;
results)
 while true; do
   clear
   date
   echo "$TMPDIR"
   for file in "$TMPDIR"/phone-*/results.jsonl; do
     if test -f "$file"; then cat "$file"; fi
   done
   if test -f "$TMPDIR/exit"; then echo "Harness exit $(cat "$TMPDIR/exit")"; else echo "In progress"; fi
   sleep 5
 done ;;
engine) exec adb logcat -T 1 -v time TFConnect:I TensorFold:I Vulkan:I '*:S' ;;
phone) while true; do clear; date; adb shell 'dumpsys battery | grep -E "level|temperature|status"; top -b -n 1 | head -16'; sleep 5; done ;;
esac
