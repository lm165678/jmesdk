"""Prepare the licensed forest meadow DDS pack; preserve the original material license. Never builds SDK.

第一步：安装 requirements-forest-meadow.txt 中的 Python 图片处理依赖。
第二步：传入包含 GroundForest003 和 GrassPatchyGround 的 --source-root。
第三步：生成的 DDS 留在模块 local-materials，Git 忽略；自行构建 SDK。
第四步：在地形向导的 Built-in template 选择 Forest meadow (Poliigon local)。
"""
from pathlib import Path
import argparse, subprocess, hashlib, json
parser=argparse.ArgumentParser(description=__doc__)
parser.add_argument('--source-root',type=Path,required=True)
parser.add_argument('--compressor',type=Path)
arguments=parser.parse_args()
sdkRoot=Path(__file__).resolve().parents[2]
from PIL import Image
import numpy as np

work=sdkRoot/'build/forest-meadow-preparation'
work.mkdir(parents=True,exist_ok=True)
sdk=sdkRoot/'jme3-terrain-editor/src/com/jme3/gde/terraineditor/templates'
out=sdk/'local-materials'
out.mkdir(parents=True,exist_ok=True)
tool=arguments.compressor or sdkRoot/'jme3-texture-tools/release/texture-tools/compressonator/4.6.0/windows-x86_64/compressonatorcli-4.6.0-win64/compressonatorcli.exe'
if not tool.is_file():
    parser.error('Specify an installed Compressonator CLI with --compressor')
forest=arguments.source_root/'GroundForest003/hires'
grass=arguments.source_root/'GrassPatchyGround'
def read(path,normal=False,scalar=False):
    image=Image.open(path)
    if scalar:
        values=np.asarray(image,dtype=np.float32)
        if values.ndim==3: values=values[:,:,0]
        values/=65535 if image.mode.startswith('I;16') else 255
        image=Image.fromarray(values,'F').resize((2048,2048),Image.Resampling.LANCZOS)
        return np.clip(np.asarray(image),0,1)
    image=image.convert('RGB').resize((2048,2048),Image.Resampling.LANCZOS)
    data=np.asarray(image,dtype=np.float32)/255
    if normal:
        vector=data*2-1
        vector/=np.maximum(np.linalg.norm(vector,axis=2,keepdims=True),1e-5)
        data=vector*.5+.5
    return np.rint(np.clip(data,0,1)*255).astype(np.uint8)
manifest={}
for name,variant in [('poliigon_grass_4585',None),('poliigon_forest003_var1','VAR1'),('poliigon_forest003_var2','VAR2')]:
    if variant:
        color=read(forest/f'GroundForest003_COL_{variant}_HIRES.jpg')
        normal=read(forest/'GroundForest003_NRM_HIRES.jpg',normal=True)
        rough=1-read(forest/'GroundForest003_GLOSS_HIRES.jpg',scalar=True)
        ao=read(forest/'GroundForest003_AO_HIRES.jpg',scalar=True)
        height=read(forest/'GroundForest003_DISP_HIRES.jpg',scalar=True)
        metal=np.zeros_like(rough)
    else:
        color=read(grass/'Poliigon_GrassPatchyGround_4585_BaseColor.jpg')
        normal=read(grass/'Poliigon_GrassPatchyGround_4585_Normal.png',normal=True)
        rough=read(grass/'Poliigon_GrassPatchyGround_4585_Roughness.jpg',scalar=True)
        ao=read(grass/'Poliigon_GrassPatchyGround_4585_AmbientOcclusion.jpg',scalar=True)
        height=read(grass/'Poliigon_GrassPatchyGround_4585_Displacement.tiff',scalar=True)
        metal=read(grass/'Poliigon_GrassPatchyGround_4585_Metallic.jpg',scalar=True)
    surface=np.rint(np.stack([ao,rough,metal,np.ones_like(ao)],axis=2)*255).astype(np.uint8)
    for channel,array,codec in [('color',color,'BC1'),('normal',normal,'BC3'),('surface',surface,'BC1'),('height',np.rint(height*255).astype(np.uint8),'BC4')]:
        source=work/(name+'-'+channel+'.png')
        # Keep formats identical within each array, including 8-bit source height packed in RGB.
        Image.fromarray(array).convert('RGB' if channel=='height' else 'RGBA').save(source)
        output=out/(name+'-'+channel+'.dds')
        subprocess.run([str(tool),'-fd',codec,'-miplevels','12','-silent',str(source.resolve()),str(output.resolve())],check=True,stdout=subprocess.DEVNULL)
        image=Image.open(source).convert('RGBA')
        data=bytearray(output.read_bytes())
        block=16 if codec=='BC3' else 8
        offset=128
        for level in range(12):
            side=max(1,2048>>level)
            count=max(1,(side+3)//4)**2*block
            if side<4:
                small=image.resize((side,side),Image.Resampling.LANCZOS)
                padded=Image.new('RGBA',(4,4))
                for y in range(4):
                    for x in range(4): padded.putpixel((x,y),small.getpixel((min(x,side-1),min(y,side-1))))
                tail=work/(output.stem+f'-tail{side}.png')
                encoded=tail.with_suffix('.dds')
                padded.save(tail)
                subprocess.run([str(tool),'-fd',codec,'-miplevels','1','-silent',str(tail.resolve()),str(encoded.resolve())],check=True,stdout=subprocess.DEVNULL)
                data[offset:offset+count]=encoded.read_bytes()[128:]
            offset+=count
        assert offset==len(data)
        output.write_bytes(data)
        manifest[output.name]={'bytes':len(data),'sha256':hashlib.sha256(data).hexdigest(),'codec':codec,'license':'User-provided Poliigon proprietary material; not CC0. Preserve original material license; SDK inclusion requested by the user on 2026-12-03','normalConvention':'OpenGL +Y','heightEncoding':'linear R8 source height in BC4 single-channel'}
        print(output.name,flush=True)
(out/'manifest.json').write_text(json.dumps(manifest,indent=2),encoding='utf-8')
# Broad meadow, shallow drainage and gently raised outer slopes. No hard central disk.
N=513
v,u=np.mgrid[-1:1:complex(N),-1:1:complex(N)]
rim=np.clip((np.sqrt((u*.9)**2+(v*1.05)**2)-.35)/.8,0,1)
rim= rim*rim*(3-2*rim)
h=.028*rim*(.75+.25*np.sin(u*4+v*2)**2)
h+=.0025*np.sin(u*4.5+v*.6)*np.sin(v*4-u*.7)
h+=.0004*np.sin(u*23+v*6)*np.cos(v*17-u*4)
h-=h.min()
ratio=float(h.max())
h/=ratio
raw=np.rint(h*65535).astype('>u2').tobytes()
(sdk/'forest-meadow.r16').write_bytes(raw)
(sdk/'forest-meadow.properties').write_text(f'size={N}\nreliefRatio={ratio:.9f}\ndescription=Forest meadow with patchy grass, forest plants and earth transitions. Uses your locally installed Poliigon texture pack. Recommended width 256-512 world units; no vegetation geometry.\n',encoding='utf-8')
dy,dx=np.gradient(h*ratio,1/(N-1),1/(N-1))
shade=np.clip((.8-dx*.5-dy*.4)/np.sqrt(1+dx*dx+dy*dy),.2,1)
rgb=np.array([.35,.53,.2])[None,None,:]*shade[:,:,None]
Image.fromarray(np.rint(rgb*255).astype(np.uint8)).resize((360,240),Image.Resampling.LANCZOS).save(sdk/'forest-meadow-preview.png')
print('LOCAL_MEADOW_ASSETS_PASS',len(manifest),sum(x['bytes'] for x in manifest.values()),flush=True)
