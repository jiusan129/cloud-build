# -*- coding: utf-8 -*-
"""把 Markdown 转成 docx（由 build_improve.py 泛化而来，排版取值一致）。

只处理本文档用到的语法：标题、段落、无序/有序列表、表格、代码块、加粗/行内代码。
排版沿用毕设材料其它文档的取值：正文宋体小四、1.5 倍行距、首行缩进 2 字符，
表格用三线外的细边框，表头浅底纹。
"""
import os
import re

import docx
from docx.enum.table import WD_TABLE_ALIGNMENT
from docx.enum.text import WD_ALIGN_PARAGRAPH
from docx.oxml.ns import qn
from docx.shared import Pt, RGBColor

import sys
BASE = os.path.dirname(os.path.abspath(__file__))
SRC = os.path.join(BASE, sys.argv[1] if len(sys.argv) > 1 else "05_指导教师意见改进说明.md")
DST = os.path.join(BASE, sys.argv[2] if len(sys.argv) > 2 else "05_指导教师意见改进说明.docx")

BODY_FONT = "宋体"
HEAD_FONT = "黑体"
MONO = "Consolas"


def set_font(run, name, size, bold=False, color=None):
    run.font.name = name
    run.font.size = Pt(size)
    run.font.bold = bold
    if color:
        run.font.color.rgb = color
    rpr = run._element.get_or_add_rPr()
    rfonts = rpr.find(qn("w:rFonts"))
    if rfonts is None:
        rfonts = rpr.makeelement(qn("w:rFonts"), {})
        rpr.append(rfonts)
    rfonts.set(qn("w:eastAsia"), name)


def add_para(doc, text, size=12, bold=False, indent=True, space_before=0, space_after=6,
             align=None, font=BODY_FONT, color=None):
    p = doc.add_paragraph()
    pf = p.paragraph_format
    pf.line_spacing = 1.5
    pf.space_before = Pt(space_before)
    pf.space_after = Pt(space_after)
    if indent:
        pf.first_line_indent = Pt(size * 2)
    if align is not None:
        p.alignment = align
    # 行内标记：**粗体**、`代码`
    for seg in re.split(r"(\*\*[^*]+\*\*|`[^`]+`)", text):
        if not seg:
            continue
        if seg.startswith("**") and seg.endswith("**"):
            r = p.add_run(seg[2:-2])
            set_font(r, font, size, bold=True, color=color)
        elif seg.startswith("`") and seg.endswith("`"):
            r = p.add_run(seg[1:-1])
            set_font(r, MONO, size - 1, bold=bold, color=RGBColor(0x8B, 0x1A, 0x1A))
        else:
            r = p.add_run(seg)
            set_font(r, font, size, bold=bold, color=color)
    return p


def add_heading(doc, text, level):
    sizes = {1: 18, 2: 15, 3: 13}
    p = add_para(doc, text, size=sizes.get(level, 12), bold=True, indent=False,
                 space_before=14 if level > 1 else 6, space_after=8,
                 align=WD_ALIGN_PARAGRAPH.CENTER if level == 1 else None, font=HEAD_FONT)
    return p


def add_table(doc, rows):
    head, body = rows[0], rows[1:]
    t = doc.add_table(rows=1, cols=len(head))
    t.style = "Table Grid"
    t.alignment = WD_TABLE_ALIGNMENT.CENTER
    for i, cell_text in enumerate(head):
        c = t.rows[0].cells[i]
        c.text = ""
        p = c.paragraphs[0]
        p.alignment = WD_ALIGN_PARAGRAPH.CENTER
        r = p.add_run(re.sub(r"\*\*|`", "", cell_text))
        set_font(r, HEAD_FONT, 10.5, bold=True)
        tcPr = c._tc.get_or_add_tcPr()
        shd = tcPr.makeelement(qn("w:shd"), {qn("w:val"): "clear", qn("w:fill"): "F2F2F2"})
        tcPr.append(shd)
    for row in body:
        cells = t.add_row().cells
        for i, cell_text in enumerate(row[: len(head)]):
            p = cells[i].paragraphs[0]
            for seg in re.split(r"(\*\*[^*]+\*\*|`[^`]+`)", re.sub(r"\|", "/", cell_text)):
                if not seg:
                    continue
                if seg.startswith("`"):
                    r = p.add_run(seg[1:-1])
                    set_font(r, MONO, 9.5)
                elif seg.startswith("**"):
                    r = p.add_run(seg[2:-2])
                    set_font(r, BODY_FONT, 10.5, bold=True)
                else:
                    r = p.add_run(seg)
                    set_font(r, BODY_FONT, 10.5)
    # 表后留一点空
    sp = doc.add_paragraph()
    sp.paragraph_format.space_after = Pt(4)


def add_code(doc, lines):
    for ln in lines:
        p = doc.add_paragraph()
        pf = p.paragraph_format
        pf.line_spacing = 1.0
        pf.left_indent = Pt(24)
        pf.space_after = Pt(0)
        r = p.add_run(ln if ln else " ")
        set_font(r, MONO, 10)


def main():
    text = open(SRC, encoding="utf-8").read().splitlines()
    doc = docx.Document()
    # 页面：A4，普通页边距
    sec = doc.sections[0]
    sec.page_width, sec.page_height = docx.shared.Cm(21), docx.shared.Cm(29.7)
    for attr in ("left_margin", "right_margin"):
        setattr(sec, attr, docx.shared.Cm(2.6))
    sec.top_margin, sec.bottom_margin = docx.shared.Cm(2.4), docx.shared.Cm(2.4)

    i = 0
    in_code = False
    code_buf = []
    while i < len(text):
        line = text[i].rstrip()
        if line.strip().startswith("```"):
            if in_code:
                add_code(doc, code_buf)
                code_buf, in_code = [], False
            else:
                in_code = True
            i += 1
            continue
        if in_code:
            code_buf.append(line)
            i += 1
            continue

        if not line.strip() or line.strip() == "---":
            i += 1
            continue

        if line.startswith("#"):
            level = len(line) - len(line.lstrip("#"))
            add_heading(doc, line.lstrip("#").strip(), level)
            i += 1
            continue

        # 表格：连续的 | 行
        if line.startswith("|"):
            rows = []
            while i < len(text) and text[i].strip().startswith("|"):
                cells = [c.strip() for c in text[i].strip().strip("|").split("|")]
                if not all(re.fullmatch(r":?-{2,}:?", c or "-") for c in cells):
                    rows.append(cells)
                i += 1
            if rows:
                add_table(doc, rows)
            continue

        m = re.match(r"^(\s*)([-*]|\d+\.)\s+(.*)$", line)
        if m:
            indent, marker, content = m.group(1), m.group(2), m.group(3)
            size = 12
            p = doc.add_paragraph()
            pf = p.paragraph_format
            pf.line_spacing = 1.5
            pf.left_indent = Pt(24 + 18 * (len(indent) // 2))
            pf.first_line_indent = Pt(-12)
            pf.space_after = Pt(3)
            bullet = "· " if marker in "-*" else marker + " "
            r = p.add_run(bullet)
            set_font(r, BODY_FONT, size)
            for seg in re.split(r"(\*\*[^*]+\*\*|`[^`]+`)", content):
                if not seg:
                    continue
                if seg.startswith("**"):
                    r = p.add_run(seg[2:-2])
                    set_font(r, BODY_FONT, size, bold=True)
                elif seg.startswith("`"):
                    r = p.add_run(seg[1:-1])
                    set_font(r, MONO, size - 1, color=RGBColor(0x8B, 0x1A, 0x1A))
                else:
                    r = p.add_run(seg)
                    set_font(r, BODY_FONT, size)
            i += 1
            continue

        add_para(doc, line.strip())
        i += 1

    doc.save(DST)
    print("saved:", DST)


if __name__ == "__main__":
    main()
