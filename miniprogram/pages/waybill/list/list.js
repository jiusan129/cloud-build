// pages/waybill/list/list 运单列表（四角色共用，数据按角色隔离）
const http = require('../../../utils/request')
const util = require('../../../utils/util')
const config = require('../../../utils/config')
const auth = require('../../../utils/auth')

const TITLES = { OWNER: '我的订单', DRIVER: '我的运输任务', CS: '运单查询', ADMIN: '运单监控' }

Page({
  data: {
    tabs: [
      { key: 'ALL', label: '全部' },
      { key: 'PENDING_PICKUP', label: '待揽收' },
      { key: 'IN_TRANSIT', label: '运输中' },
      { key: 'DELIVERED', label: '已完成' },
      { key: 'CANCELLED', label: '已取消' }
    ],
    activeTab: 'ALL',
    keyword: '',
    guest: false,
    list: [],
    page: 1,
    hasMore: true,
    loading: false,
    total: 0,
    inited: false
  },

  onLoad() {
    this.setData({ guest: auth.isGuest() })
    wx.setNavigationBarTitle({ title: TITLES[auth.getRole()] || '我的订单' })
  },

  onShow() {
    const guest = auth.isGuest()
    if (guest) {
      this.setData({ guest: true, inited: true })
      return
    }
    if (guest !== this.data.guest) {
      this.setData({ guest: false })
      wx.setNavigationBarTitle({ title: TITLES[auth.getRole()] || '我的订单' })
    }
    this.loadList(true)
  },

  goLogin() {
    auth.toLogin('waybill')
  },

  goHome() {
    wx.reLaunch({ url: '/pages/index/index' })
  },

  onPullDownRefresh() {
    this.loadList(true).then(() => wx.stopPullDownRefresh())
  },

  onReachBottom() {
    if (this.data.hasMore && !this.data.loading) {
      this.loadList(false)
    }
  },

  switchTab(e) {
    const key = e.currentTarget.dataset.key
    if (key === this.data.activeTab) return
    this.setData({ activeTab: key, list: [], page: 1, hasMore: true }, () => {
      this.loadList(true)
    })
  },

  onSearchInput(e) {
    this.setData({ keyword: e.detail.value })
  },

  onSearch() {
    this.loadList(true)
  },

  clearSearch() {
    this.setData({ keyword: '' }, () => this.loadList(true))
  },

  loadList(reset) {
    if (this.data.loading) return Promise.resolve()
    const page = reset ? 1 : this.data.page + 1
    this.setData({ loading: true })

    return http
      .get(
        '/waybill/list',
        {
          status: this.data.activeTab,
          keyword: this.data.keyword,
          page: page,
          pageSize: config.PAGE_SIZE
        },
        { loading: false }
      )
      .then((data) => {
        const rows = (data.list || []).map((w) =>
          Object.assign({}, w, {
            avatarText: w.pet && w.pet.name ? w.pet.name.slice(0, 1) : '宠',
            feeText: util.formatMoney(w.fee),
            remainText: util.formatDistance(w.distance ? w.distance.remain : 0),
            tempText: util.formatEnv(w, 'temp', '℃')
          })
        )
        this.setData({
          list: reset ? rows : this.data.list.concat(rows),
          page: page,
          hasMore: data.hasMore,
          total: data.total,
          loading: false,
          inited: true
        })
      })
      .catch(() => this.setData({ loading: false, inited: true }))
  },

  goDetail(e) {
    const id = e.currentTarget.dataset.id
    wx.navigateTo({ url: '/pages/waybill/detail/detail?id=' + id })
  },

  goCreate() {
    wx.navigateTo({ url: '/pages/order/create/create' })
  }
})
