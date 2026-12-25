"""Check Beta 26 cancellation, scheduling, accuracy, expert and checkpoint budgets."""
from pathlib import Path
from zipfile import ZipFile
import sys
from answer20 import parse
from answer25 import audit as pool_audit


def interruptions(text, trace):
    def check(condition, message):
        if not condition:
            raise ValueError(message)

    def native(key):
        return [dict(field.split('=', 1) for field in line.split() if '=' in field)
                for line in trace.splitlines() if ' ' + key + ' ' in line]

    queued, cancelled = parse(text, 'CANCEL26')
    check(queued['phase'] == 'queue' and queued['removed'] == 'true'
          and queued['calls'] == queued['queued'] == '0', 'cancelled waiter ran')
    aborted, = native('LAB_ABORT')
    check(cancelled['phase'] == 'prefill' and cancelled['first'] == '-1'
          and cancelled['entries'] == '0' and cancelled['seq'] == aborted['seq']
          and cancelled['after_layers'] == aborted['after_layers']
          and 1 <= int(aborted['after_layers']) < 40, 'missing layer stop')
    print('Cancellation ms, queue and prefill', queued['ms'], cancelled['ms'],
          'after layers', aborted['after_layers'])
    samples = list(parse(text, 'RESUME26'))
    yields = native('LAB_YIELD')
    check(len(samples) == len(yields) == 2, 'missing priority readouts')
    for phase, sample, event in zip('PD', samples, yields):
        check(sample['seq'] == event['seq'] and phase == event['phase'] ==
              sample['actual'] == sample['phase'], 'missed preemption')
        check(sample['equal'] == sample['decision'] == 'true'
              and sample['tokens'] == sample['control_tokens']
              and sample['scores']['preempted'] and sample['scores']['passes'] == 1,
              'answer or routing drift')
        check(int(event['bytes']) > 0 and int(event['ns']) > 0, 'missing state')
        if phase == 'P':
            check(int(event['pos']) == 128, 'prefill missed first slice')
        native_ms = int(event['ns']) / 1e6
        print(phase, 'baseline ms', sample['base_ms'], 'interrupted ms', sample['total_ms'],
              'priority total ms', sample['priority_ms'], 'native ms', round(native_ms, 1),
              'scratch MiB', round(int(event['bytes']) / 2**20, 2))


def audit(text, trace):
    if 'pass=beta26 ' not in text:
        raise ValueError('Use Share Beta 26 results. Received ' + text.splitlines()[0])
    interruptions(text, trace)
    pool_audit(text, trace, version=26, checks=46)


if __name__ == '__main__':
    with ZipFile(Path(sys.argv[1])) as archive:
        audit(archive.read('lab.txt').decode(), archive.read('prefill.txt').decode())
