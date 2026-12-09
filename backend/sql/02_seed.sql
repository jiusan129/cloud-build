-- ============================================================================
--  宠物运输全程监控系统 · 演示数据
--  依赖 01_schema.sql；按外键顺序插入，可直接执行。
--  数据来源与小程序 mock 层保持一致（mock/user.js、pet.js、waybill.js、
--  alarm.js、message.js、eta.js），便于后端接通后逐屏对照。
--  注：密码统一为 {noop}123456，仅演示环境使用；投产须换成 BCrypt 密文。
-- ============================================================================

USE pet_transport;

SET FOREIGN_KEY_CHECKS = 0;
TRUNCATE TABLE eta_prediction;
TRUNCATE TABLE stop_point;
TRUNCATE TABLE env_sample;
TRUNCATE TABLE track_point;
TRUNCATE TABLE waybill_service;
TRUNCATE TABLE waybill_event;
TRUNCATE TABLE alarm_record;
TRUNCATE TABLE alarm_rule;
TRUNCATE TABLE message;
TRUNCATE TABLE waybill;
TRUNCATE TABLE service_item;
TRUNCATE TABLE pet_profile;
TRUNCATE TABLE user_address;
TRUNCATE TABLE sys_config;
TRUNCATE TABLE sys_user;
SET FOREIGN_KEY_CHECKS = 1;

-- ---------------------------------------------------------------- 账号
-- 1-4 为四个演示账号，5-11 为账号管理页的全量列表
INSERT INTO sys_user (id, account, password, role_code, nickname, real_name, phone, member_level, points,
                      work_no, dept, plate_no, title, rating, status, last_login_at, created_at) VALUES
(1,  'owner',    '{noop}123456', 'OWNER',  '林小满',    '林满',   '13800006688', '黄金会员', 1280, '',       '',                    '',           '宠物主',         0.0, 'ACTIVE',  '2026-10-26 09:12:00', '2026-03-08'),
(2,  'driver',   '{noop}123456', 'DRIVER', '王强',      '王强',   '13900002233', '',         0,    'DRV-0231', '京冀干线运输组',      '京A·8F236',  '高级司机 · 5 年经验', 4.9, 'ACTIVE', '2026-10-26 07:35:00', '2025-11-12'),
(3,  'cs',       '{noop}123456', 'CS',     '陈静',      '陈静',   '13700005566', '',         0,    'CS-008',   '客户服务中心 · 二线',  '',           '客服专员',       0.0, 'ACTIVE', '2026-10-26 08:50:00', '2025-12-03'),
(4,  'admin',    '{noop}123456', 'ADMIN',  '系统管理员', '赵明',   '13600000001', '',         0,    'ADM-001',  '平台运营中心',        '',           '超级管理员',     0.0, 'ACTIVE', '2026-10-26 10:02:00', '2025-09-01'),
(5,  'linxy',    NULL,           'OWNER',  '林小雨',    NULL,     '13500007788', '',         0,    '',         '',                    '',           '',               0.0, 'ACTIVE', '2026-10-25 20:41:00', '2026-05-19'),
(6,  'zhoumr',   NULL,           'OWNER',  '周敏',      NULL,     '18600003321', '',         0,    '',         '',                    '',           '',               0.0, 'DISABLED', '2026-09-30 14:02:00', '2026-06-02'),
(7,  'lijg',     NULL,           'DRIVER', '李建国',    NULL,     '13700009911', '',         0,    'DRV-0232', '京冀干线运输组',      '京A·5C118',  '司机',           4.7, 'ACTIVE', '2026-10-26 06:58:00', '2026-01-24'),
(8,  'sunhl',    NULL,           'DRIVER', '孙海龙',    NULL,     '15800004402', '',         0,    'DRV-0233', '沪杭支线运输组',      '沪B·9K771',  '司机',           4.6, 'ACTIVE', '2026-10-24 18:20:00', '2026-02-16'),
(9,  'wangyy',   NULL,           'CS',     '王莹莹',    NULL,     '17600002277', '',         0,    'CS-009',   '客户服务中心 · 一线',  '',           '客服专员',       0.0, 'ACTIVE', '2026-10-25 21:15:00', '2026-04-11'),
(10, 'ops_zhao', NULL,           'ADMIN',  '赵运营',    NULL,     '13300006677', '',         0,    'ADM-002',  '平台运营中心',        '',           '运营专员',       0.0, 'ACTIVE', '2026-10-23 16:44:00', '2026-07-08'),
(11, 'huanghai', NULL,           'DRIVER', '黄海',      '黄海',   '13600003311', '',         0,    'DRV-0234', '广深支线运输组',      '粤A·7T020',  '司机',           4.8, 'ACTIVE', '2026-10-24 09:10:00', '2026-03-20');

-- 四个演示账号绑定固定 openid：/auth/demo 按 openid 定位账号。
-- 不绑的话（openid 为 NULL）每次演示登录都会新注册一个空账号，进去看不到任何运单。
UPDATE sys_user SET openid = 'oDemo_OWNER'  WHERE id = 1;
UPDATE sys_user SET openid = 'oDemo_DRIVER' WHERE id = 2;
UPDATE sys_user SET openid = 'oDemo_CS'     WHERE id = 3;
UPDATE sys_user SET openid = 'oDemo_ADMIN'  WHERE id = 4;

-- 车辆档案：只建司机这一侧，没有单独的 vehicle 表。
-- 一辆车固定由一个司机开，拆表只会多一次 join 而换不来查询能力；
-- 详情页「承运信息」的车型与温区就取这两列。
UPDATE sys_user SET vehicle_model = '江淮骏铃 V6 冷藏车',  temp_control = '10~28℃ 恒温' WHERE id = 2;
UPDATE sys_user SET vehicle_model = '福田奥铃 CTS 冷藏车', temp_control = '15~25℃ 恒温' WHERE id = 7;
UPDATE sys_user SET vehicle_model = '江铃凯运 冷藏车',     temp_control = '8~24℃ 恒温'  WHERE id = 8;
UPDATE sys_user SET vehicle_model = '东风多利卡 冷藏车',   temp_control = '12~26℃ 恒温' WHERE id = 11;

-- ---------------------------------------------------------------- 地址簿
INSERT INTO user_address (user_id, contact, phone, city, detail, is_default) VALUES
(1, '林小满', '13800006688', '北京市', '朝阳区望京 SOHO T1 座 1802', 1),
(1, '林小满', '13800006688', '广州市', '天河区珠江新城华夏路 8 号', 0),
(2, '王强',   '13900002233', '北京市', '顺义区物流园 B 区',        1),
(3, '陈静',   '13700005566', '北京市', '海淀区中关村南大街 6 号',   1),
(4, '赵明',   '13600000001', '北京市', '朝阳区望京科技园 A 座',     1);

-- ---------------------------------------------------------------- 员工身份（已并入 sys_user）
-- 员工档案与账号 1:1，不再单开 sys_staff：
--   · 已认领：账号行的 bind_status=1，绑定码已清空（一次性凭证用完即焚），保留认领时间
--   · 未认领：账号行没有 openid / 登录名，status='UNBOUND'，登录入口一律拒绝
-- 这样「录入员工 → 员工用工号+绑定码认领」的闭环不变，但少一张表和一次 join。
UPDATE sys_user SET bind_code = NULL, bind_status = 1, bind_at = '2025-11-12 10:00:00' WHERE id = 2;
UPDATE sys_user SET bind_code = NULL, bind_status = 1, bind_at = '2026-01-24 09:30:00' WHERE id = 7;
UPDATE sys_user SET bind_code = NULL, bind_status = 1, bind_at = '2026-02-16 11:20:00' WHERE id = 8;
UPDATE sys_user SET bind_code = NULL, bind_status = 1, bind_at = '2026-03-20 08:45:00' WHERE id = 11;
UPDATE sys_user SET bind_code = NULL, bind_status = 1, bind_at = '2025-12-03 09:00:00' WHERE id = 3;
UPDATE sys_user SET bind_code = NULL, bind_status = 1, bind_at = '2026-04-11 10:15:00' WHERE id = 9;
UPDATE sys_user SET bind_code = NULL, bind_status = 1, bind_at = '2025-09-01 09:00:00' WHERE id = 4;
UPDATE sys_user SET bind_code = NULL, bind_status = 1, bind_at = '2026-07-08 14:00:00' WHERE id = 10;
-- 一位「管理员已录入、还没用工号认领」的新司机：后台能看到绑定码，司机端登录会被拒
INSERT INTO sys_user (id, account, password, openid, role_code, nickname, real_name, phone,
                      work_no, dept, title, rating, status, bind_code, bind_status, created_at) VALUES
(12, NULL, NULL, NULL, 'DRIVER', '何俊', '何俊', '13500008822',
 'DRV-0235', '京冀干线运输组', '司机', 0.0, 'UNBOUND', '235235', 0, NOW());

-- ---------------------------------------------------------------- 系统参数
-- 只放「采样判定」用的阈值：温度上下限、湿度、震动、含氧量。
-- 告警阈值不在这儿 —— TEMP_HIGH 28℃ / TEMP_WARN 26℃ / SHOCK 3g 这些在 alarm_rule 表，
-- 由 AlarmScanService 直接读规则行。两处都存同一个数，改一处忘一处就是事故；
-- 原来这里还有一条 threshold.temp_warn，代码一次都没读过，已删。
-- 也没有 dispatch.auto_assign_min：派单是「管理员手动指派 + 司机抢单池自取」两条路，
-- 没做超时自动派单，配一个没人读的键只会误导后来的人。
INSERT INTO sys_config (cfg_key, cfg_value, cfg_group, value_type, remark) VALUES
('threshold.temp_min',        '10',   'threshold', 'decimal', '舱内温度下限（℃）'),
('threshold.temp_max',        '28',   'threshold', 'decimal', '舱内温度上限（℃）'),
('threshold.humidity_min',    '30',   'threshold', 'decimal', '相对湿度下限（%）'),
('threshold.humidity_max',    '75',   'threshold', 'decimal', '相对湿度上限（%）'),
('threshold.shock_max',       '3.0',  'threshold', 'decimal', '震动峰值阈值（g）'),
('threshold.oxygen_min',      '19.5', 'threshold', 'decimal', '含氧量下限（%）'),
('fee.base',                  '158',  'fee',       'decimal', '基础运费（元）'),
('fee.per_km',                '0.6',  'fee',       'decimal', '超出基础里程后的每公里单价'),
('alarm.still_duration_min',  '30',   'threshold', 'int',     '静止超时判定时长（分钟）'),
('alarm.off_route_km',        '1.0',  'threshold', 'decimal', '偏离路线判定距离（km）'),
('alarm.cooldown_min',        '30',   'alarm',     'int',     '同类告警冷却分钟数，0 表示不冷却'),
('alarm.temp_high_ratio',     '0.8',  'alarm',     'decimal', '判定持续超温的窗口超标占比，0.8 即 80%'),
('telemetry.arrived_extra_points', '30', 'threshold', 'int',  '到站后最多再保留多少个静止轨迹点（含环境采样），超出即停止上报'),
('subscribe.tpl_alarm',       'ZPgR3RehLVTkHQhWTC2hSkzvMEwDYSK2L0BNjORCYbY', 'subscribe', 'string', '告警提醒模板 ID（温湿度告警待处理通知）'),
('subscribe.tpl_eta',         'qv28tvpN8Y0kp8cGlMGbVeBQjV4CjkmGukwA2CNszAk', 'subscribe', 'string', '到达提醒模板 ID（订单状态通知）');

-- ---------------------------------------------------------------- 宠物档案
INSERT INTO pet_profile (id, owner_id, name, species, breed, gender, age_month, weight, vaccinated, color, habit) VALUES
(1, 1, '布丁', '猫', '布偶猫',     '母', 26, 4.20,  1, '#F3D6BC', '怕生，避免与其他宠物同舱'),
(2, 1, '可乐', '狗', '金毛寻回犬', '公', 48, 28.60, 1, '#E8C9A0', '晕车，行车需平稳，每 2 小时喂水'),
(3, 1, '煤球', '猫', '英国短毛猫', '公', 14, 3.80,  0, '#D8D8D8', '胆囊敏感，需控制进食量');

-- ---------------------------------------------------------------- 增值服务
INSERT INTO service_item (code, name, price, description, enabled, sort_no) VALUES
('HENGWEN', '恒温舱',   40.00, '全程 18-24℃ 恒温运输',        1, 1),
('FEED',    '定时喂食', 25.00, '每 4 小时喂食一次并拍照',      1, 2),
('WALK',    '中途遛放', 35.00, '长途运输每 6 小时遛放一次',    1, 3),
('VIDEO',   '视频巡检', 20.00, '每小时提供 1 分钟舱内视频',    1, 4);

-- ---------------------------------------------------------------- 运单
INSERT INTO waybill (id, waybill_no, owner_id, pet_id, driver_id, status,
                     from_city, from_detail, from_contact, from_phone,
                     to_city, to_detail, to_contact, to_phone,
                     fee, base_fee, distance_total, distance_done, progress,
                     estimate_time, pickup_time, delivered_time, cancel_time, cancel_reason, created_at) VALUES
(1, 'PT202610260001', 1, 1, 2, 'IN_TRANSIT',
 '北京市', '朝阳区望京 SOHO T1 座 1802', '林小满', '13800006688',
 '天津市', '南开区白堤路 238 号', '李知行', '13900005678',
 268.00, 158.00, 136980, 90610, 66,
 NOW() + INTERVAL 80 MINUTE, NOW() - INTERVAL 99 MINUTE, NULL, NULL, NULL, NOW() - INTERVAL 101 MINUTE),
(2, 'PT202610250002', 1, 2, 2, 'IN_TRANSIT',
 '上海市', '长宁区虹桥路 1000 号', '林小满', '13800006688',
 '杭州市', '西湖区文三路 90 号', '周若雯', '13700002233',
 196.00, 158.00, 156870, 124119, 79,
 NOW() + INTERVAL 58 MINUTE, NOW() - INTERVAL 127 MINUTE, NULL, NULL, NULL, NOW() - INTERVAL 129 MINUTE),
(3, 'PT202610240003', 1, 3, 11, 'DELIVERED',
 '广州市', '天河区珠江新城华夏路 8 号', '林小满', '13800006688',
 '深圳市', '南山区科技南十二路 2 号', '吴桐', '13500007799',
 158.00, 158.00, 92300, 92300, 100,
 NOW() - INTERVAL 3319 MINUTE, NOW() - INTERVAL 3469 MINUTE, NOW() - INTERVAL 3324 MINUTE, NULL, NULL, NOW() - INTERVAL 3476 MINUTE),
(4, 'PT202610260004', 1, 1, NULL, 'PENDING_PICKUP',
 '北京市', '朝阳区望京 SOHO T1 座 1802', '林小满', '13800006688',
 '石家庄市', '长安区中山东路 189 号', '赵启明', '13300001122',
 218.00, 158.00, 283000, 0, 0,
 NOW() + INTERVAL 30 HOUR, NULL, NULL, NULL, NULL, NOW() - INTERVAL 2 HOUR),
(5, 'PT202610230005', 1, 3, NULL, 'CANCELLED',
 '广州市', '天河区珠江新城华夏路 8 号', '林小满', '13800006688',
 '佛山市', '禅城区季华五路 33 号', '林小满', '13800006688',
 0.00, 158.00, 42000, 0, 0,
 NULL, NULL, NULL, NOW() - INTERVAL 4770 MINUTE, '用户主动取消，用户原因', NOW() - INTERVAL 4800 MINUTE);

-- ---------------------------------------------------------------- 运单事件（时间线）
INSERT INTO waybill_event (waybill_id, event_type, title, description, event_time, operator_id, sort_no) VALUES
(1, 'CREATE',  '提交订单',   '已支付 ¥268.00',              NOW() - INTERVAL 101 MINUTE,   1, 1),
(1, 'ACCEPT',  '承运方接单', '王强 京A·8F236',               NOW() - INTERVAL 100 MINUTE,   2, 2),
(1, 'PICKUP',  '揽收完成',   '北京望京站点，称重 4.2kg',     NOW() - INTERVAL 99 MINUTE,    2, 3),
(1, 'TRANSIT', '运输中',     '京津高速，当前时速 91km/h',    NOW() - INTERVAL 98 MINUTE,    2, 4),
(2, 'CREATE',  '提交订单',   '已支付 ¥196.00',              NOW() - INTERVAL 129 MINUTE,   1, 1),
(2, 'ACCEPT',  '承运方接单', '王强 京A·8F236',               NOW() - INTERVAL 128 MINUTE,   2, 2),
(2, 'PICKUP',  '揽收完成',   '上海虹桥站点，称重 28.6kg',    NOW() - INTERVAL 127 MINUTE,   2, 3),
(2, 'TRANSIT', '运输中',     '沪昆高速，当前时速 89km/h',    NOW() - INTERVAL 126 MINUTE,   2, 4),
(3, 'CREATE',  '提交订单',   '已支付 ¥158.00',              NOW() - INTERVAL 3476 MINUTE,  1, 1),
(3, 'ACCEPT',  '承运方接单', '黄海 粤A·7T020',               NOW() - INTERVAL 3471 MINUTE, 11, 2),
(3, 'PICKUP',  '揽收完成',   '广州天河站点',                 NOW() - INTERVAL 3469 MINUTE, 11, 3),
(3, 'TRANSIT', '运输中',     '广深高速，中途服务区停留 42 分钟', NOW() - INTERVAL 3467 MINUTE, 11, 4),
(3, 'DELIVER', '派送中',     '深圳南山配送站',               NOW() - INTERVAL 3349 MINUTE, 11, 5),
(3, 'SIGN',    '已签收',     '签收人 吴桐，健康检查通过',    NOW() - INTERVAL 3324 MINUTE, 11, 6),
(4, 'CREATE',  '提交订单',   '已支付 ¥218.00',              NOW() - INTERVAL 120 MINUTE,   1, 1),
(4, 'TRANSIT', '等待承运方接单', '预计 30 分钟内分配车辆',    NOW() - INTERVAL 119 MINUTE,   1, 2),
(5, 'CREATE',  '提交订单',   '未支付',                       NOW() - INTERVAL 4800 MINUTE,  1, 1),
(5, 'CANCEL',  '订单已取消', '用户主动取消，用户原因',        NOW() - INTERVAL 4770 MINUTE,  1, 2);

-- ---------------------------------------------------------------- 运单服务明细
INSERT INTO waybill_service (waybill_id, service_code, service_name, price) VALUES
(1, 'HENGWEN', '恒温舱',   40.00),
(1, 'FEED',    '定时喂食', 25.00),
(1, 'VIDEO',   '视频巡检', 20.00),
(2, 'HENGWEN', '恒温舱',   40.00),
(2, 'WALK',    '中途遛放', 35.00),
(3, 'HENGWEN', '恒温舱',   40.00),
(4, 'HENGWEN', '恒温舱',   40.00),
(4, 'FEED',    '定时喂食', 25.00),
(5, 'HENGWEN', '恒温舱',   40.00);

-- ---------------------------------------------------------------- 签收（W1003 已完成，字段已并入 waybill）
-- 签收与运单是 1:1：一张单只会签一次，留证字段直接挂在运单上，
-- 详情页取签收信息不用再 join，导出对账时也不会漏 join 造成「已签收但查不到证据」。
UPDATE waybill SET
  sign_receipt_no = 'RC20261024001',
  sign_name       = '吴桐',
  sign_spirit     = 1, sign_injury = 1, sign_temp = 1, sign_eat = 1,
  health_pass     = 1,
  sign_photo_urls = '["/uploads/sign/rc001_1.jpg","/uploads/sign/rc001_2.jpg"]',
  signature_url   = '/uploads/sign/rc001_sign.png',
  sign_remark     = '中途服务区停留 42 分钟后补水，交接时状态正常'
WHERE id = 3;

-- ---------------------------------------------------------------- 轨迹点（W1001 京津线，13 点）
INSERT INTO track_point (waybill_id, seq, lng, lat, speed, mileage, direction, source, reported_at) VALUES
-- 只写「已走过」的 9 个点，末点里程必须等于 waybill.distance_done（90610），
-- 否则详情页会出现「轨迹已到天津、进度却停在 66%」的矛盾数据
(1, 1,  116.407400, 39.904200, 25,      0,  45, 'GPS', NOW() - INTERVAL 67 MINUTE),
(1, 2,  116.461200, 39.881500, 48,  11326,  72, 'GPS', NOW() - INTERVAL 59 MINUTE),
(1, 3,  116.532100, 39.856200, 76,  22652,  78, 'GPS', NOW() - INTERVAL 51 MINUTE),
(1, 4,  116.610800, 39.828800, 88,  33978,  84, 'GPS', NOW() - INTERVAL 43 MINUTE),
(1, 5,  116.701500, 39.796800, 91,  45304,  90, 'GPS', NOW() - INTERVAL 35 MINUTE),
(1, 6,  116.802300, 39.750200, 90,  56630,  96, 'GPS', NOW() - INTERVAL 27 MINUTE),
(1, 7,  116.902100, 39.698000, 92,  67956,  99, 'GPS', NOW() - INTERVAL 19 MINUTE),
(1, 8,  117.010200, 39.640200, 89,  79282,  99, 'GPS', NOW() - INTERVAL 11 MINUTE),
(1, 9,  117.121000, 39.580100, 93,  90610,  99, 'GPS', NOW() - INTERVAL  3 MINUTE);
-- ---------------------------------------------------------------- 环境采样（W1001 最近 30 分钟）
INSERT INTO env_sample (waybill_id, sampled_at, temperature, humidity, shock, oxygen) VALUES
-- 与前端 mock/env.js 的曲线逐点一致：末点 30.0℃ 仍在阈值上方，颠簸点与 A2002 同一时刻
(1, NOW(),                          30.0, 55.0, 0.5, 20.9),
(1, NOW() - INTERVAL  3 MINUTE,     30.0, 54.0, 0.5, 20.9),
(1, NOW() - INTERVAL  6 MINUTE,     29.9, 53.0, 0.5, 20.9),
(1, NOW() - INTERVAL  9 MINUTE,     29.8, 52.0, 0.5, 20.9),
(1, NOW() - INTERVAL 12 MINUTE,     29.6, 51.0, 0.5, 20.9),
(1, NOW() - INTERVAL 15 MINUTE,     29.4, 51.0, 4.6, 20.9),
(1, NOW() - INTERVAL 18 MINUTE,     29.1, 50.0, 0.5, 20.9),
(1, NOW() - INTERVAL 21 MINUTE,     28.8, 50.0, 0.5, 20.9),
(1, NOW() - INTERVAL 24 MINUTE,     28.5, 50.0, 0.5, 20.9),
(1, NOW() - INTERVAL 27 MINUTE,     28.2, 50.0, 0.5, 20.9);

-- W1002 沪杭线：冷链偏弱，末点 26.9℃ 在 26℃ 预警线上方（对应 A2003），未破 28℃
INSERT INTO env_sample (waybill_id, sampled_at, temperature, humidity, shock, oxygen) VALUES
(2, NOW() - INTERVAL 27 MINUTE,     27.1, 55.0, 0.5, 20.9),
(2, NOW() - INTERVAL 24 MINUTE,     27.0, 56.0, 0.5, 20.9),
(2, NOW() - INTERVAL 21 MINUTE,     27.0, 57.0, 0.5, 20.9),
(2, NOW() - INTERVAL 18 MINUTE,     27.0, 57.0, 0.5, 20.9),
(2, NOW() - INTERVAL 15 MINUTE,     26.9, 58.0, 0.5, 20.9),
(2, NOW() - INTERVAL 12 MINUTE,     26.9, 59.0, 0.5, 20.9),
(2, NOW() - INTERVAL  9 MINUTE,     26.9, 60.0, 0.6, 20.9),
(2, NOW() - INTERVAL  6 MINUTE,     26.9, 61.0, 0.6, 20.9),
(2, NOW() - INTERVAL  3 MINUTE,     26.9, 61.0, 0.6, 20.9),
(2, NOW(),                          26.9, 62.0, 0.6, 20.9);

-- ---------------------------------------------------------------- 停留点（含 42 分钟异常停留）
INSERT INTO stop_point (waybill_id, start_time, end_time, duration_sec, lng, lat, radius_m,
                        point_count, stop_type, is_anomaly, algorithm, epsilon_m, min_pts) VALUES
(3, NOW() - INTERVAL 3420 MINUTE, NOW() - INTERVAL 3378 MINUTE, 2520, 113.812300, 22.901200, 68.4,
 14, 'ANOMALY', 1, 'DBSCAN', 200.0, 3),
(1, NOW() - INTERVAL 45 MINUTE, NOW() - INTERVAL 33 MINUTE, 720, 117.121000, 39.580100, 41.7,
  5, 'SERVICE_AREA', 0, 'DBSCAN', 200.0, 3);

-- ---------------------------------------------------------------- 告警规则
INSERT INTO alarm_rule (code, name, level, expression, threshold_value, threshold_unit, duration_sec, enabled, remark) VALUES
('TEMP_HIGH', '温度上限规则', 'CRITICAL', 'temperature > 28℃ 且持续 ≥ 10 个采样周期（30 分钟）', 28.00, '℃',   1800, 1, '超出猫咪适宜区间，最高危'),
('TEMP_WARN', '温度预警规则', 'WARNING',  'temperature > 26℃ 触发预警',                        26.00, '℃',      0, 1, '接近上限时提前提示'),
('SHOCK',     '震动峰值规则', 'WARNING',  'acceleration > 3.0g 单点触发',                       3.00, 'g',      0, 1, '可能因路面颠簸或急刹导致'),
('STILL',     '静止超时规则', 'INFO',     'speed < 5km/h 持续 > 30 分钟',                      30.00, '分钟', 1800, 1, '服务区正常休息也会触发，需人工甄别'),
('OFF_ROUTE', '路线偏离规则', 'INFO',     '实际位置距规划路径 > 1km 持续 > 5 分钟',             1.00, 'km',     300, 1, '施工绕行常触发'),
('TIMEOUT',   'ETA 超时规则', 'INFO',     '预测到达时间 > 承诺时间 + 10 分钟',                 10.00, '分钟',   0, 1, '基于卡尔曼滤波的预测结果');

-- ---------------------------------------------------------------- 告警记录
INSERT INTO alarm_record (id, waybill_id, rule_code, level, title, description,
                          rule_expression, threshold_value, actual_value, alarm_time,
                          handled, handler_id, handler_name, handle_note, handle_time) VALUES
(2001, 1, 'TEMP_HIGH', 'CRITICAL', '舱内温度持续高于阈值',
 '运输途中舱内温度连续 10 个采样点（约 30 分钟）高于 28℃，最高达 30.0℃，目前仍在超标，已超出猫咪适宜区间。',
 'temperature > 28℃ 且持续 ≥ 10 个采样周期（30 分钟）', 28.00, '30.0℃',
 NOW(), 0, NULL, NULL, NULL, NULL),
(2002, 1, 'SHOCK', 'WARNING', '检测到一次剧烈颠簸',
 '震动传感器读取到 4.6g 峰值，超过 3.0g 告警阈值，可能因路面颠簸或急刹导致。',
 'acceleration > 3.0g 单点触发', 3.00, '4.6g',
 NOW() - INTERVAL 15 MINUTE, 0, NULL, NULL, NULL, NULL),
(2003, 2, 'TEMP_WARN', 'WARNING', '舱内温度接近上限',
 '当前温度 26.9℃，全程峰值 27.1℃，距离 28℃ 阈值仅 0.9℃，建议提前开启加强制冷。',
 'temperature > 26℃ 触发预警', 26.00, '27.1℃',
 NOW() - INTERVAL 39 MINUTE, 0, NULL, NULL, NULL, NULL),
(2004, 3, 'STILL', 'INFO', '车辆在服务区停留超 40 分钟',
 '车辆于广深高速某服务区停留 42 分钟，超过 30 分钟静止阈值，已自动记录。',
 'speed < 5km/h 持续 > 30 分钟', 30.00, '42 分钟',
 NOW() - INTERVAL 3360 MINUTE, 1, 11, '黄海（承运司机）',
 '服务区休息并给宠物补水，已恢复行驶。', NOW() - INTERVAL 3336 MINUTE),
(2005, 1, 'OFF_ROUTE', 'INFO', '车辆短暂偏离规划路线 1.8km',
 '车辆在京津高速出口处偏离规划路径 1.8km，8 分钟后回到原路线，判定为绕行施工路段。',
 '实际位置距规划路径 > 1km 持续 > 5 分钟', 1.00, '1.8km / 8 分钟',
 NOW() - INTERVAL 80 MINUTE, 1, 2, '王强（承运司机）',
 '前方施工封路，临时绕行，已恢复正常路线。', NOW() - INTERVAL 72 MINUTE),
(2006, 2, 'TIMEOUT', 'INFO', '预计送达时间延后 12 分钟',
 '基于卡尔曼滤波的 ETA 预测将比承诺时间晚到 12 分钟，已推送至收件人。',
 '预测到达时间 > 承诺时间 + 10 分钟', 10.00, '+12 分钟',
 NOW() - INTERVAL 25 MINUTE, 0, NULL, NULL, NULL, NULL);

-- ---------------------------------------------------------------- 站内消息
INSERT INTO message (user_id, msg_type, title, content, is_read, link_page, link_id, created_at) VALUES
(1, 'ALARM',   '舱内温度持续高于阈值', '运单 PT202610260001（布丁）舱内温度连续 10 个采样点（约 30 分钟）高于 28℃，最高达 30.0℃，目前仍在超标，请及时联系承运方。', 0,
 '/pages/alarm/detail/detail', '2001', NOW()),
(1, 'ALARM',   '检测到一次剧烈颠簸', '运单 PT202610260001 震动峰值 4.6g，超过 3.0g 阈值。', 0,
 '/pages/alarm/detail/detail', '2002', NOW() - INTERVAL 15 MINUTE),
(1, 'WAYBILL', '运单已进入运输中', '运单 PT202610250002（可乐）已由王强揽收，车辆 京A·8F236。', 1,
 '/pages/waybill/detail/detail', '2', NOW() - INTERVAL 126 MINUTE),
(1, 'WAYBILL', '运单已签收', '运单 PT202610240003（煤球）已由吴桐签收，健康检查通过。', 1,
 '/pages/waybill/detail/detail', '3', NOW() - INTERVAL 3324 MINUTE),
(1, 'SYSTEM',  '环境监测设备已升级', '车载温湿度与震动传感器固件升级至 v2.3，采样周期由 5 分钟调整为 3 分钟上报。', 1,
 NULL, NULL, NOW() - INTERVAL 4320 MINUTE);

-- ---------------------------------------------------------------- 订阅额度（已并入 sys_user）
-- 业务上只有 alarm / eta 两类模板，每类两列（剩余额度、是否拒收）就够了。
-- 原来按 (user, tmpl_key) 一行一条，两张表要 join 才能回答「这个人还能推几条」。
UPDATE sys_user SET sub_alarm_quota = 2, sub_alarm_banned = 0, sub_updated_at = NOW() WHERE id = 1;
UPDATE sys_user SET sub_alarm_quota = 1, sub_alarm_banned = 0, sub_updated_at = NOW() WHERE id = 2;

-- ---------------------------------------------------------------- ETA 预测（W1001 三模型 + 融合）
INSERT INTO eta_prediction (waybill_id, model_key, predicted_at, eta_time, remain_min, remain_km, confidence, mae_min, is_fusion) VALUES
(1, 'linear',  NOW() - INTERVAL 10 MINUTE, NOW() + INTERVAL 68 MINUTE, 68, 46.00, 0.72, 4.25, 0),
(1, 'history', NOW() - INTERVAL 10 MINUTE, NOW() + INTERVAL 84 MINUTE, 84, 46.00, 0.81, 5.88, 0),
(1, 'kalman',  NOW() - INTERVAL 10 MINUTE, NOW() + INTERVAL 76 MINUTE, 76, 46.00, 0.89, 4.53, 0),
(1, 'fusion',  NOW() - INTERVAL 10 MINUTE, NOW() + INTERVAL 77 MINUTE, 77, 46.00, 0.87, 4.69, 1);
