// utils/util.js 通用工具函数

/** 时间格式化：支持 Date / 时间戳 / ISO 字符串 */
function formatTime(input, fmt) {
  if (!input) return ''
  const d = input instanceof Date ? input : new Date(typeof input === 'string' && /^\d+$/.test(input) ? Number(input) : input)
  if (isNaN(d.getTime())) return String(input)
  const f = fmt || 'YYYY-MM-DD HH:mm'
  const pad = (n) => (n < 10 ? '0' + n : '' + n)
  return f
    .replace('YYYY', d.getFullYear())
    .replace('MM', pad(d.getMonth() + 1))
    .replace('DD', pad(d.getDate()))
    .replace('HH', pad(d.getHours()))
    .replace('mm', pad(d.getMinutes()))
    .replace('ss', pad(d.getSeconds()))
}

/** 相对时间：3 分钟前 / 2 小时前 */
function fromNow(input) {
  const t = new Date(input).getTime()
  if (isNaN(t)) return ''
  const diff = Date.now() - t
  if (diff < 60000) return '刚刚'
  if (diff < 3600000) return Math.floor(diff / 60000) + ' 分钟前'
  if (diff < 86400000) return Math.floor(diff / 3600000) + ' 小时前'
  return Math.floor(diff / 86400000) + ' 天前'
}

/** 金额：保留两位小数，千分位 */
function formatMoney(n) {
  const v = Number(n || 0)
  return v.toFixed(2).replace(/\B(?=(\d{3})+(?!\d))/g, ',')
}

/** 距离：米转公里 */
function formatDistance(m) {
  if (m == null) return '--'
  return m >= 1000 ? (m / 1000).toFixed(1) + ' km' : Math.round(m) + ' m'
}

/** 时长：分钟转 Xh Ym */
function formatDuration(min) {
  if (min == null) return '--'
  const h = Math.floor(min / 60)
  const m = Math.round(min % 60)
  return h > 0 ? h + ' 小时 ' + m + ' 分' : m + ' 分钟'
}

/**
 * 环境值展示。
 * 三种情形必须区分开：监测已停止（终态）、还没有采样、有实时读数。
 * 后端在无采样时返回 null，这里不能再兜成 0 —— 「0℃」是合法读数，
 * 用它表示「没数据」会让人以为舱内快结冰了。
 */
function formatEnv(w, field, unit) {
  if (w && (w.status === 'DELIVERED' || w.status === 'CANCELLED')) return '已停止监测'
  const v = w && w.env ? w.env[field] : null
  if (v === null || v === undefined || v === '') return '--'
  return v + unit
}

/** 轻提示 */
function toast(title, icon) {
  wx.showToast({ title: title, icon: icon || 'none', duration: 1800 })
}

/** Promise 化确认框 */
function confirm(content, title) {
  return new Promise((resolve) => {
    wx.showModal({
      title: title || '提示',
      content: content,
      success: (res) => resolve(res.confirm)
    })
  })
}

/** 生成运单号：PT + yyyyMMdd + 4 位序号 */
function genWaybillNo() {
  const now = new Date()
  const ymd = formatTime(now, 'YYYYMMDD')
  const seq = String(Math.floor(Math.random() * 9000) + 1000)
  return 'PT' + ymd + seq
}

module.exports = {
  formatTime,
  fromNow,
  formatMoney,
  formatDistance,
  formatDuration,
  formatEnv,
  toast,
  confirm,
  genWaybillNo
}
