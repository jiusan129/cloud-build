// pages/index/index 首页（游客可见平台介绍，登录后展示运单概览）
const http = require('../../utils/request')
const util = require('../../utils/util')
const config = require('../../utils/config')
const auth = require('../../utils/auth')

Page({
  data: {
    guest: true,
    ownerView: false,
    roleMeta: {},
    user: {},
    userInitial: '用',
    stats: {},
    inTransit: [],
    latestAlarm: null,
    greeting: '你好',
    loading: true,
    // 游客态展示用
    flowSteps: ['在线下单', '上门揽收', '全程监控', '交接签收'],
    // 游客首页第一屏的自助入口：运费、客服、指南、须知
    services: [
      { key: 'price', icon: '¥', color: '#FF8800', bg: '#FFF3E4', label: '运费说明' },
      { key: 'phone', icon: '电', color: '#2BA471', bg: '#E7F5EF', label: '客服热线' },
      { key: 'guide', icon: '路', color: '#3370FF', bg: '#EAF1FF', label: '托运指南' },
      { key: 'notice', icon: '问', color: '#8B7CF6', bg: '#F1EEFE', label: '托运需知' }
    ],
    caps: [
      { icon: '位', color: '#2BA471', name: '实时定位', desc: '30 秒刷新车辆位置与行驶轨迹' },
      { icon: '环', color: '#3370FF', name: '环境监控', desc: '温度 / 湿度 / 震动 / 含氧量四项指标' },
      { icon: '警', color: '#FF8800', name: '智能告警', desc: '规则引擎判定异常，秒级推送提醒' },
      { icon: '时', color: '#8B7CF6', name: '送达预测', desc: '卡尔曼滤波 ETA，实时修正到达时间' }
    ]
  },

  onLoad() {
    this.setData({ greeting: this.getGreeting() })
  },

  onShow() {
    const guest = auth.isGuest()
    const role = auth.getRole()
    // 只有客户端身份才展示运单概览；司机 / 客服 / 管理员留在平台介绍，
    // 避免出现「用司机身份渲染客户首页」这种错位，也不会把底栏藏掉。
    const ownerView = role === auth.ROLES.OWNER

    this.setData({
      guest: guest,
      ownerView: ownerView,
      roleMeta: auth.getRoleMeta(role),
      user: auth.getUser() || {},
      userInitial: ((auth.getUser() || {}).nickname || '用').slice(0, 1)
    })

    if (!ownerView) {
      this.setData({ loading: false })
      return
    }
    this.loadData()
  },

  onPullDownRefresh() {
    if (!this.data.ownerView) {
      wx.stopPullDownRefresh()
      return
    }
    this.loadData().then(() => wx.stopPullDownRefresh())
  },

  getGreeting() {
    const h = new Date().getHours()
    if (h < 6) return '凌晨好'
    if (h < 12) return '上午好'
    if (h < 14) return '中午好'
    if (h < 18) return '下午好'
    return '晚上好'
  },

  loadData() {
    return http
      .get('/home/overview', {}, { loading: false })
      .then((data) => {
        this.setData({
          user: auth.getUser() || {},
          stats: data.stats,
          inTransit: (data.inTransit || []).map((w) =>
            Object.assign({}, w, {
              avatarText: w.pet && w.pet.name ? w.pet.name.slice(0, 1) : '宠',
              routeText: w.from + ' → ' + w.to,
              remainText: util.formatDistance(w.distance ? w.distance.remain : 0),
              tempText: util.formatEnv(w, 'temp', '℃'),
              humidityText: util.formatEnv(w, 'humidity', '%')
            })
          ),
          latestAlarm: data.latestAlarm,
          loading: false
        })
      })
      .catch(() => this.setData({ loading: false }))
  },

  // 去登录
  goLogin() {
    auth.toLogin()
  },

  // 游客：服务入口网格
  onService(e) {
    const key = e.currentTarget.dataset.key
    if (key === 'phone') {
      this.callService()
      return
    }
    if (key === 'price') {
      wx.showModal({
        title: '运费说明',
        content: '基础运费 ¥' + config.BASE_FEE + '，按里程与增值服务加价。需要精确报价请先下单填写起终点。',
        confirmText: '去下单',
        success: (res) => {
          if (res.confirm) this.goOrder()
        }
      })
      return
    }
    // 托运指南 / 托运需知 → 帮助中心
    this.goHelp()
  },

  // 客服热线（配置里的演示号码）
  callService() {
    wx.makePhoneCall({
      phoneNumber: config.SERVICE_PHONE,
      fail: (err) => {
        const msg = (err && err.errMsg) || ''
        if (msg.indexOf('cancel') !== -1) return
        util.toast('客服热线 ' + config.SERVICE_PHONE_TEXT + '（演示号码）')
      }
    })
  },

  // 分享给好友
  onShareAppMessage() {
    return {
      title: '宠物运输全程监控 · 位置、环境、异常全程可查',
      path: '/pages/index/index'
    }
  },

  // 分享到朋友圈
  onShareTimeline() {
    return { title: '宠物运输全程监控 · 位置、环境、异常全程可查' }
  },

  // 非客户端身份：跳到各自的工作台
  goRoleHome() {
    wx.reLaunch({ url: auth.homeOf() })
  },

  // 切换身份：退出当前登录，回到游客态
  goSwitch() {
    util.confirm('切换身份将退出当前登录，回到首页游客状态。').then((ok) => {
      if (ok) auth.logout()
    })
  },

  // 下单：未登录先进登录页
  goOrder() {
    if (auth.isGuest()) {
      auth.toLogin('order')
      return
    }
    if (!auth.can('order:create')) {
      util.toast('当前角色无下单权限')
      return
    }
    wx.navigateTo({ url: '/pages/order/create/create' })
  },

  goDetail(e) {
    const id = e.currentTarget.dataset.id
    wx.navigateTo({ url: '/pages/waybill/detail/detail?id=' + id })
  },

  // 订单/告警列表是 tab 页，需用 reLaunch
  goAlarm() {
    wx.reLaunch({ url: '/pages/alarm/list/list' })
  },

  goWaybillList() {
    wx.reLaunch({ url: '/pages/waybill/list/list' })
  },

  goPets() {
    wx.navigateTo({ url: '/pages/pet/list/list' })
  },

  goEta() {
    wx.navigateTo({ url: '/pages/eta/eta' })
  },

  goMessage() {
    wx.navigateTo({ url: '/pages/message/message' })
  },

  goHelp() {
    wx.navigateTo({ url: '/pages/help/help' })
  }
})
