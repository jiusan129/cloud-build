"""生成 draw.io 可直接打开的功能结构图，并输出 PNG 预览自查坐标。

用法：py -3 gen_drawio.py
产出：毕设材料/图1.1_系统功能结构图.drawio、dataset/_preview_struct.png
"""
import io
import os

# 四个角色端及各 4 项功能。开题阶段不穷举，正文再展开。
COLS = [
    ("宠物主端", ["宠物档案", "下单与计价", "运单追踪", "到达预测与告警"]),
    ("司机端", ["任务与接单", "位置上报", "异常上报", "签收留证"]),
    ("客服端", ["告警工单池", "运单查询", "用户查询", "处理记录"]),
    ("管理员端", ["数据看板", "账号与员工", "全局监控", "参数与导出"]),
]

COL_W = 122          # 列宽
STEP = 144           # 列步长（列宽 122 + 间距 22）
X0 = 32              # 第一列左边界
BUS_DX = 8           # 总线相对列左边界的偏移（左侧通道宽）
ROOT_Y, ROOT_H, ROOT_W = 20, 40, 200
HEAD_Y, HEAD_H = 100, 32
BODY_Y0, BODY_H, BODY_GAP = 140, 28, 6

EDGE = "#5B6B7C"
HEAD_FILL = "#DCE6F1"
BODY_FILL = "#FFFFFF"
FONT = "SimSun"

def esc(s):
    return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace('"', "&quot;")

def build():
    cells = []
    total_w = X0 + STEP * (len(COLS) - 1) + COL_W
    root_x = (X0 + total_w - ROOT_W) // 2

    cells.append(
        '<mxCell id="root" value="%s" style="rounded=1;arcSize=10;whiteSpace=wrap;html=1;'
        'fillColor=%s;strokeColor=%s;fontColor=#1F2937;fontSize=18;fontStyle=1;fontFamily=%s;" '
        'vertex="1" parent="1"><mxGeometry x="%d" y="%d" width="%d" height="%d" as="geometry"/></mxCell>'
        % (esc("宠物运输全程监控系统"), HEAD_FILL, EDGE, FONT, root_x, ROOT_Y, ROOT_W, ROOT_H)
    )

    root_cx = root_x + ROOT_W // 2
    bus_y = ROOT_Y + ROOT_H + 20          # 母线高度 80

    for ci, (head, items) in enumerate(COLS):
        cx0 = X0 + ci * STEP
        bus_x = cx0 - BUS_DX
        hid = "h%d" % (ci + 1)

        cells.append(
            '<mxCell id="%s" value="%s" style="rounded=0;whiteSpace=wrap;html=1;'
            'fillColor=%s;strokeColor=%s;fontColor=#1F2937;fontSize=14;fontStyle=1;fontFamily=%s;" '
            'vertex="1" parent="1"><mxGeometry x="%d" y="%d" width="%d" height="%d" as="geometry"/></mxCell>'
            % (hid, esc(head), HEAD_FILL, EDGE, FONT, cx0, HEAD_Y, COL_W, HEAD_H)
        )

        # 根 -> 表头：走母线，四条边的起始段与横段重合，视觉上是一条总线
        head_cx = cx0 + COL_W // 2
        cells.append(
            '<mxCell id="e-root-%s" style="edgeStyle=orthogonalEdgeStyle;rounded=0;html=1;'
            'endArrow=none;strokeColor=%s;strokeWidth=1;exitX=0.5;exitY=1;exitDx=0;exitDy=0;'
            'entryX=0.5;entryY=0;entryDx=0;entryDy=0;" edge="1" parent="1" source="root" target="%s">'
            '<mxGeometry relative="1" as="geometry"><Array as="points">'
            '<mxPoint x="%d" y="%d"/><mxPoint x="%d" y="%d"/></Array></mxGeometry></mxCell>'
            % (hid, EDGE, hid, root_cx, bus_y, head_cx, bus_y)
        )

        for ii, name in enumerate(items):
            iid = "n%d_%d" % (ci + 1, ii + 1)
            y = BODY_Y0 + ii * (BODY_H + BODY_GAP)
            cy = y + BODY_H // 2

            cells.append(
                '<mxCell id="%s" value="%s" style="rounded=0;whiteSpace=wrap;html=1;'
                'fillColor=%s;strokeColor=%s;fontColor=#1F2937;fontSize=12;fontFamily=%s;" '
                'vertex="1" parent="1"><mxGeometry x="%d" y="%d" width="%d" height="%d" as="geometry"/></mxCell>'
                % (iid, esc(name), BODY_FILL, EDGE, FONT, cx0, y, COL_W, BODY_H)
            )

            # 表头 -> 功能：从表头左下角引出，走左侧通道下到该功能中心，再横插入左边
            cells.append(
                '<mxCell id="e-%s" style="edgeStyle=orthogonalEdgeStyle;rounded=0;html=1;'
                'endArrow=none;strokeColor=%s;strokeWidth=1;exitX=0;exitY=1;exitDx=0;exitDy=0;'
                'entryX=0;entryY=0.5;entryDx=0;entryDy=0;" edge="1" parent="1" source="%s" target="%s">'
                '<mxGeometry relative="1" as="geometry"><Array as="points">'
                '<mxPoint x="%d" y="%d"/><mxPoint x="%d" y="%d"/></Array></mxGeometry></mxCell>'
                % (iid, EDGE, hid, iid, bus_x, HEAD_Y + HEAD_H, bus_x, cy)
            )

    bottom = BODY_Y0 + 4 * (BODY_H + BODY_GAP) - BODY_GAP
    model = (
        '<mxGraphModel dx="800" dy="600" grid="0" gridSize="10" guides="1" tooltips="1" connect="1" '
        'arrows="1" fold="1" page="1" pageScale="1" pageWidth="827" pageHeight="1169" math="0" shadow="0">'
        "<root><mxCell id=\"0\"/><mxCell id=\"1\" parent=\"0\"/>"
        + "".join(cells)
        + "</root></mxGraphModel>"
    )
    xml = (
        '<mxfile host="app.diagrams.net" type="device">'
        '<diagram id="struct" name="功能结构图">' + model + "</diagram></mxfile>"
    )
    return xml, total_w, bottom, root_cx, bus_y


def preview(total_w, bottom, root_cx, bus_y):
    import matplotlib
    matplotlib.use("Agg")
    import matplotlib.pyplot as plt
    from matplotlib.patches import Rectangle

    plt.rcParams["font.family"] = ["SimSun", "Microsoft YaHei"]
    fig, ax = plt.subplots(figsize=(total_w / 60.0, (bottom + 30) / 60.0), dpi=170)
    ax.set_xlim(0, total_w)
    ax.set_ylim(bottom + 30, 0)
    ax.axis("off")

    ax.add_patch(Rectangle((root_cx - ROOT_W // 2, ROOT_Y), ROOT_W, ROOT_H,
                           fill=False, ec=EDGE, lw=1.2, joinstyle="round"))
    ax.text(root_cx, ROOT_Y + ROOT_H / 2, "宠物运输全程监控系统",
            ha="center", va="center", fontsize=11, fontweight="bold")

    for ci, (head, items) in enumerate(COLS):
        cx0 = X0 + ci * STEP
        bus_x = cx0 - BUS_DX
        head_cx = cx0 + COL_W // 2

        # 母线：根底部直下到 bus_y，再横到表头中心，再下到表头顶
        ax.plot([root_cx, root_cx], [ROOT_Y + ROOT_H, bus_y], color=EDGE, lw=1)
        ax.plot([root_cx, head_cx], [bus_y, bus_y], color=EDGE, lw=1)
        ax.plot([head_cx, head_cx], [bus_y, HEAD_Y], color=EDGE, lw=1)

        ax.add_patch(Rectangle((cx0, HEAD_Y), COL_W, HEAD_H, fill=False, ec=EDGE, lw=1.2))
        ax.text(cx0 + COL_W / 2, HEAD_Y + HEAD_H / 2, head,
                ha="center", va="center", fontsize=9, fontweight="bold")

        ax.plot([cx0, bus_x], [HEAD_Y + HEAD_H, HEAD_Y + HEAD_H], color=EDGE, lw=1)
        ax.plot([bus_x, bus_x], [HEAD_Y + HEAD_H, BODY_Y0 + 3 * (BODY_H + BODY_GAP) + BODY_H / 2],
                color=EDGE, lw=1)

        for ii, name in enumerate(items):
            y = BODY_Y0 + ii * (BODY_H + BODY_GAP)
            cy = y + BODY_H / 2
            ax.add_patch(Rectangle((cx0, y), COL_W, BODY_H, fill=False, ec=EDGE, lw=1.0))
            ax.text(cx0 + COL_W / 2, cy, name, ha="center", va="center", fontsize=8)
            ax.plot([bus_x, cx0], [cy, cy], color=EDGE, lw=1)

    out = os.path.join(os.path.dirname(os.path.abspath(__file__)), "_preview_struct.png")
    fig.savefig(out, dpi=170, bbox_inches="tight", pad_inches=0.05, facecolor="white")
    return out


if __name__ == "__main__":
    # 2026-12-03 起本脚本已停用：图1.1 改为四层结构（系统→端→模块→功能点）并竖排文字，
    # 由 fig_struct.py 统一生成 PNG 与 .drawio。这里继续跑会用旧的四列版式覆盖新文件。
    raise SystemExit("gen_drawio.py 已停用，请运行 fig_struct.py（同一套坐标同时出 PNG 与 drawio）")

    xml, w, bottom, rcx, by = build()
    dst_dir = os.path.abspath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "毕设材料"))
    dst = os.path.join(dst_dir, "图1.1_系统功能结构图.drawio")
    with io.open(dst, "w", encoding="utf-8") as f:
        f.write(xml)
    print("已生成", dst)
    print("画布 %dx%d px  (约 %.1f x %.1f cm @96dpi)" % (w, bottom, w / 37.8, bottom / 37.8))
    print("预览", preview(w, bottom, rcx, by))
