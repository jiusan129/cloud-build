// utils/config.js 环境与全局常量
// ENV 切换：mock（本地假数据） | dev（本机 Spring Boot） | prod（线上）
const ENV = 'dev'

// 服务端默认监听 0.0.0.0:8080，所以同一个地址既能给开发者工具用，也能给真机用。
// 真机预览/调试时手机与电脑要连同一个 Wi-Fi；换网络后这里要跟着改。
// 只想在电脑上调试可改回 '127.0.0.1'。
const DEV_HOST = '10.26.55.127'

const BASE_URL_MAP = {
  mock: 'http://127.0.0.1:8080/api/v1',
  dev: 'http://' + DEV_HOST + ':8080/api/v1',
  prod: 'https://api.petlogistics.example.com/api/v1'
}

module.exports = {
  ENV,
  // mock 模式下 request.js 走本地数据，不发网络请求
  USE_MOCK: ENV === 'mock',
  // 登录页「演示模式 · 模拟不同微信号」面板开关。
  // 一个微信只对应一个身份，真机授权拿到的 openid 又必须挂在货主身上（货主要收推送），
  // 所以同一台手机上没法再用微信授权切到司机/客服/管理员：
  // dev 与 mock 下放开这个面板，调 /auth/demo 换身份（打的是真实后端），答辩切四端靠它。
  // 线上 prod 必须关掉，否则任何人可以随便切角色。
  SHOW_DEMO: ENV !== 'prod',
  BASE_URL: BASE_URL_MAP[ENV],
  APP_NAME: '宠物运输全程监控',
  VERSION: '1.0.0',
  PAGE_SIZE: 10,
  // 基础运费（元），下单页计价与首页「运费说明」共用同一常量
  BASE_FEE: 158,
  // 客服热线（演示号码，非真实号码，仅用于演示拨号交互）
  SERVICE_PHONE: '4008001234',
  SERVICE_PHONE_TEXT: '400-800-1234',
  // 演示开关：true = 每次冷启动（含点「编译」）都回到游客态，
  // 避免上一次登录的司机/客服身份被持久化，导致打开就进某个工作台。
  // 改成 false 即恢复「登录态持久保存」的常规行为。
  RESET_ON_LAUNCH: true,
  // 微信订阅消息（告警提醒）。模板 ID 已在公众平台申请，
  // 服务端推送前会先查 message_subscribe 台账，一次授权只能推一条。
  SUBSCRIBE: {
    enabled: true,
    templates: {
      // 「温湿度告警待处理通知」：thing1 告警类型 / thing2 温区 / character_string3 温湿度 / thing5 来源 / thing4 提示
      alarm: 'ZPgR3RehLVTkHQhWTC2hSkzvMEwDYSK2L0BNjORCYbY',
      // 「订单状态通知」：thing2 状态 / character_string1 订单号 / thing10 取件地址 / thing6 配送人 / phone_number7 电话
      eta: 'qv28tvpN8Y0kp8cGlMGbVeBQjV4CjkmGukwA2CNszAk'
    }
  },
  // 环境指标阈值，与后端 AlgorithmProperties 保持一致
  THRESHOLD: {
    tempMin: 10,
    tempMax: 28,
    humidityMin: 30,
    humidityMax: 75,
    shockMax: 3.0,
    oxygenMin: 19.5
  }
}
