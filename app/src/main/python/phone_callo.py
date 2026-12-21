"""On-device Callo adapter. Two logical slots share one physical TensorFold engine."""
import time
from contextlib import contextmanager, nullcontext
from callo.slots import SlotRouter, Section
from callo.think import ThinkFrame
from callo.scorer import GenResult, MMResult
import json
import math
import callo
from callo.engine import Engine
from qwen_surfaces import SETS

VERSION = callo.__version__
if VERSION != '0.3.2':
    raise RuntimeError('unexpected Callo version')


class QwenLabels:
    def get(self, labels):
        if tuple(labels) != ('A', 'B', 'C'):
            raise ValueError('unsupported label set')
        return {k: frozenset(SETS[k]) for k in labels}


ROUTER = SlotRouter(total_slots=2, s1_slots=1)
DEVICE = Section()
FRAME = ThinkFrame('</think>', '</think>', '', '', (248069,), (), (248069,))


def check(cancel):
    if cancel is not None and cancel.is_set():
        raise InterruptedError('request cancelled')


@contextmanager
def hold(section, exclusive=True, cancel=None):
    check(cancel)
    if not section.acquire(exclusive=exclusive, timeout=45, cancel=cancel):
        check(cancel)
        raise TimeoutError('TensorFold queue full')
    try:
        check(cancel)
        yield
    finally:
        section.release(exclusive=exclusive)


@contextmanager
def agent(text, cancel=None):
    check(cancel)
    decision = ROUTER.route_agent(text)
    try:
        with hold(DEVICE, cancel=cancel):
            yield decision.slot
    finally:
        if decision.slot is not None:
            ROUTER.release(decision.slot)


class TensorFold:
    def __init__(self, bridge, slot, priority=False, cancel=None):
        self.priority = priority
        self.cancel = cancel
        self.wait_ms = 0
        self.preempted = False
        self.bridge = bridge
        self.slot = slot
        self.gen = None

    def render(self, messages, *, thinking=False):
        self.request = json.dumps(messages, ensure_ascii=False, separators=(',', ':'))
        if not thinking:
            return self.request
        header, self.prompt = str(self.bridge.think(self.request, -1)).split('|', 1)
        tag, *ids = header.split()
        self.ids = tuple(map(int, ids))
        if tag != 'CALLO' or self.ids[-1] != 248068:
            raise ValueError('missing Qwen4 thinking frame')
        return self.prompt

    def unpack(self, packet):
        header, values = packet.split('|')
        tag, reuse, *ids = header.split()
        if tag != 'CALLO':
            raise ValueError('wrong backend')
        self.reuse = int(reuse)
        self.prefix = tuple(map(int, ids))
        self.dist = {int(k): float(v) for k,v in (pair.split(':') for pair in values.split())}
        if len(self.dist) != 100 or not all(math.isfinite(x) and x <= 0 for x in self.dist.values()):
            raise ValueError('incomplete distribution')

    def tokenize(self, prompt, *, add_special, parse_special=False):
        if not add_special:
            raise ValueError('expected full prompt')
        if parse_special:
            if prompt != self.prompt:
                raise ValueError('unexpected frame')
            return self.ids
        check(self.cancel)
        # Only a fast readout can run on the current owner's thread. Keep
        # Callo's slot reservation and fall back to the normal device FIFO.
        if self.priority:
            packet = str(self.bridge.urgent(prompt))
            check(self.cancel)
            if packet:
                self.preempted = True
            else:
                start = time.monotonic()
                with hold(DEVICE, cancel=self.cancel):
                    self.wait_ms = (time.monotonic() - start) * 1000
                    packet = str(self.bridge.forward(prompt))
        else:
            packet = str(self.bridge.forward(prompt))
        check(self.cancel)
        self.unpack(packet)
        return self.prefix

    def generate(self, prefix, *, n_predict, stop, sampling, id_slot, **kwargs):
        if (tuple(prefix) != self.ids or id_slot != self.slot or stop != [FRAME.tag]
                or sampling['temperature'] != 0 or not 1 <= n_predict <= 32
                or len(prefix) + n_predict + 1 > 240):
            raise ValueError('unsupported trace or context')
        start = time.monotonic()
        packet, trace = str(self.bridge.think(self.request, n_predict)).rsplit('|', 1)
        elapsed = 1000 * (time.monotonic() - start)
        self.unpack(packet)
        reason, *tokens = trace.split()
        ids = tuple(map(int, tokens))
        if (not 0 < len(ids) <= n_predict or reason not in ('limit','word','eos')
                or (reason == 'limit' and len(ids) != n_predict)
                or (reason == 'word') != (ids[-1] == 248069)):
            raise ValueError('invalid trace')
        self.gen = GenResult(ids, '', reason, len(ids), False, elapsed, None, None,
                             len(prefix) - self.reuse, self.reuse)
        return self.gen

    def next_logprobs(self, prefix, *, top_k, id_slot=None, delimiter=None):
        if tuple(prefix) != self.prefix or top_k != 100 or id_slot != self.slot:
            raise ValueError('TensorFold and Callo readout prefixes or slots differ')
        return self.dist

    def next_logprobs_cached(self, prefix, **kwargs):
        return MMResult(self.next_logprobs(prefix, **kwargs), len(prefix), None, None, None)


def decide(bridge, text, instructions, criteria, budget=0, cancel=None, priority=False):
    check(cancel)
    priority = priority and budget == 0
    if not 0 <= budget <= 32:
        raise ValueError('unsupported budget')
    start = time.monotonic()
    deliberate = budget > 0
    slot, _ = ROUTER.route_s1(deliberate=deliberate)
    try:
        physical = nullcontext() if priority else hold(DEVICE, cancel=cancel)
        with hold(ROUTER.section(slot), deliberate, cancel), physical:
            wait = round(1000 * (time.monotonic() - start), 3)
            scorer = TensorFold(bridge, slot, priority, cancel)
            engine = Engine(scorer, scorer, QwenLabels(), max_depth=0, top_k=100, model_name='TensorFold-Qwen4')
            engine.think = FRAME
            engine.think_sampling = {'temperature': 0.0}
            readouts = []
            result = engine.answer_request({'state': text, 'think_budget': budget, 'questions': {'decision': {
                'type': 'choice', 'instructions': instructions, 'criteria': json.loads(criteria)}}},
                id_slot=slot, readouts=readouts)
            check(cancel)
            row = readouts[0].readout
            return json.dumps(dict(version=VERSION, choice=result['answers']['decision']['choice'],
                                   probs=row.probs, mass=row.option_mass, top=row.top_tokens[0][0],
                                   passes=row.passes, tokens=row.prompt_tokens, reuse=scorer.reuse,
                                   slot=slot, wait_ms=round(wait+scorer.wait_ms,3), preempted=scorer.preempted, budget=budget, response=result,
                                   generated=len(scorer.gen.tokens) if deliberate else 0,
                                   close=scorer.gen.close if deliberate else 'off'))
    finally:
        ROUTER.release_s1(slot, deliberate=deliberate)


def queued():
    return DEVICE.snapshot()['queued']
