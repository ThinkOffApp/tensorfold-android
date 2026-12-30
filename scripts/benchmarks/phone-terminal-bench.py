#!/usr/bin/env python3
"""Run one official Terminal-Bench task on a remote Harbor host using a phone API."""
import argparse
import datetime
import json
import os
import pathlib
import shlex
import signal
import subprocess
import sys
import time
import urllib.request
import uuid


def ssh(host, command, **kwargs):
    return subprocess.run(['ssh', '-o', 'BatchMode=yes', '-o', 'ConnectTimeout=10', host, command], check=True, **kwargs)


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('--host', default='miryam')
    p.add_argument('--dataset', default='terminal-bench@2.0')
    p.add_argument('--task', required=True, help='Exact task name within the dataset')
    p.add_argument('--remote-task-path', help='Absolute path to a prepared task on the Harbor host')
    p.add_argument('--agent', choices=['oracle', 'terminus-2'], default='terminus-2')
    p.add_argument('--model', default='openai/qwen4-coder')
    p.add_argument('--key-file', help='File containing the phone API key; required for model runs')
    p.add_argument('--local-port', type=int, default=18765, help='Existing ADB-forwarded API port')
    p.add_argument('--remote-port', type=int, default=18766, help='Loopback port for the SSH reverse tunnel')
    p.add_argument('--harbor', default='$HOME/qwen-benchmark-venv/bin/harbor', help='Remote Harbor path; $HOME is expanded')
    p.add_argument('--remote-root', default='$HOME/qwen-official-bench/runs', help='Remote evidence directory; $HOME is expanded')
    args = p.parse_args()
    if args.agent != 'oracle' and not args.key_file:
        p.error('--key-file is required for a model run')
    if args.remote_task_path and not args.remote_task_path.startswith('/'):
        p.error('--remote-task-path must be an absolute path')
    if any(not 1 <= port <= 65535 for port in (args.local_port, args.remote_port)):
        p.error('ports must be between 1 and 65535')
    if args.agent != 'oracle':
        key = pathlib.Path(args.key_file).read_text().strip()
        if not key or '\n' in key:
            p.error('key file must contain a single nonempty key')
        req = urllib.request.Request(f'http://127.0.0.1:{args.local_port}/v1/models', headers={'Authorization': 'Bearer '+key})
        with urllib.request.urlopen(req, timeout=10) as response:
            if response.status != 200:
                raise RuntimeError('phone API did not return HTTP 200')
    else:
        key = None
    run_id = datetime.datetime.now(datetime.timezone.utc).strftime('%Y%m%dT%H%M%SZ')+'-'+uuid.uuid4().hex[:8]
    def expand_remote(value):
        if value.startswith('$HOME/'):
            return '"$HOME"/'+shlex.quote(value[6:])
        return shlex.quote(value)
    root = expand_remote(args.remote_root)
    harbor = expand_remote(args.harbor)
    run_dir = root+'/'+shlex.quote(run_id)
    remote_key = None
    tunnel = None
    try:
        ssh(args.host, f'umask 077; mkdir -p {run_dir}')
        metadata = {'dataset': args.dataset, 'task': args.task, 'remote_task_path': args.remote_task_path,
                    'agent': args.agent, 'model': args.model if key is not None else None}
        ssh(args.host, f'cat > {run_dir}/run-metadata.json', input=json.dumps(metadata, indent=2).encode())
        if key is not None:
            remote_key = run_dir+'/api-key'
            ssh(args.host, f'umask 077; cat > {remote_key}', input=key.encode())
            tunnel = subprocess.Popen(['ssh','-N','-o','BatchMode=yes','-o','ExitOnForwardFailure=yes',
                '-R', f'127.0.0.1:{args.remote_port}:127.0.0.1:{args.local_port}', args.host],
                stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.PIPE)
            time.sleep(2)
            if tunnel.poll() is not None:
                raise RuntimeError('SSH tunnel failed: '+tunnel.stderr.read().decode(errors='replace').strip())
        cmd = [args.dataset, args.task, args.agent, args.model, str(args.remote_port), args.remote_task_path or '']
        a = ' '.join(shlex.quote(x) for x in cmd)
        script = f'''set -u
run_dir={run_dir}
harbor={harbor}
dataset=$1; task=$2; agent=$3; model=$4; port=$5; task_path=$6
if [ -n "$task_path" ]; then set -- -p "$task_path"; else set -- -d "$dataset" -i "$task"; fi
if [ "$agent" = terminus-2 ]; then
  export OPENAI_API_KEY="$(cat "$run_dir/api-key")"
  "$harbor" run "$@" -a "$agent" -m "$model" --ak "api_base=http://127.0.0.1:$port/v1" -e podman -n 1 --jobs-dir "$run_dir/jobs" > "$run_dir/harbor.log" 2>&1
else
  "$harbor" run "$@" -a oracle -e podman -n 1 --jobs-dir "$run_dir/jobs" > "$run_dir/harbor.log" 2>&1
fi
rc=$?
printf '%s\\n' "$rc" > "$run_dir/exit"
exit "$rc"
'''
        source = f' (prepared task: {args.remote_task_path})' if args.remote_task_path else ''
        print(f'Running {args.dataset} / {args.task}{source} with {args.agent}; evidence: {args.host}:{args.remote_root}/{run_id}', flush=True)
        proc = subprocess.run(['ssh','-o','BatchMode=yes',args.host, 'sh -s -- '+a], input=script.encode())
        print(f'Harbor exit: {proc.returncode}; inspect {args.host}:{args.remote_root}/{run_id}/jobs and harbor.log', flush=True)
        return proc.returncode
    finally:
        if tunnel is not None:
            tunnel.terminate()
            try: tunnel.wait(timeout=5)
            except subprocess.TimeoutExpired: tunnel.kill(); tunnel.wait()
        if remote_key is not None:
            subprocess.run(['ssh','-o','BatchMode=yes',args.host, f'rm -f {remote_key}'], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


def interrupted(_signum, _frame):
    raise KeyboardInterrupt


if __name__ == '__main__':
    signal.signal(signal.SIGTERM, interrupted)
    try:
        sys.exit(main())
    except KeyboardInterrupt:
        print('Benchmark interrupted; inspect the remote run directory for partial results.', file=sys.stderr)
        sys.exit(130)
    except (OSError, ValueError, subprocess.CalledProcessError) as exc:
        print(f'Benchmark setup failed: {exc}', file=sys.stderr)
        sys.exit(1)
