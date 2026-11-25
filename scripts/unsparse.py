import struct,sys
src,dst=sys.argv[1:]
with open(src,'rb') as f,open(dst,'xb') as out:
 h=f.read(28); magic,major,minor,fh,ch,bs,blocks,chunks,checksum=struct.unpack('<I4H4I',h)
 assert magic==0xed26ff3a and major==1 and fh>=28 and ch>=12
 f.seek(fh); count=0
 for i in range(chunks):
  hdr=f.read(ch); typ,_,size,total=struct.unpack_from('<2H2I',hdr); n=size*bs; payload=total-ch
  if typ==0xcac1:
   assert payload==n
   while n:
    b=f.read(min(n,1048576)); assert b;out.write(b);n-=len(b)
  elif typ==0xcac2:
   assert payload==4; pattern=f.read(4)
   for _ in range(n//4):out.write(pattern)
  elif typ==0xcac3:
   assert payload==0; out.seek(n,1)
  elif typ==0xcac4:
   assert payload==4 and size==0;f.read(4)
  else:raise ValueError(hex(typ))
  count+=size
 assert count==blocks
 out.truncate(blocks*bs)
 print('blocks',blocks,'block_size',bs,'chunks',chunks,'bytes',blocks*bs)
