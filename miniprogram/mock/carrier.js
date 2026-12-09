// mock/carrier.js 承运端任务数据（对应 waybill.driver_id = 当前司机 + waybill_event 的 ACCEPT/REJECT）
// 设计说明：不单独建 carrier_task 表，派单=给 waybill.driver_id 赋值，
// 接单/拒单=往 waybill_event 写一条事件，任务状态由运单状态派生，避免两处状态不同步。
const util = require('../utils/util')

const now = Date.now()
const M = 60 * 1000
const H = 60 * M
const fmt = (t) => util.formatTime(new Date(t), 'YYYY-MM-DD HH:mm')

const tasks = [
  {
    id: 'CT001',
    waybillNo: 'PT202610260004',
    petName: '布丁',
    petBreed: '布偶猫',
    from: '北京市朝阳区望京',
    to: '石家庄市长安区',
    status: 'PENDING',
    statusText: '待接单',
    expectTime: fmt(now + 30 * H),
    fee: 218.0,
    distanceKm: 283
  },
  {
    id: 'CT002',
    waybillNo: 'PT202610260001',
    petName: '布丁',
    petBreed: '布偶猫',
    from: '北京市朝阳区望京',
    to: '天津市南开区',
    status: 'RUNNING',
    statusText: '进行中',
    expectTime: fmt(now + 80 * M),
    fee: 268.0,
    distanceKm: 137
  },
  {
    id: 'CT003',
    waybillNo: 'PT202610250002',
    petName: '可乐',
    petBreed: '金毛寻回犬',
    from: '上海市长宁区',
    to: '杭州市西湖区',
    status: 'RUNNING',
    statusText: '进行中',
    expectTime: fmt(now + 58 * M),
    fee: 196.0,
    distanceKm: 157
  }
]

const todayStats = {
  finished: 3,
  running: 2,
  revenue: 836.0,
  alarmHandled: 2
}

module.exports = { tasks, todayStats }
