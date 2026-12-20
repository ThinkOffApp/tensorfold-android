"""TensorFold ForwardScorer adapter for upstream Callo's zero-budget text engine."""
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


class TensorFold:
    def __init__(self, bridge):
        self.bridge = bridge

    def render(self, messages):
        # TensorFold applies the model template and tokenizes in a single JNI call.
        return json.dumps(messages, ensure_ascii=False, separators=(',', ':'))

    def tokenize(self, prompt, *, add_special):
        if not add_special:
            raise ValueError('expected full prompt')
        header, values = str(self.bridge.forward(prompt)).split('|')
        tag, reuse, *ids = header.split()
        if tag != 'CALLO':
            raise ValueError('wrong backend')
        self.reuse = int(reuse)
        self.ids = tuple(map(int, ids))
        self.dist = {int(k): float(v) for k,v in (pair.split(':') for pair in values.split())}
        if len(self.dist) != 100 or not all(math.isfinite(x) and x <= 0 for x in self.dist.values()):
            raise ValueError('incomplete distribution')
        return self.ids

    def next_logprobs(self, prefix, *, top_k, id_slot=None, delimiter=None):
        if tuple(prefix) != self.ids or top_k != 100:
            raise ValueError('one answer slot per request')
        return self.dist


def decide(bridge, text, instructions, criteria):
    scorer = TensorFold(bridge)
    engine = Engine(scorer, scorer, QwenLabels(), max_depth=0, top_k=100, model_name='TensorFold-Qwen4')
    readouts = []
    result = engine.answer_request({'state': text, 'questions': {'decision': {
        'type': 'choice', 'instructions': instructions, 'criteria': json.loads(criteria)}}},
        readouts=readouts)
    row = readouts[0].readout
    return json.dumps(dict(version=VERSION, choice=result['answers']['decision']['choice'],
                           probs=row.probs, mass=row.option_mass, top=row.top_tokens[0][0],
                           passes=row.passes, tokens=row.prompt_tokens, reuse=scorer.reuse))
