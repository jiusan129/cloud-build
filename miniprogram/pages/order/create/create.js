// pages/order/create/create 下单寄运（三步表单）
const http = require('../../../utils/request')
const util = require('../../../utils/util')
const config = require('../../../utils/config')
const auth = require('../../../utils/auth')

const BASE_FEE = config.BASE_FEE

Page({
  data: {
    guest: false,
    wrongRole: false,
    roleName: '',
    step: 1,
    steps: ['选择宠物', '填写行程', '选择服务'],
    pets: [],
    selectedPetId: '',
    pet: null,
    from: { city: '北京市', detail: '朝阳区望京 SOHO T1 座 1802', contact: '林小满', phone: '138****6688' },
    to: { city: '', detail: '', contact: '', phone: '' },
    timeOptions: ['今天 14:00-16:00', '今天 16:00-18:00', '明天 09:00-11:00', '明天 14:00-16:00', '后天 09:00-11:00'],
    timeIndex: 0,
    services: [
      { key: '恒温舱', price: 40, checked: true, desc: '全程 18-24℃ 恒温运输' },
      { key: '定时喂食', price: 25, checked: false, desc: '每 4 小时喂食一次并拍照' },
      { key: '中途遛放', price: 35, checked: false, desc: '长途运输每 6 小时遛放一次' },
      { key: '视频巡检', price: 20, checked: false, desc: '每小时提供 1 分钟舱内视频' }
    ],
    baseFee: BASE_FEE,
    fee: BASE_FEE + 40,
    feeText: util.formatMoney(BASE_FEE + 40),
    submitting: false
  },

  onLoad() {
    // 游客可进入本页看引导，但不加载表单数据；仅客户端可下单
    const guest = auth.isGuest()
    const wrongRole = !guest && !auth.can('order:create')
    this.setData({
      guest: guest,
      wrongRole: wrongRole,
      roleName: auth.getRoleMeta().name
    })
    if (!guest && !wrongRole) this.loadPets()
  },

  onShow() {
    // 从登录页返回后刷新状态
    const guest = auth.isGuest()
    const wrongRole = !guest && !auth.can('order:create')
    if (guest !== this.data.guest || wrongRole !== this.data.wrongRole) {
      this.setData({
        guest: guest,
        wrongRole: wrongRole,
        roleName: auth.getRoleMeta().name
      })
      if (!guest && !wrongRole) this.loadPets()
    }
  },

  goLogin() {
    auth.toLogin('order')
  },

  goRoleHome() {
    wx.reLaunch({ url: auth.homeOf() })
  },

  goHome() {
    wx.reLaunch({ url: '/pages/index/index' })
  },

  loadPets() {
    http.get('/pet/list', {}, { loading: false }).then((d) => {
      const pets = d.list || []
      this.setData({
        pets: pets,
        selectedPetId: pets.length ? pets[0].id : '',
        pet: pets.length ? pets[0] : null
      })
    })
  },

  selectPet(e) {
    const id = e.currentTarget.dataset.id
    const pet = this.data.pets.find((p) => p.id === id)
    this.setData({ selectedPetId: id, pet: pet })
  },

  onInput(e) {
    const group = e.currentTarget.dataset.group
    const field = e.currentTarget.dataset.field
    this.setData({ [group + '.' + field]: e.detail.value })
  },

  onTimeChange(e) {
    this.setData({ timeIndex: Number(e.detail.value) })
  },

  toggleService(e) {
    const idx = e.currentTarget.dataset.index
    this.setData({ ['services[' + idx + '].checked']: !this.data.services[idx].checked }, () => {
      this.calcFee()
    })
  },

  calcFee() {
    let fee = this.data.baseFee
    this.data.services.forEach((s) => {
      if (s.checked) fee += s.price
    })
    this.setData({ fee: fee, feeText: util.formatMoney(fee) })
  },

  next() {
    if (!this.validate(this.data.step)) return
    if (this.data.step < 3) {
      this.setData({ step: this.data.step + 1 })
      wx.pageScrollTo({ scrollTop: 0, duration: 200 })
    } else {
      this.submit()
    }
  },

  prev() {
    if (this.data.step > 1) {
      this.setData({ step: this.data.step - 1 })
      wx.pageScrollTo({ scrollTop: 0, duration: 200 })
    }
  },

  validate(step) {
    if (step === 1) {
      if (!this.data.selectedPetId) {
        util.toast('请先选择一只宠物')
        return false
      }
      return true
    }
    if (step === 2) {
      const t = this.data.to
      if (!t.city.trim() || !t.detail.trim() || !t.contact.trim() || !t.phone.trim()) {
        util.toast('请完整填写收件信息')
        return false
      }
      return true
    }
    return true
  },

  submit() {
    if (this.data.submitting) return
    this.setData({ submitting: true })
    const services = this.data.services.filter((s) => s.checked).map((s) => s.key)
    http
      .post('/waybill/create', {
        petId: this.data.selectedPetId,
        from: this.data.from,
        to: this.data.to,
        services: services,
        fee: this.data.fee,
        distanceTotal: 138000,
        estimateTime: this.data.timeOptions[this.data.timeIndex]
      })
      .then((r) => {
        util.toast('下单成功', 'success')
        setTimeout(() => {
          wx.redirectTo({ url: '/pages/waybill/detail/detail?id=' + r.id })
        }, 800)
      })
      .catch(() => this.setData({ submitting: false }))
  },

  goPets() {
    wx.navigateTo({ url: '/pages/pet/list/list' })
  }
})
