// utils/auth.js 四端角色定义、权限矩阵与登录态管理
const STORAGE_KEY = 'pet_auth_session'

const ROLES = {
  OWNER: 'OWNER',   // 客户端（宠物主）
  DRIVER: 'DRIVER', // 司机端（承运司机）
  CS: 'CS',         // 客服端（客服专员）
  ADMIN: 'ADMIN'    // 管理员端（系统管理员）
}

// 四个角色的展示信息与默认演示账号
const ROLE_LIST = [
  {
    key: 'OWNER',
    name: '客户端',
    alias: '宠物主',
    desc: '下单托运 · 全程监控',
    color: '#2BA471',
    deep: '#1E7A54',
    light: '#E7F5EF',
    account: 'owner',
    password: '123456',
    home: '/pages/index/index'
  },
  {
    key: 'DRIVER',
    name: '司机端',
    alias: '承运司机',
    desc: '接单运输 · 交接签收',
    color: '#3370FF',
    deep: '#2450C4',
    light: '#EAF1FF',
    account: 'driver',
    password: '123456',
    home: '/pages/driver/home/home'
  },
  {
    key: 'CS',
    name: '客服端',
    alias: '客服专员',
    desc: '告警工单 · 客户协同',
    color: '#FF8800',
    deep: '#D96A00',
    light: '#FFF3E6',
    account: 'cs',
    password: '123456',
    home: '/pages/cs/home/home'
  },
  {
    key: 'ADMIN',
    name: '管理员端',
    alias: '系统管理员',
    desc: '数据看板 · 账号配置',
    color: '#8B7CF6',
    deep: '#6355D8',
    light: '#F1EEFE',
    account: 'admin',
    password: '123456',
    home: '/pages/admin/home/home'
  }
]

// 每个角色的底部导航（原生 tabBar 无法按角色切换，故自绘）
// mode: reLaunch 切根页 / navigate 压栈进入（用于有固定底部操作条的页面）
// center: 中间凸起的大圆钮，点击弹出「更多」功能面板
// icon: 纯 CSS 绘制的图标键名，见 components/role-tabbar/role-tabbar.wxss
const CENTER = { key: 'more', label: '更多', center: true, icon: 'more' }

const TABS = {
  // 客户端与游客共用这一套：首页 / 下单 /（更多）/ 订单 / 我的
  OWNER: [
    { key: 'home', label: '首页', icon: 'home', url: '/pages/index/index', mode: 'reLaunch' },
    { key: 'order', label: '下单', icon: 'add', url: '/pages/order/create/create', mode: 'navigate' },
    CENTER,
    { key: 'waybill', label: '订单', icon: 'list', url: '/pages/waybill/list/list', mode: 'reLaunch' },
    { key: 'mine', label: '我的', icon: 'mine', url: '/pages/mine/mine', mode: 'reLaunch' }
  ],
  DRIVER: [
    { key: 'home', label: '工作台', icon: 'home', url: '/pages/driver/home/home', mode: 'reLaunch' },
    { key: 'task', label: '任务', icon: 'list', url: '/pages/carrier/tasks/tasks', mode: 'reLaunch' },
    CENTER,
    { key: 'alarm', label: '告警', icon: 'alarm', url: '/pages/alarm/list/list', mode: 'reLaunch' },
    { key: 'mine', label: '我的', icon: 'mine', url: '/pages/mine/mine', mode: 'reLaunch' }
  ],
  CS: [
    { key: 'home', label: '工单台', icon: 'home', url: '/pages/cs/home/home', mode: 'reLaunch' },
    { key: 'waybill', label: '运单', icon: 'list', url: '/pages/waybill/list/list', mode: 'reLaunch' },
    CENTER,
    { key: 'alarm', label: '告警', icon: 'alarm', url: '/pages/alarm/list/list', mode: 'reLaunch' },
    { key: 'mine', label: '我的', icon: 'mine', url: '/pages/mine/mine', mode: 'reLaunch' }
  ],
  ADMIN: [
    { key: 'home', label: '看板', icon: 'home', url: '/pages/admin/home/home', mode: 'reLaunch' },
    { key: 'user', label: '账号', icon: 'mine', url: '/pages/admin/users/users', mode: 'reLaunch' },
    CENTER,
    { key: 'waybill', label: '运单', icon: 'list', url: '/pages/waybill/list/list', mode: 'reLaunch' },
    { key: 'mine', label: '我的', icon: 'mine', url: '/pages/mine/mine', mode: 'reLaunch' }
  ]
}

// 中间圆钮弹出的「更多」快捷功能
const MORE = {
  GUEST: [
    { label: '帮助中心', route: '/pages/help/help', mode: 'navigate' },
    { label: '关于本小程序', route: '/pages/about/about', mode: 'navigate' },
    { label: '登录 / 切换身份', action: 'login' }
  ],
  OWNER: [
    { label: '宠物档案', route: '/pages/pet/list/list', mode: 'navigate' },
    { label: '告警中心', route: '/pages/alarm/list/list', mode: 'reLaunch' },
    { label: 'ETA 送达预测', route: '/pages/eta/eta', mode: 'navigate' },
    { label: '消息通知', route: '/pages/message/message', mode: 'navigate' },
    { label: '切换身份', action: 'logout' }
  ],
  DRIVER: [
    { label: '告警中心', route: '/pages/alarm/list/list', mode: 'reLaunch' },
    { label: '消息通知', route: '/pages/message/message', mode: 'navigate' },
    { label: '帮助中心', route: '/pages/help/help', mode: 'navigate' },
    { label: '切换身份', action: 'logout' }
  ],
  CS: [
    { label: '消息通知', route: '/pages/message/message', mode: 'navigate' },
    { label: 'ETA 送达预测', route: '/pages/eta/eta', mode: 'navigate' },
    { label: '帮助中心', route: '/pages/help/help', mode: 'navigate' },
    { label: '切换身份', action: 'logout' }
  ],
  ADMIN: [
    { label: '消息通知', route: '/pages/message/message', mode: 'navigate' },
    { label: '全平台告警', route: '/pages/alarm/list/list', mode: 'reLaunch' },
    { label: '关于本小程序', route: '/pages/about/about', mode: 'navigate' },
    { label: '切换身份', action: 'logout' }
  ]
}

// 权限矩阵：不同角色能做什么
const PERMISSIONS = {
  OWNER: [
    'waybill:view', 'order:create', 'order:cancel', 'pet:manage',
    'track:view', 'env:view', 'alarm:view', 'eta:view', 'sign:ack', 'message:view'
  ],
  DRIVER: [
    'waybill:view', 'task:view', 'task:accept', 'location:report',
    'sign:submit', 'alarm:view', 'alarm:report', 'track:view', 'env:view', 'message:view'
  ],
  CS: [
    'waybill:view', 'alarm:view', 'alarm:handle', 'ticket:view',
    'customer:contact', 'track:view', 'env:view', 'eta:view', 'message:view'
  ],
  ADMIN: [
    'waybill:view', 'alarm:view', 'alarm:handle', 'user:manage',
    'carrier:manage', 'system:config', 'dashboard:view',
    'track:view', 'env:view', 'eta:view', 'message:view'
  ]
}

/* ------------------------- 登录态 ------------------------- */

function getSession() {
  try {
    return wx.getStorageSync(STORAGE_KEY) || null
  } catch (e) {
    return null
  }
}

function setSession(session) {
  try {
    wx.setStorageSync(STORAGE_KEY, session)
  } catch (e) {
    // ignore
  }
}

function clearSession() {
  try {
    wx.removeStorageSync(STORAGE_KEY)
  } catch (e) {
    // ignore
  }
}

function isLogin() {
  const s = getSession()
  return !!(s && s.token)
}

/* 微信 openid（设备级，退出登录不清除，用于员工身份绑定） */
const OPENID_KEY = 'pet_wx_openid'

function setOpenid(id) {
  try {
    wx.setStorageSync(OPENID_KEY, id)
  } catch (e) {
    // ignore
  }
}

function getOpenid() {
  try {
    return wx.getStorageSync(OPENID_KEY) || ''
  } catch (e) {
    return ''
  }
}

function getRole() {
  const s = getSession()
  return s ? s.role : ''
}

function getUser() {
  const s = getSession()
  return s ? s.user : null
}

function getToken() {
  const s = getSession()
  return s ? s.token : ''
}

function getRoleMeta(role) {
  const key = role || getRole()
  for (let i = 0; i < ROLE_LIST.length; i++) {
    if (ROLE_LIST[i].key === key) return ROLE_LIST[i]
  }
  return ROLE_LIST[0]
}

function getTabs(role) {
  return TABS[role || getRole()] || TABS.OWNER
}

/** 中间圆钮的更多功能（未登录时用游客那套） */
function getMore(role) {
  const key = role || getRole()
  return MORE[key] || MORE.GUEST
}

/** 当前角色是否具备某权限 */
function can(perm) {
  const list = PERMISSIONS[getRole()] || []
  return list.indexOf(perm) > -1
}

/** 某角色首页 */
function homeOf(role) {
  return getRoleMeta(role).home
}

/** 是否游客（未登录） */
function isGuest() {
  return !isLogin()
}

/** 跳转登录页；登录页是普通页，登录成功后可返回原页面 */
function toLogin(from) {
  const q = from ? '?from=' + encodeURIComponent(from) : ''
  const url = '/pages/login/login' + q
  wx.navigateTo({
    url,
    fail: function () {
      // 页面栈已满时降级为重启到登录页
      wx.reLaunch({ url })
    }
  })
}

/** 页面守卫：未登录先去登录；角色不符则拦回本角色首页 */
function guard(roles) {
  if (!isLogin()) {
    toLogin()
    return false
  }
  const allow = roles ? [].concat(roles) : []
  if (allow.length && allow.indexOf(getRole()) === -1) {
    wx.showToast({ title: '当前角色无权访问该功能', icon: 'none', duration: 1500 })
    setTimeout(function () {
      wx.reLaunch({ url: homeOf() })
    }, 700)
    return false
  }
  return true
}

/** 退出登录，回到游客态首页（不主动弹登录页） */
function logout() {
  clearSession()
  const app = getApp()
  if (app && app.globalData) {
    app.globalData.userInfo = null
    app.globalData.token = ''
    app.globalData.role = ''
  }
  wx.reLaunch({ url: '/pages/index/index' })
}

module.exports = {
  ROLES,
  ROLE_LIST,
  TABS,
  MORE,
  PERMISSIONS,
  getSession,
  setSession,
  clearSession,
  isLogin,
  isGuest,
  setOpenid,
  getOpenid,
  getRole,
  getUser,
  getToken,
  getRoleMeta,
  getTabs,
  getMore,
  can,
  homeOf,
  toLogin,
  guard,
  logout
}
