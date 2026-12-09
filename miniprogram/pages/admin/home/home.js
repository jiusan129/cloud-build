// pages/admin/home/home 管理员数据看板
const http = require('../../../utils/request')
const auth = require('../../../utils/auth')

Page({
  data: {
    user: {},
    stats: {},
    trend: [],
    carrierRank: [],
    roleDist: [],
    systemStatus: [],
    totalRole: 0,
    inited: false
  },

  onLoad() {
    if (!auth.guard(['ADMIN'])) return
  },

  onShow() {
    if (!auth.isLogin()) return
    this.loadDashboard()
  },

  onPullDownRefresh() {
    this.loadDashboard().then(() => wx.stopPullDownRefresh())
  },

  loadDashboard() {
    return http
      .get('/admin/dashboard', {}, { loading: false })
      .then((d) => {
        const trend = d.trend || []
        const max = trend.reduce((m, t) => (t.value > m ? t.value : m), 0) || 1

        const roleDist = d.roleDist || []
        const totalRole = roleDist.reduce((s, r) => s + r.count, 0) || 1

        this.setData({
          user: d.user || {},
          stats: d.stats || {},
          trend: trend.map((t) =>
            Object.assign({}, t, { h: Math.max(8, Math.round((t.value / max) * 100)) })
          ),
          carrierRank: d.carrierRank || [],
          roleDist: roleDist.map((r) =>
            Object.assign({}, r, { pct: Math.round((r.count / totalRole) * 100) })
          ),
          totalRole,
          systemStatus: d.systemStatus || [],
          inited: true
        })
      })
      .catch(() => this.setData({ inited: true }))
  },

  goUsers() {
    wx.reLaunch({ url: '/pages/admin/users/users' })
  },

  // 派单中心：待派单 / 已派单两个视角，指派、改派、收回都在这一页
  goDispatch() {
    wx.navigateTo({ url: '/pages/admin/dispatch/dispatch' })
  },

  goWaybill() {
    wx.reLaunch({ url: '/pages/waybill/list/list' })
  },

  goAlarm() {
    wx.reLaunch({ url: '/pages/alarm/list/list' })
  },

  // 系统配置（演示占位）
  goConfig() {
    wx.showModal({
      title: '告警阈值配置',
      content: '温度 10~28℃\n湿度 30~75%\n震动峰值 3.0g\n含氧量 ≥19.5%',
      showCancel: false
    })
  }
})
