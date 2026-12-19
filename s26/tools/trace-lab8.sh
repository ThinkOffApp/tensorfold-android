#!/usr/bin/env bash
# Run in Termux with adb paired. Keep the app in the foreground during capture.
set -euo pipefail
adb get-state >/dev/null
stamp=$(date +%Y%m%d-%H%M%S)
name=lf-lab8-$stamp.perfetto-trace
remote=/data/misc/perfetto-traces/$name
echo "Starting a 1200-second system trace. Switch to Lab and tap Cold · full matrix now."
adb shell -T perfetto --txt -c - -o "$remote" <<'CONFIG'
buffers { size_kb: 32768 fill_policy: RING_BUFFER }
buffers { size_kb: 4096 fill_policy: RING_BUFFER }
duration_ms: 1200000
write_into_file: true
file_write_period_ms: 2500
max_file_size_bytes: 1073741824
data_sources {
 config {
  name: "linux.ftrace"
  target_buffer: 0
  ftrace_config {
   ftrace_events: "sched/sched_switch"
   ftrace_events: "sched/sched_waking"
   ftrace_events: "power/cpu_frequency"
   ftrace_events: "power/cpu_idle"
   ftrace_events: "vmscan/mm_vmscan_direct_reclaim_begin"
   ftrace_events: "vmscan/mm_vmscan_direct_reclaim_end"
   ftrace_events: "lowmemorykiller/lowmemory_kill"
   atrace_apps: "com.thinkoff.tensorfold.lab"
   compact_sched { enabled: true }
  }
 }
}
data_sources {
 config {
  name: "linux.process_stats"
  target_buffer: 1
  process_stats_config { scan_all_processes_on_start: true proc_stats_poll_ms: 1000 }
 }
}
data_sources {
 config {
  name: "linux.sys_stats"
  target_buffer: 1
  sys_stats_config {
   meminfo_period_ms: 500
   meminfo_counters: MEMINFO_MEM_AVAILABLE
   meminfo_counters: MEMINFO_SWAP_FREE
   meminfo_counters: MEMINFO_CACHED
   vmstat_period_ms: 500
   vmstat_counters: VMSTAT_PGFAULT
   vmstat_counters: VMSTAT_PGMAJFAULT
   vmstat_counters: VMSTAT_PSWPIN
   vmstat_counters: VMSTAT_PSWPOUT
  }
 }
}
CONFIG
adb pull "$remote" "./$name"
test -s "$name"
printf 'Saved %s/%s\n' "$PWD" "$name"
echo "System traces can contain app and thread names. Review before sharing."
