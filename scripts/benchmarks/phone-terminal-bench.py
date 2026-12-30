#!/usr/bin/env python3
"""Run one official Terminal-Bench task on a remote Harbor host using a phone API."""
import argparse
import datetime
import json
import os
import shlex
import signal
import subprocess
import sys
import time
import uuid

from phone_api import phone_request, read_key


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
    p.add_argument('--skip-warmup', action='store_true', help='Skip Miryam Harbor and Podman preflight')
    p.add_argument('--agent-timeout-multiplier', type=float, default=1.0)
    p.add_argument('--reasoning-effort', choices=['off', 'low', 'high', 'xhigh', 'default'], default='low')
    args = p.parse_args()
    if args.agent != 'oracle' and not args.key_file:
        p.error('--key-file is required for a model run')
    if args.remote_task_path and not args.remote_task_path.startswith('/'):
        p.error('--remote-task-path must be an absolute path')
    if any(not 1 <= port <= 65535 for port in (args.local_port, args.remote_port)):
        p.error('ports must be between 1 and 65535')
    if args.agent != 'oracle':
        key = read_key(args.key_file)
        models = phone_request(args.local_port, key).get('data', [])
        requested_id = args.model.split('/', 1)[-1]
        advertised = next((model for model in models if model.get('id') == requested_id), None)
        if advertised is None:
            p.error(f'phone API did not advertise {requested_id}')
        model_info = {'max_input_tokens': advertised['max_input_tokens'],
                      'max_output_tokens': advertised['max_output_tokens'],
                      'max_tokens': advertised['context_length'],
                      'input_cost_per_token': 0, 'output_cost_per_token': 0}
        print('Phone model limits:', model_info, flush=True)
    else:
        key = None
        model_info = None
    run_id = datetime.datetime.now(datetime.timezone.utc).strftime('%Y%m%dT%H%M%SZ')+'-'+uuid.uuid4().hex[:8]
    def expand_remote(value):
        if value.startswith('$HOME/'):
            return '"$HOME"/'+shlex.quote(value[6:])
        return shlex.quote(value)
    root = expand_remote(args.remote_root)
    harbor = expand_remote(args.harbor)
    run_dir = root+'/'+shlex.quote(run_id)
    ssh(args.host, f'umask 077; mkdir -p {run_dir}')
    if not args.skip_warmup:
        print('Warming Miryam Harbor and Podman before the benchmark', flush=True)
        warmup = f'''set -eu
harbor={harbor}
run_dir={run_dir}
"$harbor" --version
start=$(date +%s)
set +e
if ! podman compose ls >/dev/null 2>&1; then systemctl --user start podman.socket || exit 1; fi
timeout 30 podman info > "$run_dir/podman-info.stdout" 2> "$run_dir/podman-info.stderr"
rc=$?
set -e
end=$(date +%s)
printf 'exit=%s elapsed_seconds=%s\\n' "$rc" "$((end-start))" | tee "$run_dir/podman-info.status"
if [ "$rc" -ne 0 ]; then cat "$run_dir/podman-info.stderr" >&2; exit "$rc"; fi
podman run --rm --pull=never --network=none docker.io/library/python:3.12-slim python -c 'print("Podman container warm-up passed")'
'''
        subprocess.run(['ssh','-o','BatchMode=yes',args.host,'sh -s'], input=warmup.encode(), check=True)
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
        model_info_json = json.dumps(model_info, separators=(',', ':')) if model_info else ''
        a = ' '.join(shlex.quote(x) for x in cmd)
        script = f'''set -u
run_dir={run_dir}
harbor={harbor}
dataset=$1; task=$2; agent=$3; model=$4; port=$5; task_path=$6; model_info=$7; timeout_multiplier=$8; reasoning_effort=$9
if [ -n "$task_path" ]; then set -- -p "$task_path"; else set -- -d "$dataset" -i "$task"; fi
if [ "$agent" = terminus-2 ]; then
  export OPENAI_API_KEY="$(cat "$run_dir/api-key")"
  if [ "$reasoning_effort" != default ]; then set -- "$@" --ak "reasoning_effort=$reasoning_effort"; fi
  "$harbor" run "$@" -a "$agent" -m "$model" --agent-timeout-multiplier "$timeout_multiplier" --ak "api_base=http://127.0.0.1:$port/v1" --ak "model_info=$model_info" -e podman -n 1 --jobs-dir "$run_dir/jobs" > "$run_dir/harbor.log" 2>&1
else
  "$harbor" run "$@" -a oracle -e podman -n 1 --jobs-dir "$run_dir/jobs" > "$run_dir/harbor.log" 2>&1
fi
rc=$?
printf '%s\\n' "$rc" > "$run_dir/exit"
exit "$rc"
'''
        source = f' (prepared task: {args.remote_task_path})' if args.remote_task_path else ''
        print(f'Running {args.dataset} / {args.task}{source} with {args.agent}; evidence: {args.host}:{args.remote_root}/{run_id}', flush=True)
        proc = subprocess.run(['ssh','-o','BatchMode=yes',args.host, 'sh -s -- '+a+' '+shlex.quote(model_info_json)+' '+str(args.agent_timeout_multiplier)+' '+shlex.quote(args.reasoning_effort)], input=script.encode())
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
