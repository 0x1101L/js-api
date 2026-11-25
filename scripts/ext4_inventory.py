import struct,sys,stat
p=sys.argv[1]
f=open(p,'rb'); f.seek(1024); s=f.read(1024)
u16=lambda b,o:struct.unpack_from('<H',b,o)[0]
u32=lambda b,o:struct.unpack_from('<I',b,o)[0]
assert u16(s,56)==0xef53
bs=1024<<u32(s,24); ipg=u32(s,40); isz=u16(s,88); gdsize=max(32,u16(s,254)); gdstart=(2 if bs==1024 else 1)*bs

def at(o,n):
 f.seek(o); b=f.read(n)
 if len(b)!=n: raise ValueError(('short read',o,n))
 return b

def inode(n):
 g=(n-1)//ipg; idx=(n-1)%ipg; gd=at(gdstart+gdsize*g,gdsize); table=u32(gd,8)
 return at(table*bs+idx*isz,isz)

def extents(buf):
 magic,entries,_,depth,_=struct.unpack_from('<HHHHI',buf)
 if magic!=0xf30a: raise ValueError(('bad extent',hex(magic)))
 if depth:
  for i in range(entries):
   logical,lo,hi,_=struct.unpack_from('<IIHH',buf,12+i*12)
   yield from extents(at((lo+(hi<<32))*bs,bs))
 else:
  for i in range(entries):
   logical,n,hi,lo=struct.unpack_from('<IHHI',buf,12+i*12)
   yield logical,n&0x7fff,lo+(hi<<32), bool(n&0x8000)

def content(ino):
 size=u32(ino,4)+(u32(ino,108)<<32)
 if not u32(ino,32)&0x80000: raise ValueError('non extent inode')
 result=bytearray(size)
 for logical,n,physical,unwritten in extents(ino[40:100]):
  if not unwritten:
   start=logical*bs; length=min(n*bs,size-start)
   if length>0: result[start:start+length]=at(physical*bs,length)
 return bytes(result)

def walk(n,path):
 ino=inode(n); mode=u16(ino,0); size=u32(ino,4)+(u32(ino,108)<<32)
 print(f'{n}\t{mode:o}\t{size}\t{path}')
 if stat.S_ISDIR(mode):
  data=content(ino); pos=0
  while pos+8<=len(data):
   ent,rec,nlen,typ=struct.unpack_from('<IHBB',data,pos)
   if rec<8 or pos+rec>len(data): raise ValueError(('bad directory',path,pos,rec))
   name=data[pos+8:pos+8+nlen].decode('utf8','replace')
   if ent and name not in ('.','..'): walk(ent,path.rstrip('/')+'/'+name)
   pos+=rec
walk(2,'/')
