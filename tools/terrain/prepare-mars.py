"""Prepare a machine-local Mars Environment terrain without running Unity.

第一步：安装 requirements-mars.txt；这些依赖仅供离线转换，不进入 SDK 运行时。
第二步：运行本脚本并传入 --package；原包只读，像素输出被 Git 忽略。
第三步：自行构建 SDK，在 Built-in template 选择 Mars environment (local)。
第四步：原场景宽 1200 单位，4096 格和间距 0.29296875 保留原高度采样。
转换不授予原素材的使用或再分发许可，也不复制 Unity shader 源码。
"""
from pathlib import Path
import argparse
import hashlib
import io
import json
import math
import subprocess
import tarfile

import numpy as np
from PIL import Image
import UnityPy


SDK = Path(__file__).resolve().parents[2]
ROOT = SDK / 'jme3-terrain-editor/src/com/jme3/gde/terraineditor/templates'


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--package', required=True, type=Path)
    parser.add_argument('--compressor', type=Path, default=SDK / (
        'jme3-texture-tools/release/texture-tools/compressonator/4.6.0/'
        'windows-x86_64/compressonatorcli-4.6.0-win64/compressonatorcli.exe'))
    args = parser.parse_args()
    if not args.compressor.is_file():
        parser.error('Supply an installed Compressonator CLI with --compressor')
    output = ROOT / 'local-mars'
    work = SDK / 'build/mars-preparation'
    output.mkdir(parents=True, exist_ok=True)
    work.mkdir(parents=True, exist_ok=True)
    manifest = {}
    with tarfile.open(args.package, 'r:gz') as archive:
        members = {member.name: member for member in archive.getmembers()}
        paths = {}
        for name, member in members.items():
            if name.endswith('/pathname'):
                path = archive.extractfile(member).read().decode('utf-8').splitlines()[0]
                key = name.rsplit('/', 1)[0] + '/asset'
                if key in members:
                    if path in paths:
                        raise ValueError('Duplicate asset path: ' + path)
                    paths[path] = key

        def asset(name):
            # Read only named payloads; never execute or extract archive paths.
            path = 'Assets/MarsEnv/' + name
            return archive.extractfile(paths[path]).read()

        def image(name):
            return Image.open(io.BytesIO(asset('Textures/' + name))).convert('RGBA')

        def encode(name, pixels, codec, srgb=False):
            # This pack's UV v increases toward Unity +Z. jME terrain v decreases
            # toward +Z. Reflect image rows and tangent Y together, including tile
            # maps, so authored color/normal/height features stay aligned.
            pixels = pixels.transpose(Image.Transpose.FLIP_TOP_BOTTOM)
            if 'normal' in name:
                values = np.asarray(pixels).copy()
                values[:, :, 1] = 255 - values[:, :, 1]
                pixels = Image.fromarray(values)
            source = work / (name + '.png')
            pixels.save(source)
            target = output / (name + '.dds')
            levels = int(math.log2(pixels.width)) + 1
            subprocess.run([str(args.compressor), '-fd', codec, '-miplevels', str(levels),
                            '-silent', str(source), str(target)], check=True,
                           stdout=subprocess.DEVNULL)
            data = bytearray(target.read_bytes())
            if data[:4] != b'DDS ' or data[84:88] == b'DX10':
                raise ValueError('Expected legacy DDS header')
            block_size = 16 if codec == 'BC3' else 8
            offset = 128
            # Edge-pad terminal mips; the compressor otherwise inserts black texels.
            for level in range(levels):
                side = max(1, pixels.width >> level)
                count = max(1, (side + 3) // 4) ** 2 * block_size
                if side < 4:
                    small = pixels.resize((side, side), Image.Resampling.LANCZOS)
                    padded = Image.new('RGBA', (4, 4))
                    for y in range(4):
                        for x in range(4):
                            padded.putpixel((x, y), small.getpixel((min(x, side - 1), min(y, side - 1))))
                    tail = work / (name + '-tail.png')
                    padded.save(tail)
                    tail_dds = tail.with_suffix('.dds')
                    subprocess.run([str(args.compressor), '-fd', codec, '-miplevels', '1',
                                    '-silent', str(tail), str(tail_dds)], check=True,
                                   stdout=subprocess.DEVNULL)
                    data[offset:offset + count] = tail_dds.read_bytes()[128:]
                offset += count
            if offset != len(data):
                raise ValueError('Unexpected DDS payload: ' + name)
            target.write_bytes(data)
            manifest[target.name] = {'sha256': hashlib.sha256(data).hexdigest(),
                                     'bytes': len(data), 'codec': codec, 'srgb': srgb}
            print(target.name, flush=True)

        env = UnityPy.load(asset('Mars_terrain.asset'))
        terrain = next(obj.read_typetree() for obj in env.objects if obj.type.name == 'TerrainData')
        heightmap = terrain['m_Heightmap']
        size = heightmap['m_Width']
        # The 5.0.2 serialized payload is X-major. jME height buffers are Z-major.
        # Verified against height.bmp and the unique normal's height gradients.
        heights = np.asarray(heightmap['m_Heights'], dtype=np.float32).reshape(size, size).T / 32767.0
        if size != 4097 or heightmap['m_Height'] != size or heights.min() < 0 or heights.max() > 1:
            raise ValueError('Unsupported terrain height layout')
        scale = heightmap['m_Scale']
        span = (size - 1) * scale['x']
        (output / 'mars.r16').write_bytes(np.rint(heights * 65535).astype('>u2').tobytes())
        (output / 'mars.properties').write_text(
            f'size={size}\nreliefRatio={scale["y"] / span:.10f}\n'
            'description=Local Mars Environment: original 4097 height samples, 4K coverage/color/normal, '
            'three 2K ground materials. Original width 1200 units, height scale 100. '
            'Use 1024 quads with spacing 1.171875 for overview, or 4096 with spacing 0.29296875 '
            'for source sampling. PBR conversion; original Unity lighting/effects are not reproduced.\n',
            encoding='ascii')
        mask = image('Mask.psd').transpose(Image.Transpose.FLIP_TOP_BOTTOM)
        weights = np.asarray(mask, dtype=np.float32).copy()
        total = weights[:, :, :3].sum(axis=2, keepdims=True)
        weights[:, :, :3] = np.divide(weights[:, :, :3] * 255, total,
                                     out=np.zeros_like(weights[:, :, :3]), where=total > 0)
        weights[:, :, 0] = np.where(total[:, :, 0] > 0, weights[:, :, 0], 255)
        weights[:, :, 3] = 0
        Image.fromarray(np.rint(weights).astype(np.uint8)).save(output / 'mars-weights.png')
        # Old Blinn-Phong gloss is not a measured PBR roughness map. Use an explicit
        # conservative approximation, preserving source alpha separately as microheight.
        for material, source in [('mars_sand', 'Sand'), ('mars_cliff', 'Cliff'),
                                 ('mars_stone', 'Sand_stone')]:
            color = image('Ground/' + source + '.psd')
            normal_name = 'Cliff_normal' if source == 'Cliff' else source + '_norm'
            normal = image('Ground/' + normal_name + '.psd')
            alpha = np.asarray(color.getchannel('A'), dtype=np.float32) / 255
            surface = np.empty((2048, 2048, 4), dtype=np.uint8)
            surface[:, :, 0] = 255
            surface[:, :, 1] = np.rint((0.92 - 0.2 * alpha) * 255).astype(np.uint8)
            surface[:, :, 2] = 0
            surface[:, :, 3] = 255
            encode(material + '-color', color.convert('RGB').convert('RGBA'), 'BC1', True)
            # Raw PSD normals are RGB, not Unity's runtime DXT5nm swizzle.
            encode(material + '-normal', normal.convert('RGB').convert('RGBA'), 'BC3')
            encode(material + '-surface', Image.fromarray(surface), 'BC1')
            encode(material + '-height', color.getchannel('A').convert('RGBA'), 'BC4')
        # Combine the source large-scale color and secondary sand color in linear
        # space, preserving the original shader's twelve repeats across the tile.
        color_map = image('ColorMap.psd')
        sand = image('SandColor.bmp').convert('RGB').resize((1024, 1024), Image.Resampling.LANCZOS)
        color = np.asarray(color_map.convert('RGB'), dtype=np.float32) / 255
        row = np.arange(4096) * 12 * 1024 // 4096 % 1024
        sand = np.asarray(sand, dtype=np.float32)[row[:, None], row[None, :]] / 255
        def linear(value):
            return np.where(value <= 0.04045, value / 12.92, ((value + 0.055) / 1.055) ** 2.4)
        combined = linear(color) * linear(sand)
        combined = np.where(combined <= 0.0031308, combined * 12.92,
                            1.055 * combined ** (1 / 2.4) - 0.055)
        encode('mars-color-map', Image.fromarray(np.rint(combined * 255).astype(np.uint8)).convert('RGBA'), 'BC1', True)
        encode('mars-normal-map', image('Normal.psd').convert('RGB').convert('RGBA'), 'BC3')
        # Preview shows the source unique color, not a target-quality beauty render.
        color_map.transpose(Image.Transpose.FLIP_TOP_BOTTOM).convert('RGB').resize(
            (360, 240), Image.Resampling.LANCZOS).save(output / 'mars-preview.png')
        source_info = {'sourcePackageSHA256': hashlib.sha256(args.package.read_bytes()).hexdigest(),
                       'heightSamples': size, 'span': span, 'heightScale': scale['y'],
                       'sourceHeightMin': float(heights.min()), 'sourceHeightMax': float(heights.max()),
                       'license': 'User-provided third-party pack. No redistribution grant established.',
                       'conversion': 'Three paintable PBR layers; gloss-to-roughness is an approximation; '
                                     'source cliff XY projection becomes triplanar; no Unity effects/sky import.',
                       'files': manifest}
        (output / 'manifest.json').write_text(json.dumps(source_info, indent=2), encoding='utf-8')
        (output / 'NOTICE.txt').write_text(
            'Mars Environment v1.5: user-provided third-party assets.\n'
            'No redistribution permission established. Keep these converted pixels local.\n'
            'Conversion does not grant a license to the source material.\n', encoding='ascii')
        print('LOCAL_MARS_ASSETS_PASS', size, span, len(manifest), flush=True)


if __name__ == '__main__':
    main()
