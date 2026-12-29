"""Pack private SDK native JARs. Requires staged CMake outputs, never an SDK build."""
from pathlib import Path
import hashlib
import struct
import sys
import zipfile

here = Path(__file__).resolve().parent
dest = here.parents[2] / 'native-bundles' / 'lightmapper'
dest.mkdir(exist_ok=True)
stage, zig = (Path(a) for a in sys.argv[1:])
manifest = []

def check(data, os, arm, shared):
    def field(fmt, offset):
        return struct.unpack_from('<' + fmt, data, offset)[0]
    symbol = b'jme_lightmapper_run'
    if os == 'windows':
        pe = field('I', 60)
        assert data[pe:pe+4] == b'PE\0\0'
        assert field('H', pe+4) == (0xaa64 if arm else 0x8664)
        assert bool(field('H', pe+22) & 0x2000) == shared
        if shared:
            assert field('I', pe+136) and symbol + b'\0' in data
    elif os == 'linux':
        assert data[:5] == b'\x7fELF\x02' and field('H', 18) == (183 if arm else 62)
        if shared:
            assert field('H', 16) == 3
            tables = [field('Q', 40) + i*field('H', 58) for i in range(field('H', 60))]
            dyn = next(t for t in tables if field('I', t+4) == 11)
            strings = field('Q', tables[field('I', dyn+40)]+24)
            symbols = range(field('Q', dyn+24), field('Q', dyn+24)+field('Q', dyn+32), 24)
            assert any(field('H', s+6) and data.startswith(symbol+b'\0', strings+field('I', s)) for s in symbols)
    else:
        assert field('I', 0) == 0xfeedfacf and field('I',4) == (0x100000c if arm else 0x1000007)
        assert field('I',12) == (6 if shared else 2)
        if shared:
            p = 32
            for _ in range(field('I',16)):
                if field('I',p) == 2:
                    strings = field('I', p+16)
                    symbols = (field('I',p+8)+i*16 for i in range(field('I',p+12)))
                    assert any(data[s+4]&1 and data.startswith(b'_'+symbol+b'\0',strings+field('I',s)) for s in symbols)
                    break
                p += field('I',p+4)
            else:
                raise ValueError("Missing Mach-O symbol table")

for os, library in [('windows','jme-lightmapper.dll'), ('linux','libjme-lightmapper.so'),
                    ('macos','libjme-lightmapper.dylib')]:
    for arch in ['arm64','x86_64']:
        platform = os + '-' + arch
        jar = dest / ('lightmapper-natives-' + platform + '.jar')
        worker = 'lightmapper-worker' + ('.exe' if os=='windows' else '')
        with zipfile.ZipFile(jar, 'w') as out:
            def add(name, data):
                out.writestr(zipfile.ZipInfo(name), data, compress_type=zipfile.ZIP_DEFLATED)
            add('META-INF/MANIFEST.MF', b'Manifest-Version: 1.0\r\n\r\n')
            add('META-INF/LICENSE-lightmapper.txt', b'\n'.join((here/'lightmapper.h').read_bytes().splitlines()[:12]))
            if platform != 'windows-x86_64':
                add('META-INF/LICENSE-zig.txt', (zig/'LICENSE').read_bytes())
                for lib in ('libcxx','libcxxabi','libunwind'):
                    add('META-INF/LICENSE-'+lib+'.txt', (zig/'lib'/lib/'LICENSE.TXT').read_bytes())
            for name in (library, worker):
                data = (stage/platform/name).read_bytes()
                check(data, os, arch=='arm64', name==library)
                add('native/'+os+'/'+arch+'/'+name, data)
        digest = hashlib.sha256(jar.read_bytes()).hexdigest()
        manifest.append(jar.name+'='+digest)
        print(platform, library, digest[:12])
(dest/'sha256.properties').write_bytes(('\n'.join(manifest)+'\n').encode('ascii'))
