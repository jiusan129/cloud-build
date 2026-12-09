-- ============================================================================
--  宠物运输全程监控系统 · 数据库结构
--  DBMS    : MySQL 8.0+ / InnoDB / utf8mb4
--  版本    : v1.2 (2026-12-07)
--  说明    : 16 张表 + 4 个只读视图，分账号权限、档案字典、运单主线、过程数据、
--            告警消息、算法结果六组。v1.1 按指导教师意见做了一次精简：
--              · 删 sys_role：四个角色是代码里的枚举，字典表只是多一次 join
--              · sys_staff 并入 sys_user：员工档案与账号 1:1，绑定状态挂在账号上
--              · sign_record 并入 waybill：签收与运单 1:1，一张单只会签一次
--              · message_subscribe 并入 sys_user：只有告警/到达两类模板，额度两列足够
--            v1.2 表结构不动，把「多表 join 取最新一条」的读取逻辑收口成 4 个视图
--            （运单宽表 / 告警宽表 / ETA 对比 / 看板指标），每个视图都对应到
--            具体接口或论文实验，不是建了不用的摆设。
--            字段命名与小程序 mock 层一一对应（mock/*.js 顶部注释即表名），
--            后端按此结构实现即可与现有 32 个前端接口对接。
--  外键    : 关键关系建物理外键，均 ON DELETE RESTRICT + ON UPDATE CASCADE，
--            防止误删已被引用的运单；用户、宠物走逻辑删除，不触发外键级联。
-- ============================================================================

-- 【危险操作，已改】原来这里是
--     DROP DATABASE IF EXISTS pet_transport;  CREATE DATABASE pet_transport;  USE pet_transport;
-- 谁照着 README 的「初始化数据库」跑一遍，就会把正在用的库连同全部业务数据一起删掉，
-- 而且脚本自己一声不响地重建空表 —— 本人核验时就这么清过一次库（只能靠种子重放恢复）。
-- 现在：库只「不存在才建」，表逐张 DROP 重建。想彻底重来请自己手动 DROP DATABASE，
-- 这个脚本不再替你做这个决定。
CREATE DATABASE IF NOT EXISTS pet_transport DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
USE pet_transport;

-- 先关外键再删表，省得按依赖顺序排列；删完再打开
SET FOREIGN_KEY_CHECKS = 0;
DROP VIEW IF EXISTS v_waybill_list, v_alarm_detail, v_eta_compare, v_admin_overview;
-- 前四个是 v1.1 合并掉的表：写进 DROP 列表，是为了让「在老库上重跑」也能
-- 把遗留表清掉，而不是留下四张没人读、却还会让「表数 21」的质疑成立的空表。
DROP TABLE IF EXISTS eta_prediction, message, alarm_record, alarm_rule,
    stop_point, env_sample, track_point, waybill_route, waybill_service,
    waybill_event, waybill, service_item, pet_profile, user_address, sys_config,
    sys_user,
    sign_record, message_subscribe, sys_staff, sys_role;
SET FOREIGN_KEY_CHECKS = 1;

-- ============================================================================
-- 一、账号与权限
-- ============================================================================

-- 1. 账号主表（对应 mock/user.js accounts + allUsers）
CREATE TABLE sys_user (
  id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '用户 ID',
  account      VARCHAR(50)     DEFAULT NULL            COMMENT '登录名（员工账号用；微信用户为空）',
  password     VARCHAR(100)    DEFAULT NULL            COMMENT 'BCrypt 密文',
  openid       VARCHAR(64)     DEFAULT NULL            COMMENT '微信 openid，由 code2session 获取',
  role_code    VARCHAR(20)     NOT NULL DEFAULT 'OWNER' COMMENT '角色代码：OWNER 客户端 / DRIVER 司机 / CS 客服 / ADMIN 管理员（代码枚举，不再建字典表）',
  nickname     VARCHAR(50)     NOT NULL                COMMENT '昵称/显示名',
  real_name    VARCHAR(50)     DEFAULT NULL            COMMENT '真实姓名',
  phone        VARCHAR(20)     DEFAULT NULL            COMMENT '手机号（脱敏展示由应用层处理）',
  avatar       VARCHAR(255)    DEFAULT NULL            COMMENT '头像 URL',
  id_card      VARCHAR(64)     DEFAULT NULL            COMMENT '身份证号，加密存储',
  member_level VARCHAR(20)     DEFAULT NULL            COMMENT '会员等级（仅客户端）',
  points       INT             NOT NULL DEFAULT 0      COMMENT '积分',
  work_no      VARCHAR(30)     DEFAULT NULL            COMMENT '工号（仅员工）',
  dept         VARCHAR(50)     DEFAULT NULL            COMMENT '所属部门/车队',
  plate_no     VARCHAR(20)     DEFAULT NULL            COMMENT '常用车牌（仅司机）',
  vehicle_model VARCHAR(50)    DEFAULT NULL            COMMENT '车型（仅司机，如 江淮骏铃 V6 冷藏车）',
  temp_control VARCHAR(30)     DEFAULT NULL            COMMENT '温区（仅司机，如 10~28℃ 恒温）',
  title        VARCHAR(50)     DEFAULT NULL            COMMENT '职位/身份描述',
  rating       DECIMAL(2,1)    NOT NULL DEFAULT 0.0    COMMENT '司机评分 0.0-5.0',
  status       VARCHAR(20)     NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE 正常 / DISABLED 停用',
  last_login_at DATETIME       DEFAULT NULL            COMMENT '最后登录时间',
  online_seconds INT           NOT NULL DEFAULT 0      COMMENT '当日累计在线秒数（客户端心跳累加）',
  online_date   DATE           DEFAULT NULL            COMMENT 'online_seconds 归属日期，跨天自动归零',
  last_heartbeat_at DATETIME   DEFAULT NULL            COMMENT '最后一次心跳时间，超过 5 分钟视为已离线',
  -- 员工身份（原 sys_staff 并入）：管理员先录工号 + 绑定码，员工首次登录用工号认领。
  -- 未认领的行 openid 为空、status 为 UNBOUND，登录入口一律拦住：
  -- 工号是「预置档案」，不是「可登录账号」。
  bind_code    VARCHAR(10)     DEFAULT NULL            COMMENT '首次绑定码（6 位数字），认领后置空',
  bind_status  TINYINT(1)      NOT NULL DEFAULT 1      COMMENT '1 已认领/无需认领；0 待员工认领',
  bind_at      DATETIME        DEFAULT NULL            COMMENT '认领时间',
  bind_openid  VARCHAR(64)     DEFAULT NULL            COMMENT '认领所用 openid，便于解绑审计',
  staff_remark VARCHAR(255)    DEFAULT NULL            COMMENT '员工备注（管理员填写）',
  -- 订阅消息额度（原 message_subscribe 并入）：业务上只有 alarm / eta 两类模板
  sub_alarm_quota  INT         NOT NULL DEFAULT 0      COMMENT '告警模板剩余推送次数',
  sub_alarm_total  INT         NOT NULL DEFAULT 0      COMMENT '告警模板累计授权次数',
  sub_alarm_banned TINYINT(1)  NOT NULL DEFAULT 0      COMMENT '1 用户拒收告警模板（微信 43101）',
  sub_eta_quota    INT         NOT NULL DEFAULT 0      COMMENT '到达/订单状态模板剩余次数',
  sub_eta_total    INT         NOT NULL DEFAULT 0      COMMENT '到达/订单状态模板累计授权次数',
  sub_eta_banned   TINYINT(1)  NOT NULL DEFAULT 0      COMMENT '1 用户拒收到达模板',
  sub_updated_at   DATETIME    DEFAULT NULL            COMMENT '额度最近变动时间',
  created_at   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_user_account (account),
  UNIQUE KEY uk_user_openid (openid),
  KEY idx_user_role_status (role_code, status),
  -- 工号不加唯一键：客户端/客服档案里 work_no 可能是空串，MySQL 唯一键对空串会互相冲突。
  -- 唯一性由 AdminService 在录入时校验（同 work_no 只能有一条档案）。
  KEY idx_user_work_no (work_no),
  KEY idx_user_bind (bind_status, role_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='账号主表（四端共用）';

-- 2. 系统参数（阈值、费率、订阅模板，管理员端「参数配置」页读写）
CREATE TABLE sys_config (
  id         INT UNSIGNED  NOT NULL AUTO_INCREMENT COMMENT '配置 ID',
  cfg_key    VARCHAR(64)   NOT NULL                COMMENT '参数键，如 threshold.temp_max',
  cfg_value  VARCHAR(255)  NOT NULL                COMMENT '参数值（统一按字符串存，应用层按 value_type 转换）',
  cfg_group  VARCHAR(32)   NOT NULL                COMMENT '分组：threshold/fee/subscribe',
  value_type VARCHAR(16)   NOT NULL DEFAULT 'string' COMMENT 'string/int/decimal/boolean',
  remark     VARCHAR(255)  DEFAULT NULL            COMMENT '中文说明，同时作为前端表单标签',
  updated_at DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_cfg_key (cfg_key),
  KEY idx_cfg_group (cfg_group)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='系统参数';

-- 3. 用户地址簿（对应 mock/user.js defaultAddress）
--    与运单里的收发货信息分开：运单存的是"下单那一刻的快照"，
--    用户事后改地址库不会影响历史运单。
CREATE TABLE user_address (
  id         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '地址 ID',
  user_id    BIGINT UNSIGNED NOT NULL                COMMENT '所属用户',
  contact    VARCHAR(50)     NOT NULL                COMMENT '联系人',
  phone      VARCHAR(20)     NOT NULL                COMMENT '联系电话',
  city       VARCHAR(50)     NOT NULL                COMMENT '城市',
  detail     VARCHAR(255)    NOT NULL                COMMENT '详细地址',
  is_default TINYINT(1)      NOT NULL DEFAULT 0      COMMENT '是否默认地址',
  created_at DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  KEY idx_addr_user (user_id, is_default),
  CONSTRAINT fk_addr_user FOREIGN KEY (user_id) REFERENCES sys_user (id)
    ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='用户地址簿';

-- ============================================================================
-- 二、档案与字典
-- ============================================================================

-- 4. 宠物档案（对应 mock/pet.js pets）
CREATE TABLE pet_profile (
  id         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '宠物 ID',
  owner_id   BIGINT UNSIGNED NOT NULL                COMMENT '主人账号 ID',
  name       VARCHAR(30)     NOT NULL                COMMENT '宠物名',
  species    VARCHAR(10)     NOT NULL                COMMENT '物种：猫/狗',
  breed      VARCHAR(30)     DEFAULT NULL            COMMENT '品种',
  gender     CHAR(1)         DEFAULT NULL            COMMENT '公/母',
  age_month  SMALLINT UNSIGNED DEFAULT NULL          COMMENT '月龄',
  weight     DECIMAL(5,2)    DEFAULT NULL            COMMENT '体重 kg',
  vaccinated TINYINT(1)      NOT NULL DEFAULT 0      COMMENT '是否已接种疫苗',
  color      VARCHAR(16)     DEFAULT NULL            COMMENT '代表色，前端画头像底色用',
  habit      VARCHAR(255)    DEFAULT NULL            COMMENT '习性备注，如"怕生，避免同舱"',
  avatar     VARCHAR(255)    DEFAULT NULL            COMMENT '照片 URL',
  is_deleted TINYINT(1)      NOT NULL DEFAULT 0      COMMENT '逻辑删除：1 已删',
  created_at DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  updated_at DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  KEY idx_pet_owner (owner_id, is_deleted),
  CONSTRAINT fk_pet_owner FOREIGN KEY (owner_id) REFERENCES sys_user (id)
    ON DELETE RESTRICT ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='宠物档案';

-- 5. 增值服务字典（对应 mock 下单页 services 及单价）
CREATE TABLE service_item (
  id          INT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '服务项 ID',
  code        VARCHAR(30)  NOT NULL                COMMENT '服务代码，如 HENGWEN_FEED',
  name        VARCHAR(30)  NOT NULL                COMMENT '服务名称，如 恒温舱',
  price       DECIMAL(8,2) NOT NULL DEFAULT 0.00   COMMENT '单价（元）',
  description VARCHAR(100) DEFAULT NULL            COMMENT '服务说明',
  enabled     TINYINT(1)   NOT NULL DEFAULT 1      COMMENT '是否上架',
  sort_no     INT          NOT NULL DEFAULT 0      COMMENT '排序',
  PRIMARY KEY (id),
  UNIQUE KEY uk_service_code (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='增值服务字典';

-- ============================================================================
-- 三、运单主线
-- ============================================================================

-- 6. 运单主表（对应 mock/waybill.js waybills）
CREATE TABLE waybill (
  id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '运单 ID',
  waybill_no    VARCHAR(32)     NOT NULL                COMMENT '运单号，如 PT202610260001',
  owner_id      BIGINT UNSIGNED NOT NULL                COMMENT '下单用户',
  pet_id        BIGINT UNSIGNED NOT NULL                COMMENT '承运宠物',
  driver_id     BIGINT UNSIGNED DEFAULT NULL            COMMENT '承运司机，NULL 表示待分配',
  status        VARCHAR(20)     NOT NULL DEFAULT 'PENDING_PICKUP'
                COMMENT 'PENDING_PICKUP 待揽收 / IN_TRANSIT 运输中 / DELIVERED 已签收 / CANCELLED 已取消',
  from_city     VARCHAR(50)     NOT NULL                COMMENT '发货城市',
  from_detail   VARCHAR(255)    NOT NULL                COMMENT '发货详细地址',
  from_contact  VARCHAR(50)     NOT NULL                COMMENT '发货联系人',
  from_phone    VARCHAR(20)     NOT NULL                COMMENT '发货联系电话',
  to_city       VARCHAR(50)     NOT NULL                COMMENT '收货城市',
  to_detail     VARCHAR(255)    NOT NULL                COMMENT '收货详细地址',
  to_contact    VARCHAR(50)     NOT NULL                COMMENT '收货联系人',
  to_phone      VARCHAR(20)     NOT NULL                COMMENT '收货联系电话',
  fee           DECIMAL(10,2)   NOT NULL DEFAULT 0.00   COMMENT '运费总额（基础费 + 服务项）',
  base_fee      DECIMAL(10,2)   NOT NULL DEFAULT 0.00   COMMENT '下单时的基础费快照',
  distance_total INT            NOT NULL DEFAULT 0      COMMENT '规划总里程（米）',
  distance_done  INT            NOT NULL DEFAULT 0      COMMENT '已完成里程（米），由轨迹点回写',
  progress      TINYINT UNSIGNED NOT NULL DEFAULT 0     COMMENT '运输进度 0-100',
  estimate_time DATETIME        DEFAULT NULL            COMMENT '承诺送达时间',
  pickup_time   DATETIME        DEFAULT NULL            COMMENT '揽收完成时间',
  delivered_time DATETIME       DEFAULT NULL            COMMENT '签收时间',
  handover_time  DATETIME       DEFAULT NULL            COMMENT '到站交付时间（司机确认交付给站点/客户，不同于客户签收）',
  -- 签收留证（原 sign_record 并入）：签收与运单 1:1，一张单只能签一次，
  -- 单独建表换不来任何查询能力，反而每次详情都要再 join 一次。
  sign_receipt_no VARCHAR(32)   DEFAULT NULL            COMMENT '回执编号',
  sign_name      VARCHAR(50)    DEFAULT NULL            COMMENT '签收人姓名',
  sign_spirit    TINYINT(1)     NOT NULL DEFAULT 0      COMMENT '健康检查：精神状态',
  sign_injury    TINYINT(1)     NOT NULL DEFAULT 0      COMMENT '健康检查：体表外伤',
  sign_temp      TINYINT(1)     NOT NULL DEFAULT 0      COMMENT '健康检查：体温正常',
  sign_eat       TINYINT(1)     NOT NULL DEFAULT 0      COMMENT '健康检查：进食饮水',
  health_pass    TINYINT(1)     NOT NULL DEFAULT 0      COMMENT '四项健康检查是否全部通过',
  sign_photo_urls JSON          DEFAULT NULL            COMMENT '现场照片 URL 数组',
  signature_url  VARCHAR(255)   DEFAULT NULL            COMMENT '手写签名图 URL',
  sign_remark    VARCHAR(255)   DEFAULT NULL            COMMENT '签收备注',
  cancel_time   DATETIME        DEFAULT NULL            COMMENT '取消时间',
  cancel_reason VARCHAR(100)    DEFAULT NULL            COMMENT '取消原因',
  remark        VARCHAR(255)    DEFAULT NULL            COMMENT '备注',
  created_at    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '下单时间',
  updated_at    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_waybill_no (waybill_no),
  -- 回执编号允许为空（未签收），MySQL 唯一键允许多个 NULL
  UNIQUE KEY uk_sign_receipt (sign_receipt_no),
  KEY idx_waybill_owner (owner_id, status, created_at),
  KEY idx_waybill_driver (driver_id, status),
  KEY idx_waybill_status_time (status, created_at),
  CONSTRAINT fk_waybill_owner FOREIGN KEY (owner_id) REFERENCES sys_user (id)
    ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT fk_waybill_pet FOREIGN KEY (pet_id) REFERENCES pet_profile (id)
    ON DELETE RESTRICT ON UPDATE CASCADE,
  CONSTRAINT fk_waybill_driver FOREIGN KEY (driver_id) REFERENCES sys_user (id)
    ON DELETE SET NULL ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='运单主表';

-- 7. 运单事件（对应 mock 运单 detail 的 timeline，也是司机接单/拒单的流水）
CREATE TABLE waybill_event (
  id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '事件 ID',
  waybill_id  BIGINT UNSIGNED NOT NULL                COMMENT '所属运单',
  event_type  VARCHAR(30)     NOT NULL                COMMENT 'CREATE/ACCEPT/REJECT/PICKUP/TRANSIT/ARRIVE_HUB/DELIVER/SIGN/CANCEL',
  title       VARCHAR(50)     NOT NULL                COMMENT '事件标题，如"揽收完成"',
  description VARCHAR(255)    DEFAULT NULL            COMMENT '事件描述，如"北京望京站点，称重 4.2kg"',
  event_time  DATETIME        NOT NULL                COMMENT '发生时间',
  operator_id BIGINT UNSIGNED DEFAULT NULL            COMMENT '操作人，NULL 表示系统触发',
  sort_no     INT             NOT NULL DEFAULT 0      COMMENT '展示顺序',
  created_at  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '入库时间',
  PRIMARY KEY (id),
  KEY idx_event_waybill (waybill_id, sort_no),
  CONSTRAINT fk_event_waybill FOREIGN KEY (waybill_id) REFERENCES waybill (id)
    ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='运单事件流水';

-- 8. 运单服务明细（一个运单多条，冗余名称与单价，保证历史可追溯）
CREATE TABLE waybill_service (
  id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '明细 ID',
  waybill_id   BIGINT UNSIGNED NOT NULL                COMMENT '所属运单',
  service_code VARCHAR(30)     NOT NULL                COMMENT '服务代码',
  service_name VARCHAR(30)     NOT NULL                COMMENT '服务名称快照',
  price        DECIMAL(8,2)    NOT NULL DEFAULT 0.00   COMMENT '下单时单价快照',
  PRIMARY KEY (id),
  UNIQUE KEY uk_ws (waybill_id, service_code),
  CONSTRAINT fk_ws_waybill FOREIGN KEY (waybill_id) REFERENCES waybill (id)
    ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='运单增值服务明细';

-- 10.5 规划路径（运单级的途经点序列，OFF_ROUTE 判定的基线）
-- 为什么单独建表而不是复用 track_point：轨迹是「走过哪」，路径是「该走哪」，
-- 前者每 3 分钟一条、只增不改，后者在派单时一次性写入、可被重新规划覆盖。
-- cumulative_km 是冗余字段（可由逐段里程累加得到），但告警扫描每轮都要按
-- 「已行驶里程 → 路径位置」反查，实时累加会把这个 O(1) 操作变成 O(n)。
CREATE TABLE waybill_route (
  id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '路径点 ID',
  waybill_id    BIGINT UNSIGNED NOT NULL                COMMENT '所属运单',
  seq           INT             NOT NULL                COMMENT '序号，从 1 开始',
  name          VARCHAR(50)     DEFAULT NULL            COMMENT '节点名称：起点 / 途经城市 / 终点',
  lng           DECIMAL(10,6)   NOT NULL                COMMENT '经度',
  lat           DECIMAL(10,6)   NOT NULL                COMMENT '纬度',
  leg_km        DECIMAL(8,2)    NOT NULL DEFAULT 0.00   COMMENT '距上一个节点的里程',
  cumulative_km DECIMAL(8,2)    NOT NULL DEFAULT 0.00   COMMENT '从起点累计里程（冗余，便于按里程插值）',
  planned_at    DATETIME        DEFAULT NULL            COMMENT '计划到达该节点的时间',
  created_at    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_route_seq (waybill_id, seq),
  CONSTRAINT fk_route_waybill FOREIGN KEY (waybill_id) REFERENCES waybill (id)
    ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='规划路径（途经点序列）';

-- ============================================================================
-- 四、过程数据（轨迹 / 环境 / 停留点）
-- ============================================================================

-- 9. 轨迹点（对应 mock 运单 route 数组，真实环境由司机端上报写入）
CREATE TABLE track_point (
  id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '轨迹点 ID',
  waybill_id  BIGINT UNSIGNED NOT NULL                COMMENT '所属运单',
  seq         INT UNSIGNED    NOT NULL                COMMENT '序号，从 1 递增',
  lng         DECIMAL(10,6)   NOT NULL                COMMENT '经度',
  lat         DECIMAL(10,6)   NOT NULL                COMMENT '纬度',
  speed       SMALLINT        NOT NULL DEFAULT 0      COMMENT '瞬时速度 km/h',
  mileage     INT             NOT NULL DEFAULT 0      COMMENT '累计里程（米）',
  direction   SMALLINT        DEFAULT NULL            COMMENT '方向角 0-359',
  source      VARCHAR(10)     NOT NULL DEFAULT 'GPS'
              COMMENT '坐标来源：GPS 真实定位 / REPORT 司机端上报 / MOCK 定位权限未开时的模拟坐标（不计里程、不参与停留点与偏离判定、不参与 ETA 提速）/ SIM 服务端仿真',
  reported_at DATETIME        NOT NULL                COMMENT '上报时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_track_seq (waybill_id, seq),
  KEY idx_track_time (waybill_id, reported_at),
  CONSTRAINT fk_track_waybill FOREIGN KEY (waybill_id) REFERENCES waybill (id)
    ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='轨迹点';

-- 10. 环境采样（对应 mock/env.js 四路序列：温度/湿度/震动/氧气）
CREATE TABLE env_sample (
  id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '采样 ID',
  waybill_id  BIGINT UNSIGNED NOT NULL                COMMENT '所属运单',
  sampled_at  DATETIME        NOT NULL                COMMENT '采样时刻',
  temperature DECIMAL(4,1)    DEFAULT NULL            COMMENT '舱内温度 ℃',
  humidity    DECIMAL(4,1)    DEFAULT NULL            COMMENT '舱内湿度 %',
  shock       DECIMAL(3,1)    DEFAULT NULL            COMMENT '震动峰值 g',
  oxygen      DECIMAL(4,1)    DEFAULT NULL            COMMENT '含氧量 %',
  PRIMARY KEY (id),
  UNIQUE KEY uk_env_time (waybill_id, sampled_at),
  KEY idx_env_waybill (waybill_id),
  CONSTRAINT fk_env_waybill FOREIGN KEY (waybill_id) REFERENCES waybill (id)
    ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='环境采样';

-- 11. 停留点（DBSCAN 聚类产出，论文第四章的实验结果落库表）
CREATE TABLE stop_point (
  id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '停留点 ID',
  waybill_id   BIGINT UNSIGNED NOT NULL                COMMENT '所属运单',
  start_time   DATETIME        NOT NULL                COMMENT '停留开始',
  end_time     DATETIME        NOT NULL                COMMENT '停留结束',
  duration_sec INT UNSIGNED    NOT NULL                COMMENT '停留时长（秒）',
  lng          DECIMAL(10,6)   NOT NULL                COMMENT '停留中心经度',
  lat          DECIMAL(10,6)   NOT NULL                COMMENT '停留中心纬度',
  radius_m     DECIMAL(6,1)    NOT NULL DEFAULT 0.0    COMMENT '簇内最大半径（米）',
  point_count  INT UNSIGNED    NOT NULL DEFAULT 0      COMMENT '参与聚类的轨迹点数',
  stop_type    VARCHAR(20)     NOT NULL DEFAULT 'UNKNOWN'
               COMMENT 'SERVICE_AREA 服务区 / TRAFFIC 拥堵 / SIGNAL 等灯 / ANOMALY 异常 / UNKNOWN',
  is_anomaly   TINYINT(1)      NOT NULL DEFAULT 0      COMMENT '是否判定为异常停留',
  algorithm    VARCHAR(20)     NOT NULL DEFAULT 'DBSCAN' COMMENT '识别算法：DBSCAN/KMEANS/RULE',
  epsilon_m    DECIMAL(6,1)    DEFAULT NULL            COMMENT '聚类半径参数 ε',
  min_pts      SMALLINT UNSIGNED DEFAULT NULL          COMMENT '最小点数参数 MinPts',
  created_at   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '入库时间',
  PRIMARY KEY (id),
  KEY idx_stop_waybill (waybill_id, start_time),
  KEY idx_stop_anomaly (is_anomaly, duration_sec),
  CONSTRAINT fk_stop_waybill FOREIGN KEY (waybill_id) REFERENCES waybill (id)
    ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='停留点（算法产出）';

-- ============================================================================
-- 五、告警与消息
-- ============================================================================

-- 12. 告警规则（管理员端「参数配置」可改阈值，规则引擎按此执行）
CREATE TABLE alarm_rule (
  id             INT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '规则 ID',
  code           VARCHAR(30)  NOT NULL                COMMENT '规则代码：TEMP_HIGH/SHOCK/STILL/OFF_ROUTE/TIMEOUT',
  name           VARCHAR(50)  NOT NULL                COMMENT '规则名称',
  level          VARCHAR(20)  NOT NULL                COMMENT '触发级别：CRITICAL/WARNING/INFO',
  expression     VARCHAR(255) NOT NULL                COMMENT '表达式说明，前端直接展示',
  threshold_value DECIMAL(8,2) DEFAULT NULL           COMMENT '阈值数值',
  threshold_unit  VARCHAR(10) DEFAULT NULL            COMMENT '阈值单位：℃/%/g/分钟',
  duration_sec   INT UNSIGNED NOT NULL DEFAULT 0      COMMENT '持续窗口（秒），0 表示单点触发',
  enabled        TINYINT(1)   NOT NULL DEFAULT 1      COMMENT '是否启用',
  remark         VARCHAR(255) DEFAULT NULL            COMMENT '说明',
  updated_at     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_rule_code (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='告警规则';

-- 13. 告警记录（对应 mock/alarm.js alarms）
--     规则快照：expression / threshold / actual 在下发时就固化，
--     事后改规则不会让历史告警的说法跟着变，这是审计的基本要求。
CREATE TABLE alarm_record (
  id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '告警 ID',
  waybill_id      BIGINT UNSIGNED NOT NULL                COMMENT '所属运单',
  rule_code       VARCHAR(30)     NOT NULL                COMMENT '触发规则代码',
  level           VARCHAR(20)     NOT NULL                COMMENT 'CRITICAL/WARNING/INFO',
  title           VARCHAR(100)    NOT NULL                COMMENT '告警标题',
  description     VARCHAR(500)    DEFAULT NULL            COMMENT '告警描述',
  rule_expression VARCHAR(255)    DEFAULT NULL            COMMENT '触发时规则表达式快照',
  threshold_value DECIMAL(8,2)    DEFAULT NULL            COMMENT '触发时阈值快照',
  actual_value    VARCHAR(30)     DEFAULT NULL            COMMENT '实测值，如 30.0℃',
  alarm_time      DATETIME        NOT NULL                COMMENT '触发时间',
  handled         TINYINT(1)      NOT NULL DEFAULT 0      COMMENT '是否已处理',
  handler_id      BIGINT UNSIGNED DEFAULT NULL            COMMENT '处理人',
  handler_name    VARCHAR(50)     DEFAULT NULL            COMMENT '处理人显示名（含角色，如"黄海（承运司机）"）',
  handle_note     VARCHAR(255)    DEFAULT NULL            COMMENT '处理说明',
  handle_time     DATETIME        DEFAULT NULL            COMMENT '处理时间',
  created_at      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '入库时间',
  PRIMARY KEY (id),
  KEY idx_alarm_waybill (waybill_id, alarm_time),
  KEY idx_alarm_pending (level, handled, alarm_time),
  CONSTRAINT fk_alarm_waybill FOREIGN KEY (waybill_id) REFERENCES waybill (id)
    ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='告警记录';

-- 14. 站内消息（对应 mock/message.js messages）
CREATE TABLE message (
  id         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '消息 ID',
  user_id    BIGINT UNSIGNED NOT NULL                COMMENT '接收人',
  msg_type   VARCHAR(20)     NOT NULL                COMMENT 'ALARM 告警 / WAYBILL 运单 / SYSTEM 系统',
  title      VARCHAR(100)    NOT NULL                COMMENT '标题',
  content    VARCHAR(500)    NOT NULL                COMMENT '正文',
  is_read    TINYINT(1)      NOT NULL DEFAULT 0      COMMENT '是否已读',
  link_page  VARCHAR(100)    DEFAULT NULL            COMMENT '点击跳转页面路径',
  link_id    VARCHAR(64)     DEFAULT NULL            COMMENT '跳转携带的业务 ID',
  created_at DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (id),
  KEY idx_msg_user (user_id, is_read, created_at),
  CONSTRAINT fk_msg_user FOREIGN KEY (user_id) REFERENCES sys_user (id)
    ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='站内消息';

-- ============================================================================
-- 六、算法结果
-- ============================================================================

-- 15. ETA 预测记录（对应 mock/eta.js 三模型对比，论文第五章实验数据来源）
--     mae_min 在真实到达后回填，一组 (waybill, model) 可有多条随时间刷新的预测。
CREATE TABLE eta_prediction (
  id           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '预测 ID',
  waybill_id   BIGINT UNSIGNED NOT NULL                COMMENT '所属运单',
  model_key    VARCHAR(20)     NOT NULL                COMMENT 'linear 线性外推 / history 历史均值 / kalman 卡尔曼 / fusion 融合',
  predicted_at DATETIME        NOT NULL                COMMENT '预测发生的时刻',
  eta_time     DATETIME        NOT NULL                COMMENT '预测到达时刻',
  remain_min   INT             NOT NULL DEFAULT 0      COMMENT '预计剩余分钟',
  remain_km    DECIMAL(8,2)    NOT NULL DEFAULT 0.00   COMMENT '预计剩余里程 km',
  confidence   DECIMAL(3,2)    NOT NULL DEFAULT 0.00   COMMENT '置信度 0-1',
  mae_min      DECIMAL(8,2)    DEFAULT NULL            COMMENT '实际到达后回填的误差（分钟）',
               -- 原来写的是 DECIMAL(5,2)，上限 999.99 分钟；隔天才签收的单误差能到四位数，
               -- 一条这样的数据就让整批回填 update 抛 Data truncation，ETA 任务整轮失败。
               -- 放宽到 DECIMAL(8,2) 后加上 SQL 里的 LEAST 兜底，不再由单条数据决定成败
  is_fusion    TINYINT(1)      NOT NULL DEFAULT 0      COMMENT '是否融合结果',
  PRIMARY KEY (id),
  KEY idx_eta_waybill (waybill_id, model_key, predicted_at),
  CONSTRAINT fk_eta_waybill FOREIGN KEY (waybill_id) REFERENCES waybill (id)
    ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='ETA 预测记录';

-- ============================================================================
-- 视图（4 个，均为只读；不含任何写入）
--
-- 为什么用视图：这几处「多表 join + 取最新一条」的拼装被同一批页面反复用到
-- （列表页、详情页、客服工单池、管理端看板），写在 mapper 里就是同一段 SQL
-- 抄四遍，改字段时漏一处就出错。固化进视图后，后端只写 WHERE 和 ORDER BY。
--
-- 视图不减少物理表：16 张表都有写入方（每张都有实体 + mapper + 对应接口），
-- 视图替代不了任何一张，只能在读取侧把 join 收口。
--
-- 执行计划实测（MySQL 8.0.46，EXPLAIN 输出）：
--   · v_waybill_list / v_alarm_detail 为 merge 算法：EXPLAIN 里各表 select_type
--     均为 SIMPLE，WHERE 条件能下推到基表，走 idx_waybill_owner / idx_alarm_pending。
--     因此列表页分页用视图不会退化成「先全表算一遍再过滤」。
--   · v_eta_compare（派生表聚合）/ v_admin_overview（标量子查询）不能 merge，
--     会物化后再算。两者结果集都很小（每单每模型一行 / 恒定一行），可以接受。
-- ============================================================================

-- 视图 1：运单宽表（列表、详情、环境曲线、ETA 四个接口共用）
-- 一单一行，把宠物、司机、最新一条环境采样都带出来。
-- 最新采样用「相关子查询 + ORDER BY sampled_at DESC LIMIT 1」而不是 MAX(id)：
-- 插入顺序不一定等于采样时间顺序，且这样能走 uk_env_time 索引。
-- 口径说明：不筛 pet_profile.is_deleted —— 运单是历史凭证，
-- 宠物档案被逻辑删除后，老运单仍要能显示「当时托运的是哪只猫」。
CREATE OR REPLACE VIEW v_waybill_list AS
SELECT w.id,
       w.waybill_no,
       w.owner_id,
       w.pet_id,
       w.driver_id,
       w.status,
       w.from_city, w.from_detail, w.from_contact, w.from_phone,
       w.to_city, w.to_detail, w.to_contact, w.to_phone,
       w.fee, w.base_fee,
       w.distance_total, w.distance_done, w.progress,
       w.estimate_time, w.pickup_time, w.handover_time, w.delivered_time,
       w.cancel_time, w.cancel_reason, w.created_at,
       p.name          AS pet_name,
       p.breed         AS pet_breed,
       p.species       AS pet_species,
       p.weight        AS pet_weight,
       p.color         AS pet_color,
       d.real_name     AS driver_name,
       d.phone         AS driver_phone,
       d.plate_no      AS plate_no,
       d.vehicle_model AS vehicle_model,
       d.temp_control  AS temp_control,
       e.temperature, e.humidity, e.shock, e.oxygen, e.sampled_at
FROM waybill w
         JOIN pet_profile p ON p.id = w.pet_id
         LEFT JOIN sys_user d ON d.id = w.driver_id
         LEFT JOIN env_sample e ON e.id = (
             SELECT e2.id FROM env_sample e2 WHERE e2.waybill_id = w.id
             ORDER BY e2.sampled_at DESC, e2.id DESC LIMIT 1
         );

-- 视图 2：告警宽表（客服工单池、告警列表、告警详情共用）
-- 告警表只存 rule_code，页面要显示规则中文名和运单号，这两次 join 每处都要写。
-- owner_id / driver_id 不展示，但客户端与司机端要按归属过滤工单，故一并带出。
-- 级别排序（CRITICAL 优先）留给调用方的 ORDER BY，不放进视图：
-- 视图里写 ORDER BY 在 MySQL 会被优化器忽略，写进去反而误导。
CREATE OR REPLACE VIEW v_alarm_detail AS
SELECT a.id,
       a.waybill_id,
       w.waybill_no,
       w.owner_id,
       w.driver_id,
       p.name          AS pet_name,
       a.rule_code,
       r.name          AS rule_name,
       a.level,
       a.title,
       a.description,
       a.rule_expression,
       a.threshold_value,
       a.actual_value,
       a.alarm_time,
       a.handled,
       a.handler_name,
       a.handle_note,
       a.handle_time
FROM alarm_record a
         JOIN waybill w ON w.id = a.waybill_id
         LEFT JOIN pet_profile p ON p.id = w.pet_id
         LEFT JOIN alarm_rule r ON r.code = a.rule_code;

-- 视图 3：ETA 三模型对比（论文第 5 章取数 + sql/03_queries.sql 核对）
-- 每个运单只取最后一轮预测（MAX(predicted_at)），一个模型一行，横向可比。
-- lag_min = 预测到达 − 承诺到达：正数表示预测比承诺晚，负数表示早。
-- 已知局限：若某模型在最后一轮没产出预测，该行就缺失（不会补 NULL 行），
-- 这是「同一时刻横向对比」的必然结果，论文里按实际参与模型数统计样本量。
CREATE OR REPLACE VIEW v_eta_compare AS
SELECT p.waybill_id,
       w.waybill_no,
       p.model_key,
       p.predicted_at,
       p.eta_time,
       p.remain_min,
       p.remain_km,
       p.confidence,
       p.mae_min,
       p.is_fusion,
       TIMESTAMPDIFF(MINUTE, w.estimate_time, p.eta_time) AS lag_min
FROM eta_prediction p
         JOIN waybill w ON w.id = p.waybill_id
         JOIN (SELECT waybill_id, MAX(predicted_at) AS mx
               FROM eta_prediction
               GROUP BY waybill_id) m
              ON m.waybill_id = p.waybill_id AND m.mx = p.predicted_at;

-- 视图 4：管理端看板指标（GET /admin/dashboard 的 stats 一次取完）
-- 原来 7 条 count 分 7 次往返，现在 1 条。
-- 口径与 Java 侧逐条对齐，避免视图与代码各说各话：
--   · user_count / carrier_count 统计全部账号行（含尚未认领的 status='UNBOUND'），
--     与「账号管理」页的总数一致，不是「已绑定微信的账号数」
--   · in_transit 含 ARRIVED：到站但未签收的单对管理员仍算在路上
--   · on_time_rate 只统计已签收单；无已签收单时返回 100.0（与 Service 的兜底一致），
--     除零用 IFNULL 兜住，否则空库时返回 NULL 会让前端图表断掉
CREATE OR REPLACE VIEW v_admin_overview AS
SELECT (SELECT COUNT(*) FROM waybill)                                            AS total_waybill,
       (SELECT COUNT(*) FROM waybill WHERE status IN ('IN_TRANSIT', 'ARRIVED'))   AS in_transit,
       (SELECT COUNT(*) FROM waybill WHERE status = 'PENDING_PICKUP')             AS pending_pickup,
       (SELECT COUNT(*) FROM waybill WHERE status = 'DELIVERED')                  AS delivered,
       (SELECT COUNT(*) FROM alarm_record WHERE handled = 0)                      AS unhandled_alarm,
       (SELECT COUNT(*) FROM sys_user)                                            AS user_count,
       (SELECT COUNT(*) FROM sys_user WHERE role_code = 'DRIVER')                 AS carrier_count,
       IFNULL((SELECT ROUND(100 * SUM(CASE
                                          WHEN delivered_time IS NULL
                                              OR estimate_time IS NULL
                                              OR delivered_time <= estimate_time
                                              THEN 1 ELSE 0 END) / COUNT(*), 1)
               FROM waybill
               WHERE status = 'DELIVERED'), 100.0)                                AS on_time_rate;
