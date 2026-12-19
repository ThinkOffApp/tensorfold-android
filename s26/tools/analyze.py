"""Lab 7. python3 analyze.py <profile.zip> > decisions.csv
Audit a single run. Print summaries to stderr, keeping different runs separate.
"""
import csv, io, json, re, statistics, struct, sys, zipfile, zlib
from pathlib import Path

BUDGETS = (1024,2048,768,1536,1536,768,2048,1024)
def require(ok, msg):
    if not ok: raise ValueError(msg)

def frames(data):
    buf = io.BytesIO(data)
    out = {}
    while head := buf.read(16):
        magic,n,k,crc = struct.unpack('>IIII',head)
        require(magic==0x4c464b36 and 0<k<=32768 and n not in out, f'bad frame {n}')
        raw = buf.read(k*2)
        require(len(raw)==k*2 and zlib.crc32(raw)==crc,f'bad CRC {n}')
        require(all((x&127)<41 for x in raw[1::2]),f'bad layer {n}')
        out[n] = k,sum(x>>7 for x in raw[1::2])
    return out

def fields(line):
    return {k:int(v) for k,v in re.findall(r'(\w+)=(-?\d+)(?= |$)',line)}

def parse(file):
    with zipfile.ZipFile(file) as z:
        def read(name):
            require(z.getinfo(name).file_size<=32*1024**2,name)
            return z.read(name)
        lines=read('lab.txt').decode().splitlines()
        require(lines[0].startswith('LF lab v7 '),'Expected a Lab 7 profile')
        print(lines[0],file=sys.stderr)
        trace=frames(read('experts.bin'))
        logs=[json.loads(t) for t in read('counters.jsonl').splitlines()]
        samples={(r['seq'],r['point']):r for r in logs if r['point'] in ('before','after')}
        alloc={}
        for t in read('prefill.txt').decode().splitlines():
            if ' LAB_ALLOC ' in t:
                d=fields(t)
                require(d['seq'] not in alloc,'duplicate allocation record')
                alloc[d['seq']]=d
    measured={}
    seen=set()
    for line in lines:
        if line.startswith(('FAIL','SKIP','STOPPED','TRACE_ERROR','Completed blocks','Failed checks','Profile:')):
            print(line,file=sys.stderr)
        if not line.startswith('seq=') or ' LAB ' not in line:continue
        d=fields(line)
        n=d['seq']
        require(n not in seen and trace[n]==(d['refs'],d['misses']) and d['refs']==d['hits']+d['misses'],f'references {n}')
        seen.add(n)
        block,i=d['block'],d['caseId']
        require(0<=block<8 and 0<=i<12 and d['pass']==7,'bad trial')
        mb=BUDGETS[block]
        require(d['requestedMiB']==alloc[n]['budgetMiB']==mb and d['slots']==alloc[n]['slots']==mb*1048576//983052, f'allocation {n}')
        t=d['thermalStart']
        cut={-1:17,0:18,1:16,2:14}.get(t)
        require(d['threshold']==cut and (d['hmx']>0)==(d['suffix']>=cut) and d['fallback']==0, f'route {n}')
        require(d['pf']==2 and d['decay']==98 and d['ahead']==d['hot']==d['plain']==d['lru']==0, f'policy {n}')
        if d['warmup']:continue
        require(d['reuse']==58 and d['savedChat']>0,'state lost')
        before,after=samples[n,'before'],samples[n,'after']
        probs=list(map(float,line.split(' LAB ')[1].split()[:3]))
        correct=probs.index(max(probs))==i%3 and float(line.split(' mass=')[1].split()[0])>=0.1
        stable=t==before.get('thermal',-1)==after.get('thermal',-1)
        row={k:d[k] for k in 'seq block caseId requestedMiB slots thermalStart threshold suffix hmx wall_ms loads refs hits misses chunk_us tail_us fence_us rpc_us'.split()}
        row.update(correct=correct,stable=stable,thermalEnd=after.get('thermal',-1),
            batteryDeciC=before.get('batteryDeciC'),availableKiB=after.get('MemAvailable'),swapKiB=after.get('VmSwap'))
        for key in ('read_bytes','major_faults','cpu_ms'):
            row[key]=after[key]-before[key] if key in before and key in after else None
        require((block,i) not in measured,'duplicate observation')
        measured[block,i]=row
    require(seen==trace.keys(),'incomplete frame coverage')
    return measured

def summarize(rows):
    def log(*args):print(*args,file=sys.stderr)
    median=statistics.median
    for mb in sorted(set(BUDGETS)):
        group=[v for v in rows.values() if v['requestedMiB']==mb]
        if not group:
            log(mb,'MiB missing')
            continue
        paired=[]
        for g in group:
            base=rows.get((0 if g['block']<4 else 7,g['caseId']))
            if base and g['stable'] and base['stable'] and all(base[k]==g[k] for k in ('thermalStart','hmx','suffix')):
                paired.append(g['wall_ms']-base['wall_ms'])
        reads=[v['read_bytes']/1048576 for v in group if v['read_bytes'] is not None]
        log(mb,'MiB',len(group),'/24','correct',sum(v['correct'] for v in group),
            'median ms',median(v['wall_ms'] for v in group),'median loads',median(v['loads'] for v in group),
            'median read MiB',round(median(reads),1) if reads else 'unknown',
            'matched pairs vs 1024',len(paired),'median delta ms',median(paired) if paired else 'unmatched')
    if len(rows)!=96:log('PARTIAL',len(rows),'/96 measured decisions')
if __name__=='__main__':
    rows=parse(Path(sys.argv[1]))
    summarize(rows)
    if rows:
        out=csv.DictWriter(sys.stdout,fieldnames=list(next(iter(rows.values()))))
        out.writeheader()
        out.writerows(rows.values())
