// mock/index.js 本地接口路由（与后端 Controller 路径一一对应）
const petMock = require('./pet')
const waybillMock = require('./waybill')
const alarmMock = require('./alarm')
const envMock = require('./env')
const etaMock = require('./eta')
const msgMock = require('./message')
const carrierMock = require('./carrier')
const userMock = require('./user')
const util = require('../utils/util')

const ok = (data) => ({ code: 200, message: 'success', data })

// 列表项精简，避免把 timeline / route 全塞给列表页
function toListItem(w) {
  return {
    id: w.id,
    waybillNo: w.waybillNo,
    status: w.status,
    statusText: w.statusText,
    pet: w.pet,
    from: w.from.city,
    to: w.to.city,
    fromDetail: w.from.detail,
    toDetail: w.to.detail,
    createdAt: w.createdAt,
    estimateTime: w.estimateTime,
    fee: w.fee,
    progress: w.progress,
    distance: w.distance,
    env: w.env
  }
}

const ROLE_NAMES = { OWNER: '客户端', DRIVER: '司机端', CS: '客服端', ADMIN: '管理员端' }
// 新建账号的 id 前缀，和后端 sys_user.id 的观感保持一致
const ROLE_PREFIX = { OWNER: 'U', DRIVER: 'D', CS: 'C', ADMIN: 'A' }

// 在线心跳累计：{userId: {day, seconds, lastAt}}，对应真库的 sys_user.online_seconds
// mock 没有定时任务，就按「两次心跳间隔 ≤5 分钟才计入」在内存里累加，口径与后端一致
const HEARTBEATS = {}

function mockOnlineHours(userId) {
  const hb = HEARTBEATS[userId]
  if (!hb || !hb.seconds) return null
  return Math.round((hb.seconds / 3600) * 10) / 10
}

// 两点间大圆距离（km）。mock 没有后端那套 Haversine 工具，
// 但「途经点累计里程」总得算出来，口径与 RouteService 保持一致。
function haversineKm(a, b) {
  const R = 6371
  const rad = (d) => (d * Math.PI) / 180
  const dLat = rad(b[1] - a[1])
  const dLng = rad(b[0] - a[0])
  const h =
    Math.sin(dLat / 2) * Math.sin(dLat / 2) +
    Math.cos(rad(a[1])) * Math.cos(rad(b[1])) * Math.sin(dLng / 2) * Math.sin(dLng / 2)
  return 2 * R * Math.asin(Math.sqrt(h))
}

// mock 的时间是 'YYYY-MM-DD HH:mm' 字符串，iOS 不认 '-' 连接，换成 '/' 再解析
function toDate(s) {
  if (!s) return null
  const d = new Date(String(s).replace(/-/g, '/'))
  return isNaN(d.getTime()) ? null : d
}

function driverOf(id) {
  if (!id) return null
  return userMock.allUsers.filter((u) => u.id === id)[0] || null
}

/**
 * 派单列表 / 抢单池共用的运单卡片。
 * 字段与后端 AdminService.pendingAssign、CarrierService.toTask 对齐，
 * 免得 mock 和真接口的页面渲染出现两套字段。
 */
function toDispatchItem(w) {
  const created = toDate(w.createdAt)
  const d = driverOf(w.driverId)
  return {
    id: w.id,
    waybillNo: w.waybillNo,
    petName: w.pet ? w.pet.name : '—',
    petBreed: w.pet ? w.pet.breed : '',
    ownerName: w.from ? w.from.contact : '—',
    from: w.from ? w.from.city : '',
    to: w.to ? w.to.city : '',
    distanceKm: Math.round(((w.distance && w.distance.total) || 0) / 1000),
    fee: w.fee,
    expectTime: w.estimateTime,
    driverId: w.driverId || null,
    driverName: d ? d.nickname : null,
    driverPlate: d ? d.plateNo || null : null,
    waitMinutes: created ? Math.max(0, Math.round((Date.now() - created.getTime()) / 60000)) : 0
  }
}

// 派单/抢单后同步司机端任务列表，否则切到司机视角看不到新单，演示时会像“派单没生效”
function syncDriverTask(w, status) {
  const patch = {
    petName: w.pet ? w.pet.name : '',
    petBreed: w.pet ? w.pet.breed : '',
    from: w.from ? w.from.city + w.from.detail : '',
    to: w.to ? w.to.city + w.to.detail : '',
    status: status,
    // 司机视角：到站后是「交付」，交完只剩等客户签字
    statusText:
      status === 'RUNNING' ? '进行中' : status === 'ARRIVED' ? (w.handoverTime ? '已交付 · 待客户签收' : '待交付') : '待接单',
    handoverTime: w.handoverTime || '',
    expectTime: w.estimateTime,
    fee: w.fee,
    distanceKm: Math.round(((w.distance && w.distance.total) || 0) / 1000)
  }
  const t = carrierMock.tasks.filter((x) => x.waybillNo === w.waybillNo)[0]
  if (t) Object.assign(t, patch)
  else {
    carrierMock.tasks.push(
      Object.assign(
        { id: 'CT' + String(carrierMock.tasks.length + 1).padStart(3, '0'), waybillNo: w.waybillNo },
        patch
      )
    )
  }
}

// 账号列表补齐编辑表单要回填的字段（真接口已经返回了，mock 之前只有列表列）
function detailOfUser(u) {
  const acc = userMock.findUserById(u.id) || {}
  return Object.assign({}, u, {
    realName: u.realName || acc.realName || u.nickname,
    workNo: u.workNo !== undefined ? u.workNo : acc.workNo || '',
    dept: u.dept !== undefined ? u.dept : acc.dept || '',
    plateNo: u.plateNo !== undefined ? u.plateNo : acc.plateNo || '',
    memberLevel: u.memberLevel !== undefined ? u.memberLevel : acc.memberLevel || '',
    points: u.points !== undefined ? u.points : acc.points || 0
  })
}

// 把 wx.login 的 code 派生成一个稳定的假 openid，模拟 code2session 结果
function hashStr(s) {
  let h = 5381
  for (let i = 0; i < s.length; i++) h = (h * 33 + s.charCodeAt(i)) % 2147483647
  return h.toString(36)
}

/**
 * 按 openid 生成登录态：
 *   已绑定员工 → 员工角色；未绑定 → 自动注册并返回客户端
 */
function sessionOf(openid) {
  const found = userMock.findByOpenid(openid)
  if (found) {
    userMock.setCurrent(found.role)
    return {
      token: 'mock-token-' + found.role + '-' + Date.now(),
      role: found.role,
      user: found,
      openid: openid,
      bound: found.role !== 'OWNER'
    }
  }
  const owner = userMock.upsertOwner(openid)
  userMock.setCurrent('OWNER')
  return {
    token: 'mock-token-OWNER-' + Date.now(),
    role: 'OWNER',
    user: owner,
    openid: openid,
    bound: false
  }
}

const handlers = {
  /* ---------- 认证 ---------- */

  /**
   * 微信授权登录
   * 真实后端：code → 微信 jscode2session → openid → 查 sys_user.openid
   *   命中且角色为员工 → 返回该角色
   *   未命中 → 自动注册为客户端（role=OWNER）
   */
  'POST /auth/wxlogin': (p) => {
    const code = String(p.code || '').trim()
    if (!code) throw new Error('缺少微信登录凭证 code')
    // 同一个微信的 openid 是稳定的：小程序端若已记住，就沿用，模拟真实 code2session
    const openid = String(p.openid || '').trim() || 'oMock_' + hashStr(code)
    return sessionOf(openid)
  },

  /** 员工首次绑定工作身份：工号 + 后台录入时生成的绑定码 */
  'POST /auth/bind': (p) => {
    const openid = String(p.openid || '').trim()
    if (!openid) throw new Error('登录已过期，请重新微信授权登录')
    const staff = userMock.findStaffByNo(p.workNo)
    if (!staff) throw new Error('工号不存在，请联系管理员确认是否已录入')
    if (staff.bindCode !== String(p.bindCode || '').trim()) {
      throw new Error('绑定码不正确')
    }
    const exist = userMock.findByOpenid(openid)
    if (exist && exist.role !== 'OWNER' && exist.id !== staff.userId) {
      throw new Error('当前微信已绑定为「' + ROLE_NAMES[exist.role] + '」，不能重复绑定')
    }
    userMock.bindOpenid(openid, staff.userId)
    const session = sessionOf(openid)
    session.justBound = true
    return session
  },

  /** 演示用：模拟「另一个已绑定的微信号」，让单个微信也能演示四端 */
  'POST /auth/demo': (p) => {
    const role = String(p.role || 'OWNER')
    const staff = userMock.staffList.filter((s) => s.role === role)[0]
    const openid = 'oDemo_' + role
    if (staff) {
      userMock.bindOpenid(openid, staff.userId)
    } else {
      userMock.upsertOwner(openid)
    }
    return sessionOf(openid)
  },

  /** 账号密码登录（Web 管理端 / 答辩备用） */
  'POST /auth/login': (p) => {
    const account = String(p.account || '').trim()
    const password = String(p.password || '')
    const matched = userMock.accounts.filter((a) => a.account === account)[0]
    if (!matched) throw new Error('账号不存在，请使用下方演示账号')
    if (matched.password !== password) throw new Error('密码错误')
    if (p.role && matched.role !== p.role) {
      throw new Error('该账号属于「' + ROLE_NAMES[matched.role] + '」，与所选入口不一致')
    }
    userMock.setCurrent(matched.role)
    return {
      token: 'mock-token-' + matched.role + '-' + Date.now(),
      role: matched.role,
      user: matched,
      bound: true,
      openid: 'oPwd_' + matched.id
    }
  },

  'POST /auth/logout': () => ({ ok: true }),

  /** 后台录入的员工列表（管理员端可见，用于说明绑定关系） */
  'GET /admin/staff': () =>
    userMock.staffList.map((s) => {
      const u = userMock.findUserById(s.userId) || {}
      const bound = Object.keys(userMock.wxBindings).some(
        (k) => userMock.wxBindings[k] === s.userId
      )
      return {
        // id 是编辑弹层定位这条档案的主键（真库对应 sys_staff.id）
        id: s.id || s.userId,
        workNo: s.workNo,
        name: s.name,
        role: s.role,
        roleName: ROLE_NAMES[s.role],
        dept: s.dept,
        phone: u.phone || '--',
        // 未绑定时前端要显示绑定码，管理员好照着念给员工
        bindCode: s.bindCode,
        remark: s.remark || '',
        bound: bound,
        wxName: bound ? '已绑定微信' : '未绑定'
      }
    }),

  /** 录入员工档案：返回绑定码，管理员据此告知员工完成首次认领 */
  'POST /admin/staff': (p) => {
    const workNo = String(p.workNo || '').trim().toUpperCase()
    if (!workNo) throw new Error('请填写工号')
    if (userMock.findStaffByNo(workNo)) throw new Error('工号已存在：' + workNo)
    const roleCode = String(p.roleCode || 'DRIVER')
    const name = String(p.realName || '').trim()
    if (!name) throw new Error('请填写员工姓名')
    const bindCode = String(p.bindCode || '').trim() ||
      String(Math.floor(100000 + Math.random() * 900000))
    const userId = (ROLE_PREFIX[roleCode] || 'U') + Date.now().toString().slice(-5)
    // 先建一条「待认领」的员工账号，等员工微信首次授权绑定后再补齐 openid
    userMock.allUsers.push({
      id: userId,
      account: '',
      nickname: name,
      role: roleCode,
      roleName: ROLE_NAMES[roleCode] || roleCode,
      phone: '--',
      status: 'ACTIVE',
      lastLogin: '--',
      createdAt: util.formatTime(new Date(), 'YYYY-MM-DD'),
      realName: name,
      workNo: workNo,
      dept: p.dept || '',
      plateNo: '',
      memberLevel: '',
      points: 0
    })
    userMock.staffList.push({
      id: userId,
      workNo: workNo,
      bindCode: bindCode,
      userId: userId,
      role: roleCode,
      name: name,
      dept: p.dept || '',
      remark: p.remark || ''
    })
    return { created: true, workNo: workNo, bindCode: bindCode, userId: userId }
  },

  /** 修改员工档案：工号是业务主键，改号视为新建，这里只改其余字段 */
  'PUT /admin/staff': (p) => {
    const s =
      userMock.staffList.filter((x) => x.id === p.id)[0] ||
      userMock.findStaffByNo(p.workNo)
    if (!s) throw new Error('员工档案不存在')
    if (p.realName) s.name = p.realName
    if (p.roleCode) s.role = p.roleCode
    if (p.dept !== undefined) s.dept = p.dept
    if (p.remark !== undefined) s.remark = p.remark
    if (p.bindCode) s.bindCode = String(p.bindCode)
    return { created: false, workNo: s.workNo, bindCode: s.bindCode }
  },

  /* ---------- 司机端工作台 ---------- */
  'GET /driver/home': () => {
    const tasks = carrierMock.tasks
    const pending = tasks.filter((t) => t.status === 'PENDING')
    const running = tasks.filter((t) => t.status === 'RUNNING')
    const alarms = alarmMock.alarms.filter((a) => {
      if (a.handled) return false
      const w = waybillMock.waybills.filter((x) => x.waybillNo === a.waybillNo)[0]
      // 数据隔离口径：只看挂在自己名下的运单
      return !!w && w.driverId === userMock.getCurrent().id
    })
    return {
      user: userMock.getCurrent(),
      todayStats: carrierMock.todayStats,
      pending,
      running,
      alarms,
      mileage: 412.6,
      // 有心跳就用真实累计值，还没心跳过就沿用演示值
      onlineHours: mockOnlineHours(userMock.getCurrent().id) || 6.5,
      onTimeRate: 98.2
    }
  },

  /* ---------- 客服端工单台 ---------- */
  'GET /cs/home': () => {
    const all = alarmMock.alarms.slice()
    const pending = all.filter((a) => !a.handled)
    const handled = all.filter((a) => a.handled)
    const rank = { CRITICAL: 0, WARNING: 1, INFO: 2 }
    pending.sort((a, b) => (rank[a.level] || 9) - (rank[b.level] || 9))
    return {
      user: userMock.getCurrent(),
      stats: {
        pending: pending.length,
        critical: pending.filter((a) => a.level === 'CRITICAL').length,
        todayDone: 12,
        avgResp: 6.8,
        satisfaction: 97.4
      },
      tickets: pending,
      recentHandled: handled.slice(0, 3)
    }
  },

  /* ---------- 管理员数据看板 ---------- */
  'GET /admin/dashboard': () => {
    const ws = waybillMock.waybills
    const inTransit = ws.filter((w) => w.status === 'IN_TRANSIT').length
    const delivered = ws.filter((w) => w.status === 'DELIVERED').length
    return {
      user: userMock.getCurrent(),
      stats: {
        totalWaybill: 3592,
        inTransit,
        pendingPickup: ws.filter((w) => w.status === 'PENDING_PICKUP').length,
        delivered,
        unhandledAlarm: alarmMock.alarms.filter((a) => !a.handled).length,
        userCount: userMock.allUsers.length,
        carrierCount: 18,
        onTimeRate: 96.4
      },
      trend: [
        { label: '10-20', value: 48 },
        { label: '10-21', value: 62 },
        { label: '10-22', value: 55 },
        { label: '10-23', value: 71 },
        { label: '10-24', value: 66 },
        { label: '10-25', value: 82 },
        { label: '10-26', value: 74 }
      ],
      carrierRank: [
        { name: '顺丰宠运', orders: 1286, rate: 99.1 },
        { name: '京宠速达', orders: 942, rate: 97.8 },
        { name: '安安宠物运输', orders: 736, rate: 96.2 },
        { name: '宠爱出行', orders: 508, rate: 94.5 }
      ],
      roleDist: [
        { name: '客户端', count: 1182, color: '#2BA471' },
        { name: '司机端', count: 64, color: '#3370FF' },
        { name: '客服端', count: 12, color: '#FF8800' },
        { name: '管理员端', count: 4, color: '#8B7CF6' }
      ],
      systemStatus: [
        { name: 'API 服务', ok: true, desc: '响应 42ms' },
        { name: 'MySQL 主库', ok: true, desc: '连接 38/100' },
        { name: 'Redis 缓存', ok: true, desc: '命中率 96.8%' },
        { name: '定位上报链路', ok: true, desc: '延迟 1.2s' }
      ]
    }
  },

  /* ---------- 管理员账号管理 ---------- */
  'GET /admin/users': (p) => {
    let list = userMock.allUsers.slice()
    if (p.role && p.role !== 'ALL') list = list.filter((u) => u.role === p.role)
    const kw = (p.keyword || '').trim()
    if (kw) {
      list = list.filter(
        (u) => u.nickname.indexOf(kw) > -1 || u.account.indexOf(kw) > -1 || u.phone.indexOf(kw) > -1
      )
    }
    const counts = { ALL: userMock.allUsers.length }
    userMock.allUsers.forEach((u) => {
      counts[u.role] = (counts[u.role] || 0) + 1
    })
    return { list: list.map(detailOfUser), total: list.length, counts }
  },

  'POST /admin/user/toggle': (p) => {
    const u = userMock.allUsers.filter((x) => x.id === p.id)[0]
    if (!u) throw new Error('账号不存在')
    if (u.account === 'admin') throw new Error('超级管理员账号不可停用')
    u.status = u.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE'
    return { id: u.id, status: u.status }
  },

  /** 新增账号：司机/客服/管理员必须给登录名和初始密码，客户端可只靠微信登录 */
  'POST /admin/user': (p) => {
    const roleCode = String(p.roleCode || 'OWNER')
    const nickname = String(p.nickname || '').trim()
    if (!nickname) throw new Error('请填写昵称')
    const account = String(p.account || '').trim()
    if (roleCode !== 'OWNER' && !account) throw new Error('请填写登录名')
    if (account && userMock.allUsers.filter((u) => u.account === account)[0]) {
      throw new Error('登录名已被占用')
    }
    if (roleCode !== 'OWNER' && String(p.password || '').length < 6) {
      throw new Error('初始密码至少 6 位')
    }
    const id = (ROLE_PREFIX[roleCode] || 'U') + Date.now().toString().slice(-5)
    userMock.allUsers.push({
      id: id,
      account: account,
      nickname: nickname,
      role: roleCode,
      roleName: ROLE_NAMES[roleCode] || roleCode,
      phone: p.phone || '--',
      status: p.status || 'ACTIVE',
      lastLogin: '--',
      createdAt: util.formatTime(new Date(), 'YYYY-MM-DD'),
      realName: p.realName || nickname,
      workNo: p.workNo || '',
      dept: p.dept || '',
      plateNo: p.plateNo || '',
      memberLevel: roleCode === 'OWNER' ? p.memberLevel || '' : '',
      points: 0
    })
    return { id: id, created: true, account: account }
  },

  /**
   * 修改账号。手机号语义跟后端一致：不传 = 不修改，传空串 = 清空。
   * 前端表单在手机号留空时干脆不发这个字段，所以这里用 hasOwnProperty 判断。
   */
  'PUT /admin/user': (p) => {
    const u = userMock.allUsers.filter((x) => x.id === p.id)[0]
    if (!u) throw new Error('账号不存在')
    if (p.account && userMock.allUsers.filter((x) => x.account === p.account && x.id !== u.id)[0]) {
      throw new Error('登录名已被占用')
    }
    const map = {
      roleCode: 'role',
      account: 'account',
      nickname: 'nickname',
      realName: 'realName',
      status: 'status',
      workNo: 'workNo',
      dept: 'dept',
      plateNo: 'plateNo',
      memberLevel: 'memberLevel'
    }
    Object.keys(map).forEach((k) => {
      if (p[k] !== undefined) u[map[k]] = p[k]
    })
    if (p.roleCode) u.roleName = ROLE_NAMES[p.roleCode] || p.roleCode
    if (Object.prototype.hasOwnProperty.call(p, 'phone')) u.phone = p.phone || '--'
    // 同步四个演示主账号，个人中心/工作台读的是那份数据
    const acc = userMock.findUserById(u.id)
    if (acc) {
      if (p.nickname) acc.nickname = p.nickname
      if (p.realName !== undefined) acc.realName = p.realName
      if (p.roleCode) {
        acc.role = p.roleCode
        acc.roleName = ROLE_NAMES[p.roleCode] || p.roleCode
      }
      if (p.dept !== undefined) acc.dept = p.dept
      if (p.plateNo !== undefined) acc.plateNo = p.plateNo
    }
    return { id: u.id, created: false }
  },

  /* ---------- 管理员派单中心 ---------- */

  /** 待派单（没有司机）/ 已派单（等司机接单），只覆盖待揽收状态 */
  'GET /admin/waybill/pending': (p) => {
    const assigned = String(p.scope || '').toUpperCase() === 'ASSIGNED'
    return waybillMock.waybills
      .filter((w) => w.status === 'PENDING_PICKUP' && (assigned ? !!w.driverId : !w.driverId))
      .map(toDispatchItem)
  },

  /** 派单用的司机下拉：只列在岗司机，并带上在途/待接单数，避免派给已满载的人 */
  'GET /admin/drivers': () =>
    userMock.allUsers
      .filter((u) => u.role === 'DRIVER' && u.status !== 'DISABLED')
      .map((u) => {
        const acc = userMock.findUserById(u.id) || {}
        const mine = waybillMock.waybills.filter((w) => w.driverId === u.id)
        const workNo = acc.workNo || u.workNo || ''
        const plateNo = acc.plateNo || u.plateNo || ''
        const running = mine.filter(
          (w) => w.status === 'IN_TRANSIT' || w.status === 'ARRIVED'
        ).length
        const pending = mine.filter((w) => w.status === 'PENDING_PICKUP').length
        return {
          id: u.id,
          name: u.nickname,
          workNo: workNo,
          plateNo: plateNo,
          dept: acc.dept || u.dept || '',
          running: running,
          pending: pending,
          label:
            u.nickname +
            (workNo ? ' · ' + workNo : '') +
            (plateNo ? ' · ' + plateNo : ''),
          busy: running > 0
        }
      }),

  /** 派单 / 改派 / 收回三合一：driverId 传 null 即收回，运单退回公共抢单池 */
  'POST /admin/waybill/assign': (p) => {
    const w = waybillMock.waybills.filter((x) => x.id === p.waybillId)[0] ||
      waybillMock.waybills.filter((x) => x.waybillNo === p.waybillId)[0]
    if (!w) throw new Error('运单不存在')
    if (w.status !== 'PENDING_PICKUP') throw new Error('只有待揽收的运单可以派单')
    const prev = w.driverId || null
    const driverId = p.driverId || null
    if (!driverId) {
      w.driverId = null
      w.vehicle = { plateNo: '待分配', driver: '待分配', phone: '', model: '--', tempControl: '--' }
      w.timeline[1] = {
        title: '等待承运方接单',
        time: '',
        desc: '已收回派单，运单进入公共抢单池',
        done: false,
        active: true
      }
      return { waybillId: w.id, driverId: null, action: 'RECALL' }
    }
    const d = driverOf(driverId)
    if (!d) throw new Error('司机不存在或已停用')
    const acc = userMock.findUserById(driverId) || {}
    w.driverId = driverId
    w.vehicle = {
      plateNo: acc.plateNo || d.plateNo || '待分配',
      driver: d.nickname,
      phone: d.phone || '',
      model: (w.vehicle && w.vehicle.model) || '--',
      tempControl: (w.vehicle && w.vehicle.tempControl) || '--'
    }
    w.timeline[1] = {
      title: prev ? '改派司机' : '已指派司机',
      time: util.formatTime(new Date(), 'YYYY-MM-DD HH:mm'),
      desc: d.nickname + (w.vehicle.plateNo ? ' · ' + w.vehicle.plateNo : ''),
      done: true,
      active: true
    }
    syncDriverTask(w, 'PENDING')
    return { waybillId: w.id, driverId: driverId, action: prev ? 'REASSIGN' : 'ASSIGN' }
  },

  /* ---------- 司机端抢单池 ---------- */

  /** 公共抢单池：所有还没派司机的待揽收运单 */
  'GET /carrier/pool': () => {
    const list = waybillMock.waybills
      .filter((w) => w.status === 'PENDING_PICKUP' && !w.driverId)
      .map(toDispatchItem)
    const me = userMock.getCurrent()
    const myRunning = waybillMock.waybills.filter(
      (w) => w.driverId === me.id && (w.status === 'IN_TRANSIT' || w.status === 'ARRIVED')
    ).length
    return { list: list, count: list.length, myRunning: myRunning }
  },

  /** 抢单：把无主运单认领到自己名下，状态仍是待接单，确认出发再点接单 */
  'POST /carrier/grab': (p) => {
    const w = waybillMock.waybills.filter((x) => x.waybillNo === p.waybillNo)[0]
    if (!w) throw new Error('运单不存在')
    if (w.status !== 'PENDING_PICKUP') throw new Error('该运单已不可认领')
    if (w.driverId) throw new Error('这单已经派给其他司机了')
    const me = userMock.getCurrent()
    if (me.role !== 'DRIVER') throw new Error('只有司机可以抢单')
    w.driverId = me.id
    w.vehicle = {
      plateNo: me.plateNo || '待分配',
      driver: me.nickname,
      phone: me.phone || '',
      model: (w.vehicle && w.vehicle.model) || '--',
      tempControl: (w.vehicle && w.vehicle.tempControl) || '--'
    }
    if (w.timeline[1]) {
      w.timeline[1] = {
        title: '司机认领',
        time: util.formatTime(new Date(), 'YYYY-MM-DD HH:mm'),
        desc: me.nickname + ' 在抢单池自取任务',
        done: true,
        active: true
      }
    }
    syncDriverTask(w, 'PENDING')
    return { waybillNo: w.waybillNo, status: 'PENDING', statusText: '待接单' }
  },

  /* 首页概览 */
  'GET /home/overview': () => {
    const running = waybillMock.waybills.filter((w) => w.status === 'IN_TRANSIT').map(toListItem)
    const pending = alarmMock.alarms.filter((a) => !a.handled)
    return {
      inTransit: running,
      stats: {
        total: waybillMock.waybills.length,
        inTransit: running.length,
        pendingPickup: waybillMock.waybills.filter((w) => w.status === 'PENDING_PICKUP').length,
        delivered: waybillMock.waybills.filter((w) => w.status === 'DELIVERED').length,
        unhandledAlarm: pending.length,
        unreadMessage: msgMock.messages.filter((m) => !m.read).length
      },
      latestAlarm: pending[0] || null
    }
  },

  /* 运单列表 */
  'GET /waybill/list': (p) => {
    const status = p.status || 'ALL'
    const kw = (p.keyword || '').trim()
    let list = waybillMock.waybills.slice()
    // 数据隔离：司机端只能看到挂在自己名下的运单（派单/抢单后自动包含）
    if (userMock.getCurrent().role === 'DRIVER') {
      const meId = userMock.getCurrent().id
      list = list.filter((w) => w.driverId === meId)
    }
    if (status !== 'ALL') list = list.filter((w) => w.status === status)
    if (kw) {
      list = list.filter(
        (w) => w.waybillNo.indexOf(kw) > -1 || w.pet.name.indexOf(kw) > -1 || w.to.city.indexOf(kw) > -1
      )
    }
    const page = Number(p.page || 1)
    const size = Number(p.pageSize || 10)
    const start = (page - 1) * size
    const rows = list.slice(start, start + size).map(toListItem)
    return { list: rows, total: list.length, page, hasMore: start + size < list.length }
  },

  /* 规划路径：地图页画「车该走哪」的基线，与 detail 里的实际轨迹对照。
     之前这个分支漏了，ENV=mock 时轨迹页一进来就是「mock 接口未定义：GET /waybill/route」。 */
  'GET /waybill/route': (p) => {
    const w = waybillMock.waybills.find((x) => x.id === p.id || x.waybillNo === p.id)
    if (!w) throw new Error('运单不存在')
    const coords = w.route || []
    let cum = 0
    const points = coords.map((c, i) => {
      const leg = i === 0 ? 0 : haversineKm(coords[i - 1], c)
      cum += leg
      return {
        seq: i + 1,
        // 后端给的是「起点 → 途经城市 → 终点」，mock 只有一串坐标，
        // 首尾用真实城市名，中间按序号标，够途经点列表显示
        name:
          i === 0
            ? (w.from && w.from.city) || '起点'
            : i === coords.length - 1
              ? (w.to && w.to.city) || '终点'
              : '途经点 ' + i,
        lng: c[0],
        lat: c[1],
        legKm: Math.round(leg * 100) / 100,
        cumulativeKm: Math.round(cum * 100) / 100,
        plannedAt: w.createdAt
      }
    })
    return {
      waybillId: w.id,
      waybillNo: w.waybillNo,
      totalKm: Math.round(cum * 100) / 100,
      points
    }
  },

  /* 运单详情 */
  'GET /waybill/detail': (p) => {
    const w = waybillMock.waybills.find((x) => x.id === p.id || x.waybillNo === p.id)
    if (!w) throw new Error('运单不存在')
    // 与后端一致：谁能做什么由服务端算好，前端不再按状态猜（否则司机端也会显示「签收」）
    const role = userMock.getCurrent().role
    const active = w.status === 'IN_TRANSIT' || w.status === 'ARRIVED'
    return Object.assign({}, w, {
      canSign: active && role === 'OWNER',
      canHandover: w.status === 'ARRIVED' && role === 'DRIVER' && !w.handoverTime
    })
  },

  /* 创建运单 */
  'POST /waybill/create': (p) => {
    const pet = petMock.pets.find((x) => x.id === p.petId) || petMock.pets[0]
    const nowStr = util.formatTime(new Date(), 'YYYY-MM-DD HH:mm')
    const w = {
      id: 'W' + (1000 + waybillMock.waybills.length + 1),
      waybillNo: p.waybillNo || util.genWaybillNo(),
      status: 'PENDING_PICKUP',
      statusText: '待揽收',
      petId: pet.id,
      pet: { name: pet.name, breed: pet.breed, species: pet.species, weight: pet.weight, color: pet.color },
      from: p.from,
      to: p.to,
      createdAt: nowStr,
      pickupTime: '',
      estimateTime: p.estimateTime || '',
      deliveredTime: '',
      vehicle: { plateNo: '待分配', driver: '待分配', phone: '', model: '--', tempControl: '--' },
      services: p.services || [],
      fee: Number(p.fee || 0),
      distance: { total: p.distanceTotal || 0, done: 0, remain: p.distanceTotal || 0 },
      speed: 0,
      progress: 0,
      route: [],
      currentIndex: 0,
      env: { temp: 0, humidity: 0, shock: 0, oxygen: 0 },
      timeline: [
        { title: '提交订单', time: nowStr, desc: '已支付 ¥' + util.formatMoney(p.fee || 0), done: true },
        { title: '等待承运方接单', time: '', desc: '预计 30 分钟内分配车辆', done: false, active: true }
      ]
    }
    waybillMock.waybills.unshift(w)
    return { id: w.id, waybillNo: w.waybillNo }
  },

  /* 取消运单 */
  'POST /waybill/cancel': (p) => {
    const w = waybillMock.waybills.find((x) => x.id === p.id)
    if (!w) throw new Error('运单不存在')
    if (w.status !== 'PENDING_PICKUP') throw new Error('当前状态不可取消')
    w.status = 'CANCELLED'
    w.statusText = '已取消'
    return { id: w.id }
  },

  /* 环境序列 */
  'GET /env/series': (p) => {
    const w = waybillMock.waybills.find((x) => x.waybillNo === p.waybillNo || x.id === p.waybillNo)
    const base = w && w.env.temp > 26 ? 'hot' : 'normal'
    const series = envMock.buildSeries(p.waybillNo || (w && w.waybillNo), base)
    return series
  },

  /* 告警列表 */
  'GET /alarm/list': (p) => {
    let list = alarmMock.alarms.slice()
    // 司机端只看自己承运运单产生的告警；客服与管理员看全量
    if (userMock.getCurrent().role === 'DRIVER') {
      const meId = userMock.getCurrent().id
      list = list.filter((a) => {
        const w = waybillMock.waybills.filter((x) => x.waybillNo === a.waybillNo)[0]
        return !!w && w.driverId === meId
      })
    }
    if (p.level && p.level !== 'ALL') list = list.filter((a) => a.level === p.level)
    if (p.waybillNo) list = list.filter((a) => a.waybillNo === p.waybillNo)
    if (p.onlyUnhandled) list = list.filter((a) => !a.handled)
    // 未处理优先，其次按时间倒序
    list.sort((a, b) => {
      if (a.handled !== b.handled) return a.handled ? 1 : -1
      return new Date(b.time).getTime() - new Date(a.time).getTime()
    })
    return { list, total: list.length, unhandled: list.filter((a) => !a.handled).length }
  },

  /* 告警详情 */
  'GET /alarm/detail': (p) => {
    const a = alarmMock.alarms.find((x) => x.id === p.id)
    if (!a) throw new Error('告警不存在')
    return a
  },

  /* 处理告警 */
  'POST /alarm/handle': (p) => {
    const a = alarmMock.alarms.find((x) => x.id === p.id)
    if (!a) throw new Error('告警不存在')
    const me = userMock.getCurrent()
    a.handled = true
    a.handler = p.handler || me.nickname + '（' + me.roleName + '）'
    a.handleNote = p.note || ''
    a.handleTime = util.formatTime(new Date(), 'YYYY-MM-DD HH:mm')
    return { id: a.id, handled: true }
  },

  /* 宠物档案 */
  'GET /pet/list': () => ({ list: petMock.pets }),
  'GET /pet/detail': (p) => {
    const pet = petMock.pets.find((x) => x.id === p.id)
    if (!pet) throw new Error('宠物档案不存在')
    return pet
  },
  'POST /pet/save': (p) => {
    if (p.id) {
      const idx = petMock.pets.findIndex((x) => x.id === p.id)
      if (idx > -1) petMock.pets[idx] = Object.assign({}, petMock.pets[idx], p)
      return { id: p.id }
    }
    const id = 'PET' + String(petMock.pets.length + 1).padStart(3, '0')
    petMock.pets.push(
      Object.assign(
        {
          id,
          color: '#E7F5EF',
          avatar: '',
          vaccinated: false,
          gender: '公',
          ageMonth: 12,
          weight: 3,
          habit: ''
        },
        p,
        { id }
      )
    )
    return { id }
  },
  'POST /pet/delete': (p) => {
    const idx = petMock.pets.findIndex((x) => x.id === p.id)
    if (idx === -1) throw new Error('宠物档案不存在')
    const used = waybillMock.waybills.some((w) => w.petId === p.id && w.status === 'IN_TRANSIT')
    if (used) throw new Error('该宠物有进行中的运单，无法删除')
    petMock.pets.splice(idx, 1)
    return { id: p.id }
  },

  /* ETA 三模型对比 */
  'GET /eta/compare': (p) => {
    const no = p.waybillNo || 'PT202610260001'
    if (etaMock.byWaybill[no]) return etaMock.byWaybill[no]
    // 未预置的运单，按固定比例兜底生成，保证页面不空白
    const base = etaMock.byWaybill['PT202610260001']
    return Object.assign({}, base, { waybillNo: no, isFallback: true })
  },

  /* 消息 */
  'GET /message/list': (p) => {
    let list = msgMock.messages.slice()
    if (p.type && p.type !== 'ALL') list = list.filter((m) => m.type === p.type)
    return { list, unread: msgMock.messages.filter((m) => !m.read).length }
  },
  'POST /message/read': (p) => {
    const m = msgMock.messages.find((x) => x.id === p.id)
    if (m) m.read = true
    if (p.all) msgMock.messages.forEach((x) => (x.read = true))
    return { unread: msgMock.messages.filter((x) => !x.read).length }
  },
  // 订阅台账：前端订阅成功后上报，服务端据此决定还能推几条、超额度时降级站内信
  'GET /message/subscribe': (p) => {
    return { list: msgMock.listSubscriptions(p.userId) }
  },
  'POST /message/subscribe': (p) => {
    const count = Number(p.count || 1)
    const row = msgMock.upsertSubscription(
      p.userId,
      p.tmplKey || 'alarm',
      p.tmplId || '',
      count
    )
    return { tmplKey: row.tmplKey, quota: row.quota, total: row.total, updatedAt: row.updatedAt }
  },

  /* 承运端 */
  'GET /carrier/tasks': (p) => {
    let list = carrierMock.tasks.slice()
    if (p.status && p.status !== 'ALL') list = list.filter((t) => t.status === p.status)
    return { list, todayStats: carrierMock.todayStats }
  },
  'POST /carrier/pickup': (p) => {
    const t = carrierMock.tasks.find((x) => x.waybillNo === p.waybillNo)
    if (t) {
      t.status = 'RUNNING'
      t.statusText = '进行中'
    }
    // 只改任务不够：运单状态不跟着走，抢单池还会把这单列出来
    const w = waybillMock.waybills.filter((x) => x.waybillNo === p.waybillNo)[0]
    if (w && w.status === 'PENDING_PICKUP') {
      w.status = 'IN_TRANSIT'
      w.statusText = '运输中'
      w.pickupTime = util.formatTime(new Date(), 'YYYY-MM-DD HH:mm')
      if (w.timeline && w.timeline[2]) {
        w.timeline[2] = Object.assign({}, w.timeline[2], {
          time: w.pickupTime,
          desc: (w.from ? w.from.city : '') + '站点揽收完成',
          done: true
        })
      }
      if (w.timeline && w.timeline[3]) {
        w.timeline[3] = Object.assign({}, w.timeline[3], {
          time: w.pickupTime,
          desc: '司机已出发',
          done: true,
          active: true
        })
      }
    }
    return { waybillNo: p.waybillNo, accepted: true }
  },
  // 司机上报实时位置：写入任务，供工作台显示「刚刚上报」
  'POST /carrier/location': (p) => {
    const t = carrierMock.tasks.find((x) => x.waybillNo === p.waybillNo)
    const at = util.formatTime(new Date(), 'HH:mm:ss')
    // 模拟坐标只在本地留一条「已降级」记录，不写进轨迹点，
    // 与服务端「MOCK 不计里程、不参与算法」的口径保持一致
    const mock = String(p.source || '').toUpperCase() === 'MOCK'
    if (t && !mock) {
      t.lastReport = at
      t.location = { latitude: p.latitude, longitude: p.longitude }
    }
    return {
      waybillNo: p.waybillNo,
      reportedAt: at,
      source: mock ? 'MOCK' : 'REPORT',
      degraded: mock,
      notice: mock ? '定位不可用，本次为模拟坐标：仅留痕，不计里程' : ''
    }
  },

  /** 在线心跳：前台每 60 秒一次，只累计 ≤5 分钟的间隔，跨天归零 */
  'POST /carrier/heartbeat': () => {
    const me = userMock.getCurrent()
    const now = Date.now()
    const day = new Date().toISOString().slice(0, 10)
    const rec = HEARTBEATS[me.id] || { day: day, seconds: 0, lastAt: 0 }
    if (rec.day !== day) {
      rec.seconds = 0
      rec.day = day
      rec.lastAt = 0
    }
    if (rec.lastAt && now - rec.lastAt <= 300000) {
      rec.seconds += Math.round((now - rec.lastAt) / 1000)
    }
    rec.lastAt = now
    HEARTBEATS[me.id] = rec
    return {
      onlineSeconds: rec.seconds,
      onlineMinutes: Math.floor(rec.seconds / 60),
      onlineHours: Math.round((rec.seconds / 3600) * 10) / 10,
      heartbeatAt: util.formatTime(new Date(), 'YYYY-MM-DD HH:mm:ss')
    }
  },

  /* 到站交付：司机确认送到，不等于签收 */
  'POST /carrier/handover': (p) => {
    const nowStr = util.formatTime(new Date(), 'YYYY-MM-DD HH:mm')
    const w = waybillMock.waybills.find((x) => x.waybillNo === p.waybillNo)
    if (!w) throw new Error('运单不存在')
    if (w.status === 'DELIVERED') throw new Error('该运单已完成签收，无需再交付')
    if (w.status !== 'ARRIVED') throw new Error('运单当前未到站，到站后才能确认交付')
    if (w.handoverTime) throw new Error('已确认交付，等待客户签收，请勿重复提交')
    w.handoverTime = nowStr
    const t = carrierMock.tasks.find((x) => x.waybillNo === p.waybillNo)
    if (t) {
      t.handoverTime = nowStr
      t.statusText = '已交付 · 待客户签收'
    }
    if (w.timeline) {
      w.timeline.push({ title: '司机已到站交付', time: nowStr, desc: '等待客户签收', done: true })
    }
    return { waybillNo: w.waybillNo, handoverTime: nowStr, handedOver: true }
  },

  /* 签收 */
  'POST /sign/submit': (p) => {
    // 签收只有一个主体：客户本人。司机走 /carrier/handover「确认到站交付」
    const role = userMock.getCurrent().role
    if (role === 'DRIVER') throw new Error('司机负责「确认到站交付」，签收由客户本人完成')
    if (role !== 'OWNER') throw new Error('签收须由客户本人操作')
    const w = waybillMock.waybills.find((x) => x.id === p.waybillId || x.waybillNo === p.waybillNo)
    if (w) {
      w.status = 'DELIVERED'
      w.statusText = '已完成'
      w.progress = 100
      w.deliveredTime = util.formatTime(new Date(), 'YYYY-MM-DD HH:mm')
      w.distance.done = w.distance.total
      w.distance.remain = 0
      w.timeline.push({
        title: '已签收',
        time: w.deliveredTime,
        desc: '签收人 ' + (p.signName || '收件人'),
        done: true
      })
    }
    return {
      receiptNo: 'RC' + Date.now().toString().slice(-8),
      signTime: util.formatTime(new Date(), 'YYYY-MM-DD HH:mm:ss')
    }
  },

  /* 用户 */
  'GET /user/profile': () => userMock.getCurrent()
}

/**
 * mock 分发入口
 * @param {String} url  接口路径，如 /waybill/list
 * @param {String} method GET / POST
 * @param {Object} data 请求参数
 */
function dispatch(url, method, data) {
  const key = String(method || 'GET').toUpperCase() + ' ' + url
  const handler = handlers[key]
  return new Promise((resolve, reject) => {
    // 模拟 150-250ms 网络延迟，便于验证 loading 态
    setTimeout(() => {
      if (!handler) {
        reject({ code: 404, message: 'mock 接口未定义：' + key })
        return
      }
      try {
        resolve(ok(handler(data || {})))
      } catch (e) {
        reject({ code: 500, message: e.message || 'mock 处理异常' })
      }
    }, 180)
  })
}

module.exports = { dispatch, handlers }
