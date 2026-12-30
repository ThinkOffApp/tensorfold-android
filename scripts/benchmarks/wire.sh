#!/bin/sh
set -eu
umask 077
export PHONE_ALIAS="$1"
export PHONE_SCRIPT="$(dirname "$0")/phone-wire.py"
if [ -n "${2:-}" ]; then
    echo "Waiting for $2/exit before using the phone"
    while [ ! -f "$2/exit" ]; do sleep 5; done
fi
log=$(mktemp /tmp/phone-wire.XXXXXXXX)
echo "$log"
hermes --run-module timeit -r 1 -n 1 'import runpy,os;runpy.run_path(os.environ["PHONE_SCRIPT"])' >"$log" 2>&1 || echo "Request failed"
exec tail -f "$log"
