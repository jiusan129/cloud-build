// pages/env/env 环境监控（canvas 2d 折线图）
const http = require('../../utils/request')
const util = require('../../utils/util')
const config = require('../../utils/config')

const METRIC_META = {
  temp: { name: '温度', unit: '℃', type: 'max', threshold: config.THRESHOLD.tempMax },
  humidity: { name: '湿度', unit: '%', type: 'max', threshold: config.THRESHOLD.humidityMax },
  shock: { name: '震动', unit: 'g', type: 'max', threshold: config.THRESHOLD.shockMax },
  oxygen: { name: '氧气', unit: '%', type: 'min', threshold: config.THRESHOLD.oxygenMin }
}

Page({
  data: {
    waybillNo: '',
    metric: 'temp',
    meta: METRIC_META.temp,
    metrics: [
      { key: 'temp', label: '温度' },
      { key: 'humidity', label: '湿度' },
      { key: 'shock', label: '震动' },
      { key: 'oxygen', label: '氧气' }
    ],
    latest: { temp: '--', humidity: '--', shock: '--', oxygen: '--', time: '' },
    state: { temp: 'ok', humidity: 'ok', shock: 'ok', oxygen: 'ok' },
    stat: { max: 0, min: 0, avg: 0, abnormal: 0 },
    loaded: false
  },

  onLoad(options) {
    this.setData({ waybillNo: options.waybillNo || '' })
  },

  onReady() {
    this.initCanvas()
  },

  onPullDownRefresh() {
    this.loadData().then(() => wx.stopPullDownRefresh())
  },

  initCanvas() {
    const query = wx.createSelectorQuery()
    query
      .select('#envChart')
      .fields({ node: true, size: true })
      .exec((res) => {
        if (!res || !res[0] || !res[0].node) return
        const canvas = res[0].node
        const ctx = canvas.getContext('2d')
        const info = wx.getWindowInfo ? wx.getWindowInfo() : wx.getSystemInfoSync()
        const dpr = info.pixelRatio || 2
        canvas.width = res[0].width * dpr
        canvas.height = res[0].height * dpr
        ctx.scale(dpr, dpr)
        this.canvas = canvas
        this.ctx = ctx
        this.cw = res[0].width
        this.ch = res[0].height
        if (this.series) this.drawChart()
        if (!this.loadingStarted) {
          this.loadingStarted = true
          this.loadData()
        }
      })
  },

  loadData() {
    return http
      .get('/env/series', { waybillNo: this.data.waybillNo }, { loading: false })
      .then((s) => {
        this.series = s
        const state = {
          temp: this.judge('temp', s.latest.temp),
          humidity: this.judge('humidity', s.latest.humidity),
          shock: this.judge('shock', s.latest.shock),
          oxygen: this.judge('oxygen', s.latest.oxygen)
        }
        this.setData({
          latest: s.latest,
          state: state,
          loaded: true
        })
        this.updateStat()
        if (this.ctx) this.drawChart()
      })
      .catch(() => {})
  },

  judge(key, v) {
    const th = config.THRESHOLD
    if (key === 'temp') {
      if (v > th.tempMax + 2 || v < th.tempMin - 2) return 'danger'
      if (v > th.tempMax || v < th.tempMin) return 'warn'
      return 'ok'
    }
    if (key === 'humidity') {
      if (v > th.humidityMax + 10) return 'danger'
      if (v > th.humidityMax || v < th.humidityMin) return 'warn'
      return 'ok'
    }
    if (key === 'shock') {
      if (v > th.shockMax * 2) return 'danger'
      if (v > th.shockMax) return 'warn'
      return 'ok'
    }
    if (key === 'oxygen') {
      if (v < th.oxygenMin - 1) return 'danger'
      if (v < th.oxygenMin) return 'warn'
      return 'ok'
    }
    return 'ok'
  },

  switchMetric(e) {
    const key = e.currentTarget.dataset.key
    if (key === this.data.metric) return
    this.setData({ metric: key, meta: METRIC_META[key] }, () => {
      this.updateStat()
      this.drawChart()
    })
  },

  updateStat() {
    if (!this.series) return
    const key = this.data.metric
    const arr = this.series[key] || []
    if (!arr.length) return
    const max = Math.max.apply(null, arr)
    const min = Math.min.apply(null, arr)
    const sum = arr.reduce((a, b) => a + b, 0)
    let abnormal = 0
    arr.forEach((v) => {
      if (this.judge(key, v) !== 'ok') abnormal += 1
    })
    this.setData({
      stat: {
        max: max,
        min: min,
        avg: (sum / arr.length).toFixed(1),
        abnormal: abnormal
      }
    })
  },

  // 折线图绘制：网格 + 阈值虚线 + 曲线 + 超标点标红
  drawChart() {
    const ctx = this.ctx
    if (!ctx || !this.series) return
    const key = this.data.metric
    const meta = METRIC_META[key]
    const values = this.series[key] || []
    const labels = this.series.labels || []
    if (!values.length) return

    const W = this.cw
    const H = this.ch
    const padL = 44
    const padR = 14
    const padT = 18
    const padB = 26
    const plotW = W - padL - padR
    const plotH = H - padT - padB

    ctx.clearRect(0, 0, W, H)

    // 计算 Y 轴范围，保证阈值线在可视区内
    let maxV = Math.max.apply(null, values)
    let minV = Math.min.apply(null, values)
    const th = meta.threshold
    if (th > maxV) maxV = th
    if (th < minV) minV = th
    const span = maxV - minV || 1
    maxV = maxV + span * 0.15
    minV = minV - span * 0.15

    const xOf = (i) => padL + (plotW * i) / (values.length - 1)
    const yOf = (v) => padT + plotH - ((v - minV) / (maxV - minV)) * plotH

    // 横向网格与刻度
    ctx.font = '10px sans-serif'
    ctx.textAlign = 'right'
    ctx.textBaseline = 'middle'
    const gridLines = 4
    for (let i = 0; i <= gridLines; i++) {
      const v = minV + ((maxV - minV) * i) / gridLines
      const y = yOf(v)
      ctx.beginPath()
      ctx.strokeStyle = '#F0F1F2'
      ctx.lineWidth = 1
      ctx.moveTo(padL, y)
      ctx.lineTo(W - padR, y)
      ctx.stroke()
      ctx.fillStyle = '#B7BBC0'
      ctx.fillText(v.toFixed(key === 'shock' ? 1 : 0), padL - 8, y)
    }

    // 阈值虚线
    ctx.save()
    ctx.setLineDash([5, 4])
    ctx.beginPath()
    ctx.strokeStyle = '#F54A45'
    ctx.lineWidth = 1
    ctx.moveTo(padL, yOf(th))
    ctx.lineTo(W - padR, yOf(th))
    ctx.stroke()
    ctx.restore()
    ctx.fillStyle = '#F54A45'
    ctx.textAlign = 'left'
    ctx.font = '9px sans-serif'
    ctx.fillText((meta.type === 'max' ? '上限 ' : '下限 ') + th + meta.unit, padL + 4, yOf(th) - 8)

    // 曲线下方填充
    ctx.beginPath()
    ctx.moveTo(xOf(0), yOf(values[0]))
    for (let i = 1; i < values.length; i++) ctx.lineTo(xOf(i), yOf(values[i]))
    ctx.lineTo(xOf(values.length - 1), padT + plotH)
    ctx.lineTo(xOf(0), padT + plotH)
    ctx.closePath()
    const grad = ctx.createLinearGradient(0, padT, 0, padT + plotH)
    grad.addColorStop(0, 'rgba(43,164,113,0.22)')
    grad.addColorStop(1, 'rgba(43,164,113,0.02)')
    ctx.fillStyle = grad
    ctx.fill()

    // 折线
    ctx.beginPath()
    ctx.strokeStyle = '#2BA471'
    ctx.lineWidth = 2
    ctx.lineJoin = 'round'
    for (let i = 0; i < values.length; i++) {
      const x = xOf(i)
      const y = yOf(values[i])
      if (i === 0) ctx.moveTo(x, y)
      else ctx.lineTo(x, y)
    }
    ctx.stroke()

    // 超标点标红
    for (let i = 0; i < values.length; i++) {
      if (this.judge(key, values[i]) === 'ok') continue
      ctx.beginPath()
      ctx.fillStyle = '#F54A45'
      ctx.arc(xOf(i), yOf(values[i]), 3, 0, Math.PI * 2)
      ctx.fill()
      ctx.beginPath()
      ctx.strokeStyle = 'rgba(245,74,69,0.3)'
      ctx.lineWidth = 1.5
      ctx.arc(xOf(i), yOf(values[i]), 6, 0, Math.PI * 2)
      ctx.stroke()
    }

    // X 轴时间标签（取 5 个点）
    ctx.fillStyle = '#B7BBC0'
    ctx.font = '10px sans-serif'
    ctx.textAlign = 'center'
    ctx.textBaseline = 'top'
    const step = Math.floor((labels.length - 1) / 4)
    for (let i = 0; i < labels.length; i += step) {
      ctx.fillText(labels[i], xOf(i), padT + plotH + 8)
    }
  }
})
