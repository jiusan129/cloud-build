// pages/admin/users/users 账号管理
const http = require('../../../utils/request')
const util = require('../../../utils/util')
const auth = require('../../../utils/auth')

const ROLE_COLOR = {
  OWNER: '#2BA471',
  DRIVER: '#3370FF',
  CS: '#FF8800',
  ADMIN: '#8B7CF6'
}

const ROLE_LIGHT = {
  OWNER: '#E7F5EF',
  DRIVER: '#EAF1FF',
  CS: '#FFF3E6',
  ADMIN: '#F1EEFE'
}

// 账号可以有客户端；员工档案只能是内部角色，客户端不存在「员工」这回事
const ROLE_OPTIONS = [
  { key: 'OWNER', label: '客户端' },
  { key: 'DRIVER', label: '司机端' },
  { key: 'CS', label: '客服端' },
  { key: 'ADMIN', label: '管理员' }
]

const STAFF_ROLE_OPTIONS = [
  { key: 'DRIVER', label: '司机' },
  { key: 'CS', label: '客服' },
  { key: 'ADMIN', label: '管理员' }
]

const ACCOUNT_RE = /^[A-Za-z0-9_]{4,20}$/
const PHONE_RE = /^1[3-9]\d{9}$/
const WORK_NO_RE = /^[A-Za-z0-9-]{3,20}$/
const BIND_CODE_RE = /^\d{6}$/

function emptyUser(role) {
  return {
    id: null,
    roleCode: role || 'OWNER',
    account: '',
    nickname: '',
    realName: '',
    phone: '',
    password: '',
    workNo: '',
    dept: '',
    plateNo: '',
    vehicleModel: '',
    tempControl: '',
    memberLevel: '',
    points: 0,
    status: 'ACTIVE'
  }
}

function emptyStaff() {
  return {
    id: null,
    workNo: '',
    realName: '',
    roleCode: 'DRIVER',
    dept: '',
    bindCode: '',
    remark: ''
  }
}

Page({
  data: {
    mode: 'user',
    tabs: [
      { key: 'ALL', label: '全部' },
      { key: 'OWNER', label: '客户端' },
      { key: 'DRIVER', label: '司机端' },
      { key: 'CS', label: '客服端' },
      { key: 'ADMIN', label: '管理员' }
    ],
    activeTab: 'ALL',
    keyword: '',
    list: [],
    counts: {},
    staffList: [],
    inited: false,

    // 表单
    formVisible: false,
    formKind: 'user',
    formMode: 'create',
    formTitle: '',
    roleOptions: ROLE_OPTIONS,
    staffRoleOptions: STAFF_ROLE_OPTIONS,
    userForm: emptyUser(),
    staffForm: emptyStaff(),
    phoneHint: '',
    bindCodeHint: ''
  },

  onLoad() {
    if (!auth.guard(['ADMIN'])) return
  },

  onShow() {
    if (!auth.isLogin()) return
    if (this.data.mode === 'staff') {
      this.loadStaff()
      return
    }
    this.loadUsers()
  },

  onPullDownRefresh() {
    const task = this.data.mode === 'staff' ? this.loadStaff() : this.loadUsers()
    task.then(() => wx.stopPullDownRefresh())
  },

  switchMode(e) {
    const mode = e.currentTarget.dataset.mode
    if (mode === this.data.mode) return
    this.setData({ mode: mode, formVisible: false }, () => {
      if (mode === 'staff') this.loadStaff()
      else this.loadUsers()
    })
  },

  // 管理员后台录入的员工档案与微信绑定状态
  loadStaff() {
    return http
      .get('/admin/staff', {}, { loading: false })
      .then((list) => {
        this.setData({
          staffList: (list || []).map((s) =>
            Object.assign({}, s, {
              initial: s.name ? s.name[0] : '员',
              color: ROLE_COLOR[s.role] || '#8F959E',
              bg: ROLE_LIGHT[s.role] || '#F2F3F5'
            })
          ),
          inited: true
        })
      })
      .catch(() => this.setData({ inited: true }))
  },

  switchTab(e) {
    this.setData({ activeTab: e.currentTarget.dataset.key }, () => this.loadUsers())
  },

  onKeyword(e) {
    this.setData({ keyword: e.detail.value })
  },

  onSearch() {
    this.loadUsers()
  },

  loadUsers() {
    return http
      .get(
        '/admin/users',
        { role: this.data.activeTab, keyword: this.data.keyword },
        { loading: false }
      )
      .then((d) => {
        this.setData({
          list: (d.list || []).map((u) =>
            Object.assign({}, u, {
              initial: u.nickname ? u.nickname[0] : '用',
              color: ROLE_COLOR[u.role] || '#8F959E',
              bg: ROLE_LIGHT[u.role] || '#F2F3F5',
              statusText: u.status === 'ACTIVE' ? '正常' : '已停用'
            })
          ),
          counts: d.counts || {},
          inited: true
        })
      })
      .catch(() => this.setData({ inited: true }))
  },

  toggle(e) {
    const id = e.currentTarget.dataset.id
    const name = e.currentTarget.dataset.name
    const status = e.currentTarget.dataset.status
    const action = status === 'ACTIVE' ? '停用' : '启用'
    util.confirm('确认' + action + '账号「' + name + '」？').then((ok) => {
      if (!ok) return
      http
        .post('/admin/user/toggle', { id }, { loading: false })
        .then(() => {
          util.toast('已' + action, 'success')
          this.loadUsers()
        })
        .catch((err) => {
          wx.showToast({ title: (err && err.message) || '操作失败', icon: 'none' })
        })
    })
  },

  /* ------------------------------ 表单 ------------------------------ */

  openCreate() {
    if (this.data.mode === 'staff') {
      this.setData({
        formVisible: true,
        formKind: 'staff',
        formMode: 'create',
        formTitle: '录入员工',
        staffForm: emptyStaff(),
        bindCodeHint: '留空自动生成 6 位绑定码，发给员工用于首次认领'
      })
      return
    }
    const tab = this.data.activeTab
    this.setData({
      formVisible: true,
      formKind: 'user',
      formMode: 'create',
      formTitle: '新增账号',
      userForm: emptyUser(tab === 'ALL' ? 'OWNER' : tab),
      phoneHint: '选填，用于联系与找回'
    })
  },

  editUser(e) {
    const id = Number(e.currentTarget.dataset.id)
    const u = this.data.list.filter((x) => x.id === id)[0]
    if (!u) return
    this.setData({
      formVisible: true,
      formKind: 'user',
      formMode: 'edit',
      formTitle: '编辑账号',
      userForm: {
        id: u.id,
        roleCode: u.role,
        account: u.account || '',
        nickname: u.nickname || '',
        realName: u.realName || '',
        phone: '',
        password: '',
        workNo: u.workNo || '',
        dept: u.dept || '',
        plateNo: u.plateNo || '',
        vehicleModel: u.vehicleModel || '',
        tempControl: u.tempControl || '',
        memberLevel: u.memberLevel || '',
        points: u.points || 0,
        status: u.status
      },
      phoneHint: u.phone ? '现有 ' + u.phone + '，留空表示不修改' : '尚未填写'
    })
  },

  editStaff(e) {
    const id = Number(e.currentTarget.dataset.id)
    const s = this.data.staffList.filter((x) => x.id === id)[0]
    if (!s) return
    this.setData({
      formVisible: true,
      formKind: 'staff',
      formMode: 'edit',
      formTitle: '编辑员工档案',
      staffForm: {
        id: s.id,
        workNo: s.workNo || '',
        realName: s.name || '',
        roleCode: s.role,
        dept: s.dept || '',
        bindCode: s.bindCode || '',
        remark: s.remark || ''
      },
      bindCodeHint: s.bound
        ? '该员工已绑定微信，绑定码不再展示，留空即不改'
        : '留空即保持不变'
    })
  },

  closeForm() {
    this.setData({ formVisible: false })
  },

  // 阻止点击表单内容时冒泡到遮罩
  noop() {},

  onField(e) {
    const ds = e.currentTarget.dataset
    const patch = {}
    patch[ds.group + '.' + ds.field] = e.detail.value
    this.setData(patch)
  },

  chooseRole(e) {
    const ds = e.currentTarget.dataset
    const patch = {}
    patch[ds.group + '.roleCode'] = ds.key
    this.setData(patch)
  },

  chooseStatus(e) {
    this.setData({ 'userForm.status': e.currentTarget.dataset.key })
  },

  submit() {
    if (this.data.formKind === 'staff') {
      this.submitStaff()
      return
    }
    this.submitUser()
  },

  submitUser() {
    const f = this.data.userForm
    const isEdit = this.data.formMode === 'edit'
    const nickname = (f.nickname || '').trim()
    const account = (f.account || '').trim()
    const phone = (f.phone || '').trim()
    const pwd = f.password || ''

    if (!nickname) return util.toast('请填写昵称')
    if (f.roleCode !== 'OWNER' && !ACCOUNT_RE.test(account)) {
      return util.toast('登录名需 4-20 位字母、数字或下划线')
    }
    if (f.roleCode === 'OWNER' && account && !ACCOUNT_RE.test(account)) {
      return util.toast('登录名需 4-20 位字母、数字或下划线')
    }
    if (!isEdit && f.roleCode !== 'OWNER' && pwd.length < 6) return util.toast('初始密码至少 6 位')
    if (pwd && (pwd.length < 6 || pwd.length > 20)) return util.toast('密码长度需 6-20 位')
    if (phone && !PHONE_RE.test(phone)) return util.toast('手机号格式不正确')

    const payload = {
      roleCode: f.roleCode,
      account: account,
      nickname: nickname,
      realName: (f.realName || '').trim(),
      status: f.status,
      workNo: (f.workNo || '').trim(),
      dept: (f.dept || '').trim(),
      plateNo: (f.plateNo || '').trim(),
      vehicleModel: (f.vehicleModel || '').trim(),
      tempControl: (f.tempControl || '').trim()
    }
    if (f.roleCode === 'OWNER') {
      payload.memberLevel = (f.memberLevel || '').trim()
    }
    // 手机号留空不发，服务端按「不修改」处理；列表里的手机号是打码的，回填不了
    if (phone) payload.phone = phone
    if (pwd) payload.password = pwd

    const req = isEdit
      ? http.put('/admin/user', Object.assign({ id: f.id }, payload))
      : http.post('/admin/user', payload)

    req
      .then((d) => {
        this.setData({ formVisible: false })
        util.toast(d && d.created ? '账号已创建' : '已保存', 'success')
        this.loadUsers()
      })
      .catch((err) => {
        wx.showToast({ title: (err && err.message) || '保存失败', icon: 'none' })
      })
  },

  submitStaff() {
    const f = this.data.staffForm
    const isEdit = this.data.formMode === 'edit'
    const workNo = (f.workNo || '').trim()
    const realName = (f.realName || '').trim()
    const bindCode = (f.bindCode || '').trim()

    if (!WORK_NO_RE.test(workNo)) return util.toast('工号需 3-20 位字母、数字或短横线')
    if (!realName) return util.toast('请填写员工姓名')
    if (bindCode && !BIND_CODE_RE.test(bindCode)) return util.toast('绑定码需 6 位数字')

    const payload = {
      workNo: workNo,
      realName: realName,
      roleCode: f.roleCode,
      dept: (f.dept || '').trim(),
      remark: (f.remark || '').trim()
    }
    if (bindCode) payload.bindCode = bindCode

    const req = isEdit
      ? http.put('/admin/staff', Object.assign({ id: f.id }, payload))
      : http.post('/admin/staff', payload)

    req
      .then((d) => {
        this.setData({ formVisible: false })
        if (d && d.created) {
          wx.showModal({
            title: '员工已录入',
            content: '工号 ' + d.workNo + '，绑定码 ' + d.bindCode + '。请把工号与绑定码发给员工，在其微信首次授权后完成认领。',
            showCancel: false
          })
        } else {
          util.toast('已保存', 'success')
        }
        this.loadStaff()
      })
      .catch((err) => {
        wx.showToast({ title: (err && err.message) || '保存失败', icon: 'none' })
      })
  }
})
