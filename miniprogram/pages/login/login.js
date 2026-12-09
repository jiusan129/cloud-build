// pages/login/login 微信授权登录（角色由后端按 openid 判定，前端不选身份）
const http = require('../../utils/request')
const auth = require('../../utils/auth')
const config = require('../../utils/config')

Page({
  data: {
    loading: false,
    errMsg: '',
    isMock: config.USE_MOCK,
    showDemo: config.SHOW_DEMO,
    // 仅演示环境展示，用于模拟「另一个已绑定的微信号」
    demoRoles: auth.ROLE_LIST.map((r) => ({
      key: r.key,
      name: r.name,
      alias: r.alias,
      color: r.color,
      light: r.light,
      initial: r.name[0]
    }))
  },

  onLoad(options) {
    this.from = (options && options.from) || ''
    if (auth.isLogin()) {
      const pages = getCurrentPages()
      if (pages.length > 1) {
        wx.navigateBack()
      } else {
        wx.reLaunch({ url: auth.homeOf() })
      }
    }
  },

  /* ---------------- 微信授权登录 ---------------- */
  wxLogin() {
    if (this.data.loading) return
    this.setData({ loading: true, errMsg: '' })
    wx.login({
      success: (res) => {
        if (!res.code) {
          this.setData({ loading: false, errMsg: '获取微信登录凭证失败，请重试' })
          return
        }
        // 带上已记住的 openid，保证同一个微信每次登录身份稳定
        this.doLogin('/auth/wxlogin', { code: res.code, openid: auth.getOpenid() })
      },
      fail: () => {
        this.setData({ loading: false, errMsg: '你取消了微信授权，可稍后再试' })
      }
    })
  },

  doLogin(url, params, opts) {
    this.pendingOpts = opts || {}
    http
      .post(url, params, { loading: false, silent: true })
      .then((data) => this.afterLogin(data))
      .catch((err) => {
        this.setData({ loading: false, errMsg: (err && err.message) || '登录失败，请重试' })
      })
  },

  afterLogin(data) {
    const app = getApp()
    const session = { token: data.token, role: data.role, user: data.user }
    if (app && app.applySession) {
      app.applySession(session)
    } else {
      auth.setSession(session)
    }
    // 只有真实微信授权才把 openid 记到本机；演示按钮是临时身份，不覆盖
    if (data.openid && !(this.pendingOpts && this.pendingOpts.demo)) {
      auth.setOpenid(data.openid)
    }

    const meta = auth.getRoleMeta(data.role)
    wx.showToast({
      title: data.bound === false ? '已进入客户端' : '已进入' + meta.name,
      icon: 'success',
      duration: 700
    })

    setTimeout(() => {
      if (data.role === auth.ROLES.OWNER) {
        // 客户端：回到触发登录的页面继续操作
        const pages = getCurrentPages()
        if (pages.length > 1) {
          wx.navigateBack()
        } else {
          wx.reLaunch({ url: '/pages/index/index' })
        }
      } else {
        // 员工：直接进对应工作台
        wx.reLaunch({ url: auth.homeOf(data.role) })
      }
    }, 600)
  },

  /* ---------------- 员工绑定通道 ---------------- */
  goBind() {
    wx.navigateTo({ url: '/pages/bind/bind' })
  },

  goHelp() {
    wx.navigateTo({ url: '/pages/help/help' })
  },

  /* ---------------- 演示：模拟不同微信号 ---------------- */
  demoLogin(e) {
    if (this.data.loading) return
    this.setData({ loading: true, errMsg: '' })
    this.doLogin('/auth/demo', { role: e.currentTarget.dataset.key }, { demo: true })
  },

  skip() {
    const pages = getCurrentPages()
    if (pages.length > 1) {
      wx.navigateBack()
    } else {
      wx.reLaunch({ url: '/pages/index/index' })
    }
  }
})
