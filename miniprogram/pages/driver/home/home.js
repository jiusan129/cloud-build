// pages/driver/home/home 司机端工作台
const http = require('../../../utils/request')
const util = require('../../../utils/util')
const auth = require('../../../utils/auth')

// 在线时长展示：不足 1 小时按分钟显示，否则按小时保留 1 位。
// 心跳是从 0 开始累加的，统一按小时四舍五入会让人一直看到 0.0，像没生效。
function fmtOnline(sec) {
  const s = Math.max(0, Number(sec) || 0)
  if (s >= 3600) {
    return { onlineText: (s / 3600).toFixed(1), onlineUnit: 'h' }
  }
  return { onlineText: Math.floor(s / 60), onlineUnit: 'min' }
}

Page({
  data: {
    user: {},
    todayStats: {},
    pending: [],
    running: [],
    alarms: [],
    mileage: 0,
    onlineText: 0,
    onlineUnit: 'min',
    onTimeRate: 0,
    inited: false
  },

  onLoad() {
    if (!auth.guard(['DRIVER'])) return
  },

  onShow() {
    if (!auth.isLogin()) return
    this.loadHome()
    this.startHeartbeat()
  },

  onHide() {
    this.stopHeartbeat()
  },

  onUnload() {
    this.stopHeartbeat()
  },

  /**
   * 在线时长靠心跳累计，不再用「今天第一条事件到现在」近似：
   * 前台每 60 秒上报一次，服务端把间隔累加进当日在线秒数（>5 分钟的空白不补记）。
   * 页面进前台先立刻打一次，否则第一分钟内还是 0。
   */
  startHeartbeat() {
    this.stopHeartbeat()
    this.beat()
    this.heartbeatTimer = setInterval(() => this.beat(), 60000)
  },

  stopHeartbeat() {
    if (this.heartbeatTimer) {
      clearInterval(this.heartbeatTimer)
      this.heartbeatTimer = null
    }
  },

  beat() {
    http
      .post('/carrier/heartbeat', {}, { loading: false, silent: true })
      .then((d) => {
        if (d && d.onlineSeconds !== undefined) this.setData(fmtOnline(d.onlineSeconds))
      })
      .catch(() => {})
  },

  onPullDownRefresh() {
    this.loadHome().then(() => wx.stopPullDownRefresh())
  },

  loadHome() {
    return http
      .get('/driver/home', {}, { loading: false })
      .then((d) => {
        const fmtTask = (t) =>
          Object.assign({}, t, {
            routeText: t.from + ' → ' + t.to,
            feeText: util.formatMoney(t.fee)
          })
        this.setData(
          Object.assign(
            {
              user: d.user || {},
              todayStats: d.todayStats || {},
              pending: (d.pending || []).map(fmtTask),
              running: (d.running || []).map(fmtTask),
              alarms: (d.alarms || []).slice(0, 3),
              mileage: d.mileage || 0,
              onTimeRate: d.onTimeRate || 0,
              inited: true
            },
            // 老服务端只返回小时数，兜底换算成秒
            fmtOnline(d.onlineSeconds !== undefined ? d.onlineSeconds : (d.onlineHours || 0) * 3600)
          )
        )
      })
      .catch(() => this.setData({ inited: true }))
  },

  // 接单
  accept(e) {
    const no = e.currentTarget.dataset.no
    util.confirm('确认接下运单 ' + no + ' ？').then((ok) => {
      if (!ok) return
      http.post('/carrier/pickup', { waybillNo: no }).then(() => {
        util.toast('接单成功，请按时上门揽收', 'success')
        this.loadHome()
      })
    })
  },

  // 上报当前位置：优先取真机 GPS，取不到则降级为模拟坐标，保证演示不中断。
  // 降级时必须把 source='MOCK' 一起传：服务端据此把这条点排除在里程、
  // 停留点、偏离判定与 ETA 之外，只在库里留一条「定位不可用」的痕迹。
  report(e) {
    const no = e.currentTarget.dataset.no
    wx.showLoading({ title: '定位中', mask: true })
    const submit = (lat, lng, simulated) => {
      http
        .post(
          '/carrier/location',
          { waybillNo: no, latitude: lat, longitude: lng, source: simulated ? 'MOCK' : 'GPS' },
          { loading: false }
        )
        .then((res) => {
          wx.hideLoading()
          if (res && res.degraded) {
            // 服务端明确回了「已降级」，措辞要和提示条一致：不是「上报成功」
            util.toast('定位不可用，已按模拟位置留痕（不计里程）')
          } else {
            util.toast('位置已上报', 'success')
          }
        })
        .catch(() => wx.hideLoading())
    }
    wx.getLocation({
      type: 'gcj02',
      success: (res) => submit(res.latitude, res.longitude, false),
      fail: (err) => {
        const msg = (err && err.errMsg) || ''
        // 用户拒绝授权：引导去设置页开启，而不是静默失败
        if (msg.indexOf('auth') !== -1 || msg.indexOf('authorize') !== -1) {
          wx.hideLoading()
          util.confirm('上报实时位置需要位置权限，是否去设置页开启？').then((ok) => {
            if (ok) wx.openSetting({})
          })
          return
        }
        // 接口未开通或模拟器无定位信号：降级上报
        submit(39.9042, 116.4074, true)
      }
    })
  },

  // 通过运单号找到运单 id 再跳转
  withWaybill(no, urlBuilder) {
    http.get('/waybill/list', { keyword: no }, { loading: false }).then((d) => {
      const item = (d.list || [])[0]
      if (!item) {
        util.toast('未找到对应运单')
        return
      }
      wx.navigateTo({ url: urlBuilder(item) })
    })
  },

  goTrack(e) {
    const no = e.currentTarget.dataset.no
    this.withWaybill(no, (item) => '/pages/track/track?id=' + item.id)
  },

  // 到站交付：司机只确认「送到」，不替客户签字
  handover(e) {
    const no = e.currentTarget.dataset.no
    util.confirm('确认已将宠物交付到站？交付后由客户本人签收。').then((ok) => {
      if (!ok) return
      http.post('/carrier/handover', { waybillNo: no }).then(() => {
        util.toast('已确认交付', 'success')
        this.loadHome()
      })
    })
  },

  goEnv(e) {
    const no = e.currentTarget.dataset.no
    this.withWaybill(no, (item) => '/pages/env/env?id=' + item.id + '&waybillNo=' + item.waybillNo)
  },

  goAlarm(e) {
    const id = e.currentTarget.dataset.id
    if (id) {
      wx.navigateTo({ url: '/pages/alarm/detail/detail?id=' + id })
    } else {
      wx.reLaunch({ url: '/pages/alarm/list/list' })
    }
  },

  goTasks() {
    wx.reLaunch({ url: '/pages/carrier/tasks/tasks' })
  }
})
