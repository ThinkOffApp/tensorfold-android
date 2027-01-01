#!/bin/sh
# Run on the Harbor host against a previously fetched Terminal-Bench 2.0 task.
set -eu
if [ "$#" -ne 2 ]; then
  echo "usage: $0 ORIGINAL_TASK_DIR NEW_TASK_DIR" >&2
  exit 2
fi
source_dir=$1
target_dir=$2
if [ ! -f "$source_dir/task.toml" ] || [ ! -f "$source_dir/instruction.md" ] || [ ! -d "$source_dir/tests" ]; then
  echo "source must be a complete adaptive-rejection-sampler task directory" >&2
  exit 1
fi
if [ -e "$target_dir" ]; then
  echo "destination already exists: $target_dir" >&2
  exit 1
fi
build_dir=$(mktemp -d "${TMPDIR:-/tmp}/phone-ars-image.XXXXXX")
trap 'rm -rf "$build_dir"' EXIT HUP INT TERM
cat > "$build_dir/Dockerfile" <<'EOF'
FROM docker.io/alexgshaw/adaptive-rejection-sampler:20251031
RUN apt-get update && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends tmux asciinema && rm -rf /var/lib/apt/lists/*
EOF
podman build -t localhost/qwen-tbench-ars:with-terminal-tools "$build_dir"
mkdir -p "$(dirname "$target_dir")"
cp -R "$source_dir" "$target_dir"
python3 - "$target_dir/task.toml" <<'PY'
from pathlib import Path
import sys
p=Path(sys.argv[1]); text=p.read_text()
old='alexgshaw/adaptive-rejection-sampler:20251031'
if text.count(old) != 1:
    raise SystemExit('unexpected upstream image; task copy left intact for inspection')
p.write_text(text.replace(old,'localhost/qwen-tbench-ars:with-terminal-tools'))
PY
printf 'Prepared task: %s\n' "$target_dir"
printf 'Only the image reference changed; original task instructions and verifier were copied.\n'
