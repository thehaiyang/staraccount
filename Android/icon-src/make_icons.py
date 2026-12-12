"""从白底 logo 图生成两套 1024×1024 启动图标源图。

输入：一张白底、蓝色渐变星形环标的图（jpg/png 均可）。
输出（都是**浅色底**，不放深色底——深底在浅色桌面上像一块黑洞）：
  icon-src/icon-star-1024.png    白底 + 原色渐变标
  icon-src/icon-classic-1024.png 白底 + 单色蓝标（渐变压平，第二种配色）

构图规则（2.14 修订）：
  居中基准不是「所有蓝像素的包围盒」，而是**最大的那块连通域（外环）**的包围盒。
  三条弧在右上方，会把整体包围盒往上右拽，按它居中就会显得字形偏下。

构建脚本 app/build.gradle.kts 的 GenLauncherIcons 会把图整幅铺进 108dp 的自适应画布
（alpha 强制不透明），再用 45% 圆角遮罩生成 app 内使用的 atlas_rounded_icon。

用法：python make_icons.py <源图路径> [预览输出.png]
"""
import sys
from collections import deque
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

SIZE = 1024
GLYPH_RATIO = 0.72          # 外环直径占画布的比例（自适应图标还会裁掉边角）
WHITE = (255, 255, 255)
SOLID_BLUE = (37, 99, 235)  # #2563EB，「经典」用单色


def blue_mask(img: Image.Image) -> np.ndarray:
    """只认偏蓝 / 偏青的像素：白底、灰边、JPEG 角落杂点都不满足。"""
    a = np.asarray(img.convert("RGB")).astype(np.int16)
    r, g, b = a[:, :, 0], a[:, :, 1], a[:, :, 2]
    m = ((b - r) > 40) | ((b - g) > 25)
    im = Image.fromarray((m * 255).astype(np.uint8), mode="L")
    im = im.filter(ImageFilter.MinFilter(3)).filter(ImageFilter.MaxFilter(3))   # 去孤立噪点
    return np.asarray(im) > 127


def largest_piece_bbox(mask: np.ndarray) -> tuple:
    """在 256 缩略图上找最大连通域（外环），返回它在原图坐标里的包围盒。"""
    h, w = mask.shape
    small = Image.fromarray((mask * 255).astype(np.uint8), mode="L").resize((256, 256), Image.BILINEAR)
    px = small.load()
    seen = [[False] * 256 for _ in range(256)]
    best, best_cells = 0, []
    for y in range(256):
        for x in range(256):
            if seen[y][x] or px[x, y] < 40:
                continue
            q = deque([(x, y)])
            seen[y][x] = True
            cells = []
            while q:
                cx, cy = q.popleft()
                cells.append((cx, cy))
                for nx, ny in ((cx + 1, cy), (cx - 1, cy), (cx, cy + 1), (cx, cy - 1)):
                    if 0 <= nx < 256 and 0 <= ny < 256 and not seen[ny][nx] and px[nx, ny] >= 40:
                        seen[ny][nx] = True
                        q.append((nx, ny))
            if len(cells) > best:
                best, best_cells = len(cells), cells
    xs = [c[0] for c in best_cells]
    ys = [c[1] for c in best_cells]
    kx, ky = w / 256.0, h / 256.0
    return (min(xs) * kx, min(ys) * ky, (max(xs) + 1) * kx, (max(ys) + 1) * ky)


def glyph_layer(img: Image.Image) -> tuple:
    """返回 (字形 RGBA 层, 单色遮罩)，已按外环居中缩放。"""
    mask = blue_mask(img)
    a = np.asarray(img.convert("RGB")).astype(np.int16)
    dist = np.clip((255 - a.min(axis=2) - 10) / 55.0, 0.0, 1.0)
    alpha = Image.fromarray((dist * mask * 255).astype(np.uint8), mode="L").filter(ImageFilter.GaussianBlur(0.7))

    rgba = img.convert("RGB").convert("RGBA")
    rgba.putalpha(alpha)

    x0, y0, x1, y1 = largest_piece_bbox(mask)
    cx, cy = (x0 + x1) / 2.0, (y0 + y1) / 2.0
    side = max(x1 - x0, y1 - y0) * 1.10           # 外环 + 一点点余量
    box = (cx - side / 2, cy - side / 2, cx + side / 2, cy + side / 2)

    target = int(SIZE * GLYPH_RATIO)
    layer = Image.new("RGBA", (target, target), (0, 0, 0, 0))
    crop = rgba.crop((round(box[0]), round(box[1]), round(box[2]), round(box[3]))).resize((target, target), Image.LANCZOS)
    layer.alpha_composite(crop)

    canvas = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    off = (SIZE - target) // 2
    canvas.alpha_composite(layer, (off, off))
    return canvas, canvas.getchannel("A")


def preview(icon: Image.Image, path: Path, n: int = 320) -> None:
    """按桌面的样子预览：圆形遮罩 + 深色桌面底。"""
    art = icon.resize((n, n), Image.LANCZOS).convert("RGBA")
    mask = Image.new("L", (n, n), 0)
    ImageDraw.Draw(mask).ellipse((0, 0, n - 1, n - 1), fill=255)
    out = Image.new("RGB", (n + 40, n + 40), (18, 20, 26))
    out.paste(art, (20, 20), mask)
    out.save(path)
    print(f"preview: {path.name}")


def main(src_path: str, preview_path: str | None = None) -> None:
    img = Image.open(src_path)
    glyph, mask = glyph_layer(img)
    out = Path(__file__).resolve().parent

    # 1) 白底 + 原色渐变标（「星轨」）
    star = Image.new("RGB", (SIZE, SIZE), WHITE)
    star.paste(glyph, (0, 0), glyph)
    star.save(out / "icon-star-1024.png", optimize=True)

    # 2) 白底 + 单色蓝标（「经典」）
    solid = Image.new("RGB", (SIZE, SIZE), SOLID_BLUE)
    classic = Image.new("RGB", (SIZE, SIZE), WHITE)
    classic.paste(solid, (0, 0), mask)
    classic.save(out / "icon-classic-1024.png", optimize=True)

    for name in ("icon-star-1024.png", "icon-classic-1024.png"):
        p = out / name
        with Image.open(p) as im:
            print(f"{name}: {im.size[0]}x{im.size[1]} {im.mode} {p.stat().st_size // 1024} KB")

    if preview_path:
        preview(star, Path(preview_path))


if __name__ == "__main__":
    if len(sys.argv) < 2:
        raise SystemExit("用法: python make_icons.py <源图路径> [预览输出.png]")
    main(sys.argv[1], sys.argv[2] if len(sys.argv) > 2 else None)
