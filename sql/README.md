# 数据库设计说明

**库名** `pet_transport`　**DBMS** MySQL 8.0+ / InnoDB / utf8mb4
**文件** `01_schema.sql`（结构）、`02_seed.sql`（演示数据）、`03_queries.sql`（常用查询）、`04_views.sql`（视图增量）
**状态** 已在 MySQL 8.0.46 实例（端口 3308）实测通过：**16 张表 + 4 个只读视图**、14 个物理外键，种子数据全部入库，典型业务查询返回正确。

> **v1.1 精简记录（2026-12-07，按指导教师意见）**
> 原方案 20 张表 + 1 视图，指导老师指出「约 21 张表，本科毕业设计用不到这么多」。
> 逐张核对后删掉了四张「有它不多、没它不少」的表，业务能力一条没少：
> `sys_role`（四角色是代码枚举，字典表只换来一次 join）、
> `sys_staff` → 并入 `sys_user`（档案与账号 1:1）、
> `sign_record` → 并入 `waybill`（签收与运单 1:1）、
> `message_subscribe` → 并入 `sys_user`（业务只有两类模板）。
> 保留 `waybill_service`：服务项是 1:N 且要保留价格快照，并表会破坏「历史订单金额不可变」。

> **v1.2 视图收口（2026-12-07）**
> 表结构不再动（16 张，每张都有写入方，再并就要牺牲功能），
> 把「多表 join + 取最新一条」的读取逻辑收口成 4 个只读视图：
> `v_waybill_list`（列表/详情/环境/ETA 共用）、`v_alarm_detail`（客服工单池）、
> `v_eta_compare`（论文第 5 章取数）、`v_admin_overview`（看板 8 个指标）。
> 每个视图都在代码或论文里有确定消费者，没有一个是「建了不用」的摆设。

---

## 一、为什么是这 16 张表

设计目标有两条：**让现有前端接口和后端三项算法都有地方落数据**，且**每一张表都对应一个「不并会出问题」的理由**。判据是三条：

1. 关系是 1:N 或需要独立生命周期 → 单独建表；
2. 关系是 1:1，且从不同时被两个模块读写 → 并在主表；
3. 只在代码里做常量字典用 → 不建表。

| 分组 | 表 | 对应前端/算法 |
|---|---|---|
| 账号权限（3） | `sys_user` `user_address` `sys_config` | 登录、工号绑定（并表）、账号管理、参数配置 |
| 档案字典（2） | `pet_profile` `service_item` | 宠物档案、下单计价 |
| 运单主线（4） | `waybill` `waybill_event` `waybill_service` `waybill_route` | 下单、详情、时间线、交接签收（签收并表）、路线偏离判定基线 |
| 过程数据（3） | `track_point` `env_sample` `stop_point` | 轨迹回放、环境曲线、DBSCAN 停留点识别 |
| 告警消息（3） | `alarm_rule` `alarm_record` `message` | 规则引擎、告警中心、站内信与订阅额度（并表） |
| 算法结果（1） | `eta_prediction` | 卡尔曼滤波 ETA 三模型对比 |

合计 **16 张表**，另 4 个只读视图承担读取侧的 join（见下一节）。

---

## 二、关系概览

```
sys_user ─┬─ user_address                1:N  地址簿
          ├─ (绑定字段)                  1:1  员工档案：bind_code / bind_status / bind_openid
          ├─ (订阅字段)                  1:2  订阅额度：sub_alarm_* / sub_eta_*
          ├─ pet_profile                1:N  宠物
          └─ waybill                    1:N  下单人 / 承运司机（双向）
pet_profile ───────────────── waybill   1:N
waybill ─┬─ waybill_event               1:N  时间线
         ├─ waybill_service ── service_item  N:1  服务明细 ← 服务字典
         ├─ track_point                 1:N  轨迹点（source 区分 GPS/REPORT/MOCK/SIM）
         ├─ env_sample                  1:N  环境采样
         ├─ stop_point                  1:N  停留点（算法产出）
         ├─ alarm_record ── alarm_rule   N:1  告警 ← 规则
         ├─ eta_prediction              1:N  预测记录（多模型）
         └─ (签收字段)                  1:1  sign_* / health_pass / signature_url

sys_config / message / service_item 为独立表，按 user_id 或 code 关联
```

---

## 二点五、4 个视图：建了就得有人用

视图不减少物理表——16 张表每张都有写入方（各有实体、Mapper 与接口），一张都替不掉。
视图能做的只有一件事：**把「多表 join + 取最新一条」的读取逻辑收口一处**，
不让同一段 SQL 在四个 mapper 里各抄一遍。

| 视图 | 列数 | 消费者 | 替掉的原写法 |
|---|---|---|---|
| `v_waybill_list` | 41 | 运单列表 / 详情 / 环境曲线 / ETA 四处共用 | `WaybillMapper.xml` 里 4 表 join（waybill + pet + driver + 最新 env） |
| `v_alarm_detail` | 19 | 客服工单池、告警列表、告警详情 | `AlarmRecordMapper.xml` 里 4 表 join（alarm + waybill + pet + rule） |
| `v_eta_compare` | 11 | 论文第 5 章误差表、`03_queries.sql` 核对 | 派生表 `MAX(predicted_at)` 取每单最新一轮 |
| `v_admin_overview` | 8 | `GET /admin/dashboard` 的 stats | 7 条 count 分 7 次往返 |

**执行计划实测**（MySQL 8.0.46，`EXPLAIN`）：

- `v_waybill_list`、`v_alarm_detail` 走 **merge 算法**：`EXPLAIN` 里各表 `select_type` 全是 `SIMPLE`，
  `WHERE` 条件下推到基表，分别命中 `idx_waybill_owner`、`idx_alarm_pending`。
  也就是说列表页分页查视图**不会**变成「先把整个视图物化一遍再过滤」。
- `v_eta_compare`（派生表聚合）、`v_admin_overview`（标量子查询）不能 merge，会物化后再算；
  两者结果集分别只有「每单每模型一行」和「恒定一行」，这个代价可以接受。

**一致性核对**（回归时跑的，结果全 1）：视图与原 join 逐单比对 12 个字段
（宠物名 / 品种 / 司机名 / 手机 / 车牌 / 车型 / 温控 / 温度 / 湿度 / 震动 / 氧气 / 采样时刻），
5 条运单全部 `<=>` 相等；告警视图 7 行 = 基表 7 行；看板 5 个计数与逐条 `COUNT(*)` 完全一致。

---

## 三、十个设计决定（论文「数据库设计」一章可以直接用）

### 1. 运单里的地址存快照，不存地址簿外键

`waybill` 直接存 `from_city / from_detail / from_contact / from_phone` 四个字段，而不是引用 `user_address.id`。

**原因**：用户事后改地址簿、删地址，历史运单上的收发货信息不能跟着变。宠物运输是容易起纠纷的业务，运单必须能自证"当时送的是这个地址、这个联系人"。这也解释了为什么地址簿要单独一张表——两者的生命周期不同。

### 2. 告警记录冗余规则表达式与阈值

`alarm_record` 除了 `rule_code`，还存了 `rule_expression` 和 `threshold_value` 的快照。

**原因**：管理员在「参数配置」里把温度阈值从 28℃ 改成 26℃ 之后，三个月前那条"超过 28℃"的告警，说法不能跟着变成 26℃。审计场景下，判定依据必须固化在记录里。

### 3. 不建 `carrier_task` 表

mock 里司机端有独立的 `carrier_task` 结构（CT001/CT002…），但它和 `waybill` 是同一批数据的两个视角：运单号相同、金额相同、里程相同。

**合并方案**：`waybill.driver_id` 表示归属，`waybill_event` 里记 `ACCEPT`（接单）和 `REJECT`（拒单）事件，拒单时 `driver_id` 回到 NULL。

**为什么必须合并**：mock 里 `carrier.js` 的 `distanceKm` 还是 283/138/168，而 `waybill.js` 已经改成 137/157/92——两处存同一份数据，改了一处忘了另一处，这就是双写的典型事故。数据库层面直接消除这个可能。

### 4. 服务项拆成字典 + 明细

`service_item`（字典，含单价）＋ `waybill_service`（明细，冗余 `service_name` 和 `price`）。

**原因**：恒温舱今天 40 元、下个月调成 45 元，历史订单金额不能变。明细里存价格快照，字典只负责"当前售价"。

### 5. 健康检查拆成 4 个布尔字段，不用 JSON

`waybill` 上有 `sign_spirit / sign_injury / sign_temp / sign_eat` 四个 `tinyint(1)`，外加一个 `health_pass` 汇总（签收记录已并入运单）。

**原因**：如果存成 `JSON {"spirit":true,...}`，就没法写 `SELECT sign_injury, COUNT(*) FROM waybill WHERE sign_receipt_no IS NOT NULL GROUP BY sign_injury` 这类统计。"体表外伤是不是最常见的异常项"这个问题，论文里是要给数据的，JSON 做不到。

### 6. 停留点表保留算法参数

`stop_point` 存了 `epsilon_m`（ε）、`min_pts`（MinPts）、`algorithm`。

**原因**：论文要做参数敏感性实验——同一趟轨迹，ε 取 100/200/300 米会得到不同数量的停留点。不记参数，第二次跑就分不清哪批结果对应哪组配置，实验无法复现。

### 7. ETA 预测按"预测时刻"存多行，MAE 事后回填

`eta_prediction` 的主键不是 `(waybill_id, model_key)`，而是每预测一次插一行，`predicted_at` 记录预测发生的时间。`mae_min` 建表时允许 NULL，真实到达后再 UPDATE 回填。

**原因**：一趟 2.7 小时的运输会滚动预测几十次，每次都是独立样本，只存最终一条会把误差曲线丢掉。而 MAE 只有到达后才知道，先 NULL 是必然的。这个设计直接决定了论文能画出"预测误差随运输进程收敛"的图。

### 8. 订阅额度挂在账号行上，不单独建表

`sys_user` 有 `sub_alarm_quota / sub_alarm_total / sub_alarm_banned / sub_eta_*` 四组列。

**原因**：微信订阅消息是**一次订阅只能推一次**，推完额度归零，所以「还能推几条」必须记账。
但业务上只有 alarm / eta 两类模板，按 (user, tmpl_key) 建表，回答一句「这个人还能推几条」
要扫一遍台账再按 user 聚合；挂在账号行上则是一次主键读。
如果以后模板增加到十几类，再回到独立台账表 —— 现在的规模不值得为它多一张表。

### 9. 外键建了，但删除策略分开

14 个物理外键全部保留（并表后自然少了一条：签收表没了），`ON DELETE` 分两种：

- 运单、宠物、账号之间用 `RESTRICT`——有运单引用就不能删用户，防止误删造成孤儿数据。
- `waybill.driver_id` 用 `SET NULL`——司机离职删号，历史运单应该留下，只是变成"司机信息缺失"，而不是整单被拦。

用户和宠物用 `is_deleted` 逻辑删除，根本不会触发级联。

### 10. 表数不动，改用视图收口 join

指导老师提「表偏多」之后，先按「1:1 就并表」的判据从 20 张减到 16 张；
再往下减就要牺牲功能了：

- `waybill_route` 并入 `track_point`（加 `point_type` 区分规划/实际）—— 但轨迹表是所有算法查询的入口
  （DBSCAN、OFF_ROUTE、ETA 都要扫它），多一个类型字段意味着每条查询都要带 `point_type='ACTUAL'`，
  漏一处就把规划点当成实际轨迹算了；
- `user_address` 并入 `sys_user` —— 地址簿就只能剩一个默认地址，「选常用地址」这个功能没了。

**所以第二轮的减法是加视图而不是减表**：16 张表承载写入，4 个视图承载重复读取。
答辩被问「视图有什么意义」时，答案是具体的：看板首屏从 7 条 SQL 变 1 条，
运单 4 表 join 从抄 4 遍变 1 处，且 `EXPLAIN` 证明条件下推没退化。

---

## 四、索引怎么定的

索引不是每个外键都建一个就完事，是按查询来定的：

| 表 | 索引 | 支撑的查询 |
|---|---|---|
| `waybill` | `uk_waybill_no` | 按单号精确查（详情页、客服查询） |
| | `idx_waybill_owner(owner_id, status, created_at)` | 客户端「我的运单」按状态筛选 + 时间倒序 |
| | `idx_waybill_driver(driver_id, status)` | 司机端任务列表 |
| | `idx_waybill_status_time(status, created_at)` | 管理员看板统计各状态数量 |
| `track_point` | `uk_track_seq(waybill_id, seq)` | 防重复上报（司机端网络重试会产生重复点） |
| | `idx_track_time(waybill_id, reported_at)` | 轨迹回放按时间窗取点 |
| `env_sample` | `uk_env_time(waybill_id, sampled_at)` | 传感器重复上报去重 |
| `alarm_record` | `idx_alarm_pending(level, handled, alarm_time)` | 客服工单池：未处理 + 按级别排序 |
| `message` | `idx_msg_user(user_id, is_read, created_at)` | 消息列表 + 未读数 |

`track_point` 和 `env_sample` 的联合唯一索引不只是为了防重，它还让"按运单 + 时间取区间"走覆盖索引，避免回表。

---

## 五、数据量评估

按单趟 2.5 小时、3 分钟一个采样点算：

| 表 | 单趟行数 | 日 100 单 | 一年累计 |
|---|---|---|---|
| `track_point` | ~50 | 5,000 | ~180 万 |
| `env_sample` | ~50 | 5,000 | ~180 万 |
| 其余表 | 个位数 | 数百 | 十万以内 |

两张过程表是唯一有增长压力的。当前设计（联合索引 + 按运单查询）在百万级完全够用；如果真到千万级，按 `waybill_id` 哈希分区或按季度归档即可。这一段可以写进论文的"性能与优化"小节。

---

## 六、演示数据说明

`02_seed.sql` 的数据与小程序 mock 层对齐，方便后端接通后逐屏对照：

| 数据 | 内容 |
|---|---|
| 账号 | 12 行 = 11 个可登录演示账号（四端各 1 + 账号管理页 7 个列表项）+ 1 个未认领的员工档案（id=12，`bind_status=0`，演示工号绑定） |
| 宠物 | 布丁（猫，4.2kg）、可乐（金毛，28.6kg）、煤球（英短，3.8kg） |
| 运单 | 5 条，覆盖运输中 / 待揽收 / 已签收 / 已取消四种状态 |
| 轨迹 | W1001 京津线 13 个点，累计里程 136,980 米，与 `distance_total` 完全一致 |
| 环境 | W1001 最近 30 分钟 10 条，含一段升至 30.0℃ 的超温过程 |
| 停留点 | W1003 的 42 分钟异常停留 + W1001 的 12 分钟服务区停留 |
| 告警 | 6 条，覆盖 6 种规则，3 条未处理 3 条已处理 |

密码统一为 `{noop}123456`（Spring Security 的明文标记），**仅演示环境**，投产必须换成 BCrypt。

---

## 七、三处数据不一致，需要你决定改哪边

实测时发现的，不影响建表，但会影响演示时的自洽性：

1. **司机姓名对不上**。mock 的 `waybill.vehicle.driver` 写的是"王建国 / 陈立 / 黄海"，但司机账号只有"王强"。数据库里 `driver_id` 指向真实账号，所以接上后端后，运单上会显示"王强"。**建议**：后端统一从 `sys_user` 取司机名，把 mock 里那三个名字改掉。

2. **司机端里程是旧值**。`carrier.js` 的 `distanceKm` 还是 283 / 138 / 168，而运单表已经改成 283 / 137 / 157。这就是第 3 条决策要消灭的双写问题，接后端时自然消失。

3. **环境序列末点温度**。告警说"最高 30.0℃"，种子数据也按 30.0℃ 造，但 mock 的 `env.js` 生成的是 29.x～30.x 波动，两边不完全一致。若要严格对齐，让 mock 也读同一份阈值配置。

---

## 八、怎么用

```bash
# 建库建表（务必带 --default-character-set=utf8mb4）
mysql -uroot -p --default-character-set=utf8mb4 < 01_schema.sql

# 灌演示数据
mysql -uroot -p --default-character-set=utf8mb4 < 02_seed.sql

# 老库升级（v1.1 → v1.2）只补视图，不动表和数据；脚本幂等，可重复执行
mysql -uroot -p --default-character-set=utf8mb4 < 04_views.sql

# 验证
mysql -uroot -p --default-character-set=utf8mb4 pet_transport -e "SELECT id,waybill_no,status FROM v_waybill_list;"
```

> **踩坑记录**：Windows 下 `mysql.exe` 客户端不带 `--default-character-set=utf8mb4` 时按 GBK 解析输入，
> 中文会被扩成多字节导致 `ERROR 1406 Data too long for column 'name'`——不是列宽不够，是客户端字符集不对。
> 用 Navicat / DataGrip 导入时同样要把连接字符集设为 utf8mb4。

后端持久层用 MyBatis-Plus，**不开启任何自动建表 / 自动迁移**（`ddl-auto` 关闭，也没引 Flyway）——
表结构以这份 SQL 为唯一来源，实体类只是映射，改代码不会把库里的表和索引改掉。
若换成 JPA，也建议 `spring.jpa.hibernate.ddl-auto=validate`，只校验不建表。

---

## 九、v1.1 并表的判断标准

答辩时若被问「为什么把表并了，是不是为了凑数」，可以按这三条回答：

1. **关系基数**：签收与运单、档案与账号都是 1:1，主键天然相同，单独建表只多一次 join，不多任何查询能力。
2. **读写边界**：被并掉的字段只由一个模块写（`SignService` 写签收、`AuthService` 写绑定、`WxSubscribeService` 写额度），不存在「两个模块各写一半、并表后互相踩」的问题。
3. **可逆性**：合并是逻辑上的，字段没有丢。若将来要做签收审计（一份签收多次撤销重签），把 `sign_*` 拆回独立表即可，运单主表不受影响。

反过来，`waybill_service`（1:N、要保留价格快照）、`waybill_event`（1:N、只增不改）、
`stop_point`（算法产出、要存参数）都**没有**并，因为并了会破坏历史可追溯性。
