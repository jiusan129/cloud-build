// pages/cs/home/home 客服端工单台
const http = require('../../../utils/request')
const util = require('../../../utils/util')
const auth = require('../../../utils/auth')

Page({
  data: {
    user: {},
    stats: {},
    tickets: [],
    recentHandled: [],
    inited: false
  },

  onLoad() {
    if (!auth.guard(['CS', 'ADMIN'])) return
  },

  onShow() {
    if (!auth.isLogin()) return
    this.loadHome()
  },

  onPullDownRefresh() {
    this.loadHome().then(() => wx.stopPullDownRefresh())
  },

  loadHome() {
    return http
      .get('/cs/home', {}, { loading: false })
      .then((d) => {
        this.setData({
          user: d.user || {},
          stats: d.stats || {},
          tickets: d.tickets || [],
          recentHandled: d.recentHandled || [],
          inited: true
        })
      })
      .catch(() => this.setData({ inited: true }))
  },

  goDetail(e) {
    const id = e.currentTarget.dataset.id
    wx.navigateTo({ url: '/pages/alarm/detail/detail?id=' + id })
  },

  goAlarmList() {
    wx.reLaunch({ url: '/pages/alarm/list/list' })
  },

  goWaybill() {
    wx.reLaunch({ url: '/pages/waybill/list/list' })
  },

  // 记录一次客户回访（演示）
  contact(e) {
    const no = e.currentTarget.dataset.no
    util.confirm('向运单 ' + no + ' 的客户发送回访消息？').then((ok) => {
      if (!ok) return
      util.toast('回访消息已发送', 'success')
    })
  }
})
