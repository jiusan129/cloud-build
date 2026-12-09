// mock/user.js 四个角色的账号数据（对应后端 sys_user 表 + sys_role 表）

// 四个主演示账号：可登录，各自拥有独立的数据视角
const accounts = [
  {
    id: 'U1001',
    role: 'OWNER',
    roleName: '客户端',
    account: 'owner',
    password: '123456',
    nickname: '林小满',
    realName: '林满',
    phone: '138****6688',
    avatar: '',
    idCard: '1101**********0021',
    memberLevel: '黄金会员',
    points: 1280,
    workNo: '',
    dept: '',
    plateNo: '',
    title: '宠物主',
    rating: 0,
    defaultAddress: {
      contact: '林小满',
      phone: '138****6688',
      city: '北京市',
      detail: '朝阳区望京 SOHO T1 座 1802'
    },
    stats: { totalWaybill: 12, inTransit: 2, alarmCount: 3 },
    statLabels: [
      { key: 'totalWaybill', label: '累计运单' },
      { key: 'inTransit', label: '运输中' },
      { key: 'alarmCount', label: '待处理告警' }
    ]
  },
  {
    id: 'D2001',
    role: 'DRIVER',
    roleName: '司机端',
    account: 'driver',
    password: '123456',
    nickname: '王强',
    realName: '王强',
    phone: '139****2233',
    avatar: '',
    memberLevel: '',
    points: 0,
    workNo: 'DRV-0231',
    dept: '京冀干线运输组',
    plateNo: '京A·8F236',
    title: '高级司机 · 5 年经验',
    rating: 4.9,
    idCard: '1101**********3312',
    defaultAddress: { contact: '王强', phone: '139****2233', city: '北京市', detail: '顺义区物流园 B 区' },
    stats: { totalTask: 1286, running: 1, todayDone: 3 },
    statLabels: [
      { key: 'totalTask', label: '累计任务' },
      { key: 'running', label: '进行中' },
      { key: 'todayDone', label: '今日完成' }
    ]
  },
  {
    id: 'C3001',
    role: 'CS',
    roleName: '客服端',
    account: 'cs',
    password: '123456',
    nickname: '陈静',
    realName: '陈静',
    phone: '137****5566',
    avatar: '',
    memberLevel: '',
    points: 0,
    workNo: 'CS-008',
    dept: '客户服务中心 · 二线',
    plateNo: '',
    title: '客服专员',
    rating: 0,
    idCard: '1101**********5521',
    defaultAddress: { contact: '陈静', phone: '137****5566', city: '北京市', detail: '海淀区中关村南大街 6 号' },
    stats: { totalTicket: 86, pending: 5, todayDone: 12 },
    statLabels: [
      { key: 'totalTicket', label: '累计工单' },
      { key: 'pending', label: '待处理' },
      { key: 'todayDone', label: '今日已办' }
    ]
  },
  {
    id: 'A9001',
    role: 'ADMIN',
    roleName: '管理员端',
    account: 'admin',
    password: '123456',
    nickname: '系统管理员',
    realName: '赵明',
    phone: '136****0001',
    avatar: '',
    memberLevel: '',
    points: 0,
    workNo: 'ADM-001',
    dept: '平台运营中心',
    plateNo: '',
    title: '超级管理员',
    rating: 0,
    idCard: '1101**********0011',
    defaultAddress: { contact: '赵明', phone: '136****0001', city: '北京市', detail: '朝阳区望京科技园 A 座' },
    stats: { totalUser: 1268, totalWaybill: 3592, totalCarrier: 18 },
    statLabels: [
      { key: 'totalUser', label: '系统用户' },
      { key: 'totalWaybill', label: '累计运单' },
      { key: 'totalCarrier', label: '承运商' }
    ]
  }
]

// 账号管理页用的全量账号列表（管理员视角）
const allUsers = [
  { id: 'U1001', account: 'owner', nickname: '林小满', role: 'OWNER', roleName: '客户端', phone: '138****6688', status: 'ACTIVE', lastLogin: '2026-10-26 09:12', createdAt: '2026-03-08' },
  { id: 'U1002', account: 'linxy', nickname: '林小雨', role: 'OWNER', roleName: '客户端', phone: '135****7788', status: 'ACTIVE', lastLogin: '2026-10-25 20:41', createdAt: '2026-05-19' },
  { id: 'U1003', account: 'zhoumr', nickname: '周敏', role: 'OWNER', roleName: '客户端', phone: '186****3321', status: 'DISABLED', lastLogin: '2026-09-30 14:02', createdAt: '2026-06-02' },
  { id: 'D2001', account: 'driver', nickname: '王强', role: 'DRIVER', roleName: '司机端', phone: '139****2233', status: 'ACTIVE', lastLogin: '2026-10-26 07:35', createdAt: '2025-11-12' },
  { id: 'D2002', account: 'lijg', nickname: '李建国', role: 'DRIVER', roleName: '司机端', phone: '137****9911', status: 'ACTIVE', lastLogin: '2026-10-26 06:58', createdAt: '2026-01-24' },
  { id: 'D2003', account: 'sunhl', nickname: '孙海龙', role: 'DRIVER', roleName: '司机端', phone: '158****4402', status: 'ACTIVE', lastLogin: '2026-10-24 18:20', createdAt: '2026-02-16' },
  { id: 'C3001', account: 'cs', nickname: '陈静', role: 'CS', roleName: '客服端', phone: '137****5566', status: 'ACTIVE', lastLogin: '2026-10-26 08:50', createdAt: '2025-12-03' },
  { id: 'C3002', account: 'wangyy', nickname: '王莹莹', role: 'CS', roleName: '客服端', phone: '176****2277', status: 'ACTIVE', lastLogin: '2026-10-25 21:15', createdAt: '2026-04-11' },
  { id: 'A9001', account: 'admin', nickname: '系统管理员', role: 'ADMIN', roleName: '管理员端', phone: '136****0001', status: 'ACTIVE', lastLogin: '2026-10-26 10:02', createdAt: '2025-09-01' },
  { id: 'A9002', account: 'ops_zhao', nickname: '赵运营', role: 'ADMIN', roleName: '管理员端', phone: '133****6677', status: 'ACTIVE', lastLogin: '2026-10-23 16:44', createdAt: '2026-07-08' }
]

// 当前登录用户（登录成功后由 setCurrent 切换）
let current = accounts[0]

function setCurrent(role) {
  for (let i = 0; i < accounts.length; i++) {
    if (accounts[i].role === role) {
      current = accounts[i]
      return current
    }
  }
  current = accounts[0]
  return current
}

function getCurrent() {
  return current
}

/* ---------------- 微信授权登录用的两张表 ---------------- */

// 1. 管理员在后台录入的员工档案（对应后端 sys_staff）
//    工号 workNo 与首次绑定码 bindCode 由管理员录入后线下/短信告知员工
const staffList = [
  { workNo: 'DRV-0231', bindCode: '231231', userId: 'D2001', role: 'DRIVER', name: '王强', dept: '京冀干线运输组' },
  { workNo: 'CS-008', bindCode: '880088', userId: 'C3001', role: 'CS', name: '陈静', dept: '客户服务中心 · 二线' },
  { workNo: 'ADM-001', bindCode: '110001', userId: 'A9001', role: 'ADMIN', name: '赵明', dept: '平台运营中心' }
]

// 2. openid → userId 的绑定关系（对应后端 sys_user.openid 字段）
//    真实环境由 code2session 拿到的 openid 落库；这里用内存态模拟
const wxBindings = {}

function findUserById(id) {
  for (let i = 0; i < accounts.length; i++) {
    if (accounts[i].id === id) return accounts[i]
  }
  return null
}

/** 用 openid 反查已绑定的账号 */
function findByOpenid(openid) {
  const userId = wxBindings[openid]
  return userId ? findUserById(userId) : null
}

/** 把 openid 绑定到某个员工账号 */
function bindOpenid(openid, userId) {
  wxBindings[openid] = userId
  const user = findUserById(userId)
  if (user) user.openid = openid
  return user
}

/** 按工号找员工档案 */
function findStaffByNo(workNo) {
  const no = String(workNo || '').trim().toUpperCase()
  for (let i = 0; i < staffList.length; i++) {
    if (staffList[i].workNo.toUpperCase() === no) return staffList[i]
  }
  return null
}

/**
 * 未绑定微信的普通游客：自动注册成客户端账号
 * 真实后端等价于「openid 不存在 → insert 一条 role=OWNER 的 sys_user」
 */
function upsertOwner(openid) {
  const owner = accounts[0]
  owner.openid = openid
  wxBindings[openid] = owner.id
  return owner
}

module.exports = {
  accounts,
  allUsers,
  staffList,
  wxBindings,
  current,
  getCurrent,
  setCurrent,
  findUserById,
  findByOpenid,
  bindOpenid,
  findStaffByNo,
  upsertOwner
}

