# 16-Bit Den Play feature graphic (1024x500). Usage: python fg.py <raw folder> <icon png> <out png>
import sys
from PIL import Image, ImageDraw, ImageFont, ImageFilter
R=sys.argv[1].rstrip('/')+'/'; FD='/usr/share/fonts/opentype/inter/'
f=lambda w,s: ImageFont.truetype(FD+f'Inter-{w}.otf',s)
W,H=1024,500
TOP=(26,16,48);BOT=(52,33,88);LAV=(185,167,245);CREAM=(255,244,224);WHITE=(250,246,255)
bg=Image.new('RGB',(1,H))
for y in range(H):
    t=y/(H-1); bg.putpixel((0,y),tuple(int(TOP[i]+(BOT[i]-TOP[i])*t) for i in range(3)))
img=bg.resize((W,H))
glow=Image.new('L',(W//4,H//4),0); ImageDraw.Draw(glow).ellipse((150,10,300,130),fill=90)
glow=glow.filter(ImageFilter.GaussianBlur(25)).resize((W,H))
img=Image.composite(Image.new('RGB',(W,H),(92,62,150)),img,glow)
def rmask(size,r,ss=3):
    w,h=size;m=Image.new('L',(w*ss,h*ss),0);ImageDraw.Draw(m).rounded_rectangle((0,0,w*ss-1,h*ss-1),r*ss,fill=255);return m.resize(size,Image.LANCZOS)
def shadow(x0,y0,w,h,r):
    m=Image.new('L',(W,H),0);ImageDraw.Draw(m).rounded_rectangle((x0+4,y0+14,x0+w-4,y0+h+12),r,fill=160)
    m=m.filter(ImageFilter.GaussianBlur(14)); img.paste(Image.new('RGB',(W,H),(8,4,16)),(0,0),m)
def card(src,x0,y0,w,r=22):
    h=round(src.height*w/src.width)
    shadow(x0,y0,w+12,h+12,r)
    img.paste(Image.new('RGB',(w+12,h+12),(14,9,26)),(x0,y0),rmask((w+12,h+12),r))
    img.paste(Image.new('RGB',(w+8,h+8),(78,60,120)),(x0+2,y0+2),rmask((w+8,h+8),r-2))
    img.paste(Image.new('RGB',(w+4,h+4),(14,9,26)),(x0+4,y0+4),rmask((w+4,h+4),r-4))
    img.paste(src.resize((w,h),Image.LANCZOS),(x0+6,y0+6),rmask((w,h),r-8))
lan=Image.open(R+'s039_lantern.png').convert('RGB').crop((28,0,1052,896))
bra=Image.open(R+'s027_play.png').convert('RGB').crop((860,185,1708,935))
card(lan,700,36,282)
card(bra,560,190,320)
ic=Image.open(sys.argv[2]).convert('RGB').resize((150,150),Image.LANCZOS)
shadow(56,70,150,150,34); img.paste(ic,(56,70),rmask((150,150),34))
d=ImageDraw.Draw(img)
d.text((56,250),'16-Bit Den',font=f('ExtraBold',74),fill=WHITE)
d.text((58,345),'Your 16-bit classics,',font=f('Bold',34),fill=LAV)
d.text((58,388),'all in one den',font=f('Bold',34),fill=LAV)
d.text((58,446),'No ads  ·  One-time purchase',font=f('SemiBold',24),fill=CREAM)
img.save(sys.argv[3])
