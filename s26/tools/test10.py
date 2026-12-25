"""Synthetic parser tests only. Run with python3 s26/tools/test10.py."""
import io,contextlib,json,struct,zipfile,zlib
from analyze10 import parse,report,exact,LENGTH,EXPECTED,SCHEDULE

def fixture(fault=None):
    lines=['LF lab v10 synthetic'];logs=[];native=[];data=bytearray()
    seq=0
    for b,(credit,flip,order) in SCHEDULE.items():
        if fault=='partial' and b==4:break
        mb=2048 if b<16 else 2304
        slots=(mb<<20)//983052
        calls=[]
        for g in [0,8]:
            calls.append((g,-1,-1,0,-1))
            for rnd in (0,1):
                for pos in range(g,g+8):
                    calls.append((order[pos],rnd,pos,(pos&1)^rnd^flip,-1))
        if b<2:calls.extend((7,2,k,k%2,k) for k in range(1 if fault=='firstonly' else 4))
        for i,r,pos,a,probe in calls:
            seq+=1
            length=LENGTH[i]
            v=(probe%2 if probe>=0 else (7 if length<=18 else 6) if a else 0)
            threshold=240 if probe>=2 else 18
            hmx=int(length>=threshold)
            mass=.97 if b==0 and i==3 and a==1 and fault=='mass' else .99
            probs=['1 0 0','0 1 0','0 0 1'][EXPECTED[i]]
            line=(f'seq={seq} wall_ms={1000-100*a} pass=10 block={b} caseId={i} round={r} position={pos} arm={a} probe={probe} '
                  f'requestedVariant={v} requestedCredit={credit} warmup={int(r<0)} requestedMiB={mb} thermalStart=0 LAB {probs} mass={mass} '
                  f'prefix_us=5 suffix={length} refs=2 hits=1 misses=1 loads=1 slots={slots} threshold={threshold} gpuForced={1-hmx} hmx={hmx} fallback=0 '
                  f'reuse={58 if i<8 else 75} savedChat=40 direct={v&1} pad={v&length&1} merged={v&2} overlap={v&4} variant={v} uniqueCredit={credit} '
                  f'depth=0 top=31 replay=0 ahead=0 plain=0 hot=0 lru=0 pf=2 decay=98 native_us=900 tail_us=9 chunk_us=800 rpc_us=8 fence_us=7')
            if seq==3 and fault=='slot':line=line.replace('slots=2184','slots=819')
            if seq==3 and fault=='policy':line=line.replace('uniqueCredit=0','uniqueCredit=1')
            lines.append(line)
            native.append(f'seq={seq} LAB_ALLOC budgetMiB={mb} slots={slots}')
            if probe>=0:
                for layer in range(40):
                    for lane in (0,1):
                        if fault=='lane' and b==0 and probe==1 and layer==39 and lane==1:continue
                        native.append(f'seq={seq} LAB_LAYER layer={layer} lane={lane} hidden=a mixed=2 logits=3 picks={probe} gap=0.03')
            for point in ('before','after'):
                logs.append(json.dumps(dict(point=point,seq=seq,thermal=0,read_bytes=(100-credit)*int(point=='after'))))
            raw=b'\x01\x80\x02\x00'
            data+=struct.pack('>IIII',0x4c464b36,seq,2,zlib.crc32(raw))+raw
        lines.append(f'VALIDATED block={b}')
    if fault=='crc':data[-1]^=1
    f=io.BytesIO()
    with zipfile.ZipFile(f,'w') as z:
        for name,rows in [('lab.txt',lines),('counters.jsonl',logs),('prefill.txt',native)]:
            z.writestr(name,'\n'.join(rows))
        z.writestr('experts.bin',data)
    return f

def run(fault=None):
    out=io.StringIO()
    with contextlib.redirect_stderr(out):
        rows=parse(fixture(fault))
        report(rows)
    return rows,out.getvalue()
if __name__=='__main__':
    assert exact([1]*8)==2/256 and exact([1,-1]*4)==1 and exact([1]*4)==.125
    r,s=run()
    assert len(r)==576 and 'improvement confirmed' in s and 'router gaps' in s
    assert 'Complete diagnostic groups 2 of 2' in s and 'Layer diagnostics incomplete' not in s
    for f,n in [('firstonly',0),('lane',1)]:
        r,s=run(f)
        assert 'Layer diagnostics incomplete' in s and 'improvement confirmed' in s
        assert f'Complete diagnostic groups {n} of 2' in s
    for f in ('mass','partial'):
        r,s=run(f)
        assert 'not established' in s
        if f=='mass':assert sum(row['pairValid'] for row in r.values())==574
    for f in ('slot','policy','crc'):
        try:run(f)
        except ValueError:pass
        else:raise AssertionError(f)
    print('PASS exact test, 576 observations, one bad pair, partial run, wrong allocation, policy and CRC')
