"""Demand-only replay. Layer groups protected. No token counts or chat/preload trace."""
import struct,io,zipfile,re,sys,numpy as np
def replay(file,shuffle=False):
 z=zipfile.ZipFile(file)
 b=io.BytesIO(z.read('experts.bin')); frames={}
 while h:=b.read(16):
  m,n,k,c=struct.unpack('>IIII',h)
  frames[n]=np.frombuffer(b.read(k*2),dtype='<u2')&32767
 traces=[]
 for line in z.read('lab.txt').decode().splitlines():
  if ' LAB ' not in line or not line.startswith('seq='):continue
  a=dict(re.findall(r'(\w+)=(-?\d+)',line))
  ids=frames[int(a['seq'])]; layers=ids>>8
  groups=np.split(ids,np.where(np.diff(layers)!=0)[0]+1)
  traces.append((a['block'],int(a['warmup']),int(a['caseId']),groups))
 if shuffle:
  # Reorder only measured Lab 9 demand groups into two rounds of distinct prompts.
  # Native call order affects the observed stream, so this is a sensitivity test.
  changed=[]
  for b in range(8):
   changed.extend(t for t in traces if t[0]==str(b) and t[1])
   for slot in (0,7):
    for i in range(8):
     ordered=[t for t in traces if t[0]==str(b) and not t[1] and t[2]==i]
     seq=[line for line in z.read('lab.txt').decode().splitlines() if ' LAB ' in line and f' block={b} caseId={i} ' in line and ' warmup=0 ' in line]
     if seq:changed.append(next(t for t,line in zip(ordered,seq) if f' requestedVariant={slot} ' in line))
  traces=changed
 for mb in ((2048,2304) if shuffle else (1536,2048,2304,2560)):
  for decay in (98,85,99,95,90):
   size=(mb<<20)//983052; prev=None; values=[]
   for block,warm,case,groups in traces:
    if prev!=block:
     live=np.zeros(41*256,bool);heat=np.zeros(len(live));prev=block
    misses=0
    for group in groups:
     layer=int(group[0])//256
     if layer==0:heat*=decay/100
     heat[group]+=1
     misses+=sum(~live[group])
     live[group]=True
     excess=live.sum()-size
     if excess>0:
      live[group]=False
      idx=np.flatnonzero(live)
      cost=heat[idx]/(42+((idx//256+40-layer)%41))
      live[idx[np.argpartition(cost,excess-1)[:excess]]]=False
      live[group]=True
    if not warm:values.append((case,misses))
   x=np.array(values)
   print(mb,decay,'mean',round(x[:,1].mean()),'median',np.median(x[:,1]),'first in group',round(x[x[:,0]!=np.roll(x[:,0],1),1].mean()),flush=True)
if __name__=='__main__':replay(sys.argv[1],'--shuffle' in sys.argv)
