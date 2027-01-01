# Source from a UAT script after setting ROOT, serial and artifact_dir.
# Keep the panel awake and dim only for this run. Restore the exact prior user settings on every exit path.
old_brightness_mode=$(adb -s "$serial" shell settings get system screen_brightness_mode | tr -d '\r')
old_brightness=$(adb -s "$serial" shell settings get system screen_brightness | tr -d '\r')
for saved in "$old_brightness_mode" "$old_brightness"; do
    case "$saved" in ''|*[!0-9]*) echo "Cannot save display settings" >&2; exit 2 ;; esac
done
restore_failed=0
display_restored=0
restore_display() {
    [ "$display_restored" -eq 0 ] || return 0
    display_restored=1
    adb -s "$serial" shell settings put system screen_brightness "$old_brightness" || restore_failed=1
    adb -s "$serial" shell settings put system screen_brightness_mode "$old_brightness_mode" || restore_failed=1
    restored_brightness=$(adb -s "$serial" shell settings get system screen_brightness | tr -d '\r')
    restored_mode=$(adb -s "$serial" shell settings get system screen_brightness_mode | tr -d '\r')
    # Some displays immediately replace the saved slider position on switching back to auto.
    if [ "$old_brightness_mode" = 1 ] && [ "$restored_mode" = 1 ] && [ "$restored_brightness" != "$old_brightness" ]; then
        adb -s "$serial" shell settings put system screen_brightness "$old_brightness" || restore_failed=1
        restored_brightness=$(adb -s "$serial" shell settings get system screen_brightness | tr -d '\r')
    fi
    if [ "$restored_brightness" = "$old_brightness" ] && [ "$restored_mode" = "$old_brightness_mode" ]; then
        echo "Display restored: mode=$restored_mode brightness=$restored_brightness"
    else
        echo "Display restore mismatch: expected $old_brightness_mode/$old_brightness, got $restored_mode/$restored_brightness" >&2
        restore_failed=1
    fi
}
guard_dir=$(mktemp -d "$artifact_dir/display.XXXXXX")
python3 "$ROOT/scripts/uat-display.py" "$serial" "$guard_dir/stop" >"$guard_dir/activity.log" 2>&1 &
guard_pid=$!
finish_display() {
    touch "$guard_dir/stop"
    if ! wait "$guard_pid"; then
        echo "Screen check failed. See $guard_dir/activity.log" >&2
        restore_failed=1
    fi
    restore_display
}
trap finish_display EXIT
trap 'exit 130' HUP INT TERM
adb -s "$serial" shell settings put system screen_brightness_mode 0
adb -s "$serial" shell settings put system screen_brightness 1
echo "Display test mode: manual brightness=1 keep-awake=true; saved mode=$old_brightness_mode brightness=$old_brightness"
