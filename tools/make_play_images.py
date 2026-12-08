#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""플레이 콘솔 등록용 이미지 생성.

- 앱 아이콘 512x512 PNG  → /workspace/downloads/ai-call-radar-512.png  (32-bit, 1MB 이하)
- 그래픽 이미지 1024x500 → /workspace/downloads/ai-call-radar-feature.png (24-bit, 알파 없음)

원본: /workspace/ai-call-radar/icon-512.png (레이더 로고)
색은 앱 res/values/colors.xml 과 맞춘다.
실행: python3 tools/make_play_images.py
"""
import math
import os

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

SRC = "/workspace/ai-call-radar/icon-512.png"
OUT_DIR = "/workspace/downloads"
FONT_REG = "/usr/share/fonts/pickle-hwp/NotoSansCJKkr-Regular.otf"

BG = (11, 15, 23)        # #0B0F17
SURFACE = (19, 26, 38)   # #131A26
TEXT = (241, 245, 249)   # #F1F5F9
MUTED = (148, 163, 184)  # #94A3B8
ACCENT = (56, 189, 248)  # #38BDF8
GOOD = (52, 211, 153)    # #34D399


def font(size: int, bold: bool = False) -> ImageFont.FreeTypeFont:
    f = ImageFont.truetype(FONT_REG, size)
    # Noto Sans CJK KR Regular 만 있어 굵게는 stroke 로 흉내 낸다.
    f._fake_bold = 1 if bold else 0
    return f


def draw_text(d: ImageDraw.ImageDraw, xy, text, f, fill, fake_bold=0, anchor="la"):
    d.text(xy, text, font=f, fill=fill, anchor=anchor,
           stroke_width=fake_bold, stroke_fill=fill)


def gradient_bg(w: int, h: int) -> Image.Image:
    """왼쪽은 어둡게, 오른쪽 레이더 뒤쪽은 살짝 밝은 남색."""
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
    nx = xx / w
    ny = yy / h
    # 오른쪽 아래에서 퍼지는 빛
    cx, cy = 0.80, 0.52
    dist = np.sqrt(((nx - cx) * 1.15) ** 2 + (ny - cy) ** 2)
    glow = np.clip(1.0 - dist / 0.72, 0.0, 1.0) ** 1.8
    base = np.zeros((h, w, 3), dtype=np.float32)
    for i in range(3):
        base[..., i] = BG[i] + (SURFACE[i] - BG[i]) * 0.9 * glow
        base[..., i] += (ACCENT[i] - BG[i]) * 0.16 * glow ** 2
    # 아주 옅은 세로 그라데이션(위가 조금 밝음)
    v = (1.0 - ny)[..., None] * 4.0
    base += v
    return Image.fromarray(np.clip(base, 0, 255).astype(np.uint8), "RGB")


def key_blend(base: Image.Image, art: Image.Image, xy) -> Image.Image:
    """로고의 청록 링·스윕·흰 도트만 뽑아 배경에 얹는다 — 어두운 사각 배경은 버려서 경계가 없다."""
    b = np.asarray(base.convert("RGB"), dtype=np.float32)
    a = np.asarray(art.convert("RGB"), dtype=np.float32)
    cyan_key = np.clip(((a[..., 2] - a[..., 0]) - 15.0) / 50.0, 0.0, 1.0)   # 링·스윕은 B 가 R 보다 훨씬 높다
    white_key = np.clip((a.max(axis=2) - 150.0) / 40.0, 0.0, 1.0)          # 흰 표적 도트
    m = np.maximum(cyan_key, white_key)
    m = m * m * (3.0 - 2.0 * m)              # smoothstep
    m = m[..., None]
    x, y = xy
    h, w = a.shape[:2]
    region = b[y:y + h, x:x + w]
    b[y:y + h, x:x + w] = region * (1.0 - m) + np.maximum(a, region * 0.2) * m
    return Image.fromarray(np.clip(b, 0, 255).astype(np.uint8), "RGB")


def make_feature() -> Image.Image:
    W, H = 1024, 500
    img = gradient_bg(W, H)

    # --- 레이더 로고 (오른쪽) ----------------------------------------
    logo = Image.open(SRC).convert("RGB")
    size = 420
    logo = logo.resize((size, size), Image.LANCZOS)
    cx, cy = 790, 250

    # 로고 뒤 은은한 후광
    halo = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    hd = ImageDraw.Draw(halo)
    hd.ellipse([cx - 240, cy - 240, cx + 240, cy + 240], fill=ACCENT + (46,))
    halo = halo.filter(ImageFilter.GaussianBlur(70))
    img = Image.alpha_composite(img.convert("RGBA"), halo).convert("RGB")

    # 사각 경계가 보이지 않게 밝은 부분만 합성
    img = key_blend(img, logo, (cx - size // 2, cy - size // 2))

    d = ImageDraw.Draw(img)

    # --- 왼쪽 텍스트 --------------------------------------------------
    x = 74
    draw_text(d, (x, 74), "AI  CALL  RADAR", font(21, True), ACCENT, fake_bold=1)
    draw_text(d, (x - 3, 102), "AI 콜레이더", font(76, True), TEXT, fake_bold=2)
    draw_text(d, (x, 222), "대리운전 기사용", font(24), MUTED)
    draw_text(d, (x - 1, 252), "500m 순번·공백 레이더", font(33, True), ACCENT, fake_bold=1)

    # 구분선
    d.rounded_rectangle([x, 312, x + 76, 316], radius=2, fill=(45, 58, 78))

    # 설명 3줄
    lines = [
        ("콜 화면은 읽기만 · 자동 수락 없음", GOOD),
        ("현금 20% 수수료 뺀 실수령 계산", MUTED),
        ("운행일지 · 근처 콜 알림 · 플로팅 바", MUTED),
    ]
    y = 338
    for text, color in lines:
        d.ellipse([x + 1, y + 9, x + 9, y + 17], fill=GOOD if color is GOOD else (71, 85, 105))
        draw_text(d, (x + 24, y), text, font(23), color)
        y += 46

    return img.convert("RGB")


def main() -> None:
    os.makedirs(OUT_DIR, exist_ok=True)

    # 512x512 앱 아이콘 (플레이 콘솔: 32-bit PNG, 1MB 이하)
    icon = Image.open(SRC).convert("RGBA")
    if icon.size != (512, 512):
        icon = icon.resize((512, 512), Image.LANCZOS)
    icon_path = os.path.join(OUT_DIR, "ai-call-radar-512.png")
    icon.save(icon_path, "PNG", optimize=True)

    feature = make_feature()
    feature_path = os.path.join(OUT_DIR, "ai-call-radar-feature.png")
    feature.save(feature_path, "PNG", optimize=True)

    for p in (icon_path, feature_path):
        im = Image.open(p)
        print(f"{p}  {im.size}  {im.mode}  {os.path.getsize(p)/1024:.0f} KB")


if __name__ == "__main__":
    main()
