"""Run against the packaged Python modules. No model weights required."""
from concurrent.futures import ThreadPoolExecutor
import json
import threading
import time
import unittest

import phone_callo as phone
from test_phone21 import Fixture


class Bridge(Fixture):
    inline = True
    urgent_calls = 0
    def urgent(self, prompt):
        self.urgent_calls += 1
        return self.forward(prompt) if self.inline else ''


def request(bridge, stop, budget=0):
    return json.loads(phone.decide(bridge,'Pick the second option','',
        '{"A":"red","B":"blue","C":"green"}',budget,stop,True))


class PriorityTest(unittest.TestCase):
    def tearDown(self):
        self.assertEqual(phone.queued(),0)
        self.assertFalse(phone.DEVICE.snapshot()['writer'])

    def test_preempt_while_owner_holds_device(self):
        with ThreadPoolExecutor(1) as pool:
            with phone.agent('held'):
                result=pool.submit(request,Bridge(),threading.Event()).result(2)
                self.assertTrue(result['preempted'])
                self.assertEqual((result['choice'],result['slot'],result['passes']),('B',0,1))
                self.assertTrue(phone.DEVICE.snapshot()['writer'])

    def test_serial_fallback(self):
        bridge=Bridge()
        bridge.inline=False
        result=request(bridge,threading.Event())
        self.assertFalse(result['preempted'])
        self.assertEqual(bridge.urgent_calls,1)
        self.assertFalse(request(bridge,threading.Event(),1)['preempted'])
        self.assertEqual(bridge.urgent_calls,1)

    def test_cancel_before_entry(self):
        stop=threading.Event()
        stop.set()
        with self.assertRaises(InterruptedError):
            request(Bridge(),stop)
        with self.assertRaises(InterruptedError):
            with phone.agent('cancelled',stop):
                self.fail('cancelled agent entered')

    def test_cancel_queued_and_release_race(self):
        bridge=Bridge()
        bridge.inline=False
        with ThreadPoolExecutor(1) as pool:
            for release in (False,True):
                stop=threading.Event()
                with phone.agent('held'):
                    job=pool.submit(request,bridge,stop)
                    deadline=time.monotonic()+2
                    while not phone.queued() and time.monotonic()<deadline:
                        time.sleep(.001)
                    self.assertEqual(phone.queued(),1)
                    stop.set()
                    if not release:
                        with self.assertRaises(InterruptedError):
                            job.result(1)
                with self.assertRaises(InterruptedError):
                    job.result(1)

    def test_cancel_during_inline(self):
        stop=threading.Event()
        class Cancel(Bridge):
            def urgent(self,prompt):
                stop.set()
                return super().urgent(prompt)
        with self.assertRaises(InterruptedError):
            request(Cancel(),stop)


if __name__=='__main__':
    unittest.main()
