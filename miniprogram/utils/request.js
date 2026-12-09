// utils/request.js 统一请求封装
// config.USE_MOCK 为 true 时走本地 mock，不发起网络请求；
// 切到 dev / prod 后，同一个方法名直接命中 Spring Boot 的 Controller。
const config = require('./config')
const auth = require('./auth')
const mock = require('../mock/index')

// 一次请求风暴里可能连着好几个 401，只跳一次登录页，别叠着 reLaunch
let kickingToLogin = false

/**
 * 凭证失效（token 过期 / 账号被停用 / 账号被删）的统一出口。
 * 只弹 toast 不处理的话，页面会停在原地每 5 秒轮询报一次错，
 * 用户得自己摸到「我的 → 退出登录」才能重来 —— 这里直接清态回登录页。
 */
function kickToLogin(msg) {
  if (kickingToLogin) return
  kickingToLogin = true
  auth.clearSession()
  const app = getApp && getApp()
  if (app && app.globalData) {
    app.globalData.token = ''
    app.globalData.userInfo = null
    app.globalData.role = ''
  }
  wx.showToast({ title: msg || '登录已过期，请重新登录', icon: 'none', duration: 1500 })
  setTimeout(() => {
    kickingToLogin = false
    wx.reLaunch({ url: '/pages/login/login' })
  }, 800)
}

function buildUrl(url, data, method) {
  if (method !== 'GET') return config.BASE_URL + url
  const keys = Object.keys(data || {}).filter((k) => data[k] !== undefined && data[k] !== null && data[k] !== '')
  if (!keys.length) return config.BASE_URL + url
  const qs = keys.map((k) => k + '=' + encodeURIComponent(data[k])).join('&')
  return config.BASE_URL + url + '?' + qs
}

/**
 * @param {Object} options
 * @param {String} options.url     接口路径，如 /waybill/list
 * @param {String} options.method  GET / POST
 * @param {Object} options.data    请求参数
 * @param {Boolean} options.loading 是否展示 loading
 * @param {Boolean} options.silent  是否静默（不弹错误提示）
 * @returns {Promise<any>} resolve 时直接给业务 data
 */
function request(options) {
  const opt = options || {}
  const method = (opt.method || 'GET').toUpperCase()
  const data = opt.data || {}
  const loading = opt.loading !== false

  if (loading) wx.showLoading({ title: '加载中', mask: true })

  const done = () => {
    if (loading) wx.hideLoading()
  }
  const fail = (msg) => {
    if (!opt.silent) {
      wx.showToast({ title: msg || '请求失败', icon: 'none' })
    }
  }

  if (config.USE_MOCK) {
    return mock.dispatch(opt.url, method, data).then(
      (res) => {
        done()
        if (res && res.code === 200) return res.data
        const msg = (res && res.message) || '接口返回异常'
        fail(msg)
        return Promise.reject(res)
      },
      (err) => {
        done()
        fail((err && err.message) || 'mock 请求异常')
        return Promise.reject(err)
      }
    )
  }

  return new Promise((resolve, reject) => {
    wx.request({
      url: buildUrl(opt.url, data, method),
      method: method,
      data: data,
      header: {
        'Content-Type': 'application/json',
        Authorization: 'Bearer ' + ((getApp() && getApp().globalData.token) || '')
      },
      timeout: 10000,
      success: (res) => {
        done()
        const body = res.data || {}
        const code = body.code || 0
        if (res.statusCode === 200 && code === 200) {
          resolve(body.data)
        } else if (code === 401 || res.statusCode === 401) {
          kickToLogin(body.message)
          reject(body)
        } else {
          fail(body.message || '请求失败(' + res.statusCode + ')')
          reject(body)
        }
      },
      fail: (err) => {
        done()
        fail('网络异常，请检查服务是否已启动')
        reject(err)
      }
    })
  })
}

const get = (url, data, extra) => request(Object.assign({ url, method: 'GET', data }, extra || {}))
const post = (url, data, extra) => request(Object.assign({ url, method: 'POST', data }, extra || {}))
const put = (url, data, extra) => request(Object.assign({ url, method: 'PUT', data }, extra || {}))

module.exports = { request, get, post, put }
