# -*- coding: utf-8 -*-
"""生成 draw.io 版数据库 ER 图（三页），并从 01_schema.sql 直接解析，避免手抄出错。

为什么分三页：
  16 张表画在一页里，运单主线和告警链路会互相穿插，缩到 A4 上看不清连线，
  答辩投影时更糊。按「账号权限与档案 / 运单主线与过程数据 / 告警与算法结果」
  切开后每页 5-7 张表，外键线基本不交叉。

用法：py -3 gen_er.py
产出：毕设材料/图2.1_图2.3_数据库ER图.drawio
自查：XML 合法性 + 同页矩形不重叠（脚本末尾直接打印结果）
"""
import os
import re
import sys
import xml.etree.ElementTree as ET
from collections import OrderedDict

BASE = os.path.dirname(os.path.abspath(__file__))
SCHEMA = os.path.join(BASE, "..", "sql", "01_schema.sql")
OUT = os.path.join(BASE, "..", "毕设材料", "图2.1_图2.3_数据库ER图.drawio")

# 六域配色：账号权限 / 档案字典 / 运单主线 / 告警消息 / 过程数据 / 算法结果
DOMAIN = {
    "account": ("#dae8fc", "#6c8ebf"),
    "dict": ("#d5e8d4", "#82b366"),
    "waybill": ("#ffe6cc", "#d79b00"),
    "alarm": ("#f8cecc", "#b85450"),
    "process": ("#e1d5e7", "#9673a6"),
    "algo": ("#f5f5f5", "#666666"),
}

DOMAIN_OF = {
    "sys_user": "account", "sys_config": "account", "user_address": "account",
    "pet_profile": "dict", "service_item": "dict",
    "waybill": "waybill", "waybill_event": "waybill", "waybill_service": "waybill",
    "track_point": "process", "env_sample": "process", "stop_point": "process",
    "alarm_rule": "alarm", "alarm_record": "alarm", "message": "alarm",
    "eta_prediction": "algo",
}

# 三页的版式：每页若干列，列内自上而下排列
PAGES = [
    {
        "id": "p1",
        "name": "图2.1 账号、权限与档案",
        "cols": [
            ["sys_user"],
            ["user_address"],
            ["pet_profile", "service_item", "sys_config"],
        ],
    },
    {
        "id": "p2",
        "name": "图2.2 运单主线与过程数据",
        "cols": [
            ["waybill_event", "waybill_service"],
            ["waybill"],
            ["track_point", "env_sample", "stop_point"],
        ],
    },
    {
        "id": "p3",
        "name": "图2.3 告警、消息与算法结果",
        "cols": [
            ["alarm_rule", "alarm_record"],
            ["message"],
            ["eta_prediction"],
        ],
    },
]

# 逻辑外键：DDL 里刻意没建物理约束（高频写入的表不想让外键拖慢，也方便先落数据后补账号），
# 但设计文档把它写成「逻辑外键 xxx.id」，图上也画出来，用虚线区别于物理外键。
# v1.1 并表后不再有「逻辑外键」：角色是代码枚举，员工档案/签收/订阅额度都在主表同一条记录上。
LOGICAL_FKS = []

COL_W = 280
COL_GAP = 140
X0 = 40
Y0 = 96
ROW_GAP = 52
ROW_H = 21
HEAD_H = 28
ANCHOR_W, ANCHOR_H = 210, 52
FONT = "Microsoft YaHei"
EDGE_COLOR = "#5a5a5a"


def esc(s):
    return (s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace('"', "&quot;"))


# --------------------------------------------------------------------------- 解析 DDL

def split_top_level(body):
    """按顶层逗号切分建表语句体，跳过引号内的逗号（COMMENT、DEFAULT 里经常有）"""
    parts, buf, quote = [], [], None
    for ch in body:
        if quote:
            buf.append(ch)
            if ch == quote:
                quote = None
            continue
        if ch in "'\"":
            quote = ch
            buf.append(ch)
            continue
        if ch == ",":
            parts.append("".join(buf))
            buf = []
            continue
        buf.append(ch)
    if "".join(buf).strip():
        parts.append("".join(buf))
    return [p.strip() for p in parts if p.strip()]


def parse_schema(path):
    sql = open(path, encoding="utf-8").read()
    # 去掉行注释，保留 COMMENT 里的内容（COMMENT 用的是引号内文本，不会以 -- 开头）
    sql = re.sub(r"(?m)^\s*--.*$", "", sql)
    tables = OrderedDict()
    for m in re.finditer(r"CREATE TABLE\s+(\w+)\s*\((.*?)\)\s*ENGINE=InnoDB([^;]*);", sql, re.S):
        name, body, tail = m.group(1), m.group(2), m.group(3)
        comment = ""
        cm = re.search(r"COMMENT\s*=\s*'([^']*)'", tail)
        if cm:
            comment = cm.group(1)
        cols, fks, pk = [], [], []
        for stmt in split_top_level(body):
            up = stmt.upper()
            if up.startswith("PRIMARY KEY"):
                pk = re.findall(r"\w+", stmt[stmt.find("(") + 1:stmt.find(")")])
                continue
            if up.startswith("CONSTRAINT") or up.startswith("FOREIGN KEY"):
                fm = re.search(r"FOREIGN KEY\s*\((\w+)\)\s*REFERENCES\s+(\w+)\s*\((\w+)\)", stmt, re.I)
                if fm:
                    fks.append({"col": fm.group(1), "ref_table": fm.group(2), "ref_col": fm.group(3)})
                continue
            if up.startswith("KEY") or up.startswith("UNIQUE KEY") or up.startswith("INDEX") \
                    or up.startswith("UNIQUE INDEX"):
                continue
            tm = re.match(r"(\w+)\s+([A-Za-z]+(?:\([\d,]+\))?)", stmt)
            if not tm:
                continue
            col, ctype = tm.group(1), tm.group(2).upper()
            ccm = re.search(r"COMMENT\s+'([^']*)'", stmt)
            cols.append({"name": col, "type": ctype, "comment": ccm.group(1) if ccm else ""})
        for c in cols:
            if c["name"] in pk:
                c["is_pk"] = True
        fk_cols = {f["col"] for f in fks}
        for c in cols:
            c["is_fk"] = c["name"] in fk_cols
        tables[name] = {"name": name, "comment": comment, "cols": cols, "fks": fks}
    return tables


# --------------------------------------------------------------------------- 生成 XML

def table_cell(pid, t, x, y):
    fill, stroke = DOMAIN[DOMAIN_OF[t["name"]]]
    h = HEAD_H + len(t["cols"]) * ROW_H
    tid = "T_%s_%s" % (pid, t["name"])
    label = "%s　%s" % (t["name"], t["comment"]) if t["comment"] else t["name"]
    out = [
        '<mxCell id="%s" value="%s" style="swimlane;fontStyle=1;align=center;verticalAlign=top;'
        'childLayout=stackLayout;horizontal=1;startSize=%d;horizontalStack=0;resizeParent=1;'
        'resizeParentMax=0;collapsible=0;marginBottom=0;html=1;fontFamily=%s;fontSize=13;'
        'fillColor=%s;strokeColor=%s;swimlaneFillColor=#ffffff;fontColor=#1a1a1a;" vertex="1" parent="1">'
        '<mxGeometry x="%d" y="%d" width="%d" height="%d" as="geometry"/></mxCell>'
        % (tid, esc(label), HEAD_H, FONT, fill, stroke, x, y, COL_W, h)
    ]
    for i, c in enumerate(t["cols"]):
        badges = []
        if c.get("is_pk"):
            badges.append('<b>PK</b>')
        if c.get("is_fk"):
            badges.append('<b>FK</b>')
        value = '<b>%s</b>&nbsp;&nbsp;<font color="#7a7a7a">%s</font>' % (esc(c["name"]), esc(c["type"]))
        if badges:
            value += "&nbsp;&nbsp;" + "&nbsp;".join(badges)
        out.append(
            '<mxCell id="%s_r%d" value="%s" style="text;html=1;strokeColor=none;fillColor=none;'
            'align=left;verticalAlign=middle;spacingLeft=8;spacingRight=6;overflow=hidden;rotatable=0;'
            'points=[[0,0.5],[1,0.5]];portConstraint=eastwest;fontFamily=%s;fontSize=11;" vertex="1" parent="%s">'
            '<mxGeometry y="%d" width="%d" height="%d" as="geometry"/></mxCell>'
            % (tid, i, esc(value), FONT, tid, HEAD_H + i * ROW_H, COL_W, ROW_H)
        )
    return "".join(out), h


def anchor_cell(pid, name, note, x, y):
    aid = "A_%s_%s" % (pid, name)
    value = "<b>%s</b><br><font color=\"#7a7a7a\">%s</font>" % (esc(name), esc(note))
    return ('<mxCell id="%s" value="%s" style="rounded=0;dashed=1;html=1;whiteSpace=wrap;align=center;'
            'verticalAlign=middle;fillColor=#f5f5f5;strokeColor=#999999;fontFamily=%s;fontSize=11;'
            'fontColor=#1a1a1a;" vertex="1" parent="1">'
            '<mxGeometry x="%d" y="%d" width="%d" height="%d" as="geometry"/></mxCell>'
            % (aid, esc(value), FONT, x, y, ANCHOR_W, ANCHOR_H))


def edge_cell(eid, src, tgt, dashed=False):
    extra = "dashed=1;strokeColor=#9a9a9a;" if dashed else "strokeColor=%s;" % EDGE_COLOR
    return ('<mxCell id="%s" style="edgeStyle=entityRelationEdgeStyle;rounded=1;html=1;'
            'endArrow=ERmany;strokeWidth=1.5;startArrow=ERone;endFill=0;startFill=0;%s" '
            'edge="1" parent="1" source="%s" target="%s"><mxGeometry relative="1" as="geometry"/></mxCell>'
            % (eid, extra, src, tgt))


def build_page(page, tables, page_title_of, rects_out):
    pid = page["id"]
    cells = []
    title = page["name"]
    cells.append(
        '<mxCell id="%s_T" value="%s" style="text;html=1;align=left;verticalAlign=middle;fontFamily=%s;'
        'fontSize=16;fontStyle=1;fontColor=#1a1a1a;" vertex="1" parent="1">'
        '<mxGeometry x="%d" y="20" width="900" height="30" as="geometry"/></mxCell>'
        % (pid, esc(title), FONT, X0)
    )

    placed = {}
    page_bottom = Y0
    for ci, col in enumerate(page["cols"]):
        x = X0 + ci * (COL_W + COL_GAP)
        y = Y0
        for name in col:
            t = tables[name]
            cell_xml, h = table_cell(pid, t, x, y)
            cells.append(cell_xml)
            placed[name] = (x, y)
            rects_out.append((title, name, x, y, COL_W, h))
            page_bottom = max(page_bottom, y + h)
            y += h + ROW_GAP

    # 跨页引用的表用虚线锚点，避免同一张表在三页都画一遍
    refs = OrderedDict()
    for name in sum(page["cols"], []):
        for fk in tables[name]["fks"]:
            if fk["ref_table"] not in placed:
                refs.setdefault(fk["ref_table"], set()).add(fk["col"])

    anchor_y = page_bottom + 40
    anchor_x = X0
    anchors = {}
    for ref in refs:
        note = "见 %s" % page_title_of[ref].split(" ", 1)[0] if ref in page_title_of else "见其他页"
        cells.append(anchor_cell(pid, ref, "跨页引用 · %s" % note, anchor_x, anchor_y))
        anchors[ref] = (anchor_x, anchor_y)
        rects_out.append((title, ref + "(锚点)", anchor_x, anchor_y, ANCHOR_W, ANCHOR_H))
        anchor_x += ANCHOR_W + 40

    # 外键连线：父表 PK 行 → 子表 FK 行（鸦爪朝子表一侧）
    seen = set()
    for name in placed:
        for fk in tables[name]["fks"]:
            parent = fk["ref_table"]
            eid = "E_%s_%s_%s" % (pid, name, fk["col"])
            if eid in seen:
                continue
            seen.add(eid)
            child_src = "T_%s_%s_r%d" % (pid, name, idx_of(tables[name], fk["col"]))
            if parent in placed:
                cells.append(edge_cell(eid, "T_%s_%s_r0" % (pid, parent), child_src))
            elif parent in anchors:
                cells.append(edge_cell(eid, "A_%s_%s" % (pid, parent), child_src))

    # 逻辑外键（虚线）：只画两端都在本页的，跨页的情况已在锚点里体现数量关系
    for child, col, parent in LOGICAL_FKS:
        if child not in placed or parent not in placed:
            continue
        cells.append(edge_cell("L_%s_%s_%s" % (pid, child, col),
                               "T_%s_%s_r0" % (pid, parent),
                               "T_%s_%s_r%d" % (pid, child, idx_of(tables[child], col)),
                               dashed=True))

    legend_y = anchor_y + (ANCHOR_H + 46 if refs else 20)
    legend = ("图例：<b>PK</b> 主键　<b>FK</b> 外键　实线 1 ──< 一对多（物理外键，鸦爪在子表一侧）　"
              "灰色虚线 ──< 逻辑外键（应用层保证）　虚线框 = 跨页引用的表　"
              "配色：蓝 账号权限 / 绿 档案字典 / 橙 运单主线 / 紫 过程数据 / 红 告警消息 / 灰 算法结果")
    cells.append(
        '<mxCell id="%s_L" value="%s" style="text;html=1;align=left;verticalAlign=middle;fontFamily=%s;'
        'fontSize=11;fontColor=#4d4d4d;" vertex="1" parent="1">'
        '<mxGeometry x="%d" y="%d" width="1200" height="40" as="geometry"/></mxCell>'
        % (pid, esc(legend), FONT, X0, legend_y)
    )
    return "".join(cells), legend_y + 40


def idx_of(t, col_name):
    for i, c in enumerate(t["cols"]):
        if c["name"] == col_name:
            return i
    return 0


def main():
    tables = parse_schema(SCHEMA)
    page_title_of = {}
    for p in PAGES:
        for col in p["cols"]:
            for n in col:
                page_title_of[n] = p["name"]

    rects = []
    diagrams = []
    for p in PAGES:
        body, bottom = build_page(p, tables, page_title_of, rects)
        # 画布高度按实际内容给，A4 横向 1169 装不下就往下延，免得导出 PDF 时被切一刀
        page_h = max(1169, int(bottom) + 60)
        diagrams.append(
            '<diagram id="%s" name="%s"><mxGraphModel dx="1400" dy="900" grid="1" gridSize="10" guides="1" '
            'tooltips="1" connect="1" arrows="1" fold="1" page="1" pageScale="1" pageWidth="1654" '
            'pageHeight="%d" math="0" shadow="0"><root><mxCell id="0"/><mxCell id="1" parent="0"/>%s'
            '</root></mxGraphModel></diagram>' % (p["id"], esc(p["name"]), page_h, body)
        )
        print("  %s 内容高度 %d，画布 %d" % (p["name"], bottom, page_h))

    xml = '<?xml version="1.0" encoding="UTF-8"?>\n<mxfile host="app.diagrams.net" type="device">%s</mxfile>' % "".join(diagrams)
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    open(OUT, "w", encoding="utf-8").write(xml)

    # 自查一：XML 是否合法
    try:
        ET.fromstring(xml)
        print("[OK] XML 合法：%d 页，%d 字节" % (len(PAGES), len(xml.encode("utf-8"))))
    except ET.ParseError as e:
        print("[FAIL] XML 解析失败：%s" % e)
        sys.exit(1)

    # 自查二：同页矩形是否重叠（表格与表格、表格与锚点都算）
    bad = 0
    for i in range(len(rects)):
        for j in range(i + 1, len(rects)):
            p1, n1, x1, y1, w1, h1 = rects[i]
            p2, n2, x2, y2, w2, h2 = rects[j]
            if p1 != p2:
                continue
            if x1 < x2 + w2 and x2 < x1 + w1 and y1 < y2 + h2 and y2 < y1 + h1:
                print("[FAIL] 重叠：%s 中 %s 与 %s" % (p1, n1, n2))
                bad += 1
    print("[OK] 无矩形重叠" if bad == 0 else "[FAIL] 重叠 %d 处" % bad)

    # 自查三：外键是否都连上了（父表既不在本页也没生成锚点，说明漏了）
    for p in PAGES:
        own = set(sum(p["cols"], []))
        for n in own:
            for fk in tables[n]["fks"]:
                if fk["ref_table"] not in own and fk["ref_table"] not in page_title_of:
                    print("[WARN] %s: %s 引用未知表 %s" % (p["id"], n, fk["ref_table"]))
    print("表数量：%d，外键数量：%d" % (len(tables), sum(len(t["fks"]) for t in tables.values())))
    print("输出：%s" % os.path.normpath(OUT))


if __name__ == "__main__":
    main()
