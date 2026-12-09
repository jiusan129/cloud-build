// pages/about/about 关于页
const config = require('../../utils/config')

Page({
  data: {
    version: config.VERSION,
    env: config.ENV,
    tech: [
      { k: '前端', v: '微信小程序原生（WXML / WXSS / JS）' },
      { k: '后端', v: 'Spring Boot 3.2.5 · Java 17' },
      { k: '持久化', v: 'MySQL 8 · MyBatis-Plus 3.5.6' },
      { k: '缓存', v: 'Redis' },
      { k: '鉴权', v: 'JWT' },
      { k: '接口文档', v: 'Knife4j' },
      { k: '算法', v: 'DBSCAN 停留点识别 · 卡尔曼滤波 · 规则引擎' },
      { k: '基础路径', v: '/api/v1' }
    ],
    // 从首页迁移过来的算法说明，答辩讲解实现时用这一页
    algos: [
      {
        tag: '数据挖掘',
        name: 'DBSCAN 停留点识别',
        desc: '从 GPS 序列中聚类出服务区停靠、装卸货等停留事件，用于区分「在途行驶」与「停留作业」两类状态。'
      },
      {
        tag: '状态估计',
        name: '卡尔曼滤波 ETA',
        desc: '融合历史路段速度与实时定位，对预计到达时间做递推修正，抑制单点定位噪声带来的抖动。'
      },
      {
        tag: '规则判定',
        name: '规则引擎告警',
        desc: '温度超标、剧烈震动、静止超时、路线偏航等规则组合判定，命中即生成告警工单并通知客服。'
      }
    ]
  }
})
