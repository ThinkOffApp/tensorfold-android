"""Analyze one Lab 10 archive. CSV to stdout. Human report to stderr. Standard library."""
import csv, itertools, json, math, re, statistics as st, sys, zipfile
from pathlib import Path
from analyze import frames,fields,require

LENGTH=[16,14,14,10,9,9,18,38,9,17,13,23,21,21,15,17]
EXPECTED=[0,1,2,0,1,2,1,2,0,0,0,1,1,1,2,2]
SCHEDULE={}
for line in (Path(__file__).resolve().parents[1]/'host/schedule10.txt').read_text().splitlines():
    b,credit,flip,order=line.split(' ',3)
    SCHEDULE[int(b)]=int(credit),int(flip),json.loads(order)

def log(*a):print(*a,file=sys.stderr)

def exact(delta):
    """Two-sided, paired randomization test on the sum of block differences."""
    if not delta:return None
    require(len(delta)<=18,'too many randomization units')
    obs=abs(sum(delta))
    return sum(abs(sum(a*b for a,b in zip(signs,delta)))>=obs-1e-8
               for signs in itertools.product((-1,1),repeat=len(delta)))/(2**len(delta))

def stats(a):
    return (f'n={len(a)} p50={st.median(a):.1f} p95={sorted(a)[math.ceil(.95*len(a))-1]} ms'
            if a else 'not measured')

def parse(file):
    with zipfile.ZipFile(file) as z:
        def read(name):
            require(z.getinfo(name).file_size<=32*1024**2,name)
            return z.read(name)
        lines=read('lab.txt').decode().splitlines()
        require(lines[0].startswith('LF lab v10 '),'expected Lab 10')
        log(lines[0])
        trace=frames(read('experts.bin'))
        counters=[json.loads(line) for line in read('counters.jsonl').splitlines()]
        samples={(x['seq'],x['point']):x for x in counters}
        alloc={};layers={}
        for line in read('prefill.txt').decode().splitlines():
            if ' LAB_ALLOC ' in line:
                a=fields(line)
                require(a['seq'] not in alloc,'duplicate allocation')
                alloc[a['seq']]=a
            if ' LAB_LAYER ' in line:
                a=dict(re.findall(r'(\w+)=(\S+)',line))
                k=int(a['layer']),int(a['lane'])
                data=layers.setdefault(int(a['seq']),{})
                require(k not in data,'duplicate probe')
                data[k]=a
    passed={fields(l)['block'] for l in lines if l.startswith('VALIDATED block=')}
    seen=set();rows={};diag={};warm=set()
    for line in lines:
        if line.startswith(('FAIL','SKIP','ABORT','Completed blocks','Structural failures','MCP_LIVE','RELOAD','RELEASE','Profile:','TRACE_ERROR')):
            log(line)
        if not line.startswith('seq=') or ' LAB ' not in line:continue
        x=fields(line)
        n,b,i,a,pr,v,mb=[x[k] for k in ('seq','block','caseId','arm','probe','variant','requestedMiB')]
        require(n not in seen and trace[n]==(x['refs'],x['misses']) and x['refs']==x['hits']+x['misses'],f'trace {n}')
        seen.add(n)
        require(x['pass']==10 and b in SCHEDULE and 0<=i<16 and x['suffix']==LENGTH[i],f'case {n}')
        require(mb in (1024,1536,2048,2304) and (b>=16)==(mb==2304) and alloc[n]['budgetMiB']==mb
                and x['slots']==alloc[n]['slots']==(mb<<20)//983052,f'cache {n}')
        credit,flip,order=SCHEDULE[b]
        require(credit==x['uniqueCredit']==x['requestedCredit'] and x['decay']==98 and x['pf']==2
                and x['ahead']==x['hot']==x['plain']==x['lru']==0,f'policy {n}')
        t=x['thermalStart']
        cut=240 if pr>=2 else {-1:17,0:18,1:16,2:14}.get(t)
        require(cut==x['threshold'] and (x['hmx']>0)==(LENGTH[i]>=cut) and x['gpuForced']==int(LENGTH[i]<cut)
                and x['fallback']==0 and v==x['requestedVariant'],f'route {n}')
        if x['warmup']:
            require(x['round']==-1 and i in (0,8,7) and v==0,'unexpected warmup')
            warm.add((b,i))
            continue
        require(x['reuse']==(58 if i<8 else 75) and x['savedChat']>0,f'prefix {n}')
        mass=float(line.split(' mass=')[1].split()[0])
        p=list(map(float,line.split(' LAB ')[1].split()[:3]))
        require(abs(sum(p)-1)<1e-5 and min(p)>=0 and 0<=mass<=1.00001,'invalid probabilities')
        if pr>=0:
            require(i==7 and pr<4 and v==pr%2 and (b,pr) not in diag,'probe slot')
            diag[b,pr]=mass,layers.get(n,{})
            continue
        pos=x['position']
        require(x['round'] in (0,1) and 0<=pos<16 and order[pos]==i and a==((pos&1)^x['round']^flip)
                and (b,i//8*8) in warm and (b,i,a) not in rows and v==(0 if not a else 7 if LENGTH[i]<=18 else 6),f'schedule {n}')
        used=(x['direct']==v&1 and x['pad']==(v&LENGTH[i]&1) and (x['merged']>0)==bool(v&2)
              and (x['overlap']>0)==bool(v&4) and x['depth']==x['replay']==0)
        r={k:x[k] for k in 'seq block caseId round position arm variant uniqueCredit requestedMiB thermalStart hmx suffix wall_ms native_us tail_us chunk_us fence_us rpc_us refs hits misses loads top depth'.split()}
        before,after=samples.get((n,'before'),{}),samples.get((n,'after'),{})
        r.update(task='sentiment' if i<8 else 'routing',expected=EXPECTED[i],winner=p.index(max(p)),
                 p0=p[0],p1=p[1],p2=p[2],mass=mass,exercised=used,validated=b in passed,
                 stable=t>=0 and t==before.get('thermal')==after.get('thermal'),
                 batteryDeciC=before.get('batteryDeciC'),freeKiB=after.get('MemAvailable'),swapKiB=after.get('VmSwap'))
        for k in ('read_bytes','major_faults','cpu_ms'):
            r[k]=after[k]-before[k] if k in after and k in before else None
        rows[b,i,a]=r
    require(trace.keys()==seen,'unmatched trace frames')
    for b in passed:
        require(sum(k[0]==b for k in rows)==32,'missing timed decisions')
    for (b,i,a),r in rows.items():
        x,y=rows.get((b,i,0)),rows.get((b,i,1))
        dm=abs(x['mass']-y['mass']) if x and y else None
        dp=max(abs(x[k]-y[k]) for k in ('p0','p1','p2')) if x and y else None
        valid=bool(x and y and b in passed and x['winner']==y['winner']==EXPECTED[i]
                   and x['top']==y['top'] and min(x['mass'],y['mass'])>=.1 and x['exercised']
                   and y['exercised'] and dp<=.01 and dm<=.01)
        r.update(probDelta=dp,massDelta=dm,pairValid=valid,
                 thermalMatch=bool(valid and x['stable'] and y['stable'] and x['thermalStart']==y['thermalStart']))
    # Decision prefill skips the optional MTP sidecar. Check both lanes and
    # all four variants independently of the timed benchmark.
    expected=set(itertools.product(range(40),range(2)))
    groups=sorted({k[0] for k in diag})
    complete=0
    for b in groups:
        missing=[pr for pr in range(4) if (b,pr) not in diag]
        if missing:log('Incomplete probe group',b,'missing variants',missing)
        elif all(set(diag[b,pr][1])==expected for pr in range(4)):complete+=1
        for a,c in ((0,1),(2,3),(0,2)):
            if (b,a) not in diag or (b,c) not in diag:continue
            m,x=diag[b,a];n,y=diag[b,c]
            if set(x)!=expected or set(y)!=expected:
                log('Incomplete probe',b,a,c);continue
            first={k:next((q for q in sorted(x) if x[q][k]!=y[q][k]),None) for k in ('hidden','mixed','logits','picks')}
            log('block',b,'probes',a,c,'mass',m,n,'first differing (layer,lane)',first)
            if first['picks'] is not None:
                where=first['picks']
                log('router gaps',x[where]['gap'],y[where]['gap'])
    log('Complete diagnostic groups',complete,'of',len(groups),'attempted, target 2')
    if complete!=2 or len(groups)!=2:log('Layer diagnostics incomplete')
    return rows

def report(rows):
    blocks={}
    for r in rows.values():
        if r['validated']:blocks.setdefault(r['block'],[]).append(r)
    for mb in sorted({r['requestedMiB'] for r in rows.values()}):
        for task in ['sentiment','routing']:
            for arm in (0,1):
                g=[r for r in rows.values() if r['requestedMiB']==mb and r['arm']==arm and r['task']==task and r['validated']]
                log(mb,task,'guarded' if arm else 'baseline',stats([r['wall_ms'] for r in g if r['thermalMatch']]),
                    'labels',sum(r['winner']==r['expected'] for r in g),'/',len(g),'eligible pairs',sum(r['pairValid'] for r in g))
    core={b:g for b,g in blocks.items() if b<16 and all(r['requestedMiB']==2048 for r in g)}
    primary=[]; read=[];accuracy=True
    for b,g in core.items():
        if g[0]['uniqueCredit']:continue
        delta=[rows[b,i,1]['wall_ms']-rows[b,i,0]['wall_ms'] for i in range(8)]
        accuracy &= all(rows[b,i,0]['pairValid'] for i in range(8))
        primary.append(st.mean(delta))
    for b in range(0,16,2):
        if b not in core or b+1 not in core:continue
        pair=sorted([core[b],core[b+1]],key=lambda g:g[0]['uniqueCredit'])
        if all(r['read_bytes'] is not None and r['read_bytes']>=0 for g in pair for r in g):
            read.append((sum(r['read_bytes'] for r in pair[1])-sum(r['read_bytes'] for r in pair[0]))/(32*1048576))
    for name,a in [('Primary guarded latency change (ms)',primary),('Exploratory chunk credit change (MiB read/request)',read)]:
        log(name,'blocks',len(a),'mean',round(st.mean(a),3) if a else None,'two-sided exact p',exact(a) if len(a)==8 else 'incomplete')
    log('Primary improvement confirmed' if len(primary)==8 and accuracy and st.mean(primary)<0 and exact(primary)<.05 else 'Primary improvement not established')

if __name__=='__main__':
    rows=parse(sys.argv[1])
    report(rows)
    if rows:
        out=csv.DictWriter(sys.stdout,fieldnames=list(next(iter(rows.values()))))
        out.writeheader()
        out.writerows(rows.values())
