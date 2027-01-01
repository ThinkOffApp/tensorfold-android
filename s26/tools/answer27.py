"""Paired short-answer evaluation. Run with the Beta 27 results ZIP."""
from collections import Counter, defaultdict
import json
from pathlib import Path
from random import Random
from statistics import median
import sys
from zipfile import ZipFile

GROUPS = ('fact','number','steps','extract','binary','choice')


def check(ok, reason):
    if not ok:
        raise ValueError(reason)


def audit(text, trace, version=27, checks=13, last=2):
    def records(tag):
        return [json.loads(line[len(tag)+1:]) for line in text.splitlines() if line.startswith(tag+' ')]
    check(f'Finished pass=beta{version}' in text and 'Structural failures: 0' in text and
          'guards 12/12' in text and text.splitlines().count('PASS')==checks,'incomplete or failed run')
    check('Engine initializations: 1\n' in text and 'VK_HMX_FALLBACK_GPU' not in text,'engine drift')
    rows=records('QUICK27')
    probes=records('BUDGET27')
    check(len(rows)==180 and len(probes)==48,'missing samples')
    alloc=[dict(x.split('=',1) for x in line.split() if '=' in x)
           for line in trace.splitlines() if ' LAB_ALLOC ' in line]
    for i,a in enumerate(alloc,1):
        check(int(a['seq'])==i and a['slots']=='546' and a['budgetMiB']=='512','allocation drift')
    groups=defaultdict(dict)
    for x in rows:
        k=(x['group'],x['id'])
        literal = version>=29 and x['arm']==2 and x['path']=='literal' and x['direct']
        check(x['cap']==96 and (x['calls']==0 and x['ms']>=0 if literal else x['calls']>0 and x['ms']>0)
              and x['start']==last+1 and
              x['end']-last==x['calls'],'request accounting')
        last=x['end']
        check(x['arm'] not in groups[k] and x['pos']==len(groups[k]),'duplicate or out of order')
        groups[k][x['arm']]=x
        clean=x['answer'].strip().replace('**','').replace('`','').removesuffix('.').strip()
        gold=x['gold']
        right=clean==gold if gold.startswith('/') or gold=='CO2' else clean.lower()==gold.lower()
        check(right==x['right'],'grade mismatch')
    fresh=[(GROUPS[i//8],i) for i in range(48)]
    repeat=[('repeat',i) for i in range(12)]
    check(set(groups)==set(fresh+repeat),'missing cases')
    for data in groups.values():
        check(set(data)=={0,1,2} and len({(x['question'],x['gold']) for x in data.values()})==1,
              'unmatched pair')
    check(len(alloc)==last+sum(2 if x['budget'] else 1 for x in probes),'probe accounting')
    for name,keys in [('fresh',fresh)]+[(g,[k for k in fresh if k[0]==g]) for g in GROUPS]+[('repeat',repeat)]:
        base=sum(groups[k][0]['ms'] for k in keys)
        for arm in range(3):
            data=[groups[k][arm] for k in keys]
            ms=sum(x['ms'] for x in data)
            print(name,('agent','old','new')[arm], 'correct',sum(x['right'] for x in data),'/',len(keys),
                  'direct',sum(x['direct'] for x in data),'direct correct',sum(x['direct'] and x['right'] for x in data),
                  'median ms',median(x['ms'] for x in data),'total ms',ms,'saved %.1f%%'%(100*(1-ms/base)),
                  'retries',sum('fast' in x for x in data))
    data=[groups[k][2] for k in fresh]
    print('New paths',Counter(x['path'] for x in data))
    for x in data:
        if not x['right']:
            print('Miss',x['question'],repr(x['answer']),x['gold'],x['path'])
    rng=Random(27)
    def saved(sample):
        return 100*(1-sum(groups[k][2]['ms'] for k in sample)/sum(groups[k][0]['ms'] for k in sample))
    samples=sorted(saved(rng.choices(fresh,k=48)) for _ in range(4000))
    print('Paired case bootstrap 95%% range %.1f to %.1f%% (one run)'%(samples[100],samples[3899]))
    print('Targets met',dict(speed=saved(fresh)>=50,accuracy=sum(x['right'] for x in data)>=46,
                              coverage=sum(x['direct'] for x in data)>=44))
    check({(x['id'],x['budget']) for x in probes}=={(i,b) for i in range(12) for b in (0,4,8,16)},'missing budget')
    for b in (0,4,8,16):
        data=[x for x in probes if x['budget']==b]
        print('Budget',b,'correct',sum(x['scores']['choice']==x['gold'] for x in data),'/12',
              'accepted correct',sum(x['selected']>=0 and x['scores']['choice']==x['gold'] for x in data),
              'total ms',sum(x['ms'] for x in data))


if __name__=='__main__':
    with ZipFile(Path(sys.argv[1])) as z:
        audit(z.read('lab.txt').decode(),z.read('prefill.txt').decode())
