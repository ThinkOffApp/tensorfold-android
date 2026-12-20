"""Audit the Beta 22 or 23 phone ZIP. Print measured cache costs separately from loading."""
from statistics import median
from zipfile import ZipFile
from answer20 import parse, report
import sys


def audit(text):
    def check(ok, message):
        if not ok:
            raise ValueError(message)
    new='Finished pass=beta23' in text
    check((new or 'Finished pass=beta22' in text) and 'Structural failures: 0' in text, 'Incomplete pass')
    def rows(key):
        return list(parse(text,key.replace('22','23') if new else key))
    turns=rows('TURN22')
    expected={(g,i,a) for g,arms in enumerate(((0,1,2),(0,1),(0,3)))
              for i in range(8 if g==2 else 12) for a in arms}
    for r in turns:
        expected.remove(tuple(int(r[k]) for k in ('group','id','arm')))
        check(int(r['cap'])==(192 if r['group']=='2' else 96),'cap drift')
    routes=rows('UPSTREAM_ROUTE')
    check(not expected and len(routes)==24,'missing paired comparisons')
    report(turns,routes)
    think=rows('THINK22')
    check(len(think)==24,'missing thinking pairs')
    for i,row in enumerate(think):
        s=row['scores']
        check(int(row['id'])==i//2 and s['budget']==16*((i//2+i%2)%2)
              and (i<2 or s['reuse']==59),'prefix or order drift')
    adaptive=rows('ADAPT22')
    check(len(adaptive)==12,'missing adaptive answers')
    print('Fresh fast correct',sum(r['scores']['choice']==r['gold'] for r in adaptive),
          'adaptive correct',sum(int(r['right']) for r in adaptive),
          'retries',sum(int(r['retry']) for r in adaptive))
    queue=rows('QUEUE22')
    check([r['longer'] for r in queue]==['false','true'],'missing queue test')
    print('Short and long queue waits ms',[r['wait_ms'] for r in queue])
    loads=rows('LOAD22')
    samples=rows('CACHE22')
    decisions=rows('CDEC22')
    check(len(samples)==36 and len(decisions)==24 and len(loads)==6,'incomplete cache test')
    sizes=[2048,512,1024,1024,512,2048] if new else [1024,2048,1536,1536,2048,1024]
    if new:
        retry=rows('RETRY22')
        check(len(retry)==2 and len(rows('LOG22'))==24,'missing regression or log tests')
        print('Known questions (retry, correct)',[(x['retry'],x['right']) for x in retry])
    for b,size in enumerate(sizes):
        r=[x for x in samples if int(x['block'])==b]
        d=[x for x in decisions if int(x['block'])==b]
        check([(int(x['round']),int(x['task'])) for x in r]==[(i//3,i%3) for i in range(6)]
              and [int(x['task']) for x in d]==list(range(4))
              and all(int(x['mib'])==size for x in r+d+[loads[b]])
              and int(loads[b]['slots'])==size*1048576//983052,'cache schedule drift')
        if new:
            logs=[x for x in rows('LOG22') if int(x['block'])==b]
            check([int(x['probe']) for x in logs]==list(range(4)) and
                  all(int(x['mib'])==size for x in logs),'missing log probe')
            print('Log first ms before/repeat/return/repeat',[x['first'] for x in logs],
                  'correct',sum(int(x['right']) for x in logs),
                  'battery deciC',r[0]['batteryDeciC'],logs[-1]['batteryDeciC'])
        def total(k):
            return sum(int(x[k]) for x in r)
        print(size,'MiB block',b,'warmup ms',loads[b]['warm_ms'],'total ms',total('ms'),
              'median first ms',median(int(x['first']) for x in r),
              'tokens',total('tokens'),'decode ms',total('decode'),
              'hits',total('hits'),'misses',total('misses'),'decisions ms',sum(int(x['ms']) for x in d),
              'peak PSS MiB',max(int(x['pss']) for x in r)//1024,
              'min free MiB',min(int(x['free']) for x in r),'thermal',sorted({x['thermal'] for x in r}))
    for task in '012':
        if len({x['hash'] for x in samples if x['task']==task})>1:
            print('Output variation on task',task,'compare token counts before attributing speedups')


if __name__=='__main__':
    with ZipFile(sys.argv[1]) as archive:
        audit(archive.read('lab.txt').decode())
