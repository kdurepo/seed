"""Convert the MakeHuman hm08 base mesh (CC0, makehumancommunity/makehuman data/3dobjs/base.obj)
into the watch render mesh: decimated, retargeted onto BodyModel.REST, two-bone skin weights.
Usage: python3 mh_body.py base.obj out.bin [target_faces]"""
import sys, struct, numpy as np, fast_simplification

SRC, OUT = sys.argv[1], sys.argv[2]
TARGET = int(sys.argv[3]) if len(sys.argv) > 3 else 9000

# BodyModel joint indices and rest pose (metres) — keep in sync with BodyModel.java
PELVIS, SPINE, CHEST, NECK, HEAD = 0, 1, 2, 3, 4
L_SH, L_EL, L_WR, L_HA, R_SH, R_EL, R_WR, R_HA = 5, 6, 7, 8, 9, 10, 11, 12
L_HIP, L_KN, L_AN, L_FT, R_HIP, R_KN, R_AN, R_FT = 13, 14, 15, 16, 17, 18, 19, 20
REST = np.array([
    [0, .95, 0], [0, 1.12, 0], [0, 1.33, 0], [0, 1.50, 0], [0, 1.64, .01],
    [.20, 1.44, 0], [.24, 1.16, -.01], [.265, .90, .02], [.27, .79, .03],
    [-.20, 1.44, 0], [-.24, 1.16, -.01], [-.265, .90, .02], [-.27, .79, .03],
    [.095, .92, 0], [.10, .50, .01], [.095, .085, -.01], [.10, .02, .15],
    [-.095, .92, 0], [-.10, .50, .01], [-.095, .085, -.01], [-.10, .02, .15]], float)

V, groups, faces, cur = [], {}, [], None
for line in open(SRC):
    if line.startswith('v '): V.append([float(x) for x in line.split()[1:4]])
    elif line.startswith('g '): cur = line.split()[1]; groups.setdefault(cur, [])
    elif line.startswith('f '):
        idx = [int(t.split('/')[0]) - 1 for t in line.split()[1:]]
        groups[cur].append(idx)
V = np.array(V)
def joint(name):
    s = sorted({i for f in groups[name] for i in f}); return V[s].mean(0)

GROUND, TOP = joint('joint-ground')[1], V[sorted({i for f in groups['body'] for i in f})][:, 1].max()
S = 1.78 / (TOP - GROUND)              # head top at 1.78 m like BodyModel's head
def m(p): return np.array([p[0] * S, (p[1] - GROUND) * S, p[2] * S])

MH = {}
for side, sh, el, wr, ha, hip, kn, an, ft in (('l', L_SH, L_EL, L_WR, L_HA, L_HIP, L_KN, L_AN, L_FT), ('r', R_SH, R_EL, R_WR, R_HA, R_HIP, R_KN, R_AN, R_FT)):
    MH[sh] = m(joint(f'joint-{side}-shoulder')); MH[el] = m(joint(f'joint-{side}-elbow'))
    MH[wr] = m(joint(f'joint-{side}-hand')); MH[ha] = m(joint(f'joint-{side}-finger-3-1'))
    MH[hip] = m(joint(f'joint-{side}-upper-leg')); MH[kn] = m(joint(f'joint-{side}-knee'))
    MH[an] = m(joint(f'joint-{side}-ankle')); MH[ft] = m(joint(f'joint-{side}-foot-2'))
MH[PELVIS] = m(joint('joint-pelvis')); MH[SPINE] = m(joint('joint-spine-2')); MH[CHEST] = m(joint('joint-spine-1'))
MH[NECK] = m(joint('joint-neck')); MH[HEAD] = m(joint('joint-head-2'))

# bone b moves the segment b -> child (same convention as BodyModel.PRIMITIVES)
SEG = {PELVIS: (PELVIS, SPINE), SPINE: (SPINE, CHEST), CHEST: (CHEST, NECK), NECK: (NECK, HEAD),
       L_SH: (L_SH, L_EL), L_EL: (L_EL, L_WR), L_WR: (L_WR, L_HA), R_SH: (R_SH, R_EL), R_EL: (R_EL, R_WR), R_WR: (R_WR, R_HA),
       L_HIP: (L_HIP, L_KN), L_KN: (L_KN, L_AN), L_AN: (L_AN, L_FT), R_HIP: (R_HIP, R_KN), R_KN: (R_KN, R_AN), R_AN: (R_AN, R_FT)}
TORSO = (PELVIS, SPINE, CHEST, NECK)
LEFT = (L_SH, L_EL, L_WR, L_HIP, L_KN, L_AN); RIGHT = (R_SH, R_EL, R_WR, R_HIP, R_KN, R_AN)

def align(a, b):
    a = a / np.linalg.norm(a); b = b / np.linalg.norm(b); v = np.cross(a, b); c = a @ b
    if np.linalg.norm(v) < 1e-9: return np.eye(3)
    k = np.array([[0, -v[2], v[1]], [v[2], 0, -v[0]], [-v[1], v[0], 0]])
    return np.eye(3) + k + k @ k / (1 + c)

XF = {}
for b, (p, c) in SEG.items():
    if b in TORSO: XF[b] = (np.eye(3), MH[p], REST[p] + (np.zeros(3)))
    else: XF[b] = (align(MH[c] - MH[p], REST[c] - REST[p]), MH[p], REST[p])
# torso keeps its own shape: pure translation that maps the MakeHuman pelvis onto BodyModel's pelvis
for b in TORSO: XF[b] = (np.eye(3), MH[PELVIS], REST[PELVIS])

# body surface only, quads -> triangles, then quadric decimation
body = groups['body']
used = sorted({i for f in body for i in f}); remap = {o: n for n, o in enumerate(used)}
P = np.array([m(V[i]) for i in used])
T = []
for f in body:
    f = [remap[i] for i in f]
    for k in range(1, len(f) - 1): T.append([f[0], f[k], f[k + 1]])
T = np.array(T)
P2, T2 = fast_simplification.simplify(P, T, target_reduction=1 - TARGET / len(T))
print('faces', len(T), '->', len(T2), 'verts', len(P2))

def segdist(x, a, b):
    d = b - a; t = np.clip(((x - a) @ d) / (d @ d), 0, 1)
    return np.linalg.norm(x - (a[None] + t[:, None] * d[None]), axis=1)

D = np.full((len(P2), 21), np.inf)
for b, (p, c) in SEG.items():
    d = segdist(P2, MH[p], MH[c])
    if b in LEFT: d[P2[:, 0] < -.02] = np.inf
    if b in RIGHT: d[P2[:, 0] > .02] = np.inf
    D[:, b] = d
order = np.argsort(D, axis=1)
b1, b2 = order[:, 0], order[:, 1]
d1, d2 = D[np.arange(len(P2)), b1], D[np.arange(len(P2)), b2]
# blend only near the joint shared by the two bones
w1 = np.where(np.isinf(d2), 1.0, d2 ** 4 / (d1 ** 4 + d2 ** 4))
w1 = np.where(d2 - d1 > .06, 1.0, w1)

R = np.zeros_like(P2)
for i, x in enumerate(P2):
    out = np.zeros(3)
    for b, w in ((b1[i], w1[i]), (b2[i], 1 - w1[i])):
        if w <= 0: continue
        rot, src, dst = XF[b]; out += w * (dst + rot @ (x - src))
    R[i] = out

N = np.zeros_like(R)
fn = np.cross(R[T2[:, 1]] - R[T2[:, 0]], R[T2[:, 2]] - R[T2[:, 0]])
for k in range(3): np.add.at(N, T2[:, k], fn)
N /= np.linalg.norm(N, axis=1, keepdims=True) + 1e-12
E = set()
for a, b, c in T2:
    for u, v in ((a, b), (b, c), (c, a)): E.add((min(u, v), max(u, v)))
E = sorted(E)
assert len(R) < 65535
with open(OUT, 'wb') as f:
    f.write(struct.pack('<4sIII', b'MHB1', len(R), len(T2), len(E)))
    for i in range(len(R)):
        f.write(struct.pack('<6f2Bxxf', *R[i], *N[i], int(b1[i]), int(b2[i]), float(w1[i])))
    f.write(np.asarray(T2, '<u2').tobytes()); f.write(np.asarray(E, '<u2').tobytes())
print('verts', len(R), 'tris', len(T2), 'edges', len(E), 'height', R[:, 1].min(), R[:, 1].max())
