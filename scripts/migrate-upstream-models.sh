#!/system/bin/sh
# adb shell sh -s -- github [--copy|--move] < scripts/migrate-upstream-models.sh
# Also accepts "play". Preview by default. Run from the primary Android user.
set -eu

fail() { echo "Stopped: $*" >&2; exit 1; }

idle() {
    processes=$(ps -A -o NAME) || fail "Cannot check running apps"
    for package in "$source" "$target"; do
        if printf '%s\n' "$processes" | cut -d : -f 1 | grep -Fxq "$package"; then
            fail "Force stop $package before migrating"
        fi
    done
}

empty_dir() {
    local entry
    [ -d "$1" ] && [ -r "$1" ] && [ -x "$1" ] || return 1
    for entry in "$1"/* "$1"/.[!.]* "$1"/..?*; do
        if [ -e "$entry" ] || [ -L "$entry" ]; then return 1; fi
    done
    return 0
}

# Walk regular files only. Positional parameters keep paths with spaces intact.
transfer() {
    local item dest
    [ -r "$1" ] && [ -x "$1" ] || fail "Cannot read $1"
    if [ "$phase" = write ]; then mkdir -p "$2"; fi
    for item in "$1"/* "$1"/.[!.]* "$1"/..?*; do
        dest="$2/${item##*/}"
        [ ! -L "$item" ] && [ ! -L "$dest" ] || fail "Symbolic link at $item or $dest"
        [ -e "$item" ] || continue
        if [ -d "$item" ]; then
            transfer "$item" "$dest"
            if [ "$phase" = write ] && [ "$mode" = --move ]; then rmdir "$item"; fi
            continue
        fi
        [ -f "$item" ] && [ -r "$item" ] || fail "Cannot read regular file $item"
        [ "${item##*/}" != model-files.tsv ] || fail "Source already uses a shard map: $item"
        if [ "$phase" = preview ]; then continue; fi
        idle
        echo "$mode $item"
        if [ -e "$dest" ]; then
            [ -f "$dest" ] && cmp -s "$item" "$dest" || fail "Different staged file: $dest. Original retained."
        else
            tmp=$(mktemp "$to/.lf-transfer.XXXXXXXX")
            cp "$item" "$tmp" || fail "Copy failed. Check free space and rerun the same command."
            cmp -s "$item" "$tmp" || fail "Verification failed: $item. Original retained."
            mv -n "$tmp" "$dest"
            [ ! -e "$tmp" ] || fail "Destination changed during transfer"
            tmp=
        fi
        if [ "$mode" = --move ]; then
            run-as "$target" sh -c 'test -r "$1"' sh "$dest" || fail "Fork cannot read $dest"
            sync
            idle
            rm "$item"
        fi
    done
}

main() {
    case "${1:-}" in
        github) source=com.thinkoff.tensorfold ;;
        play) source=app.localfrontier.android ;;
        *) fail "Choose github or play, optionally followed by --copy or --move" ;;
    esac
    mode=${2:---preview}
    [ "$#" -le 2 ] || fail "Too many arguments"
    case "$mode" in --preview|--copy|--move) ;; *) fail "Unknown mode $mode" ;; esac
    target=com.thinkoff.tensorfold.lab
    [ "$(am get-current-user)" = 0 ] || fail "Use the primary Android profile"
    base=/sdcard/Android/data
    from="$base/$source/files"
    to="$base/$target/files"
    for dir in "$from" "$to"; do
        [ -d "$dir" ] && [ -r "$dir" ] && [ -x "$dir" ] || fail "Open the app first or check ADB access to $dir"
    done
    echo "$mode $from -> $to"
    # Only ModelSpec folders. Never copy app-private metadata or an existing managed store.
    models="model model-listed lfm3-1.7b minicpm5-2b minicpm5-15b inkling2-exl3"
    if [ "$mode" != --preview ]; then
        idle
        [ -w "$to" ] || fail "Cannot write $to"
        if [ "$mode" = --move ]; then
            run-as "$target" id >/dev/null || fail "Move requires the debuggable lab app"
        fi
    fi
    tmp=
    trap 'if [ -n "$tmp" ]; then rm -f "$tmp"; fi' EXIT
    trap 'exit 1' HUP INT TERM
    for phase in preview write; do
        for name in $models; do
            src="$from/$name"
            dst="$to/$name"
            stage="$to/.lf-import-$source-$name"
            [ ! -L "$src" ] && [ ! -L "$dst" ] && [ ! -L "$stage" ] || fail "Unexpected link for $name"
            [ -d "$src" ] || continue
            if empty_dir "$src" && [ ! -d "$stage" ]; then continue; fi
            if [ -e "$dst" ] && ! empty_dir "$dst"; then
                fail "Existing model at $dst. No merging or overwriting."
            fi
            if [ "$phase" = preview ]; then
                du -sk "$src"
                if [ -d "$stage" ]; then echo "Resume $stage"; fi
            fi
            transfer "$src" "$stage"
            if [ "$phase" = write ]; then
                idle
                if [ -d "$dst" ]; then rmdir "$dst"; fi
                mv -n "$stage" "$dst"
                [ ! -e "$stage" ] || fail "Could not publish $dst"
                echo "Installed $dst"
            fi
        done
        if [ "$mode" = --preview ]; then
            echo "Preview only (KiB). Force stop both apps before --copy or --move."
            return
        fi
    done
    echo "Open the fork and check installed models. Re-add any custom model list."
}

main "$@"
