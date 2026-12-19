"""Synthetic records for validating the Lab 7 parser. Never benchmark data."""
import io, struct, sys, zipfile, json, zlib
from analyze import BUDGETS,parse,summarize
def make(bad=None):
    text=['LF lab v7 pass=fixture']
    allocations=[]; samples=[]; frames=bytearray()
    n=0
    for block,mb in enumerate(BUDGETS):
        if bad=='partial' and block==6:break
        slots=mb*1048576//983052
        for j in range(-3,12):
            n+=1
            case=j if j>=0 else j+3
            suffix=[16,14,14,10,9,9,16,18,38,16,14,14][case]
            probs=['1 0 0','0 1 0','0 0 1'][case%3]
            t=(block+case)%3
            cut=[18,16,14][t]
            hmx=int(suffix>=cut)
            if bad=='dispatch' and n==4:hmx=1-hmx
            text.append(f'seq={n} wall_ms=1 pass=7 block={block} caseId={case} warmup={int(j<0)} requestedMiB={mb} thermalStart={t} LAB {probs} mass=1.0 reuse=58 savedChat=40 hmx={hmx} hits=1 misses=1 loads=1 refs=2 slots={slots} suffix={suffix} threshold={cut} plain=0 ahead=0 hot=0 pf=2 decay=98 lru=0 fallback=0 chunk_us=1 tail_us=1 fence_us=0 rpc_us=0')
            allocations.append(f'seq={n} LAB_ALLOC budgetMiB={mb} slots={slots}')
            data=b'\x01\x80\x02\x00'
            frames+=struct.pack('>IIII',0x4c464b36,n,2,zlib.crc32(data))+data
            for point in ('before','after'):
                samples.append(json.dumps(dict(seq=n,thermal=t,point=point,read_bytes=n)))
    if bad=='corrupt':frames[-1]^=1
    f=io.BytesIO()
    with zipfile.ZipFile(f,'w') as z:
        for name,d in [('lab.txt',text),('prefill.txt',allocations),('counters.jsonl',samples)]:z.writestr(name,'\n'.join(d))
        z.writestr('experts.bin',frames)
    return f
if __name__=='__main__':
    rows=parse(make())
    assert len(rows)==96 and all(d['correct'] for d in rows.values())
    assert len(parse(make('partial')))==72
    for k in ('corrupt','dispatch'):
        try:parse(make(k))
        except ValueError as e:print('Rejected',k,e)
        else:raise AssertionError('expected rejection')
    print('PASS')
