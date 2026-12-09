-- ============================================================================
--  宠物运输全程监控系统 · 视图增量脚本
--  版本    : v1.2 (2026-12-07)
--  用途    : 在不重建表、不动数据的前提下补齐 4 个只读视图。
--            老库升级（v1.1 → v1.2）只跑本文件即可；
--            全新初始化跑 01_schema.sql，其末尾已含同样内容。
--  幂等    : CREATE OR REPLACE 可重复执行
--  注意    : 本文件与 01_schema.sql 的「视图」段是同一份定义，改一处要同步另一处。
-- ============================================================================

USE pet_transport;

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
