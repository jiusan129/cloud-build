# -*- coding: utf-8 -*-
"""绘制开题报告「图1.1 系统功能结构图」。

版式参照学院下发的示例图：四层结构（系统 → 端 → 模块 → 功能点），
单色细线、无填充，第三、四层竖排（旋转 90°，自上而下读），
相邻层之间走「父节点底边中点 → 母线 → 子节点顶边中点」的正交连接。

输出：
  dataset/图1.1_系统功能结构图.png      插入 docx 的位图（300 dpi，按最终尺寸出图）
  毕设材料/图1.1_系统功能结构图.drawio  可继续用 draw.io 手工微调
"""
import os

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
from matplotlib.patches import Rectangle

plt.rcParams["font.family"] = ["SimSun", "Microsoft YaHei"]
plt.rcParams["axes.unicode_minus"] = False

# ---------------------------------------------------------------- 结构数据
TITLE = "基于微信小程序的宠物运输\n全程监控系统"

# (端, [(模块, [功能点, ...]), ...])  —— 只画面向四类角色的功能，后端与算法在正文另述
BRANCHES = [
    ("客户端", [
        ("宠物与下单", ["宠物档案", "下单计价"]),
        ("运单与轨迹", ["运单跟踪", "轨迹回放"]),
        ("环境与预测", ["环境曲线", "到达预测"]),
        ("告警与签收", ["告警中心", "签收归档"]),
    ]),
    ("司机端", [
        ("任务管理", ["任务列表", "接单拒单"]),
        ("运输执行", ["位置上报", "异常上报", "到站交付"]),
    ]),
    ("客服端", [
        ("告警工单", ["工单处理", "处置归档"]),
        ("查询溯源", ["运单查询", "用户查询"]),
    ]),
    ("管理端", [
        ("数据看板", ["在途监控", "指标统计"]),
        ("账号员工", ["账号管理", "员工绑定"]),
        ("参数导出", ["参数配置", "数据导出"]),
    ]),
]

# ---------------------------------------------------------------- 几何参数（cm，按最终插入尺寸设计）
LEAF_W, PITCH = 0.52, 0.62      # 功能点框宽、相邻功能点中心距
MOD_GAP = 0.16                  # 同一端内相邻模块之间的留白
BRANCH_GAP = 0.30               # 相邻端之间的留白
MOD_W = 0.46                    # 模块框宽（窄于其下功能点总跨度，与示例图一致）

ROOT_W, ROOT_H, TOP = 7.60, 1.10, 10.30
BUS1_DY = 0.45                  # 根节点底边 → 第一道母线
L2_GAP = 0.40                   # 第一道母线 → 端节点顶边
L2_H = 0.85
BUS2_DY = 0.35                  # 端节点底边 → 第二道母线
MOD_H = 2.95
BUS3_POS = 0.45                 # 第三道母线在「模块底边—功能点顶边」之间的位置
LEAF_H = 2.25
BOTTOM = 0.50

EDGE = "#3A3A3A"
LW = 0.7
FS_ROOT, FS_L2, FS_MOD, FS_LEAF = 11.0, 9.0, 8.2, 7.6


def build_layout():
    x = 0.0
    leaves, mods, l2s = [], [], []
    for bi, (name, modlist) in enumerate(BRANCHES):
        if bi:
            x += BRANCH_GAP
        b_left = x
        mod_centers = []
        for mname, funcs in modlist:
            n = len(funcs)
            span = (n - 1) * PITCH + LEAF_W
            for k, f in enumerate(funcs):
                leaves.append(dict(x=x + k * PITCH, text=f))
            mod_centers.append(x + span / 2)
            mods.append(dict(cx=x + span / 2, text=mname,
                             fxs=[x + k * PITCH + LEAF_W / 2 for k in range(n)]))
            x += span + MOD_GAP
        x -= MOD_GAP
        b_right = x
        l2s.append(dict(x=b_left, w=b_right - b_left, text=name,
                        mc=mod_centers))
    total_w = x

    root_y = TOP - ROOT_H
    bus1_y = root_y - BUS1_DY
    l2_top = bus1_y - L2_GAP
    l2_y = l2_top - L2_H
    bus2_y = l2_y - BUS2_DY
    mod_top = bus2_y - BUS2_DY
    mod_y = mod_top - MOD_H
    leaf_top = BOTTOM + LEAF_H
    bus3_y = mod_y - (mod_y - leaf_top) * BUS3_POS

    return dict(leaves=leaves, mods=mods, l2s=l2s, total_w=total_w,
                root=((total_w - ROOT_W) / 2, root_y, ROOT_W, ROOT_H), bus1_y=bus1_y,
                l2_top=l2_top, l2_y=l2_y, bus2_y=bus2_y, mod_top=mod_top,
                mod_y=mod_y, bus3_y=bus3_y, leaf_top=leaf_top)


def draw_png(path):
    g = build_layout()
    W, H, M = g["total_w"], TOP, 0.18      # M：四周等宽留白，避免左右不对称
    fig = plt.figure(figsize=((W + 2 * M) / 2.54, (H + 2 * M) / 2.54), dpi=300)
    ax = fig.add_axes([0, 0, 1, 1])
    ax.set_xlim(-M, W + M)
    ax.set_ylim(-M, H + M)
    ax.axis("off")

    def box(x, y, w, h, text, fs, vertical=False):
        ax.add_patch(Rectangle((x, y), w, h, linewidth=LW, edgecolor=EDGE,
                               facecolor="white", zorder=2))
        cx, cy = x + w / 2, y + h / 2
        if vertical:
            # 竖排：逐字换行，字形正立、自上而下读（不用 rotation，避免字躺倒）
            ax.text(cx, cy, "\n".join(text), ha="center", va="center",
                    fontsize=fs, color="#1A1A1A", linespacing=1.12, zorder=3)
        else:
            ax.text(cx, cy, text, ha="center", va="center",
                    fontsize=fs, color="#1A1A1A", linespacing=1.45, zorder=3)

    rx, ry, rw, rh = g["root"]
    box(rx, ry, rw, rh, TITLE, FS_ROOT)

    # 根 → 各端
    cx = [d["x"] + d["w"] / 2 for d in g["l2s"]]
    ax.plot([rx + rw / 2, rx + rw / 2], [ry, g["bus1_y"]], color=EDGE, lw=LW, zorder=1)
    ax.plot([min(cx), max(cx)], [g["bus1_y"]] * 2, color=EDGE, lw=LW, zorder=1)
    for c in cx:
        ax.plot([c, c], [g["bus1_y"], g["l2_top"]], color=EDGE, lw=LW, zorder=1)

    # 端 → 模块
    for d in g["l2s"]:
        box(d["x"], g["l2_y"], d["w"], L2_H, d["text"], FS_L2)
        c = d["x"] + d["w"] / 2
        ax.plot([c, c], [g["l2_y"], g["bus2_y"]], color=EDGE, lw=LW, zorder=1)
        ax.plot([min(d["mc"]), max(d["mc"])], [g["bus2_y"]] * 2, color=EDGE, lw=LW, zorder=1)
        for mc in d["mc"]:
            ax.plot([mc, mc], [g["bus2_y"], g["mod_top"]], color=EDGE, lw=LW, zorder=1)

    # 模块 → 功能点
    for m in g["mods"]:
        box(m["cx"] - MOD_W / 2, g["mod_y"], MOD_W, MOD_H, m["text"], FS_MOD, vertical=True)
        fxs = m["fxs"]
        ax.plot([m["cx"], m["cx"]], [g["mod_y"], g["bus3_y"]], color=EDGE, lw=LW, zorder=1)
        if len(fxs) > 1:
            ax.plot([fxs[0], fxs[-1]], [g["bus3_y"]] * 2, color=EDGE, lw=LW, zorder=1)
        for fx in fxs:
            ax.plot([fx, fx], [g["bus3_y"], g["leaf_top"]], color=EDGE, lw=LW, zorder=1)

    for d in g["leaves"]:
        box(d["x"], BOTTOM, LEAF_W, LEAF_H, d["text"], FS_LEAF, vertical=True)

    fig.savefig(path, dpi=300, facecolor="white")
    plt.close(fig)
    print("PNG   %s  (%.2f cm x %.2f cm, 叶节点 %d 个)"
          % (path, W + 2 * M, H + 2 * M, len(g["leaves"])))


def draw_drawio(path):
    """按同一套坐标导出 draw.io 源文件（1 cm = 40 px）。

    与旧版的区别：节点与**正交连线**一并写入，且补齐 mxGraphModel 根节点，
    打开即为完整图，可直接双击改字、拖动、导出。
    """
    g = build_layout()
    K, H = 40.0, TOP

    def px(v):
        return round(v * K, 1)

    def py(y_bottom, h):
        return round((H - y_bottom - h) * K, 1)

    def py_abs(y):
        """PNG 里的一条水平线高度（y 向上）→ draw.io 的 y（向下）。"""
        return round((H - y) * K, 1)

    base = ("rounded=0;whiteSpace=wrap;html=1;fillColor=#FFFFFF;strokeColor=%s;"
            "strokeWidth=1;fontColor=#1A1A1A;fontFamily=SimSun;"
            "align=center;verticalAlign=middle;" % EDGE)

    N = {}      # id -> 几何（drawio 坐标，y 向下）
    cells = []  # (id, 文本, 样式, 几何)

    def add(nid, x, y, w, h, text, fs, bold=False, stacked=False):
        """stacked=True 时逐字换行，写成「宠<br>物<br>与…」的竖排文本。

        不要用 horizontal=0 / direction=west：draw.io 的 direction 是**旋转形状**，
        会把方框一起转 90°，锚点错位、连线全乱。
        """
        style = base + "fontSize=%d;" % fs
        if bold:
            style += "fontStyle=1;"
        N[nid] = dict(x=px(x), y=py(y, h), w=px(w), h=px(h))
        # html=1 的标签里换行符会被折叠成空格，必须显式写 <br> 才断行
        val = "<br>".join(text) if stacked else text.replace("\n", "<br>")
        cells.append((nid, val, style, N[nid]))

    rx, ry, rw, rh = g["root"]
    add("root", rx, ry, rw, rh, TITLE, 15, bold=True)
    for i, d in enumerate(g["l2s"]):
        add("b%d" % i, d["x"], g["l2_y"], d["w"], L2_H, d["text"], 13, bold=True)
    for i, m in enumerate(g["mods"]):
        add("m%d" % i, m["cx"] - MOD_W / 2, g["mod_y"], MOD_W, MOD_H, m["text"],
            11, stacked=True)
    for i, d in enumerate(g["leaves"]):
        add("l%d" % i, d["x"], BOTTOM, LEAF_W, LEAF_H, d["text"], 10, stacked=True)

    # 层次索引：端 → 模块 → 功能点
    branch_mods, module_leaves = [], []
    li = mi = 0
    for _, modlist in BRANCHES:
        branch_mods.append(list(range(mi, mi + len(modlist))))
        for _, funcs in modlist:
            module_leaves.append(list(range(li, li + len(funcs))))
            li += len(funcs)
            mi += 1

    edges = []

    def link(sid, tid, wps):
        """连线的相对拐点要以**控制点**的包围盒为基准（源连接点、目标连接点、各拐点），
        不是节点左上角——draw.io 就是这么还原 relative 边路径的，基准错了线就整体偏移。"""
        s, t = N[sid], N[tid]
        sp = (s["x"] + s["w"] / 2, s["y"] + s["h"])   # 底边中点
        tp = (t["x"] + t["w"] / 2, t["y"])            # 顶边中点
        allp = [sp] + list(wps) + [tp]
        bx = min(p[0] for p in allp)
        by = min(p[1] for p in allp)
        bw = max(p[0] for p in allp) - bx
        bh = max(p[1] for p in allp) - by
        pts = "".join('<mxPoint x="%s" y="%s"/>'
                      % (round(p[0] - bx, 1), round(p[1] - by, 1)) for p in wps)
        edges.append((sid, tid, pts, bx, by, bw, bh))

    def cx_of(nid):
        n = N[nid]
        return n["x"] + n["w"] / 2

    root_cx = cx_of("root")
    bus1, bus2, bus3 = py_abs(g["bus1_y"]), py_abs(g["bus2_y"]), py_abs(g["bus3_y"])

    for i in range(len(g["l2s"])):
        link("root", "b%d" % i,
             [(root_cx, bus1), (cx_of("b%d" % i), bus1)])

    for i, mods in enumerate(branch_mods):
        for j in mods:
            link("b%d" % i, "m%d" % j,
                 [(cx_of("b%d" % i), bus2), (cx_of("m%d" % j), bus2)])

    for j, leaves in enumerate(module_leaves):
        for k in leaves:
            link("m%d" % j, "l%d" % k,
                 [(cx_of("m%d" % j), bus3), (cx_of("l%d" % k), bus3)])

    esc = lambda s: (s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                     .replace('"', "&quot;").replace("\n", "&#10;"))

    esc_style = 'edgeStyle=none;rounded=0;html=1;strokeColor=%s;strokeWidth=1;' \
                'endArrow=none;endFill=0;exitX=0.5;exitY=1;exitDx=0;exitDy=0;' \
                'entryX=0.5;entryY=0;entryDx=0;entryDy=0;' % EDGE

    body = []
    # 先写连线，保证节点压在线上层
    for sid, tid, pts, bx, by, bw, bh in edges:
        body.append(
            '<mxCell id="e_%s_%s" style="%s" edge="1" parent="1" source="%s" target="%s">'
            '<mxGeometry x="%s" y="%s" width="%s" height="%s" relative="1" as="geometry">'
            '<Array as="points">%s</Array></mxGeometry></mxCell>'
            % (sid, tid, esc_style, sid, tid, bx, by, bw, bh, pts))
    for nid, text, style, geo in cells:
        body.append(
            '<mxCell id="%s" value="%s" style="%s" vertex="1" parent="1">'
            '<mxGeometry x="%s" y="%s" width="%s" height="%s" as="geometry"/></mxCell>'
            % (nid, esc(text), style, geo["x"], geo["y"], geo["w"], geo["h"]))

    xml = ('<mxfile host="app.diagrams.net" type="device">'
           '<diagram id="struct" name="图1.1 系统功能结构图">'
           '<mxGraphModel dx="900" dy="700" grid="1" gridSize="10" guides="1" '
           'tooltips="1" connect="1" arrows="1" fold="1" page="0" pageScale="1" '
           'pageWidth="827" pageHeight="1169" math="0" shadow="0"><root>'
           '<mxCell id="0"/><mxCell id="1" parent="0"/>'
           + "".join(body) +
           '</root></mxGraphModel></diagram></mxfile>')
    with open(path, "w", encoding="utf-8") as f:
        f.write(xml)
    print("DRAWIO %s  (节点 %d，连线 %d)" % (path, len(cells), len(edges)))


if __name__ == "__main__":
    here = os.path.dirname(os.path.abspath(__file__))
    draw_png(os.path.join(here, "图1.1_系统功能结构图.png"))
    draw_drawio(os.path.abspath(os.path.join(here, "..", "毕设材料",
                                             "图1.1_系统功能结构图.drawio")))
