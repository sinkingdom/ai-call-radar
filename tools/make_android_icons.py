#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""안드로이드 런처 아이콘 생성.

원본: /workspace/ai-call-radar/icon-512.png (레이더 로고, 512x512)
- 레거시 mipmap: ic_launcher.png(정사각), ic_launcher_round.png(원형)
- 어댑티브 아이콘 전경: ic_launcher_foreground.png (108dp 캔버스, 안전 영역 안에 로고)

실행: python3 tools/make_android_icons.py
"""
import os
from PIL import Image, ImageDraw, ImageFilter

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
RES = os.path.join(ROOT, "app", "src", "main", "res")
SRC = "/workspace/ai-call-radar/icon-512.png"

BG = (11, 15, 23)            # #0B0F17 — 아이콘 배경과 같은 색
DENSITIES = {                # 이름: (레거시 배율, 어댑티브 전경 px)
    "mdpi": (48, 108),
    "hdpi": (72, 162),
    "xhdpi": (96, 216),
    "xxhdpi": (144, 324),
    "xxxhdpi": (192, 432),
}
LEGACY_FILL = 1.00           # 레거시 정사각: 아이콘을 꽉 채움
ROUND_FILL = 0.94            # 원형: 점(도트)이 원 밖으로 잘리지 않게 살짝 줄임
ADAPTIVE_FILL = 0.64         # 어댑티브: 108dp 중 가운데 72dp 안전 영역에 맞춤


def load_src() -> Image.Image:
    im = Image.open(SRC).convert("RGBA")
    return im


def fit(src: Image.Image, canvas: int, fill: float) -> Image.Image:
    """캔버스에 배경색을 깔고 아이콘을 fill 비율로 가운데 붙인다."""
    out = Image.new("RGBA", (canvas, canvas), BG + (255,))
    inner = max(1, int(round(canvas * fill)))
    art = src.resize((inner, inner), Image.LANCZOS)
    off = (canvas - inner) // 2
    out.alpha_composite(art, (off, off))
    return out


def round_mask(size: int) -> Image.Image:
    m = Image.new("L", (size, size), 0)
    d = ImageDraw.Draw(m)
    d.ellipse([0, 0, size - 1, size - 1], fill=255)
    return m


def adaptive_foreground(src: Image.Image, canvas: int) -> Image.Image:
    """투명 캔버스 위에 로고만 얹는다 (배경은 리소스 색 #0B0F17)."""
    out = Image.new("RGBA", (canvas, canvas), (0, 0, 0, 0))
    inner = max(1, int(round(canvas * ADAPTIVE_FILL)))
    art = src.resize((inner, inner), Image.LANCZOS)
    # 아이콘 자체 배경(가장자리 어두운 남색)도 함께 얹어 로고 주변 색이 자연스럽게 이어진다.
    off = (canvas - inner) // 2
    out.alpha_composite(art, (off, off))
    return out


def main() -> None:
    src = load_src()
    for name, (legacy_px, fg_px) in DENSITIES.items():
        d = os.path.join(RES, f"mipmap-{name}")
        os.makedirs(d, exist_ok=True)

        square = fit(src, legacy_px, LEGACY_FILL)
        square.save(os.path.join(d, "ic_launcher.png"), "PNG", optimize=True)

        rnd = fit(src, legacy_px, ROUND_FILL)
        rnd.putalpha(round_mask(legacy_px))
        rnd.save(os.path.join(d, "ic_launcher_round.png"), "PNG", optimize=True)

        adaptive_foreground(src, fg_px).save(
            os.path.join(d, "ic_launcher_foreground.png"), "PNG", optimize=True
        )
        print(f"{name}: legacy {legacy_px}px, foreground {fg_px}px")

    # 미리보기: 실제 런처에서 보이는 모습(원형·스퀴클 마스크)과 크기별 비교
    make_preview(src)


def make_preview(src: Image.Image) -> None:
    canvas = 432
    fg = adaptive_foreground(src, canvas)
    base = Image.new("RGBA", (canvas, canvas), BG + (255,))
    base.alpha_composite(fg)

    def masked(img: Image.Image, shape: str) -> Image.Image:
        m = Image.new("L", (canvas, canvas), 0)
        d = ImageDraw.Draw(m)
        if shape == "circle":
            d.ellipse([0, 0, canvas - 1, canvas - 1], fill=255)
        else:  # squircle
            d.rounded_rectangle([0, 0, canvas - 1, canvas - 1], radius=int(canvas * 0.24), fill=255)
        out = img.copy()
        out.putalpha(m)
        return out

    tile = 216
    sheet = Image.new("RGB", (tile * 5 + 40 * 6, tile + 220), (245, 247, 250))
    dr = ImageDraw.Draw(sheet)
    x = 40
    items = [
        ("adaptive circle", masked(base, "circle").resize((tile, tile), Image.LANCZOS)),
        ("adaptive squircle", masked(base, "squircle").resize((tile, tile), Image.LANCZOS)),
        ("legacy 192", fit(src, 192, LEGACY_FILL).resize((tile, tile), Image.NEAREST)),
        ("legacy round 192", fit(src, 192, ROUND_FILL).resize((tile, tile), Image.NEAREST)),
        ("48dp on 3x screen", fit(src, 144, LEGACY_FILL).resize((tile, tile), Image.NEAREST)),
    ]
    for label, img in items:
        sheet.paste(img, (x, 120), img if img.mode == "RGBA" else None)
        dr.text((x, 96), label, fill=(40, 48, 60))
        x += tile + 40
    out = "/workspace/downloads/aicall-android-icon-preview.png"
    sheet.save(out, "PNG", optimize=True)
    print("preview:", out)


if __name__ == "__main__":
    main()
