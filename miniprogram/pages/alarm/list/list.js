// pages/alarm/list/list 告警中心（四角色共用，数据按角色隔离）
const http = require('../../../utils/request')
const auth = require('../../../utils/auth')
const subscribe = require('../../../utils/subscribe')

const TITLES = { OWNER: '告警中心', DRIVER: '异常提醒', CS: '告警工单', ADMIN: '全平台告警' }

// 只有宠物主和司机需要在手机端被「推送」，客服与管理员是坐席/后台角色，站内处理即可
const SUB_ROLES = ['OWNER', 'DRIVER']

Page({
  data: {
    tabs: [
      { key: 'ALL', label: '全部' },
      { key: 'CRITICAL', label: '严重' },
      { key: 'WARNING', label: '警告' },
      { key: 'INFO', label: '提示' }
    ],
    activeTab: 'ALL',
    onlyUnhandled: false,
    list: [],
    total: 0,
    unhandled: 0,
    inited: false,
    showSub: false,
    sub: { state: 'off', quota: 0, mock: false, configured: true }
  },

  onLoad() {
    if (!auth.guard(['OWNER', 'DRIVER', 'CS', 'ADMIN'])) return
    wx.setNavigationBarTitle({ title: TITLES[auth.getRole()] || '告警中心' })
  },

  onShow() {
    this.loadList()
    this.refreshSub()
  },

  onPullDownRefresh() {
    this.loadList().then(() => wx.stopPullDownRefresh())
  },

  switchTab(e) {
    const key = e.currentTarget.dataset.key
    this.setData({ activeTab: key }, () => this.loadList())
  },

  toggleUnhandled() {
    this.setData({ onlyUnhandled: !this.data.onlyUnhandled }, () => this.loadList())
  },

  loadList() {
    return http
      .get(
        '/alarm/list',
        { level: this.data.activeTab, onlyUnhandled: this.data.onlyUnhandled },
        { loading: false }
      )
      .then((data) => {
        this.setData({
          list: data.list || [],
          total: data.total,
          unhandled: data.unhandled,
          inited: true
        })
      })
      .catch(() => this.setData({ inited: true }))
  },

  // 订阅提醒卡片：可订阅 / 已订阅 / 被关闭 三态
  refreshSub() {
    if (SUB_ROLES.indexOf(auth.getRole()) < 0) {
      if (this.data.showSub) this.setData({ showSub: false })
      return
    }
    const st = subscribe.status()
    const state = st.banned ? 'banned' : st.quota > 0 ? 'on' : 'off'
    const view = {
      on: {
        title: '告警提醒已开启',
        desc: '还可接收 ' + st.quota + ' 条微信推送，每订阅一次得一条',
        btn: '续订'
      },
      off: {
        title: '开启告警提醒',
        desc: '温度超标、剧烈颠簸等异常直接推到微信',
        btn: '开启'
      },
      banned: {
        title: '订阅消息已被关闭',
        desc: '需在右上角 ··· → 设置 中重新允许',
        btn: '去设置'
      }
    }[state]

    this.setData({
      showSub: true,
      sub: {
        state: state,
        quota: st.quota,
        mock: st.mock,
        configured: st.configured,
        title: view.title,
        desc: view.desc,
        btn: view.btn
      }
    })
  },

  onSubscribe() {
    if (this.data.sub.state === 'banned') {
      wx.showModal({
        title: '订阅已被关闭',
        content:
          '微信不允许小程序自行打开订阅开关。请点右上角「···」→「设置」，打开「订阅消息」后回到本页重新订阅。',
        showCancel: false,
        confirmText: '知道了'
      })
      return
    }

    subscribe.request(['alarm']).then((res) => {
      if (!res.ok) {
        const tips = {
          banned: '订阅已被关闭，请到设置中开启',
          not_configured: '尚未配置订阅模板 ID',
          reject: '你取消了订阅',
          disabled: '订阅功能未开启',
          fail: '订阅失败，请稍后重试'
        }
        wx.showToast({ title: tips[res.reason] || '订阅失败', icon: 'none' })
        this.refreshSub()
        return
      }

      // 上报服务端记账：后端据此判断还能推几条、超额度时降级为站内消息
      const session = auth.getSession() || {}
      http
        .post(
          '/message/subscribe',
          {
            userId: (session.user && session.user.id) || '',
            tmplKey: 'alarm',
            tmplId: '',
            count: res.accepted
          },
          { loading: false, silent: true }
        )
        .catch(() => {})

      wx.showToast({ title: res.mock ? '演示模式：已模拟订阅' : '已开启微信提醒', icon: 'none' })
      this.refreshSub()
    })
  },

  goDetail(e) {
    const id = e.currentTarget.dataset.id
    wx.navigateTo({ url: '/pages/alarm/detail/detail?id=' + id })
  },

  goWaybill(e) {
    const no = e.currentTarget.dataset.no
    wx.navigateTo({ url: '/pages/waybill/list/list?keyword=' + no })
  }
})
