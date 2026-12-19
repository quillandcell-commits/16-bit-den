import sys,os
from PIL import Image
OUT=sys.argv[1]; files=sorted(f for f in os.listdir(OUT) if f[:2].isdigit())
TH=480; g=16
row=[[],[]]
for i,f in enumerate(files): row[i//4].append(f)
def wd(f): im=Image.open(OUT+'/'+f); return round(im.width*TH/im.height)
W=max(sum(wd(f) for f in r)+g*(len(r)+1) for r in row)
sheet=Image.new('RGB',(W,2*TH+3*g),(230,230,236))
for ri,r in enumerate(row):
    x=g
    for f in r:
        im=Image.open(OUT+'/'+f).convert('RGB'); w=wd(f)
        sheet.paste(im.resize((w,TH),Image.LANCZOS),(x,g+ri*(TH+g))); x+=w+g
sheet.save(sys.argv[2])
