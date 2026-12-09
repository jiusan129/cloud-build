// pages/admin/dispatch/dispatch 派单中心（管理员）
// 两个视角：待派单（还没有司机）/ 已派单（等司机接单），
// 三个动作都走 POST /admin/waybill/assign：指派 / 改派 / 收回（driverId 传 null）。
const http = require('../../../utils/request')
const util = require('../../../utils/util')
const auth = require('../../../utils/auth')

Page({
  data: {
    tabs: [
      { key: 'UNASSIGNED', label: '待派单' },
      { key: 'ASSIGNED', label: '已派单' }
    ],
    activeTab: 'UNASSIGNED',
    list: [],
    drivers: [],
    inited: false,
    // 派单弹层
    sheetVisible: false,
    current: null,
    pickedId: 0,
    submitting: false
  },

  onLoad() {
    if (!auth.guard(['ADMIN'])) return
  },

  onShow() {
    if (!auth.isLogin()) return
    this.loadAll()
  },

  onPullDownRefresh() {
    this.loadAll().then(() => wx.stopPullDownRefresh())
  },

  switchTab(e) {
    this.setData({ activeTab: e.currentTarget.dataset.key }, () => this.loadList())
  },

  loadAll() {
    // 司机列表只在打开弹层时真正用到，但和运单一起并发拉，
    // 免得点「指派」时再等一次网络。
    return Promise.all([this.loadList(), this.loadDrivers()])
  },

  loadList() {
    return http
      .get('/admin/waybill/pending', { scope: this.data.activeTab }, { loading: false })
      .then((list) => this.setData({ list: list || [], inited: true }))
      .catch(() => this.setData({ inited: true }))
  },

  loadDrivers() {
    return http
      .get('/admin/drivers', {}, { loading: false })
      .then((drivers) => this.setData({ drivers: drivers || [] }))
      .catch(() => {})
  },

  openSheet(e) {
    const item = this.data.list[e.currentTarget.dataset.idx]
    if (!item) return
    if (!this.data.drivers.length) {
      util.toast('暂无可派司机，请先录入司机账号')
      return
    }
    this.setData({
      sheetVisible: true,
      current: item,
      pickedId: 0
    })
  },

  closeSheet() {
    if (this.data.submitting) return
    this.setData({ sheetVisible: false, current: null, pickedId: 0 })
  },

  noop() {},

  pickDriver(e) {
    this.setData({ pickedId: Number(e.currentTarget.dataset.id) })
  },

  confirmAssign() {
    const { current, pickedId } = this.data
    if (!current) return
    if (!pickedId) {
      util.toast('先选一位司机')
      return
    }
    this.submit({ waybillId: current.id, driverId: pickedId }, '派单成功')
  },

  // 收回派单：driverId 传 null，运单退回待接单池让司机自己抢
  recall(e) {
    const item = this.data.list[e.currentTarget.dataset.idx]
    if (!item) return
    util.confirm('收回 ' + item.waybillNo + ' 的派单？收回后该单会进入公共抢单池。').then((ok) => {
      if (!ok) return
      this.submit({ waybillId: item.id, driverId: null }, '已收回派单')
    })
  },

  submit(body, okText) {
    if (this.data.submitting) return
    this.setData({ submitting: true })
    http
      .post('/admin/waybill/assign', body)
      .then(() => {
        this.setData({ submitting: false, sheetVisible: false, current: null, pickedId: 0 })
        util.toast(okText, 'success')
        this.loadList()
      })
      .catch(() => this.setData({ submitting: false }))
  },

  // 派单只看地址和里程还不够，跳详情能顺手看宠物与服务项
  goDetail(e) {
    wx.navigateTo({ url: '/pages/waybill/detail/detail?id=' + e.currentTarget.dataset.id })
  }
})
