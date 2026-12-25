"""Read one Beta 28 through 31 lab archive. All elapsed totals include failed tasks."""
from answer27 import audit, check
from collections import Counter
import json
import sys
from zipfile import ZipFile

def report(text, trace):
    work, ops, sessions = [], [], []
    last = 2
    for line in text.splitlines():
        if line.startswith(('WORK28 ', 'OPS28 ', 'SESSION30 ')):
            row = json.loads(line.split(' ', 1)[1])
            check(row['start']==last+1 and row['end']>=row['start'], 'missing request')
            last = row['end']
            check(row['ms']>0 and (row['threshold'] in (0,75,80,85,90) if line.startswith('SESSION30 ') else row['arm'] in range(3)), 'bad measurement')
            check(row['cap']==(192 if row.get('group')=='code' else 96), 'cap drift')
            (work if line.startswith('WORK') else sessions if line.startswith('SESSION') else ops).append(row)
    version=31 if "Finished pass=beta31" in text else 30 if 'Finished pass=beta30' in text else 29 if 'Finished pass=beta29' in text else 28
    audit(text,trace,version,17 if version>=30 else 16,last)
    if version>=30:
        levels=[0,75,80,85,90]
        check(Counter((x['id'],x['threshold']) for x in sessions)==
              Counter((i,t) for i in range(4) for t in levels),'missing MCP trials')
        for t in levels:
            data=[x for x in sessions if x['threshold']==t]
            print('MCP',t or 'agent','passed',sum(x['passed'] for x in data),'/4',
                  'fixed',sum(x['result'].endswith('tests=2 failed=0') for x in data),'ms',sum(x['ms'] for x in data),'retries',sum('fast' in x for x in data),
                  'agent calls for patch',sum(x['fallback'] for x in data))
        for a in range(3):
            js=[x for x in work if x['group']=='code' and x['arm']==a]
            print('JS',a,'raw/normalized',sum(x['raw']=='pass' for x in js),
                  sum(x['status']=='pass' for x in js))
    shell=[r for r in work if r['group']=='shell']
    code=[r for r in work if r['group']=='code']
    check(len(work)==60, 'incomplete workload')
    for rows, ids in [(shell,range(12)),(code,[0,3,7,5,8,9,10,18]),(ops,range(16,24))]:
        check(Counter((r['id'],r['arm']) for r in rows)==Counter((i,a) for i in ids for a in range(3)), 'missing pairs')
    for r in shell:
        steps=r['steps']
        check(len(steps)==3 and sum(s['calls'] for s in steps)==r['end']-r['start']+1,'shell accounting')
        check((steps[0]['pick']==int(r['first'])-1 and steps[2]['pick']==0 and r['fixed'])==(r['status']=='pass'),'grade')
    for name, rows in [('plain', [x for x in shell if x['id']<6]),('verbose',[x for x in shell if x['id']>=6]),
                       ('shell',shell),('HumanEval',code),('combined',work),('operations',ops)]:
        base=sum(x['ms'] for x in rows if x['arm']==0)
        for a in range(3):
            data=[x for x in rows if x['arm']==a]
            ms=sum(x['ms'] for x in data)
            passed=sum(x.get('right',x.get('status')=='pass') for x in data)
            print(name,a,passed,'/',len(data),'%.2fs %.1f%% saved'%(ms/1000,100-100*ms/base),
                  '%.2fs per success'%(ms/1000/passed) if passed else 'no successes')
            if name=='shell':
                print('  fixed',sum(x['fixed'] for x in data),'read/patch/verify ms',
                      [sum(x['steps'][k]['ms'] for x in data) for k in range(3)],
                      Counter(s['path'] for x in data for s in x['steps']))
    for arm in (1,2):
        for group in (shell,code,work):
            paired={(r['group'],r['id']) for r in group if r['arm']==0 and r['status']=='pass'} & {
                (r['group'],r['id']) for r in group if r['arm']==arm and r['status']=='pass'}
            times=[sum(r['ms'] for r in group if r['arm']==a and (r['group'],r['id']) in paired) for a in (0,arm)]
            print('Both passed', 'shell' if group is shell else 'code' if group is code else 'combined',
                  arm,len(paired),times,'ms')

if __name__=='__main__':
    with ZipFile(sys.argv[1]) as z:
        report(z.read('lab.txt').decode(),z.read('prefill.txt').decode())
