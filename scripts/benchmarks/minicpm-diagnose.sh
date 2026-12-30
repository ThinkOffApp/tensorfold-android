#!/bin/sh
set -eu
umask 077
export PHONE_DIAG_DIR="$(mktemp -d /tmp/minicpm-diagnose.XXXXXXXX)"
export PHONE_SCRIPT="$(dirname "$0")/minicpm-diagnose.py"
printf 'Evidence %s\n' "$PHONE_DIAG_DIR"
hermes --run-module timeit -r 1 -n 1 'import runpy,os;runpy.run_path(os.environ["PHONE_SCRIPT"])' 2>&1 | tee "$PHONE_DIAG_DIR/run.log"
exec tail -f "$PHONE_DIAG_DIR/run.log"
