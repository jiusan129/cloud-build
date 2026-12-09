package com.pet.monitor.algorithm.eta;

import java.util.ArrayList;
import java.util.List;

/**
 * 加权融合：把三个基模型的预测按权重合成一个值。
 *
 * <p>权重默认 0.2（线性）/ 0.5（卡尔曼）/ 0.3（历史），但**不再写死在计算里** ——
 * 调用方可以传入自己算好的权重（{@link #fuse(List, double[])}），
 * 页面上的说明与这里用的是同一组数字，不会出现「注释说一套、代码算另一套」。
 *
 * <p>为什么不做成「固定权重最省事」：离线回测（dataset/eta_backtest）显示
 * 最优模型会随运单翻转 —— 运单 1 上历史均值 MAE 2.35 最好，线性外推 5.62 最差；
 * 运单 6 上恰好反过来（线性 3.39、历史 8.08）。固定权重只能在两者之间取折中，
 * 换一组权重（哪怕是用另一张单最优地拟合出来的）都会在目标单上变差，
 * 所以这里保留「可注入权重」的口子，而不是把某一组数字焊死。
 *
 * <p>{@link #inverseErrorWeights} 给出的是按误差倒数的加权方案：
 * 误差越小权重越大，且带平滑项，避免早期只有一两个样本时权重被拉到极端。
 * 离线验证（同一批 52 个评估步）：MAE 4.69 → 4.00，两张单都改善，没有靠单边赢。
 */
public class FusionEtaModel {

    /** 默认权重：线性 / 卡尔曼 / 历史，与 {@link #KEY_ORDER} 同序 */
    public static final double[] DEFAULT_WEIGHTS = {0.2, 0.5, 0.3};

    /** 权重与结果的对应顺序，外部传数组时按这个顺序解释 */
    public static final String[] KEY_ORDER = {"linear", "kalman", "history"};

    /** 单模型误差下限（分钟）：防止某步误差为 0 时权重被除成无穷 */
    private static final double MIN_ERR_MIN = 0.5;

    /** 误差平滑项（分钟）：误差 2 分钟与 1 分钟不该差一倍权重 */
    private static final double ERR_SMOOTH_MIN = 2.0;

    /** @param results 三个基模型的预测结果 */
    public EtaResult fuse(List<EtaResult> results) {
        return fuse(results, DEFAULT_WEIGHTS);
    }

    /**
     * 按给定权重融合。
     *
     * @param weights 与 {@link #KEY_ORDER} 同序的权重；不足 3 个或为 null 时退回默认权重。
     *                权重不必归一到 1 —— 内部按「实际匹配到的权重之和」归一化，
     *                这样某个基模型缺失时，剩下的模型会按原比例补上，而不是被当成 0 拉低结果。
     */
    public EtaResult fuse(List<EtaResult> results, double[] weights) {
        double[] w = (weights == null || weights.length < KEY_ORDER.length) ? DEFAULT_WEIGHTS : weights;
        double weightedSum = 0;
        double weightTotal = 0;
        double confSum = 0;
        List<String> used = new ArrayList<>();
        for (EtaResult r : results) {
            int idx = indexOf(r.getModelKey());
            if (idx < 0) {
                continue;
            }
            double wi = Math.max(0, w[idx]);
            if (wi <= 0) {
                continue;
            }
            weightedSum += wi * r.getRemainMin();
            confSum += wi * r.getConfidence();
            weightTotal += wi;
            used.add(r.getModelKey());
        }
        // 一个都没匹配上：退化为等权平均，总比返回 0（等于说「马上就到」）强
        if (weightTotal <= 0) {
            for (EtaResult r : results) {
                weightedSum += r.getRemainMin();
                confSum += r.getConfidence();
            }
            weightTotal = Math.max(1, results.size());
        }
        return new EtaResult("fusion", "加权融合", weightedSum / weightTotal,
                Math.min(0.95, confSum / weightTotal));
    }

    /**
     * 按各基模型的历史误差做逆比加权：w_i ∝ 1 / (MAE_i + 平滑项)。
     * 误差越小权重越大；某个模型误差远高于其它时，权重会自然趋近 0 而不必手写阈值。
     *
     * @param mae 依次为 线性 / 卡尔曼 / 历史 的平均绝对误差（分钟），负数按下限处理
     * @return 和为 1 的权重数组，顺序同 {@link #KEY_ORDER}
     */
    public static double[] inverseErrorWeights(double... mae) {
        double[] w = new double[KEY_ORDER.length];
        if (mae == null || mae.length < KEY_ORDER.length) {
            return DEFAULT_WEIGHTS.clone();
        }
        double sum = 0;
        for (int i = 0; i < KEY_ORDER.length; i++) {
            double err = Math.max(mae[i], MIN_ERR_MIN);
            w[i] = 1.0 / (err + ERR_SMOOTH_MIN);
            sum += w[i];
        }
        for (int i = 0; i < w.length; i++) {
            w[i] /= sum;
        }
        return w;
    }

    private int indexOf(String key) {
        for (int i = 0; i < KEY_ORDER.length; i++) {
            if (KEY_ORDER[i].equals(key)) {
                return i;
            }
        }
        return -1;
    }
}
