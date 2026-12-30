#!/bin/sh
set -eu
umask 077
cd "$(dirname "$0")"
session=localfrontier-benchmark
task=adaptive-rejection-sampler
path=/home/green/qwen-official-bench/prepared/$task
case ${1:-start} in
start)
 dir=$(mktemp -d /tmp/lf-terminal.XXXXXXXX)
 echo "$dir"
 screen -S "$session" -X screen -t terminal /bin/sh "$PWD/next-terminal.sh" run "$dir"
 ;;
run)
 dir=$2
 echo "$dir"
 ssh miryam "cat $path/instruction.md" >"$dir/prompt.md"
 pygmentize -l markdown -f terminal256 -O style=monokai "$dir/prompt.md" || cat "$dir/prompt.md"
 python3 -u phone-terminal-bench.py --task "$task" --remote-task-path "$path" --key-file "${S26_KEY_FILE:-/tmp/qwen-benchmark-key}" --agent-timeout-multiplier 3 >"$dir/run.log" 2>&1 &
 pid=$!
 tail -f "$dir/run.log" &
 monitor=$!
 while kill -0 "$pid" 2>/dev/null; do
   id=$(grep -Eo '[0-9]{8}T[0-9]{6}Z-[a-f0-9]{8}' "$dir/run.log" | head -1)
   if [ -n "$id" ]; then
     screen -S "$session" -X screen -t harbor /bin/sh "$PWD/next-terminal.sh" watch "$id"
     break
   fi
   sleep 2
 done
 rc=0
 wait "$pid" || rc=$?
 echo "$rc" >"$dir/exit"
 sleep 2
 kill "$monitor"
 echo "Runner exit $rc"
 exec tail -n 0 -f "$dir/run.log" ;;
watch)
 python3 -u phone-bench-report.py "$2" --watch || echo 'Report stopped'
 exec ssh miryam "tail -n 15 -f qwen-official-bench/runs/$2/harbor.log" ;;
esac
