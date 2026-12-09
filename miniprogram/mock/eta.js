// mock/eta.js ETA 三模型对比结果（毕业设计算法实验用）
// 三个模型的实现分别位于后端 eta 模块：
// linear  - 线性外推（已走里程 / 平均速度）
// history - 同线路历史均值（已签收运单实测均速）
// kalman  - 卡尔曼滤波状态估计
const util = require('../utils/util')

const base = Date.now()
// 预测到达时刻 = 当前时刻 + 剩余分钟，避免把演示日期写死成 2026-10-26
const at = (min) => util.formatTime(new Date(base + min * 60 * 1000), 'YYYY-MM-DD HH:mm')

const byWaybill = {
  PT202610260001: {
    waybillNo: 'PT202610260001',
    remainDistanceKm: 46.0,
    actualArrive: null,
    models: [
      {
        key: 'linear',
        name: '线性外推',
        eta: at(68),
        remainMin: 68,
        maeMin: 4.25,
        confidence: 0.72,
        desc: '按最近 30 分钟平均车速直接外推剩余里程'
      },
      {
        key: 'history',
        name: '历史均值',
        eta: at(84),
        remainMin: 84,
        maeMin: 5.88,
        confidence: 0.81,
        desc: '取同线路已签收运单的实测均速，按剩余里程折算'
      },
      {
        key: 'kalman',
        name: '卡尔曼滤波',
        eta: at(76),
        remainMin: 76,
        maeMin: 4.53,
        confidence: 0.89,
        desc: '以速度为状态量做递推估计，抑制定位噪声'
      }
    ],
    fusion: {
      eta: at(77),
      remainMin: 77,
      note:
        '加权融合（线性 0.2 / 卡尔曼 0.5 / 历史 0.3），离线回测 MAE 4.69 分钟。' +
        '融合不追求单模型最优，换的是跨运单的稳定性'
    }
  }
}

module.exports = { byWaybill }
