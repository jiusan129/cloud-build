"""在线自适应定权：只用「当前步之前」的误差来调权重，检验能否逼近该单的最优模型。

策略：
  prior  —— 固定 0.2/0.5/0.3（现网），作为无历史时的起点
  inv    —— 逆累计误差加权：w_i ∝ 1/(mean_abs_err_i + eps)
  invD   —— 上一版加指数遗忘（近期误差权重更高），alpha=0.7
  oracle —— 每步取该单事后最优（下界，不可能达到）

关键：第 k 步只用 [warmup, k-1] 的误差，不碰第 k 步真值，无泄漏。
"""
import csv
import math
import os

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "out")
WARMUP = 3
KEYS = ("linear", "kalman", "history")
PRIOR = (0.2, 0.5, 0.3)
EPS = 2.0          # 误差平滑项（分钟）：避免早期 1~2 个样本就让权重极端化
MIN_ERR = 0.5      # 单模型误差下限，防止除零与「一步封神」


def load(name):
    rows = []
    with open(os.path.join(OUT, name), encoding="utf-8") as f:
        for r in csv.DictReader(f):
            rows.append({k: float(r[k + "_min"]) for k in ("actual",) + KEYS})
    return rows[WARMUP:]


def mae(pairs):
    return sum(abs(x - y) for x, y in pairs) / len(pairs)


def run(rows, mode, alpha=0.7):
    pairs = []
    # 累计绝对误差（指数遗忘形式：err = alpha*err + ae）
    acc = {k: 0.0 for k in KEYS}
    wsum = 0.0
    for r in rows:
        if mode == "prior" or wsum <= 0:
            w = PRIOR
        elif mode in ("inv", "invD"):
            errs = []
            for k in KEYS:
                e = acc[k] / wsum if mode == "inv" else acc[k]
                errs.append(max(e, MIN_ERR))
            inv = [1.0 / (e + EPS) for e in errs]
            s = sum(inv)
            w = tuple(i / s for i in inv)
        elif mode == "oracle":
            e = [abs(r[k] - r["actual"]) for k in KEYS]
            i = e.index(min(e))
            w = tuple(1.0 if j == i else 0.0 for j in range(3))
        pred = sum(wi * r[k] for wi, k in zip(w, KEYS))
        pairs.append((pred, r["actual"]))
        # 更新累计误差（本步真值只用于更新，不参与本步预测）
        for k in KEYS:
            ae = abs(r[k] - r["actual"])
            acc[k] = alpha * acc[k] + ae if mode == "invD" else acc[k] + ae
        wsum = alpha * wsum + 1 if mode == "invD" else wsum + 1
    return pairs


data = {n: load(n) for n in ("samples_wb1.csv", "samples_wb6.csv")}
print("== 在线自适应定权（仅用历史步，无泄漏）==\n")
agg = {m: [] for m in ("prior", "inv", "invD", "oracle")}
for n, rows in data.items():
    print(f"  [{n[8:11]}] {len(rows)} 步")
    for m in ("prior", "inv", "invD", "oracle"):
        p = run(rows, m)
        agg[m] += p
        print(f"     {m:7s} MAE={mae(p):6.2f}  RMSE={math.sqrt(sum((x-y)**2 for x,y in p)/len(p)):6.2f}")
    print()

print("== 汇总（52 步）==")
for m, p in agg.items():
    print(f"  {m:7s} MAE={mae(p):6.2f}  RMSE={math.sqrt(sum((x-y)**2 for x,y in p)/len(p)):6.2f}")
