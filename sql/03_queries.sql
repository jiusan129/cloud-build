-- ============================================================================
--  宠物运输全程监控系统 · 常用查询（Navicat 直接打开执行）
--  库    : pet_transport @ 127.0.0.1:3308
--  用法  : Navicat 里双击打开本文件 → 选中单条语句 → Ctrl+R / 运行当前语句
-- ============================================================================

USE pet_transport;

-- ---------------------------------------------------------------- 1 对象清单
-- 核对表 / 视图是否齐全：应为 16 张表 + 4 个视图
--   v_waybill_list   运单宽表     列表 / 详情 / 环境曲线 / ETA 四个接口共用
--   v_alarm_detail   告警宽表     客服工单池 / 告警列表 / 告警详情
--   v_eta_compare    ETA 对比     论文第 5 章取数
--   v_admin_overview 看板指标     GET /admin/dashboard
SELECT table_name        AS 对象名,
       CASE table_type WHEN 'VIEW' THEN '视图' ELSE '表' END AS 类型,
       table_rows        AS 预估行数,
       ROUND(data_length / 1024 / 1024, 2) AS 占用MB,
       table_comment     AS 说明
FROM information_schema.tables
WHERE table_schema = 'pet_transport'
ORDER BY table_type DESC, table_name;

-- ---------------------------------------------------------------- 2 运单总览
SELECT id, waybill_no, status, pet_name, pet_breed, from_city, to_city,
       fee, distance_done, distance_total, progress, estimate_time,
       sampled_at AS 最后采样
FROM v_waybill_list
ORDER BY created_at DESC;

-- ---------------------------------------------------------------- 3 在途运单 + 最新一次采样
-- 视图 v_waybill_list 已经把「最新一条 env_sample」算好（相关子查询 + 索引），
-- 原来这里要自己写 LEFT JOIN 派生表，现在直接选列即可。
SELECT waybill_no            AS 运单号,
       status                AS 状态,
       progress              AS 进度,
       sampled_at            AS 采样时间,
       temperature           AS 温度,
       humidity              AS 湿度,
       shock                 AS 震动g,
       oxygen                AS 含氧量
FROM v_waybill_list
WHERE status = 'IN_TRANSIT'
ORDER BY id;

-- ---------------------------------------------------------------- 4 未处理告警
-- handled = 0 即待处理；客服端工单列表用的就是这个条件。
-- 「运单号 / 宠物名 / 规则中文名」三次 join 由视图 v_alarm_detail 承担，
-- 排序仍写在这里：视图里的 ORDER BY 会被优化器忽略，放进去只会误导。
SELECT id, waybill_no AS 运单号, rule_code AS 规则, level AS 级别,
       title AS 标题, actual_value AS 实测值, threshold_value AS 触发阈值,
       alarm_time AS 告警时间
FROM v_alarm_detail
WHERE handled = 0
ORDER BY FIELD(level, 'CRITICAL', 'WARNING', 'INFO'), alarm_time DESC;

-- ---------------------------------------------------------------- 5 告警按规则汇总
SELECT rule_code AS 规则, level AS 级别, COUNT(*) AS 条数,
       SUM(handled = 0) AS 待处理, MAX(alarm_time) AS 最近一次
FROM alarm_record
GROUP BY rule_code, level
ORDER BY 条数 DESC;

-- ---------------------------------------------------------------- 6 某单轨迹（最近 20 点）
-- 换单号改 where 条件即可
SELECT seq AS 序号, lng AS 经度, lat AS 纬度, speed AS 速度, mileage AS 里程, reported_at AS 上报时间
FROM track_point
WHERE waybill_id = 1
ORDER BY seq DESC
LIMIT 20;

-- ---------------------------------------------------------------- 7 停留点（DBSCAN 结果）
SELECT s.waybill_id AS 运单, s.start_time AS 开始, s.end_time AS 结束,
       s.duration_sec AS 时长秒, s.lng AS 经度, s.lat AS 纬度,
       s.radius_m AS 簇半径, s.point_count AS 点数, s.stop_type AS 类型,
       s.is_anomaly AS 异常
FROM stop_point s
ORDER BY s.start_time DESC;

-- ---------------------------------------------------------------- 8 ETA 三模型对比（每单最新一轮）
-- v_eta_compare 已按「每单最后一个预测时刻」收口，一个模型一行。
-- lag_min = 预测到达 − 承诺到达：正数表示预测比承诺晚，负数表示早。
SELECT waybill_id AS 运单, model_key AS 模型, predicted_at AS 预测时刻,
       eta_time AS 预计到达, remain_min AS 剩余分钟, remain_km AS 剩余里程,
       confidence AS 置信度, mae_min AS 实际误差分钟, is_fusion AS 融合,
       lag_min AS 相对承诺
FROM v_eta_compare
ORDER BY waybill_id, model_key;

-- 8.1 论文第 5 章的误差汇总表：按模型聚合（这四个数就是正文里那张表）
-- 口径：只统计已回填 mae_min 的记录（未到达的单没有真值，不能算误差）
SELECT model_key       AS 模型,
       COUNT(*)        AS 样本数,
       ROUND(AVG(mae_min), 2) AS MAE,
       ROUND(SQRT(AVG(mae_min * mae_min)), 2) AS RMSE,
       MAX(mae_min)    AS 最大误差
FROM v_eta_compare
WHERE mae_min IS NOT NULL
GROUP BY model_key
ORDER BY MAE;

-- ---------------------------------------------------------------- 9 温度趋势（近 1 小时，10 分钟一格）
-- 先在外层算出时间桶再聚合，否则 MySQL 8 默认的 only_full_group_by 会报 1055
SELECT waybill_id            AS 运单,
       FROM_UNIXTIME(bucket * 600) AS 时间段,
       COUNT(*)              AS 点数,
       ROUND(AVG(temperature), 1) AS 均温,
       MAX(temperature)      AS 最高,
       MIN(temperature)      AS 最低
FROM (
    SELECT waybill_id, temperature,
           FLOOR(UNIX_TIMESTAMP(sampled_at) / 600) AS bucket
    FROM env_sample
    WHERE sampled_at >= NOW() - INTERVAL 1 HOUR
) t
GROUP BY waybill_id, bucket
ORDER BY 运单, 时间段;

-- ---------------------------------------------------------------- 10 订阅额度台账
-- v1.1 起额度直接挂在 sys_user 上：两类模板各两列，用 UNION ALL 展开成「一行一个模板」
SELECT u.id AS 用户, u.nickname AS 昵称, 'alarm' AS 模板,
       u.sub_alarm_quota AS 剩余次数, u.sub_alarm_total AS 累计授权,
       u.sub_alarm_banned AS 已拒收, u.sub_updated_at AS 最近变动
FROM sys_user u
UNION ALL
SELECT u.id, u.nickname, 'eta',
       u.sub_eta_quota, u.sub_eta_total, u.sub_eta_banned, u.sub_updated_at
FROM sys_user u
ORDER BY 用户, 模板;

-- ---------------------------------------------------------------- 11 未读站内消息
SELECT m.id, u.nickname AS 收件人, m.msg_type AS 类型, m.title AS 标题,
       m.is_read AS 已读, m.created_at AS 时间
FROM message m
LEFT JOIN sys_user u ON u.id = m.user_id
ORDER BY m.created_at DESC
LIMIT 20;

-- ---------------------------------------------------------------- 12 签收记录（字段已并入 waybill）
SELECT w.id, w.waybill_no AS 运单号, w.sign_receipt_no AS 回单号,
       w.sign_name AS 签收人, w.health_pass AS 健康通过, w.delivered_time AS 签收时间
FROM waybill w
WHERE w.sign_receipt_no IS NOT NULL
ORDER BY w.delivered_time DESC;

-- ---------------------------------------------------------------- 13 轨迹来源构成
-- 用来回答「模拟坐标有没有混进真实轨迹」：MOCK 点只应出现在「定位不可用」的时段，
-- 并且它们的 mileage 必须与上一条真实点相同（服务端不计里程）。
SELECT waybill_id AS 运单, source AS 来源, COUNT(*) AS 点数,
       SUM(speed > 0) AS 有速度点数, MIN(reported_at) AS 最早, MAX(reported_at) AS 最晚
FROM track_point
GROUP BY waybill_id, source
ORDER BY waybill_id, source;

-- ---------------------------------------------------------------- 14 管理端看板指标
-- 一行返回 GET /admin/dashboard 的 stats；原来这 8 个数要发 7 条 count。
-- 口径写在视图里，页面、接口、本文件看到的必然是同一套数字。
SELECT total_waybill   AS 运单总数,
       in_transit      AS 在途含待签收,
       pending_pickup  AS 待揽收,
       delivered       AS 已签收,
       unhandled_alarm AS 未处理告警,
       user_count      AS 账号数,
       carrier_count   AS 司机数,
       on_time_rate    AS 准时率
FROM v_admin_overview;

-- ---------------------------------------------------------------- 15 视图清单
-- 答辩时被问「这些视图用在哪」，这一条就是答案：定义 + 消费者
SELECT table_name AS 视图,
       (SELECT COUNT(*) FROM information_schema.columns c
        WHERE c.table_schema = v.table_schema AND c.table_name = v.table_name) AS 列数
FROM information_schema.views v
WHERE v.table_schema = 'pet_transport'
ORDER BY table_name;
