package com.pet.monitor.algorithm.eta;

/**
 * 车速的兜底口径 —— 线性外推与卡尔曼共用，避免两个模型各写一套、慢慢跑偏。
 *
 * <p>原来两个模型都是 `max(速度, 20)`，等于对所有低速场景统一假设「车还能跑 20km/h」：
 * 实际 8km/h 的拥堵被算成 2.5 倍效率，剩余时间直接砍掉六成。
 * 但把地板简单降到 8 又会在「车完全停住」时算出几小时的 ETA。
 *
 * <p>这两种情形本来就不该用同一条规则：
 * <ul>
 *   <li><b>有测量值</b>（最近采样点速度 &gt; 0）：信测量 —— 车真的在走，慢就是慢，
 *       只保留一个极低地板防止除零；</li>
 *   <li><b>没有测量值</b>（采样点全是 0 或还没有采样）：别假装在堵车 ——
 *       停着车的时候「还剩 46km」并不等于「要开 4.6 小时」，
 *       按正常巡航速度估更接近司机与用户的心理预期，也让 ETA 不会因为一次装卸停留而爆炸。</li>
 * </ul>
 */
final class SpeedFloor {

    /** 有测量时的最低可信车速（km/h），只用于防止除零与天文数字 */
    static final double MIN_MEASURED_KMH = 8.0;

    /** 完全没有测量（全 0 速 / 无采样）时假定的巡航车速（km/h） */
    static final double DEFAULT_CRUISE_KMH = 30.0;

    private SpeedFloor() {
    }

    static double of(double measuredKmh) {
        if (measuredKmh <= 0) {
            return DEFAULT_CRUISE_KMH;
        }
        return Math.max(measuredKmh, MIN_MEASURED_KMH);
    }
}
