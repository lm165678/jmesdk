"""Isolated white furnace, occlusion, alpha and bounce barrier tests."""
import math, os, sys, subprocess, struct, tempfile, pathlib, statistics, time
exe = pathlib.Path(sys.argv[1]).resolve()
def run(flags, passes=1, surfaces=(0,), cutout=False, radiance=0, sky=1, lights=(), raw=False, sky_z=0, far=100):
    with tempfile.TemporaryDirectory() as tmp:
        with open(pathlib.Path(tmp)/"scene.bin","wb") as f:
            def write(layout,*x):
                f.write(struct.pack("<"+layout,*x))
            write("6i3f",0x52414433,flags,16,passes,1,48,.01,.001,far)
            write("27f",*[sky]*3,*[0]*3,*[sky_z]*3,*[0]*18)
            write("2i",0,len(lights))
            for lamp in lights:
                write("i12fi",*lamp)
            write("i",len(surfaces))
            for level in surfaces:
                n=1 if not level else -1
                write("i13f5i2i",64,1,1,1,0 if level and cutout else 1,*([radiance if level else 0]*3),0,.5,.5,1,1,1,-1,-1,-1,-1,-1,4,6)
                for u,v in [(0,0),(1,0),(1,1),(0,1)]:
                    write("14f",u*2-1,v*2-1,level,0,0,n,1,0,0,1,u,v,.05+u*.9,.05+v*.9)
                write("6i",0,1,2,0,2,3)
        start=time.perf_counter()
        proc = subprocess.run([exe], cwd=tmp, check=True, stdout=subprocess.PIPE, timeout=90)
        done = {}
        for line in proc.stdout.decode().splitlines():
            parts = line.split()
            if not parts or parts[0] not in ('Lighting', 'Bounce', 'AO'):
                continue
            phase, iteration, _, mesh, value = parts
            number, count = (int(v) for v in iteration.split('/'))
            idx, n = (int(v) for v in mesh.split('/'))
            percent = int(value.strip('%'))
            key = (phase, number, idx)
            assert done.get(key, 0) <= percent <= 100, line
            if number > 1:
                assert all(done[(phase, number-1, j)] == 100 for j in range(1, n+1))
            done[key] = percent
        assert len(done) == len(surfaces) * (1 + (passes if flags & 16 and not flags & 2 else 1))
        assert all(v == 100 for v in done.values())
        if raw:
            return (pathlib.Path(tmp)/"samples.dat").read_bytes()
        data=(pathlib.Path(tmp)/"samples.dat").read_bytes()
        step=65536*(2 if flags&4 else 1)
        assert len(data)==step*len(surfaces)
        samples={level:struct.unpack_from("<4f",data,j*step+(32*64+32)*16) for j,level in enumerate(surfaces)}
        print(flags,passes,surfaces,cutout,round(time.perf_counter()-start,3),samples,flush=True)
        return samples
for gl in (0, 1, 257):
    assert abs(run(gl|8|4)[0][0]-3.14159)<.025
    assert run(gl|2,surfaces=(0,.1))[0][0]<.1
    assert run(gl|2,surfaces=(0,.1),cutout=True)[0][0]>3.1
    a=run(gl|16|32,2,(0,.2),False,1,0)
    b=run(gl|16|32,2,(.2,0),False,1,0)
    assert a[0][0]>2.8 and a[.2][0]>2 and a==b

    def bounce(kind, radius, z):
        lamp = (kind, 0,0,.25, 0,0,z, 1,1,1, radius,.95,.5, 1)
        return run(gl|16,1,(0,.5),sky=0,lights=(lamp,))[0][0]
    point=bounce(1,2,1)
    spot=bounce(2,2,1)
    blocked=bounce(2,2,-1)
    short=bounce(1,.1,1)
    assert point>spot>0.05 and max(short,blocked)<0.001
    print("LOCAL_FALLOFF_PASS",gl,point,spot,blocked,short)

# Far limits reflected radiance, not visibility to the sky. With an
# opaque roof even a very short range should not light a closed room.
for gl in (0, 1, 257):
    flags = gl | 8 | 16 | 32
    roof = (0, .1)
    blocked = run(flags, surfaces=roof, far=.05, radiance=4)[0][0]
    opening = run(flags, surfaces=roof, far=.05, cutout=True)[0][0]
    near = run(flags, surfaces=roof, far=1, sky=0, radiance=1)[0][0]
    outside = run(flags, passes=3)[0][0]
    local_ao = run(gl | 2 | 8, surfaces=roof, far=.05)[0][0]
    print("SKY_MISS_ONLY", gl, blocked, opening, near, outside, local_ao, flush=True)
    assert blocked < .1
    assert min(opening, near, local_ao) > 3.04
    assert abs(outside - math.pi) < .025

# An unoccluded +Z hemisphere integrates L = 1 + 0.6 z to 1.4 pi.
# The side views have different off-axis projections. Check all of them
# through their integrated result, with and without the CPU gradient.
for gl in (0, 1, 257):
    for direction in (0, 4):
        value = run(gl | 8 | direction, sky_z=.6)[0][0]
        assert abs(value - 1.4 * 3.14159265) < .03, (gl, direction, value)
print("SH_HEMISPHERE_PASS")

def soft_case(flags, sky_z=.6):
    return run(flags, surfaces=(0, .75), raw=True, sky_z=sky_z)

# CPU and AO ignore the optional flag. For GL, only the final irradiance
# is filtered. The moment texture and texel coverage are unchanged.
for flags in (8 | 4, 1 | 2):
    assert soft_case(flags) == soft_case(flags | 128)
sharp = soft_case(1 | 8 | 4)
soft = soft_case(1 | 8 | 4 | 128)
assert soft != sharp
assert soft == soft_case(1 | 8 | 4 | 128 | 64)
for start in (0, 131072):
    assert soft[start + 65536:start + 131072] == sharp[start + 65536:start + 131072]
    for offset in range(12,16):
        assert soft[start + offset:start + 65536:16] == sharp[start + offset:start + 65536:16]

def curvature(data):
    def at(x, y):
        return struct.unpack_from("<f", data, (y * 64 + x) * 16)[0]
    return statistics.mean(abs(at(x-1,y) + at(x+1,y) - 2*at(x,y))
                           for x in range(9,55) for y in range(9,55))

assert curvature(soft) < curvature(sharp)
print("GL_SOFTEN_PASS", curvature(sharp), curvature(soft))

# Compare all HDR and direction bytes after two simultaneous receivers
# and an odd third receiver. Check that progress obeys each bounce barrier.
def concurrent_scene():
    for order in ((0, .2), (.2, 0), (0, .3, .6)):
        for flags in (1|16|32|4, 1|2):
            a = run(flags, 3, order, False, 1, 0, raw=True)
            b = run(flags|64, 3, order, False, 1, 0, raw=True)
            assert a == b
    print("DUAL_CONTEXT_BARRIER_PASS", flush=True)
concurrent_scene()


# Position seams are split just like UV2 on the TestLightmap boxes. One
# geometry contains the open floor and all six outward-facing cube quads.
def contact_ao(closed, hole=False, inward=False, gpu=False):
    with tempfile.TemporaryDirectory() as tmp:
        path = pathlib.Path(tmp)
        faces = [
            ((-1, -1, 0), (2, 0, 0), (0, 2, 0), (0, 0, 1)),
            ((-.4, -.4, 0), (0, .8, 0), (.8, 0, 0), (0, 0, -1)),
            ((-.4, -.4, .8), (.8, 0, 0), (0, .8, 0), (0, 0, 1)),
            ((-.4, -.4, 0), (.8, 0, 0), (0, 0, .8), (0, -1, 0)),
            ((-.4, .4, 0), (0, 0, .8), (.8, 0, 0), (0, 1, 0)),
            ((.4, -.4, 0), (0, .8, 0), (0, 0, .8), (1, 0, 0)),
            ((-.4, -.4, 0), (0, 0, .8), (0, .8, 0), (-1, 0, 0)),
        ]
        if not closed:
            del faces[1]
        with (path / 'scene.bin').open('wb') as f:
            def put(fmt, *values):
                f.write(struct.pack('<' + fmt, *values))

            put('6i3f', 0x52414433, 1 | 2 | 4 | (256 if gpu else 0), 16, 1, 1, 48, .01, .001, 100)
            put('27f', *([0] * 27))
            put('i', int(hole))
            if hole:
                put('3i8f', 2, 1, 0, 1, 1, 1, 1, 1, 1, 1, 0)
            put('2i', 0, 1)
            put('i13f5i2i', 64, 1, 1, 1, 1, 0, 0, 0, 0, .5, .5, 1, 1, 1,
                0 if hole else -1, -1, -1, -1, -1, len(faces)*4, len(faces)*6)
            for i, (origin, du, dv, normal) in enumerate(faces):
                for u, v in [(0, 0), (1, 0), (1, 1), (0, 1)]:
                    pos = [p + u*a + v*b for p, a, b in zip(origin, du, dv)]
                    s = 2 + u*28 if not i else 34 + (i-1)%2*15 + u*11
                    t = 2 + v*60 if not i else 2 + (i-1)//2*19 + v*15
                    put('14f', *pos, *normal, 1, 0, 0, 1, .75 if i and hole else .25, .5, s/64, t/64)
            for i in range(len(faces)):
                order = (0, 2, 1, 0, 3, 2) if inward and i else (0, 1, 2, 0, 2, 3)
                put('6i', *[4*i + j for j in order])
        subprocess.run([exe], cwd=tmp, check=True, stdout=subprocess.PIPE, timeout=90)
        data = (path / 'samples.dat').read_bytes()
        assert len(data) == 64*64*32
        assert all(map(math.isfinite, struct.unpack('<32768f', data)))
        center = struct.unpack_from('<4f', data, (32*64+16)*16)
        assert center[3] == 1
        return center[0]


contact = contact_ao(True)
sheet = contact_ao(False)
room = contact_ao(True, inward=True)
alpha = contact_ao(True, hole=True)
assert 1 < contact < 3.13, contact
assert max(sheet, room) < .1, (sheet, room)
assert alpha > 3.1, alpha
print("CONTACT_VALIDITY_PASS", contact, sheet, room, alpha)

# The GPU path must honor backface rejection while keeping open surfaces two-sided.
assert 1 < contact_ao(True, gpu=True) < 3.14
assert contact_ao(False, gpu=True) < .1
assert contact_ao(True, inward=True, gpu=True) < .1
assert contact_ao(True, hole=True, gpu=True) > 3.1

# Four material instances on the same odd-width image exercise the cache key, row
# alignment and reuse within a context. Leave a large gap between test pairs.
def mask_scene(dual, gpu=False):
    with tempfile.TemporaryDirectory() as tmp:
        path = pathlib.Path(tmp)
        cases = [(1., .5, True), (1., .8, False), (.5, .5, False), (1., .5, True)]
        with (path / 'scene.bin').open('wb') as f:
            def put(fmt, *values):
                f.write(struct.pack('<' + fmt, *values))

            put('6i3f', 0x52414433, 1 | 2 | (64 if dual else 0) | (256 if gpu else 0), 16, 1, 1, 16, .01, .001, 4)
            put('27f', *([0] * 27))
            put('4i', 1, 3, 2, 0)
            for alpha in (0., 0., 0., 0., .75, 0.):
                put('4f', 1, 1, 1, alpha)
            put('2i', 0, 2 * len(cases))
            for i, (opacity, cutoff, _) in enumerate(cases):
                for roof in (False, True):
                    put('i13f5i2i', 64, 1, 1, 1, opacity if roof else 1, 0, 0, 0, 0, .5,
                        cutoff, 1, 1, 1, 0 if roof else -1, -1, -1, -1, -1, 4, 6)
                    for u, v in [(0, 0), (1, 0), (1, 1), (0, 1)]:
                        put('14f', i*12 + 2*u-1, 2*v-1, .1 if roof else 0, 0, 0, -1 if roof else 1,
                            1, 0, 0, 1, .5, .75, .05 + u*.9, .05 + v*.9)
                    put('6i', 0, 1, 2, 0, 2, 3)
        subprocess.run([exe], cwd=tmp, check=True, stdout=subprocess.PIPE, timeout=90)
        raw = (path / 'samples.dat').read_bytes()
        assert len(raw) == 2 * len(cases) * 64 * 64 * 16
        for i, (_, _, blocked) in enumerate(cases):
            center, = struct.unpack_from('<f', raw, (2*i*64*64 + 32*64 + 32)*16)
            assert (center < .1 if blocked else center > 3.1), (i, blocked, center)
        return raw


assert mask_scene(False) == mask_scene(True)
mask_scene(False, gpu=True)
print('SHARED_COVERAGE_MASK_PASS')

# On an analytic sky with no contact rejection GPU and CPU use the same
# deterministic samples, including the per-texel shift and directional moment.
def sky_values(flags):
    data = run(flags | 8 | 4, raw=True, sky_z=.6)
    return struct.unpack('<32768f', data)


cpu_sky = sky_values(0)
gpu_sky = sky_values(257)
max_error = max(abs(a-b) for a,b in zip(cpu_sky, gpu_sky))
assert all(map(math.isfinite, gpu_sky))
assert max_error < .001, max_error
gpu_soft = sky_values(257 | 128)
assert gpu_soft[3:16384:4] == gpu_sky[3:16384:4]
assert gpu_soft[16384:] == gpu_sky[16384:]
assert gpu_soft[:16384] != gpu_sky[:16384]
print('GPU_BVH_SKY_MOMENT_PASS', max_error)
