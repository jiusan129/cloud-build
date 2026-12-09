// app.js
const config = require('./utils/config')
const auth = require('./utils/auth')

App({
  globalData: {
    userInfo: null,
    token: '',
    role: '',
    baseUrl: config.BASE_URL,
    useMock: config.USE_MOCK,
    // 下单页暂存，跨页传递用
    orderDraft: null
  },

  onLaunch() {
    // 演示版：冷启动一律回到游客态，保证打开小程序先看到首页而不是上次的某个角色工作台
    if (config.RESET_ON_LAUNCH) {
      auth.clearSession()
      return
    }
    // 正式行为：从本地恢复登录态
    const session = auth.getSession()
    if (session && session.token) {
      this.applySession(session)
    }
  },

  // 登录成功后写入全局态
  applySession(session) {
    if (!session) return
    auth.setSession(session)
    this.globalData.userInfo = session.user
    this.globalData.token = session.token
    this.globalData.role = session.role
  }
})
