"""Exercise the upstream Python paths with deterministic TensorFold transport fixtures."""
import json
import math
import time
from concurrent.futures import ThreadPoolExecutor
import unittest
import phone_callo as phone


class Fixture:
    def forward(self, prompt):
        return 'CALLO 0 12 248068 248069|' + ' '.join(
            f'{i}:{math.log(.901 if i==33 else .001)}' for i in range(100))

    def think(self, prompt, budget):
        if budget == -1:
            return 'CALLO 12 248068|system user assistant<think>'
        return self.forward(prompt).replace('248068 ', '248068 7 ') + '|' + {
            1:'limit 7', 2:'word 7 248069', 3:'eos 7 248046', 4:'word 9 248069'}[budget]


def answer(budget):
    return json.loads(phone.decide(Fixture(),'Pick the second option','',
                                   '{"A":"red","B":"blue","C":"green"}',budget))


class PhoneTest(unittest.TestCase):
    def test_closes(self):
        for budget,close in enumerate(['off','forced','natural','eos']):
            result=answer(budget)
            self.assertEqual((result['slot'],result['close'],result['choice']),(0,close,'B'))

    def test_failure_releases_slot(self):
        with self.assertRaisesRegex(ValueError,'prefixes'):
            answer(4)
        self.assertEqual(answer(2)['slot'],0)

    def test_queue(self):
        with ThreadPoolExecutor(2) as pool:
            with phone.agent('q') as slot:
                self.assertEqual(slot,1)
                job=pool.submit(answer,2)
                deadline=time.monotonic()+2
                while phone.queued()!=1 and time.monotonic()<deadline:
                    time.sleep(.01)
                self.assertEqual(phone.queued(),1)
                other=pool.submit(answer,0)
                self.assertFalse(job.done())
            self.assertEqual(job.result()['choice'],'B')
            self.assertEqual(other.result()['choice'],'B')


if __name__=='__main__':
    unittest.main()
