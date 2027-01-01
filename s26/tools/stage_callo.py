"""Stage the exact upstream Python sources, without a wheel, GGUF reader or llama-server."""
import os
from pathlib import Path
import shutil
import subprocess
import sys

PIN = '0089e7ac8fc62b4ec24f83db4ec53bed3c77d4c6'
target = Path(sys.argv[1]).resolve()
source = Path(os.environ.get('CALLO_SOURCE', target.parent / 'callosum')).resolve()
if not source.exists():
    subprocess.run(['git','clone','--no-checkout','https://github.com/peculiar-ragdoll/callosum.git',str(source)],check=True)
def git(*args):
    return subprocess.check_output(['git','-C',str(source),*args])
# Read committed blobs, never an edited checkout or local bytecode.
files = git('ls-tree','-r','--name-only',PIN,'src/callo').decode().splitlines()
if 'src/callo/engine.py' not in files:
    raise RuntimeError('missing upstream engine')
target.mkdir(parents=True,exist_ok=True)
if (target/'callo').exists():
    shutil.rmtree(target/'callo')
for name in files+['LICENSE','NOTICE']:
    dest = target/(name[4:] if name.startswith('src/') else 'callo/'+name)
    dest.parent.mkdir(exist_ok=True,parents=True)
    dest.write_bytes(git('show',PIN+':'+name))
print('Staged Callo',PIN,len(files),'files')
