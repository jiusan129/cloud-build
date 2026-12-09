// pages/mine/mine 个人中心（四端共用，未登录时作为登录入口）
const http = require('../../utils/request')
const util = require('../../utils/util')
const config = require('../../utils/config')
const auth = require('../../utils/auth')

// 各角色的功能菜单
const ROLE_MENUS = {
  OWNER: [
    { key: 'pet', label: '宠物档案', desc: '管理宠物基础信息', icon: '宠', color: '#4E8EF7' },
    { key: 'message', label: '消息通知', desc: '告警与运单动态', icon: '信', color: '#FF9F43' },
    { key: 'eta', label: 'ETA 模型对比', desc: '三种算法的预测结果', icon: '时', color: '#2BA471' },
    { key: 'order', label: '立即下单', desc: '发起一次宠物托运', icon: '单', color: '#8B7CF6' }
  ],
  DRIVER: [
    { key: 'tasks', label: '我的运输任务', desc: '待接单 / 进行中 / 已完成', icon: '单', color: '#3370FF' },
    { key: 'alarm', label: '异常提醒', desc: '承运运单的告警记录', icon: '警', color: '#FF9F43' },
    { key: 'message', label: '消息通知', desc: '派单与调度消息', icon: '信', color: '#8B7CF6' },
    { key: 'eta', label: 'ETA 模型对比', desc: '送达时间预测依据', icon: '时', color: '#2BA471' }
  ],
  CS: [
    { key: 'alarm', label: '告警工单', desc: '处理运输异常工单', icon: '警', color: '#FF8800' },
    { key: 'waybill', label: '运单查询', desc: '按运单号检索全量运单', icon: '运', color: '#3370FF' },
    { key: 'message', label: '消息通知', desc: '客户与司机协同消息', icon: '信', color: '#8B7CF6' },
    { key: 'eta', label: 'ETA 模型对比', desc: '向客户解释延误原因', icon: '时', color: '#2BA471' }
  ],
  ADMIN: [
    { key: 'users', label: '账号管理', desc: '四端账号与权限启停', icon: '账', color: '#8B7CF6' },
    { key: 'alarm', label: '全平台告警', desc: '查看所有异常记录', icon: '警', color: '#FF8800' },
    { key: 'waybill', label: '运单监控', desc: '全量运单状态跟踪', icon: '运', color: '#3370FF' },
    { key: 'message', label: '消息通知', desc: '系统与运营消息', icon: '信', color: '#2BA471' }
  ]
}

// 菜单跳转表：tab 页用 reLaunch，非 tab 用 navigateTo，action 走本地交互
const MENU_ROUTE = {
  pet: { url: '/pages/pet/list/list', tab: false },
  message: { url: '/pages/message/message', tab: false },
  eta: { url: '/pages/eta/eta', tab: false },
  order: { url: '/pages/order/create/create', tab: false },
  tasks: { url: '/pages/carrier/tasks/tasks', tab: true },
  alarm: { url: '/pages/alarm/list/list', tab: true },
  waybill: { url: '/pages/waybill/list/list', tab: true },
  users: { url: '/pages/admin/users/users', tab: true },
  // 游客菜单
  cs: { action: 'call' },
  faq: { url: '/pages/help/help', tab: false },
  about: { url: '/pages/about/about', tab: false },
  setting: { action: 'setting' }
}

// 未登录时的通用菜单（与登录后的角色菜单区分开）
const GUEST_MENUS = [
  { key: 'cs', label: '在线客服', icon: '服' },
  { key: 'faq', label: '常见问题', icon: '问' },
  { key: 'about', label: '关于本系统', icon: '关' },
  { key: 'setting', label: '设置', icon: '设' }
]

Page({
  data: {
    // 初值直接读登录态，避免已登录用户先闪一下游客头部再切换
    guest: auth.isGuest(),
    user: {},
    roleMeta: {},
    menus: [],
    guestMenus: GUEST_MENUS,
    version: config.VERSION,
    env: config.ENV,
    useMock: config.USE_MOCK
  },

  onShow() {
    const guest = auth.isGuest()
    const role = auth.getRole()
    const meta = auth.getRoleMeta(role)

    this.setData({
      guest: guest,
      roleMeta: meta,
      menus: guest ? [] : ROLE_MENUS[role] || ROLE_MENUS.OWNER
    })

    wx.setNavigationBarTitle({ title: guest ? '我的' : '我的 · ' + meta.name })
    // 游客态页面头部是深色，导航栏跟着走，避免绿底 + 深灰头拼在一起
    wx.setNavigationBarColor({
      frontColor: '#ffffff',
      backgroundColor: guest ? '#2B322F' : meta.color
    })

    if (guest) {
      this.setData({ user: {} })
      return
    }
    this.loadProfile()
  },

  loadProfile() {
    http.get('/user/profile', {}, { loading: false }).then((u) => {
      this.setData({ user: u })
    })
  },

  // 未登录时点用户卡直接去登录
  onUserCard() {
    if (this.data.guest) {
      auth.toLogin('mine')
      return
    }
    wx.showToast({ title: '资料编辑功能开发中', icon: 'none' })
  },

  goLogin() {
    auth.toLogin('mine')
  },

  // 未登录点「我的订单」：进运单页，那一页本身带登录引导
  goOrderEntry() {
    wx.reLaunch({ url: '/pages/waybill/list/list' })
  },

  goMenu(e) {
    const key = e.currentTarget.dataset.key
    const route = MENU_ROUTE[key]
    if (!route) return
    if (route.action === 'call') {
      this.callService()
      return
    }
    if (route.action === 'setting') {
      this.openSetting()
      return
    }
    if (route.tab) {
      wx.reLaunch({ url: route.url })
    } else {
      wx.navigateTo({ url: route.url })
    }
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

  // 设置：数据源信息 / 清除登录缓存
  openSetting() {
    wx.showActionSheet({
      itemList: ['数据源与版本信息', '清除登录缓存'],
      success: (res) => {
        if (res.tapIndex === 0) {
          this.switchEnv()
          return
        }
        util.confirm('清除后回到游客状态，需要重新微信授权登录。').then((ok) => {
          if (ok) auth.logout()
        })
      }
    })
  },

  goHelp() {
    wx.navigateTo({ url: '/pages/help/help' })
  },

  goAbout() {
    wx.navigateTo({ url: '/pages/about/about' })
  },

  switchEnv() {
    wx.showModal({
      title: '当前数据源',
      content:
        'ENV = ' + this.data.env + '\n' +
        (this.data.useMock ? '正在使用本地 mock 数据，不发起网络请求。' : '正在请求 ' + config.BASE_URL),
      showCancel: false
    })
  },

  // 退出登录 → 回到未登录态
  logout() {
    util.confirm('确认退出当前角色？退出后可选择其他角色登录。').then((ok) => {
      if (!ok) return
      auth.logout()
    })
  }
})
