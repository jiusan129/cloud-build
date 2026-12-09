// utils/subscribe.js 微信订阅消息（告警提醒）
// 语义：用户点一次「允许」= 一次推送额度，服务端推一条扣一次。
// 因此额度必须本地记账，否则界面无法告诉用户「还能收到几条」。
const config = require('./config')
const api = require('./request')

const K_QUOTA = 'sub_quota'
const K_TOTAL = 'sub_total'
const K_AT = 'sub_at'
const K_BANNED = 'sub_banned'

// 模板 ID 占位前缀：未在公众平台申请时用，命中即视为「未配置」
const PLACEHOLDER = 'TEMPLATE_ID_'

function conf() {
  return config.SUBSCRIBE || {}
}

function templates() {
  return conf().templates || {}
}

function nowText() {
  const d = new Date()
  const p = (n) => (n < 10 ? '0' + n : '' + n)
  return (
    d.getFullYear() + '-' + p(d.getMonth() + 1) + '-' + p(d.getDate()) +
    ' ' + p(d.getHours()) + ':' + p(d.getMinutes())
  )
}

// 是否已在公众平台申请并回填模板 ID
function isConfigured() {
  const t = templates()
  return Object.keys(t).some((k) => t[k] && t[k].indexOf(PLACEHOLDER) !== 0)
}

function status() {
  return {
    enabled: conf().enabled !== false,
    configured: isConfigured(),
    mock: !!config.USE_MOCK,
    banned: !!wx.getStorageSync(K_BANNED),
    quota: Number(wx.getStorageSync(K_QUOTA) || 0),
    total: Number(wx.getStorageSync(K_TOTAL) || 0),
    at: wx.getStorageSync(K_AT) || ''
  }
}

function saveQuota(n) {
  const v = Math.max(0, n)
  wx.setStorageSync(K_QUOTA, v)
  return v
}

function addQuota(n) {
  const s = status()
  wx.setStorageSync(K_TOTAL, s.total + n)
  wx.setStorageSync(K_AT, nowText())
  return saveQuota(s.quota + n)
}

// 服务端每成功推送一条调用一次；也可在拉取告警时按新增条数扣减
function consume(n) {
  return saveQuota(status().quota - (n || 1))
}

function setBanned(v) {
  wx.setStorageSync(K_BANNED, !!v)
}

function clearBanned() {
  wx.removeStorageSync(K_BANNED)
}

function reset() {
  ;[K_QUOTA, K_TOTAL, K_AT, K_BANNED].forEach((k) => wx.removeStorageSync(k))
}

/**
 * 发起订阅。必须在用户点击事件里调用（微信硬性要求，onLoad 里调会失败）
 * @param {Array} keys 模板键，默认 ['alarm']
 * @returns {Promise<{ok:Boolean, reason:String, accepted:Number, quota:Number, status:Object}>}
 *          reason: disabled | banned | not_configured | reject | fail
 */
function request(keys) {
  return new Promise((resolve) => {
    const s = status()
    if (!s.enabled) {
      return resolve({ ok: false, reason: 'disabled', accepted: 0, quota: s.quota, status: s })
    }
    if (s.banned) {
      return resolve({ ok: false, reason: 'banned', accepted: 0, quota: s.quota, status: s })
    }

    // 演示分支：mock 环境不发真实请求，直接模拟「允许」，让答辩能走通完整交互
    if (config.USE_MOCK) {
      const q = addQuota(1)
      return resolve({
        ok: true,
        reason: '',
        mock: true,
        accepted: 1,
        quota: q,
        status: status()
      })
    }

    const t = templates()
    const list = (keys || ['alarm'])
      .map((k) => t[k])
      .filter((id) => id && id.indexOf(PLACEHOLDER) !== 0)
    if (!list.length) {
      return resolve({ ok: false, reason: 'not_configured', accepted: 0, quota: s.quota, status: s })
    }

    wx.requestSubscribeMessage({
      tmplIds: list,
      success(res) {
        let accepted = 0
        let banned = false
        list.forEach((id) => {
          const v = res[id]
          if (v === 'accept') {
            accepted += 1
            // 微信的授权只存在客户端，服务端不知道还能不能推：
            // 每接受一个模板就上报一笔额度（userId 取登录态，前端传了也会被忽略）
            const key = Object.keys(t).find((k) => t[k] === id) || 'alarm'
            api.post('/message/subscribe', { tmplKey: key, tmplId: id, count: 1 }, { silent: true })
              .catch(() => {})
          }
          if (v === 'ban') banned = true
        })
        if (banned) setBanned(true)
        const q = accepted ? addQuota(accepted) : status().quota
        resolve({
          ok: accepted > 0,
          reason: accepted > 0 ? '' : banned ? 'banned' : 'reject',
          accepted: accepted,
          quota: q,
          status: status()
        })
      },
      fail(err) {
        // 20004：用户在设置里关掉了订阅消息总开关
        const code = err && err.errCode
        if (code === 20004) setBanned(true)
        resolve({
          ok: false,
          reason: code === 20004 ? 'banned' : 'fail',
          accepted: 0,
          err: err,
          quota: status().quota,
          status: status()
        })
      }
    })
  })
}

module.exports = {
  isConfigured,
  status,
  request,
  consume,
  addQuota,
  setBanned,
  clearBanned,
  reset
}
