// components/metric-card 环境指标卡：温度 / 湿度 / 震动 / 氧气
Component({
  properties: {
    label: { type: String, value: '' },
    value: { type: null, value: '--' },
    unit: { type: String, value: '' },
    // ok 正常 | warn 预警 | danger 超标 | none 无数据
    state: { type: String, value: 'ok' },
    hint: { type: String, value: '' }
  },
  data: {
    color: '#1F2329'
  },
  observers: {
    state: function (state) {
      const map = { ok: '#1F2329', warn: '#FF8800', danger: '#F54A45', none: '#B7BBC0' }
      this.setData({ color: map[state] || '#1F2329' })
    }
  }
})
