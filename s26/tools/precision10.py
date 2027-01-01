"""Synthetic sensitivity study, not a hardware emulator. Requires numpy."""
import numpy as np
rng=np.random.default_rng(1009)
def bf(x):
    i=x.astype(np.float32).view(np.uint32)
    return ((i+0x7fff+((i>>16)&1))&np.uint32(0xffff0000)).view(np.float32)
def half(x):
    return x.astype(np.float16).astype(np.float32)
def top8(x):
    return np.sort(np.argpartition(x,-8,axis=1)[:,-8:],axis=1)
# One toy linear projection into 256 synthetic expert logits. Compare
# matched operands with a different partial-sum precision every 512 terms.
for k in (1024,2048,4096):
    counts=np.zeros((3,2),dtype=int)
    for rep in range(64):
        w=(rng.integers(-8,8,(k,256)).astype('f')*rng.uniform(.5,1.5,(k//32,256)).repeat(32,0).astype('f'))/(4.6*np.sqrt(np.float32(k)))
        x=bf(rng.normal(size=(256,k)))
        w=half(w)
        ref=x@w
        accum=np.zeros_like(ref)
        for j in range(0,k,512):
            accum=half(accum+half(x[:,j:j+512]@w[j:j+512]))
        base=bf(ref)
        margin=np.sort(base,axis=1)[:,-8]-np.sort(base,axis=1)[:,-9]
        for i,mask in enumerate([margin==0,(margin>0)&(margin<=.02),margin>.02]):
            counts[i]+=[mask.sum(),(mask & (top8(base)!=top8(bf(accum))).any(1)).sum()]
    print(k,'[samples, changed top8] tied, small gap, larger gap',counts.tolist(),flush=True)
