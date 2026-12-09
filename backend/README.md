# 宠物运输全程监控系统 · 后端

Spring Boot 3.2.5 + MyBatis-Plus + MySQL 8.0，JDK 17。
表结构以 `sql/01_schema.sql` 为准，后端**不自动建表**（`ddl-auto` 关掉、也不跑 Flyway），
避免改实体类时把线上表结构偷偷改掉。

## 一、工程结构

```
pet-monitor/
├── pom.xml                 父工程，统一依赖版本
├── pet-algorithm/          停留点识别 + ETA 预测（纯 Java，不依赖 Spring）
│   └── src/test/java       单测，可脱离 Web 单独跑：mvn -pl pet-algorithm test
└── pet-server/             REST 接口层
    ├── common/             统一响应体 R、业务异常、全局异常处理
    ├── config/             JWT/微信配置、CORS、Jackson 时间格式、MyBatis 分页
    ├── auth/               JWT 签发校验、拦截器、登录/绑定/演示切身份
    ├── controller/         运单、告警、宠物、承运、签收、消息、首页、管理、地址
    ├── service/            业务编排（权限收口在这一层）
    ├── job/                定时任务：遥测仿真、告警扫描、停留点、ETA 落表
    ├── mapper/ + resources/mapper/*.xml   SQL 都写在 XML 里，便于论文里贴
    └── domain/             entity / dto（平铺查询结果）/ vo（前端结构）
```

**为什么 `pet-algorithm` 单独一个 module**：算法要能被单独编译、单独跑单测、单独做离线实验
（论文第 4 章的 MAE 数据就是同一套代码跑出来的）。它一行 Spring 依赖都没有，
将来换 Web 框架或改成跑批脚本，这一层不用动。

## 二、启动

本机数据库：MySQL 8.0.46，**端口 3308**，库名 `pet_transport`，账号 `root`（密码见本机 `application-local.yml`，不入库），
数据目录 `C:\ProgramData\MySQL\MySQL Server 8.0\Data`。**16 张表 + 4 个只读视图**
（v1.1 精简：删角色字典，员工档案/签收/订阅额度并入主表；v1.2 表不动，把重复的多表 join 收进
`v_waybill_list` / `v_alarm_detail` / `v_eta_compare` / `v_admin_overview`），
建表脚本见 `sql/01_schema.sql`，已有库只补视图用 `sql/04_views.sql`。

> 早期验证用的 MySQL 8.4（`MySQL84` 服务、端口 3306、数据目录
> `D:/dev/mysql-8.4.13-winx64/data`）里的同名库已整体迁到 3308，两边数据可对照，
> 但**以后一律以 3308 为准**，不要再往 3306 写。

3308 这个实例是独立安装的，以 Windows 服务 `MySQL80` 运行（启动类型自动，Navicat 也连的它）。
需要手动重启时，管理员窗口执行：

```powershell
net stop  MySQL80
net start MySQL80
```

```bash
# 1. 建库 + 灌演示数据（注意 utf8mb4，否则中文报 Data too long）
#    01_schema.sql 只「库不存在就建」，表逐张 DROP 重建，不会删库；
#    02_seed.sql 会 TRUNCATE 各表再灌种子，等于把演示现场重置一遍。
mysql -h127.0.0.1 -P3308 -uroot -p --default-character-set=utf8mb4 < sql/01_schema.sql
mysql -h127.0.0.1 -P3308 -uroot -p --default-character-set=utf8mb4 < sql/02_seed.sql

# 2. 编译 + 跑算法单测
mvn test

# 3. 启动（默认连 127.0.0.1:3308/pet_transport）
java -jar pet-server/target/pet-monitor-server.jar

# 换库连接：用环境变量，不用改代码
DB_HOST=127.0.0.1 DB_PORT=3308 DB_NAME=pet_transport DB_USER=root DB_PASSWORD=<你的库密码> \
JWT_SECRET=<至少 32 字节的随机串> \
  java -jar pet-server/target/pet-monitor-server.jar
```

服务地址 `http://localhost:8080/api/v1`。

## 三、接口清单

已实现（路径与前端 mock 完全一致，切 `ENV` 即可对接）：

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/auth/wxlogin` | 微信登录：code → openid，未注册自动注册为客户端 |
| POST | `/auth/login` | 账号密码登录（Web 端 / 答辩备用） |
| POST | `/auth/bind` | 员工认领工号：工号 + 绑定码 |
| POST | `/auth/demo` | 演示用切身份（单个微信演示四端） |
| GET | `/auth/me` | 当前登录用户 + 角色统计位 |
| POST | `/auth/logout` | 无状态登出（客户端丢 token） |
| GET | `/waybill/list` | 运单列表 `{list,total,page,hasMore}`，分页 + 关键字 + 角色隔离；`status=IN_TRANSIT` 含待签收 |
| GET | `/waybill/detail` | 运单详情：车辆、服务、轨迹、时间线、当前环境 |
| POST | `/waybill/create` | 下单：宠物归属校验、服务端重算运费、按天取运单号、写 CREATE 事件 |
| POST | `/waybill/cancel` | 取消（仅 `PENDING_PICKUP`）：状态机校验 + 写 CANCEL 事件 |
| POST | `/sign/submit` | 交接签收：四项健康检查落库、运单转 `DELIVERED`、生成回执号。**仅货主本人**，司机/客服/管理员一律 403（`IN_TRANSIT` / `ARRIVED` 都可签，见 3.4） |
| GET | `/alarm/list` | 告警列表 `{list,total,unhandled}`，未处理 → 严重程度 → 时间倒序 |
| GET | `/alarm/detail` | 告警详情 + 曲线片段 envSnippet |
| POST | `/alarm/handle` | 工单处理：仅客服/管理员，条件更新防并发覆盖 |
| GET | `/env/series` | 环境曲线，阈值从 `sys_config` 读 |
| GET | `/eta/compare` | 三模型 + 加权融合 ETA |
| GET | `/pet/list`、`/pet/detail` | 宠物档案查询（客户端只看自己的） |
| POST | `/pet/save`、`/pet/delete` | 档案新增/修改；删除是逻辑删除且拦进行中运单 |
| GET | `/carrier/tasks` | 司机任务：待接单/进行中 + 今日完成、收入、处理告警数 |
| POST | `/carrier/pickup` | 接单：待揽收 → 运输中，带状态条件更新 |
| POST | `/carrier/location` | 位置上报：Haversine 累加里程、回写进度，拦截 GPS 漂移点（已到站则拒收） |
| POST | `/carrier/handover` | 到站交付：司机确认已送到，写 `handover_time` + `DELIVER` 事件，状态仍是 `ARRIVED`（≠ 客户签收） |
| POST | `/carrier/heartbeat` | 在线心跳：前台每 60 秒一次，累计当日在线秒数（只认 ≤5 分钟的间隔，跨天归零） |
| GET | `/message/list`、`POST /message/read` | 站内消息 + 未读数，支持单条/全部已读 |
| GET | `/home/overview`、`/driver/home`、`/cs/home` | 三个端首页聚合（真查库，能算的都算） |
| GET | `/admin/dashboard` | 看板：真实计数 + 近 7 日趋势 + 承运排名 + 角色分布 |
| GET | `/admin/users`、`POST /admin/user/toggle`、`GET /admin/staff` | 账号管理与员工绑定状态 |
| POST/PUT | `/admin/user` | 新增 / 编辑账号（登录名、手机号、角色、密码全套校验，见 3.2） |
| POST/PUT | `/admin/staff` | 录入 / 编辑员工档案，绑定码留空自动生成 6 位数字 |
| GET | `/waybill/route` | 规划路径：途经点序列 + 累计里程，地图页画「该走的线」 |
| GET | `/admin/waybill/pending` | 待派单池：`scope=UNASSIGNED`（默认）/`ASSIGNED`（已派单待接单） |
| GET | `/admin/drivers` | 派单可选司机：在岗司机 + 各自在途/待接单数 |
| POST | `/admin/waybill/assign` | 派单 / 改派 / 收回（`driverId` 传 null 即收回），写 ASSIGN/REASSIGN/UNASSIGN 事件 |
| GET | `/carrier/pool` | 抢单池：`driver_id IS NULL` 的待揽收运单 |
| POST | `/carrier/grab` | 司机认领抢单池运单，`where driver_id IS NULL` 兜住并发 |
| POST | `/alarm/scan` | 立即执行一次全量巡检（管理员/客服），演示与排障用 |
| GET | `/user/profile` | 「我的」页资料 + 按角色切换的三项统计（`stats` + `statLabels`） |
| GET/POST | `/message/subscribe` | 订阅额度台账：POST 记一次授权（额度 +n，上限 10），GET 查剩余额度 |
| GET | `/address/list`、`POST /address/save\|delete\|default` | 地址簿；默认地址全局唯一，删默认后自动补位 |
### 3.1 规划路径（`waybill_route`）

「该走哪」和「走过哪」是两回事：`track_point` 是轨迹，每 3 分钟一条、只增不改；
`waybill_route` 是派单时定下来的途经点序列，可被重新规划覆盖。

```
GET /waybill/route?id=1
{ waybillId:1, totalKm:114.36, points:[
  {seq:1, name:"北京", lng:116.4074, lat:39.9042, cumulativeKm:0,     plannedAt:"2026-11-29 20:48"},
  {seq:2, name:"廊坊", lng:116.6835, lat:39.5378, cumulativeKm:47.09, plannedAt:"2026-11-29 22:02"},
  {seq:3, name:"天津", lng:117.2009, lat:39.0842, cumulativeKm:114.36,plannedAt:"2026-11-29 23:47"}]}
```

生成规则（`RouteService`）：起点城市 + 预置干线走廊的途经城市 + 终点城市，
逐段 Haversine 算 `leg_km`，累加成 `cumulative_km`；`planned_at` 按「发车 → 承诺送达」
线性分摊。没有预置走廊的线路退化成两点直线 —— 这是当前方案的局限，
真部署应换成路网图或第三方路径规划 API。

走廊目前只覆盖 6 条：北京↔天津（廊坊）、北京↔石家庄（保定）、上海↔杭州（嘉兴）、
广州↔深圳（东莞）、上海↔苏州（昆山）、北京→济南（廊坊、德州）。
加线路只需往 `RouteService.CORRIDOR` 里补一行，不用改表结构。

小程序地图页（`pages/track`）已经把它画出来了，三层信息叠在一张图上：

```
蓝色宽带  规划路径（waybill_route 途经点折线，width 12 / 20% 透明）
绿色细线  已行驶段（track_point 只画到 currentIndex，带箭头）
红/蓝/绿圈 当前位置 / 起点 / 终点
底部卡片  途经点 chip 条：北京 0 → 廊坊 47.1 → 天津 114.4，右侧标「规划 114.36 km」
```

一点取舍：轨迹点是「沿规划折线等距插值」出来的，两条线几乎重合，
所以规划线用了更宽、半透明的底图样式，否则会被绿线整条盖住看不出来。
另外「已行驶只画到当前点」是刻意的 —— 剩下的路用蓝线显示，
司机端/客户端都能一眼看出「还有多少没走」，而不是一张画满全程的线。

演示单：`PT202611300001`（北京 → 天津，路径 114.36 km，途经廊坊，司机王强），
用它看蓝绿分离最直观 —— 原有的两张在途单都跑到 100% 了，蓝线会被绿线整条盖住。
这张单每 30 秒追加一个采样点、推进约 3.4 km，跑满全程约 100 分钟；
想看得快就把 `SCHEDULER_TELEMETRY_MS` 调小重启。

### 3.2 管理端录入（账号 / 员工）

账号与员工是两条不同的路径，混在一起会把「没有登录名的微信用户」和
「还没认领的司机」搅成一锅：

| 场景 | 接口 | 写入 |
|---|---|---|
| 建一个能密码登录的账号 | `POST /admin/user` | `sys_user`（`password` 用 DelegatingPasswordEncoder 加密） |
| 改资料 / 停用 / 重置密码 | `PUT /admin/user` | `sys_user`，`password` 留空即不改 |
| 司机入职（发工号 + 绑定码） | `POST /admin/staff` | 在 `sys_user` 建一行 `status='UNBOUND'`，**不能登录、不进账号列表** |
| 员工用微信认领工号 | `POST /auth/bind` | 首次认领时按档案自动建 `sys_user` 并回填 `staff.user_id` |
| 改员工姓名 / 部门 / 换绑定码 | `PUT /admin/staff` | 同一行 `sys_user`，已绑定员工不允许改角色 |

服务端校验（前端拦不住的那一层）：

```
登录名    4-20 位字母数字下划线，全局唯一；员工必须有，微信用户可空
手机号    1[3-9]\d{9}
密码      6-20 位；新增必填，编辑留空不改
角色      OWNER / DRIVER / CS / ADMIN
工号      3-20 位字母数字短横线，全局唯一；录入后统一转大写
绑定码    6 位数字，留空自动生成并查重
自锁保护  不能停用自己、不能改自己的角色、不能动内置 admin 的角色、
          不能让系统失去最后一个可用管理员
绑定保护  已绑定的工号不能被第二个微信抢走
```

已补齐（小程序端）：

管理员端 `pages/admin/users` 现在自带「新增账号 / 录入员工」表单，底部弹出，
按角色显隐字段（客户端不显密码、司机多车牌与车队、员工档案不建账号只发绑定码）。
两个容易踩的点已经处理：

- **列表里的手机号是打码的**，编辑时回填不了原值，所以接口把手机号定义成三态：
  不传 = 不改、传空串 = 清空、传值 = 校验后写入；
- **MyBatis-Plus `updateById` 默认跳过 null 字段**，「清空车牌 / 清空部门」这类操作
  会静默失效，因此账号与员工保存后都会对「表单真的会提交的字段」补一次显式
  `set`，而 `title` / `rating` 这类表单不管的字段仍交给 `updateById` 跳过，避免被顺手清空。

待补：

1. 微信订阅消息：两个模板都已接上（告警 / 订单状态），告警推送已真机验证通过；
   订单状态推送还差**当前出口 IP 的白名单**（换了网络就要重加，见 5.1）。
2. 派单链路的接口已补齐（见 3.3），小程序端入口是
   管理端「派单中心」与司机端「抢单池」两个页面。
3. 论文第 4 章的误差数据仍要用真实 3 分钟采样周期的数据集重跑，加速演示的 tick 不能当结果。

### 3.3 派单：派单 / 改派 / 收回 / 抢单

下单只写 `waybill`，不写 `driver_id` —— 谁拉这趟货是运营的决定，不是下单人的决定。
所以新单一律落在「待派单池」，两条路把它捞出去：

```
管理员指派    GET  /admin/waybill/pending?scope=UNASSIGNED   → 待派单池
              GET  /admin/drivers                            → 可选司机（带在途/待接单数）
              POST /admin/waybill/assign {waybillId, driverId}
                   driverId=2   派单（原无司机时）
                   driverId=7   改派（原来是别人）
                   driverId=null 收回派单 → 退回公共池

司机自取      GET  /carrier/pool   → 抢单池（driver_id IS NULL 的待揽收单）
              POST /carrier/grab {waybillNo}
              认领成功仍是「待接单」，再点一次 /carrier/pickup 才转「运输中」
```

三个设计取舍：

- **三动作一个接口**：`driverId` 为空就是「收回」，前端只需要一个司机选择弹层，
  不用维护三套入参和三个按钮回调。
- **抢单靠条件更新兜并发**：`UPDATE ... WHERE driver_id IS NULL`，两个司机同时点，
  只有一个能把行改掉，第二个收到「手慢了，这单刚被其他司机领走」，不需要分布式锁。
- **认领 ≠ 出发**：认领只把单挂到自己名下，司机看过地址和里程再决定走不走，
  避免抢一堆跑不了的货把运力占死。

派单只允许在 `PENDING_PICKUP` 阶段做：运输中改派会让已上报的轨迹算到新司机头上，
`distance_done` / `progress` / `OFF_ROUTE` 的口径全乱，所以直接拦掉。
每一步都写 `waybill_event`（`ASSIGN` / `REASSIGN` / `UNASSIGN` / `ACCEPT`），
详情页时间线能完整回放「谁派的、谁改的、谁收回的」。

事件写入统一收在 `WaybillEventWriter`：原来 `WaybillService`、`CarrierService`
各写了一份 `sort_no` 计算逻辑，派单要用第三次，索性收成一个组件，
免得两处口径跑偏导致时间线错序。

### 3.4 到站、交付与签收：多了个 `ARRIVED`（已到站）

原来只有四个状态，`progress=100%` 的单仍然挂在 `IN_TRANSIT`，一直要等客户签收才会变，
库里就会出现「运输中 100%」这种自相矛盾的记录，客户端、ETA、看板全跟着别扭。
现在补了第五个状态：

```
PENDING_PICKUP ──接单──> IN_TRANSIT ──跑满里程──> ARRIVED ──客户本人签收──> DELIVERED
                             └──────────────── 直接签收 ────────────────┘
                                          ARRIVED ──司机点「确认到站交付」──> ARRIVED（写 handover_time）
```

**交付 ≠ 签收**（这里返工过一次）：司机把宠物送到站点，做的是「交付」——
他既不是收货方，也不该替客户签字，自己给自己签收既没有责任转移的意义，
还会让客户失去确认权。所以拆成两个动作、两个主体：

| 动作 | 谁做 | 接口 | 落库 |
|---|---|---|---|
| 确认到站交付 | 承运司机本人 | `POST /carrier/handover` | `waybill.handover_time` + `DELIVER 司机已到站交付` 事件，状态仍是 `ARRIVED` |
| 交接签收 | 货主本人（仅此一人） | `POST /sign/submit` | 签收字段写回 `waybill`（1:1 已并表）+ `SIGN 已签收` 事件，状态转 `DELIVERED` |

前端不再按状态自己猜按钮：`/waybill/detail` 直接返回 `canHandover` / `canSign`，
按当前登录角色算好。之前前端写的是「状态是 IN_TRANSIT/ARRIVED 就显示签收」，
结果司机端也弹出了「到站签收」，这次一并改掉。

- **状态文案**：`ARRIVED` 从「待签收」改成「已到站」，两端都不会误读；
  司机任务卡片按 `handover_time` 显示「待交付」/「已交付 · 待客户签收」。
- **谁能转**：`TelemetryService.persist()` 在写入最后一个轨迹点（`mileage >= distance_total`）
  的同一刻把状态改成 `ARRIVED`，不是等到下一轮。转换用带状态条件的 update
  （`WHERE status='IN_TRANSIT'`），重复触发只有一次能改到行，不会出现两条「车辆到站」。
- **老数据怎么收敛**：功能上线前就已经跑满 100% 的单走的是「静止重复点」分支、
  根本不经过 `persist()`，所以在那个分支里也补了一次转换。实测三张存量单在服务启动后
  第一轮就全部转成了 `ARRIVED`。
- **到站之后还上报吗**：还上报。车停着但终端没关，温湿度与带漂移的静止坐标仍是
  停留点识别（DBSCAN）、环境曲线的输入，所以 `tick()` 扫的是 `IN_TRANSIT ∪ ARRIVED`。
  但**告警扫描只扫 `IN_TRANSIT`**：对着一个停好的车跑「静止 / 偏航 / 超时」只会产假告警，
  到站后的责任转移给司机现场交接。
- **签收放宽到两个状态**：`IN_TRANSIT` 和 `ARRIVED` 都能签收。车还在路上但客户已经到站点自提、
  或者系统还没跑满里程，不该把人挡在门外；待揽收 / 已取消 / 已完成仍然拒绝。
- **谁能签**：只有货主本人。司机 403「司机负责确认到站交付」，客服与管理员同样 403。
  签收是「客户确认货已完好收到」的唯一凭证，让平台侧代签会把责任主体从客户滑成平台自证，
  理赔时站不住脚；客服处理交付异常走的是告警处理与取消单，不是替客户签字。
  这里连着修过三个坑：一是原先只写了 `if DRIVER / if OWNER` 两条，客服与管理员落进
  「谁都不是」的缝里反而**能签任意运单**（实测客服令牌签单成功才发现）；二是司机能签自己的单，
  等于自己给自己签字；三是修完第一个坑后把客服当成了「到站工作人员」放行，
  等于换个人替客户签字，同一类错误换了个入口，现已收回。
- **到站后不能再上报位置**：`/carrier/location` 明确回 400「运单已到站，等待交接签收」，
  免得 GPS 漂移点把 `distance_done` 和进度条弄回去。
- **在途统计口径**：看板、司机下拉的「在途 N 单」、客户端「运输中」计数、
  列表「运输中」页签，全部把 `ARRIVED` 算进来 —— 到站没签收的单，对各方来说仍然在路上。

到站时间没有单独加字段，就是 `waybill_event` 里那条 `ARRIVE` 事件的 `event_time`，
时间线里直接能看到，为一个时间点再加一列不划算。

## 四、定时任务

四组任务全部 `@Scheduled` 驱动，开关与周期都走配置（`pet.scheduler.*`），
演示时把 `SCHEDULER_TELEMETRY_MS` 调小即可看到轨迹动起来，不用改代码：

```bash
SCHEDULER_TELEMETRY_MS=15000 SCHEDULER_STOP_MS=30000 SCHEDULER_ETA_MS=20000 \
  java -jar pet-server/target/pet-monitor-server.jar
```

| 任务 | 默认周期 | 做什么 | 为什么这个频率 |
|---|---|---|---|
| `TelemetryJob` | 3 分钟 | 仿真终端上报：轨迹推进 + 环境采样，**接着立刻跑告警扫描** | 采样周期定 3 分钟，告警看「刚入库这条」，拆成两个任务会晚一个周期 |
| `StopPointJob` | 10 分钟 | DBSCAN 聚类最近 4 小时轨迹，簇写成 `stop_point` | 聚类要扫全窗口，跟 3 分钟采样同频纯属浪费 |
| `EtaJob` | 3 分钟 | 三模型 + 融合落 `eta_prediction`，并回填已签收单的 MAE | 预测序列要和采样对齐，误差回填必须有历史行才能算 |

**遥测仿真**（`TelemetryService`）替的是「MQTT 上报 → 入库」的接入层：
没有真实温控箱，就按「目标温度 + 均值回归 + 噪声」生成曲线，目标温度由运单 ID 轮转
（一单持续超标 29℃、一单擦预警线 26.8℃、一单常温 24℃），保证库里三种情形都有对照。
轨迹优先**沿 `waybill_route` 规划路径插值**（按 `distance_done / distance_total` 的比例在折线上取点），
没有规划路径才退回「朝终点的大圆方位角」推进；里程用 Haversine 逐段累加回写 `distance_done`。
到站后吸附到路径终点再叠加几米 GPS 漂移 —— 早期用直线跑完的老单，终点坐标会落在直线末端，
不吸附就会被 OFF_ROUTE 判成「一直偏离」。接真设备时只换这一个类，下游算法全不用动。

**告警扫描**（`AlarmScanService`）读 `alarm_rule` 的阈值与持续窗口，触发时把规则表达式与阈值
快照进 `alarm_record`，并给货主写一条 `ALARM` 站内消息。同类告警有冷却期（`alarm.cooldown_min`，默认 30 分钟），
否则 3 分钟一采会让一次超温刷出上百条工单。

六条规则全在扫：`TEMP_HIGH` / `TEMP_WARN` / `SHOCK` / `STILL` / `OFF_ROUTE` / `TIMEOUT`。
`OFF_ROUTE` 的口径是「窗口内 ≥80% 的轨迹点距规划折线超过 `alarm.off_route_km`（默认 1 公里），
且最新点仍然偏离」：只看最新点会被隧道里的 GPS 漂移骗，只看占比又会在车已绕回后继续报。
没有规划路径的运单直接跳过 —— 宁可不报，也不拿直线当基线制造误报。

想立刻看某条规则会不会触发，用 `POST /alarm/scan` 手动跑一轮，不用等下一个周期。

## 五、订阅消息推送（微信）

链路已经打到「只差凭据」：`WxApiClient`（code2session / access_token 缓存 / subscribe-send）
→ `WxSubscribeService`（额度台账判定 + 模板组装 + errcode 处置）→ 告警扫描触发时异步推送。

### 5.1 三样凭据

| 凭据 | 从哪来 | 配在哪 |
|---|---|---|
| AppID | 已填 `wx966b572b340acba7` | `pet.wechat.app-id`（不敏感，可进仓库） |
| AppSecret | 小程序后台 → 开发管理 → 开发设置 → 重置 AppSecret | 环境变量 `WECHAT_SECRET`，**不要写进 yml** |
| 模板 ID | 功能 → 订阅消息 → 我的模板 → 选模板后复制 43 位 ID | 已填在 `pet.wechat.template.alarm`（`WECHAT_TMPL_ALARM` 可覆盖） |

**IP 白名单必须配，不配连登录都过不去。** 实测：白名单为空时 `cgi-bin/token` 能正常返回，
但 `sns/jscode2session` 直接回

```
40164 invalid ip 175.2.160.117 ipv6 ::ffff:175.2.160.117, not in whitelist
```

也就是说小程序端 `wx.login` 换 openid 这一步就失败了，跟推送无关。去「开发管理 → 开发设置 →
IP 白名单」把后端**出口公网 IP** 加进去（最多 100 个，可加网段）。查当前出口 IP：

```bash
curl -s https://api.ipify.org
```

用手机热点上网时出口 IP 每次拨号可能不同，**演示前先查一次再加**，这是最容易临场翻车的地方。

本次就踩了一次：早上加的 `183.x.x.x` 到晚上已经变成 `223.153.208.145`，
沿用旧白名单的结果是登录与推送齐刷刷回 `40164`，日志里会直接把当前出口 IP 打出来：

```
WARN  订单状态订阅消息推送异常 waybillId=13：获取 access_token 失败(err 40164):
      invalid ip 223.153.208.145 ... not in whitelist（当前服务器出口 IP 不在小程序后台的 IP 白名单里）
```

### 5.2 启动参数

```bash
# 模板 ID 已写进 yml，运行时只需要补 AppSecret
WECHAT_MOCK=false \
WECHAT_SECRET=<AppSecret> \
WECHAT_MP_STATE=developer \
  java -jar pet-server/target/pet-monitor-server.jar
```

`WECHAT_MOCK=false` 是必须的：mock 模式产出的 openid 是 `oMock_xxx`，微信侧根本不存在，
推过去只会 `40003`。只配 secret 忘了关 mock 时，启动日志会打一条 warn 提醒。

`WECHAT_MP_STATE` 要和真机上装的版本一致：开发者工具 `developer`、体验版 `trial`、正式版 `formal`。
填错的典型表现是**接口返回 errcode=0 但手机收不到**，这是联调最费时间的一个坑。

### 5.3 模板字段怎么对上

已申请的「温湿度告警待处理通知」字段是固定的五个（`wxaapi/newtmpl/gettemplate` 可直接查）：

| 字段名 | 模板里的含义 | 代码填什么 |
|---|---|---|
| `thing1` | 告警类型 | 规则映射：温度过高 / 温度预警 / 剧烈颠簸 / 长时间静止 / 预计超时 |
| `thing2` | 告警温区 | 温度类填「宠物舱 15~26℃」，其他填「全舱」 |
| `character_string3` | 告警温湿度 | 规则的实际值，如 `30.0℃`、`4.1g` |
| `thing5` | 告警来源 | `运单 PT202610250002` |
| `thing4` | 温馨提示 | 按规则给的处理建议，如「请检查温控设备并联系司机」 |

字段名放在 yml 里，换模板只改这张表：

```yaml
alarm-fields:
  type: thing1                 # 告警类型
  zone: thing2                 # 告警温区
  value: character_string3     # 告警温湿度
  source: thing5               # 告警来源
  hint: thing4                 # 温馨提示
```

模板里没有的 key 不能多发，对不上会回 `47003 argument invalid`；
`thing` 上限 20 字、`character_string` 上限 32 字，代码按类型截断（超长同样是 47003）。

另一个模板「订单状态通知」（`thing2` 状态 / `character_string1` 订单号 / `thing10` 取件地址 /
`thing6` 配送人 / `phone_number7` 电话）已接入，**推给货主**，触发点六处：

| 触发 | 状态文案 | 代码位置 |
|---|---|---|
| 管理员派单 | 已派单，等待司机接单 | `AdminService.assign` |
| 管理员改派 | 已改派司机，等待接单 | 同上（`REASSIGN` 分支） |
| 司机抢单认领 | 司机已认领，等待出发 | `CarrierService.grab` |
| 司机接单发车 | 运输中，司机已发车 | `CarrierService.pickup` |
| 车辆到站 | 已到站，等待交付 | `TelemetryService.markArrived` |
| 交接签收 | 已签收，运输完成 | `SignService.submit` |

收回派单不推（那一刻还没有司机，推「状态变更」只会让货主困惑）。

```yaml
eta-fields:
  status: thing2                # 订单状态
  orderNo: character_string1    # 订单编号
  from: thing10                 # 取件地址
  driver: thing6                # 配送人
  phone: phone_number7          # 联系电话
```

两个易踩的点：

- **派单时还没有司机**，`thing6` / `phone_number7` 直接不传。`thing` 收到空串会 `47003`，
  而缺字段微信只是显示空白 —— 所以 `orderData()` 用 `putIfPresent`，只传有值的字段。
- `phone_number` 只接受数字和 `+-`，库里手机号可能是空的或打码的，`phoneDigits()` 统一洗一遍，
  洗不出来就整段不传。

两类模板共用同一个发送骨架 `send()`：额度台账、伪 openid 拦截、43101 置 banned、errcode 提示
只写一份。复制两份的后果是「告警扣了额度、订单状态没扣」，账迟早对不上。

### 5.4 小程序端必须做的两件事

```js
// 1) 只能由用户点击触发，不能自动调用
wx.requestSubscribeMessage({
  tmplIds: ['<告警模板 ID>'],
  success(res) {
    if (res['<告警模板 ID>'] === 'accept') {
      // 2) 把这次授权记到后端台账，否则后端不知道还能不能推
      request.post('/message/subscribe', {
        tmplKey: 'alarm', tmplId: '<告警模板 ID>', count: 1
      })
    }
  }
})
```

`count` 服务端夹到 1..10；`userId` 一律取登录态，传了也忽略（防刷别人额度）。

第二个模板走同一条路，只是 `tmplKey` 换成 `eta`、入口换成运单详情页：

- 运单详情页（仅货主可见）有一张绿色「微信状态提醒」卡片，点「接收提醒」→
  `subscribe.request(['eta'])` → 授权成功后自动上报 `/message/subscribe {tmplKey:'eta'}`
- 卡片上显示的剩余额度取自**服务端台账**（`GET /message/subscribe`），不是本地存储：
  微信授权只存在客户端，换手机、清缓存都会对不上，算账一律以后端为准
- 一次授权只够推一条，额度用完卡片变成「再加一条」

**演示身份与真实微信身份的冲突**（这次调整过，答辩可能会被问）：

`sys_user.openid` 一个字段同时被两件事用着 ——「演示登录时定位到哪个账号」和
「真机授权后消息推到哪个微信」。原来演示货主是靠 `openid = 'oDemo_OWNER'` 找到的，
而真实 openid 又必须挂在同一个账号上才能收到推送，两者互相覆盖：
一挂真 openid，演示登录就查不到人，`registerOwner()` 顺手开了个空账号，名下 6 张运单全消失。

现在的规矩：

- **演示登录按账号取**：`/auth/demo` 的货主分支查 `account = 'owner'`，不再碰 openid；
  司机/客服/管理员分支本来就按工号找，且在 openid 为空或 `oDemo_` 前缀时才写入演示 openid，
  真实 openid 不会被覆盖
- **真实 openid 只服务推送**：真机微信登录时 `openid` 命中演示货主，直接以「林小满」身份进小程序，
  名下运单、告警、订单状态通知全都对得上
- **所以真机「微信一键登录」只会进客户端**：一个微信一个身份，货主已经占住了这个 openid。
  此时点「我是员工 → 去绑定」会被拦（`当前微信已绑定为「客户端」`），这是设计如此，不是 bug。
  验收司机/客服/管理员有两条路：
  1. **登录页「演示模式」切角色**（`utils/config.js` 的 `SHOW_DEMO`，dev/mock 放开、prod 关闭）——
     走 `/auth/demo`，打的是真实后端，选「司机端」即进王强账号，能看到 1 张待交付单
     （PT202611300002）+ 1 张在途单，正好演示「到站交付」与位置上报；
  2. **换一个没用过的微信**（别人的手机真机预览），走「我是员工」绑 `DRV-0232 / 232232`，
     这条是真实绑定链路，答辩要演示「后台录入工号 → 微信认领」就用它
- 微信自动注册产生的空壳账号（如「微信用户_7XQ」）在合并 openid 后应删除，
  否则账号管理里会多一个没有任何业务的货主

### 5.5 失败怎么处置（代码里已实现）

| errcode | 含义 | 处理 |
|---|---|---|
| 0 | 成功 | `quota - 1`，写 `last_push_at` |
| 43101 | 用户拒收 / 未授权 | `banned = true`，后续不再推 |
| 40003 | openid 无效 | 登录走了 mock，切 `WECHAT_MOCK=false` |
| 47003 | 字段名不合法 | 核对 `alarm-fields` 与模板 |
| 40037 | 模板 ID 无效 | 模板不属于该小程序 |
| 40164 | IP 不在白名单 | 后台加服务器出口 IP |
| 40001 / 42001 | token 提前失效 | 自动强制刷新并重试一次 |

额度为 0 时**不调微信接口**，直接用站内消息兜底 —— 避免每轮告警都白撞一次 43101。
推送在独立线程池里异步执行，并挂在事务提交之后：既不会因为 5 秒超时拖慢告警扫描，
也不会出现「事务回滚了但消息已经发出去」。

## 六、前端怎么接

改 `D:/微信开发者工具/utils/config.js`：

```js
const ENV = 'dev'          // mock → dev，BASE_URL 自动变成 http://<DEV_HOST>:8080/api/v1
const DEV_HOST = '10.26.55.127'  // 电脑的局域网 IP；只在本机调试可改回 127.0.0.1
```

`utils/request.js` 已经把 `Authorization: Bearer <token>` 带上，无需再改。
注意小程序开发者工具里要勾选「不校验合法域名」，否则 localhost 会被拦。
服务端监听 `0.0.0.0:8080`，所以真机预览时直接把 `DEV_HOST` 写成本机 Wi-Fi 地址即可，
手机与电脑需在同一网段；换 Wi-Fi 后这个值要跟着改（也可用 `ipconfig` 现查）。
若真机仍连不上，先在 Windows 防火墙放行 8080 入站。

## 七、几个关键设计

1. **JWT 无状态登录**：单机毕设不引 Redis/Session，token 自带身份，服务重启不掉线；
   密钥走 `JWT_SECRET` 环境变量，不写死在代码里。
2. **统一响应体 `{code,message,data}`**：HTTP 状态保持 200，401/403 放在 `code` 里。
   小程序 `wx.request` 只分 success/fail，把语义塞进 body 反而更好处理；
   代价是不符合严格 REST，答辩被问到就讲这个取舍。
3. **密码带编码前缀**：库里存 `{noop}123456`，用 `DelegatingPasswordEncoder` 解析；
   将来换 `{bcrypt}` 只改数据不改代码，也不用为了一个密码校验引入整套 Spring Security。
4. **阈值读库不写死**：`/env/series` 的阈值实时查 `sys_config`，
   管理员改温度上限不用重启服务；而告警记录里存的是触发当时的阈值快照，改参数不污染历史。
5. **权限收口在 service 层**：`OWNER` 只能看自己的单、`DRIVER` 只能看派给自己的单。
   后续加角色只改一处 switch，不用动 SQL。
6. **SQL 写在 XML**：工单池的 `FIELD(level,'CRITICAL','WARNING','INFO')` 排序、
   轨迹累计里程、最新采样子查询这类语句写在注解里可读性太差，也不方便贴进论文。
7. **到站后限流而不是直接停机**：`telemetry.arrived_extra_points`（默认 30）控制到站后还能写几个静止点。
   车停着但终端不关机，真实世界每分钟都上报；演示环境把周期压到十几秒，一晚上能写十几万行。
   限流放在 `tick()` 里一次判断、同时管住轨迹点与环境采样，配置每轮现读，
   调大不用重启（`sys_config` 就这一处好处）。

8. **定位降级有明确口径（v1.1）**：司机端拿不到 GPS 时会退化成固定坐标保演示，
   这种点一律标 `source='MOCK'`，服务端对它的处置是「照常入库留痕，但不计里程、不推进度」，
   并且 DBSCAN 停留点、OFF_ROUTE 偏离、STILL 静止、TIMEOUT 超时与 ETA 均速**全部排除 MOCK 点**。
   详情接口回 `positionDegraded / positionTime / degradedSince`，地图只画真实点，
   页面上挂黄色提示条说明「定位不可用，停在最后一次有效位置；温湿度监控不受影响」。
   为什么不做成「直接拒收」：拒收会让演示在无定位的模拟器上直接断掉，
   而留痕可以事后回答「这段时间到底是司机没开定位，还是车真的没动」。

## 八、验收记录（本地实测）

```
POST /auth/login {"account":"driver","password":"123456","role":"DRIVER"}
→ 200  role=DRIVER  user=王强(D2001)  京A·8F236  stats={totalTask:2, running:2, todayDone:0}

GET /waybill/list （司机 token）
→ 2 条：PT202610260001 运输中 66% env.temp=30.0 / PT202610250002 运输中 79% env.temp=26.9

GET /waybill/detail?id=PT202610260001
→ 车辆 王强 京A·8F236，路线 9 点（只含已走过的段），时间线 4 节，服务 3 项，里程 90610/136980

GET /alarm/list
→ 2001 CRITICAL 30.0℃ 未处理 / 2002 WARNING 4.6g / 2003 WARNING 27.1℃ / 2006 TIMEOUT / 2005 已处理

GET /env/series?waybillNo=PT202610260001
→ 10 点，末点 30.0℃，阈值 {tempMin:10,tempMax:28,humidityMax:75,shockMax:3.0,oxygenMin:19.5}

GET /eta/compare?waybillNo=PT202610260001
→ 线性 37.5min / 历史 60.6min / 卡尔曼 44.4min → 融合 47.9min

无 token 访问 → {"code":401,"message":"未登录，请先微信授权登录"}
新微信登录 → 自动注册 id=12「微信用户」；同一 code 再登录仍是 id=12
越权访问他人运单 → {"code":403,"message":"无权查看该运单"}
绑定码错误 → {"code":400,"message":"绑定码不正确"}
```

下单 → 取消 → 工单处理闭环（本地实测，临时库 3399）：

```
POST /waybill/create （owner）
{pets:1, 服务[恒温舱,定时喂食], 里程 138km, 时段「今天 14:00-16:00」}
→ id=6  PT202611290001  待揽收  fee=223.00（158 基础 + 40 + 25，服务端重算）
  estimateTime=2026-11-29 17:10（时段标签解析不出时间点，按里程估算 113 分钟）
  remark 落库「期望时段：今天 14:00-16:00」
客户端篡改 fee=1 再提交 → 仍返回 198.00（基础费 + 恒温舱 40），库里也是 198

POST /waybill/cancel {"id":"6","reason":"行程变了"} → 200，时间线追加「运单已取消」
再次取消（换运单号入参） → {"code":400,"message":"运单当前为「已取消」，不可取消"}

GET  /alarm/list （cs）→ total=6 unhandled=4；?level=CRITICAL&onlyUnhandled=true → total=1 unhandled=1
POST /alarm/handle {"id":2001,"note":"已联系司机加强通风"} →
  handled=true handler="陈静（客服端）" handleTime=15:18；列表 unhandled 4→0（CRITICAL）
重复处理同一告警 → {"code":400,"message":"该告警已被「陈静（客服端）」处理，请刷新列表"}
note 传空白 → {"code":400,"message":"请填写处理说明"}
OWNER / DRIVER 调 handle → {"code":403,"message":"仅客服与管理员可以处理告警"}
DRIVER 调 create → {"code":403,"message":"只有客户端账号可以下单"}
petId=999（非本人宠物）→ 403；petId 传 "PET001" → 400「请求参数格式不正确」
司机看他人运单的告警详情 → {"code":403,"message":"该告警不属于你的运单"}
```

司机 → 签收 → 消息闭环（同一临时库继续实测）：

```
GET  /carrier/tasks （driver）→ 2 条 RUNNING：PT202610250002 可乐 上海市长宁区→杭州市西湖区 / PT202610260001 布丁
     todayStats={finished:0, running:2, revenue:0, alarmHandled:1}
POST /carrier/pickup {"waybillNo":"PT202610260001"} → 400「运单当前为「运输中」，无需接单」
POST /carrier/location 末点附近坐标 → seq=14 mileage=137596 progress=100
POST /carrier/location 北京坐标（距末点 114km / 4 分钟）→ 400「疑似定位漂移，本次上报已忽略」
POST /sign/submit {签收人 周敏, 四项检查全通过, 照片 3 张}
  → receiptNo=RC20261129153341001 healthPass=true
  运单 → DELIVERED，进度 100%，时间线追加「已签收」；重复签收 → 400「当前为「DELIVERED」，不能签收」

GET /driver/home → pending=0 running=2 alarms=4 mileage=0.0 onlineHours=2.2 onTimeRate=100.0
GET /cs/home（cs）→ stats={pending:4, critical:1, todayDone:0, avgResp:16.0}，tickets=4，recentHandled=2
GET /admin/dashboard（admin）→ 5 单 / 在途 1 / 待揽收 1 / 已签收 2 / 未处理告警 4 / 账号 11 / 司机 4
  trend=7 天真实下单量，carrierRank=[王强 2 单, 黄海 1 单]，roleDist=[客户端 3, 司机 4, 客服 2, 管理 2]
GET /admin/users?role=DRIVER → 4 条带工号 DRV-0231~0234；GET /admin/staff → 8 条，绑定状态均为已绑定
POST /admin/user/toggle {"id":6} → DISABLED；停用 admin 自己 → 400「超级管理员账号不可停用」
CS 访问 /admin/dashboard → 403「仅管理员可以访问」

GET /waybill/list?page=1&pageSize=2 → total=5 page=1 hasMore=true 2 行
GET /waybill/list?keyword=可乐 → total=1（宠物名/运单号/收货城市三路 LIKE）
GET /message/list → unread=2 total=5；POST /message/read {"id":1} → unread=1；{"all":true} → unread=0
GET /home/overview → stats={total:5, inTransit:1, pendingPickup:1, delivered:2, unhandledAlarm:4, unreadMessage:2}
```

定时任务闭环（同一临时库，把周期压到 6s / 12s / 8s 观察，生产按 3 分钟）：

```
启动 3 秒后首轮 → 遥测周期完成：推进 2 单，新增告警 0 条，耗时 65ms
运单 1 轨迹 seq 9 → 20，mileage 90610 → 136980，progress 66 → 100
   （每轮约 3km，Haversine 逐段累加后回写 distance_done / progress）
运单 2 轨迹 seq 1 → 11，到终点后速度归零、坐标原地漂移，里程停在 156870
环境采样每单每轮 +1 条：运单 1 稳定在 28.2~30.0℃（目标 29.0，持续超限）
                          运单 2 稳定在 26.3~27.2℃（目标 26.8，贴着预警线）

告警扫描（读 alarm_rule，写入 alarm_record + 站内消息）：
  #2007 TEMP_WARN WARNING 运单 2 26.8℃「距上限 28℃ 还剩 1.2℃」
  #2008 SHOCK     WARNING 运单 2 3.6g
  #2009 TEMP_HIGH CRITICAL 运单 1「连续 23 个采样点（约 28 分钟）高于 28℃，最高达 30.0℃」
         ↑ 旧文案；改为占比判定后为「近 28 分钟 23 个采样点中有 23 个高于 28℃（占比 100%）…」
  冷却生效：把 A2001 的 alarm_time 改到 45 分钟前（模拟冷却到期），下一轮立刻补报 #2009；
           不改则 30 分钟内不重复刷单
ETA 落表：每单每轮 4 行（linear / history / kalman / fusion），同一单 3 分钟内不重复写
  → 运单 2 签收后，4 行的 mae_min 被回填为 20 / 25 / 21 / 22 分钟
停留点：运单 1 到站后原地停留，DBSCAN(ε=250m, MinPts=3) 聚出 1 簇
  → stop_point 新增 1 条：19:44:45 起、122 个点、SERVICE_AREA、radius≈70.6m
  同一条记录随停留持续滚动更新（end_time 从 19:49:53 推到 19:57:41，duration 776s），
  不会因为 4 小时滑动窗口每轮重聚就新增一条
```

副接口（本轮新增）：

```
GET  /user/profile（owner）→ 林小满 客户端 stats={totalWaybill:5, inTransit:2, alarmCount:6}
GET  /user/profile（driver）→ 王强 DRV-0231 stats={totalTask:2, running:2, todayDone:0}
GET  /user/profile（cs）→ 陈静 stats={totalTicket:8, pending:6, todayDone:1}
GET  /user/profile（admin）→ 系统管理员 stats={totalUser:11, totalWaybill:5, totalCarrier:4}

POST /message/subscribe {"userId":"999","tmplKey":"alarm","count":1} → quota=3 total=6
  前端传的 userId 被忽略，记账按登录态走；count 传 99 被夹到 10
GET  /message/subscribe → {list:[{tmplKey:alarm,quota:4,total:7}], quota:4}

POST /address/save（首条）→ id=6；POST /address/save {isDefault:true} → id=7 成为唯一默认
POST /address/default {"id":6} → 默认条数=1；删除默认后自动补位到剩余最新一条
手机号 "12345" → 400「手机号格式不正确」
司机删他人地址 → 403「无权删除他人地址」
```

温度告警灰区修复（2026-11-29，真实库实测，三条分支逐一构造数据触发；当时跑的 3306，现已整体迁到 3308）：

```
场景 A 最新点已越上限、但超标占比未达 80%（10 点中 5 点 > 28，最新 28.3）
  → [TEMP_WARN] 运单 PT202610260001（布丁）舱内温度 28.3℃，已越过上限 28℃，
     但窗口内超标点仅占 55%（未达持续标准），先按预警上报，请留意后续走势。
      ↑ 修复前：allMatch 不成立 + TEMP_WARN 排除 >28 → 一条都不报（这就是灰区）

场景 B 持续超标（10 点全部 > 28，最新 29.3）
  → [TEMP_HIGH] 运单 PT202610250002（可乐）近 11 分钟 11 个采样点中有 11 个高于 28℃
     （占比 100%），最高达 29.4℃，已构成持续超标，请及时联系承运方。

场景 C 正常预警（10 点稳定 27.0，未越上限）
  → [TEMP_WARN] 运单 PT202610250002（可乐）舱内温度 27.1℃，已超过预警值 26℃，
     距上限 28℃ 还剩 0.9℃。

三种场景共用同一轮 tick，告警条数分别是 1 / 1 / 1，没有重叠上报。
```

算法单测：`Tests run: 23, Failures: 0, Errors: 0`
（DBSCAN 聚类 3 项 + ETA 6 项 + 融合权重 8 项 + 折线几何 6 项）。
2026-12-01 补的 10 项针对本轮改动：融合缺模型归一化、外部注入权重、全 0 权重退化、
置信度按权重加权、逆误差加权的单调性与极值、拥堵低速不被抬高、无测量退回巡航速度。

规划路径与 OFF_ROUTE（2026-11-30，3308 真库）：

```
启动补齐  规划路径：为 3 张运单补齐途经点
  运单 1 北京→廊坊→天津 114.36 km    运单 2 上海→嘉兴→杭州 165.03 km
  运单 4 北京→保定→石家庄 264.33 km（待揽收也先规划好）
沿路推进  运单 1 seq 20：117.139449,39.138074  mileage 127410
          距规划折线 0.0 米（Python 独立复算，未用 Java 代码自证）
到站吸附  运单 2 旧直线跑完时的终点 121.2095,31.0414
          → 下一轮吸附到路径终点 120.1551,30.2741（杭州）
偏离判定  注入 6 个偏离约 6 km 的点 + POST /alarm/scan
  → #2017 OFF_ROUTE「近 3 分钟持续偏离规划路线，当前距路线约 5.9 公里，
     最近途经点 天津（约 7 公里外）」
负向验证  正常沿路的车连跑 3 轮 + 手动巡检 → raised=0，当日 OFF_ROUTE 告警 0 条
```

管理端录入（2026-11-30，curl 实测）：

```
POST /admin/user {cs_test01}          → id=13，BCrypt 入库
POST /admin/user {cs_test01 重复}      → 400「登录名「cs_test01」已被占用」
POST /admin/user {phone:12345}         → 400「手机号格式不正确」
PUT  /admin/user {id:13,昵称/部门}      → 200，created=false
POST /auth/login {cs_test01/abc123456} → 200，密码可登录
PUT  /admin/user {id:4,DISABLED}       → 400「不能停用自己的账号」
POST /admin/staff {DRV-0299,周航}      → id=9，绑定码 989213（自动生成）
POST /auth/bind  错误绑定码            → 400「绑定码不正确」
POST /auth/bind  oTestBind0299         → 200，自动建 sys_user id=14（无登录名，带工号/部门）
POST /auth/bind  另一个微信同一工号     → 400「该工号已被其他微信绑定」
```

管理端表单配套（2026-11-30 补测，重点验「编辑不清空」）：

```
GET  /admin/users?role=DRIVER          → 返回 realName/plateNo/memberLevel/points（编辑表单回填用）
PUT  /admin/user {不带 phone}           → 200，手机号仍是 139****2233（没被顺手清空）
PUT  /admin/user {phone:""}            → 200，手机号变 ——（空串 = 清除）
PUT  /admin/user {不带 title}           → 200，title「高级司机 · 5 年经验」保留
POST /admin/user {password:123}         → 400「密码长度需 6-20 位」
POST /admin/user {roleCode:BOSS}       → 400「角色不正确，只能是 OWNER / DRIVER / CS / ADMIN」
POST /admin/staff {workNo:QA-9001}     → 200，绑定码 022969 自动生成
PUT  /admin/staff {dept:"",remark:""}  → 200，库里 dept/remark 变 NULL（真的清掉了）
POST /admin/staff {bindCode:"12ab"}    → 400「绑定码需 6 位数字」
POST /admin/staff {roleCode:OWNER}     → 400「员工角色只能是 DRIVER / CS / ADMIN」
```

订阅消息 / 微信接口（2026-11-29，三轮，已跑通）

第一轮：只有 AppID，链路按「降级」验证

```
启动日志  → 微信小程序 AppID=wx966b572b340acba7，推送模式=模拟（仅站内消息）
告警 #2007 [TEMP_WARN] → [-subscribe-push] 订阅消息未配置完整（AppID/AppSecret/模板ID），跳过推送 userId=1
                         ↑ 推送在独立线程，告警扫描耗时仍 33ms，未被 5 秒网络超时拖累
POST /message/subscribe {"count":99,"userId":999} → {tmplKey:alarm,quota:10,total:10}   // 夹到 10，userId 忽略
GET  /message/subscribe → {list:[{tmplKey:alarm,quota:10,total:10}],quota:10}
```

第二轮：补齐 AppSecret 与模板 ID 后直连微信

```
GET cgi-bin/token          → 200，拿到 access_token（白名单为空时这个接口不校验 IP）
GET wxaapi/newtmpl/gettemplate
    → 「温湿度告警待处理通知」thing1/thing2/character_string3/thing5/thing4
    → 「订单状态通知」thing2/character_string1/thing10/thing6/phone_number7
POST auth/wxlogin {code:"fake..."} → 40164 invalid ip 175.2.160.117, not in whitelist
    ↑ 登录就挂在 IP 白名单，与推送无关；白名单不加，端到端走不通
POST message/subscribe/send（故意用无效 openid）
    → 40003 invalid openid；把字段名改错也回 40003
    ↑ 微信先校验 openid 再校验 data，所以这一步证明不了字段对不对，
      字段只能靠 gettemplate 的 content 与配置逐项比对
```

第三步：端到端真实推送（22:12 实测通过）

```
真机登录          → sys_user.openid = oxNlG3bydppFWALDa28jXJI5_7XQ（不再是 oMock_）
告警页点「接收提醒」→ sys_user.sub_alarm_quota=2

告警 #2009 TEMP_WARN 26.7℃ ┐
告警 #2010 SHOCK 3.2g      ├→ 前两条推送成功，额度 2→1→0
告警 #2011 TEMP_HIGH 30.0℃ ┐
告警 #2012 SHOCK 3.8g      ┴→ 额度已用完，跳过（DEBUG），不再调微信接口

[-subscribe-push] 订阅消息推送成功 userId=1 运单=PT202610250002 剩余额度=1
[-subscribe-push] 订阅消息推送成功 userId=1 运单=PT202610250002 剩余额度=0
[-subscribe-push] userId=1 订阅额度已用完，跳过推送
```

手机收到两条「温湿度告警待处理通知」，五个字段都有值。

验证时为了让它立刻触发，把 `alarm.cooldown_min` 临时设 0、`TEMP_WARN` 阈值临时调到 20℃，
验完已恢复（冷却 30 分钟、阈值 26℃）——所以日志里会出现「26.7℃ 超过预警值 20℃」这种看起来矛盾的描述。

为了让推送能落到货主身上，把真实 openid 挂到了演示货主「林小满」（`sys_user.id=1`，
名下有两张在途运单）。这也是为什么用同一个微信登录后显示的是「林小满」而不是新注册的昵称。

派单链路全链路（39 项断言全过，测完数据已清）：

```
下单 A / B（owner）              → waybillId=9 / 10，均落在待派单池
GET  /admin/waybill/pending      → 5 条（含种子单 PT202610260004），waitMinutes 均为整数
GET  /admin/drivers              → 4 名在岗司机，带 label / running / pending

POST /admin/waybill/assign {9, driverId:2}  → 200 action=ASSIGN
GET  /admin/waybill/pending?scope=ASSIGNED  → 含 9，driverName=王强
GET  /admin/waybill/pending?scope=UNASSIGNED→ 不再含 9
GET  /carrier/tasks?status=PENDING （王强） → 待接单里有 9
POST /admin/waybill/assign {9, driverId:7}  → 200 action=REASSIGN（改派李建国）
GET  /carrier/tasks?status=PENDING （王强） → 已无 9；（李建国）→ 有 9

派给非司机 driverId=1   → 400「只能派给司机账号」
重复派同一人 driverId=7 → 400「该运单已经派给「李建国」了」
司机不存在 driverId=999 → 400「只能派给司机账号」
运单 6（运输中）派单    → 400「运单当前为「运输中」，只有待揽收的运单可以派单」
缺 waybillId            → 400「缺少运单 id」
把孙海龙停用后派给他    → 400「司机「孙海龙」账号已停用，无法派单」
停用后 /admin/drivers   → 下拉里已经没有 id=8

POST /admin/waybill/assign {9, driverId:null} → 200 action=UNASSIGN，库里 driver_id 真为 NULL
再收回一次                                    → 400「该运单还没有派给司机，无需收回」

GET  /carrier/pool（李建国）  → 5 条，status=POOL、statusText=待抢单
POST /carrier/grab            → 200 statusText=待接单
POST /carrier/grab（王强再抢）→ 400「这单已经派给其他司机了」
POST /carrier/pickup          → 200 accepted=true，库里 status=IN_TRANSIT driver_id=7
GET  /carrier/pool            → 运输中的单不再出现在抢单池

waybill_event 顺序 → CREATE 提交订单 / ASSIGN 派单 / REASSIGN 改派司机 /
                     UNASSIGN 收回派单 / ASSIGN 司机认领 / ACCEPT 司机接单
客户端访问三个管理/司机接口 → 403「仅管理员可以访问」「仅司机账号可以操作承运任务」
```

顺手修了一个登录漏洞：未设密码的账号（微信自动开号的客户端、只录了档案的司机）
走密码登录时，`passwordEncoder.matches(raw, null)` 抛 NPE，前端只看到
「服务开小差了」。现在明确回 400「该账号未设置登录密码，请用微信登录，或联系管理员重置密码」。

订单状态通知（eta 模板）四个触发点（mock 环境实测，推给货主 userId=1）：

```
下单 → 派给王强(ASSIGN)        → DEBUG [订单状态] 未配置完整，跳过推送 userId=1
     改派李建国(REASSIGN)      → 同上
     改派回王强(REASSIGN)      → 同上
     王强接单(ACCEPT)          → 同上
事件序列 CREATE → ASSIGN → REASSIGN → REASSIGN → ACCEPT（顺序正确、无重复）
```

换成真实凭据（`WECHAT_MOCK=false WECHAT_SECRET=…`）并把真实 openid 挂到货主后，
链路一直走到微信侧，被 IP 白名单挡下——这一步恰好证明了「台账 → openid → 调微信 → errcode 处置」
是通的，而且**失败不扣额度**（台账前后都是 quota=1）：

```
WARN 订单状态订阅消息推送异常 waybillId=13：获取 access_token 失败(err 40164):
     invalid ip 223.153.208.145 ... not in whitelist
`sys_user.sub_eta_quota` 仍为 1，`sub_updated_at` 仍为 NULL
```

要把这条真正推到手机上，只需三步（白名单是唯一的外部依赖）：

1. `curl -s https://api.ipify.org` 查当前出口 IP，加进小程序后台 IP 白名单
2. 用 `WECHAT_MOCK=false WECHAT_SECRET=…` 启动，真机微信登录（会直接是「林小满」身份）
3. 打开任意运单详情 → 点绿色卡片「接收提醒」→ 由管理员派一次单 → 手机收到「订单状态通知」

### 8.4 到站自动转「待签收」（本轮）

把遥测周期临时调到 2 秒，用一张 8 km 的短途单跑完整个到站过程：

```
t+18s  IN_TRANSIT   38%   3050 m
t+21s  IN_TRANSIT   75%   6000 m
t+24s  ARRIVED     100%   8000 m     ← 跑满里程的同一轮就转，不是下一轮
事件   CREATE → ASSIGN → ACCEPT → ARRIVE（顺序正确，只有一条「车辆到站」）
详情   status=ARRIVED statusText=待签收 progress=100 remain=0
       timeline 尾部：揽收完成 → 运输中 → 车辆到站
推送   DEBUG [订单状态] 未配置完整，跳过推送 userId=1（mock 环境，符合预期）
```

存量数据收敛（服务启动第一轮就把三张 100% 的旧单转掉，不需要手动补数据）：

```
PT202610250002  IN_TRANSIT 100% → ARRIVED 100%   ARRIVE 车辆到站 车辆已抵达杭州市，等待交接签收
PT202610260001  IN_TRANSIT 100% → ARRIVED 100%   ARRIVE 车辆到站 车辆已抵达天津市，等待交接签收
PT202611300001  IN_TRANSIT 100% → ARRIVED 100%   ARRIVE 车辆到站 车辆已抵达天津市，等待交接签收
```

下游口径与边界：

```
司机任务 ?status=RUNNING     → 三张单都是 ARRIVED / 待签收（仍归在「进行中」页签，不会消失）
客户端 ?status=IN_TRANSIT    → 同样带出这三张（待签收算在路上）
到站单 /carrier/location     → 400「运单已到站，等待交接签收，无需再上报位置」
从 ARRIVED 签收（运单 1）     → 200 回执 RC20261130204841001，库里 DELIVERED / 100%
重复签收                     → 400「运单当前为「DELIVERED」，不能签收」
未派给该司机的单签收          → 403「该运单未派给你」
告警扫描                     → 连续两轮扫描，alarm_record 稳定 34 条、max(id)=2036 不动
```

顺手修了一个排查陷阱：路径打错（我把 `/carrier/location` 写成 `/carrier/report`）时
Spring 抛的是 `NoResourceFoundException`，原来落到兜底变成 500「服务开小差了」，
看着像服务挂了。现在单独回 404「接口不存在：carrier/report」。

### 8.5 到站→签收把 ETA 误差回填撑爆了（本轮顺带修）

运单 1 从「待签收」签收后，`EtaJob` 整轮报错：

```
ERROR ETA 任务异常：Data truncation: Out of range value for column 'mae_min' at row 5
SQL   UPDATE eta_prediction SET mae_min = ABS(TIMESTAMPDIFF(MINUTE, eta_time, ?)) ...
```

原因是 `mae_min DECIMAL(5,2)`，上限 999.99 分钟（16.7 小时）。11-29 那批预测的
`eta_time` 是 11-29 23:44，实际 11-30 20:48 才签收，误差 **1264 分钟**，
一条数据就把整批 update 打回，结果是**所有运单的误差都回填不上**，论文第 4 章的数据源直接断掉。
仿真里「预测—到达」跨度本来就长，这个坑只要签收一次就会踩。

两处一起改：

- 列放宽到 `DECIMAL(8,2)`（真库已 ALTER，`sql/01_schema.sql` 同步）
- SQL 里加 `LEAST(..., 999999.99)` 兜底：一条脏数据不该毒死整批回填

改完重启，同一批数据一次过：

```
ETA 误差回填：76 条
ETA 任务：新增预测 4 条，回填误差 76 条
select max(mae_min) → 1309.00（改之前这行就是报错的那行）
ERROR 计数 0
```

## 九、已知问题

- ~~已完成运单在列表里环境值显示 0℃~~ **已修复（2026-11-30）**：`zeroIfNull` 把「没有采样」
  兜成了 `BigDecimal.ZERO`，而 0℃ 本身是个合法读数，两种情形在接口层面就分不开。
  现在后端无采样时直接留 `null`（全局 `non_null` 序列化会把键省掉），前端统一走
  `util.formatEnv()` 三态渲染：终态（`DELIVERED` / `CANCELLED`）显示「已停止监测」、
  有运单但还没采样显示 `--`、有读数才显示数值 + 单位。
  注意终态即使留着最后一次读数也不再当实时值展示 —— 那只是最后一帧，
  当实时值摆出来会误导；完整历史曲线仍在「环境监控」页。
- ~~到站（`ARRIVED`）的单每个周期都追加静止轨迹点与环境采样，签收后才停~~
  **已加限流（2026-12-01）**：到站后最多再留 `telemetry.arrived_extra_points`（默认 30）个静止点，
  写满即停止上报 —— 轨迹点与环境采样一起停，日志只打一条 info 说明原因。
  30 个点按 3 分钟采样是 90 分钟，足够 DBSCAN 停留点识别与任何静止窗口用；
  到站后的责任已经转移给司机现场交接，继续写只是让表变长。
  实测：把上限临时调到 12，运单 4 的静止点从 11 涨到 12 后不再增长，
  环境采样同步停在同一时刻；把配置改回 30 无需重启，下一轮即恢复上报（说明配置是每轮现读的）。
  仍需注意：**签收后**（`DELIVERED`）本来就不在扫描范围内，这条限流只解决「到站但久未签收」这一段。
- `distance_total`（报价里程）与 `waybill_route` 的路径长度是两套口径，**这不构成视觉偏差**，
  已核对确认：`persist()` 按「里程比例」在折线上插值，`mileage == total` 时比例正好为 1，
  末点会被吸附到路径终点；地图上的「已行驶绿线」画的是**实际轨迹点**（`currentIndex` 取最后一条
  `track_point.seq`），不按比例推算，所以不会出现「差最后一小段」。
  真实数据里两者差异可以不小：运单 1 报价 136.98 km、路径 114.36 km，运单 4 报价 283 km、路径 264.33 km
  —— 早期单的报价是按城市直线估的，后来下单走了真实路径长度（运单 6 / 15 两者都是 114.36）。
  保留两个数的理由是它们回答不同问题：报价里程用于计费，路径长度用于画线与偏航判定，
  合成一个数会让「运费」随路径规划算法变动。
- ~~车辆档案（车型、温区）没有单独建表，详情页 `vehicle.model` / `tempControl` 暂为空~~
  **已补（2026-12-01）**：不建 `vehicle` 表，直接挂司机账号（`sys_user.vehicle_model` /
  `sys_user.temp_control`）—— 一辆车固定由一个司机开，拆表只会多一次 join 而换不来查询能力；
  真出现「一人多车 / 一车多人」再拆。`WaybillMapper.xml` 从司机行带出两列，
  详情页「承运信息」的车型与温区不再为空，后台账号表单（仅司机角色）可编辑，留空即清成 NULL。
- 位置上报的校验分两层（2026-12-01 补了第二层）：
  ① **跳变拒绝**：按「上次上报到现在」的间隔算隐含速度，超过 200 km/h 直接丢弃并回 400；
  ② **静止抖动死区**：单次位移小于 10 米不累计里程（点仍然入库，停留点识别要用）。
  没有死区时，停车等灯、装卸期间 ±5m 的 GPS 漂移会逐点累加，车停一小时里程凭空涨两三公里，
  进度条自己往上走。这是最简单的一阶平滑，比上卡尔曼更适合上报点稀疏的场景。
  实测：距上一点 5 m、8 m 两次上报后 `mileage` 保持 0（改前会累到 13 m）。
  仍未做的：不做轨迹曲线平滑（拐点仍是分段直线），进度按 `distance_done / distance_total` 直接算，
  累计里程略微超过规划里程时会被 `persist()` 夹到 100%。
- ~~司机在线时长用「今天第一条运单事件到现在」近似~~ **已改为客户端心跳（2026-11-30）**：
  司机端首页在前台每 60 秒调一次 `/carrier/heartbeat`，服务端把「上次心跳到现在」的间隔
  累加进 `sys_user.online_seconds`（只认 ≤5 分钟的间隔，跨天按 `online_date` 归零），
  首页优先读这个值、读不到才退回事件近似。页面不足 1 小时按分钟显示，避免一直停在 0.0h。
  仍存在的局限：小程序切后台就不再上报，属于「前台时长」而非「在岗时长」；
  真要统计在岗得靠常驻定位或车机终端。
- `/carrier/tasks` 的 from/to 取「城市 + 详情里的区县」，如「北京市朝阳区」；
  没有区县信息的地址只显示城市。
- `OFF_ROUTE` 已经接入自动扫描，但基线来自 `RouteService` 的**预置干线走廊**（6 条线路），
  没有走廊的线路退化成「起终点直线」，弯道大的线路仍会误报。
  真实做法是接路网图或第三方路径规划 API，`plan()` 换实现即可，下游判定不用改。
- 遥测是**仿真源**（`source='SIM'`），不是真实设备：加速演示时一轮 tick 走 3km，
  相当于把「3 分钟」压缩成几秒，所以 `eta_prediction.mae_min` 会算出 20 分钟以上的误差。
  这是时间尺度不一致，不是算法精度问题 —— 论文第 4 章已改用离线回测口径，
  见 `dataset/eta_backtest/`：按「区间里程 ÷ 区间车速」重建时间轴，直接调用算法模块的
  四个模型复算，产出 MAE/RMSE/MAPE（当前两单样本：线性 4.25 / 卡尔曼 4.53 / 历史 5.88 /
  融合 4.69 分钟，口径为剔除起步预热 3 点）。真实 3 分钟采样数据到手后重跑即可。
- 采样 3 分钟一次 + `MinPts=3`，意味着车辆要静止 **9 分钟以上**才会被识别成停留点；
  短于这个时长的停车（等灯、装卸）本来就不该算停留，这是参数设计的取舍，不是漏判。
- ~~温度告警有「灰区漏报」~~ **已修复（2026-11-29）**：原来 `TEMP_HIGH` 要求窗口内**全部**
  采样点 > 28℃，`TEMP_WARN` 又要求最新点 ≤ 28℃，温度在 28℃ 上下抖动（28.1 → 27.9 → 28.2）时
  两边都不成立，整段抖动期一条告警都不出。现改为：
  - `TEMP_HIGH`：窗口内超标点**占比 ≥ `alarm.temp_high_ratio`（默认 0.8）** 即判定持续超标；
  - `TEMP_WARN`：只要最新点 > 预警值就报，不再因为「已越上限」让位；此时若同时高于上限，
    文案会写明「已越过上限但未达持续标准，先按预警上报」。
  这样任意时刻只要最新点超预警值，就一定有且只有一条温度告警。
- 静止时的坐标带 ±5m GPS 漂移，否则 DBSCAN 的簇半径恒为 0，看起来像精度无限的假数据。
- ~~前端 mock（`ENV = 'mock'`）只覆盖了下单/任务等早期接口~~ **已补齐（2026-11-30）**：
  新增 `GET /admin/waybill/pending`、`GET /admin/drivers`、`POST /admin/waybill/assign`、
  `GET /carrier/pool`、`POST /carrier/grab`、`POST|PUT /admin/user`、`POST|PUT /admin/staff`
  共 9 个分支；mock 运单补了 `driverId` 字段（派单/抢单状态全由它派生），司机端数据隔离
  也从「写死 3 个单号」改成按 `driverId` 匹配。切到 mock 后四端演示不依赖后端。
- 订单状态通知（eta 模板）的字段名是按申请时页面上的说明填的（`thing2` 状态 /
  `character_string1` 订单号 / `thing10` 取件地址 / `thing6` 配送人 / `phone_number7` 电话），
  **还没机会用 `wxaapi/newtmpl/gettemplate` 在线核对**（取 token 需要出口 IP 在白名单里）。
  万一对不上，微信会回 `47003`，改 `application.yml` 的 `eta-fields` 就行，不用动代码。
- ~~后台把账号「停用」后，对方手机上的旧 token 照样能用~~ **已修复（2026-12-01）**：
  JWT 是无状态的，签发时把角色快照写死在载荷里，有效期 3 天 —— 只解析 token 的话，
  后台点「停用」得等 3 天后才真正生效，中间照常接单、照常上报位置；
  把某人的角色从客服改成司机，旧 token 里也还是客服的权限。
  现在 `AuthInterceptor` 每个请求按 `sub`（用户 id）回查一次 `sys_user` 主键：
  账号不存在 → `401`，`status = DISABLED` → `401`，并把 `roleCode`/`nickname` 换成库里的最新值。
  一次主键查询是几十微秒的量级，相对一个业务请求可以忽略，换来的是权限判定永远不会落后于后台操作。
  实测：停用司机 → 旧 token 下一个请求即回 `{"code":401,"message":"账号已停用，请联系管理员"}`；
  重新启用后同一张 token 立刻恢复可用（说明不是把 token 拉黑，而是每次以库为准）。
  演示入口 `/auth/demo` 原先也绕过了状态检查（能换出一张登录成功、下一请求就被踢的 token），
  已一并补上：停用后直接提示「演示账号「王强」已停用，请先在后台「账号」页启用」。
- ~~司机上报位置被漂移校验拦下时，提示是「相距 0km，超出合理范围」~~ **已修复（2026-12-01）**：
  距离按公里取整，几百米的跳变四舍五入成 `0km`，于是出现「0 公里超出合理范围」这种自相矛盾的提示，
  司机看不懂、排查也不知道是漂移还是客户端算错。现在提示里把三个数一起给出来：
  「定位点与上一次上报相距 412 米，仅间隔 1 秒（隐含时速 1482km/h，超过 200km/h 上限），
  疑似定位漂移，本次上报已忽略。请重新上报一次」—— 小于 1 公里按米显示，附隐含时速，
  一眼能看出是坐标跳变还是间隔太长。阈值（200 km/h）与死区（10 米）都没动。
- 小程序侧对 `401` 的处理（2026-12-01）：`utils/request.js` 收到 `code = 401` 时统一清登录态
  （`storage` + `globalData`）并 `reLaunch` 回登录页，配 800ms 冷却避免请求风暴里连跳多次。
  之前只弹 toast 不处理，账号被停用时页面会停在原地每几秒报一次错，用户得自己摸到
  「我的 → 退出登录」才能重来。**`403` 不做这个处理** —— 它表示「已登录但没这个权限」
  （如客服点签收），弹提示即可，当掉线处理会把正常越权提示变成莫名退出登录。
- ~~`sql/01_schema.sql` 第一行是 `DROP DATABASE IF EXISTS pet_transport`~~ **已修复（2026-12-01）**：
  这条语句把「初始化」写成了「重置」——任何照着上面的步骤跑一遍的人（包括我自己做大范围核验时），
  都会在没有任何提示的情况下把正在用的库连同全部业务数据删掉，脚本再默默建一张空表。
  现在改成 `CREATE DATABASE IF NOT EXISTS` + 逐表 `DROP TABLE IF EXISTS`（外键先关后开），
  库级删除交给人手动执行，脚本不替任何人做这个决定。
  恢复办法：跑 `02_seed.sql` 重放种子（5 单 / 11 账号 / 6 条告警规则齐全），
  真机微信的 openid 要手工写回 `sys_user.openid`（种子默认是 `oDemo_OWNER`），
  否则真机登录会因为「查不到 openid」自动注册成一个名下没单的新账号。
- ~~`GET /auth/me` 永远返回 401「未登录或登录已过期」~~ **已修复（2026-12-01）**：
  拦截器白名单写的是 `/auth/**`，把需要登录态的 `/auth/me` 也一起放行了 ——
  没人往 `UserContext` 里放东西，它只能抛 401。文档里列着、实际一次都没成功过。
  白名单改成精确列举（`wxlogin` / `login` / `bind` / `demo` / `logout`），
  顺带把「以后往 `/auth` 下加接口默认需要登录」这个默认值改对了。
- 运单状态的中文名原来有三份（`WaybillService.STATUS_TEXT`、`AdminService.waybillStatus`
  `CarrierService.statusText`），三份都一样的 switch，**必然漏一处**：`SignService` 直接拼了枚举，
  未到站就点签收时会看到「运单当前为「PENDING_PICKUP」，不能签收」。
  现已收口到 `common/WaybillStatus.text()`，四个 service 共用一张表，新增状态只改一处。
- ~~`ENV = 'mock'` 下轨迹页一进去就报「mock 接口未定义：GET /waybill/route」~~ **已补齐（2026-12-01）**：
  mock 里补了规划路径分支，按坐标串逐段算 haversine 距离，产出与后端同构的
  `points[{seq,name,lng,lat,legKm,cumulativeKm}]` 和 `totalKm`。
  核对方式：把前端 38 个请求路径与后端 48 个接口、mock 45 条路由三方对齐，现在没有缺口。
- 两条「配了没人读」的配置项已清掉（2026-12-01）：`threshold.temp_warn` 与
  `dispatch.auto_assign_min`。前者和 `alarm_rule` 表里的 `TEMP_WARN` 阈值重复（真正生效的是后者），
  后者描述的「下单 30 分钟自动派单」**根本没实现**（派单只有管理员手动指派与司机抢单两条路）。
  阈值现在分两层，各管各的：采样判定阈值（温度上下限、湿度、震动、含氧量）在 `sys_config`，
  告警规则阈值（28℃ 持续 / 26℃ 预警 / 3g 震动 / 偏离 1km…）在 `alarm_rule`。
- 参数校验先于角色鉴权（框架行为，未改）：越权请求如果**连请求体都不合法**，会先拿到
  `400 请填写签收人姓名`，而不是 `403`。安全上没有问题（仍然被拒），但错误码语义不精确。
  要彻底改成「先鉴权后校验」，得在拦截器层做路径级角色守卫或把校验挪进 service，
  收益不抵风险，故保留现状并在此说明。
- ~~融合模型把「缺失的基模型」当成 0 分钟剩余~~ **已修复（2026-12-01）**：
  原实现按 model_key 取三个值，取不到就返回 0 —— 一旦某个模型没算出来（比如历史基线缺失），
  融合结果会被直接拉低。例如剩 10 / 20 / 60 分钟三模型，缺卡尔曼时原式算出
  `0.2×10 + 0.5×0 + 0.3×60 = 20` 分钟，比任何一个基模型都小，等于谎报「马上就到」。
  现在只对**实际匹配到的模型**按权重归一化（缺卡尔曼则 0.2/0.3 归一为 0.4/0.6，得 40 分钟），
  三个都不匹配才退化成等权平均。融合置信度也从写死的 0.87 改为按权重加权
  （0.2×0.72 + 0.5×0.89 + 0.3×0.81 = 0.83），不再是一个与输入无关的常数。
- ~~ETA 对比页展示的 MAE 是 9.4 / 6.8 / 4.1，与离线回测结果不符~~ **已修正（2026-12-01）**：
  这三个数不只是偏大，**排序都是反的** —— 回测口径 B（52 步）实测是
  线性 4.25 / 卡尔曼 4.53 / 历史 5.88，页面却按「卡尔曼最好、线性最差」渲染误差条与「误差最低」标签，
  等于把一张错的对照表摆给评审看。现改为与 `dataset/eta_backtest` 一致的数值，
  标签也从「误差最小」改成「历史误差最低」—— 它只是这两张单上的统计，不代表当前这一单。
  融合卡片上「推荐」的标签同时改成「综合」：按实测，融合的 MAE（4.69）还不如线性外推（4.25）。
- ~~历史均值模型线上用的是「承诺时长」~~ **已修正（2026-12-01）**：
  原代码 `historyMin = estimate_time - pickup_time`，本质是**计划值**，不是历史统计，
  和离线回测「用另一张同线路运单的实测总时长」完全是两套口径 —— 同一张单在页面上和论文里
  会给出不同的「历史基准」。现在改为查同线路（起终点城市相同）已签收运单的实测均速，
  按本单全程里程折算；线路没有历史样本时才退回承诺时长。
  按均速折算而不是直接搬总时长，是因为同线路运单的里程可能不同（运单 1 报 136.98km、
  运单 6 报 114.36km），直接搬会把「跑得远的那单」的时间套到「跑得近的这单」上。
- ~~车速下限一刀切取 20km/h~~ **已修正（2026-12-01）**：线性与卡尔曼原来都是 `max(速度, 20)`，
  等于替所有低速路段假设「车还能跑 20」—— 实际 8km/h 的拥堵被算成 2.5 倍效率，
  剩余时间砍掉六成。但把地板简单降到 8 又会让「停着车、还剩 100km」算出 12 小时。
  这两种情形不该用同一条规则，现拆成两段（`eta/SpeedFloor`）：
  **有测量值**时信测量（保底 8km/h），**没有测量值**（全 0 速或还没采样）时按巡航速度 30km/h 估。
  实测 46km 剩余、均速 10km/h：线性 276 分钟（旧实现 138 分钟），卡尔曼 245 分钟；
  全 0 速时退回 30km/h 而非爆炸。离线回测的数字**不受影响**（数据集车速都在 25km/h 以上，地板从未触发），
  也就是说这个改动只修正了低速场景，没有挪动论文数据。

### 融合权重：为什么最后没有做「自适应」

这一节的结论是**实验否定的**，写在这里免得以后又有人（包括我自己）想当然地改回去。

三种方案在同一批 52 个评估步上对比（脚本：`dataset/eta_backtest/weight_study.py`、`online_weight.py`）：

| 方案 | 定权依据 | MAE | 说明 |
|---|---|---|---|
| 固定 0.2 / 0.5 / 0.3 | 人工折中 | **4.69** | 现网采用 |
| 逆误差加权 | 另一张单的 MAE | 5.62 | 跨单迁移更差 |
| 约束最小二乘（网格搜索） | 另一张单拟合 | 7.33 | 直接拟合到「反例」上 |
| 在线自适应（逆累计误差） | 本单已跑过的步 | 4.00 | 离线最好，但**线上做不到** |

跨单定权失败的原因很直接：两张单正好互为反例 —— 运单 1 上历史均值最好（2.35）、线性最差（5.62），
运单 6 上完全反过来（历史 8.08、线性 3.39）。用 A 单拟合出的权重拿到 B 单上，
学到的正好是「不该信的那个模型」，所以比不动还差。

在线自适应（每步用该单已发生的误差重新分配权重）确实把 MAE 压到 4.00，两张单分别
4.78→4.07、4.63→3.96，不是靠单边赢。**但它需要「每一步的真值」才能定权，而真值只有到站后才有** ——
回测里能算，是因为整条轨迹已经在手上。线上若要用，必须等运单结束才拿到误差，
那时只对下一单有效，又退回「跨单迁移」，也就是上表里失败的那条。
所以这一版**保留固定权重**，把 `FusionEtaModel.fuse(results, weights)` 与
`inverseErrorWeights()` 的口子留好，等真实 GPS 采样（时间轴与里程同步）积累出
同线路十几单之后再来做这件事。
- 顺带记录一处未接线的代码：`EtaRecordService.maeOf(waybillId)`（按运单算回填后的平均误差）
  目前没有任何调用方，是为论文取数留的。没有接到页面上，是因为仿真环境的时间尺度错位
  会让这个数停在几百分（见上面 `dataset/eta_backtest` 的说明），摆出来只会误导。
