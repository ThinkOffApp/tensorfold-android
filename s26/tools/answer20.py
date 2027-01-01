"""Audit Beta 20 or 21 without dropping failed answers or charging grading to inference."""
import argparse
import csv
import json
from pathlib import Path
from statistics import median
from zipfile import ZipFile

ORDER=((0,1,2),(1,2,0),(2,0,1),(2,1,0),(1,0,2),(0,2,1))
NAMES=('main','callo','answer-first','stop','code-first')
GROUPS=('open','choice','code')


def parse(text, prefix):
    for line in text.splitlines():
        if not line.startswith(prefix+' '):
            continue
        meta,sep,answer=line.partition(' answer=')
        tokens,_,scores=meta.partition(' scores=')
        fields=dict(pair.split('=',1) for pair in tokens.split()[1:])
        if scores:
            fields['scores']=json.loads(scores)
        if sep:
            fields['answer']=json.loads(answer)
        yield fields


def audit(text):
    beta21='Finished pass=beta21' in text
    if (not beta21 and 'Finished pass=beta20' not in text) or 'Structural failures: 0' not in text:
        raise ValueError('Incomplete run. Inspect lab.txt and UPSTREAM_START first.')
    if 'UPSTREAM_START version=0.3.2 ' not in text:
        raise ValueError('Missing pinned runtime')
    routes=list(parse(text,'UPSTREAM_ROUTE'))
    scores=list(parse(text,'UPSTREAM_SCORE'))
    turns=list(parse(text,'TURN21' if beta21 else 'TURN20'))
    if len(routes)!=24 or {int(x['id']) for x in routes}!=set(range(24)):
        raise ValueError('incomplete routing')
    if any(x['scores']['passes']!=1 or x['scores']['version']!='0.3.2' or
           x['scores']['reuse']!=59 for x in routes+scores):
        raise ValueError('unexpected Callo version, passes or prefix')
    if len(scores)!=24 or {x['seq'] for x in scores}!={x['firstSeq'] for x in turns if x['arm']=='1'}:
        raise ValueError('missing upstream turn scores')
    expected={(g,i,a) for g,arms in enumerate(((0,1,2),(0,1),(0,3,4)))
              for i in range((12,12,8)[g]) for a in arms}
    previous=26
    for row in turns:
        g,i,a,p=map(int,(row['group'],row['id'],row['arm'],row['pos']))
        expected.remove((g,i,a))
        mode=(p+i)%2 if g==1 else ((0,1,2) if g==0 else (0,3,4))[ORDER[i%6][p]]
        if (a!=mode or int(row['cap'])!=(192 if g==2 else 96)
            or int(row['firstSeq'])!=previous+1 or int(row['lastSeq'])!=previous+int(row['calls'])):
            raise ValueError('inconsistent schedule or call count')
        previous=int(row['lastSeq'])
    if expected:
        raise ValueError('missing turn')
    if beta21:
        pairs=list(parse(text,'THINK21'))
        queue=list(parse(text,'QUEUE21'))
        if len(pairs)!=24 or len(queue)!=1:
            raise ValueError('missing deliberate pairs or contention test')
        by_budget={0:[],16:[]}
        for index,row in enumerate(pairs):
            i,pos=divmod(index,2)
            budget=16*((i+pos)%2)
            previous+=2 if budget else 1
            score=row['scores']
            if (int(row['id'])!=i or int(row['pos'])!=pos or int(row['seq'])!=previous
                    or score['slot']!=0 or score['budget']!=budget or score['passes']!=1
                    or score['version']!='0.3.2' or score['generated']>budget
                    or (budget==0 and (score['generated']!=0 or score['close']!='off'))
                    or (budget and (score['generated']<=0 or score['close'] not in ('natural','forced','eos')))
                    or (score['close']=='forced' and score['generated']!=budget)):
                raise ValueError('invalid deliberate readout')
            by_budget[budget].append(row)
        q=queue[0]
        if q['agent']!='1' or q['scores']['slot']!=0 or not 0<int(q['wait_ms'])<=int(q['total_ms'])+1:
            raise ValueError('invalid slot handoff')
        print('Agent contention wait ms',q['wait_ms'],'decision including wait ms',q['total_ms'])
        for budget,rows in by_budget.items():
            print('Budget',budget,'raw correct',sum(int(x['right']) for x in rows),
                  'accepted',sum(int(x['accepted'])>=0 for x in rows),
                  'wrong accepted',sum(x['right']=='0' and int(x['accepted'])>=0 for x in rows),
                  'generated',sum(x['scores']['generated'] for x in rows),
                  'median ms',median(int(x['ms']) for x in rows))
        print('Median paired extra ms',median(int(b['ms'])-int(a['ms'])
              for a,b in zip(by_budget[0],by_budget[16])))
    return turns,routes


def report(turns,routes):
    print('Raw and guarded classifications',sum(x['raw']==x['label'] for x in routes),
          sum(x['route']==x['label'] for x in routes),'of 24')
    for g,name in enumerate(GROUPS):
        group=[x for x in turns if int(x['group'])==g]
        base={x['id']:x for x in group if x['arm']=='0'}
        for a in sorted({int(x['arm']) for x in group}):
            data=[x for x in group if int(x['arm'])==a]
            savings=[int(base[x['id']]['total_ms'])-int(x['total_ms']) for x in data]
            print(name,NAMES[a],'passed',sum(x['status']=='pass' for x in data),'of',len(data),
                  'unscored',sum(x['status']=='unscored' for x in data),
                  'total_ms',sum(int(x['total_ms']) for x in data),
                  'median saved ms',median(savings),'net saved ms',sum(savings),
                  'wins',sum(x>0 for x in savings),'tokens',sum(int(x['tokens']) for x in data))
            if a==1:
                for path in sorted({x['path'] for x in data}):
                    selected=[(x,delta) for x,delta in zip(data,savings) if x['path']==path]
                    print(' ',path,len(selected),'passed',sum(x['status']=='pass' for x,_ in selected),
                          'net saved ms',sum(delta for _,delta in selected))


if __name__=='__main__':
    ap=argparse.ArgumentParser(description=__doc__)
    ap.add_argument('zip',type=Path)
    p=ap.parse_args().zip
    with ZipFile(p) as archive:
        turns,routes=audit(archive.read('lab.txt').decode())
    report(turns,routes)
    with p.with_suffix('.turns.csv').open('w',newline='') as f:
        fields=sorted(set(turns[0])-{'answer'})
        writer=csv.DictWriter(f,fields,extrasaction='ignore')
        writer.writeheader()
        writer.writerows(turns)
