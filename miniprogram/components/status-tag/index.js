// components/status-tag 状态标签：运单状态 / 告警级别 / 任务状态通用
const MAP = {
  // 运单
  PENDING_PICKUP: { text: '待揽收', color: '#FF8800', bg: '#FFF4E6' },
  IN_TRANSIT: { text: '运输中', color: '#3370FF', bg: '#EAF1FF' },
  ARRIVED: { text: '已到站', color: '#E37318', bg: '#FEF1E6' },
  DELIVERED: { text: '已完成', color: '#2BA471', bg: '#E7F5EF' },
  CANCELLED: { text: '已取消', color: '#8F959E', bg: '#F2F3F5' },
  // 告警级别
  CRITICAL: { text: '严重', color: '#F54A45', bg: '#FDECEC' },
  WARNING: { text: '警告', color: '#FF8800', bg: '#FFF4E6' },
  INFO: { text: '提示', color: '#3370FF', bg: '#EAF1FF' },
  // 承运任务
  PENDING: { text: '待接单', color: '#FF8800', bg: '#FFF4E6' },
  RUNNING: { text: '进行中', color: '#3370FF', bg: '#EAF1FF' },
  FINISHED: { text: '已完成', color: '#2BA471', bg: '#E7F5EF' },
  // 抢单池：还没派司机的公共单，用紫色和「我的任务」区分开
  POOL: { text: '待抢单', color: '#8B7CF6', bg: '#F1EEFE' }
}

Component({
  properties: {
    status: { type: String, value: '' },
    // 传了 text 就覆盖默认文案
    text: { type: String, value: '' },
    size: { type: String, value: 'normal' }
  },
  data: {
    label: '',
    color: '#646A73',
    bg: '#F2F3F5'
  },
  observers: {
    'status, text': function (status, text) {
      this.render(status, text)
    }
  },
  methods: {
    render(status, text) {
      const item = MAP[status] || { text: status || '未知', color: '#646A73', bg: '#F2F3F5' }
      this.setData({
        label: text || item.text,
        color: item.color,
        bg: item.bg
      })
    }
  }
})
