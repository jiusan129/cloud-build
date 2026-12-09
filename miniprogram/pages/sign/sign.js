// pages/sign/sign 交接签收（健康检查 + 拍照 + 手写签名）
const http = require('../../utils/request')
const util = require('../../utils/util')
const auth = require('../../utils/auth')

const CHECKS = [
  { key: 'spirit', label: '精神状态', desc: '清醒、反应正常', checked: false },
  { key: 'injury', label: '体表外伤', desc: '无擦伤、无出血', checked: false },
  { key: 'temp', label: '体温正常', desc: '与出发时无显著差异', checked: false },
  { key: 'eat', label: '进食饮水', desc: '愿意进食、饮水正常', checked: false }
]

Page({
  data: {
    waybillId: '',
    waybillNo: '',
    detail: null,
    checks: CHECKS.map((c) => Object.assign({}, c)),
    photos: [],
    signName: '',
    submitting: false,
    receipt: null
  },

  onLoad(options) {
    // 签收主体只有客户本人；司机只做「到站交付」，不在这里签字
    if (!auth.guard(['OWNER'])) return
    this.setData({
      waybillId: options.waybillId || '',
      waybillNo: options.waybillNo || ''
    })
    this.loadDetail()
  },

  onReady() {
    this.initCanvas()
  },

  loadDetail() {
    if (!this.data.waybillId) return
    http.get('/waybill/detail', { id: this.data.waybillId }, { loading: false }).then((d) => {
      this.setData({ detail: d, signName: d.to.contact || '' })
    })
  },

  initCanvas() {
    wx.createSelectorQuery()
      .select('#signCanvas')
      .fields({ node: true, size: true, rect: true })
      .exec((res) => {
        if (!res || !res[0] || !res[0].node) return
        const canvas = res[0].node
        const ctx = canvas.getContext('2d')
        const info = wx.getWindowInfo ? wx.getWindowInfo() : wx.getSystemInfoSync()
        const dpr = info.pixelRatio || 2
        canvas.width = res[0].width * dpr
        canvas.height = res[0].height * dpr
        ctx.scale(dpr, dpr)
        ctx.lineWidth = 3
        ctx.lineCap = 'round'
        ctx.lineJoin = 'round'
        ctx.strokeStyle = '#1F2329'
        this.canvas = canvas
        this.signCtx = ctx
        this.cw = res[0].width
        this.chH = res[0].height
        this.canvasRect = { left: res[0].left || 0, top: res[0].top || 0 }
        this.hasSign = false
      })
  },

  // 部分基础库下 canvas 触摸事件的 x/y 是页面坐标，这里统一换算成 canvas 内坐标
  getPoint(t) {
    if (typeof t.x === 'number' && t.x >= -2 && t.x <= this.cw + 2) {
      return { x: t.x, y: t.y }
    }
    const rect = this.canvasRect || { left: 0, top: 0 }
    return { x: t.clientX - rect.left, y: t.clientY - rect.top }
  },

  onTouchStart(e) {
    if (!this.signCtx) return
    const t = e.changedTouches[0] || e.touches[0]
    const p = this.getPoint(t)
    this.lastX = p.x
    this.lastY = p.y
    this.drawing = true
    this.hasSign = true
    this.setData({ signTip: false })
  },

  onTouchMove(e) {
    if (!this.drawing || !this.signCtx) return
    const t = e.changedTouches[0] || e.touches[0]
    const p = this.getPoint(t)
    const ctx = this.signCtx
    ctx.beginPath()
    ctx.moveTo(this.lastX, this.lastY)
    ctx.lineTo(p.x, p.y)
    ctx.stroke()
    this.lastX = p.x
    this.lastY = p.y
  },

  onTouchEnd() {
    this.drawing = false
  },

  clearSign() {
    if (!this.signCtx) return
    this.signCtx.clearRect(0, 0, this.canvas.width, this.canvas.height)
    this.hasSign = false
    util.toast('已清除签名')
  },

  toggleCheck(e) {
    const idx = e.currentTarget.dataset.index
    this.setData({ ['checks[' + idx + '].checked']: !this.data.checks[idx].checked })
  },

  takePhoto() {
    wx.chooseMedia({
      count: 1,
      mediaType: ['image'],
      sourceType: ['camera', 'album'],
      success: (res) => {
        const path = res.tempFiles[0].tempFilePath
        this.setData({ photos: this.data.photos.concat(path) })
      }
    })
  },

  removePhoto(e) {
    const idx = e.currentTarget.dataset.index
    const photos = this.data.photos.slice()
    photos.splice(idx, 1)
    this.setData({ photos: photos })
  },

  onNameInput(e) {
    this.setData({ signName: e.detail.value })
  },

  submit() {
    const unchecked = this.data.checks.filter((c) => !c.checked)
    if (unchecked.length > 0) {
      util.toast('请先完成全部健康检查项')
      return
    }
    if (!this.data.signName.trim()) {
      util.toast('请填写签收人姓名')
      return
    }
    if (!this.hasSign) {
      util.toast('请在签名区手写签名')
      return
    }
    if (this.data.submitting) return
    this.setData({ submitting: true })

    http
      .post('/sign/submit', {
        waybillId: this.data.waybillId,
        waybillNo: this.data.waybillNo,
        signName: this.data.signName,
        checks: this.data.checks.filter((c) => c.checked).map((c) => c.key),
        photoCount: this.data.photos.length
      })
      .then((r) => {
        this.setData({ receipt: r, submitting: false })
      })
      .catch(() => this.setData({ submitting: false }))
  },

  backToDetail() {
    wx.navigateBack({
      delta: 1,
      fail: () => wx.redirectTo({ url: '/pages/waybill/list/list' })
    })
  }
})
