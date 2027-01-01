"""Audit the checkpoint pool and show individual and aggregate timings."""
from pathlib import Path
from statistics import median
from zipfile import ZipFile
import sys
from answer20 import parse, report


def audit(text,trace,version=25,checks=42):
    def check(valid, reason):
        if not valid:
            raise ValueError(reason)
    def rows(key):
        if key.endswith("25"):
            key=key[:-2]+str(version)
        return list(parse(text,key))
    check(f'Finished pass=beta{version}' in text and 'Structural failures: 0' in text,
          'Incomplete pass. Inspect lab.txt for FAIL or pressure.')
    turns=rows('TURN25')
    routes=rows('UPSTREAM_ROUTE')
    check(len(turns)==76 and len(routes)==24,'missing baseline')
    check(text.count('BEGIN ') == checks and 'Engine initializations: 1' in text,'coverage or reload')
    for label,count in [('THINK25',24),('QUEUE25',2),('ADAPT25',12),('RETRY25',2),('UPSTREAM_SCORE',24)]:
        check(len(rows(label))==count,label)
    for label in ('EDIT25','FOLLOW25'):
        result=rows(label)
        check(len(result)==2 and all(x['equal']=='true' for x in result),label)
    def native(key):
        return [dict(field.split('=',1) for field in line.split() if '=' in field)
                for line in trace.splitlines() if ' '+key+' ' in line]
    buffers=native('LAB_POOL')
    allocations=native('LAB_ALLOC')
    check(len(buffers)==len(allocations)>0,'missing allocations or snapshots')
    for i,(pool,alloc) in enumerate(zip(buffers,allocations),1):
        check(pool['seq']==alloc['seq']==str(i),'missing or duplicate sequence')
        check(alloc['slots']=='546' and alloc['budgetMiB']=='512'
              and int(alloc['expertSubsetKiB'])==546*983052//1024,'expert allocation changed')
        cap=int(pool['cap'])
        check(cap in (96<<20,512<<20) and 0<=int(pool['bytes'])<=cap and
              0<=int(pool['entries'])<=(1 if cap==96<<20 else 8),'shared limit')
    def snapshot(x):
        b=buffers[int(x['seq'])-1]
        check(all(b[k]==x[k] for k in ('source','entries','bytes')),'trace disagreement')
    report(turns,routes)
    print('Peak shared MiB',max(int(b['bytes']) for b in buffers)/2**20,
          'with decision and scratch MiB',max(sum(int(b[k]) for k in ('bytes','decisions','temporary'))
                                           for b in buffers)/2**20)
    for key in ('save_ns','restore_ns'):
        costs=[int(b[key])/1e6 for b in buffers if int(b[key])]
        check(costs,'missing '+key)
        print(key,'median ms',median(costs))
    samples=rows('PREFIX25')
    check(len(samples)==26,'missing prefix probes')
    for x in samples:
        snapshot(x)
    check(len(rows('INTERLEAVE25'))==2,'missing deliberate interruptions')
    for group in ('0','1'):
        data=[x for x in samples if x['group']==group]
        check(len(data)==13 and data[0]['kind']=='create' and data[9]['kind']=='edit'
              and data[9]['reused']=='0','missing seed or stale checkpoint')
        pairs=[]
        for pos,id_ in enumerate(('10','17','15','12')):
            pair=data[1+2*pos:3+2*pos]
            if (pos+int(group))%2:
                pair.reverse()
            a,b=pair
            check([a['mode'],b['mode']]==['on','off'] and a['id']==b['id']==id_
                  and a['source']=='shared' and a['hash']==b['hash'] and int(a['reused'])>=256 and b['reused']=='0','unexpected cache state')
            pairs.append(pair)
            print(group,id_,'reused',a['reused'],'first ms on/off',a['first'],b['first'],
                  'same hash',a['hash']==b['hash'],'correct on/off',a['right'],b['right'])
        check([x['kind'] for x in data[-2:]]==['follow','follow'],'missing follow-up')
        print('group',group,'median paired savings ms',median(int(b['ms'])-int(a['ms']) for a,b in pairs),
              'seed ms',data[0]['ms'],'follow-up ms',*[r['ms'] for r in data[-2:]],
              'graded',sum(int(x['right']) for x in data),'/13')
    print('Edited prompt agreement',rows('EDIT25'))
    print('Follow-up agreement',rows('FOLLOW25'))
    switches=rows('SWITCH25')
    check(len(switches)==24,'missing switching samples')
    for i,x in enumerate(switches):
        block,arm,j=i//12,i//6%2,i%6
        multi=block==arm
        hit=multi and j>=3
        snapshot(x)
        check([int(x[k]) for k in ('block','arm','round','doc')]==[block,arm,j//3,j%3] and
              x['mode']==('multi' if multi else 'single') and x['equal']=='true' and
              int(x['entries'])==(min(j+1,3) if multi else 1) and
              x['source']==('shared' if hit else 'saved') and (int(x['reused'])>0)==hit,
              'switch coverage, state or answer mismatch')
    for mode in ('single','multi'):
        group=[x for x in switches if x['mode']==mode]
        print(mode,'all requests ms',sum(int(x['ms']) for x in group),
              'correct',sum(int(x['right']) for x in group),'/12')
        for r in ('0','1'):
            data=[x for x in group if x['round']==r]
            print('  round',r,'median first ms',median(int(x['first']) for x in data),
                  'median request ms',median(int(x['ms']) for x in data),
                  'thermal',[int(x['thermal']) for x in data])
    drill,=rows('PRESSURE25')
    check(int(drill['evictions'])>0 and drill['before']==drill['released']==buffers[-2]['bytes']
          and int(drill['before'])>0 and drill['after']==buffers[-1]['bytes']=='0'
          and int(buffers[-1]['cap'])==96<<20,'failed pressure drill')
    print('Released MiB',int(drill['released'])/2**20)


if __name__=='__main__':
    with ZipFile(Path(sys.argv[1])) as archive:
        audit(archive.read('lab.txt').decode(),archive.read('prefill.txt').decode())
