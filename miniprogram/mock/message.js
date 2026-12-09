// mock/message.js 消息通知（对应 message 表）
// 告警类消息的文案与时间直接取 alarm 的同一条记录，保证「消息」与「告警详情」说的是同一件事
const util = require('../utils/util')
const envMock = require('./env')
const alarmMock = require('./alarm')

const alarmOf = (id) => alarmMock.alarms.filter((a) => a.id === id)[0]
const shockPeak = Math.max.apply(null, envMock.buildSeries('PT202610260001').shock)
const A2001 = alarmOf('A2001')
const A2002 = alarmOf('A2002')

const now = Date.now()
const M = 60 * 1000
const H = 60 * M
const fmt = (t) => util.formatTime(new Date(t), 'YYYY-MM-DD HH:mm')

const messages = [
  {
    id: 'MSG001',
    type: 'ALARM',
    typeText: '告警',
    title: '舱内温度持续高于阈值',
    content: '运单 PT202610260001（布丁）' + A2001.desc.replace('运输途中', '').replace('，已超出猫咪适宜区间。', '') + '，请及时联系承运方。',
    time: A2001.time,
    read: false,
    link: { page: '/pages/alarm/detail/detail', id: 'A2001' }
  },
  {
    id: 'MSG002',
    type: 'ALARM',
    typeText: '告警',
    title: '检测到一次剧烈颠簸',
    content: '运单 PT202610260001 震动峰值 ' + shockPeak.toFixed(1) + 'g，超过 3.0g 阈值。',
    time: A2002.time,
    read: false,
    link: { page: '/pages/alarm/detail/detail', id: 'A2002' }
  },
  {
    id: 'MSG003',
    type: 'WAYBILL',
    typeText: '运单',
    title: '运单已进入运输中',
    content: '运单 PT202610250002（可乐）已由王强揽收，车辆 京A·8F236。',
    // 揽收于 127 分钟前，与 waybill.pickup_time 对齐
    time: fmt(now - 127 * M),
    read: true,
    link: { page: '/pages/waybill/detail/detail', id: 'W1002' }
  },
  {
    id: 'MSG004',
    type: 'WAYBILL',
    typeText: '运单',
    title: '运单已签收',
    content: '运单 PT202610240003（煤球）已由吴桐签收，健康检查通过。',
    time: fmt(now - 55.4 * H),
    read: true,
    link: { page: '/pages/waybill/detail/detail', id: 'W1003' }
  },
  {
    id: 'MSG005',
    type: 'SYSTEM',
    typeText: '系统',
    title: '环境监测设备已升级',
    content: '车载温湿度与震动传感器固件升级至 v2.3，采样周期由 5 分钟调整为 3 分钟上报。',
    time: fmt(now - 72 * H),
    read: true,
    link: null
  }
]

// 订阅消息台账（对应 message_subscribe 表）：
// 微信侧「一次订阅一次推送」，服务端必须自己记账，才知道还能给谁推、
// 以及超过额度时如何降级到站内消息。
const subscriptions = []

function upsertSubscription(userId, tmplKey, tmplId, count) {
  const hit = subscriptions.find((s) => s.userId === userId && s.tmplKey === tmplKey)
  const ts = new Date(Date.now()).getTime()
  if (hit) {
    hit.quota += count
    hit.total += count
    hit.updatedAt = ts
    return hit
  }
  const row = {
    id: 'SUB' + String(subscriptions.length + 1).padStart(3, '0'),
    userId: userId,
    tmplKey: tmplKey,
    tmplId: tmplId,
    quota: count,
    total: count,
    createdAt: ts,
    updatedAt: ts
  }
  subscriptions.push(row)
  return row
}

function listSubscriptions(userId) {
  return subscriptions.filter((s) => !userId || s.userId === userId)
}

// 推送一条即扣一次额度，扣到 0 返回 false 表示无额度可用
function consumeSubscription(userId, tmplKey) {
  const hit = subscriptions.find((s) => s.userId === userId && s.tmplKey === tmplKey)
  if (!hit || hit.quota <= 0) return false
  hit.quota -= 1
  hit.updatedAt = Date.now()
  return true
}

module.exports = { messages, subscriptions, upsertSubscription, listSubscriptions, consumeSubscription }
