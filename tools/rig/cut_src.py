import os
ROOT=os.path.abspath(os.path.join(os.path.dirname(__file__),'..','..'))
WORK=os.path.join(ROOT,'tools','rig','work'); os.makedirs(WORK,exist_ok=True); os.chdir(WORK)
# Шаг 1: вырезаем позы из исходника в разрешении S с тем же размещением, что и спрайты 320
from PIL import Image; import numpy as np, sys
from scipy import ndimage
S=int(sys.argv[1]) if len(sys.argv)>1 else 400
src=np.array(Image.open(os.path.join(ROOT,'art','fox_sheet.png')))
a=src[...,3]
mask=ndimage.binary_closing(a>60, iterations=3)
lab,n=ndimage.label(mask)
sizes=ndimage.sum(mask,lab,range(1,n+1))
big=[i+1 for i,s in enumerate(sizes) if s>20000]
boxes=[]
for i in big:
    sl=ndimage.find_objects((lab==i).astype(int))[0]
    boxes.append((sl[0].start,sl[0].stop,sl[1].start,sl[1].stop,i))
boxes.sort(key=lambda b:((b[0]+b[1])//2//418,(b[2]+b[3])//2))
names=['idle','blink','wave','yawn','sleep','stretch','jump','happy','sad']
for (y0,y1,x0,x1,i),nm in zip(boxes,names):
    comp=ndimage.binary_dilation(lab==i,iterations=4)
    sp=src.copy(); sp[~comp]=0; sp[sp[...,3]<12]=0
    crop=sp[y0:y1,x0:x1]; h,w=crop.shape[:2]; sc=(S*308/320)/415
    img=Image.fromarray(crop).resize((round(w*sc),round(h*sc)),Image.LANCZOS)
    can=Image.new('RGBA',(S,S),(0,0,0,0))
    can.paste(img,((S-img.width)//2,S-round(S*8/320)-img.height),img)
    can.save(f'src_{nm}.png')
