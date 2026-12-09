// mock/waybill.js 运单数据（对应 waybill 主表 + waybill_event 事件表）
const util = require('../utils/util')
const envMock = require('./env')

// 运单详情的「当前环境」直接取环境序列末点，
// 避免详情页显示 26.8℃、监测页曲线末点却是 25.1℃ 这种自相矛盾
function liveEnv(waybillNo) {
  const l = envMock.buildSeries(waybillNo).latest
  return { temp: l.temp, humidity: l.humidity, shock: l.shock, oxygen: l.oxygen }
}

const H = 3600 * 1000
const M = 60 * 1000
const now = Date.now()
const fmt = (t) => util.formatTime(new Date(t), 'YYYY-MM-DD HH:mm')

// 北京望京 → 天津南开 的模拟轨迹（经纬度，用于地图 polyline）
const routeBjTj = [
  [116.4074, 39.9042],
  [116.4612, 39.8815],
  [116.5321, 39.8562],
  [116.6108, 39.8288],
  [116.7015, 39.7968],
  [116.8023, 39.7502],
  [116.9021, 39.698],
  [117.0102, 39.6402],
  [117.121, 39.5801],
  [117.2145, 39.5108],
  [117.3018, 39.4412],
  [117.361, 39.3652],
  [117.2008, 39.0842]
]

// 上海虹桥 → 杭州西湖
const routeShHz = [
  [121.3263, 31.2016],
  [121.2381, 31.1687],
  [121.1425, 31.1254],
  [121.0312, 31.0721],
  [120.9124, 31.0125],
  [120.8002, 30.9512],
  [120.6901, 30.8902],
  [120.5883, 30.8201],
  [120.4802, 30.7412],
  [120.3821, 30.6521],
  [120.1551, 30.2741]
]

const waybills = [
  {
    id: 'W1001',
    waybillNo: 'PT202610260001',
    status: 'IN_TRANSIT',
    statusText: '运输中',
    driverId: 'D2001',
    petId: 'PET001',
    pet: { name: '布丁', breed: '布偶猫', species: '猫', weight: 4.2, color: '#F3D6BC' },
    from: { city: '北京市', detail: '朝阳区望京 SOHO T1 座 1802', contact: '林小满', phone: '138****6688' },
    to: { city: '天津市', detail: '南开区白堤路 238 号', contact: '李知行', phone: '139****5678' },
    createdAt: fmt(now - 101 * M),
    pickupTime: fmt(now - 99 * M),
    estimateTime: fmt(now + 80 * M),
    deliveredTime: '',
    vehicle: {
      plateNo: '京A·8F236',
      driver: '王强',
      phone: '139****2233',
      model: '江淮骏铃 V6 冷藏车',
      tempControl: '10~28℃ 恒温'
    },
    services: ['恒温舱', '定时喂食', '视频巡检'],
    fee: 268.0,
    distance: { total: 136980, done: 90610, remain: 46370 },
    speed: 91,
    progress: 66,
    route: routeBjTj,
    currentIndex: 8,
    env: liveEnv('PT202610260001'),
    timeline: [
      { title: '提交订单', time: fmt(now - 101 * M), desc: '已支付 ¥268.00', done: true },
      { title: '承运方接单', time: fmt(now - 100.5 * M), desc: '王强 京A·8F236', done: true },
      { title: '揽收完成', time: fmt(now - 99 * M), desc: '北京望京站点，称重 4.2kg', done: true },
      { title: '运输中', time: fmt(now - 98.6 * M), desc: '京津高速，当前时速 91km/h', done: true, active: true },
      { title: '到达中转站', time: '', desc: '天津武清中转站', done: false },
      { title: '派送中', time: '', desc: '待配送至收件地址', done: false },
      { title: '已签收', time: '', desc: '签收人 李知行', done: false }
    ]
  },
  {
    id: 'W1002',
    waybillNo: 'PT202610250002',
    status: 'IN_TRANSIT',
    statusText: '运输中',
    driverId: 'D2001',
    petId: 'PET002',
    pet: { name: '可乐', breed: '金毛寻回犬', species: '狗', weight: 28.6, color: '#E8C9A0' },
    from: { city: '上海市', detail: '长宁区虹桥路 1000 号', contact: '林小满', phone: '138****6688' },
    to: { city: '杭州市', detail: '西湖区文三路 90 号', contact: '周若雯', phone: '137****2233' },
    createdAt: fmt(now - 129 * M),
    pickupTime: fmt(now - 127 * M),
    estimateTime: fmt(now + 58 * M),
    deliveredTime: '',
    vehicle: {
      plateNo: '京A·8F236',
      driver: '王强',
      phone: '139****2233',
      model: '福田 恒温运输车',
      tempControl: '单温区 16-26℃'
    },
    services: ['恒温舱', '中途遛放'],
    fee: 196.0,
    distance: { total: 156870, done: 124119, remain: 32751 },
    speed: 89,
    progress: 79,
    route: routeShHz,
    currentIndex: 8,
    env: liveEnv('PT202610250002'),
    timeline: [
      { title: '提交订单', time: fmt(now - 129 * M), desc: '已支付 ¥196.00', done: true },
      { title: '承运方接单', time: fmt(now - 128.5 * M), desc: '王强 京A·8F236', done: true },
      { title: '揽收完成', time: fmt(now - 127 * M), desc: '上海虹桥站点，称重 28.6kg', done: true },
      { title: '运输中', time: fmt(now - 126.6 * M), desc: '沪昆高速，当前时速 89km/h', done: true, active: true },
      { title: '派送中', time: '', desc: '待配送至收件地址', done: false },
      { title: '已签收', time: '', desc: '签收人 周若雯', done: false }
    ]
  },
  {
    id: 'W1003',
    waybillNo: 'PT202610240003',
    status: 'DELIVERED',
    statusText: '已完成',
    driverId: 'D2002',
    petId: 'PET003',
    pet: { name: '煤球', breed: '英国短毛猫', species: '猫', weight: 3.8, color: '#D8D8D8' },
    from: { city: '广州市', detail: '天河区珠江新城华夏路 8 号', contact: '林小满', phone: '138****6688' },
    to: { city: '深圳市', detail: '南山区科技南十二路 2 号', contact: '吴桐', phone: '135****7799' },
    createdAt: fmt(now - 55.4 * H - 152 * M),
    pickupTime: fmt(now - 55.4 * H - 145 * M),
    estimateTime: fmt(now - 55.4 * H + 5 * M),
    deliveredTime: fmt(now - 55.4 * H),
    vehicle: { plateNo: '粤A·7T020', driver: '黄海', phone: '136****3311', model: '东风多利卡 冷藏车', tempControl: '12~26℃ 恒温' },
    services: ['恒温舱'],
    fee: 158.0,
    distance: { total: 92300, done: 92300, remain: 0 },
    speed: 0,
    progress: 100,
    route: routeShHz,
    currentIndex: 10,
    env: liveEnv('PT202610240003'),
    timeline: [
      { title: '提交订单', time: fmt(now - 55.4 * H - 152 * M), desc: '已支付 ¥158.00', done: true },
      { title: '承运方接单', time: fmt(now - 55.4 * H - 147 * M), desc: '黄海 粤A·7T020', done: true },
      { title: '揽收完成', time: fmt(now - 55.4 * H - 145 * M), desc: '广州天河站点', done: true },
      { title: '运输中', time: fmt(now - 55.4 * H - 143 * M), desc: '广深高速，中途服务区停留 42 分钟', done: true },
      { title: '派送中', time: fmt(now - 55.4 * H - 25 * M), desc: '深圳南山配送站', done: true },
      { title: '已签收', time: fmt(now - 55.4 * H), desc: '签收人 吴桐，健康检查通过', done: true }
    ]
  },
  {
    id: 'W1004',
    waybillNo: 'PT202610260004',
    status: 'PENDING_PICKUP',
    statusText: '待揽收',
    driverId: null,
    petId: 'PET001',
    pet: { name: '布丁', breed: '布偶猫', species: '猫', weight: 4.2, color: '#F3D6BC' },
    from: { city: '北京市', detail: '朝阳区望京 SOHO T1 座 1802', contact: '林小满', phone: '138****6688' },
    to: { city: '石家庄市', detail: '长安区中山东路 189 号', contact: '赵启明', phone: '133****1122' },
    createdAt: fmt(now - 2 * H),
    pickupTime: '',
    estimateTime: fmt(now + 30 * H),
    deliveredTime: '',
    vehicle: { plateNo: '待分配', driver: '待分配', phone: '', model: '--', tempControl: '--' },
    services: ['恒温舱', '定时喂食'],
    fee: 218.0,
    distance: { total: 283000, done: 0, remain: 283000 },
    speed: 0,
    progress: 0,
    route: routeBjTj,
    currentIndex: 0,
    env: { temp: 0, humidity: 0, shock: 0, oxygen: 0 },
    timeline: [
      { title: '提交订单', time: fmt(now - 2 * H), desc: '已支付 ¥218.00', done: true },
      { title: '等待承运方接单', time: '', desc: '预计 30 分钟内分配车辆', done: false, active: true },
      { title: '揽收完成', time: '', desc: '', done: false },
      { title: '运输中', time: '', desc: '', done: false },
      { title: '已签收', time: '', desc: '', done: false }
    ]
  },
  {
    id: 'W1006',
    waybillNo: 'PT202611290006',
    status: 'PENDING_PICKUP',
    statusText: '待揽收',
    driverId: null,
    petId: 'PET002',
    pet: { name: '可乐', breed: '金毛寻回犬', species: '狗', weight: 28.6, color: '#E8C9A0' },
    from: { city: '杭州市', detail: '西湖区文三路 90 号', contact: '周若雯', phone: '137****2233' },
    to: { city: '宁波市', detail: '鄞州区天童南路 566 号', contact: '周若雯', phone: '137****2233' },
    createdAt: fmt(now - 41 * M),
    pickupTime: '',
    estimateTime: fmt(now + 12 * H),
    deliveredTime: '',
    vehicle: { plateNo: '待分配', driver: '待分配', phone: '', model: '--', tempControl: '--' },
    services: ['恒温舱', '中途遛放'],
    fee: 168.0,
    distance: { total: 156000, done: 0, remain: 156000 },
    speed: 0,
    progress: 0,
    route: [],
    currentIndex: 0,
    env: { temp: 0, humidity: 0, shock: 0, oxygen: 0 },
    timeline: [
      { title: '提交订单', time: fmt(now - 41 * M), desc: '已支付 ¥168.00', done: true },
      { title: '等待承运方接单', time: '', desc: '可按「指派」直接派给司机，也可留在这里等司机抢单', done: false, active: true },
      { title: '揽收完成', time: '', desc: '', done: false },
      { title: '运输中', time: '', desc: '', done: false },
      { title: '已签收', time: '', desc: '', done: false }
    ]
  },
  {
    id: 'W1005',
    waybillNo: 'PT202610230005',
    status: 'CANCELLED',
    statusText: '已取消',
    driverId: null,
    petId: 'PET003',
    pet: { name: '煤球', breed: '英国短毛猫', species: '猫', weight: 3.8, color: '#D8D8D8' },
    from: { city: '广州市', detail: '天河区珠江新城华夏路 8 号', contact: '林小满', phone: '138****6688' },
    to: { city: '佛山市', detail: '禅城区季华五路 33 号', contact: '林小满', phone: '138****6688' },
    createdAt: fmt(now - 80 * H),
    pickupTime: '',
    estimateTime: '',
    deliveredTime: '',
    vehicle: { plateNo: '--', driver: '--', phone: '', model: '--', tempControl: '--' },
    services: ['恒温舱'],
    fee: 0,
    distance: { total: 42000, done: 0, remain: 42000 },
    speed: 0,
    progress: 0,
    route: [],
    currentIndex: 0,
    env: { temp: 0, humidity: 0, shock: 0, oxygen: 0 },
    timeline: [
      { title: '提交订单', time: fmt(now - 80 * H), desc: '未支付', done: true },
      { title: '订单已取消', time: fmt(now - 79.5 * H), desc: '用户主动取消，用户原因', done: true }
    ]
  }
]

module.exports = { waybills, routeBjTj, routeShHz }
