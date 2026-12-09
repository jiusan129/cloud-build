// pages/pet/list/list 宠物档案（列表 + 弹层表单，客户端专属）
const http = require('../../../utils/request')
const util = require('../../../utils/util')
const auth = require('../../../utils/auth')

const EMPTY_FORM = {
  id: '',
  name: '',
  species: '猫',
  breed: '',
  gender: '公',
  ageMonth: '',
  weight: '',
  vaccinated: true,
  habit: ''
}

Page({
  data: {
    pets: [],
    showForm: false,
    form: Object.assign({}, EMPTY_FORM),
    speciesOptions: ['猫', '狗', '兔', '鸟', '其他'],
    speciesIndex: 0,
    genderOptions: ['公', '母'],
    genderIndex: 0,
    inited: false
  },

  onLoad() {
    if (!auth.guard(['OWNER'])) return
  },

  onShow() {
    if (!auth.isLogin()) return
    this.loadPets()
  },

  loadPets() {
    return http.get('/pet/list', {}, { loading: false }).then((d) => {
      this.setData({ pets: d.list || [], inited: true })
    })
  },

  openAdd() {
    this.setData({
      showForm: true,
      form: Object.assign({}, EMPTY_FORM),
      speciesIndex: 0,
      genderIndex: 0
    })
  },

  openEdit(e) {
    const pet = e.currentTarget.dataset.pet
    this.setData({
      showForm: true,
      form: Object.assign({}, pet),
      speciesIndex: Math.max(0, this.data.speciesOptions.indexOf(pet.species)),
      genderIndex: Math.max(0, this.data.genderOptions.indexOf(pet.gender))
    })
  },

  closeForm() {
    this.setData({ showForm: false })
  },

  onFormInput(e) {
    const field = e.currentTarget.dataset.field
    this.setData({ ['form.' + field]: e.detail.value })
  },

  onSpeciesChange(e) {
    const i = Number(e.detail.value)
    this.setData({ speciesIndex: i, 'form.species': this.data.speciesOptions[i] })
  },

  onGenderChange(e) {
    const i = Number(e.detail.value)
    this.setData({ genderIndex: i, 'form.gender': this.data.genderOptions[i] })
  },

  toggleVaccinated() {
    this.setData({ 'form.vaccinated': !this.data.form.vaccinated })
  },

  save() {
    const f = this.data.form
    if (!f.name.trim()) {
      util.toast('请填写宠物昵称')
      return
    }
    if (!f.breed.trim()) {
      util.toast('请填写品种')
      return
    }
    const payload = Object.assign({}, f, {
      ageMonth: Number(f.ageMonth) || 0,
      weight: Number(f.weight) || 0
    })
    http.post('/pet/save', payload).then(() => {
      util.toast('已保存', 'success')
      this.setData({ showForm: false })
      this.loadPets()
    })
  },

  remove(e) {
    const pet = e.currentTarget.dataset.pet
    util.confirm('确定删除「' + pet.name + '」的档案吗？').then((ok) => {
      if (!ok) return
      http.post('/pet/delete', { id: pet.id }).then(() => {
        util.toast('已删除', 'success')
        this.loadPets()
      })
    })
  },

  goCreate() {
    wx.navigateTo({ url: '/pages/order/create/create' })
  }
})
