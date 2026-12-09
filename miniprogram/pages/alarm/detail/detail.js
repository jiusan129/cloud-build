// pages/alarm/detail/detail 告警详情（处理权限按角色区分）
const http = require('../../../utils/request')
const util = require('../../../utils/util')
const auth = require('../../../utils/auth')

Page({
  data: {
    id: '',
    alarm: null,
    bars: [],
    canHandle: false,
    showHandle: false,
    note: '',
    loading: true
  },

  onLoad(options) {
    if (!auth.isLogin()) {
      wx.reLaunch({ url: '/pages/login/login' })
      return
    }
    // 客服与管理员可处理告警，客户端与司机只读
    this.setData({ id: options.id || '', canHandle: auth.can('alarm:handle') })
    this.loadDetail()
  },

  loadDetail() {
    return http
      .get('/alarm/detail', { id: this.data.id }, { loading: false })
      .then((a) => {
        this.setData({
          alarm: a,
          bars: this.buildBars(a),
          loading: false
        })
      })
      .catch(() => this.setData({ loading: false }))
  },

  // 用 CSS 柱状图还原告警发生时的曲线片段，避免多 canvas 开销
  buildBars(a) {
    const snip = a.envSnippet || {}
    const values = snip.values || []
    if (!values.length) return []
    const threshold = snip.threshold
    const max = Math.max.apply(null, values.concat([threshold || 0]))
    const min = Math.min.apply(null, values.concat([threshold || 0]))
    const span = max - min || 1
    return values.map((v, i) => {
      const h = 8 + ((v - min) / span) * 92
      let danger = false
      if (a.type === 'TEMP_LOW' || a.type === 'OXYGEN_LOW') danger = v < threshold
      else danger = v > threshold
      return { h: h, danger: danger, v: v, label: (snip.labels || [])[i] || '' }
    })
  },

  openHandle() {
    this.setData({ showHandle: true })
  },

  closeHandle() {
    this.setData({ showHandle: false })
  },

  onNoteInput(e) {
    this.setData({ note: e.detail.value })
  },

  submitHandle() {
    const note = (this.data.note || '').trim()
    if (!note) {
      util.toast('请填写处理说明')
      return
    }
    http.post('/alarm/handle', { id: this.data.id, note: note }).then(() => {
      util.toast('已标记处理', 'success')
      this.setData({ showHandle: false, note: '' })
      this.loadDetail()
    })
  },

  goWaybill() {
    wx.navigateTo({ url: '/pages/waybill/detail/detail?id=' + this.data.alarm.waybillNo })
  }
})
