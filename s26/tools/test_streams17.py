import io
import unittest
import zipfile
from streams17 import analyze, schedule, write


def fixture(bad=False):
    archive=io.BytesIO()
    lines=['LF lab v17 pass=streams build=17','Structural failures: 0','Engine initializations: 1','Hexagon chunks: 40']
    trace=[]
    sequence=[(i,a) for i in range(4) for a in (12+i%2,13-i%2)]+[(i,a) for i in range(8) for a in schedule(i)]
    for n,(i,a) in enumerate(sequence,1):
        rank=int(a in (9,11))
        lines.append(f'STREAM_RUN block={i} arm={a} seq={n} cap=256 generated=256 reuse=0 pf=4 draft=1 lru=0 layers=3900 '
                     f'decode_ms=23000 issued=90 used=60 evicted=10 pending=20 reordered={100*rank} '
                     f'gate={3+rank} skipEqual={int(a in (10,11,13))} outputHash=a{i}')
        if a>=12:
            for j in range(320):
                fp='bad' if bad and n==2 and j==319 else 'fa'
                trace.append(f'seq={n} LAB_STREAM layer={j//8} stage={j//4%2} stream={j%4} samples=200 idle=100 equal=204800 hash={fp}')
    with zipfile.ZipFile(archive,'w') as z:
        z.writestr('lab.txt','\n'.join(lines))
        z.writestr('prefill.txt','\n'.join(trace))
    archive.seek(0)
    return archive


class StreamsTest(unittest.TestCase):
    def test_valid(self):
        runs,streams=analyze(fixture())
        self.assertEqual(sum(r['measured'] for r in runs),32)
        self.assertEqual(len(streams),320)
        self.assertEqual(streams[-1]['equal_fraction'],0.5)
        self.assertEqual(streams[-1]['samples'],800)
        write(io.StringIO(),runs)

    def test_bad_stream(self):
        with self.assertRaisesRegex(ValueError,'writeback mismatch'):
            analyze(fixture(True))


if __name__=='__main__':
    unittest.main()
