"""Audit one Lab 17 ZIP and export decode and residual tables."""
import argparse
import csv
import math
import re
import statistics
import sys
import zipfile
from analyze import fields,require


def schedule(b):
    seq=[8+(k+b)%4 for k in (0,1,3,2)]
    return seq if b<4 else seq[::-1]


def report(rows):
    times={(r['block'],r['arm']):r['decode_ms'] for r in rows if r['arm']<12}
    for a,name in enumerate(('feedback','ranked','skip','both'),8):
        data=[r for r in rows if r['arm']==a]
        def total(k):
            return sum(r[k] for r in data)
        speed=8*255000/total('decode_ms')
        used=total('used')/total('issued')
        read='unavailable' if any(r['readBytes']<0 for r in data) else f"{total('readBytes')/2**30:.2f} GiB"
        print(f"{name:9} {speed:.3f} tok/s  consumed {used:.1%}  evicted {total('evicted')}  misses {total('misses')}  process reads {read}",file=sys.stderr)
    for label,a,b in [('ranking',(8,10),(9,11)),('skip stores',(8,9),(10,11)),('combined vs feedback',(8,),(11,))]:
        ratio=[statistics.geometric_mean(times[i,x]/times[i,y] for x,y in zip(a,b)) for i in range(8)]
        wins=sum(r>1 for r in ratio)
        print(f'{label}  paired geometric speed change {statistics.geometric_mean(ratio)-1:+.2%}  faster on {wins}/8 prompts',file=sys.stderr)


def analyze(path):
    with zipfile.ZipFile(path) as archive:
        def read(name):
            require(archive.getinfo(name).file_size<=32*1024**2,name)
            return archive.read(name).decode().splitlines()
        log=read('lab.txt')
        trace=read('prefill.txt')
    require(log[0].startswith('LF lab v17 pass=streams '),'expected Lab 17 streams')
    trials=[]
    for line in log:
        if line.startswith(('FAIL ','SKIP ','PRESSURE ','STOPPED','OUTPUT_DIFFERENCE')):
            print(line,file=sys.stderr)
        if not line.startswith('STREAM_RUN '):
            continue
        d=fields(line)
        d['outputHash']=re.search(r' outputHash=([a-f0-9]+)',line)[1]
        trials.append(d)
    expected=[(i,a) for i in range(4) for a in (12+i%2,13-i%2)]+[(i,a) for i in range(8) for a in schedule(i)]
    require([(d['block'],d['arm']) for d in trials]==expected,'incomplete or reordered trial schedule')
    hashes={}
    samples={}
    residual=[]
    for line in trace:
        if ' LAB_STREAM ' not in line:
            continue
        d=fields(line)
        n=d.pop('seq')
        require(1<=n<=8,'unexpected capture during timing')
        d['hash']=re.search(r' hash=([a-f0-9]+)',line)[1]
        key=(n,d['layer'],d['stage'],d['stream'])
        require(key not in samples and 0<=d['idle']<=d['samples'] and
                d['idle']*2048<=d['equal']<=d['samples']*2048 and
                d['samples']*39==2*trials[n-1]['layers'],f'invalid stream row {key}')
        samples[key]=d
    require(len(samples)==2560,'incomplete census')
    for i,d in enumerate(trials,1):
        a=d['arm']
        ranked=a in (9,11)
        require(d['seq']==i and d['generated']==d['cap']==256 and d['reuse']==0 and d['decode_ms']>0
                and d['pf']==4 and d['draft']==1 and d['lru']==0 and d['layers']>0
                and d['gate']==3+ranked and (d['reordered']>0)==ranked and d['skipEqual']==int(a in (10,11,13))
                and d['issued']==d['used']+d['evicted']+d['pending']>0,f'invalid trial {i}')
        require(hashes.setdefault(d['block'],d['outputHash'])==d['outputHash'],f'output mismatch {i}')
        d['measured']=int(a<12)
        d['tps']=255000/d['decode_ms'] if a<12 else ''
    for l in range(40):
        for k in range(2):
            for s in range(4):
                data=[samples[n,l,k,s] for n in range(1,9)]
                require(data[::2]==data[1::2],f'writeback mismatch {l} {k} {s}')
                n=sum(r['samples'] for r in data[::2])
                residual.append(dict(layer=l,stage=('attention','moe')[k],stream=s,samples=n,
                    idle_fraction=sum(r['idle'] for r in data[::2])/n,
                    equal_fraction=sum(r['equal'] for r in data[::2])/(2048*n)))
    require('Structural failures: 0' in log and 'Engine initializations: 1' in log and
            any(x.startswith('Hexagon chunks: ') and int(x.split()[-1])>0 for x in log),'invalid engine run')
    return trials,residual


def write(out,rows):
    w=csv.DictWriter(out,fieldnames=list(rows[0]))
    w.writeheader()
    w.writerows(rows)


if __name__=='__main__':
    parser=argparse.ArgumentParser()
    parser.add_argument('profile')
    parser.add_argument('--streams',type=argparse.FileType('w'))
    args=parser.parse_args()
    data,streams=analyze(args.profile)
    report(data)
    write(sys.stdout,data)
    if args.streams:
        write(args.streams,streams)
