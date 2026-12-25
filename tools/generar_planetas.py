"""Genera las texturas de cubo de los planetas (3x2 caras de 32 px).
Fila de arriba: +X, -X, +Y. Fila de abajo: -Y, +Z, -Z. Uso: python3 tools/generar_planetas.py"""
import math, random
from pathlib import Path
from PIL import Image

S = 32
OUT = Path("src/main/resources/assets/orbiscraft/textures/environment/planets/cube")
# normal y "arriba" de cada cara, en el mismo orden que el renderizador
FACES = [((1,0,0),(0,1,0)), ((-1,0,0),(0,1,0)), ((0,1,0),(0,0,-1)),
         ((0,-1,0),(0,0,1)), ((0,0,1),(0,1,0)), ((0,0,-1),(0,1,0))]

def cross(a, b):
    return (a[1]*b[2]-a[2]*b[1], a[2]*b[0]-a[0]*b[2], a[0]*b[1]-a[1]*b[0])

def noise(seed, x, y, z):
    ix, iy, iz = math.floor(x), math.floor(y), math.floor(z)
    f = [t*t*(3-2*t) for t in (x-ix, y-iy, z-iz)]
    total = 0
    for c in range(8):
        d = (c & 1, c >> 1 & 1, c >> 2 & 1)
        w = 1
        for k in range(3):
            w *= f[k] if d[k] else 1-f[k]
        total += w * random.Random(hash((seed, ix+d[0], iy+d[1], iz+d[2]))).random()
    return total

def fbm(seed, p, scale):
    return sum(noise(seed+o, *[c*scale*2**o for c in p]) / 2**o for o in range(4)) / 1.875

def pick(v, stops):
    for limit, color in stops:
        if v < limit:
            return color
    return stops[-1][1]

def earth(p):
    if abs(p[1]) + fbm(9, p, 4)*0.2 > 0.98: return (232,240,245)
    if fbm(5, p, 3.5) > 0.63: return (225,232,240)  # nubes
    return pick(fbm(1, p, 2.0), [(0.44,(24,58,130)), (0.51,(38,90,170)), (0.54,(205,190,130)),
                                 (0.62,(70,135,60)), (0.69,(45,100,45)), (2,(130,115,90))])

def rocky(seed, colors):
    return lambda p: pick(fbm(seed, p, 3.0), list(zip((0.40,0.48,0.55,0.62,2), colors)))

def jupiter(p):
    bands = [(214,188,150),(176,128,90),(232,214,184),(160,110,80),(205,170,130)]
    v = p[1]*5 + (fbm(3, p, 3)-0.5)*1.6
    if (p[0]-0.9)**2 + (p[1]+0.35)**2*4 + (p[2]-0.3)**2 < 0.14: return (178,74,52)
    return bands[int(math.floor(v)) % len(bands)]

PLANETS = {
    "sun": lambda p: pick(fbm(2, p, 4), [(0.42,(235,120,20)), (0.52,(250,170,30)), (0.6,(255,210,60)), (2,(255,240,150))]),
    "terra": earth,
    "luna": rocky(11, [(85,85,90),(115,115,118),(145,144,142),(172,170,165),(198,196,190)]),
    "mars": rocky(21, [(105,50,35),(145,68,40),(180,90,50),(205,115,65),(225,150,95)]),
    "jupiter": jupiter,
    "io": rocky(31, [(120,80,30),(190,150,45),(225,200,70),(240,225,110),(250,240,180)]),
    "europa": rocky(41, [(140,110,90),(195,200,205),(218,226,232),(232,238,242),(245,248,250)]),
    "ganymede": rocky(51, [(80,70,62),(112,100,90),(148,136,122),(174,166,152),(205,200,190)]),
}

OUT.mkdir(parents=True, exist_ok=True)
for name, paint in PLANETS.items():
    image = Image.new("RGBA", (S*3, S*2))
    for face, (n, up) in enumerate(FACES):
        right = cross(up, n)
        for py in range(S):
            for px in range(S):
                u, v = (px+0.5)/S*2-1, 1-(py+0.5)/S*2
                q = [n[k] + right[k]*u + up[k]*v for k in range(3)]
                length = math.sqrt(sum(c*c for c in q))
                color = paint([c/length for c in q])
                image.putpixel((face % 3*S+px, face//3*S+py), color + (255,))
    image.save(OUT / f"{name}.png")
