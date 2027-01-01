import json
import unittest
from answer20 import audit, ORDER


def fixture():
    scores = json.dumps({'version':'0.3.2','passes':1,'reuse':59})
    log=['UPSTREAM_START version=0.3.2 start_ms=200']
    for i in range(24):
        log.append(f'UPSTREAM_ROUTE id={i} raw=1 route=1 label=1 scores={scores}')
    seq=27
    for g,n in enumerate((12,12,8)):
        for i in range(n):
            arms=ORDER[i%6] if g==0 else [i%2,1-i%2] if g==1 else [(0,3,4)[k] for k in ORDER[i%6]]
            for p,a in enumerate(arms):
                if a==1:
                    log.append(f'UPSTREAM_SCORE seq={seq} scores={scores}')
                calls=2 if a==1 and g==0 else 1
                log.append(f'TURN20 group={g} id={i} arm={a} pos={p} firstSeq={seq} lastSeq={seq+calls-1} '
                           f'calls={calls} cap={192 if g==2 else 96} status=wrong answer="sample answer a=b"')
                seq+=calls
    return '\n'.join(log+['Finished pass=beta20','Structural failures: 0'])


class TestAudit(unittest.TestCase):
    def test_complete(self):
        turns,routes=audit(fixture())
        self.assertEqual((len(turns),len(routes)),(84,24))
        self.assertEqual(turns[0]['answer'],'sample answer a=b')

    def test_fails_closed(self):
        for old,new in [('cap=192','cap=512'),('UPSTREAM_SCORE ','MISSING '),('0.3.2','0.2.0'),
                        ('firstSeq=27','firstSeq=29'),('Structural failures: 0','Structural failures: 1')]:
            with self.assertRaises(ValueError):
                audit(fixture().replace(old,new,1))


if __name__=='__main__':
    unittest.main()
