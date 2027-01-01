"""Compare one Lab 16 hidden ZIP or recheck the four Lab 15 probe paths."""
import argparse
import csv
import itertools
import math
import re
import struct
import sys
import zipfile
from collections import defaultdict
from analyze import fields, frames, require

# Mask bits select the final-pair Vulkan projection in an HMX suffix.
MATRIX = (18, 12, 13, 14, 8, 15, 16, 17)
MODES = (0,0,0,0,1,1,1,1,2,3,4,4,6,7,8,9,10,11,12,5)
FRONT = ('input','mix','qkv','z','ba','recur','branch')
FIXTURES = {7:(58,38),9:(75,17),14:(75,15)}


def pairs(i,cal,old):
    if not cal:
        yield 'original',0,1
        yield 'history',0,2
        yield 'vulkan',2,3
        yield 'batch',1,3
    if old:
        return
    if not cal:
        for k in range(4):
            yield 'instrument',k,k+4
    yield 'repeat',19,5
    yield 'sham',5,18
    yield 'vulkan_capture',6,7
    yield 'history_capture',4,6
    yield 'layer_zero',5,9
    yield 'later_layers',9,7
    yield 'matched_projections',17,4
    if i!=7:
        yield 'pad_hmx',5,10
        yield 'pad_vk',7,11
    for bit,label in [(1,'qkv'),(2,'z'),(4,'out')]:
        for mask,arm in enumerate(MATRIX):
            if not mask & bit:
                yield label,arm,MATRIX[mask|bit]


def group_arms(i,cal,old):
    if old:
        return set(range(4))
    return set(range(4 if cal else 0,20)) - ({10,11} if i==7 else set())


def load(path):
    with zipfile.ZipFile(path) as z:
        def read(name):
            require(z.getinfo(name).file_size<=32*1024**2,name)
            return z.read(name)
        lines=read('lab.txt').decode().splitlines()
        old=lines[0].startswith('LF lab v15 ')
        require(old or lines[0].startswith('LF lab v16 pass=hidden '),'select a hidden profile or Lab 15 archive')
        for line in lines:
            if line.startswith(('FAIL ','SKIP ','PRESSURE ','STOPPED','TRACE_ERROR')):
                print(line,file=sys.stderr)
        keys=frames(read('experts.bin'))
        native=read('prefill.txt').decode().splitlines()
    records={}
    decisions={}
    for line in lines:
        if not line.startswith('seq=') or ' LAB ' not in line:
            continue
        x=fields(line)
        seq=x['seq']
        if x.get('kind') != (4 if old else 16):
            continue
        i,rep,cal,arm=x['id'],x['rep'],x.get('cal',0),x.get('arm',x['probe'])
        require((rep,i,cal,arm) not in records and seq not in decisions,'duplicate decision')
        p=tuple(map(float,line.split(' LAB ')[1].split()[:3]))
        mass=float(line.split(' mass=')[1].split()[0])
        v=arm%4 if arm<8 else (3 if arm==11 else 1)
        require(abs(sum(p)-1)<1e-5 and 0<=mass<=1.00001,f'bad scores {seq}')
        require(keys.get(seq)==(x['refs'],x['misses']) and (x['reuse'],x['suffix'])==FIXTURES[i]
                and x['cap']==96 and x['slots']==2184 and x['requestedMiB']==2048
                and x['fallback']==x['depth']==x['replay']==0 and x['probe']==v
                and (x['hmx']>0)==(v<2) and x['gpuForced']==int(v>=2)
                and x['variant']==x['direct']==v%2 and x['pad']==v%2*(x['suffix']%2),
                f'wrong configuration or expert trace {seq}')
        records[rep,i,cal,arm]=decisions[seq]=dict(seq=seq,p=p,mass=mass,top=x['top'],winner=p.index(max(p)),rows={})
    expected={(r,i,c,a) for r,i,c in itertools.product(range(2),FIXTURES,range(1 if old else 4))
              for a in group_arms(i,c,old)}
    require(set(records)==expected,f'incomplete matrix, got {len(records)} of {len(expected)} probes')
    for line in native:
        seq,tag,*_ = line.split(' ',2)
        if tag not in ('LAB_INPUT','LAB_LAYER','LAB_BLOCK','LAB_FRONT','LAB_HIDDEN','LAB_ROUTER','LAB_PAD','LAB_WOUT'):
            continue
        s=int(seq[4:])
        if s not in decisions:
            continue
        d=dict(re.findall(r'(\w+)=(\S+)',line))
        d.pop('seq')
        lane=int(d.get('lane',-1))
        index=int(d.get('stream',d.get('stage',d.get('layer',0))))
        k=(tag,lane,index)
        rows=decisions[s]['rows']
        require(k not in rows,f'duplicate {s} {k}')
        rows[k]=d
    return records,old


def validate(rec,arm,i,lane):
    rows=rec['rows']
    s=rec['seq']
    require(all(('LAB_LAYER',lane,k) in rows for k in range(40)),f'missing layer {s}')
    for stage in (0,1):
        parts=rows['LAB_BLOCK',lane,stage]['parts'].rstrip(',').split(',')
        require(len(parts)==(128 if stage==0 else 32),f'missing blocks {s}')
    if arm<4:
        return
    front=rows['LAB_FRONT',lane,0]
    batch=arm not in (4,6,7,9,11)
    last={7:36,9:16,14:14}[i] if batch else 0
    require(int(front['mode'])==MODES[arm] and int(front['row'])==last+lane
            and int(front['hmx'])==batch,f'unexpected buffer source {s}')
    if arm in MATRIX:
        require(int(rows['LAB_WOUT',-1,0]['mask'])==MATRIX.index(arm),f'projection mask {s}')
    if arm in (10,11):
        require(rows['LAB_PAD',-1,0]['changed']=='1',f'bad padding {s}')
    for stream in range(4):
        d=rows['LAB_HIDDEN',lane,stream]
        for name in ('bad','mismatch','changed','touched','roundedAway','zeroProduct'):
            require(0<=int(d[name])<=2048,f'invalid count {s} {name}')
        if not int(d['bad']) and not int(d['mismatch']):
            require(math.isfinite(float(d['maxAbs'])) and math.isfinite(float(d['rms'])),f'nonfinite {s}')
        if arm==19:
            require(int(d['changed'])==0,f'anchor mismatch {s}')


def diff(a,b,lane):
    left,right=a['rows'],b['rows']
    def parts(rows):
        return rows['LAB_BLOCK',lane,0]['parts'].rstrip(',').split(',')
    la,lb=parts(left),parts(right)
    changed=[sum(x!=y for x,y in zip(la[j:j+32],lb[j:j+32])) for j in range(0,128,32)]
    def router(rows):
        return struct.unpack('<256f',bytes.fromhex(rows['LAB_ROUTER',lane,0]['scores']))
    scores=max(abs(x-y) for x,y in zip(router(left),router(right)))
    def differs(k,key):
        return left['LAB_LAYER',lane,k][key]!=right['LAB_LAYER',lane,k][key]
    flips=[k for k in range(40) if differs(k,'members')]
    unequal=[k for k in range(40) if any(differs(k,key) for key in ('hidden','mixed','logits','members','picks'))]
    stages=[]
    if all(('LAB_FRONT',lane,0) in t for t in (left,right)):
        stages=[key for key in FRONT if left['LAB_FRONT',lane,0][key]!=right['LAB_FRONT',lane,0][key]]
        if any(left['LAB_HIDDEN',lane,j]['gateBits']!=right['LAB_HIDDEN',lane,j]['gateBits'] for j in range(4)):
            stages.insert(0,'gates')
    dp=max(abs(x-y) for x,y in zip(a['p'],b['p']))
    dm=abs(a['mass']-b['mass'])
    return dict(seqA=a['seq'],seqB=b['seq'],sameInput=int(left['LAB_INPUT',lane,0]==right['LAB_INPUT',lane,0]),
                differentStages='|'.join(stages),**{f'blocks{k}':count for k,count in enumerate(changed)},
                firstLayer=unequal[0] if unequal else '',maxRouterDelta=scores,
                firstSet=flips[0] if flips else '',setsChanged=len(flips),
                topChanged=int(a['top']!=b['top']),winnerChanged=int(a['winner']!=b['winner']),
                maxOptionDelta=round(dp,7),massDelta=round(dm,7),outside=int(max(round(dp,7),round(dm,7))>.01))


def write(file,rows):
    writer=csv.DictWriter(file,fieldnames=list(rows[0]))
    writer.writeheader()
    writer.writerows(rows)


def analyze(path,output,detail=None):
    records,old=load(path)
    streams=[]
    result=[]
    for r,i,c in itertools.product(range(2),FIXTURES,range(1 if old else 4)):
        for lane in range(2 if i==7 else 1):
            for arm in sorted(group_arms(i,c,old)):
                ref=records[r,i,c,arm]
                validate(ref,arm,i,lane)
                if arm>=4:
                    front=ref['rows']['LAB_FRONT',lane,0]
                    for j in range(4):
                        d=ref['rows']['LAB_HIDDEN',lane,j]
                        gate=struct.unpack('>f',struct.pack('>I',int(d['gateBits'])<<16))[0]
                        streams.append(dict(seq=ref['seq'],rep=r,id=i,cal=c,arm=arm,gate=gate,**{**front,**d}))
            contrasts=list(pairs(i,c,old))
            if r==0:
                contrasts.extend(('reverse',a,a) for a in sorted(group_arms(i,c,old)))
            for name,x,y in contrasts:
                a=records[r,i,c,x]
                b=records[1 if name=='reverse' else r,i,c,y]
                result.append(dict(rep=r,id=i,cal=c,lane=lane,contrast=name,armA=x,armB=y,**diff(a,b,lane)))
    if not old:
        for r in range(2):
            # The visible last token varies. The first lane of case 7 is fixed.
            for c in range(4):
                last={records[r,i,c,19]['rows']['LAB_INPUT',int(i==7),0]['emb'] for i in FIXTURES}
                require(len(last)==1,f'unmatched last token in calibration {c}, order {r}')
            for i in FIXTURES:
                last={records[r,i,c,19]['rows']['LAB_INPUT',int(i==7),0]['emb'] for c in range(4)}
                require(len(last)==4,f'missing token intervention in case {i}, order {r}')
            prefix={records[r,7,c,19]['rows']['LAB_INPUT',0,0]['emb'] for c in range(4)}
            require(len(prefix)==1,f'penultimate token changed in order {r}')
    write(output,result)
    if streams:
        require(len(streams)==1920,'wrong stream count')
        if detail:
            write(detail,streams)
        for j in range(4):
            rows=[d for d in streams if int(d['stream'])==j]
            print('stream',j,'gate range',min(d['gate'] for d in rows),max(d['gate'] for d in rows),
                  {key:sum(int(d[key]) for d in rows) for key in ('touched','roundedAway','zeroProduct','changed','mismatch','bad')},
                  'unreplicated',sum(d['replicated']!='1' for d in rows),file=sys.stderr)
    print('Contrasts below count lane comparisons. Repeats and lanes are paired diagnostics.',file=sys.stderr)
    by=defaultdict(list)
    for d in result:
        by[d['contrast']].append(d)
    for label,rows in by.items():
        print(label,len(rows),'layer 0 changes',sum(d['firstLayer']==0 for d in rows),
              'any layer',sum(d['firstLayer']!='' for d in rows),'max router',round(max(d['maxRouterDelta'] for d in rows),7),
              'set changes',sum(d['setsChanged'] for d in rows),'unmatched inputs',sum(1-d['sameInput'] for d in rows),
              'original decision changes',sum(d['winnerChanged'] for d in rows if d['cal']==0 and d['lane']==int(d['id']==7)),
              file=sys.stderr)
    return result,streams


if __name__=='__main__':
    parser=argparse.ArgumentParser()
    parser.add_argument('profile')
    parser.add_argument('--streams',type=argparse.FileType('w'))
    args=parser.parse_args()
    analyze(args.profile,sys.stdout,args.streams)
