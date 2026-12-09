// pages/track/track 实时位置（地图轨迹）
const http = require('../../utils/request')
const util = require('../../utils/util')

Page({
  data: {
    id: '',
    loaded: false,
    latitude: 39.5,
    longitude: 116.9,
    scale: 9,
    polyline: [],
    circles: [],
    detail: null,
    // 定位降级提示：最近一次上报是模拟坐标时，地图上只剩最后一次真实位置
    positionDegraded: false,
    degradedText: '',
    currentSpeed: 0,
    remainText: '--',
    etaText: '--',
    passedCount: 0,
    // 规划路径（waybill_route 干线走廊）
    hasPlanned: false,
    plannedKm: '--',
    waypoints: []
  },

  onLoad(options) {
    this.setData({ id: options.id || '' })
    // 先拿规划路径：renderMap 需要它当地图底图，晚到会闪一下
    this.loadRoute().then(() => this.loadData())
  },

  onUnload() {
    this.clearTimer()
  },

  onHide() {
    this.clearTimer()
  },

  clearTimer() {
    if (this.timer) {
      clearInterval(this.timer)
      this.timer = null
    }
  },

  /**
   * 规划路径：后端按干线走廊生成「起点 → 途经城市 → 终点」的途经点序列。
   * 这条线是 OFF_ROUTE 判定的基线，也是地图上「车该走哪」的参照，
   * 没有它就无法说明「偏离」是相对什么偏离的。
   */
  loadRoute() {
    return http
      .get('/waybill/route', { id: this.data.id }, { loading: false })
      .then((d) => {
        const pts = (d && d.points) || []
        this.planned = pts
        this.setData({
          hasPlanned: pts.length > 1,
          plannedKm: d && d.totalKm != null ? Number(d.totalKm).toFixed(1) : '--',
          waypoints: pts.map((p) => ({
            seq: p.seq,
            name: p.name,
            kmText: p.cumulativeKm ? Number(p.cumulativeKm).toFixed(1) : '0',
            legText: p.legKm ? Number(p.legKm).toFixed(1) : ''
          }))
        })
      })
      .catch(() => {
        // 没路径不影响看轨迹，只是少一条参照线
        this.planned = []
        this.setData({ hasPlanned: false })
      })
  },

  loadData() {
    return http
      .get('/waybill/detail', { id: this.data.id }, { loading: false })
      .then((d) => {
        this.route = d.route || []
        this.index = d.currentIndex || 0
        this.setData({
          detail: d,
          positionDegraded: !!d.positionDegraded,
          degradedText: this.degradedText(d),
          scale: d.route && d.route.length > 8 ? 9 : 11,
          currentSpeed: d.speed,
          remainText: util.formatDistance(d.distance ? d.distance.remain : 0),
          etaText: d.estimateTime || '--'
        })
        this.renderMap()
        if (d.status === 'IN_TRANSIT') this.startSimulate()
      })
      .catch(() => {})
  },

  /**
   * 降级说明文案：告诉用户「线为什么停在这里」。
   * 只说「定位异常」是不够的 —— 用户会以为是系统坏了；
   * 要说明是权限/信号问题、图上画的是最后一次有效位置、温湿度监控不受影响。
   */
  degradedText(d) {
    if (!d || !d.positionDegraded) return ''
    const t = d.degradedSince ? String(d.degradedSince).slice(11, 16) : ''
    return (
      '司机端定位不可用' + (t ? '（' + t + ' 起）' : '') +
      '，地图停在最后一次有效位置。里程、停留点与到达预测不受模拟坐标影响，温湿度监控照常。'
    )
  },

  // 地图绘制：规划路径当底图（宽、浅蓝），已行驶段盖在上面（细、绿），
  // 起点终点用 circles（无需图片资源），当前位置用红圈
  renderMap() {
    const route = this.route || []
    const plannedPts = (this.planned || []).map((p) => ({ latitude: p.lat, longitude: p.lng }))
    const plannedLine =
      plannedPts.length > 1
        ? {
            points: plannedPts,
            color: '#3370FF55',
            width: 12,
            borderColor: '#FFFFFF',
            borderWidth: 1
          }
        : null

    // 刚下单还没到第一个采样点时，先把规划线画出来，别让地图整片空白
    if (!route.length) {
      if (plannedLine) {
        this.setData({
          loaded: true,
          latitude: plannedPts[0].latitude,
          longitude: plannedPts[0].longitude,
          polyline: [plannedLine],
          circles: [
            { latitude: plannedPts[0].latitude, longitude: plannedPts[0].longitude, radius: 320, fillColor: '#4E8EF7CC', color: '#FFFFFF', strokeWidth: 2 },
            { latitude: plannedPts[plannedPts.length - 1].latitude, longitude: plannedPts[plannedPts.length - 1].longitude, radius: 320, fillColor: '#2BA471CC', color: '#FFFFFF', strokeWidth: 2 }
          ]
        })
      } else {
        this.setData({ loaded: true })
      }
      return
    }

    const points = route.map((p) => ({ latitude: p[1], longitude: p[0] }))
    const cur = points[Math.min(this.index, points.length - 1)]
    // 起点用规划线的起点：第一条采样点已经离起点几公里了，
    // 拿它当起点会把「蓝色起点圈」画在半路上
    const start = plannedPts.length ? plannedPts[0] : points[0]
    const end = plannedPts.length ? plannedPts[plannedPts.length - 1] : points[points.length - 1]

    // 已行驶段：只画到当前点，剩下的用规划线表示「还没走」
    // 把规划起点拼到最前面，避免「起点圈 → 第一个采样点」之间留一段 3 公里的断口
    let travelled = points.slice(0, Math.min(this.index + 1, points.length))
    if (plannedPts.length && travelled.length) {
      travelled = [plannedPts[0]].concat(travelled)
    }

    const lines = []
    if (plannedLine) lines.push(plannedLine)
    if (travelled.length > 1) {
      lines.push({
        points: travelled,
        color: '#2BA471',
        width: 5,
        arrowLine: true,
        borderColor: '#FFFFFF',
        borderWidth: 1
      })
    } else if (!plannedLine) {
      // 既没规划线又只有一个轨迹点时，至少把整条轨迹画出来
      lines.push({ points: points, color: '#2BA471', width: 5, arrowLine: true })
    }

    this.setData({
      loaded: true,
      latitude: cur.latitude,
      longitude: cur.longitude,
      polyline: lines,
      circles: [
        { latitude: start.latitude, longitude: start.longitude, radius: 320, fillColor: '#4E8EF7CC', color: '#FFFFFF', strokeWidth: 2 },
        { latitude: end.latitude, longitude: end.longitude, radius: 320, fillColor: '#2BA471CC', color: '#FFFFFF', strokeWidth: 2 },
        { latitude: cur.latitude, longitude: cur.longitude, radius: 420, fillColor: '#F54A45CC', color: '#FFFFFF', strokeWidth: 3 }
      ],
      passedCount: this.index + 1
    })
  },

  // 每 3 秒推进一个轨迹点，模拟 GPS 上报
  startSimulate() {
    this.clearTimer()
    this.timer = setInterval(() => {
      if (!this.route || !this.route.length) return
      if (this.index >= this.route.length - 1) {
        this.clearTimer()
        return
      }
      this.index += 1
      const d = this.data.detail
      // 同步推进里程与速度，让底部信息卡与轨迹一致
      const ratio = this.index / (this.route.length - 1)
      const total = d.distance.total
      const done = Math.round(total * ratio)
      const speed = 55 + Math.round(Math.random() * 25)
      this.setData({
        currentSpeed: speed,
        remainText: util.formatDistance(total - done),
        'detail.distance.done': done,
        'detail.distance.remain': total - done,
        'detail.progress': Math.round(ratio * 100)
      })
      this.renderMap()
    }, 3000)
  },

  refresh() {
    this.loadData().then(() => util.toast('位置已刷新'))
  },

  callDriver() {
    const phone = this.data.detail.vehicle.phone
    if (!phone) return
    // 不用 .catch()：低版本基础库的 wx 接口不返回 Promise
    wx.makePhoneCall({
      phoneNumber: phone.replace(/\*/g, '0'),
      fail: (err) => {
        const msg = (err && err.errMsg) || ''
        // 用户主动取消拨号也会走 fail，这种不需要提示
        if (msg.indexOf('cancel') !== -1) return
        util.toast('无法拨号，请手动联系 ' + phone)
      }
    })
  },

  goDetail() {
    wx.redirectTo({ url: '/pages/waybill/detail/detail?id=' + this.data.id })
  }
})
