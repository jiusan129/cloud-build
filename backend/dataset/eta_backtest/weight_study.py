"""融合权重方案对比：固定权重 vs 逆误差加权 vs 约束最小二乘（留一交叉验证）

数据来自 dataset/eta_backtest/out/samples_*.csv（每行一个采样点的三模型预测与真值）。
评估口径与论文第 4 章一致：剔除每条运单前 3 个采样点（预热期）。
"""
import csv
import itertools
import math
import os

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "out")
WARMUP = 3
KEYS = ("linear", "kalman", "history")


def load(name):
    rows = []
    with open(os.path.join(OUT, name), encoding="utf-8") as f:
        for r in csv.DictReader(f):
            rows.append({k: float(r[k + "_min"]) if k + "_min" in r else float(r[k])
                         for k in ("actual",) + KEYS})
    return rows[WARMUP:]


def mae(preds, actuals):
    return sum(abs(p - a) for p, a in zip(preds, actuals)) / len(actuals)


def rmse(preds, actuals):
    return math.sqrt(sum((p - a) ** 2 for p, a in zip(preds, actuals)) / len(actuals))


def blend(rows, w):
    preds = [sum(wi * r[k] for wi, k in zip(w, KEYS)) for r in rows]
    return preds, [r["actual"] for r in rows]


def fit_lsq(rows):
    """非负、和为 1 的权重网格搜索（步长 0.02，够细且不会被局部噪声带偏）"""
    best, best_err = None, float("inf")
    steps = [i / 50 for i in range(51)]
    for a in steps:
        for b in steps:
            c = 1 - a - b
            if c < -1e-9:
                continue
            w = (a, b, max(0.0, c))
            p, t = blend(rows, w)
            err = sum((x - y) ** 2 for x, y in zip(p, t))
            if err < best_err:
                best, best_err = w, err
    return best


def inverse_mae_weights(rows):
    per_model = [mae([r[k] for r in rows], [r["actual"] for r in rows]) for k in KEYS]
    inv = [1.0 / max(m, 1e-6) for m in per_model]
    s = sum(inv)
    return tuple(i / s for i in inv), per_model


data = {n: load(n) for n in ("samples_wb1.csv", "samples_wb6.csv")}
print(f"评估步数：wb1={len(data['samples_wb1.csv'])}  wb6={len(data['samples_wb6.csv'])}")
print()

# 单模型基准
print("== 单模型（预热期已剔除）==")
for n, rows in data.items():
    line = "  ".join(f"{k}={mae([r[k] for r in rows], [r['actual'] for r in rows]):5.2f}"
                     for k in KEYS)
    print(f"  {n[8:11]:4s} {line}")

print()
print("== 留一交叉验证：用另一张单定权重，在本单评估 ==")
total_fixed, total_inv, total_lsq, total_oracle = [], [], [], []
for n in data:
    other = [k for k in data if k != n][0]
    rows, rows_o = data[n], data[other]

    w_fixed = (0.2, 0.5, 0.3)  # 线性/卡尔曼/历史 —— 现网顺序
    w_inv, mae_o = inverse_mae_weights(rows_o)
    w_lsq = fit_lsq(rows_o)

    res = {}
    for tag, w in (("固定0.2/0.5/0.3", w_fixed), ("逆误差加权", w_inv), ("约束最小二乘", w_lsq)):
        p, t = blend(rows, w)
        res[tag] = (mae(p, t), rmse(p, t), w)

    best_single = min(mae([r[k] for r in rows], [r["actual"] for r in rows]) for k in KEYS)

    print(f"\n  [{n[8:11]}] 定权来源={other[8:11]}")
    if w_inv is not None:
        print(f"    逆误差加权权重 = linear {w_inv[0]:.3f} / kalman {w_inv[1]:.3f} / history {w_inv[2]:.3f}")
    print(f"    约束最小二乘权重 = linear {w_lsq[0]:.3f} / kalman {w_lsq[1]:.3f} / history {w_lsq[2]:.3f}")
    for tag, (m, r_, w) in res.items():
        print(f"    {tag:14s} MAE={m:6.2f}  RMSE={r_:6.2f}")
    print(f"    {'最优单模型(oracle)':14s} MAE={best_single:6.2f}")

    p, t = blend(rows, w_fixed); total_fixed += [(x, y) for x, y in zip(p, t)]
    p, t = blend(rows, w_inv);   total_inv += [(x, y) for x, y in zip(p, t)]
    p, t = blend(rows, w_lsq);   total_lsq += [(x, y) for x, y in zip(p, t)]

print("\n== 汇总（52 步合并）==")
for tag, pairs in (("固定0.2/0.5/0.3", total_fixed), ("逆误差加权", total_inv), ("约束最小二乘", total_lsq)):
    p = [x for x, _ in pairs]; t = [y for _, y in pairs]
    print(f"  {tag:14s} MAE={mae(p, t):6.2f}  RMSE={rmse(p, t):6.2f}")
