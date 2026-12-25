"""Lab 9. python3 analyze.py <profile.zip> > decisions.csv
Audit a single run. Print summaries to stderr, keeping different runs separate.
"""
import csv, io, json, re, statistics, struct, sys, zipfile, zlib
from pathlib import Path

BUDGETS = (1024,2048,1536,2048,2048,1536,2048,1024)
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
        require(lines[0].startswith('LF lab v9 '),'Expected a Lab 9 profile')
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
    warm=set()
    passed=set()
    active=None
    for line in lines:
        if line.startswith('CACHE block='):active=fields(line)['block']
        if line=='PASS' and active is not None:passed.add(active)
        if line.startswith(('PASS','FAIL','SKIP','STOPPED')):active=None
        if line.startswith(('FAIL','SKIP','STOPPED','TRACE_ERROR','Completed blocks','Failed checks','Profile:')):
            print(line,file=sys.stderr)
        if not line.startswith('seq=') or ' LAB ' not in line:continue
        d=fields(line)
        n=d['seq']
        require(n not in seen and trace[n]==(d['refs'],d['misses']) and d['refs']==d['hits']+d['misses'],f'references {n}')
        seen.add(n)
        block,i=d['block'],d['caseId']
        require(0<=block<8 and 0<=i<8 and d['pass']==9,'bad trial')
        require(d['suffix']==(16,14,14,10,9,9,18,38)[i],f'unexpected tokenization {n}')
        mb=BUDGETS[block]
        require(d['requestedMiB']==alloc[n]['budgetMiB']==mb and d['slots']==alloc[n]['slots']==mb*1048576//983052, f'allocation {n}')
        t=d['thermalStart']
        cut={-1:17,0:18,1:16,2:14}.get(t)
        slot=d['requestedVariant']
        if i==7 and slot in (4,5):cut=240
        require(d['threshold']==cut and (d['hmx']>0)==(d['suffix']>=cut) and d['fallback']==0, f'route {n}')
        require(d['pf']==2 and d['decay']==98 and d['ahead']==d['hot']==d['plain']==d['lru']==0, f'policy {n}')
        v=d['variant']
        j=d['order']
        require(v==(6 if i==7 and slot==7 else slot) and 0<=slot<8 and d['gpuForced']==int(not d['hmx']),f'variant or dispatch {n}')
        if d['warmup']:
            require(v==0 and -3<=j<0 and i==j+3 and (block,i) not in warm,'bad warmup')
            warm.add((block,i))
            continue
        k=j if block<4 else 63-j
        schedule=(0,1,7,2,6,3,5,4)
        require(0<=j<64 and i==k//8 and slot==(schedule[k%8]+i+2*min(block,7-block))%8,f'schedule {n}')
        require(all((block,p) in warm for p in range(3)), 'missing preparation')
        exercised=(d['direct']==v&1 and d['pad']==(v&d['suffix']&1)
            and (d['merged']>0)==bool(v&2) and (d['overlap']>0)==bool(v&4)
            and d['depth']==d['replay']==0)
        require(d['reuse']==58 and d['savedChat']>0,'state lost')
        before,after=samples[n,'before'],samples[n,'after']
        probs=list(map(float,line.split(' LAB ')[1].split()[:3]))
        mass=float(line.split(' mass=')[1].split()[0])
        require(abs(sum(probs)-1)<1e-5 and min(probs)>=0 and 0<=mass<=1.00001,'invalid scores')
        correct=probs.index(max(probs))==(0,1,2,0,1,2,1,2)[i] and mass>=0.1
        stable=t>=0 and t==before.get('thermal',-1)==after.get('thermal',-1)
        row={k:d[k] for k in 'seq block caseId order requestedVariant variant direct pad merged overlap asyncLoads replay depth top requestedMiB slots thermalStart threshold suffix hmx wall_ms loads refs hits misses native_us suffix_us chunk_us tail_us fence_us rpc_us'.split()}
        row.update(p0=probs[0],p1=probs[1],p2=probs[2],mass=mass,exercised=exercised,correct=correct,stable=stable,thermalEnd=after.get('thermal',-1),
            batteryDeciC=before.get('batteryDeciC'),availableKiB=after.get('MemAvailable'),swapKiB=after.get('VmSwap'))
        for key in ('read_bytes','major_faults','cpu_ms'):
            row[key]=after[key]-before[key] if key in before and key in after else None
        require((block,i,slot) not in measured,'duplicate observation')
        measured[block,i,slot]=row
    require(seen==trace.keys(),'incomplete frame coverage')
    for (block,i,slot),row in measured.items():
        base=measured.get((block,i,0))
        dp=max(abs(row[p]-base[p]) for p in ('p0','p1','p2')) if base else None
        dm=abs(row['mass']-base['mass']) if base else None
        row.update(probDelta=dp,massDelta=dm,blockPassed=block in passed,
            valid=bool(base and block in passed and row['correct'] and row['exercised'] and
                base['exercised'] and base['correct'] and row['top']==base['top'] and dp<=.01 and dm<=.01))
    for (block,i,slot),row in measured.items():
        gpu=measured.get((block,i,4)) if i==7 and slot==5 else None
        row['gpuPairMassDelta']=abs(row['mass']-gpu['mass']) if gpu else None
    return measured

def matched(a,b):
    return (a and b and a['valid'] and b['valid'] and a['stable'] and b['stable']
        and all(a[k]==b[k] for k in ('thermalStart','hmx','suffix','caseId')))

def summarize(rows):
    def log(*args):print(*args,file=sys.stderr)
    def fmt(values):
        return f'{statistics.median(values):+.1f} ms (n={len(values)})' if values else 'unmatched'
    for mb in sorted(set(BUDGETS)):
        for v in range(8):
            group=[r for r in rows.values() if r['requestedMiB']==mb and r['requestedVariant']==v]
            if not group:
                log(mb,'MiB',v,'missing')
                continue
            variant=[];cache=[]
            for r in group:
                b,i=r['block'],r['caseId']
                for ref,values in [((b,i,0),variant),((0 if b<4 else 7,i,v),cache)]:
                    base=rows.get(ref)
                    if matched(r,base):values.append(r['wall_ms']-base['wall_ms'])
            log(mb,'MiB',v,'usable',sum(r['valid'] for r in group),'/'+str(8*BUDGETS.count(mb)),
                'vs baseline',fmt(variant),'vs 1024',fmt(cache))
    if len(rows)!=512:log('PARTIAL',len(rows),'/512 measured decisions')
    if not all(r['valid'] for r in rows.values()):log('INVALID observations excluded from comparisons')
if __name__=='__main__':
    rows=parse(Path(sys.argv[1]))
    summarize(rows)
    if rows:
        out=csv.DictWriter(sys.stdout,fieldnames=list(next(iter(rows.values()))))
        out.writeheader()
        out.writerows(rows.values())
