"""离线渲染 winefox 系列模型的预览图（不依赖游戏）。

用途：小鱼要看 19 个换装变种长什么样，但游戏里一次只能看一个。
这里用纯 Python 光栅化：解析 bedrock geo -> 计算骨骼变换 -> 组装方块面 -> 正交投影 -> 逐三角形贴图。

坐标约定：本系列 geo 是 y 向上（头部 pivot y≈38、尾巴 y≈22），直接按 y-up 处理。
"""
import json
import math
import os
import sys

import numpy as np
from PIL import Image, ImageDraw, ImageFont

PACK = r"D:\git mod\TouhouLittleMaid-1.20\TouhouLittleMaid-1.20\src\main\resources\assets\touhou_little_maid\tlm_custom_pack\touhou_little_maid-1.0.0\assets\geckolib"
GEO_DIR = os.path.join(PACK, "models", "entity")
TEX_DIR = os.path.join(PACK, "textures", "entity")
OUT_DIR = r"E:\yuanma\jiuhu-model\preview"

FACES = ["east", "north", "west", "south", "up", "down"]


def rot_matrix(deg):
    rx, ry, rz = [math.radians(a) for a in deg]
    cx, sx = math.cos(rx), math.sin(rx)
    cy, sy = math.cos(ry), math.sin(ry)
    cz, sz = math.cos(rz), math.sin(rz)
    mx = np.array([[1, 0, 0], [0, cx, -sx], [0, sx, cx]], dtype=float)
    my = np.array([[cy, 0, sy], [0, 1, 0], [-sy, 0, cy]], dtype=float)
    mz = np.array([[cz, -sz, 0], [sz, cz, 0], [0, 0, 1]], dtype=float)
    return mz @ my @ mx


def mat4(rot=None, trans=None, pivot=None):
    """先平移到 pivot，再旋转，再平移回去：T(p) @ R @ T(-p)。"""
    m = np.eye(4)
    if pivot is not None:
        p = np.eye(4)
        p[:3, 3] = np.asarray(pivot, dtype=float)
        m = m @ p
    if rot is not None:
        r = np.eye(4)
        r[:3, :3] = rot_matrix(rot)
        m = m @ r
    if pivot is not None:
        p2 = np.eye(4)
        p2[:3, 3] = -np.asarray(pivot, dtype=float)
        m = m @ p2
    if trans is not None:
        t = np.eye(4)
        t[:3, 3] = np.asarray(trans, dtype=float)
        m = m @ t
    return m


def load_geo(path):
    d = json.load(open(path, encoding="utf-8"))
    return d["minecraft:geometry"][0]


def bone_world_matrices(geo):
    """返回 {bone_name: 4x4 世界矩阵}（静止姿势）。"""
    bones = {b["name"]: b for b in geo["bones"]}
    cache = {}

    def world(name, depth=0):
        if name in cache:
            return cache[name]
        if depth > 64:
            raise RuntimeError("bone parent loop at " + name)
        b = bones[name]
        local = mat4(rot=b.get("rotation"), pivot=b.get("pivot", [0, 0, 0]))
        parent = b.get("parent")
        m = world(parent, depth + 1) @ local if parent in bones else local
        cache[name] = m
        return m

    for n in bones:
        world(n)
    return bones, cache


def cube_faces(cube, tex_w, tex_h):
    ox, oy, oz = cube["origin"]
    sx, sy, sz = cube["size"]
    infl = cube.get("inflate", 0)
    x0, x1 = ox - infl, ox + sx + infl
    y0, y1 = oy - infl, oy + sy + infl
    z0, z1 = oz - infl, oz + sz + infl
    w, h, d = abs(sx) + 2 * infl, abs(sy) + 2 * infl, abs(sz) + 2 * infl
    uv = cube["uv"]
    if isinstance(uv, dict):
        # 逐面 UV（Blockbench 导出常见）：每面自带 uv 与 uv_size
        uv_rects = {}
        for f, spec in uv.items():
            uu, vv = spec.get("uv", [0, 0])
            ss = spec.get("uv_size", [0, 0])
            uv_rects[f] = (uu, vv, abs(ss[0]), abs(ss[1]))
    else:
        u, v = uv[0], uv[1]
        uv_rects = {
            "east": (u, v + d, d, h),
            "north": (u + d, v + d, w, h),
            "west": (u + d + w, v + d, d, h),
            "south": (u + 2 * d + w, v + d, w, h),
            "up": (u + d, v, w, d),
            "down": (u + d + w, v, w, d),
        }
    corners = {
        "north": [(x1, y1, z0), (x0, y1, z0), (x0, y0, z0), (x1, y0, z0)],
        "south": [(x0, y1, z1), (x1, y1, z1), (x1, y0, z1), (x0, y0, z1)],
        "east": [(x1, y1, z1), (x1, y1, z0), (x1, y0, z0), (x1, y0, z1)],
        "west": [(x0, y1, z0), (x0, y1, z1), (x0, y0, z1), (x0, y0, z0)],
        "up": [(x0, y1, z0), (x1, y1, z0), (x1, y1, z1), (x0, y1, z1)],
        "down": [(x0, y0, z1), (x1, y0, z1), (x1, y0, z0), (x0, y0, z0)],
    }
    out = []
    for f in FACES:
        rect = uv_rects.get(f)
        if rect is None:
            continue
        cu, cv, cw, ch = rect
        if cw <= 0 or ch <= 0:
            continue
        u0, v0 = cu / tex_w, cv / tex_h
        u1, v1 = (cu + cw) / tex_w, (cv + ch) / tex_h
        uv = [(u0, v0), (u1, v0), (u1, v1), (u0, v1)]
        pts = np.array(corners[f], dtype=float)
        out.append((pts, uv))
    return out


def build_primitives(geo, tex_w, tex_h):
    bones, mats = bone_world_matrices(geo)
    prims = []
    for name, b in bones.items():
        cubes = b.get("cubes") or []
        if not cubes:
            continue
        bm = mats[name]
        for c in cubes:
            cm = mat4(rot=c.get("rotation"), pivot=c.get("pivot", c["origin"]))
            m = bm @ cm
            for pts, uv in cube_faces(c, tex_w, tex_h):
                hp = np.hstack([pts, np.ones((4, 1))])
                tp = (m @ hp.T).T[:, :3]
                prims.append((tp, uv))
    return prims


def render(geo_path, tex_path, size=520, yaw=28.0, pitch=8.0, bg=(24, 26, 32)):
    geo = load_geo(geo_path)
    desc = geo.get("description", {})
    tw = desc.get("texture_width", 256)
    th = desc.get("texture_height", 256)
    tex = Image.open(tex_path).convert("RGBA")
    tw, th = tex.width, tex.height
    tarr = np.asarray(tex, dtype=np.uint8)

    prims = build_primitives(geo, tw, th)

    # 所有顶点转到相机空间（yaw 绕 y、pitch 绕 x）
    allp = np.concatenate([p for p, _ in prims], axis=0)
    cy, sy = math.cos(math.radians(yaw)), math.sin(math.radians(yaw))
    cp, sp = math.cos(math.radians(pitch)), math.sin(math.radians(pitch))
    ry = np.array([[cy, 0, sy], [0, 1, 0], [-sy, 0, cy]])
    rx = np.array([[1, 0, 0], [0, cp, -sp], [0, sp, cp]])
    view = (rx @ ry)
    world = allp - np.array([0.0, allp[:, 1].mean(), 0.0])
    cam = (view @ world.T).T
    xmin, xmax = cam[:, 0].min(), cam[:, 0].max()
    ymin, ymax = cam[:, 1].min(), cam[:, 1].max()

    pad = 24
    # 按高度定比例：九尾、魔法阵这类变种横向很宽，若按外接框等比缩放，人物会被缩得很小
    scale = (size - 2 * pad) / max(ymax - ymin, 1e-6)
    W = int((xmax - xmin) * scale) + 2 * pad
    H = int((ymax - ymin) * scale) + 2 * pad
    img = Image.new("RGBA", (W, H), bg + (255,))
    depth = np.full((H, W), -1e9, dtype=float)
    buf = np.zeros((H, W, 4), dtype=np.uint8)

    def to_screen(c):
        sx = (c[:, 0] - xmin) * scale + pad
        sy = (ymax - c[:, 1]) * scale + pad
        return np.stack([sx, sy], axis=1), c[:, 2]

    tris = []
    for pts, uv in prims:
        hp = np.hstack([pts, np.ones((4, 1))])
        cam3 = (view @ (hp[:, :3] - np.array([0.0, allp[:, 1].mean(), 0.0])).T).T[:, :3]
        scr, z = to_screen(cam3)
        tris.append((scr, np.array(uv), z))

    order = sorted(range(len(tris)), key=lambda i: -(tris[i][2].mean()))
    for idx in order:
        scr, uv, z = tris[idx]
        for tri in ((0, 1, 2), (0, 2, 3)):
            p2 = scr[list(tri)]
            t2 = uv[list(tri)]
            z2 = z[list(tri)]
            raster_tri(buf, depth, p2, t2, z2, tarr, W, H)

    img = Image.fromarray(buf, "RGBA")
    return img


def raster_tri(buf, depth, p2, t2, z2, tarr, W, H):
    x0 = max(int(math.floor(p2[:, 0].min())), 0)
    x1 = min(int(math.ceil(p2[:, 0].max())), W - 1)
    y0 = max(int(math.floor(p2[:, 1].min())), 0)
    y1 = min(int(math.ceil(p2[:, 1].max())), H - 1)
    if x1 < x0 or y1 < y0:
        return
    xs = np.arange(x0, x1 + 1) + 0.5
    ys = np.arange(y0, y1 + 1) + 0.5
    gx, gy = np.meshgrid(xs, ys)
    ax, ay = p2[0]
    bx, by = p2[1]
    cx, cy = p2[2]
    den = (by - cy) * (ax - cx) + (cx - bx) * (ay - cy)
    if abs(den) < 1e-9:
        return
    w0 = ((by - cy) * (gx - cx) + (cx - bx) * (gy - cy)) / den
    w1 = ((cy - ay) * (gx - cx) + (ax - cx) * (gy - cy)) / den
    w2 = 1.0 - w0 - w1
    mask = (w0 >= -1e-6) & (w1 >= -1e-6) & (w2 >= -1e-6)
    if not mask.any():
        return
    zz = w0 * z2[0] + w1 * z2[1] + w2 * z2[2]
    sub = depth[y0:y1 + 1, x0:x1 + 1]
    m2 = mask & (zz > sub)
    if not m2.any():
        return
    u = w0 * t2[0][0] + w1 * t2[1][0] + w2 * t2[2][0]
    v = w0 * t2[0][1] + w1 * t2[1][1] + w2 * t2[2][1]
    th, tw = tarr.shape[:2]
    px = np.clip((u * tw).astype(int), 0, tw - 1)
    py = np.clip((v * th).astype(int), 0, th - 1)
    cols = tarr[py, px]
    alpha = cols[..., 3] > 8
    m3 = m2 & alpha
    if not m3.any():
        return
    sub[m3] = zz[m3]
    buf[y0:y1 + 1, x0:x1 + 1][m3] = cols[m3]


def contact_sheet(ids, out_path, cols=4, cell=360):
    rows = (len(ids) + cols - 1) // cols
    label_h = 26
    W = cols * cell
    H = rows * (cell + label_h)
    sheet = Image.new("RGBA", (W, H), (18, 19, 24, 255))
    draw = ImageDraw.Draw(sheet)
    try:
        font = ImageFont.truetype("C:/Windows/Fonts/msyh.ttc", 16)
    except Exception:
        font = ImageFont.load_default()
    for i, name in enumerate(ids):
        geo = os.path.join(GEO_DIR, name + ".json")
        tex = os.path.join(TEX_DIR, name + ".png")
        if not os.path.exists(geo) or not os.path.exists(tex):
            print("skip", name)
            continue
        img = render(geo, tex, size=cell - 12)
        img.thumbnail((cell - 12, cell - 12))
        cx = (i % cols) * cell
        cy = (i // cols) * (cell + label_h)
        sheet.paste(img, (cx + (cell - img.width) // 2, cy + (cell - img.height) // 2), img)
        label = name.replace("winefox", "winefox")
        draw.text((cx + 8, cy + cell + 3), label, font=font, fill=(225, 225, 235, 255))
    sheet.convert("RGB").save(out_path, quality=92)
    print("saved", out_path, sheet.size)


if __name__ == "__main__":
    which = sys.argv[1] if len(sys.argv) > 1 else "base"
    if which == "base":
        img = render(os.path.join(GEO_DIR, "winefox.json"), os.path.join(TEX_DIR, "winefox.png"))
        img.convert("RGB").save(os.path.join(OUT_DIR, "winefox_base.png"))
        print("ok", img.size)
    else:
        ids = [
            "winefox", "winefox_blue", "winefox_nine_tailed", "winefox_hanfu",
            "winefox_new_year", "winefox_jk", "winefox_astronaut", "winefox_kongfu",
            "winefox_magical", "winefox_salesperson", "winefox_little", "winefox_matured",
            "winefox_momo", "winefox_wedding", "winefox_saint", "winefox_tactics",
            "winefox_mini", "winefox_elf", "winefox_survivor",
        ]
        contact_sheet(ids, os.path.join(OUT_DIR, "winefox_sheet.png"))
