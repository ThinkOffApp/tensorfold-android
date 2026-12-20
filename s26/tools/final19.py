"""Audit one Beta 19 profile ZIP and export its two paired tables."""
import argparse
import pathlib
import zipfile
from final18 import rows, export

MODES = {19: "Fidelity", 18: "Adaptive", 16: "Performance"}
ORDER = [(19,18,16), (18,16,19), (16,19,18), (16,18,19), (18,19,16), (19,16,18)]
TASKS = (0,3,7,5,8,9,10,18)


def audit(runs, decisions):
    expected = {(kind, block, arm) for kind, size in enumerate((6,6,8))
                for block in range(size) for arm in MODES}
    for r in runs:
        kind, block, pos, arm, cap, n, task = (int(r[k]) for k in
            ('kind','block','pos','arm','cap','generated','task'))
        if (kind, block, arm) not in expected:
            raise ValueError('Duplicate or unexpected measurement ' + r['seq'])
        expected.remove((kind, block, arm))
        if (pos not in range(3) or ORDER[block%6][pos] != arm or
                task != (TASKS[block] if kind == 2 else block) or
                cap != (256,96,192)[kind] or not 1 <= n <= cap or r['reuse'] != '0'):
            raise ValueError('Schedule or budget mismatch at ' + r['seq'])
    if expected or len(decisions) != 48 or {(int(d['id']),int(d['arm'])) for d in decisions} != {
            (i,v) for i in range(24) for v in range(2)} or any(d['reuse']!='87' for d in decisions):
        raise ValueError('Incomplete paired pass or cold prefix')
    for arm, name in MODES.items():
        articles, shell, code = [[r for r in runs if int(r['arm'])==arm and int(r['kind'])==k]
                                 for k in range(3)]
        rate = 1000*sum(int(r['generated'])-1 for r in articles)/sum(int(r['decode_ms']) for r in articles)
        print(name, f'{rate:.2f} tok/s', 'short', sum(r['generated']!='256' for r in articles),
              'PID order', sum(int(r['pidOrder']) for r in shell),
              'format', sum(int(r['pidFormat']) for r in shell),
              'both', sum(r['status']=='pass' for r in shell),
              'JS', sum(r['status']=='pass' for r in code),
              'unscored JS', sum(r['status']=='unscored' for r in code))
    for arm in ('0','1'):
        data = [d for d in decisions if d['arm']==arm]
        print('decision', arm, 'raw', sum(d['winner']==d['label'] for d in data),
              'guarded', sum(d['route']==d['label'] for d in data),
              'false direct', sum(d['route']=='0' and d['label']!='0' for d in data),
              'total ms', sum(int(d['total_ms']) for d in data))


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('profile', type=pathlib.Path)
    p = parser.parse_args().profile
    with zipfile.ZipFile(p) as z:
        text = z.read('lab.txt').decode()
    runs, decisions = rows(text, 'FINAL_RUN'), rows(text, 'FINAL_DECISION')
    export(p.with_suffix('.runs.csv'), runs)
    export(p.with_suffix('.decisions.csv'), decisions)
    if 'Structural failures: 0' not in text or 'Finished pass=beta19' not in text:
        raise ValueError('Stopped or failed pass. Review lab.txt before comparing.')
    audit(runs, decisions)
