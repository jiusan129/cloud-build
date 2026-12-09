// pages/eta/eta ETA 三模型对比（毕业设计算法实验展示）
const http = require('../../utils/request')
const util = require('../../utils/util')

Page({
  data: {
    waybillNo: '',
    result: null,
    models: [],
    bestKey: '',
    loading: true
  },

  onLoad(options) {
    this.setData({ waybillNo: options.waybillNo || '' })
    this.loadData()
  },

  loadData() {
    return http
      .get('/eta/compare', { waybillNo: this.data.waybillNo }, { loading: false })
      .then((r) => {
        const models = (r.models || []).map((m) =>
          Object.assign({}, m, {
            confPercent: Math.round(m.confidence * 100),
            // 误差条宽度：以三者中最大 MAE 为基准
            maeWidth: 0
          })
        )
        const maxMae = Math.max.apply(null, models.map((m) => m.maeMin))
        models.forEach((m) => {
          m.maeWidth = Math.round((m.maeMin / maxMae) * 100)
        })
        // MAE 最小者为最优
        let best = models[0]
        models.forEach((m) => {
          if (m.maeMin < best.maeMin) best = m
        })
        this.setData({
          result: r,
          models: models,
          bestKey: best ? best.key : '',
          loading: false
        })
      })
      .catch(() => this.setData({ loading: false }))
  },

  goWaybill() {
    wx.navigateTo({ url: '/pages/waybill/detail/detail?id=' + this.data.result.waybillNo })
  }
})
