"""从用户给的 logo 图生成两套 1024×1024 启动图标源图。

输入：一张白底、蓝色渐变星形环标的图（jpg/png 均可）。
输出：
  icon-src/icon-star-1024.png    白底 + 原色蓝标
  icon-src/icon-classic-1024.png 深色底 + 青→蓝渐变标（同一个字形的第二种配色）

构建脚本 app/build.gradle.kts 的 GenLauncherIcons 会把图整幅铺进 108dp 的自适应画布
（alpha 强制不透明），再用 45% 圆角遮罩生成 app 内使用的 atlas_rounded_icon。
所以这里必须输出**满幅、无透明、字形居中留白**的方形图。

抠图做法：只认「蓝色/青色」像素（b−r 明显为大），这样 JPEG 压缩在角落留下的浅灰杂点
根本进不了遮罩；再用包围盒裁切 + 居中留白，字形不会偏心。

用法：python make_icons.py <源图路径>
"""
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageFilter

SIZE = 1024
GLYPH_RATIO = 0.70          # 字形占画布的比例（自适应图标还会裁掉边角）
WHITE = (255, 255, 255)
DARK = (14, 23, 38)         # 深色版背景 #0E1726
GRAD_TOP = (124, 224, 249)  # #7CE0F9
GRAD_BOTTOM = (59, 130, 246)  # #3B82F6


def glyph_layer(src: Image.Image) -> Image.Image:
    """把白底图里的蓝/青字形抠出来 → RGBA，居中缩放到 SIZE×SIZE（背景透明）。"""
    img = src.convert("RGB")
    a = np.asarray(img).astype(np.int16)
    r, g, b = a[:, :, 0], a[:, :, 1], a[:, :, 2]

    # 只保留明显偏蓝/偏青的像素：白底、灰边、角落杂点都不满足
    blue = ((b - r) > 40) | ((b - g) > 25)

    # 形态学开运算：抹掉 1–2px 的孤立噪点，环和弧的粗细远大于此，不受影响
    bm = Image.fromarray((blue * 255).astype(np.uint8), mode="L")
    bm = bm.filter(ImageFilter.MinFilter(3)).filter(ImageFilter.MaxFilter(3))
    blue = np.asarray(bm) > 127

    # 不透明度还是按“离白有多远”，乘上蓝色遮罩后杂点直接归零
    dist = np.clip((255 - a.min(axis=2) - 10) / 55.0, 0.0, 1.0)
    alpha_np = (dist * blue * 255).astype(np.uint8)
    alpha = Image.fromarray(alpha_np, mode="L").filter(ImageFilter.GaussianBlur(0.7))

    rgba = img.convert("RGBA")
    rgba.putalpha(alpha)

    # 用蓝色遮罩算包围盒：字形（环 / 星 / 三条弧）
    ys, xs = np.nonzero(blue)
    if len(xs) == 0:
        raise SystemExit("没在源图里找到蓝色字形")
    x0, x1, y0, y1 = xs.min(), xs.max() + 1, ys.min(), ys.max() + 1

    # 取能包住字形的正方形（以字形中心为中心），四周各留 4% 余量
    side = int(max(x1 - x0, y1 - y0) * 1.08)
    cx, cy = (x0 + x1) // 2, (y0 + y1) // 2
    box = (cx - side // 2, cy - side // 2, cx + side // 2, cy + side // 2)
    layer = Image.new("RGBA", (side, side), (0, 0, 0, 0))
    layer.paste(rgba.crop((max(box[0], 0), max(box[1], 0), min(box[2], img.width), min(box[3], img.height))),
                (max(0, -box[0]), max(0, -box[1])))

    target = int(SIZE * GLYPH_RATIO)
    layer = layer.resize((target, target), Image.LANCZOS)

    canvas = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    canvas.alpha_composite(layer, ((SIZE - target) // 2, (SIZE - target) // 2))
    return canvas


def vertical_gradient(top: tuple, bottom: tuple) -> Image.Image:
    g = Image.new("RGB", (1, SIZE))
    for y in range(SIZE):
        t = y / (SIZE - 1)
        g.putpixel((0, y), tuple(round(top[i] + (bottom[i] - top[i]) * t) for i in range(3)))
    return g.resize((SIZE, SIZE), Image.BILINEAR)


def main(src_path: str) -> None:
    src = Image.open(src_path)
    glyph = glyph_layer(src)
    out = Path(__file__).resolve().parent

    # 1) 白底 + 原色蓝标
    star = Image.new("RGB", (SIZE, SIZE), WHITE)
    star.paste(glyph, (0, 0), glyph)
    star.save(out / "icon-star-1024.png", optimize=True)

    # 2) 深色底 + 青→蓝渐变标（同一个字形，用作「经典」配色）
    grad = vertical_gradient(GRAD_TOP, GRAD_BOTTOM).convert("RGB")
    base = Image.new("RGB", (SIZE, SIZE), DARK)
    base.paste(grad, (0, 0), glyph)
    base.save(out / "icon-classic-1024.png", optimize=True)

    for name in ("icon-star-1024.png", "icon-classic-1024.png"):
        p = out / name
        with Image.open(p) as im:
            print(f"{name}: {im.size[0]}x{im.size[1]} {im.mode} {p.stat().st_size // 1024} KB")


if __name__ == "__main__":
    if len(sys.argv) < 2:
        raise SystemExit("用法: python make_icons.py <源图路径>")
    main(sys.argv[1])
