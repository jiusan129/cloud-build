// pages/message/message 消息通知
const http = require('../../utils/request')
const util = require('../../utils/util')

Page({
  data: {
    tabs: [
      { key: 'ALL', label: '全部' },
      { key: 'ALARM', label: '告警' },
      { key: 'WAYBILL', label: '运单' },
      { key: 'SYSTEM', label: '系统' }
    ],
    activeTab: 'ALL',
    list: [],
    unread: 0,
    inited: false
  },

  onShow() {
    this.loadList()
  },

  switchTab(e) {
    this.setData({ activeTab: e.currentTarget.dataset.key }, () => this.loadList())
  },

  loadList() {
    return http
      .get('/message/list', { type: this.data.activeTab }, { loading: false })
      .then((d) => {
        this.setData({ list: d.list || [], unread: d.unread, inited: true })
      })
      .catch(() => this.setData({ inited: true }))
  },

  openMessage(e) {
    const item = e.currentTarget.dataset.item
    http.post('/message/read', { id: item.id }, { loading: false, silent: true }).then((r) => {
      this.setData({ unread: r.unread })
    })
    if (!item.link) return
    if (item.link.id) {
      const page = item.link.page
      if (page.indexOf('alarm') > -1) {
        wx.navigateTo({ url: page + '?id=' + item.link.id })
      } else {
        wx.navigateTo({ url: page + '?id=' + item.link.id })
      }
    }
  },

  readAll() {
    if (this.data.unread === 0) {
      util.toast('没有未读消息')
      return
    }
    http.post('/message/read', { all: true }, { loading: false }).then((r) => {
      this.setData({ unread: r.unread })
      this.loadList()
      util.toast('已全部标记为已读')
    })
  }
})
