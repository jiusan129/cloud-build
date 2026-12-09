# -*- coding: utf-8 -*-
"""生成论文第三章要用的三张架构图（draw.io 源文件）。

风格与已有的《图1.1 系统功能结构图》《图2.1 数据库ER图》保持一致：
宋体、#3A3A3A 描边、白底黑字、直角矩形、无圆角。

  图3.1 系统总体架构图   —— 分层 + 模块交互
  图3.2 系统部署图       —— 进程、端口与数据流
  图3.3 交接签收时序图   —— 司机交付与客户签收的完整交互

连线用 edgeStyle=none + 显式 mxPoint 折线，不依赖 draw.io 自动布线，
坐标在源文件里是确定的，重新打开不会因为自动布局而走样。
节点用名字注册、边按名字引用，避免手写 id 与实际编号错位。
"""
import os

BASE = os.path.dirname(os.path.abspath(__file__))

STROKE = "#3A3A3A"
FONT = "SimSun"
BORDER = (f"rounded=0;whiteSpace=wrap;html=1;fillColor=#FFFFFF;strokeColor={STROKE};"
          f"strokeWidth=1;fontColor=#1A1A1A;fontFamily={FONT};align=center;verticalAlign=middle;")
TITLE = BORDER + "fontSize=15;fontStyle=1;"
LAYER = BORDER + "fontSize=13;fontStyle=1;fillColor=#F2F2F2;"
BOX = BORDER + "fontSize=12;"
SMALL = BORDER + "fontSize=11;"
NOTE = (f"rounded=0;whiteSpace=wrap;html=1;fillColor=none;strokeColor={STROKE};strokeWidth=1;"
        f"dashed=1;dashPattern=4 4;fontColor=#1A1A1A;fontFamily={FONT};"
        f"align=center;verticalAlign=middle;fontSize=11;")
LIFELINE = f"rounded=0;html=1;fillColor={STROKE};strokeColor={STROKE};"
EDGE = (f"edgeStyle=none;rounded=0;html=1;strokeColor={STROKE};strokeWidth=1;"
        f"endArrow=block;endFill=1;fontFamily={FONT};fontSize=11;fontColor=#1A1A1A;")


class Diagram:
    """极简 draw.io 写出器。节点按名字注册，边按名字引用。"""

    def __init__(self, diagram_id, name, width=900, height=640):
        self.id = diagram_id
        self.name = name
        self.w = width
        self.h = height
        self.nodes = []
        self.edges = []
        self.routes = []          # (绝对折线点, 标签)，供 PNG 渲染器直接使用
        self.by_name = {}
        self.geom = {}
        self._n = 0

    def node(self, name, x, y, w, h, value=None, style=BOX):
        self._n += 1
        cid = f"n{self._n}"
        self.by_name[name] = cid
        self.geom[name] = (x, y, w, h)
        self.nodes.append(
            f'<mxCell id="{cid}" value="{value if value is not None else name}" '
            f'style="{style}" vertex="1" parent="1">'
            f'<mxGeometry x="{x}" y="{y}" width="{w}" height="{h}" as="geometry"/></mxCell>')
        return cid

    def edge(self, src, dst, label="", style=EDGE, via=None,
             exit_=("bottom", 0.5), entry=("top", 0.5)):
        """按名字连两个节点。exit_/entry 为 (方位, 比例)，via 为额外折点（相对源锚点）。"""
        s, d = self.by_name[src], self.by_name[dst]
        sx, sy, sw, sh = self.geom[src]
        dx, dy, dw, dh = self.geom[dst]

        def anchor(box, side, ratio):
            x, y, w, h = box
            if side == "top":
                return x + w * ratio, y
            if side == "bottom":
                return x + w * ratio, y + h
            if side == "left":
                return x, y + h * ratio
            return x + w, y + h * ratio          # right

        ax, ay = anchor((sx, sy, sw, sh), *exit_)
        bx, by = anchor((dx, dy, dw, dh), *entry)

        if via is None:
            # 没给折点就自动走正交线：同轴直连，跨轴先竖后横（或先横后竖）。
            # 斜线在论文插图里会被读成「这两个模块有非层级的耦合」，不能留。
            if abs(ax - bx) < 0.5 or abs(ay - by) < 0.5:
                via = []
            elif exit_[0] in ("top", "bottom") and entry[0] in ("top", "bottom"):
                # 竖向出入：先竖到目标 y，再横过去
                mid_y = (ay + by) / 2
                via = [(ax, mid_y), (bx, mid_y)]
            elif exit_[0] in ("left", "right") and entry[0] in ("left", "right"):
                mid_x = (ax + bx) / 2
                via = [(mid_x, ay), (mid_x, by)]
            elif exit_[0] in ("top", "bottom"):
                via = [(ax, by), (bx, by)]
            else:
                via = [(bx, ay), (bx, by)]

        pts = [(ax, ay)] + list(via) + [(bx, by)]
        xs = [p[0] for p in pts]
        ys = [p[1] for p in pts]
        ox, oy = min(xs), min(ys)
        # 相对边的坐标基准是控制点包围盒左上角，不是源节点
        arr = "".join(f'<mxPoint x="{px - ox}" y="{py - oy}"/>'
                      for px, py in pts[1:-1])

        # 锚点必须写进 style：只给折点不写 exitX/entryX，draw.io 会自己重新布线，
        # 画出来的线就跟源文件里算好的坐标对不上了
        sides = {"top": (0.5, 0.0), "bottom": (0.5, 1.0),
                 "left": (0.0, 0.5), "right": (1.0, 0.5)}

        def frac(side, ratio):
            bx_, by_ = sides[side]
            if side in ("top", "bottom"):
                return bx_ if ratio == 0.5 else ratio, by_
            return bx_, by_ if ratio == 0.5 else ratio

        ex, ey = frac(*exit_)
        nx, ny = frac(*entry)
        anchor_style = (f"exitX={ex};exitY={ey};exitDx=0;exitDy=0;"
                        f"entryX={nx};entryY={ny};entryDx=0;entryDy=0;")

        self._n += 1
        self.edges.append(
            f'<mxCell id="e{self._n}" value="{label}" style="{style}{anchor_style}" '
            f'edge="1" parent="1" source="{s}" target="{d}">'
            f'<mxGeometry x="{ox}" y="{oy}" width="{max(xs) - ox}" height="{max(ys) - oy}" '
            f'relative="1" as="geometry">'
            f'<Array as="points">{arr}</Array></mxGeometry></mxCell>')
        # 记下绝对折线，PNG 渲染器直接用它画，不必从 XML 反推锚点
        self.routes.append((pts, label))

    def lifeline(self, x, y, w, h):
        """生命线：一条细长实心矩形，不参与连线。"""
        self._n += 1
        self.nodes.append(
            f'<mxCell id="n{self._n}" value="" style="{LIFELINE}" vertex="1" parent="1">'
            f'<mxGeometry x="{x}" y="{y}" width="{w}" height="{h}" as="geometry"/></mxCell>')

    def arrow(self, x1, y, x2, label):
        """时序图里的横向消息：两端是自由坐标，不绑定节点。"""
        left, right = min(x1, x2), max(x1, x2)
        self._n += 1
        self.edges.append(
            f'<mxCell id="e{self._n}" value="{label}" style="{EDGE}" edge="1" parent="1">'
            f'<mxGeometry x="{left}" y="{y}" width="{right - left}" height="0" '
            f'relative="1" as="geometry">'
            f'<mxPoint x="{left}" y="{y}" as="sourcePoint"/>'
            f'<mxPoint x="{right}" y="{y}" as="targetPoint"/></mxGeometry></mxCell>')
        self.routes.append(([(x1, y), (x2, y)], label))

    def save(self, path):
        body = "".join(self.nodes) + "".join(self.edges)
        xml = (
            f'<mxfile host="app.diagrams.net" type="device">'
            f'<diagram id="{self.id}" name="{self.name}">'
            f'<mxGraphModel dx="1000" dy="760" grid="1" gridSize="10" guides="1" tooltips="1" '
            f'connect="1" arrows="1" fold="1" page="1" pageScale="1" pageWidth="{self.w}" '
            f'pageHeight="{self.h}" math="0" shadow="0">'
            f'<root><mxCell id="0"/><mxCell id="1" parent="0"/>{body}</root>'
            f'</mxGraphModel></diagram></mxfile>')
        with open(path, "w", encoding="utf-8") as f:
            f.write(xml)
        print(f"已生成 {os.path.basename(path)}：{len(self.nodes)} 节点 / {len(self.edges)} 连线")


# ================================================================ 图3.1 总体架构
def build_architecture():
    d = Diagram("arch", "图3.1 系统总体架构图", 900, 680)

    d.node("title", 240, 20, 420, 40, "宠物运输全程监控系统", TITLE)

    # 表现层
    d.node("L1", 30, 90, 110, 40, "表现层", LAYER)
    d.node("mp", 160, 90, 540, 40, "微信小程序（原生 WXML / WXSS / JS · 23 个页面）")
    for label, x in [("客户端", 160), ("司机端", 295), ("客服端", 430), ("管理员端", 565)]:
        d.node("mp_" + label, x, 140, 135, 32, label, SMALL)

    # 接口层
    d.node("L2", 30, 200, 110, 40, "接口层", LAYER)
    d.node("api", 160, 200, 540, 40, "Spring Boot 3.2.5 · REST 接口 52 个 · 统一返回体 R")
    for label, x in [("JWT 鉴权拦截器", 160), ("全局异常处理", 340), ("参数校验", 520)]:
        d.node("api_" + label, x, 250, 180, 32, label, SMALL)

    # 业务层
    d.node("L3", 30, 310, 110, 40, "业务层", LAYER)
    for label, x in [("运单与状态机", 160), ("承运任务", 295), ("交接签收", 430), ("告警闭环", 565)]:
        d.node("biz_" + label, x, 310, 135, 32, label, SMALL)
    for label, x in [("宠物档案", 160), ("消息与订阅", 295), ("账号与绑定", 430), ("看板统计", 565)]:
        d.node("biz2_" + label, x, 352, 135, 32, label, SMALL)

    # 数据层
    d.node("L4", 30, 412, 110, 40, "数据层", LAYER)
    d.node("db", 160, 412, 540, 40, "MyBatis-Plus 3.5.7 · MySQL 8.0 · 16 张表 + 4 个只读视图")
    d.node("db_entity", 160, 462, 260, 32, "实体 + Mapper（单表 CRUD）", SMALL)
    d.node("db_view", 440, 462, 260, 32, "XML 映射（走视图的多表查询）", SMALL)

    # 算法模块
    d.node("algo_h", 740, 90, 140, 40, "算法模块", LAYER)
    d.node("algo_1", 740, 140, 140, 32, "DBSCAN 停留点", SMALL)
    d.node("algo_2", 740, 182, 140, 32, "卡尔曼滤波 ETA", SMALL)
    d.node("algo_3", 740, 224, 140, 32, "规则引擎告警", SMALL)
    d.node("algo_note", 740, 266, 140, 62, "独立 Maven 模块<br>不依赖 Spring 与数据库<br>23 项单测", NOTE)

    # 定时任务
    d.node("job_h", 740, 352, 140, 40, "定时任务", LAYER)
    d.node("job_1", 740, 402, 140, 32, "遥测采样 3 分钟", SMALL)
    d.node("job_2", 740, 444, 140, 32, "告警扫描 3 分钟", SMALL)
    d.node("job_3", 740, 486, 140, 32, "停留点聚类 10 分钟", SMALL)

    # 外部服务
    d.node("ext_h", 740, 544, 140, 40, "外部服务", LAYER)
    d.node("ext_1", 740, 594, 140, 32, "微信开放接口", SMALL)

    # 层间自上而下：走左侧层标签右边的竖向通道，不穿中间的框
    d.edge("mp", "api", "HTTPS / JSON", exit_=("bottom", 0.12), entry=("top", 0.12))
    d.edge("api", "biz_运单与状态机", "", exit_=("bottom", 0.12), entry=("top", 0.12))
    d.edge("biz_运单与状态机", "db", "", exit_=("bottom", 0.12), entry=("top", 0.12))
    d.edge("db", "db_entity", "", exit_=("bottom", 0.25), entry=("top", 0.5))
    d.edge("db", "db_view", "", exit_=("bottom", 0.75), entry=("top", 0.5))

    # 业务层 → 算法：先横到右侧通道，再竖上去
    d.edge("biz_承运任务", "algo_1", "POJO 入参",
           exit_=("right", 0.5), entry=("left", 0.5),
           via=[(722, 326), (722, 156)])
    d.edge("biz_告警闭环", "algo_3", "",
           exit_=("right", 0.5), entry=("left", 0.5),
           via=[(722, 326), (722, 240)])

    # 定时任务 → 业务：走算法模块与定时任务之间的空隙
    d.edge("job_1", "biz_运单与状态机", "周期触发",
           exit_=("left", 0.5), entry=("right", 0.5),
           via=[(722, 418), (722, 326)])

    # 推送 → 外部：从消息与订阅往下绕，避开数据层
    d.edge("biz2_消息与订阅", "ext_1", "订阅消息",
           exit_=("bottom", 0.5), entry=("left", 0.5),
           via=[(362, 520), (722, 520), (722, 610)])

    return d


# ================================================================ 图3.2 部署图
def build_deployment():
    d = Diagram("deploy", "图3.2 系统部署图", 900, 580)

    d.node("title", 270, 20, 360, 40, "系统部署拓扑", TITLE)

    # 用户终端
    d.node("c_h", 40, 100, 210, 40, "用户终端", LAYER)
    d.node("c_1", 40, 150, 210, 32, "微信客户端（真机）", SMALL)
    d.node("c_2", 40, 192, 210, 32, "微信开发者工具", SMALL)
    d.node("c_note", 40, 234, 210, 62, "定位权限被拒时<br>退化为 MOCK 固定坐标上报", NOTE)

    # 应用服务器
    d.node("a_h", 340, 100, 240, 40, "应用服务器", LAYER)
    d.node("a_1", 340, 150, 240, 32, "JVM · Java 17", SMALL)
    d.node("a_2", 340, 192, 240, 32, "pet-monitor-server.jar", SMALL)
    d.node("a_3", 340, 234, 240, 32, "监听 8080 · 上下文 /api/v1", SMALL)
    d.node("a_4", 340, 276, 240, 32, "定时任务线程池（4 线程）", SMALL)
    d.node("a_5", 340, 318, 240, 32, "推送线程池（异步）", SMALL)

    # 数据库
    d.node("d_h", 660, 100, 200, 40, "数据库服务器", LAYER)
    d.node("d_1", 660, 150, 200, 32, "MySQL 8.0 · 端口 3308", SMALL)
    d.node("d_2", 660, 192, 200, 32, "库 pet_transport", SMALL)
    d.node("d_3", 660, 234, 200, 32, "16 张表 + 4 个视图", SMALL)
    d.node("d_4", 660, 276, 200, 32, "InnoDB · utf8mb4", SMALL)

    # 微信开放平台
    d.node("w_h", 660, 340, 200, 40, "微信开放平台", LAYER)
    d.node("w_1", 660, 390, 200, 32, "code2session 换 openid", SMALL)
    d.node("w_2", 660, 432, 200, 32, "订阅消息推送接口", SMALL)
    d.node("w_note", 660, 474, 200, 62, "出口 IP 需加白名单<br>否则推送返回 40164", NOTE)

    d.edge("c_1", "a_3", "HTTPS", exit_=("right", 0.5), entry=("left", 0.5),
           via=[(295, 166), (295, 250)])
    d.edge("a_3", "d_1", "JDBC 连接池", exit_=("right", 0.5), entry=("left", 0.5),
           via=[(620, 250), (620, 166)])
    d.edge("a_5", "w_1", "出站 HTTPS", exit_=("right", 0.5), entry=("left", 0.5),
           via=[(620, 334), (620, 406)])

    return d


# ================================================================ 图3.3 签收时序
def build_sign_sequence():
    d = Diagram("signseq", "图3.3 交接签收业务时序图", 900, 680)

    d.node("title", 250, 20, 400, 40, "交接签收业务时序", TITLE)

    lanes = [("客户小程序", 30), ("司机小程序", 190), ("签收接口", 350),
             ("运单服务", 510), ("数据库", 670)]
    for label, x in lanes:
        d.node("lane_" + label, x, 80, 150, 36, label, LAYER)
        d.lifeline(x + 74, 116, 2, 430)

    def step(y, frm, to, text):
        x1 = dict(lanes)[frm] + 75
        x2 = dict(lanes)[to] + 75
        d.arrow(x1, y, x2, text)

    # 阶段一：司机到站交付
    step(150, "司机小程序", "运单服务", "1 确认到站交付")
    step(180, "运单服务", "数据库", "2 校验：已到站且未交付")
    step(210, "运单服务", "数据库", "3 写 handover_time（状态不变）")
    step(240, "运单服务", "客户小程序", "4 推送「已到站交付，等待签收」")

    # 阶段二：客户签收
    step(290, "客户小程序", "签收接口", "5 提交签收：姓名 + 四项健康检查")
    step(320, "签收接口", "运单服务", "6 校验：仅货主本人可签收")
    step(350, "运单服务", "数据库", "7 校验状态 ∈ {在途, 已到站}")
    step(380, "运单服务", "数据库", "8 条件更新 WHERE sign_receipt_no IS NULL")
    step(410, "数据库", "运单服务", "9 影响 0 行 → 提示「已签收，请勿重复提交」")
    step(440, "数据库", "运单服务", "10 影响 1 行 → 状态改为已完成")
    step(470, "运单服务", "数据库", "11 写 SIGN 事件（sort_no 递增）")
    step(500, "运单服务", "客户小程序", "12 推送「已签收，运输完成」")

    d.node("note1", 30, 566, 790, 34,
           "交付与签收是两个动作：司机只写 handover_time，客户本人签收才把状态改为已完成", NOTE)
    d.node("note2", 30, 610, 790, 34,
           "并发靠 sign_receipt_no IS NULL 兜住：两台手机同时点签收，只有一条 update 能改到行", NOTE)

    return d


if __name__ == "__main__":
    build_architecture().save(os.path.join(BASE, "图3.1_系统总体架构图.drawio"))
    build_deployment().save(os.path.join(BASE, "图3.2_系统部署图.drawio"))
    build_sign_sequence().save(os.path.join(BASE, "图3.3_交接签收时序图.drawio"))
