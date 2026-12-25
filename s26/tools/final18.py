"""Export one Beta 18 profile ZIP. Keep numerical differences and task scores separate."""
import argparse
import csv
import pathlib
import zipfile

ARMS = (19, 14, 15, 16, 17, 18)
ORDER = (0, 1, 5, 2, 4, 3)


def rows(text, tag):
    return [dict(item.split('=', 1) for item in line.split()[1:] if '=' in item)
            for line in text.splitlines() if line.startswith(tag + ' ')]


def export(path, data):
    if not data:
        raise ValueError('Empty table ' + str(path))
    with path.open('w', newline='') as f:
        writer = csv.DictWriter(f, sorted(set().union(*data)))
        writer.writeheader()
        writer.writerows(data)


def audit(runs, decisions):
    expected = {(kind, block, arm) for kind in range(3) for block in range(6) for arm in ARMS}
    for row in runs:
        kind, block, pos, arm, cap, n = (int(row[k]) for k in
                                        ('kind', 'block', 'pos', 'arm', 'cap', 'generated'))
        expected.remove((kind, block, arm))
        if (pos not in range(6) or ARMS[(ORDER[pos]+block)%6] != arm or
                cap != (256, 96, 192)[kind] or not 1 <= n <= cap or row['reuse'] != '0'):
            raise ValueError('Schedule or budget mismatch at ' + row['seq'])
    if expected or len(decisions) != 32 or {(int(d['id']), int(d['arm'])) for d in decisions} != {
            (i, v) for i in range(16) for v in range(2)}:
        raise ValueError('Incomplete pass')
    control = {(r['kind'], r['block']): r['outputHash'] for r in runs if r['arm']=='19'}
    for arm in ARMS:
        data = [r for r in runs if int(r['arm']) == arm]
        speed = [r for r in data if r['kind']=='0']
        rate = 1000*sum(int(r['generated'])-1 for r in speed)/sum(int(r['decode_ms']) for r in speed)
        print(arm, f'{rate:.2f} tok/s', 'short', sum(r['generated']!='256' for r in speed),
              'changed', sum(r['outputHash']!=control[r['kind'],r['block']] for r in data),
              'passed', sum(r['status']=='pass' for r in data),
              'unscored JS', sum(r['status']=='unscored' for r in data))
    for v in ('0','1'):
        data = [d for d in decisions if d['arm']==v]
        print('decision', v, 'correct', sum(d['winner']==d['label'] for d in data),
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
    if 'Structural failures: 0' not in text or 'Finished pass=final' not in text:
        raise ValueError('Stopped or failed pass. Review lab.txt before comparing.')
    audit(runs, decisions)
