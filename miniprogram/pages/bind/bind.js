// pages/bind/bind 员工身份绑定（管理员后台录入工号 → 微信首次绑定）
const http = require('../../utils/request')
const auth = require('../../utils/auth')
const config = require('../../utils/config')

Page({
  data: {
    workNo: '',
    bindCode: '',
    submitting: false,
    errMsg: '',
    isMock: config.USE_MOCK,
    showDemo: config.SHOW_DEMO,
    samples: [
      { workNo: 'DRV-0231', code: '231231', name: '王强', role: '司机端' },
      { workNo: 'CS-008', code: '880088', name: '陈静', role: '客服端' },
      { workNo: 'ADM-001', code: '110001', name: '赵明', role: '管理员端' }
    ]
  },

  onWorkNo(e) {
    this.setData({ workNo: e.detail.value, errMsg: '' })
  },

  onCode(e) {
    this.setData({ bindCode: e.detail.value, errMsg: '' })
  },

  // 演示：一键填入样例工号
  fill(e) {
    const s = this.data.samples[e.currentTarget.dataset.index]
    if (!s) return
    this.setData({ workNo: s.workNo, bindCode: s.code, errMsg: '' })
  },

  // 绑定前必须拿到微信 openid：没授权过就先静默 wx.login
  ensureOpenid() {
    const cached = auth.getOpenid()
    if (cached) return Promise.resolve(cached)
    return new Promise((resolve, reject) => {
      wx.login({
        success: (res) => {
          if (!res.code) {
            reject(new Error('获取微信登录凭证失败'))
            return
          }
          http
            .post('/auth/wxlogin', { code: res.code }, { loading: false, silent: true })
            .then((data) => {
              if (data.openid) auth.setOpenid(data.openid)
              resolve(data.openid || '')
            })
            .catch(reject)
        },
        fail: () => reject(new Error('微信授权失败，请重试'))
      })
    })
  },

  submit() {
    if (this.data.submitting) return
    const workNo = (this.data.workNo || '').trim()
    const bindCode = (this.data.bindCode || '').trim()
    if (!workNo) {
      this.setData({ errMsg: '请输入工号' })
      return
    }
    if (!bindCode) {
      this.setData({ errMsg: '请输入绑定码' })
      return
    }

    this.setData({ submitting: true, errMsg: '' })
    this.ensureOpenid()
      .then((openid) =>
        http.post(
          '/auth/bind',
          { workNo: workNo, bindCode: bindCode, openid: openid },
          { loading: false, silent: true }
        )
      )
      .then((data) => {
        const app = getApp()
        const session = { token: data.token, role: data.role, user: data.user }
        if (app && app.applySession) {
          app.applySession(session)
        } else {
          auth.setSession(session)
        }
        const meta = auth.getRoleMeta(data.role)
        wx.showToast({ title: '绑定成功 · ' + meta.name, icon: 'success', duration: 900 })
        setTimeout(() => {
          wx.reLaunch({ url: auth.homeOf(data.role) })
        }, 800)
      })
      .catch((err) => {
        this.setData({
          submitting: false,
          errMsg: (err && err.message) || '绑定失败，请确认工号与绑定码'
        })
      })
  }
})
