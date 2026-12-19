"""Synthetic records for validating the Lab 9 parser. Never benchmark data."""
import io, struct, sys, zipfile, json, zlib
from analyze import BUDGETS,parse,summarize
def make(bad=None):
    text=['LF lab v9 pass=fixture']
    allocations=[]; samples=[]; frames=bytearray()
    n=0
    for block,mb in enumerate(BUDGETS):
        if bad=='partial' and block==6:break
        slots=mb*1048576//983052
        text.append(f"CACHE block={block}")
        for j in range(-3,64):
            n+=1
            k=j if block<4 else 63-j
            case=k//8 if j>=0 else j+3
            v=((0,1,7,2,6,3,5,4)[k%8]+case+2*min(block,7-block))%8 if j>=0 else 0
            suffix=[16,14,14,10,9,9,18,38][case]
            probs=['1 0 0','0 1 0','0 0 1'][(0,1,2,0,1,2,1,2)[case]]
            if bad=='drift' and n==5: probs='0.9 0.1 0'
            t=(block+case)%3
            cut=[18,16,14][t]
            slot=v
            if case==7 and slot in (4,5):cut=240
            if case==7 and slot==7:v=6
            mass=.9738555 if bad=='mass' and n==5 else .9900983
            hmx=int(suffix>=cut)
            if bad=='dispatch' and n==4:hmx=1-hmx
            text.append(f'seq={n} wall_ms=1 pass=9 order={j} requestedVariant={slot} variant={v} direct={v&1} pad={v&suffix&1} merged={v&2} overlap={v&4} asyncLoads=0 replay=0 depth=0 top=31 gpuForced={1-hmx} native_us=2 suffix_us=2 block={block} caseId={case} warmup={int(j<0)} requestedMiB={mb} thermalStart={t} LAB {probs} mass={mass} reuse=58 savedChat=40 hmx={hmx} hits=1 misses=1 loads=1 refs=2 slots={slots} suffix={suffix} threshold={cut} plain=0 ahead=0 hot=0 pf=2 decay=98 lru=0 fallback=0 chunk_us=1 tail_us=1 fence_us=0 rpc_us=0')
            if bad=='variant' and n==4:text[-1]=text[-1].replace('variant=0','variant=7')
            if bad=='warmup' and n==2:text[-1]=text[-1].replace('order=-2','order=-1')
            allocations.append(f'seq={n} LAB_ALLOC budgetMiB={mb} slots={slots}')
            data=b'\x01\x80\x02\x00'
            frames+=struct.pack('>IIII',0x4c464b36,n,2,zlib.crc32(data))+data
            for point in ('before','after'):
                samples.append(json.dumps(dict(seq=n,thermal=t,point=point,read_bytes=n)))
        text.append("PASS")
    if bad=='corrupt':frames[-1]^=1
    f=io.BytesIO()
    with zipfile.ZipFile(f,'w') as z:
        for name,d in [('lab.txt',text),('prefill.txt',allocations),('counters.jsonl',samples)]:z.writestr(name,'\n'.join(d))
        z.writestr('experts.bin',frames)
    return f
if __name__=='__main__':
    rows=parse(make())
    assert len(rows)==512 and all(d['valid'] for d in rows.values())
    assert len(parse(make('partial')))==384
    assert not parse(make('drift'))[0,0,1]['valid']
    drift=parse(make('mass'))
    assert sum(x['valid'] for x in drift.values())==511
    assert drift[0,7,7]['variant']==6 and drift[0,7,5]['gpuPairMassDelta']==0
    summarize(rows)
    for k in ('corrupt','dispatch','variant','warmup'):
        try:parse(make(k))
        except ValueError as e:print('Rejected',k,e)
        else:raise AssertionError('expected rejection')
    print('PASS')
