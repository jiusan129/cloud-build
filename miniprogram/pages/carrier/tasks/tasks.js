// pages/carrier/tasks/tasks 司机端任务（司机视角）
const http = require('../../../utils/request')
const util = require('../../../utils/util')
const auth = require('../../../utils/auth')

Page({
  data: {
    tabs: [
      { key: 'ALL', label: '全部' },
      { key: 'PENDING', label: '待接单' },
      { key: 'RUNNING', label: '进行中' },
      { key: 'POOL', label: '抢单池' }
    ],
    activeTab: 'ALL',
    list: [],
    stats: {},
    revenueText: '0.00',
    poolCount: 0,
    inited: false
  },

  onLoad() {
    if (!auth.guard(['DRIVER'])) return
  },

  onShow() {
    if (!auth.isLogin()) return
    this.loadTasks()
  },

  onPullDownRefresh() {
    this.loadTasks().then(() => wx.stopPullDownRefresh())
  },

  switchTab(e) {
    this.setData({ activeTab: e.currentTarget.dataset.key }, () => this.loadTasks())
  },

  loadTasks() {
    // 抢单池走另一条接口：它给的是「还没派司机」的公共单，
    // 不属于「我的任务」，所以不能和 /carrier/tasks 混在同一个请求里。
    if (this.data.activeTab === 'POOL') {
      return http
        .get('/carrier/pool', {}, { loading: false })
        .then((d) => {
          this.setData({
            list: d.list || [],
            poolCount: d.count || 0,
            inited: true
          })
        })
        .catch(() => this.setData({ inited: true }))
    }
    return http
      .get('/carrier/tasks', { status: this.data.activeTab }, { loading: false })
      .then((d) => {
        this.setData({
          list: d.list || [],
          stats: d.todayStats || {},
          revenueText: util.formatMoney((d.todayStats || {}).revenue || 0),
          inited: true
        })
        // 顺手刷一下抢单池数量，让「抢单池」tab 上有个小红点数字：
        // 司机不用切过去就知道有没有新单可抢。失败就算了，不影响主列表。
        http
          .get('/carrier/pool', {}, { loading: false, silent: true })
          .then((p) => this.setData({ poolCount: p.count || 0 }))
          .catch(() => {})
      })
      .catch(() => this.setData({ inited: true }))
  },

  // 认领：只把单子挂到自己名下，状态还是「待接单」，
  // 真正出发要在「待接单」里点接单，避免手滑抢了一堆走不了的货。
  grab(e) {
    const no = e.currentTarget.dataset.no
    util.confirm('认领运单 ' + no + ' ？认领后进入「待接单」，确认出发再点接单。').then((ok) => {
      if (!ok) return
      http.post('/carrier/grab', { waybillNo: no }).then(() => {
        util.toast('认领成功', 'success')
        this.setData({ activeTab: 'PENDING' }, () => this.loadTasks())
      })
    })
  },

  accept(e) {
    const no = e.currentTarget.dataset.no
    util.confirm('确认接单 ' + no + '？').then((ok) => {
      if (!ok) return
      http.post('/carrier/pickup', { waybillNo: no }).then(() => {
        util.toast('接单成功', 'success')
        this.loadTasks()
      })
    })
  },

  report(e) {
    const no = e.currentTarget.dataset.no
    http
      .post('/carrier/location', { waybillNo: no, latitude: 39.9042, longitude: 116.4074 }, { loading: false })
      .then(() => util.toast('已上报当前位置'))
  },

  goTrack(e) {
    const no = e.currentTarget.dataset.no
    http.get('/waybill/list', { keyword: no }, { loading: false }).then((d) => {
      const item = (d.list || [])[0]
      if (!item) {
        util.toast('未找到对应运单')
        return
      }
      wx.navigateTo({ url: '/pages/track/track?id=' + item.id })
    })
  },

  // 到站交付：司机把宠物交到站点/客户手上，只是「我送到了」的确认。
  // 签收是客户本人的事，所以这里不再跳签收页。
  handover(e) {
    const no = e.currentTarget.dataset.no
    util
      .confirm('确认已将宠物交付到站？交付后由客户本人签收。')
      .then((ok) => {
        if (!ok) return
        http.post('/carrier/handover', { waybillNo: no }).then(() => {
          util.toast('已确认交付', 'success')
          this.loadTasks()
        })
      })
  }
})
