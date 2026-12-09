import com.pet.monitor.algorithm.eta.EtaInput;
import com.pet.monitor.algorithm.eta.EtaResult;
import com.pet.monitor.algorithm.eta.FusionEtaModel;
import com.pet.monitor.algorithm.eta.HistoryEtaModel;
import com.pet.monitor.algorithm.eta.KalmanEtaModel;
import com.pet.monitor.algorithm.eta.LinearEtaModel;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * ETA 三模型 + 融合的离线回测（论文第 4 章误差数据）。
 *
 * 输入：一行一个采样点 `seq mileage(米) speed(km/h)`，直接来自 track_point 表，
 *       已按「首次到达全程里程」截断，避免把到站后的静止重复点算进去。
 *
 * 时间轴重建：仿真环境下 track_point.reported_at 是加速的（一轮 tick 走数公里），
 * 直接拿它当时间会算出几百分钟的假误差。这里改用「区间里程 ÷ 区间车速」重建行驶时间：
 *     dt(k→k+1) = Δd / v(k,k+1)，速度取相邻两点均值并夹到 ≥20km/h，
 * 于是「真实剩余时间」= 从 k 到终点的重建时长之和。这样量纲和真实跑车一致，
 * 误差单位就是分钟，换真实 GPS 数据时不需要改代码。
 *
 * 历史模型基线：不拿本单自身的总时长（那等于自己预测自己），而是用同线路
 * 另一张已完成运单的重建总时长，做「跨运单」评估。
 *
 * 用法：
 *   java -cp <algorithm-classes>:<本目录> EtaBacktest waybill_1.csv 137 out
 *   参数依次为 轨迹 CSV、历史基线总时长(分钟)、输出目录
 */
public class EtaBacktest {

    /** 与 EtaService.buildInput 保持一致：均速取最近 6 个正值采样点 */
    private static final int AVG_WINDOW = 6;
    /** 与三个模型内部的车速下限一致，重建时间轴时也用它兜底，避免停车段算出无穷大 */
    private static final double MIN_SPEED = 20.0;

    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            System.err.println("用法: EtaBacktest <track.csv> <historyTotalMin> <outDir> [tag]");
            System.exit(2);
        }
        Path csv = Paths.get(args[0]);
        double historyTotalMin = Double.parseDouble(args[1]);
        Path outDir = Paths.get(args[2]);
        String tag = args.length > 3 ? args[3] : stripExt(csv.getFileName().toString());

        List<double[]> rows = readCsv(csv); // {seq, mileageM, speedKmh}
        if (rows.size() < 3) {
            System.err.println("采样点太少（" + rows.size() + "），无法回测");
            System.exit(3);
        }

        int n = rows.size();
        double[] dist = new double[n];
        double[] speed = new double[n];
        for (int i = 0; i < n; i++) {
            dist[i] = rows.get(i)[1];
            speed[i] = rows.get(i)[2];
        }

        // 重建时间轴：segMin[i] = 第 i 点到第 i+1 点用了多少分钟
        double[] segMin = new double[n];
        double totalMin = 0;
        for (int i = 0; i < n - 1; i++) {
            double dKm = (dist[i + 1] - dist[i]) / 1000.0;
            double v = (speed[i] + speed[i + 1]) / 2.0;
            v = Math.max(v, MIN_SPEED);
            segMin[i] = dKm / v * 60.0;
            totalMin += segMin[i];
        }
        // actualRemain[i] = 从第 i 点开到终点还要多少分钟
        double[] actualRemain = new double[n];
        double acc = 0;
        for (int i = n - 1; i >= 0; i--) {
            actualRemain[i] = acc;
            acc += segMin[i];
        }

        LinearEtaModel linear = new LinearEtaModel();
        KalmanEtaModel kalman = new KalmanEtaModel();
        HistoryEtaModel history = new HistoryEtaModel();
        FusionEtaModel fusion = new FusionEtaModel();

        Files.createDirectories(outDir);
        Path samples = outDir.resolve("samples_" + tag + ".csv");
        try (PrintWriter pw = new PrintWriter(Files.newBufferedWriter(samples, StandardCharsets.UTF_8))) {
            pw.println("k,remain_km,actual_min,linear_min,kalman_min,history_min,fusion_min,"
                    + "ae_linear,ae_kalman,ae_history,ae_fusion");

            List<Double> series = new ArrayList<>();
            double totalKm = (dist[n - 1]) / 1000.0;
            for (int k = 0; k < n - 1; k++) {
                // 与服务端一致：只把正值速度纳入均速与滤波序列
                if (speed[k] > 0) {
                    series.add(speed[k]);
                }
                if (series.isEmpty()) {
                    continue; // 还没上报过有效车速，跳过（服务端此时也拿不到有效均值）
                }
                List<Double> recent = series.size() <= AVG_WINDOW
                        ? series
                        : series.subList(series.size() - AVG_WINDOW, series.size());
                double avg = recent.stream().mapToDouble(Double::doubleValue).average().orElse(0);

                double remainKm = Math.max(0, totalKm - dist[k] / 1000.0);
                double doneKm = dist[k] / 1000.0;
                EtaInput in = new EtaInput(remainKm, doneKm, avg, historyTotalMin, series);

                EtaResult rLinear = linear.predict(in);
                EtaResult rKalman = kalman.predict(in);
                EtaResult rHistory = history.predict(in);
                List<EtaResult> three = new ArrayList<>();
                three.add(rLinear);
                three.add(rKalman);
                three.add(rHistory);
                EtaResult rFusion = fusion.fuse(three);

                double act = actualRemain[k];
                pw.printf(Locale.ROOT, "%d,%.2f,%.2f,%.2f,%.2f,%.2f,%.2f,%.2f,%.2f,%.2f,%.2f%n",
                        k, remainKm, act,
                        rLinear.getRemainMin(), rKalman.getRemainMin(),
                        rHistory.getRemainMin(), rFusion.getRemainMin(),
                        Math.abs(rLinear.getRemainMin() - act),
                        Math.abs(rKalman.getRemainMin() - act),
                        Math.abs(rHistory.getRemainMin() - act),
                        Math.abs(rFusion.getRemainMin() - act));
            }
        }

        // 汇总指标：MAE / RMSE / MAPE
        List<String[]> mrows = new ArrayList<>();
        List<Double> lA = new ArrayList<>();
        List<Double> kA = new ArrayList<>();
        List<Double> hA = new ArrayList<>();
        List<Double> fA = new ArrayList<>();
        List<Double> actual = new ArrayList<>();
        try (BufferedReader br = Files.newBufferedReader(samples, StandardCharsets.UTF_8)) {
            String line = br.readLine(); // 表头
            while ((line = br.readLine()) != null) {
                String[] c = line.split(",");
                actual.add(Double.parseDouble(c[2]));
                lA.add(Double.parseDouble(c[7]));
                kA.add(Double.parseDouble(c[8]));
                hA.add(Double.parseDouble(c[9]));
                fA.add(Double.parseDouble(c[10]));
            }
        }

        String[] names = {"linear(线性外推)", "kalman(卡尔曼滤波)", "history(历史均值)", "fusion(加权融合)"};
        List<List<Double>> all = new ArrayList<>();
        all.add(lA);
        all.add(kA);
        all.add(hA);
        all.add(fA);

        System.out.println("=== ETA 离线回测 " + tag + " ===");
        System.out.printf(Locale.ROOT, "样本点数 %d，评估步数 %d，重建全程 %.1f 分钟，历史基线 %.1f 分钟%n",
                n, actual.size(), totalMin, historyTotalMin);
        System.out.println("模型\tMAE(分)\tRMSE(分)\tMAPE(%)\t样本数");
        for (int m = 0; m < 4; m++) {
            double[] s = metrics(all.get(m), actual);
            mrows.add(new String[]{
                    names[m],
                    String.format(Locale.ROOT, "%.2f", s[0]),
                    String.format(Locale.ROOT, "%.2f", s[1]),
                    String.format(Locale.ROOT, "%.2f", s[2]),
                    String.valueOf((int) s[3])
            });
            System.out.printf(Locale.ROOT, "%s\t%.2f\t%.2f\t%.2f\t%d%n", names[m], s[0], s[1], s[2], (int) s[3]);
        }

        Path summary = outDir.resolve("metrics_" + tag + ".csv");
        try (PrintWriter pw = new PrintWriter(Files.newBufferedWriter(summary, StandardCharsets.UTF_8))) {
            pw.println("model,mae_min,rmse_min,mape_pct,samples");
            for (String[] r : mrows) {
                pw.println(String.join(",", r));
            }
        }
        System.out.println("明细: " + samples.toAbsolutePath());
        System.out.println("汇总: " + summary.toAbsolutePath());
    }

    /** @return {MAE, RMSE, MAPE, 有效样本数}；MAPE 跳过实际剩余 < 10 分钟的样本，避免贴近终点时比例失真 */
    private static double[] metrics(List<Double> ae, List<Double> actual) {
        double sum = 0;
        double sq = 0;
        double mape = 0;
        int mapeN = 0;
        for (int i = 0; i < ae.size(); i++) {
            double e = ae.get(i);
            sum += e;
            sq += e * e;
            if (actual.get(i) >= 10) {
                mape += e / actual.get(i) * 100.0;
                mapeN++;
            }
        }
        int n = ae.size();
        double mae = n == 0 ? 0 : sum / n;
        double rmse = n == 0 ? 0 : Math.sqrt(sq / n);
        double mp = mapeN == 0 ? 0 : mape / mapeN;
        return new double[]{mae, rmse, mp, n};
    }

    private static List<double[]> readCsv(Path p) throws IOException {
        List<double[]> rows = new ArrayList<>();
        try (BufferedReader br = Files.newBufferedReader(p, StandardCharsets.UTF_8)) {
            String line;
            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("seq")) {
                    continue;
                }
                String[] c = line.split("[,\\t]");
                if (c.length < 3) {
                    continue;
                }
                rows.add(new double[]{
                        Double.parseDouble(c[0].trim()),
                        Double.parseDouble(c[1].trim()),
                        Double.parseDouble(c[2].trim())
                });
            }
        }
        return rows;
    }

    private static String stripExt(String s) {
        int i = s.lastIndexOf('.');
        return i > 0 ? s.substring(0, i) : s;
    }
}
