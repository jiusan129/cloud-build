# 基于微信小程序的宠物运输全程监控系统

本科毕业设计（计算机科学与技术，单人项目）。在既有物流运输小程序（无后端、全 mock）基础上，
改造为宠物运输全程监控系统，并补齐后端与算法层。采用「仿真优先」路线：不接真实硬件，
用数据生成器 + 公开轨迹数据集（T-Drive / GeoLife）支撑算法实验。

> **凭据说明**：仓库内**不含任何密码或密钥**。数据库密码、JWT 密钥、微信 AppSecret 一律走环境变量
> （`DB_PASSWORD` / `JWT_SECRET` / `WECHAT_SECRET`），`application.yml` 里只留空默认值。
> 本机演示把这些值写在 `backend/pet-server/src/main/resources/application-local.yml`，
> 该文件已在 `.gitignore`；启动时加 `--spring.profiles.active=local` 即可。
> 不配 `JWT_SECRET` 服务会直接启动失败并给出提示，不会用公开密钥签发令牌。

## 目录结构

| 目录 | 内容 | 原始位置 |
|---|---|---|
| `backend/` | Spring Boot 后端 + 独立算法模块 | `D:\pet-monitor` |
| `miniprogram/` | 微信小程序原生前端（23 个页面） | `D:\微信开发者工具` |
| `docs/` | 交付文档（任务书、文献综述、开题报告、改进/返修说明、答辩问答、PPT、图表） | 工作区 `毕设材料/` 与 `09范俊豪/` |
| `sql/` | 建表、种子数据、常用查询、视图增量脚本 | 工作区 `sql/` |
| `dataset/` | 数据生成器、可复现校验脚本、仿真产物 | 工作区 `dataset/` |

## 技术栈

- **后端**：Spring Boot 3.2.5、Java 17、MyBatis-Plus 3.5.7、MySQL 8.0.46、JWT（jjwt）
- **算法**：`pet-algorithm` 模块，不依赖 Spring 容器与数据库，输入输出都是 POJO，可独立单测
- **前端**：微信小程序原生，mock 层与真实接口同构（`mock/index.js` 顶部注释即表名）
- **未接入**：Redis、Knife4j（技术方案里写过，最终没有引入，不要在论文里写成已实现）

## 规模

- 后端 142 个 Java 文件、52 个接口、143 项单元测试（11 个测试类）；另有 23 项接口回归（需 `DB_PASSWORD` 就绪时执行）
- 数据库 16 张表 + 4 个只读视图、14 个物理外键
- 小程序 23 个页面、44 个 js 文件

## 核心能力

1. **轨迹与环境监控**：司机端上报坐标与四路环境采样（温度 / 湿度 / 震动 / 含氧量）
2. **DBSCAN 停留点识别**：识别服务区停靠、拥堵与异常停留，落库时保留 ε / MinPts 以便复现实验
3. **卡尔曼滤波到达时间预测**：线性外推 / 历史均值 / 卡尔曼三模型 + 加权融合，离线回测 MAE 分别为
   4.25 / 5.88 / 4.53 / 4.69 分钟
4. **规则引擎告警**：温度上限、震动峰值、静止超时、路线偏离、ETA 超时五类规则，
   告警记录固化触发时的阈值快照，事后改规则不影响历史告警的说法
5. **定位降级口径**：定位权限未开时司机端上报模拟坐标，服务端标记 `source='MOCK'`，
   该类点不计里程、不参与停留点与偏离判定、不参与 ETA 提速

## 怎么跑

```bash
# 1. 建库建表（务必带 --default-character-set=utf8mb4）
mysql -uroot -p --default-character-set=utf8mb4 < sql/01_schema.sql

# 2. 灌演示数据
mysql -uroot -p --default-character-set=utf8mb4 < sql/02_seed.sql

# 3. 老库只补视图（幂等，不动表和数据）
mysql -uroot -p --default-character-set=utf8mb4 < sql/04_views.sql

# 4. 后端
cd backend && mvn test && java -jar pet-server/target/pet-monitor-server.jar

# 5. 数据集复现校验（同种子重跑后逐文件比对 sha256）
cd dataset && python gen.py && python verify.py
```

小程序用微信开发者工具打开 `miniprogram/`，`mock/index.js` 可切换 mock 与真实接口。

## 文档索引

| 文档 | 说明 |
|---|---|
| `docs/00_项目总纲_进度与功能分支.md` | 进度、功能分支、数据库与算法验收标准 |
| `docs/02_毕业设计任务书` | 任务书（.md + .docx） |
| `docs/03_文献综述_宠物运输过程监控技术` | 文献综述（.md + .docx） |
| `docs/04_开题报告书_宠物运输全程监控系统.docx` | 开题报告正式版（无批注）；`_批注修订版.docx` 保留导师批注与修订痕迹 |
| `docs/05_指导教师意见改进说明` | 第一轮按导师意见逐条改进的说明与验证证据（.md + .docx） |
| `docs/06_导师批注返修说明` | 第二轮按导师批注返修的说明（.md + .docx） |
| `docs/07_开题答辩会纪要问答` | 开题答辩会 6 个问题的应答与追问储备（.md + .docx） |
| `docs/09范俊豪.pptx` | 开题答辩 PPT（8 页） |
| `docs/图1.1_系统功能结构图.drawio` | 四端功能结构图 |
| `docs/图2.1_图2.3_数据库ER图.drawio` | 16 表 ER 图（由 `dataset/gen_er.py` 生成） |
| `docs/图3.1_系统总体架构图.drawio/.png` | 系统总体架构图 |
| `docs/图3.2_系统部署图.drawio/.png` | 系统部署图 |
| `docs/图3.3_交接签收时序图.drawio/.png` | 交接签收时序图 |
| `sql/README.md` | 数据库设计说明、十个设计决定、索引依据、数据量评估 |

## 已知局限

- **数据是仿真的**：真实宠物运输数据无法获取，轨迹以公开数据集为骨架，环境序列与异常片段由生成器补出。
  仿真数据不含真实路网限速与真实司机行为，由它得到的结论只在相同参数的仿真场景下成立。
- **微信推送处于模拟模式**：`pet.wechat.mock=true` 时只写站内消息，不真实推送。
  真实推送还需要在微信后台配置出口 IP 白名单。
- **论文正文尚未按最终实现重写**：现有正文停留在早期版本，第 4 章需换成 `eta_backtest` 的四模型误差与权重实验，
  第 5 章需换成真实测试记录，并补「局限性」章节。
- **结题答辩 PPT 未做**。

## 备份

本地全量备份（源码 + 小程序 + 文档 + PPT + 数据库 dump + sha256 清单）见 `D:\pet-backup-20261219\`。
