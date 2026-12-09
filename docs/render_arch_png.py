# -*- coding: utf-8 -*-
"""把 build_arch_figs.py 生成的三张 draw.io 图渲染成 PNG。

draw.io 桌面版没装，而论文插图需要 PNG。两者共用同一份坐标与样式常量，
所以这里用 matplotlib 按生成器算好的绝对折线直接画 —— 改坐标只需改一处，
PNG 与 drawio 源文件不会各画各的。

这也是布局校验：文字溢出框、连线穿框、元素重叠在图上能直接看出来。
"""
import os
import re
import sys

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
from matplotlib.patches import Rectangle, FancyArrow

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import build_arch_figs as B

BASE = os.path.dirname(os.path.abspath(__file__))

plt.rcParams["font.sans-serif"] = ["SimSun", "Microsoft YaHei", "SimHei"]
plt.rcParams["axes.unicode_minus"] = False

PX = 1 / 40.0          # 40 px = 1 cm，与 dataset/fig_struct.py 一致
STROKE = "#3A3A3A"
TEXT = "#1A1A1A"
FILL = "#FFFFFF"
LAYER_FILL = "#F2F2F2"


def _wrap(text, width_px, font_px):
    """按框宽折行。中文按字宽算，英文按半个字宽算，避免文字溢出框。"""
    lines = []
    for para in text.split("<br>"):
        cur, cur_w = "", 0.0
        for ch in para:
            w = font_px * (0.5 if ord(ch) < 128 else 1.0)
            if cur_w + w > width_px - 10:
                lines.append(cur)
                cur, cur_w = "", 0.0
            cur += ch
            cur_w += w
        lines.append(cur)
    return lines


def render(diagram, path):
    fig, ax = plt.subplots(figsize=(diagram.w * PX, diagram.h * PX), dpi=200)
    ax.set_xlim(0, diagram.w)
    ax.set_ylim(diagram.h, 0)          # y 向下，与 draw.io 一致
    ax.axis("off")
    ax.set_aspect("equal")

    # ---- 节点 ----
    for cell in diagram.nodes:
        m = re.search(r'id="([^"]+)" value="([^"]*)" style="([^"]*)"', cell)
        g = re.search(r'x="([^"]*)" y="([^"]*)" width="([^"]*)" height="([^"]*)"', cell)
        if not (m and g):
            continue
        value, style = m.group(2), m.group(3)
        x, y, w, h = (float(g.group(i)) for i in range(1, 5))

        if f"fillColor={STROKE}" in style and w <= 3:
            ax.add_patch(Rectangle((x, y), w, h, facecolor=STROKE, edgecolor="none"))
            continue

        fs = 12.0
        fm = re.search(r"fontSize=(\d+)", style)
        if fm:
            fs = float(fm.group(1))
        bold = "fontStyle=1" in style
        dashed = "dashed=1" in style
        fill = (LAYER_FILL if "fillColor=#F2F2F2" in style
                else "none" if "fillColor=none" in style else FILL)

        ax.add_patch(Rectangle(
            (x, y), w, h, facecolor=fill, edgecolor=STROKE, linewidth=0.9,
            linestyle=(0, (4, 3)) if dashed else "solid"))

        if not value:
            continue
        # draw.io 的 fontSize 单位是 px，matplotlib 的 fontsize 是 pt（1pt ≈ 1.333px）
        pt = fs / 1.333
        lines = _wrap(value, w, fs)
        line_h = pt * 1.4
        ty = y + h / 2 + (line_h * len(lines)) / 2 - line_h * 0.8
        for ln in lines:
            ax.text(x + w / 2, ty, ln, ha="center", va="baseline",
                    fontsize=pt, color=TEXT,
                    fontweight="bold" if bold else "normal")
            ty -= line_h

    # ---- 边：直接用生成器算好的绝对折线 ----
    for pts, label in diagram.routes:
        for i in range(len(pts) - 1):
            ax.plot([pts[i][0], pts[i + 1][0]], [pts[i][1], pts[i + 1][1]],
                    color=STROKE, linewidth=0.9, solid_capstyle="butt", zorder=2)
        ax.add_patch(FancyArrow(
            pts[-2][0], pts[-2][1],
            pts[-1][0] - pts[-2][0], pts[-1][1] - pts[-2][1],
            width=0.01, head_width=6, head_length=7,
            length_includes_head=True, color=STROKE, zorder=3))
        if label:
            # 标签放在最长的那一段上，避开拐角
            best = max(range(len(pts) - 1),
                       key=lambda i: abs(pts[i + 1][0] - pts[i][0]) + abs(pts[i + 1][1] - pts[i][1]))
            mx = (pts[best][0] + pts[best + 1][0]) / 2
            my = (pts[best][1] + pts[best + 1][1]) / 2
            ax.text(mx, my - 4, label, ha="center", va="bottom",
                    fontsize=10 / 1.333, color=TEXT, zorder=4,
                    bbox=dict(boxstyle="square,pad=0.15", facecolor="white",
                              edgecolor="none"))

    fig.savefig(path, bbox_inches="tight", pad_inches=0.12, facecolor="white")
    plt.close(fig)
    print(f"已渲染 {os.path.basename(path)}")


if __name__ == "__main__":
    render(B.build_architecture(), os.path.join(BASE, "图3.1_系统总体架构图.png"))
    render(B.build_deployment(), os.path.join(BASE, "图3.2_系统部署图.png"))
    render(B.build_sign_sequence(), os.path.join(BASE, "图3.3_交接签收时序图.png"))
