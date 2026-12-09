# -*- coding: utf-8 -*-
"""按湖南涉外经济学院《本科毕业论文（设计）撰写规范》填写开题报告书。
模板骨架取自学校下发的「开题报告-彭筱.docx」，只替换文字与图片，保留表格边框、行高与合并关系。

引用采用 GB/T 7714 顺序编码制：正文用上标方括号数码标注（如 [3,7]），
参考文献表按正文首次出现顺序编号，不再在正文中夹注「（作者，年份）」。
"""
import re
import shutil
from copy import deepcopy

import docx
from docx.enum.text import WD_ALIGN_PARAGRAPH
from docx.oxml.ns import qn
from docx.shared import Cm, Pt

SRC = r"D:\下载\开题报告-彭筱.docx"
DST = r"C:\Users\Admin（无密码）\WorkBuddy\2026-10-26-12-31-23\毕设材料\04_开题报告书_宠物运输全程监控系统.docx"
IMG = r"C:\Users\Admin（无密码）\WorkBuddy\2026-10-26-12-31-23\dataset\图1.1_系统功能结构图.png"

TITLE = "基于微信小程序的宠物运输全程监控系统设计与实现"

# ---------------------------------------------------------------- 参考文献
# 只登记条目，编号由正文首次出现顺序自动生成（见 build_citation_index）。
REFS = {
    "huang": "黄兰.我国宠物物流现状及发展策略[J].中国物流与采购,2010(24):58-59.",
    "jin": "金辰禹,刘文歌.我国宠物物流发展现状及对策[J].物流技术,2022,41(1):21-25.",
    "yin": "殷凤梅,静育玉.基于云开发和微信小程序的助宠系统设计与实现[J].电脑知识与技术,2022,18(14):37-39.",
    "tan": "谭宇欣.国内宠物App运行现状以及发展分析[J].现代交际,2019(9):68,67.",
    "luo": "骆晓晶,李年攸.医疗冷链运输箱监控系统开发[J].物联网技术,2023,13(5):39-43.",
    "feng": "冯双林,程丽红.基于无线网络的农产品冷链物流温度监测系统研究[J].农机化研究,2024,46(2):212-215,220.",
    "zhu": "朱俊杰,袁嘉铭.改进DBSCAN算法下的轨迹点到充电站位置的探测方法[J].北京测绘,2023,37(7):1037-1044.",
    "yao": "姚江涛,邬群勇,余丹青,等.基于行程数据的公交车到站时间预测[J].福州大学学报(自然科学版),2023,51(3):347-354.",
    "zhao": "赵雨暄.软硬件宠物托运产品《无忧运宠》的创作研究[D].北京:北京印刷学院,2023.",
    "ester": "ESTER M,KRIEGEL H P,SANDER J,et al.A density-based algorithm for discovering clusters in large spatial databases with noise[C]//Proceedings of the 2nd International Conference on Knowledge Discovery and Data Mining.Portland:AAAI Press,1996:226-231.",
    "wang": "WANG K,PANG L W,LI X L.Identification of stopping points in GPS trajectories by two-step clustering based on DPCC with temporal and entropy constraints[J].Sensors,2023,23(7):3749.",
    "kalman": "KALMAN R E.A new approach to linear filtering and prediction problems[J].Journal of Basic Engineering,1960,82(1):35-45.",
    "li14": "李进燕,朱征宇,刘琳,等.基于简化路网模型的卡尔曼滤波多步行程时间预测方法[J].系统工程理论与实践,2013,33(5):1289-1297.",
    "ma": "马云,熊桂喜.BRT环境下车辆行程时间预测分析[J].计算机与现代化,2009(12):1-3,9.",
    "wxdoc": "腾讯公司.微信小程序开发文档[EB/OL].https://developers.weixin.qq.com/miniprogram/dev/framework/,2024-05-10.",
    "li2019": "李哲,周灵.微信小程序的架构与开发浅析[J].福建电脑,2019,35(12):66-69.",
    "spring": "黑马程序员.Spring Boot企业级开发教程[M].北京:人民邮电出版社,2019.",
}

# ---------------------------------------------------------------- 正文内容
SEC1 = [
    ("h", "一、选题的背景和意义"),
    ("p", "近几年城镇养宠家庭增长很快，宠物在家庭中的角色已从“看护”转向“陪伴”。遇到搬家、探亲、异地就医，“宠物怎么带过去”就成了绕不开的问题。航空与铁路受班次、舱位和品种限制，公路专车运输灵活、可以做到门到门，承担了大量中短途订单。但这条链路的信息化程度很低：宠物交到司机手上之后，托运人只能靠电话和微信问一句“到哪儿了”，车厢温度、急刹颠簸、中途停靠多久，全凭司机口述。一旦宠物出现应激、中暑甚至死亡，双方各说各话，谁也拿不出一份可以核对的记录。"),
    ("p", "麻烦在于宠物对环境远比对普通货物敏感。犬猫的舒适温度大致在15℃至26℃之间，夏季密闭车厢在太阳下晒十几分钟就能升到35℃以上；连续颠簸容易引起呕吐与应激性腹泻；中途无故长时间停留，往往意味着拼货、换车或照料缺位。这些都是可以用传感器数据刻画的过程量，但目前几乎没有面向客户、把这些量记录下来并呈现出来的系统。"),
    ("p", "相邻领域其实已有可借鉴的做法。冷链物流与医疗冷链中，温度记录仪、GPS定位、云平台超限告警已是较成熟的配置[[luo,feng]]，但其关注点是“货有没有坏”，判定多为单点温度阈值，服务对象是货主与监管方，而不是“活体在途中是否舒适、是否安全”。"),
    ("p", "本课题的意义可分三层。技术层面，环境监控、轨迹挖掘、到达时间预测原是三条各自发展的线索，本课题把它们放进“公路活体运输”这一个场景组合使用，检验其在采样间隔不均、GPS漂移、停靠频繁的条件下是否仍然站得住。应用层面，把运输过程变成一条可查询、可回溯的数据链，托运人看得见，承运方有据可依，纠纷处理从“各说各话”变成“对着记录说话”。个人层面，从需求分析、数据库设计、接口设计到算法实现与测试完整走一遍工程流程，是对本科四年所学的一次综合检验。"),
]

SEC2 = [
    ("h", "二、国内外发展情况"),
    ("p", "国外在动物运输上的规范起步较早。欧盟2005年发布的动物运输保护条例，对运输时长、装载密度、通风与温度都作了明确规定，配套的是车载监控与合规记录设备，技术重心在“证明自己符合规定”。学术上，从轨迹数据中识别停留点、预测行程时间的研究开展得比较早，DBSCAN密度聚类[[ester]]至今仍是这条线上的基准方法；2023年还有研究在密度峰值聚类中加入时间与熵约束，把停留点识别准确率做到95.49%[[wang]]。商业层面，国外宠物运输更多依托航空和专业宠物搬家服务，价格高、覆盖窄，面向公路专车的过程监控产品并不多见。"),
    ("p", "国内研究从行业层面起步。早期讨论集中在运输方式单一、包装不规范、流程缺乏保障[[huang]]；近年有学者把宠物物流拆成运输方式、包装、流程与保险四个方面系统梳理，并指出承运人很难及时回应多位托运人的即时需求，途中专人监控这类增值服务也难以保障[[jin]]。产品设计上，已有研究做了软硬件结合的宠物托运箱与配套移动应用[[zhao]]，思路上已接近“过程可见”，但重心在交互与外观，没有落到数据判定；面向客户的小程序则多集中在知识科普与社区交流[[yin,tan]]，运单过程监控基本是空白。"),
    ("p", "具体到技术手段，三条线索各有进展。冷链监控方面，有研究用Arduino配合4G路由与多路传感器做便携运输箱，配套Web端与微信小程序[[luo]]；也有研究用GPRS与ZigBee组网，实现箱内温度实时显示与超限报警[[feng]]。轨迹挖掘方面，有研究用KD树与自适应邻域参数改进DBSCAN，在充电站位置探测上的成功率高于原始DBSCAN与K均值[[zhu]]。行程预测方面，有研究用双层双注意力双向LSTM预测公交到站时间，平均绝对百分比误差为8.09%[[yao]]；卡尔曼滤波用于行程时间预测也有多年积累[[kalman,li14,ma]]。"),
    ("p", "把这些成果放在一起看，能看出两处明显的空白。一是三条线彼此不交叉：做冷链的不同时处理轨迹，做轨迹的不考虑活体约束，做预测的多依赖大规模历史数据，而宠物专车运输恰恰是样本少、噪声大、停靠频繁的场景，直接套用未必有效。二是现有系统普遍把“监控”做成了“展示”：曲线画得漂亮，却不给判定；告警只设单点阈值，传感器一抖动就刷屏，用户最后干脆关掉通知。本课题要处理的正是这两处。"),
]

SEC3 = [
    ("h", "三、个人见解"),
    ("p", "在我看来，宠物运输监控的难点不在“把数据采上来”，而在“采上来之后怎么判”。温度超了0.5℃要不要报？报了用户会不会当成误报？GPS在隧道里丢了两个点，轨迹要不要断开？这些问题如果不在设计阶段想清楚，系统上线后只会变成一堆没人看的告警。"),
    ("p", "基于这个判断，本课题在三个地方做取舍。第一，参数体系不照搬冷链：冷链只看温度，活体运输还要看振动与时长，三者需要组合判定，并用持续时间窗口抑制抖动。第二，算法选择服从场景而不是服从先进程度：停留点识别用DBSCAN而不用阈值法，因为阈值法会把等红灯误判成停车、又会漏掉低速蠕行；到达预测用卡尔曼滤波而不用深度模型，因为单趟运输的样本量撑不起训练，而卡尔曼滤波可以边跑边修正。第三，把“证据链”作为设计目标之一：签收要有健康检查、照片和签名，告警要有处置记录，数据才真正能用于责任界定。"),
    ("p", "也要说清楚局限。真实的宠物运输数据拿不到，只能用公开轨迹数据集做骨架、用自编生成器补出环境序列与异常片段，因此本文的结论是“方法在仿真条件下可行”，不能等同于“在实际线路上一定有效”。仿真能保证的是可控与可复现：同一份配置与种子必须得到同一批数据，换参数后结论如何变化也能逐项对比；它保证不了的是外部效度。这一点会在论文中如实写明，不做修饰。"),
]

SEC2_MAIN = [
    ("p", "系统面向客户、司机、客服、管理员四类角色，共用一套后端与数据库，依据JWT中的角色声明做接口级鉴权与数据隔离。前端采用微信小程序原生开发[[wxdoc,li2019]]，四类角色在同一小程序内按角色装配不同的首页与导航；后端采用Spring Boot 3.2.5与MySQL 8.0[[spring]]，三项算法以独立的Java模块实现，不依赖容器与数据库，可以单独测试。四类角色的功能结构如图1.1所示。"),
    ("img", ""),
    ("cap", "图1.1  系统功能结构图"),
    ("h", "1、客户端"),
    ("p", "（1）宠物与下单：宠物档案登记品种、体重、年龄、健康备注与疫苗记录，下单时直接调用，不必每次重复填写；下单分“选宠物与路线—选车型与服务—确认费用”三步，计价按里程、车型、体重和服务项分段累加，提交前给出明细。"),
    ("p", "（2）运单与轨迹：运单按待接单、运输中、已完成分组，用节点时间轴展示提交、接单、揽收、在途、到站、交付、签收各环节；轨迹回放在地图上绘出实际行驶路线，用气泡标出停留点与停留时长，便于判断是否被拼货或绕路。"),
    ("p", "（3）环境与预测：温度、湿度、振动三条曲线用Canvas 2D绘制，超出阈值的区间着色；到达预测给出预计到达时间与误差区间，并列出基线模型的结果作对照，让用户知道这个预测有多可靠。"),
    ("p", "（4）告警与签收：告警按严重、警告、提示三级展示，支持按级别筛选与微信订阅消息推送；送达后由客户本人逐项核对健康检查清单、拍照留证并手写签名，签收完成运单归档。签收入口只对客户开放，司机端不提供，避免“自己给自己签字”。"),
    ("h", "2、司机端"),
    ("p", "（1）任务管理：任务列表分今日待接、运输中、已完成三类，显示起终点距离与宠物基本信息；接单后开始上报位置，拒单需填写原因，工单回流客服重新派单。"),
    ("p", "（2）运输执行：按固定间隔上报经纬度、速度与方向。定位权限未开通时降级为模拟坐标，但这种点会单独标记来源，服务端只留痕、不计里程、不推进度，也不参与停留点识别、偏离判定与到达预测，地图上不绘制、页面顶部给出“定位不可用，停在最后一次有效位置”的提示，避免模拟坐标与真实轨迹混在一起；异常上报覆盖拥堵、车辆故障、宠物异常三类，附照片与说明并同步生成告警；到达后由司机确认到站交付，交付只记录“人已到站、宠物已移交”，与客户签收分离，不替代签收。"),
    ("h", "3、客服端"),
    ("p", "（1）告警工单：按级别与时间排序，认领后填写处置说明并归档，形成“发现—处理—归档”的闭环。"),
    ("p", "（2）查询溯源：按运单号、手机号、时间段检索运单并查看完整轨迹与环境记录；可按用户与其名下宠物追溯历次运输记录，用于纠纷溯源。"),
    ("h", "4、管理端"),
    ("p", "（1）数据看板：在途单量、告警分布、准点率三项核心指标，支持按日与按周切换。"),
    ("p", "（2）账号员工：新增与停用账号、重置密码，停用即时生效（每个请求按用户标识回查账号状态，不等令牌过期）；员工以“工号加绑定码”把微信openid与员工身份绑定，避免他人冒用员工身份接单。"),
    ("p", "（3）参数导出：DBSCAN的Eps与MinPts、告警阈值与持续窗口、预测模型权重都在此调整，不写死在代码里；运单与环境数据可按条件导出，供线下分析。"),
    ("p", "为避免摊子铺得过大，工作量按三级安排。核心必做是轨迹与环境监控、告警规则与处置闭环，这三块决定系统能不能用；重点攻关是卡尔曼滤波到达预测与三模型对比实验，这是本课题区别于普通信息管理系统的部分；客服端只保留告警工单与查询溯源两项，账号管理中的批量导入、消息模板自定义等辅助功能不做，把时间留给算法与实验。"),
    ("p", "四端共用的后端与算法支撑不属于某个角色的操作界面，故未在图1.1中展开：接口层用JWT做鉴权，并按角色隔离数据；算法层包含DBSCAN停留点识别、卡尔曼滤波到达时间预测与规则引擎告警三部分，各自配基线做对比实验；数据层16张表（另4个只读视图），按账号、档案、运单、过程、告警、算法结果六组划分。表数比初稿减少四张：角色是代码里的枚举，不建字典表；员工档案、签收留证、订阅额度与账号或运单是一对一关系，直接并入主表，业务能力没有减少。视图不减少物理表，只把重复的多表关联收在读取侧，分别是运单宽表、告警宽表、到达时间对比与管理端看板指标，各自对应到具体接口或论文实验，不是建了不用。"),
    ("p", "真实的宠物运输数据无法获取，系统以公开轨迹数据集（T-Drive、GeoLife）为骨架，由自编生成器补出环境序列与异常片段。生成器按速度积分推算时间，相位速度、加速度限制、信号灯与服务区停靠均参数化，参数全部写入配置文件；每次生成都输出一份清单，记录随机种子、配置文件的哈希与各产物文件的哈希，另配一个校验脚本，用同一种子重跑后逐文件比对，一致才算复现成立。需要说明的是，仿真数据不含真实路网的限速与真实司机的行为，由它得到的结论只在相同参数的仿真场景下成立，论文中所有实验表都会标注数据来源为仿真，不把仿真结果表述为真实线路的结论。"),
]

SEC4 = [
    ("p", "1.文献研究法：以中国知网、维普、Springer为主要来源，检索词包括“宠物物流”“宠物托运”“冷链监控”“轨迹聚类”“行程时间预测”，时间跨度覆盖2009年至2024年，既纳入DBSCAN、卡尔曼滤波等经典方法的原始文献，也纳入近五年的应用研究，按主题归类形成三条技术线索的对照表。"),
    ("p", "2.调查研究法：面向身边养宠的同学与朋友发放简短问卷，并在宠物医院、宠物店门口做少量拦截访问，重点了解他们对托运过程的顾虑排序；再访谈三至五位有过托运经历的客户与一两位从业司机。受条件限制，样本量有限，结论只作定性参考，不宣称统计代表性。"),
    ("p", "3.对比实验法：每项算法都设基线。停留点识别以速度阈值法和K均值为基线；到达预测以历史均值法和移动平均为基线；告警规则用人工构造的异常片段检验，统计查全率、误报率与F1值。实验使用同一份数据、同一划分，指标统一，便于横向比较。"),
    ("p", "4.软件工程与仿真实验法：接口先定契约，前后端按同一份文档开发；前端先用mock数据把四端流程走通，后端按契约实现后直接切换，减少联调返工。代码用Git按模块管理，参数与阈值走配置文件。由于拿不到真实运输数据，用自编生成器构造可控、可复现的实验数据，造出传感器抖动、GPS漂移、隧道丢点、长时间停靠等极端片段，用来压测算法边界。"),
]

SEC5 = [
    ("p", "（1）2026年11月11日至2026年12月31日：查阅文献、梳理技术路线，完成开题报告与系统总体方案。"),
    ("p", "（2）2027年1月1日至2027年2月28日：需求分析与概要设计，数据库建表，打通微信登录链路；实现三项算法模块，数据生成器定稿，完成三组对比实验。"),
    ("p", "（3）2027年3月1日至2027年3月31日：四端联调与系统测试，完成论文初稿。"),
    ("p", "（4）2027年4月1日至2027年4月30日：补充实验、修改论文，逐章核对格式，查重定稿。"),
    ("p", "（5）2027年5月1日至2027年5月20日：准备答辩材料，参加答辩。"),
    ("p", "主要措施：每周向指导教师汇报一次进度，方案层面的问题当周解决；接口与数据结构先定后写，减少返工；算法参数、仿真参数与实验记录全部版本化保存，保证结论可复现；论文与系统同步推进，每完成一个模块就补写对应章节；在进度安排中预留两周缓冲，应对不可预见的问题。"),
]


# ---------------------------------------------------------------- 工具函数
W = "{http://schemas.openxmlformats.org/wordprocessingml/2006/main}"
CITE_RE = re.compile(r"\[\[([^\]]+)\]\]")

ORDER = []          # 引用键 → 出现顺序
NUM = {}            # 引用键 → 编号


def build_citation_index(blocks_list):
    """按正文出现顺序给参考文献编号（GB/T 7714 顺序编码制）。"""
    global ORDER, NUM
    ORDER = []
    for blocks in blocks_list:
        for kind, text in blocks:
            if kind in ("img", "cap"):
                continue
            for m in CITE_RE.finditer(text):
                for k in m.group(1).split(","):
                    k = k.strip()
                    if not k:
                        continue
                    if k not in REFS:
                        raise KeyError("未登记的参考文献键: %s" % k)
                    if k not in ORDER:
                        ORDER.append(k)
    NUM = {k: i + 1 for i, k in enumerate(ORDER)}


def fmt_nums(nums):
    """[1,2,3,7] → '1-3,7'（连续三项以上折叠为区间）。"""
    nums = sorted(set(nums))
    parts, i = [], 0
    while i < len(nums):
        j = i
        while j + 1 < len(nums) and nums[j + 1] == nums[j] + 1:
            j += 1
        if j - i >= 2:
            parts.append("%d-%d" % (nums[i], nums[j]))
        else:
            parts.extend(str(n) for n in nums[i:j + 1])
        i = j + 1
    return "[" + ",".join(parts) + "]"


def split_cites(text):
    """把 '文字[[a,b]]文字' 拆成 [(片段, 是否上标)]。"""
    out, pos = [], 0
    for m in CITE_RE.finditer(text):
        if m.start() > pos:
            out.append((text[pos:m.start()], False))
        keys = [k.strip() for k in m.group(1).split(",") if k.strip()]
        out.append((fmt_nums([NUM[k] for k in keys]), True))
        pos = m.end()
    if pos < len(text):
        out.append((text[pos:], False))
    return out


def set_fonts(run, size_pt=10.5, bold=False):
    """中文宋体、西文与数字 Times New Roman，符合规范 4.12 说明 2。"""
    rPr = run._r.get_or_add_rPr()
    rFonts = rPr.find(qn("w:rFonts"))
    if rFonts is None:
        rFonts = rPr.makeelement(qn("w:rFonts"), {})
        rPr.insert(0, rFonts)
    rFonts.set(qn("w:ascii"), "Times New Roman")
    rFonts.set(qn("w:hAnsi"), "Times New Roman")
    rFonts.set(qn("w:cs"), "Times New Roman")
    rFonts.set(qn("w:eastAsia"), "宋体")
    run.font.size = Pt(size_pt)
    run.font.bold = bold
    run.font.italic = False


def proto_para(cell):
    """取单元格中的**正文**段落作为格式原型（1.25 倍行距、首行缩进 2 字符）。

    注意要跳过第 0 段：那是栏目名（如“选题的根据：”），模板给它设的是 1.5 倍行距，
    若拿它当原型，正文会全部变成 1.5 倍，不符合规范 4.2 的 1.25 倍要求。
    """
    body = [p for p in cell.paragraphs[1:] if p.text.strip()]
    if body:
        return body[0]._p
    for p in cell.paragraphs:
        if p.text.strip():
            return p._p
    return cell.paragraphs[0]._p


def clear_cell(cell):
    ps = cell._tc.findall(qn("w:p"))
    for p in ps[1:]:
        cell._tc.remove(p)


def put_para(cell, proto, text, first=False, indent=True, size=10.5, bold=False):
    """以原型段落的格式新建一段，按 [[键]] 标记写入正文与上标引用。"""
    new = deepcopy(proto)
    # 清空原型中的所有 run，只保留 pPr；文字与字体统一重建
    for r in new.findall(qn("w:r")):
        new.remove(r)
    for tag in ("w:bookmarkStart", "w:bookmarkEnd", "w:hyperlink"):
        for el in new.findall(qn(tag)):
            new.remove(el)

    # 缩进控制：先清空原型里的 ind，缩进统一用 API 设置（保证 pPr 子元素顺序合法）
    pPr = new.find(qn("w:pPr"))
    if pPr is not None:
        ind = pPr.find(qn("w:ind"))
        if ind is not None:
            pPr.remove(ind)

    if first:
        old = cell._tc.findall(qn("w:p"))[0]
        cell._tc.replace(old, new)
    else:
        cell._tc.append(new)

    p = docx.text.paragraph.Paragraph(new, cell)
    p.paragraph_format.widow_control = True
    if indent:
        p.paragraph_format.first_line_indent = Pt(21)   # 2 字符 × 五号 10.5pt
        el = new.find(qn("w:pPr")).find(qn("w:ind"))
        if el is not None:
            el.set(qn("w:firstLineChars"), "200")

    for seg, sup in split_cites(text):
        if not seg:
            continue
        run = p.add_run(seg)
        set_fonts(run, size, bold)
        if sup:
            run.font.superscript = True   # 规范：上标标注，字号由 Word 自动缩小
    return p


def fill(cell, label, blocks, break_before=False):
    """写入栏目名与内容块。blocks 支持 ('p', 文本) / ('h', 小标题) / ('img', None) / ('cap', 图题)。"""
    proto_body = proto_para(cell)
    proto_label = cell.paragraphs[0]._p
    clear_cell(cell)

    p = put_para(cell, proto_label, label, first=True, indent=False)
    # 注意：栏目名不要设“与下段同页”。实测 Word 会因此把整行推到下一页，
    # 导致第 1 页只剩表头、正文全跑到第 2 页。
    if break_before:
        p.paragraph_format.page_break_before = True

    for kind, text in blocks:
        if kind == "img":
            p = put_para(cell, proto_body, "", indent=False)
            p.alignment = WD_ALIGN_PARAGRAPH.CENTER
            run = p.add_run()
            run.add_picture(IMG, width=Cm(15.5))
            continue
        if kind == "ref":
            # 规范 4.7：左顶格，悬挂缩进（回行缩进 2 字符）
            p = put_para(cell, proto_body, text, indent=False)
            p.paragraph_format.left_indent = Pt(21)
            p.paragraph_format.first_line_indent = Pt(-21)
            continue
        p = put_para(cell, proto_body, text,
                     indent=(kind == "p"),
                     size=12 if kind == "cap" else 10.5,
                     bold=kind in ("cap", "h"))
        if kind == "cap":
            p.alignment = WD_ALIGN_PARAGRAPH.CENTER
            p.paragraph_format.first_line_indent = Pt(0)
            pPr = p._p.find(qn("w:pPr"))
            ind = pPr.find(qn("w:ind"))
            if ind is not None:
                pPr.remove(ind)
        if kind == "h":
            # 与下段同页，避免标题落在分页处成为孤行
            p.paragraph_format.keep_with_next = True


def fill_inline(cell, text):
    """用于表头信息格（姓名、学院、字数、日期），沿用原格式，只换文字。"""
    p = cell.paragraphs[0]
    if p.runs:
        p.runs[0].text = text
        for r in p.runs[1:]:
            r.text = ""
        set_fonts(p.runs[0], 10.5, False)
    else:
        r = p.add_run(text)
        set_fonts(r, 10.5, False)


# ---------------------------------------------------------------- 主流程
build_citation_index([SEC1, SEC2, SEC3, SEC2_MAIN, SEC4, SEC5])

shutil.copyfile(SRC, DST)
doc = docx.Document(DST)

# 1) 页面设置按规范 4.1.1：A4，上 30mm、下左右 25mm，页眉 20mm、页脚 15mm
sec = doc.sections[0]
sec.top_margin = Cm(3.0)
sec.bottom_margin = Cm(2.5)
sec.left_margin = Cm(2.5)
sec.right_margin = Cm(2.5)
sec.header_distance = Cm(2.0)
sec.footer_distance = Cm(1.5)

tb = doc.tables[0]

# 2) 表格按版心宽度缩放（原表 16.33cm，版心 16.0cm）
TW, TARGET = 9257, 9071
scale = TARGET / TW
for tc in tb._tbl.iter(qn("w:tc")):
    tcPr = tc.find(qn("w:tcPr"))
    if tcPr is None:
        continue
    tcW = tcPr.find(qn("w:tcW"))
    if tcW is not None and tcW.get(qn("w:type")) == "dxa":
        tcW.set(qn("w:w"), str(int(int(tcW.get(qn("w:w"))) * scale)))
tblW = tb._tbl.find(qn("w:tblPr")).find(qn("w:tblW"))
tblW.set(qn("w:w"), str(TARGET))

# 原模板是浮动表格（tblpPr），跨页时后续页会丢失左右边框，改为内联表格
tblPr = tb._tbl.find(qn("w:tblPr"))
for tag in ("w:tblpPr", "w:tblOverlap"):
    el = tblPr.find(qn(tag))
    if el is not None:
        tblPr.remove(el)

# 3) 表头信息
fill_inline(tb.rows[0].cells[1], TITLE)
fill_inline(tb.rows[1].cells[1], "范俊豪")
fill_inline(tb.rows[1].cells[4], "信息与机电工程学院计算机科学与技术专业2023级")
fill_inline(tb.rows[2].cells[1], "＿＿＿＿＿")
fill_inline(tb.rows[2].cells[4], "15000")
fill_inline(tb.rows[2].cells[6], "2026年12月20日")

# 4) 各栏目正文
fill(tb.rows[3].cells[0], "选题的根据：", SEC1 + SEC2 + SEC3)
fill(tb.rows[4].cells[0], "主要内容：", SEC2_MAIN)
fill(tb.rows[5].cells[0], "研究方法：", SEC4)
fill(tb.rows[6].cells[0], "完成期限和采取的主要措施：", SEC5)
fill(tb.rows[7].cells[0], "主要参考资料：",
     [("ref", "[%d]%s" % (NUM[k], REFS[k])) for k in ORDER])

# 5) 指导教师意见栏：紧接参考文献，不强制另起一页
c8 = tb.rows[8].cells[0]
proto = proto_para(c8)
clear_cell(c8)
p = put_para(c8, c8.paragraphs[0]._p, "指导教师意见：", first=True, indent=False)
p = put_para(c8, proto, "指导教师签名：＿＿＿＿＿＿＿", indent=False)
p.alignment = WD_ALIGN_PARAGRAPH.RIGHT
p.paragraph_format.space_before = Pt(56)   # 4cm 框高内把签名推到底部
p.paragraph_format.widow_control = False
p = put_para(c8, proto, "＿＿＿＿年＿＿月＿＿日", indent=False)
p.alignment = WD_ALIGN_PARAGRAPH.RIGHT
p.paragraph_format.widow_control = False

# 行高压到 4cm：只要当前页还剩这点空间就能接在参考文献后面，不再整行后移
tr = tb.rows[8]._tr
trPr = tr.find(qn("w:trPr"))
if trPr is None:
    trPr = tr.makeelement(qn("w:trPr"), {})
    tr.insert(0, trPr)
h = trPr.find(qn("w:trHeight"))
if h is None:
    h = trPr.makeelement(qn("w:trHeight"), {})
    trPr.append(h)
h.set(qn("w:hRule"), "atLeast")
h.set(qn("w:val"), "2268")   # 4cm

doc.save(DST)

# 6) 自检：字数、上标数、参考文献编号连续性
d2 = docx.Document(DST)
chars = sum(len(p.text) for t in d2.tables for row in t.rows
            for c in row.cells[:1] for p in c.paragraphs)
sups = sum(1 for t in d2.tables for row in t.rows for c in row.cells[:1]
           for p in c.paragraphs for r in p.runs if r.font.superscript)
print("saved:", DST)
print("正文字符数(含标点，约):", chars)
print("上标引用处数:", sups)
print("参考文献条数:", len(ORDER), "编号:", list(NUM.values()))
print("表格行数:", len(d2.tables[0].rows))
