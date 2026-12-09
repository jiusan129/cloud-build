// mock/env.js 环境监测数据生成（对应 env_sample 表）
const util = require('../utils/util')
const config = require('../utils/config')

// 线性同余伪随机，保证同一运单每次生成的曲线形状稳定，便于截图对比
function rand(seed) {
  let s = Math.abs(Math.floor(seed)) % 2147483647
  if (s <= 0) s += 2147483646
  s = (s * 16807) % 2147483647
  return s / 2147483647
}

function check(key, value) {
  const th = config.THRESHOLD
  switch (key) {
    case 'temp':
      if (value > th.tempMax + 2 || value < th.tempMin - 2) return 'danger'
      if (value > th.tempMax || value < th.tempMin) return 'warn'
      return 'ok'
    case 'humidity':
      if (value > th.humidityMax + 10 || value < th.humidityMin - 10) return 'danger'
      if (value > th.humidityMax || value < th.humidityMin) return 'warn'
      return 'ok'
    case 'shock':
      if (value > th.shockMax * 2) return 'danger'
      if (value > th.shockMax) return 'warn'
      return 'ok'
    case 'oxygen':
      if (value < th.oxygenMin - 1) return 'danger'
      if (value < th.oxygenMin) return 'warn'
      return 'ok'
    default:
      return 'ok'
  }
}

// 各运单「已运输时长」（分钟），与 dataset/gen.py 的轨迹时间戳一致。
// 运输中的运单只画到当前时刻为止，不能把还没走过的路段也画出来。
//   162 min 全程，当前走到 66% → 已用 99 min
//   185 min 全程，当前走到 79% → 已用 127 min
//   145 min 全程（含 42 min 异常停留），已完成
const ELAPSED_MINUTES = {
  PT202610260001: 99,
  PT202610250002: 127,
  PT202610240003: 145
}
const SAMPLE_MIN = 3 // 传感器上报间隔（分钟）

// 每个运单的环境基线与异常段，集中在一处声明。
// 告警文案不再手写「30.0℃」「13 个采样点」，而是用这里的曲线现算，
// 避免改了曲线忘了改文案（mock 与 02_seed.sql 必须对得上）。
const PROFILE = {
  // 进行中：最后 30 分钟持续超温，末点仍在 28℃ 以上 → CRITICAL 未处理
  PT202610260001: { base: 22.0, heat: [0.62, 1.0], shockAt: 0.81, shockG: 4.6 },
  // 进行中：一路缓慢升温，峰值 27.1℃ 未破 28℃，末点仍在 26℃ 预警线上方 → WARNING 未处理
  PT202610250002: { base: 24.5, amp: 0.4, ramp: [1.2, 3.2], heat: null, shockAt: null, shockG: 0 },
  // 已完成：全程正常，仅服务区 42 分钟静止（STILL 告警），无超温无剧烈震动
  PT202610240003: { base: 22.0, heat: null, shockAt: 0.55, shockG: 1.7 }
}

/**
 * 生成一次运输过程的环境序列，时间轴与运单时长对齐
 * @param {String} waybillNo 运单号，作为随机种子
 * @param {String} base 基准类型 normal | hot（仅在 PROFILE 未命中时兜底）
 */
function buildSeries(waybillNo, base) {
  const no = waybillNo || 'PT000000000000'
  let seed = 0
  for (let i = 0; i < no.length; i++) seed += no.charCodeAt(i) * (i + 1)

  // v1 写死 49 个点 × 30 分钟 = 24 小时，而运单 2.7 小时就到了，时间轴对不上。
  // 现在按已运输时长算点数：99 min / 3 → 34 个点，末点正好落在当前时刻。
  const elapsedMin = ELAPSED_MINUTES[no] || 120
  const n = Math.max(6, Math.round(elapsedMin / SAMPLE_MIN) + 1)
  const p = PROFILE[no] || { base: base === 'hot' ? 24.5 : 22.0, heat: null, shockAt: null, shockG: 0 }
  const baseTemp = p.base

  // 异常段按「行程比例」定位，不依赖点数是奇数还是偶数
  const overFrom = p.heat ? Math.round(n * p.heat[0]) : -1
  const overTo = p.heat ? Math.min(n - 1, Math.round(n * p.heat[1]) - 1) : -1
  const shockIdx = p.shockAt ? Math.round(n * p.shockAt) : -1

  const labels = []
  const times = []
  const temp = []
  const humidity = []
  const shock = []
  const oxygen = []
  const now = Date.now()

  for (let i = 0; i < n; i++) {
    const t = now - (n - 1 - i) * SAMPLE_MIN * 60 * 1000
    times.push(t)
    labels.push(util.formatTime(t, 'HH:mm'))

    let tv = baseTemp + Math.sin((i + (seed % 9)) / 4.5) * (p.amp || 1.4) + (rand(seed + i * 17) - 0.5) * 0.9
    // 缓慢升温（如冷链制冷不足），从 ramp[0] 线性升到 ramp[1]
    if (p.ramp) tv += p.ramp[0] + (p.ramp[1] - p.ramp[0]) * (i / (n - 1))
    // 持续超温段，用于展示「持续时间窗口」告警（短于窗口不触发）
    if (overFrom >= 0 && i >= overFrom && i <= overTo) tv += 7.0
    temp.push(Number(tv.toFixed(1)))

    humidity.push(Number((58 + Math.sin((i + 3) / 6) * 6 + (rand(seed + i * 31) - 0.5) * 4).toFixed(0)))
    // 震动平时很小，只在异常运单的指定位置制造一次颠簸
    let sv = 0.5 + rand(seed + i * 47) * 0.9
    if (i === shockIdx) sv = p.shockG
    shock.push(Number(sv.toFixed(1)))
    oxygen.push(Number((20.9 - rand(seed + i * 59) * 0.3).toFixed(1)))
  }

  return {
    waybillNo: no,
    labels,
    times,
    temp,
    humidity,
    shock,
    oxygen,
    latest: {
      temp: temp[n - 1],
      humidity: humidity[n - 1],
      shock: shock[n - 1],
      oxygen: oxygen[n - 1],
      time: util.formatTime(now, 'YYYY-MM-DD HH:mm'),
      timestamp: now
    },
    threshold: config.THRESHOLD
  }
}

/** 取某指标的超标点下标，供曲线图标红 */
function abnormalIndex(key, values) {
  const res = []
  values.forEach((v, i) => {
    if (check(key, v) !== 'ok') res.push(i)
  })
  return res
}

/**
 * 汇总某运单的温度超标情况，供告警文案与数据库种子共用：
 * 连续几个采样点 / 覆盖多少分钟 / 峰值多少 / 峰值出现在哪一刻
 * @param {String} waybillNo 运单号
 */
function heatSummary(waybillNo) {
  const s = buildSeries(waybillNo)
  const idx = abnormalIndex('temp', s.temp).filter((i) => s.temp[i] > s.threshold.tempMax)
  const peak = Math.max.apply(null, s.temp)
  const peakIdx = s.temp.indexOf(peak)
  const count = idx.length
  return {
    count,
    // 采样间隔 SAMPLE_MIN：跨度 = 首末点间隔，覆盖 = 点数 × 间隔（与规则口径一致）
    spanMin: count > 1 ? (idx[count - 1] - idx[0]) * SAMPLE_MIN : 0,
    coverMin: count * SAMPLE_MIN,
    peak: peak.toFixed(1),
    peakAt: peakIdx >= 0 ? s.times[peakIdx] : null,
    // 规则要求「持续 ≥ 10 个采样周期」，第 10 个点落下时判为告警
    alarmAt: idx.length >= 10 ? s.times[idx[9]] : (idx.length ? s.times[idx[idx.length - 1]] : null),
    firstAt: idx.length ? s.times[idx[0]] : null,
    ongoing: count > 0 && idx[count - 1] === s.temp.length - 1
  }
}

module.exports = { buildSeries, check, abnormalIndex, heatSummary, rand, PROFILE }
