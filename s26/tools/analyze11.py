"""Run on one Lab 11 through 15 archive. Write decision CSV on stdout and diagnostics on stderr."""
import csv
import itertools
import json
import math
import re
import statistics
import sys
import zipfile
from analyze import fields, frames, require

GOLD = [0,0,0,1,1,1,2,2]+[0]*5+[1]*5+[2]*6
LENGTH = [9,17,13,23,21,21,15,17,15,15,15,10,16,20,20,21,16,34,18,19,15,16,17,19]
PROBES = {7:38,9:17,14:15}
BANK = 819*1024**2
LABELS = ('original','question','compact')
METRICS = ('hidden','mixed','logits','picks','members')


def log(*a):
    print(*a,file=sys.stderr)


def classify(x,p,mass):
    f,r,i = x['format'],x['rotation'],x['id']
    require(f in range(3) and r in range(3 if f else 1) and i in range(24),'route bounds')
    winner = p.index(max(p))
    raw = (winner+r)%3
    fallback = not (x['top']==32+winner and x['depth']==0 and mass>=.5 and
                    max(p)>=.65 and max(p)-sorted(p)[1]>=.25)
    return dict(expected=GOLD[i],raw=raw,route=1 if fallback else raw,abstain=int(fallback))


def compare(records, layers):
    for rep,i in itertools.product(range(2),PROBES):
        want=set(itertools.product(range(40),range(2 if i==7 else 1)))
        for v in range(4):
            x=records[rep,i,v]
            require(set(layers.get(x['seq'],{}))==want,f'layer coverage {rep} {i} {v}')
        for a,b in [(0,1),(2,3),(0,2),(1,3)]:
            x,y=records[rep,i,a],records[rep,i,b]
            left,right=layers[x['seq']],layers[y['seq']]
            first={k:next((t for t in sorted(want) if left[t][k]!=right[t][k]),None) for k in METRICS}
            dp=max(abs(x[k]-y[k]) for k in ('p0','p1','p2'))
            dm=abs(x['mass']-y['mass'])
            log(f'repeat {rep} case {i} probes {a}/{b} max_dp={dp:.7f} dm={dm:.7f}',
                'outside tolerance' if max(dp,dm)>.01 else 'within tolerance',first)
            q=first['members']
            if q is not None:
                log('  first different membership (layer, lane)',q,'gaps',left[q]['gap'],right[q]['gap'])
            if i==7 and a==0 and b==1:
                log('  layer 13 expert 97 relative to cutoff',
                    [[round(float(t[13,k]['e97'])-float(t[13,k]['floor']),7) for k in (0,1)] for t in (left,right)])


def analyze(path):
    with zipfile.ZipFile(path) as z:
        def read(name):
            require(z.getinfo(name).file_size<=32*1024**2,name)
            return z.read(name)
        lines=read('lab.txt').decode().splitlines()
        version=15 if lines[0].startswith("LF lab v15 ") else 14 if lines[0].startswith("LF lab v14 ") else 13 if lines[0].startswith("LF lab v13 ") else 12 if lines[0].startswith('LF lab v12 ') else 11
        require(lines[0].startswith(f'LF lab v{version} '),'Expected a Lab 11 through 15 profile')
        log(lines[0])
        for line in lines:
            if line.startswith(('ADMISSION ', 'PRESSURE ', 'SKIP ', 'FAIL ')):log(line)
        require('experts.bin' in z.namelist(),'No decision traces. See startup or engine messages above.')
        data=frames(read('experts.bin'))
        native=read('prefill.txt').decode().splitlines()
        mem=[json.loads(line) for line in read('counters.jsonl').splitlines()]
    samples={(m['seq'],m['point']):m for m in mem}
    layers,alloc,reported={},{},{}
    for line in native:
        if ' LAB_ALLOC ' in line:
            x=fields(line)
            require(x['seq'] not in alloc,'duplicate allocation')
            alloc[x['seq']]=x
        if ' LAB_LAYER ' in line:
            x=dict(re.findall(r'(\w+)=(\S+)',line))
            k=(int(x['layer']),int(x['lane']))
            d=layers.setdefault(int(x['seq']),{})
            require(k not in d,'duplicate layer')
            require(all(re.fullmatch('[a-f0-9]+',x[key]) for key in METRICS),'invalid fingerprint')
            require(all(math.isfinite(float(x[key])) for key in ('gap','e97','floor')),'invalid margin')
            d[k]=x
    checks={}
    for line in lines:
        if line.startswith('VERIFY '):
            v=fields(line)
            require(v['parent'] not in checks,'duplicate verification')
            checks[v['parent']]=v
        if line.startswith('ROUTE '):
            x=fields(line)
            require(x['seq'] not in reported,'duplicate routing result')
            reported[x['seq']]=x
        if line.startswith(('LIVE ','TRIM ','RECOVERED ','ABORT ','CHECK ','PROBE_INCOMPLETE','MCP_LIVE ','Structural failures')):
            log(line)
    decisions,probes,shrink,accuracy,warm,demo={},{},{},{},set(),set()
    for line in lines:
        if not line.startswith('seq=') or ' LAB ' not in line:continue
        x=fields(line)
        n,k=x['seq'],x['kind']
        require(n not in decisions and data[n]==(x['refs'],x['misses']) and x['hits']+x['misses']==x['refs'],f'trace {n}')
        require(x['pass']==version and x['uniqueCredit']==x['fallback']==0 and x['savedChat']>0,'engine state')
        a=alloc[n]
        small=k==5 and x['stage']>=2
        require(a['budgetMiB']==x['requestedMiB']==2048 and x['slots']==a['slots']==(1092 if small else 2184)
                and a['expertSubsetKiB']==(2184*983052-BANK*small)//1024,f'allocation {n}')
        cutoff=({-1:17,0:18,1:16,2:14}.get(x['thermalStart']) if k!=4 else 14 if x['probe']<2 else 240)
        require(cutoff==x['threshold'] and bool(x['hmx'])==(x['suffix']>=cutoff) and
                x['gpuForced']==int(x['suffix']<cutoff),'dispatch')
        p=list(map(float,line.split(' LAB ')[1].split()[:3]))
        mass=float(line.split(' mass=')[1].split()[0])
        require(min(p)>=0 and abs(sum(p)-1)<1e-5 and 0<=mass<=1.00001,'invalid scores')
        x.update(p0=p[0],p1=p[1],p2=p[2],mass=mass)
        if version>=12:
            require(x['ioMode']==(x['mode'] if k==7 else 0) and x['verification' if version>=13 else 'transient']==int(k==8),'leaked experimental mode')
        if k in (0,1,2):
            f,r,i=x['format'],x['rotation'],x['id']
            result=classify(x,p,mass)
            require(x['suffix']==LENGTH[i]+[0,64,12][f] and x['direct']==x['variant']==0,'route tokens')
            if k==0:
                require((f,r) not in warm and i==0,'warmup')
                warm.add((f,r))
            else:
                actual=reported.pop(n)
                require(all(actual[key]==v for key,v in result.items()),'reported routing differs')
                x.update(result)
                if k==1:
                    require((f,r) in warm and x['reuse']==[75,59,87][f] and (f,r,i) not in accuracy,'route prefix or duplicate')
                    accuracy[f,r,i]=x
                else:
                    require(i not in demo and (f,r)==(2,0),'live route')
                    demo.add(i)
                    if version>=12:require(x['reuse']==87,'live prefix miss')
                x['route_ms']=x['wall_ms']
                if version>=12 and f==2 and (x['abstain'] or max(p)<.75):
                    require(n in checks,'missing full check')
                    x['needs_check']=1
        elif k==8 and version>=12:
            parent=x['parent']
            require(parent in decisions and parent in checks,'unmatched verification')
            first=decisions[parent]
            v=checks.pop(parent)
            require(first.get('needs_check') and x['id']==first['id'] and x['rotation']==first['rotation']
                    and v['seq']==n==parent+1 and x['reuse']==(59 if version>=13 else 0) and x['suffix']==LENGTH[x['id']]+64,'check context')
            x['format']=1
            x.update(classify(x,p,mass))
            require(v['route']==x['route'] and v['total_ms']==first['wall_ms']+x['wall_ms'],'verification outcome')
            first.update(initial_route=first['route'],route=x['route'],route_ms=v['total_ms'])
        elif k in (6,7) and version>=12:
            require(x['suffix']==LENGTH[x.get('id',0)]+12 and x['hmx'] and x['direct']==0,'I/O fixture')
            if k==7 or x['stage']==1:require(x['reuse']==87,'compact prefix miss')
            if k==7 and x['mode']&4:require(x['ioCap']==(4 if cutoff==14 else 6),'adaptive worker cap')
        elif k in (3,4):
            i=x['id']
            require(x['suffix']==PROBES[i],'probe tokens')
            if k==4:
                v=x['probe']
                key=x['rep'],i,v
                require(key not in probes and x['reuse']==(58 if i==7 else 75) and
                        x['direct']==x['variant']==v%2 and x['pad']==(v%2)*(x['suffix']%2)
                        and x['replay']==x['depth']==0,'probe activation')
                probes[key]=x
        elif k==9 and version>=14:
            require(x['variant']==0 and x['direct']==0,'task configuration')
        elif k==5:
            stage=x['stage']
            require(stage not in shrink and x['suffix']==38 and x['hmx']>0 and (stage==0 or x['reuse']==58),'trim state')
            shrink[stage]=x
        else:raise ValueError('unknown phase')
        before=samples[n,'before']
        after=samples[n,'after']
        x['batteryDeciC']=before.get('batteryDeciC')
        x['freeKiB']=after.get('MemAvailable')
        if 'read_bytes' in before and 'read_bytes' in after:
            x['read_bytes']=after['read_bytes']-before['read_bytes']
        decisions[n]=x
    require(set(data)==set(decisions) and not reported,'unmatched traces')
    for f in range(3):
        group=[v for (fmt,r,i),v in accuracy.items() if fmt==f]
        if not group:continue
        log(LABELS[f],len(group),'decisions, median ms',statistics.median(x['wall_ms'] for x in group),
            'fallbacks',sum(x['abstain'] for x in group))
        for label in range(3):
            rows=[x for x in group if x['expected']==label]
            log(' ',('direct','main','tool')[label],len(rows),'raw correct',sum(x['raw']==label for x in rows),
                'final correct',sum(x['route']==label for x in rows))
        if f and len(group)==72:
            log('  raw correct across every rotation',sum(all(accuracy[f,r,i]['raw']==GOLD[i] for r in range(3)) for i in range(24)),'of 24')
    for sample in mem:
        if sample['point'] in ('before_trim','after_trim','settled_trim'):
            log(sample['point'],'PSS KiB',sample.get('pss_KiB'),'available MiB',sample.get('available_MiB'))
    target=212
    if version>=12:
        require(not checks,'orphan checks')
        snapshots=[x for x in decisions.values() if x['kind']==6]
        def signature(x):return tuple(x[k] for k in ('p0','p1','p2','mass','top'))
        require([x['stage'] for x in snapshots]==[0,1] and signature(snapshots[0])==signature(snapshots[1]),'live prefix replay')
        modes=(0,1) if version>=13 else (0,1,2,4,7)
        io=[x for x in decisions.values() if x['kind']==7]
        require([(x['rep'],x['mode'],x['id']) for x in io]==[(r,m,i) for r in range(10 if version>=13 else 2)
            for m in (modes if r%2==0 else modes[::-1]) for i in (0,9,14,17)],'I/O schedule')
        for i in (0,9,14,17):
            require(len({signature(x) for x in io if x['id']==i})==1,'I/O score drift')
        for mode in modes:
            g=[x for x in io if x['mode']==mode]
            done=sum(x['vectored'] for x in g)
            log('I/O mode',mode,'median ms',statistics.median(x['wall_ms'] for x in g),'vector reads',done,
                'retries',sum(x['retried'] for x in g),'unexercised' if mode&1 and not done else '')
        if version>=13:
            verify=[x for x in decisions.values() if x['kind']==8]
            require(all(x['questionKiB']>0 for x in verify),'missing question cache')
            log('Full prefix hits',len(verify),'verification ms',[x['wall_ms'] for x in verify])
            totals={(r,m):sum(x['wall_ms'] for x in io if x['rep']==r and x['mode']==m)
                    for r in range(10) for m in modes}
            wins=[totals[r,0]-totals[r,1] for r in range(10)]
            n=sum(d!=0 for d in wins)
            w=sum(d>0 for d in wins)
            p=min(1,2*sum(math.comb(n,i) for i in range(min(w,n-w)+1))/2**n)
            log('Direct read savings per four prompts (ms)',wins,'wins',w,'non-ties',n,
                'exploratory two-sided sign p assuming independent blocks',p)
            if version>=14:
                import lab14
                lab14.tasks(lines,decisions)
                lab14.decode(lines)
                lab14.layer_zero(native,probes)
            else:
                runs=[fields(l) for l in lines if l.startswith('SUSTAINED ')]
                require([r['index'] for r in runs]==[0,1,2] and len({r['seq'] for r in runs})==3,'generation coverage')
                for r in runs:
                    require(1<r['generated']<=512 and 0<r['decode_ms']<=r['total_ms']
                            and 0<=r['first_callback_ms']<=r['total_ms'],'generation timing')
                    log('Generation',r,'tok/s',1000*(r['generated']-1)/r['decode_ms'])
                log('Weighted decode tok/s',1000*sum(r['generated']-1 for r in runs)/sum(r['decode_ms'] for r in runs))
                for line in lines:
                    if line.startswith('VK_CHAT_WINDOW '):log(line)
        g=[x for x in accuracy.values() if x['format']==2]
        log('Compact incl verification, checks',sum(x.get('needs_check',0) for x in g),
            'mean ms',statistics.mean(x['route_ms'] for x in g),'p95 ms',sorted(x['route_ms'] for x in g)[math.ceil(.95*len(g))-1])
        target=(294 if version>=13 else 254)+sum(x['kind'] in (8,9) for x in decisions.values())
    require(len(decisions)==target and len(accuracy)==168 and len(warm)==7 and demo=={1,17,23},'incomplete decision matrix')
    require(len(probes)==len(layers)==24,'incomplete probe matrix')
    compare(probes,layers)
    for i in PROBES:
        group=[x for (rep,case,v),x in probes.items() if case==i]
        repeatable=all(layers[probes[0,i,v]['seq']][t][k]==layers[probes[1,i,v]['seq']][t][k]
                       for v in range(4) for t in layers[probes[0,i,v]['seq']] for k in METRICS)
        log('Case',i,'repeatable layer traces',repeatable,'winning tokens',sorted({x['top'] for x in group}))
        for backend,a in [('Hexagon',0),('Vulkan',2)]:
            left,right=[layers[probes[0,i,v]['seq']] for v in (a,a+1)]
            changed=[key for key in sorted(left) if left[key]['members']!=right[key]['members']]
            log(backend,'changed expert sets',len(changed),'of',len(left),'first',changed[:4])
    require(set(shrink)==set(range(4)),'incomplete trim')
    for stage in (2,3):
        left,right=shrink[1],shrink[stage]
        require(alloc[left['seq']]['vkKiB']-alloc[right['seq']]['vkKiB']==BANK//1024,'Vulkan delta')
        require(all(left[key]==right[key] for key in ('p0','p1','p2','mass','top')),'decision changed after trim')
    require([fields(l)['freedBytes'] for l in lines if l.startswith('TRIM ')]==[BANK] and
            any(l.startswith('RECOVERED ') and fields(l)['reloads']==0 and fields(l)['prefix']>0 for l in lines),'trim recovery')
    require('Structural failures: 0' in lines and 'Engine initializations: 1' in lines and
            not any(l.startswith(('STOPPED','Stopped','FAIL ','ABORT ')) for l in lines),'incomplete phone run')
    log('PASS structural checks. See raw routing accuracy, live answers and numerical differences above.')
    return list(decisions.values())


if __name__=='__main__':
    rows=analyze(sys.argv[1])
    out=csv.DictWriter(sys.stdout,fieldnames=list(dict.fromkeys(k for x in rows for k in x)))
    out.writeheader()
    out.writerows(rows)
