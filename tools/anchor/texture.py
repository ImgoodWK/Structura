"""生成 AI 定位方块的 64×64 贴图。需要 Pillow，可加 --preview 输出离线预览。"""
import argparse
import math
from pathlib import Path
from random import Random

from PIL import Image


PROJ = Path(__file__).resolve().parents[2]
BLOCKS = PROJ / "src/main/resources/assets/structura/textures/blocks"
SIZE = 64


def pixel(x, y):
    """返回底色、高度、平滑度、F0 和自发光。四个方向共用同一套距离。"""
    u, v = sorted((abs(x - 31.5), abs(y - 31.5)))
    edge = int(32 - v)
    diamond = int(u + v)
    radius = math.hypot(u, v)

    # 切角石墨外壳，外缘和内压条各留一条亮边。
    if edge < 6 or diamond >= 47:
        if (edge >= 5 and diamond == 47) or (edge == 5 and diamond < 47):
            return (8, 14, 22), 0.0, 48, 8, 0
        bolt = math.hypot(u - 26, v - 26)
        if bolt < 1.55:
            return (123, 139, 154), 0.7, 175, 16, 0
        if bolt < 2.9:
            return (12, 20, 28), 0.05, 80, 10, 0
        if edge == 0:
            return (19, 28, 38), 0.05, 78, 12, 0
        if edge == 1:
            return (91, 110, 130), 0.7, 170, 18, 0
        if 2 <= edge <= 4 and 6 < u < 8:
            return (21, 30, 39), 0.51, 75, 10, 0
        if (edge == 4 and diamond <= 48) or (edge >= 4 and diamond == 48):
            return (45, 58, 72), 0.62, 116, 16, 0
        return (65, 80, 96), 0.96, 145, 16, 0

    # 白色陶瓷取景框，端部与外角倒角。
    if 11 < u and 19 < v < 24 and diamond <= 45 and v - u <= 11:
        return (219, 231, 236), 0.58, 96, 11, 0

    # 橙色刻度向内收尖，和中心青灯之间留出深色间隔。
    if 20 < v < 25 and u < v - 19:
        return (255, 157, 57), 0.24, 115, 12, 165

    # 凹入的圆形仪表盘。
    if radius >= 21:
        return (34, 47, 62), 0.3, 98, 13, 0
    if radius >= 20:
        return (9, 16, 24), 0.0, 55, 10, 0
    if radius >= 19:
        return (61, 82, 98), 0.38, 135, 16, 0

    # 中央菱形光导环和光点。按项目约定 _s.a = 255 表示关闭自发光。
    if 12 <= diamond <= 17 or (u < 2 and 8 < v < 12):
        if u < 2 and v < 13:
            return (99, 253, 255), 0.15, 158, 12, 244
        if diamond in (12, 17):
            return (3, 190, 221), 0.08, 155, 11, 199
        return (66, 244, 255), 0.14, 165, 11, 240
    if diamond == 5:
        return (35, 223, 251), 0.17, 170, 12, 232
    if diamond <= 4:
        return (177, 255, 255), 0.18, 165, 11, 250
    # 无光影时也保留玻璃底面上的青色反光。
    glow = math.exp(-max(0, abs(diamond - 14.5) - 2.5) / 2.6)
    return (8, 24 + 59 * glow, 37 + 67 * glow), -0.05, 148, 12, 0


def byte(value):
    return max(0, min(255, round(value)))


def build():
    albedo, normal, spec = (Image.new("RGBA", (SIZE, SIZE)) for _ in range(3))
    rng = Random(197)
    cells = [[pixel(x, y) for x in range(SIZE)] for y in range(SIZE)]
    for y, row in enumerate(cells):
        for x, (color, height, smooth, f0, emissive) in enumerate(row):
            # 与项目机器贴图一致，侧面 UV 镜像时只用竖直斜率。
            slope = (cells[(y + 1) % SIZE][x][1] - cells[y - 1][x][1]) / 2
            scale = 127.5 / math.hypot(slope, 1)
            normal.putpixel((x, y), (128, byte(127.5 - slope * scale), byte(127.5 + scale), 255))
            grain = rng.uniform(-3, 3)
            shade = 0 if emissive else 32 * slope + 5 * height + grain + (31.5 - y) * 0.09
            albedo.putpixel((x, y), tuple(byte(c + shade) for c in color) + (255,))
            spec.putpixel((x, y), (byte(smooth + grain), f0, 0, emissive))
    return albedo, normal, spec


def preview(face):
    """左侧放大图，中间为三面同纹理的模拟，右侧为 64、32、16 像素及放大图。"""
    sheet = Image.new("RGB", (1112, 432), (148, 152, 160))
    sheet.paste(face.resize((384, 384), Image.Resampling.NEAREST), (24, 24))
    half = 168
    for y in range(2 * half):
        for x in range(2 * half):
            dx, dy = (x + 0.5) / half - 1, (y + 0.5) / half
            if abs(dx) / 2 > min(dy, 2 - dy):
                continue
            if dy < 1 - abs(dx) / 2:
                u, v, light = dy + dx / 2, dy - dx / 2, 1.0
            else:
                u, v = dx % 1, dy - 1 + abs(dx) / 2
                light = 0.60 if dx > 0 else 0.80
            color = face.getpixel((int(u * SIZE), int(v * SIZE)))
            sheet.putpixel((440 + x, 48 + y), tuple(byte(light * c) for c in color[:3]))
    for i, size in enumerate((64, 32, 16)):
        reduced = face.resize((size, size), Image.Resampling.BOX)
        sheet.paste(reduced, (864 - size // 2, 88 + i * 128 - size // 2))
        sheet.paste(reduced.resize((112, 112), Image.Resampling.NEAREST), (952, 32 + i * 128))
    path = PROJ / "build/anchor/preview.png"
    path.parent.mkdir(parents=True, exist_ok=True)
    sheet.save(path)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--preview", action="store_true")
    args = parser.parse_args()
    textures = build()
    for suffix, texture in zip(("", "_n", "_s"), textures):
        texture.save(BLOCKS / f"agent_anchor{suffix}.png")
    if args.preview:
        preview(textures[0])
