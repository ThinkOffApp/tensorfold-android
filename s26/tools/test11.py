"""Test synthetic Android runner output and reject malformed profiles."""
import contextlib,io,sys,zipfile
from analyze11 import analyze

def run(data):
    log=io.StringIO()
    with contextlib.redirect_stderr(log):
        rows=analyze(data)
    return rows,log.getvalue()

if __name__=='__main__':
    rows,log=run(sys.argv[1])
    assert len(rows)>330 and 'first different membership' in log and 'PASS structural' in log
    with zipfile.ZipFile(sys.argv[1]) as z:
        contents={name:z.read(name) for name in z.namelist()}
    for file,old,new in [
        ('prefill.txt',b'layer=39 lane=1',b'layer=40 lane=1'),
        ('prefill.txt',b'expertSubsetKiB=1258009',b'expertSubsetKiB=2096665'),
        ('lab.txt',b'raw=0',b'raw=2'),
        ('lab.txt',b'reloads=0',b'reloads=1'),
        ('lab.txt',b'threshold=240',b'threshold=14'),
        ('lab.txt',b'ioMode=0',b'ioMode=1'),
        ('lab.txt',b'verification=1',b'verification=0'),
        ('lab.txt',b'generated=512',b'generated=0'),
        ('lab.txt',b'cap=512',b'cap=96'),
        ('lab.txt',b'policy=0 first=',b'policy=9 first='),
        ('lab.txt',b'arm=0 pf=2',b'arm=0 pf=0'),
        ('experts.bin',b'\x01\x80',b'\x00\x80')
    ]:
        data=io.BytesIO()
        assert old in contents[file],old
        with zipfile.ZipFile(data,'w') as z:
            for key,value in contents.items():
                z.writestr(key,value.replace(old,new,1) if key==file else value)
        try:run(data)
        except ValueError:pass
        else:raise AssertionError(old)
    print('PASS simulated runner, paired decision trials, 24 probes, recovery and 12 corruptions')
