"""Audit paired task outcomes and single-factor decode experiments."""
from analyze import fields, require
import math, re, statistics, struct, sys

def log(*args):
    print(*args,file=sys.stderr)

def tasks(lines,decisions):
    latest=lines[0].startswith("LF lab v15 ")
    rows=[fields(l) for l in lines if l.startswith('VALUE ')]
    seqs={x['seq']:x for x in (fields(l) for l in lines if l.startswith('seq=') and ' cap=' in l)}
    labels=[['agent','rule','full','compact','answer-or-defer'],['chat','choice'],['chat','choice'],['HumanEval JS']]
    if latest:
        labels[0].append("hybrid")
        grades=[fields(l) for l in lines if l.startswith('GRADE ')]
        require(len(grades)==96 and len({(x['task'],x['policy']) for x in grades})==96,'grade coverage')
        for p,name in enumerate(labels[0]):
            for ids in (range(10),range(10,16)):
                g=[x for x in grades if x['policy']==p and x['task'] in ids]
                require(len(g)==len(ids),'grade count')
                log(name,'new' if ids.start else 'prior','content',sum(x['content'] for x in g),'of',len(g),'grounded',sum(x['grounded'] for x in g))
    groupspec=[range(16),range(12),range(4),(0,3,7,5,8,9)] if latest else [range(10),range(12),range(3),(0,3,7)]
    expected={(k,t,p) for k,ids in enumerate(groupspec) for t in ids for p in range(len(labels[k]))}
    remaining={n for n,x in decisions.items() if x['kind']==9}
    for r in rows:
        k,t,p=key=r['suite'],r['task'],r['policy']
        require(key in expected,'unknown or repeated benchmark')
        expected.remove(key)
        cap=192 if k==3 else 96
        seq=range(r['first'],r['last']+1)
        require(r['cap']==cap and len(seq)==r['decisions']+r['generations'] and len(seq)>0 and
                all(seqs[n]['cap']==cap for n in seq),'request budget or coverage')
        route=[n for n in seq if n in decisions]
        require(len(route)==r['decisions'] and 0<=r['decisionMs']<=r['elapsed'] and
                0<=r['tokens']<=cap*r['generations'],'invalid task measurements')
        for step,n in enumerate(route):
            d=decisions[n]
            require(n in remaining and (d['suite'],d['task'],d['policy'])==key and d['step']==step,'decision attribution')
            remaining.remove(n)
        require(r['correct'] in (0,1) and r['oneShot'] in (0,1),'task status')
        if r['oneShot']:
            require(len(seq)==1 and not r['calls'] and (k,p) in [(0,4),(0,5),(1,1)],'false direct completion')
        if k==0:
            require((len(route) in (1,2) if p==3 else len(route)<=1 if p==5 else len(route)==int(p==2)) and r['generations']>=1,'mixed path')
            require(not r['correct'] or r['calls']==int(t in (2,5,9,11,14)),'tool evidence')
        if k==1:require(len(route)==p and r['generations']==1-r['oneShot'],'closed-set path')
    require(not expected and not remaining,'incomplete end-to-end benchmark')
    score=[l for l in lines if l.startswith('HUMANEVAL ')]
    require([(fields(l)['task'],fields(l)['tests']) for l in score]==[(0,7),(3,6),(7,4)]+([(5,3),(8,5),(9,4)] if latest else []),'HumanEval coverage')
    for l in score:log(l)
    for k,arms in enumerate(labels):
        if k==3 and any("status=unscored" in l for l in score):
            log("HumanEval JS unscored, sandbox unavailable")
            continue
        groups=[]
        for p,name in enumerate(arms):
            a={r['task']:r for r in rows if r['suite']==k and r['policy']==p}
            groups.append(a)
            good=[x for x in a.values() if x['correct']]
            ms=sum(x['elapsed'] for x in a.values())
            log('Suite',k,name,'correct',len(good),'/',len(a),'one-pass correct',sum(x['oneShot'] for x in good),
                'tool calls',sum(x['calls'] for x in a.values()),'mean ms',round(ms/len(a)),
                'total ms per success',round(ms/len(good)) if good else 'n/a')
        pairs=[(0,p) for p in range(1,len(arms))]
        if k==0:pairs.extend([(1,3),(2,3)])
        if k==0 and latest:pairs.extend([(1,5),(4,5)])
        for a,b in pairs:
            match=[(x,groups[b][t]) for t,x in groups[a].items() if x['correct'] and groups[b][t]['correct']]
            if not match:continue
            delta=[x['elapsed']-y['elapsed'] for x,y in match]
            log(arms[b],'vs',arms[a],'both correct',len(match),'wins',sum(v>0 for v in delta),
                'median saved ms',statistics.median(delta),'mean saved ms',round(statistics.mean(delta),1))
            if k==0 and b in (3,5):
                log('Break-even mean decision budget ms holding downstream fixed',
                    round(statistics.mean(x['elapsed']-y['elapsed']+y['decisionMs'] for x,y in match),1))
    return rows

def decode(lines):
    caps={r["seq"]:r["cap"] for r in (fields(l) for l in lines if l.startswith("seq=") and " cap=" in l)}
    raw=[l for l in lines if l.startswith('SUSTAINED ')]
    runs=[fields(l) for l in raw]
    latest=lines[0].startswith("LF lab v15 ")
    orders=[[0,3,8,6,7],[7,6,8,3,0],[6,8,0,7,3],[3,7,0,8,6]]
    count=20 if latest else 18
    require(len(runs)==count and len({r['seq'] for r in runs})==count,'decode coverage')
    controls={}
    for n,(r,line) in enumerate(zip(runs,raw)):
        block=n//(5 if latest else 6)
        arm=orders[block][n%5] if latest else (n+block*2)%6
        if latest:
            require(r['gate']==max(0,arm-5) and 0<=r['limited']<=r['layers'] and r['layers']>0 and
                (arm==8 or r['skipped']==r['probes']==0),'admission policy')
        require((r['index'],r['block'],r['arm'])==(n,block,arm) and r['cap']==caps.get(r['seq'])==512 and r['reuse']==0,'decode schedule or budget')
        require(r['draft']==int(arm!=4) and r['lru']==int(arm==5) and r['pf']==[2,0,1,4,2,2,4,4,4][arm],'multiple decode variables')
        require(1<r['generated']<=512 and 0<r['decode_ms']<=r['total_ms'] and 0<=r['first_callback_ms']<=r['total_ms'],'decode timing')
        require(r['issued']==r['used']+r['evicted']+r['pending'] and (arm!=1 or not r['issued']) and
                (arm!=4 or r['accepted']==r['rejected']==0),'prefetch or MTP accounting')
        r['outputHash']=re.search(r'outputHash=([0-9a-f]+)',line)[1]
        if arm==0:controls[block]=r
    packed=any('packed_bytes=10360983552' in l for l in lines)
    for arm in ([0,3,6,7,8] if latest else range(6)):
        group=[r for r in runs if r['arm']==arm]
        same=[r for r in group if r['generated']==512 and controls[r['block']]['generated']==512 and
              r['outputHash']==controls[r['block']]['outputHash']]
        intervals=sum(r['generated']-1 for r in group)
        if latest:
            unused=sum(r['evicted'] for r in group)
            log('Arm',arm,'unused evictions',unused,'nominal wasted packed MiB',round(unused*987136/1048576,1) if packed else 'n/a',
                'pending',sum(r['pending'] for r in group),'skipped',sum(r['skipped'] for r in group),'retried',sum(r['probes'] for r in group))
            if arm>=6:
                ref={r['block']:r for r in runs if r['arm']==3}
                log('Matched speedup vs depth 4 %',[round(100*(ref[r['block']]['decode_ms']/r['decode_ms']-1),2)
                    for r in group if r['generated']==ref[r['block']]['generated']==512 and r['outputHash']==ref[r['block']]['outputHash']])
        log('Decode arm',arm,'tok/s',round(1000*intervals/sum(r['decode_ms'] for r in group),3),
            'MiB per interval', round(sum(r['readBytes'] for r in group)/1048576/intervals,2) if min(r['readBytes'] for r in group)>=0 else 'n/a',
            'matched 512-token outputs',len(same),'paired speedup %',
            [round(100*(controls[r['block']]['decode_ms']/r['decode_ms']-1),2) for r in same])
    return runs

def layer_zero(native,probes):
    data={}
    parts={}
    for line in native:
        if ' LAB_BLOCK ' in line:
            b=dict(re.findall(r'(\w+)=(\S+)',line))
            parts[int(b['seq']),int(b['lane']),int(b['stage'])]=b['parts'].strip(',').split(',')
        if ' LAB_INPUT ' not in line and ' LAB_ROUTER ' not in line:continue
        r=dict(re.findall(r'(\w+)=(\S+)',line))
        data.setdefault((int(r['seq']),int(r['lane'])),{}).update(r)
    for (rep,i,v),left in probes.items():
        if v%2:continue
        for lane in range(2 if i==7 else 1):
            a,b=[data.get((probes[rep,i,j]['seq'],lane),{}) for j in (v,v+1)]
            require(all('emb' in x and len(x.get('scores',''))==2048 for x in (a,b)),'missing layer-zero input or scores')
            x,y=[struct.unpack('<256f',bytes.fromhex(t['scores'])) for t in (a,b)]
            delta=[abs(u-w) for u,w in zip(x,y)]
            require(all(math.isfinite(d) for d in delta),'nonfinite router')
            if parts:
                for stage in range(2):
                    u,w=[parts[probes[rep,i,j]['seq'],lane,stage] for j in (v,v+1)]
                    require(len(u)==len(w),'layer block lengths')
                    log('L0',rep,i,v,lane,['hidden','mixed'][stage],'changed 64-element blocks',sum(a!=b for a,b in zip(u,w)),'of',len(u))
            log('L0',rep,i,v,lane,'same embedding',a['emb']==b['emb'],'router max',max(delta),
                'rms',math.sqrt(statistics.mean(d*d for d in delta)))
