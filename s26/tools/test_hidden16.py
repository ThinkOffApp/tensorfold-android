"""Complete synthetic matrix for testing the report reader without a phone."""
import contextlib
import io
import itertools
import struct
import unittest
import zipfile
import zlib
from hidden16 import FIXTURES, FRONT, MATRIX, MODES, analyze, group_arms


def fixture(omit=False):
    profile=io.BytesIO()
    native=io.StringIO()
    log=io.StringIO()
    keys=io.BytesIO()
    log.write("LF lab v16 pass=hidden build=16\n")
    seq=0
    for rep,i,cal in itertools.product(range(2),FIXTURES,range(4)):
        cut,n=FIXTURES[i]
        for arm in sorted(group_arms(i,cal,False)):
            seq+=1
            if omit and seq==2:
                continue
            v=arm%4 if arm<8 else (3 if arm==11 else 1)
            batch=arm not in (4,6,7,9,11)
            key=b'\x01\x00'
            keys.write(struct.pack('>IIII',0x4c464b36,seq,1,zlib.crc32(key))+key)
            log.write(f'seq={seq} kind=16 id={i} rep={rep} cal={cal} arm={arm} probe={v} cap=96 requestedMiB=2048 '
                      f'LAB 1 0 0 mass=1 refs=1 misses=0 slots=2184 suffix={n} reuse={cut} depth=0 top=32 '
                      f'hmx={int(v<2)} gpuForced={int(v>=2)} fallback=0 replay=0 variant={v%2} direct={v%2} pad={v%2*(n%2)}\n')
            def emit(s):
                native.write(f'seq={seq} LAB_{s}\n')
            if arm in MATRIX:
                emit(f'WOUT mask={MATRIX.index(arm)}')
            if arm in (10,11):
                emit('PAD changed=1')
            for lane in range(2 if i==7 else 1):
                emit(f'INPUT lane={lane} emb={4 if i==7 and lane==0 else cal}')
                for stage in (0,1):
                    emit(f'BLOCK lane={lane} stage={stage} parts='+('0,'*(128 if stage==0 else 32)))
                emit(f'ROUTER lane={lane} scores='+'00'*1024)
                for layer in range(40):
                    changed=int(arm==8 and layer==13)
                    emit(f'LAYER lane={lane} layer={layer} hidden=a mixed=b logits=c picks=d members={changed}')
                if arm>=4:
                    row=lane+((n-2+n%2) if batch else 0)
                    emit(f'FRONT lane={lane} mode={MODES[arm]} row={row} hmx={int(batch)} replicated=1 '+
                         ' '.join(k+'=0' for k in FRONT))
                    for j in range(4):
                        emit(f'HIDDEN lane={lane} stream={j} gateBits=16256 changed=0 bad=0 maxAbs=0 rms=0 '
                             'mismatch=0 touched=0 roundedAway=0 zeroProduct=2048')
    with zipfile.ZipFile(profile,'w') as z:
        z.writestr('lab.txt',log.getvalue())
        z.writestr('prefill.txt',native.getvalue())
        z.writestr('experts.bin',keys.getvalue())
    profile.seek(0)
    return profile


class HiddenTest(unittest.TestCase):
    def test_matrix(self):
        with contextlib.redirect_stderr(io.StringIO()):
            rows,streams=analyze(fixture(),io.StringIO(),io.StringIO())
        self.assertEqual(len(streams),1920)
        self.assertEqual({s['gate'] for s in streams},{1.0})
        for name in ('qkv','z','out'):
            self.assertEqual(sum(r['contrast']==name for r in rows),128)
        for r in rows:
            if r['contrast']=='out':
                self.assertEqual(r['firstSet'],13 if r['armB']==8 else '')

    def test_missing(self):
        with self.assertRaisesRegex(ValueError,'incomplete matrix'):
            analyze(fixture(omit=True),io.StringIO())


if __name__=='__main__':
    unittest.main()
