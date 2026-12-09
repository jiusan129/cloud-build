// mock/alarm.js 告警数据（对应 alarm_record 表，规则引擎产出）
// 文案里的「几个采样点 / 覆盖多少分钟 / 峰值多少℃」全部由 mock/env 的曲线现算，
// 不再手写常量——否则改了曲线就忘了改文案，答辩演示时会自相矛盾。
const util = require('../utils/util')
const envMock = require('./env')

const now = Date.now()
const M = 60 * 1000
const H = 60 * M
const fmt = (t) => util.formatTime(new Date(t), 'YYYY-MM-DD HH:mm')

/**
 * 从环境序列里截一段，作为告警发生时的曲线上下文
 * @param {Object} s buildSeries 的返回值
 * @param {String} key 指标
 * @param {Number} from 起始下标
 * @param {Number} to 结束下标（不含）
 * @param {Number} threshold 阈值，null 表示取 config 默认
 * @param {String} unit 单位
 */
function snippet(s, key, from, to, threshold, unit) {
  const start = Math.max(0, from)
  const end = Math.min(s[key].length, to)
  return {
    labels: s.labels.slice(start, end),
    values: s[key].slice(start, end),
    threshold: threshold,
    unit: unit
  }
}

// ---------------------------------------------------------------- W1001 京津线
// 该运单是主演示单：最后 30 分钟持续超温（CRITICAL 未处理）+ 一次剧烈颠簸（WARNING）
const s1 = envMock.buildSeries('PT202610260001')
const heat1 = envMock.heatSummary('PT202610260001')
const n1 = s1.temp.length
// 颠簸峰值出现在哪一刻，直接取序列里 shock 的最大值下标
const shockPeak1 = Math.max.apply(null, s1.shock)
const shockIdx1 = s1.shock.indexOf(shockPeak1)

// ---------------------------------------------------------------- W1002 沪杭线
// 冷链制冷偏弱：全程缓慢升温，峰值未破 28℃，只到 26℃ 预警线
const s2 = envMock.buildSeries('PT202610250002')
const n2 = s2.temp.length
const warnPeak2 = Math.max.apply(null, s2.temp)
const warnPeakIdx2 = s2.temp.indexOf(warnPeak2)
// 首次越过 26℃ 预警线的采样点，即 WARNING 的触发时刻
const warnIdx2 = s2.temp.findIndex((v) => v > s2.threshold.tempWarn)

const alarms = [
  {
    id: 'A2001',
    waybillNo: 'PT202610260001',
    petName: '布丁',
    level: 'CRITICAL',
    levelText: '严重',
    type: 'TEMP_HIGH',
    typeText: '舱内温度过高',
    title: '舱内温度持续高于阈值',
    desc:
      '运输途中舱内温度连续 ' + heat1.count + ' 个采样点（约 ' + heat1.coverMin +
      ' 分钟）高于 ' + s1.threshold.tempMax + '℃，最高达 ' + heat1.peak + '℃' +
      (heat1.ongoing ? '，目前仍在超标' : '') + '，已超出猫咪适宜区间。',
    rule: {
      name: '温度上限规则',
      expression: 'temperature > 28℃ 且持续 ≥ 10 个采样周期（30 分钟）',
      threshold: '28℃',
      actual: heat1.peak + '℃'
    },
    time: fmt(heat1.alarmAt || now),
    handled: false,
    handler: '',
    handleNote: '',
    handleTime: '',
    // 超温窗口连同前后各 2 个正常点，让曲线能看出「越线—持续—未回落」
    envSnippet: snippet(s1, 'temp', Math.max(0, n1 - 14), n1, s1.threshold.tempMax, '℃')
  },
  {
    id: 'A2002',
    waybillNo: 'PT202610260001',
    petName: '布丁',
    level: 'WARNING',
    levelText: '警告',
    type: 'SHOCK',
    typeText: '剧烈震动',
    title: '检测到一次剧烈颠簸',
    desc:
      '震动传感器读取到 ' + shockPeak1.toFixed(1) + 'g 峰值，超过 ' +
      s1.threshold.shockMax.toFixed(1) + 'g 告警阈值，可能因路面颠簸或急刹导致。',
    rule: {
      name: '震动峰值规则',
      expression: 'acceleration > 3.0g 单点触发',
      threshold: '3.0g',
      actual: shockPeak1.toFixed(1) + 'g'
    },
    time: fmt(s1.times[shockIdx1]),
    handled: false,
    handler: '',
    handleNote: '',
    handleTime: '',
    envSnippet: snippet(s1, 'shock', shockIdx1 - 5, shockIdx1 + 6, s1.threshold.shockMax, 'g')
  },
  {
    id: 'A2003',
    waybillNo: 'PT202610250002',
    petName: '可乐',
    level: 'WARNING',
    levelText: '警告',
    type: 'TEMP_WARN',
    typeText: '舱内温度偏高',
    title: '舱内温度接近上限',
    desc:
      '当前温度 ' + s2.latest.temp + '℃，全程峰值 ' + warnPeak2.toFixed(1) +
      '℃，距离 ' + s2.threshold.tempMax + '℃ 阈值仅 ' +
      (s2.threshold.tempMax - warnPeak2).toFixed(1) + '℃，建议提前开启加强制冷。',
    rule: {
      name: '温度预警规则',
      expression: 'temperature > 26℃ 触发预警',
      threshold: '26℃',
      actual: warnPeak2.toFixed(1) + '℃'
    },
    time: fmt(s2.times[warnIdx2 >= 0 ? warnIdx2 : warnPeakIdx2]),
    handled: false,
    handler: '',
    handleNote: '',
    handleTime: '',
    envSnippet: snippet(s2, 'temp', n2 - 14, n2, s2.threshold.tempWarn, '℃')
  },
  {
    id: 'A2004',
    waybillNo: 'PT202610240003',
    petName: '煤球',
    level: 'INFO',
    levelText: '提示',
    type: 'STILL',
    typeText: '长时间静止',
    title: '车辆在服务区停留超 40 分钟',
    // 42 分钟与 stop_point 表的 duration_sec = 2520 一致
    desc: '车辆于广深高速某服务区停留 42 分钟，超过 30 分钟静止阈值，已自动记录。',
    rule: {
      name: '静止超时规则',
      expression: 'speed < 5km/h 持续 > 30 分钟',
      threshold: '30 分钟',
      actual: '42 分钟'
    },
    time: fmt(now - 56 * H),
    handled: true,
    handler: '黄海（承运司机）',
    handleNote: '服务区休息并给宠物补水，已恢复行驶。',
    handleTime: fmt(now - 55.6 * H),
    envSnippet: snippet(envMock.buildSeries('PT202610240003'), 'shock', 20, 32, 3.0, 'g')
  },
  {
    id: 'A2005',
    waybillNo: 'PT202610260001',
    petName: '布丁',
    level: 'INFO',
    levelText: '提示',
    type: 'OFF_ROUTE',
    typeText: '偏离规划路线',
    title: '车辆短暂偏离规划路线 1.8km',
    desc: '车辆在京津高速出口处偏离规划路径 1.8km，8 分钟后回到原路线，判定为绕行施工路段。',
    rule: {
      name: '路线偏离规则',
      expression: '实际位置距规划路径 > 1km 持续 > 5 分钟',
      threshold: '1km / 5 分钟',
      actual: '1.8km / 8 分钟'
    },
    // 必须落在该运单的运输时段内：揽收于 99 分钟前，驶离主路 80 分钟前、8 分钟后归位
    time: fmt(now - 80 * M),
    handled: true,
    handler: '王强（承运司机）',
    handleNote: '前方施工封路，临时绕行，已恢复正常路线。',
    handleTime: fmt(now - 72 * M),
    envSnippet: snippet(s1, 'humidity', 26, 38, s1.threshold.humidityMax, '%')
  },
  {
    id: 'A2006',
    waybillNo: 'PT202610250002',
    petName: '可乐',
    level: 'INFO',
    levelText: '提示',
    type: 'TIMEOUT',
    typeText: '预计送达超时',
    desc: '基于卡尔曼滤波的 ETA 预测将比承诺时间晚到 12 分钟，已推送至收件人。',
    title: '预计送达时间延后 12 分钟',
    rule: {
      name: 'ETA 超时规则',
      expression: '预测到达时间 > 承诺时间 + 10 分钟',
      threshold: '+10 分钟',
      actual: '+12 分钟'
    },
    time: fmt(now - 25 * M),
    handled: false,
    handler: '',
    handleNote: '',
    handleTime: '',
    envSnippet: snippet(s2, 'temp', n2 - 8, n2, s2.threshold.tempMax, '℃')
  }
]

module.exports = { alarms }
