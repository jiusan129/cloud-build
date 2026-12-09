// pages/waybill/detail/detail 运单详情
const http = require('../../../utils/request')
const util = require('../../../utils/util')
const auth = require('../../../utils/auth')
const subscribe = require('../../../utils/subscribe')

Page({
  data: {
    id: '',
    detail: null,
    avatarText: '',
    feeText: '0.00',
    remainText: '--',
    canCancel: false,
    canSign: false,
    loading: true,
    // 订单状态提醒：只对货主有意义（推送对象是 waybill.owner_id）
    subVisible: false,
    subQuota: 0
  },

  onLoad(options) {
    this.setData({ id: options.id || '' })
  },

  // 分享：直接把这条运单的进度页发给好友
  onShareAppMessage() {
    const d = this.data.detail
    if (!this.data.id) {
      return { title: '宠物运输全程监控', path: '/pages/index/index' }
    }
    return {
      title: d && d.waybillNo ? '运单 ' + d.waybillNo + ' 的运输进度' : '宠物运输全程监控',
      path: '/pages/waybill/detail/detail?id=' + this.data.id
    }
  },

  onShow() {
    // 从签收页返回时需要刷新状态
    if (this.data.id) {
      this.loadDetail()
      this.loadSubQuota()
    }
  },
  onPullDownRefresh() {
    this.loadDetail().then(() => wx.stopPullDownRefresh())
  },

  loadDetail() {
    return http
      .get('/waybill/detail', { id: this.data.id }, { loading: false })
      .then((d) => {
        this.setData({
          detail: d,
          avatarText: d.pet && d.pet.name ? d.pet.name.slice(0, 1) : '宠',
          feeText: util.formatMoney(d.fee),
          remainText: util.formatDistance(d.distance ? d.distance.remain : 0),
          canCancel: d.status === 'PENDING_PICKUP',
          // 谁能做什么由后端给出：司机只看到「确认到站交付」，只有客户看到「确认签收」。
          // 原来前端按状态自己判断，结果司机端也显示了「交接签收」。
          canSign: !!d.canSign,
          canHandover: !!d.canHandover,
          loading: false
        })
        wx.setNavigationBarTitle({ title: d.statusText + ' · ' + d.pet.name })
      })
      .catch(() => this.setData({ loading: false }))
  },

  goTrack() {
    wx.navigateTo({ url: '/pages/track/track?id=' + this.data.detail.id })
  },

  goEnv() {
    wx.navigateTo({ url: '/pages/env/env?waybillNo=' + this.data.detail.waybillNo + '&id=' + this.data.detail.id })
  },

  goEta() {
    wx.navigateTo({ url: '/pages/eta/eta?waybillNo=' + this.data.detail.waybillNo })
  },

  goSign() {
    wx.navigateTo({
      url: '/pages/sign/sign?waybillId=' + this.data.detail.id + '&waybillNo=' + this.data.detail.waybillNo
    })
  },

  // 司机的交付确认：不跳签收页，只把「已送到站点/客户手上」这个事实写进运单
  doHandover() {
    const d = this.data.detail
    util
      .confirm('确认已将宠物交付到站？交付后由客户本人签收。')
      .then((ok) => {
        if (!ok) return
        http.post('/carrier/handover', { waybillNo: d.waybillNo }).then(() => {
          util.toast('已确认交付', 'success')
          this.loadDetail()
        })
      })
  },

  callDriver() {
    const phone = this.data.detail.vehicle.phone
    if (!phone || phone === '') {
      util.toast('暂未分配司机')
      return
    }
    // 不用 .catch()：低版本基础库的 wx 接口不返回 Promise
    wx.makePhoneCall({
      phoneNumber: phone.replace(/\*/g, '0'),
      fail: (err) => {
        const msg = (err && err.errMsg) || ''
        if (msg.indexOf('cancel') !== -1) return
        util.toast('无法拨号，请手动联系 ' + phone)
      }
    })
  },

  copyNo() {
    wx.setClipboardData({ data: this.data.detail.waybillNo })
  },

  /**
   * 订单状态提醒的剩余额度。
   * 额度以服务端台账为准：微信侧的授权只存在客户端，换手机、清缓存都对不上，
   * 所以前端只负责「发起授权」，算账交给 message_subscribe。
   */
  loadSubQuota() {
    // 推给货主，司机/客服看这个按钮没有意义
    if (auth.getRole() !== 'OWNER') return
    http
      .get('/message/subscribe', {}, { loading: false, silent: true })
      .then((d) => {
        const row = (d.list || []).filter((x) => x.tmplKey === 'eta')[0] || {}
        this.setData({
          subVisible: true,
          subQuota: row.banned ? 0 : row.quota || 0
        })
      })
      .catch(() => {})
  },

  askSubscribe() {
    subscribe.request(['eta']).then((res) => {
      if (!res.ok) {
        if (res.reason === 'banned') {
          util.toast('你在微信里关闭了订阅消息，去「设置 → 消息通知」打开')
        } else if (res.reason === 'not_configured') {
          util.toast('模板还没配置，暂时不能订阅')
        } else if (res.reason === 'reject') {
          util.toast('你拒绝了这次的提醒')
        } else if (res.reason !== 'disabled') {
          util.toast('订阅失败，请稍后再试')
        }
        return
      }
      util.toast('已增加 1 条提醒额度', 'success')
      this.loadSubQuota()
    })
  },

  cancelOrder() {
    util.confirm('确定要取消该运单吗？取消后不可恢复。').then((ok) => {
      if (!ok) return
      http.post('/waybill/cancel', { id: this.data.detail.id }).then(() => {
        util.toast('运单已取消', 'success')
        this.loadDetail()
      })
    })
  }
})
