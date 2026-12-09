# -*- coding: utf-8 -*-
"""从 build_kaiti.py 导出《开题报告书》的 Markdown 版本。

不重新抄写内容：直接读取 build_kaiti.py 里定义 REFS / SEC1..SEC5 的那一段源码并执行，
再按与 docx 相同的规则（正文首次出现顺序）给参考文献编号，保证两份文档口径一致。

用法：python3 export_kaiti_md.py
"""
import os
import re

BASE = os.path.dirname(os.path.abspath(__file__))
SRC = os.path.join(BASE, "build_kaiti.py")
DST = os.path.join(BASE, "04_开题报告书_宠物运输全程监控系统.md")

CITE_RE = re.compile(r"\[\[([^\]]+)\]\]")


def load_content():
    """只执行 build_kaiti.py 中「参考文献 + 正文内容」两段定义，不跑主流程。"""
    text = open(SRC, encoding="utf-8").read()
    head = text.split("# ---------------------------------------------------------------- 工具函数")[0]
    # 去掉文件头 docstring 与 import，保留常量定义
    ns = {"re": re}
    exec(compile(head, SRC, "exec"), ns)
    return ns


def build_citation_index(blocks_list):
    order, num = [], {}
    for blocks in blocks_list:
        for _, txt in blocks:
            for m in CITE_RE.finditer(txt or ""):
                for k in m.group(1).split(","):
                    k = k.strip()
                    if k and k not in num:
                        order.append(k)
                        num[k] = len(order)
    return order, num


def fmt_nums(nums):
    """连续三条以上折叠成区间，如 [3,4,5] → [3-5]。"""
    nums = sorted(set(nums))
    if len(nums) > 3 and nums[-1] - nums[0] == len(nums) - 1:
        return "[%d-%d]" % (nums[0], nums[-1])
    return "[%s]" % ",".join(str(n) for n in nums)


def split_cites(text, num):
    """把 [[key,key]] 占位替换成上标数码，Markdown 用 <sup> 表达。"""
    out, last = [], 0
    for m in CITE_RE.finditer(text):
        out.append(text[last:m.start()])
        keys = [k.strip() for k in m.group(1).split(",") if k.strip()]
        out.append("<sup>%s</sup>" % fmt_nums([num[k] for k in keys]))
        last = m.end()
    out.append(text[last:])
    return "".join(out)


def render_blocks(blocks, num):
    lines = []
    for kind, text in blocks:
        if kind == "img":
            lines.append("")
            lines.append("![图1.1 系统功能结构图](../dataset/图1.1_系统功能结构图.png)")
            lines.append("")
        elif kind == "cap":
            lines.append("**%s**" % text)
            lines.append("")
        elif kind == "h":
            lines.append("#### %s" % text)
            lines.append("")
        elif kind == "ref":
            lines.append(text)
        else:
            lines.append(split_cites(text, num))
            lines.append("")
    return lines


def main():
    ns = load_content()
    REFS, TITLE = ns["REFS"], ns["TITLE"]
    SEC1, SEC2, SEC3 = ns["SEC1"], ns["SEC2"], ns["SEC3"]
    SEC2_MAIN, SEC4, SEC5 = ns["SEC2_MAIN"], ns["SEC4"], ns["SEC5"]

    order, num = build_citation_index([SEC1, SEC2, SEC3, SEC2_MAIN, SEC4, SEC5])

    out = []
    out.append("# 湖南涉外经济学院")
    out.append("")
    out.append("## 本科毕业论文（设计）开题报告书")
    out.append("")
    out.append("| 项 | 内容 |")
    out.append("|---|---|")
    out.append("| 题目 | %s |" % TITLE)
    out.append("| 姓名 | 范俊豪 |")
    out.append("| 专业 | 信息与机电工程学院计算机科学与技术专业2023级 |")
    out.append("| 指导教师 | ＿＿＿＿＿ |")
    out.append("| 预计字数 | 15000 |")
    out.append("| 日期 | 2026年12月20日 |")
    out.append("")
    out.append("> 本文件由 `export_kaiti_md.py` 从 `build_kaiti.py` 导出，与同名 docx 内容同源。")
    out.append("> 引用体例为 GB/T 7714 顺序编码制，正文用上标数码标注，参考文献按首现顺序编号。")
    out.append("")
    out.append("---")
    out.append("")

    sections = [
        ("选题的根据", SEC1 + SEC2 + SEC3),
        ("主要内容", SEC2_MAIN),
        ("研究方法", SEC4),
        ("完成期限和采取的主要措施", SEC5),
    ]
    for title, blocks in sections:
        out.append("### %s" % title)
        out.append("")
        out.extend(render_blocks(blocks, num))

    out.append("### 主要参考资料")
    out.append("")
    for k in order:
        out.append("[%d] %s" % (num[k], REFS[k]))
    out.append("")

    out.append("### 指导教师意见")
    out.append("")
    out.append("")
    out.append("")
    out.append("指导教师签名：＿＿＿＿＿＿＿")
    out.append("")
    out.append("＿＿＿＿年＿＿月＿＿日")
    out.append("")

    open(DST, "w", encoding="utf-8").write("\n".join(out))
    body = "".join(t for _, t in SEC1 + SEC2 + SEC3 + SEC2_MAIN + SEC4 + SEC5 if t)
    print("saved:", DST)
    print("正文字符数(约):", len(re.sub(r"\[\[[^\]]+\]\]", "", body)))
    print("参考文献条数:", len(order), "编号:", list(num.values()))


if __name__ == "__main__":
    main()
