"""Шаг 2: режет сидящего лисёнка на слои рига и генерирует RigData.kt.
Запуск: python3 tools/rig/cut_src.py 400 && python3 tools/rig/build_rig.py"""
import os
ROOT=os.path.abspath(os.path.join(os.path.dirname(__file__),'..','..'))
WORK=os.path.join(ROOT,'tools','rig','work'); os.makedirs(WORK,exist_ok=True); os.chdir(WORK)
from PIL import Image, ImageDraw, ImageFilter
import numpy as np, cv2, json
from scipy import ndimage
S=400
im=Image.open('src_idle.png').convert('RGBA'); A=np.array(im).astype(np.float32)
H,W=A.shape[:2]; alpha=A[...,3]/255
yy,xx=np.mgrid[0:H,0:W].astype(np.float32)
def polymask(poly,blur=0.8):
    m=Image.new('L',(W,H),0); ImageDraw.Draw(m).polygon(poly,fill=255)
    if blur: m=m.filter(ImageFilter.GaussianBlur(blur))
    return np.array(m).astype(np.float32)/255
def interp_curve(pts,x):
    px=[p[0] for p in pts]; py=[p[1] for p in pts]; return np.interp(x,px,py)

# ---------- уши ----------
EAR_L_OUT=[(68,16),(86,18),(112,34),(142,58),(156,77),(131,100),(106,124),(86,144),(66,152),(55,120),(50,70),(56,28)]
EAR_L_FULL=EAR_L_OUT[:4]+[(160,82),(150,100),(128,124),(104,148),(84,164),(62,162)]+EAR_L_OUT[9:]
EAR_R_OUT=[(212,72),(240,56),(282,46),(323,40),(330,60),(326,100),(313,136),(299,160),(286,176),(270,150),(250,116),(225,88)]
EAR_R_FULL=[(206,74),(240,56),(282,46),(323,40),(330,60),(326,100),(313,136),(299,160),(284,182),(262,160),(240,124),(214,96),(204,84)]
EAR_L_PIV=(112,118); EAR_R_PIV=(255,128)
mEarLout=np.clip(ndimage.grey_dilation(polymask(EAR_L_OUT),size=(7,7)),0,1); mEarRout=np.clip(ndimage.grey_dilation(polymask(EAR_R_OUT),size=(7,7)),0,1)
mEarL=polymask(EAR_L_FULL); mEarR=polymask(EAR_R_FULL)

# ---------- голова / тело / хвост ----------
HB=[(0,196),(40,200),(50,206),(80,228),(110,243),(150,252),(190,252),(230,248),(260,238),(280,224),(300,214),(400,214)]
hb=interp_curve(HB,xx)
outside=(((xx<106)|((xx>266)&(yy<232)))&(yy<262)).astype(np.float32)
wHead=np.maximum(np.clip((hb+4-yy)/8,0,1),outside)*(xx<300)
earRem=np.maximum(mEarLout,mEarRout)
mHead=alpha*wHead*(1-earRem)
# меховая подкладка под ушами: голова получает закруглённый край там, где были уши
core=(mHead>0.5)
dcore=ndimage.distance_transform_edt(~core)
PAD=10.0
pad=(earRem>0.05)&(dcore<PAD)&(alpha>0.3)
padA=np.clip(1-dcore/PAD,0,1)**1.3*0.97
TAIL=[(256,378),(245,306),(265,244),(312,222),(362,240),(367,328),(330,378)]
TAIL_ROOT=(269,358)
mTailP=polymask(TAIL,0.9); mTailP=np.clip((mTailP-0.25)*2,0,1)
B=(mTailP<0.5)&(alpha>0.5)
dB=ndimage.distance_transform_edt(~B)
keep=np.clip((22-dB)/8,0,1)
dist=np.hypot(xx-TAIL_ROOT[0],yy-TAIL_ROOT[1])
wTail=np.clip((dist-12)/24,0,1)*mTailP*(1-keep)
# тело: всё ниже головы + скрытая под подбородком зона (чтобы при движении головы не было дыр)
hidden=((yy>hb-30)&(yy<=hb+4)&(xx>112)&(xx<258)).astype(np.float32)
mBodyBase=np.where(yy>hb-4,1.0,0.0)*(1-outside)
mBody=alpha*np.maximum(mBodyBase,hidden)*(1-wTail)
mTail=alpha*mTailP

def eye_fit(box):
    x0,y0,x1,y1=box
    sub=A[y0:y1,x0:x1]; lum=sub[...,:3].mean(-1)
    m=((lum<95)&(sub[...,3]>200)).astype(np.uint8)
    m=ndimage.binary_fill_holes(ndimage.binary_closing(m,iterations=2)).astype(np.uint8)
    lab,n=ndimage.label(m); sz=ndimage.sum(m,lab,range(1,n+1)); k=np.argmax(sz)+1
    cnts,_=cv2.findContours((lab==k).astype(np.uint8),cv2.RETR_EXTERNAL,cv2.CHAIN_APPROX_NONE)
    (cx,cy),(a,b),ang=cv2.fitEllipse(max(cnts,key=len))
    return (cx+x0,cy+y0,a/2,b/2,ang)
EYE_L=eye_fit((93,140,151,201)); EYE_R=eye_fit((184,154,245,214))
print('eyes',EYE_L,EYE_R)
def ellmask(e,grow=0.0,blur=0.7):
    cx,cy,a,b,ang=e
    m=np.zeros((H,W),np.uint8); cv2.ellipse(m,((cx,cy),(2*(a+grow),2*(b+grow)),ang),255,-1,cv2.LINE_AA)
    return cv2.GaussianBlur(m.astype(np.float32),(0,0),blur)/255 if blur else m.astype(np.float32)/255
SOCKET=np.array([38,22,16],np.float32)

layers={}
def save(name,rgb,a):
    out=np.dstack([rgb.clip(0,255),(a*255).clip(0,255)]).astype(np.uint8)
    ys,xs=np.where(out[...,3]>2); x0,x1,y0,y1=max(xs.min()-2,0),min(xs.max()+3,W),max(ys.min()-2,0),min(ys.max()+3,H)
    Image.fromarray(out[y0:y1,x0:x1]).save(f'layers/rig_{name}.png')
    layers[name]=[int(x0),int(y0),int(x1-x0),int(y1-y0)]
import os; os.makedirs('layers',exist_ok=True)
rgb=A[...,:3].copy()

# тело: под подбородком — лёгкая тень (видна, когда голова приподнимается)
bodyRGB=rgb.copy()
srcy=np.clip(2*hb-yy+6,0,H-1).astype(int)
hz=(yy<hb+2)&(hidden>0)
src=rgb[srcy,xx.astype(int)]; srca=alpha[srcy,xx.astype(int)]
okm=hz&(srca>0.95)
bodyRGB[okm]=src[okm]
chest=np.median(rgb[(yy>260)&(yy<300)&(xx>140)&(xx<220)&(alpha>0.95)],0)
bad=hz&(srca<=0.95)
bodyRGB[bad]=chest
occl=np.clip((yy-(hb-30))/30,0,1); sh=(1-occl)*0.0+np.where(yy<hb,0.18*np.clip((yy-(hb-30))/30,0,1)*(xx>112)*(xx<262),0)
bodyRGB*= (1-sh)[...,None]
# тень у корня хвоста (подложка)
bodyRGB*= (1-mTailP*keep*0.22)[...,None]
# ---------- передняя лапа (левая для зрителя) — отдельный слой ----------
# Сама лапа: от плеча (плавно уходит в грудь) до стопы.
PAW_POLY=[(108,288),(164,288),(165,330),(167,348),(168,372),(167,391),(126,391),(122,378),(128,360),(118,345),(110,322)]
mPaw=np.clip(alpha*1.03,0,1)*polymask(PAW_POLY,0.7)*np.clip((yy-289)/9,0,1)
# Что за ней: бедро и задняя лапа. Берём мех правого бока зеркально (сжав по ширине, чтобы не
# захватить вторую переднюю лапу) и чуть затеняем — под поднятой лапой тень.
BEHIND=[(104,288),(166,288),(167,330),(170,350),(176,372),(175,392),(104,392)]
region=np.clip(ndimage.grey_dilation(polymask(BEHIND,1.5),size=(5,5)),0,1)*np.clip((yy-298)/18,0,1)*np.clip((xx-100)/10,0,1)
region=region*np.clip(ndimage.grey_dilation(polymask(PAW_POLY,0.7),size=(5,5)),0,1)   # менять только то, что закрыто лапой
bsx=np.clip(np.where(xx<110,255+(110-xx),255-(xx-110)*(43/66)),0,W-1).astype(int)
bsrc=bodyRGB[yy.astype(int),bsx]; bsrcA=np.clip(alpha[yy.astype(int),bsx]*1.03,0,1)
bodyRGB=bodyRGB*(1-region[...,None])+bsrc*0.84*region[...,None]
mBody=mBody*(1-region)+np.minimum(bsrcA,alpha)*region   # не выходить за исходный силуэт
save('body',bodyRGB,mBody)
# край силуэта у исходника светлый (ореол от фона): когда поднятая лапа ложится на мех,
# он виден светлой каймой. Перекрашиваем край в цвет меха изнутри и делаем его мягче.
inside=alpha>0.9
dIn=ndimage.distance_transform_edt(inside)
edge=(dIn<3.5)&(mPaw>0.01)
pawRGB=rgb.copy()
inpE=cv2.inpaint(np.clip(rgb,0,255).astype(np.uint8),(dIn<3.5).astype(np.uint8)*255,4,cv2.INPAINT_TELEA).astype(np.float32)
pawRGB[edge]=inpE[edge]*0.9
mPaw=np.where(edge,mPaw*np.clip(dIn/3.5,0,1)**0.7,mPaw)
save('paw',pawRGB,mPaw)
# ---------- вторая передняя лапа (в центре) ----------
PAWB_POLY=[(167,290),(211,290),(213,330),(211,350),(211,372),(209,393),(167,393),(166,372),(167,350),(166,330)]
mPawB=np.clip(alpha*1.03,0,1)*polymask(PAWB_POLY,0.7)*np.clip((yy-291)/9,0,1)
# за ней — живот и внутренняя сторона бедра в тени; снизу между лапами просвет (видна тень на земле)
BEHINDB=[(164,288),(210,288),(211,330),(210,372),(209,394),(163,394),(163,330)]
regB=np.clip(ndimage.grey_dilation(polymask(BEHINDB,1.2),size=(3,3)),0,1)*np.clip((yy-298)/18,0,1)
# справа внизу за лапой начинается задняя лапа — её оставляем как есть
regB=regB*np.where(yy>352,np.clip((208-xx)/3,0,1),1.0)
regB=regB*np.clip(ndimage.grey_dilation(polymask(PAWB_POLY,0.7),size=(5,5)),0,1)
srcB=bodyRGB[yy.astype(int),np.clip(xx+40,0,248).astype(int)]
belly=np.clip((368-4*((xx-189)/24)**2-yy)/5,0,1)
bodyB=bodyRGB*(1-regB[...,None])+srcB*0.78*regB[...,None]
mBodyB=mBody*(1-regB)+np.minimum(belly,alpha)*regB
edgeB=(dIn<3.5)&(mPawB>0.01)
pawBRGB=rgb.copy(); pawBRGB[edgeB]=inpE[edgeB]*0.9
mPawB=np.where(edgeB,mPawB*np.clip(dIn/3.5,0,1)**0.7,mPawB)
save('body',bodyB,mBodyB)
save('paw_b',pawBRGB,mPawB)
save('tail',rgb,mTail)
save('ear_l',rgb,alpha*mEarL)
save('ear_r',rgb,alpha*mEarR)
# голова: глазницы залиты тёмным
headRGB=rgb.copy()
inp=cv2.inpaint(np.clip(rgb,0,255).astype(np.uint8),(pad|(~core&(dcore<PAD+3))).astype(np.uint8)*255,6,cv2.INPAINT_TELEA).astype(np.float32)
headRGB[pad]=inp[pad]*0.94
mHead=np.where(pad,np.maximum(mHead,padA),mHead)
for e in (EYE_L,EYE_R):
    m=ellmask(e,0.5)
    headRGB=headRGB*(1-m[...,None])+SOCKET*m[...,None]
save('head',headRGB,mHead)
# глаза
# блики роговицы вырезаем из глаза: риг рисует их отдельно, неподвижными относительно головы
# (у живого глаза отражение света стоит на месте, а радужка двигается под ним)
CATCH={'eye_l':(138.6,167.5,3.4),'eye_r':(217.4,177.9,3.8)}
for nm,e in (('eye_l',EYE_L),('eye_r',EYE_R)):
    cxh,cyh,rh=CATCH[nm]
    hm=((((xx-cxh)**2+(yy-cyh)**2)<(rh+1.6)**2)).astype(np.uint8)*255
    eyeRGB=cv2.inpaint(np.clip(rgb,0,255).astype(np.uint8),hm,4,cv2.INPAINT_TELEA).astype(np.float32)
    save(nm,eyeRGB,alpha*ellmask(e,1.5,0.5))
# веки: настоящий нарисованный мех и ресницы из кадра «моргает», совмещённые с глазами
BL=np.array(Image.open('src_blink.png').convert('RGBA')).astype(np.float32)
LASH={'lid_l':((117.7,182.7),14.1),'lid_r':((210.6,202.2),9.0)}
for nm,e in (('lid_l',EYE_L),('lid_r',EYE_R)):
    cx,cy,a,b,ang=e; ry=max(a,b) if nm=='lid_l' else (a+b)/2
    (lx,ly),th=LASH[nm]
    tx,ty=cx,cy+0.40*ry
    t=np.radians(th); c,s_=np.cos(t),np.sin(t)
    # src = L + R(th)*(p - T)
    M=np.array([[c,-s_,lx-(c*tx-s_*ty)],[s_,c,ly-(s_*tx+c*ty)]],np.float32)
    warped=cv2.warpAffine(BL,M,(W,H),flags=cv2.WARP_INVERSE_MAP|cv2.INTER_LINEAR)
    # цвет: низкие частоты — от меха вокруг глаза на основной картинке, детали (мех, ресницы) — из кадра «моргает»
    em=(ellmask(e,2.0,0)>0.5).astype(np.uint8)*255
    idleInp=cv2.inpaint(np.clip(rgb,0,255).astype(np.uint8),em,9,cv2.INPAINT_TELEA).astype(np.float32)
    lowI=cv2.GaussianBlur(idleInp,(0,0),7)
    lowB=cv2.GaussianBlur(warped[...,:3],(0,0),7)
    warped[...,:3]=warped[...,:3]-lowB+lowI
    save(nm,warped[...,:3],ellmask(e,6.5,2.2)*(warped[...,3]/255))
# поза сна — один слой, оживляется сеткой (дыхание, уши, лапки)
SL=np.array(Image.open('src_sleep.png').convert('RGBA')).astype(np.float32)
save('sleep',SL[...,:3],SL[...,3]/255)
rig=dict(size=S,layers=layers,eyeL=EYE_L,eyeR=EYE_R,earLPiv=EAR_L_PIV,earRPiv=EAR_R_PIV,tailRoot=TAIL_ROOT)
json.dump(rig,open('layers/rig.json','w'),indent=1)
print(json.dumps(layers))

# ---------- Kotlin-константы ----------
order=['tail','body','ear_l','ear_r','head','eye_l','eye_r','lid_l','lid_r','sleep','paw','paw_b']
mesh={'tail':(10,12),'body':(14,14),'ear_l':(6,9),'ear_r':(7,8),'head':(22,18),'eye_l':(12,12),'eye_r':(12,12),'lid_l':(6,6),'lid_r':(6,6),'sleep':(24,16),'paw':(8,14),'paw_b':(6,14)}
kt='''package com.teamcargo.pomogayka.rig

// Сгенерировано build_rig.py — координаты слоёв лисёнка в пространстве рига 400×400.
object RigData {
    const val SIZE = 400f
    /** имя, x, y, ширина, высота, ячеек сетки по X и Y */
    val LAYERS = listOf(
'''
for n in order:
    x,y,w,h=layers[n]; mw,mh=mesh[n]
    kt+=f'        LayerDef("{n}", {x}f, {y}f, {w}f, {h}f, {mw}, {mh}),\n'
kt+='''    )
    val EYE_L = floatArrayOf(%.1ff, %.1ff, %.1ff, %.1ff)
    val EYE_R = floatArrayOf(%.1ff, %.1ff, %.1ff, %.1ff)
    /** Блики роговицы: x, y, радиус. */
    val CATCH_L = floatArrayOf(%.1ff, %.1ff, %.1ff)
    val CATCH_R = floatArrayOf(%.1ff, %.1ff, %.1ff)
}

class LayerDef(val name: String, val x: Float, val y: Float, val w: Float, val h: Float, val meshW: Int, val meshH: Int)
''' % (EYE_L[0],EYE_L[1],min(EYE_L[2],EYE_L[3]),max(EYE_L[2],EYE_L[3]),EYE_R[0],EYE_R[1],(EYE_R[2]+EYE_R[3])/2,(EYE_R[2]+EYE_R[3])/2, *CATCH['eye_l'], *CATCH['eye_r'])
os.makedirs(os.path.join(ROOT,'app/src/main/java/com/teamcargo/pomogayka/rig'),exist_ok=True)
open(os.path.join(ROOT,'app/src/main/java/com/teamcargo/pomogayka/rig/RigData.kt'),'w').write(kt)

# слои -> ресурсы приложения
import glob
for f in glob.glob('layers/rig_*.png'):
    n=os.path.basename(f)[:-4]
    Image.open(f).save(os.path.join(ROOT,'app/src/main/res/drawable-nodpi',n+'.webp'),quality=90,method=6)
