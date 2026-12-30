#!/usr/bin/env python3
"""Summarize saved Harbor trial results without loading full trajectories."""
import argparse
import shlex
import subprocess
import sys

p=argparse.ArgumentParser(description=__doc__)
p.add_argument('run_directory', help='Absolute path to a remote harness run')
p.add_argument('--host', default='miryam')
p.add_argument('--traceback', action='store_true', help='Include full exception traceback')
a=p.parse_args()
if not a.run_directory.startswith('/'):
    p.error('run_directory must be an absolute path')
script='''import json, pathlib, sys
root=pathlib.Path(sys.argv[1]); show_traceback=sys.argv[2]=='1'
print("run:",root)
exitfile=root/"exit"
print("harbor exit (process only, not trial success):",exitfile.read_text().strip() if exitfile.exists() else "not recorded (possibly running)")
found=0
for path in sorted((root/"jobs").glob("*/*/result.json")):
 try:
  data=json.loads(path.read_text()); found+=1
  error=data.get("exception_info")
  if error and not show_traceback:
   error={k:error.get(k) for k in ("exception_type","exception_message")}
  print(json.dumps({"task":data.get("task_name"),"trial":data.get("trial_name"),"agent":data.get("config",{}).get("agent",{}).get("name"),"model":data.get("config",{}).get("agent",{}).get("model_name"),"verifier_result":data.get("verifier_result"),"exception_info":error,"result":str(path)},ensure_ascii=False))
 except (OSError,ValueError) as e:
  print("Unreadable result:",path, str(e))
if not found: print("No completed trial results found; inspect harbor.log and trial logs.")
'''
cmd=['ssh','-o','BatchMode=yes',a.host,'python3 -c '+shlex.quote(script)+' '+shlex.quote(a.run_directory)+' '+('1' if a.traceback else '0')]
sys.exit(subprocess.run(cmd).returncode)
