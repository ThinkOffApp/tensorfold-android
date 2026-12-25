"""Audit the matched shared-prefix tests and show individual and aggregate timings."""
from pathlib import Path
from statistics import median
from zipfile import ZipFile
import sys
from answer20 import parse, report


def audit(text):
    def check(valid, reason):
        if not valid:
            raise ValueError(reason)
    def rows(key):
        return list(parse(text,key))
    check('Finished pass=beta24' in text and 'Structural failures: 0' in text,
          'Incomplete pass. Inspect lab.txt for FAIL or pressure.')
    turns=rows('TURN24')
    routes=rows('UPSTREAM_ROUTE')
    check(len(turns)==76 and len(routes)==24,'missing baseline')
    report(turns,routes)
    samples=rows('PREFIX24')
    check(len(samples)==26,'missing prefix probes')
    check(len(rows('INTERLEAVE24'))==2,'missing deliberate interruptions')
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
                  and int(a['reused'])>=256 and b['reused']=='0','unexpected cache state')
            pairs.append(pair)
            print(group,id_,'reused',a['reused'],'first ms on/off',a['first'],b['first'],
                  'same hash',a['hash']==b['hash'],'correct on/off',a['right'],b['right'])
        check([x['kind'] for x in data[-2:]]==['follow','follow'],'missing follow-up')
        print('group',group,'median paired savings ms',median(int(b['ms'])-int(a['ms']) for a,b in pairs),
              'seed ms',data[0]['ms'],'follow-up ms',*[r['ms'] for r in data[-2:]],
              'graded',sum(int(x['right']) for x in data),'/13')
    print('Edited prompt agreement',rows('EDIT24'))
    print('Follow-up agreement',rows('FOLLOW24'))


if __name__=='__main__':
    with ZipFile(Path(sys.argv[1])) as archive:
        audit(archive.read('lab.txt').decode())
