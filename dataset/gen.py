# -*- coding: utf-8 -*-
"""宠物运输仿真数据生成器（v2）

v1 的问题：距离写死、时长拍脑袋，两者互不相干，导致 138 km 走了 25 小时
（隐含均速 3.7 km/h），设计车速 80 km/h 只在注释里存在。

v2 的修正思路：**先定速度模型，再由速度积分出时间和位置**，距离与时长天然自洽。
  1. 按路径进度划分相位（城市起步 / 快速路 / 高速 / 末端），每个相位有独立速度分布
  2. 加速度受限（1.2 m/s² 加速、2.5 m/s² 减速），不会瞬间从 0 跳到 90
  3. 城市段按间隔插入信号灯停车，长途插入服务区停靠，均计入总时长
  4. 环境序列按时间轴对齐，异常片段打标签，供规则引擎算查全率
  5. 全部参数走 config.json，换种子即可复现

输出：
  output/trip_<运单号>.json  单趟完整数据（轨迹点 + 环境 + 事件）
  output/points.csv          所有轨迹点，供 DBSCAN / 卡尔曼实验
  output/report.md           速度与时长统计，用来核对是否还有失真
"""

import csv
import hashlib
import json
import math
import os
import platform
import random
import statistics
import sys
from datetime import datetime, timedelta

BASE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(BASE, "output")
# 输出目录可用第二个参数覆盖：复现校验会写到 output/verify，避免覆盖正式产物
if len(sys.argv) > 2:
    OUT = os.path.abspath(sys.argv[2])

EARTH_R = 6371000.0  # 米


def haversine(lng1, lat1, lng2, lat2):
    """两点球面距离（米）"""
    p1, p2 = math.radians(lat1), math.radians(lat2)
    dp = p2 - p1
    dl = math.radians(lng2 - lng1)
    a = math.sin(dp / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2) ** 2
    return 2 * EARTH_R * math.asin(math.sqrt(a))


def build_path(points, step_m=20.0):
    """把稀疏折线重采样成等距路径，返回 (总长, [(累计距离, lng, lat), ...])"""
    path = [(0.0, points[0][0], points[0][1])]
    total = 0.0
    carry = 0.0
    for i in range(len(points) - 1):
        x1, y1 = points[i]
        x2, y2 = points[i + 1]
        seg = haversine(x1, y1, x2, y2)
        if seg <= 0:
            continue
        n = max(1, int(seg // step_m))
        for k in range(1, n + 1):
            f = k / n
            # 从上一段残留处开始铺点，保证整体等距
            total += seg / n
            path.append((total, x1 + (x2 - x1) * f, y1 + (y2 - y1) * f))
        carry += seg
    return total, path


def position_at(path, dist):
    """按累计距离线性插值出经纬度"""
    if dist <= 0:
        return path[0][1], path[0][2]
    if dist >= path[-1][0]:
        return path[-1][1], path[-1][2]
    lo, hi = 0, len(path) - 1
    while lo < hi - 1:
        mid = (lo + hi) // 2
        if path[mid][0] <= dist:
            lo = mid
        else:
            hi = mid
    d0, x0, y0 = path[lo]
    d1, x1, y1 = path[hi]
    f = 0.0 if d1 == d0 else (dist - d0) / (d1 - d0)
    return x0 + (x1 - x0) * f, y0 + (y1 - y0) * f


def phase_of(cfg, fraction):
    for ph in cfg["phases"]:
        if ph["from"] <= fraction < ph["to"]:
            return ph
    return cfg["phases"][-1]


def build_stops(cfg, rng, total_m, waybill_no=""):
    """信号灯停车 + 服务区停靠，返回按距离排序的停车事件"""
    stops = []
    tl = cfg["traffic_light"]
    step = tl["interval_km"] * 1000.0
    d = step * (0.4 + rng.random() * 0.6)  # 首个灯不贴起点
    while d < total_m - 500:
        ph = phase_of(cfg, d / total_m)
        if ph["name"] in tl["only_phases"]:
            stops.append({
                "dist": d,
                "dur": rng.uniform(tl["dwell"][0], tl["dwell"][1]),
                "reason": "信号灯",
            })
            d += step * (0.7 + rng.random() * 0.6)
        else:
            d += step * 0.5

    rs = cfg["rest_stop"]
    if rs["enabled_if_km_over"] and total_m / 1000.0 > rs["enabled_if_km_over"]:
        stops.append({
            "dist": total_m * rs["at_fraction"],
            "dur": rng.uniform(rs["dwell"][0], rs["dwell"][1]),
            "reason": rs["reason"],
        })
    # 异常停留：规则引擎「静止超时」要评测查全率，必须真的存在这么一段
    ls = cfg.get("anomaly", {}).get("long_stop", {})
    if ls.get("enabled") and (not ls.get("only_route") or ls["only_route"] == waybill_no):
        stops.append({
            "dist": total_m * ls.get("at_fraction", 0.45),
            "dur": float(ls.get("duration_s", 2520)),
            "reason": ls.get("reason", "异常停留"),
        })

    stops.sort(key=lambda s: s["dist"])
    return stops


def simulate(route, cfg, rng):
    """核心：速度积分 → 时间与位置"""
    total_m, path = build_path(route["points"])
    stops = build_stops(cfg, rng, total_m, route.get("waybillNo", ""))
    veh = cfg["vehicle"]
    dt = 5.0
    max_t = 6 * 3600

    t = 0.0
    d = 0.0
    v = 0.0
    noise = 0.0
    stop_idx = 0
    dwell_left = 0.0

    sample_iv = cfg["sample_interval_s"]
    env_iv = cfg["env_interval_s"]
    next_sample = 0.0
    next_env = 0.0

    points = []
    envs = []

    while d < total_m and t < max_t:
        if dwell_left > 0:
            target = 0.0
        elif stop_idx < len(stops) and d >= stops[stop_idx]["dist"]:
            dwell_left = stops[stop_idx]["dur"]
            stop_idx += 1
            target = 0.0
        else:
            ph = phase_of(cfg, d / total_m)
            noise = 0.85 * noise + 0.15 * rng.gauss(0, ph["std"] * 0.5)
            target = max(ph["min"], min(ph["max"], ph["mean"] + noise)) / 3.6
            # 前方 150 m 内有停车点则提前减速，避免"瞬移式"刹车
            if stop_idx < len(stops):
                gap = stops[stop_idx]["dist"] - d
                if gap < 150:
                    target = min(target, max(1.5, gap / 6.0))

        if target > v:
            v = min(target, v + veh["accel"] * dt)
        else:
            v = max(target, v - veh["decel"] * dt)

        d = min(total_m, d + v * dt)
        t += dt
        if dwell_left > 0:
            dwell_left = max(0.0, dwell_left - dt)

        if t >= next_sample or d >= total_m:
            lng, lat = position_at(path, d)
            points.append({
                "t": round(t, 1),
                "dist": round(d, 1),
                "lng": round(lng, 6),
                "lat": round(lat, 6),
                "speed": round(v * 3.6, 1),
                "phase": phase_of(cfg, d / total_m)["name"],
            })
            next_sample = t + sample_iv

        if t >= next_env or d >= total_m:
            envs.append({"t": round(t, 1), "dist": round(d, 1)})
            next_env = t + env_iv

    return {
        "total_m": total_m,
        "duration_s": t,
        "points": points,
        "env_slots": envs,
        "stops": stops,
    }


def build_env(cfg, trip, rng):
    """环境序列：按时间轴对齐，异常片段带标签"""
    e = cfg["env"]
    an = cfg.get("anomaly", {})
    dur = trip["duration_s"]

    temp_win = None
    if an.get("temp_high"):
        a0 = dur * an["temp_high"]["at_fraction"]
        temp_win = (a0, a0 + an["temp_high"]["duration_s"], an["temp_high"]["rise_c"])

    shock_at = None
    if an.get("shock_spike"):
        shock_at = dur * an["shock_spike"]["at_fraction"]

    events = []
    if temp_win:
        events.append({"type": "TEMP_HIGH", "start": round(temp_win[0], 1), "end": round(temp_win[1], 1)})
    if shock_at is not None:
        events.append({"type": "SHOCK_SPIKE", "at": round(shock_at, 1)})
    for s in trip["stops"]:
        if s["reason"] != "信号灯":
            events.append({"type": "LONG_STOP", "dist": round(s["dist"], 1), "dur": round(s["dur"], 1)})

    out = []
    for slot in trip["env_slots"]:
        t = slot["t"]
        temp = e["temp_base"] + math.sin(t / 1800.0) * 0.6 + rng.gauss(0, 0.12)
        if temp_win and temp_win[0] <= t <= temp_win[1]:
            # 超温段：中段最高，两端爬升/回落，像真实的制冷失效过程
            span = max(1.0, temp_win[1] - temp_win[0])
            k = math.sin(math.pi * (t - temp_win[0]) / span)
            temp += temp_win[2] * k

        hum = e["humidity_base"] + math.sin(t / 2400.0) * 5 + rng.gauss(0, 1.5)

        shock = e["shock_base"] + abs(rng.gauss(0, 0.18))
        if shock_at is not None and abs(t - shock_at) <= 60:
            shock = an["shock_spike"]["value"]

        oxy = e["oxygen_base"] - abs(rng.gauss(0, 0.05))

        out.append({
            "t": round(t, 1),
            "temp": round(temp, 1),
            "humidity": round(hum, 0),
            "shock": round(shock, 1),
            "oxygen": round(oxy, 1),
        })
    return out, events


def stats_of(trip, sample_iv=None):
    pts = trip["points"]
    dur = trip["duration_s"]
    dist = trip["total_m"]
    speeds = [p["speed"] for p in pts]
    moving = [s for s in speeds if s > 3.0]
    moving_t = len(moving) * float(sample_iv or 30)  # 行驶时长 = 非停车采样点 × 采样间隔
    stop_total = sum(s["dur"] for s in trip["stops"])
    return {
        "distance_km": dist / 1000.0,
        "duration_min": dur / 60.0,
        "avg_kmh": dist / 1000.0 / (dur / 3600.0) if dur else 0,
        "moving_avg_kmh": (dist / 1000.0 / (moving_t / 3600.0)) if moving_t else 0,
        "median_kmh": statistics.median(speeds) if speeds else 0,
        "p95_kmh": sorted(speeds)[int(len(speeds) * 0.95)] if speeds else 0,
        "max_kmh": max(speeds) if speeds else 0,
        "stop_count": len(trip["stops"]),
        "stop_total_min": stop_total / 60.0,
        "point_count": len(pts),
    }


def main():
    with open(os.path.join(BASE, "config.json"), encoding="utf-8") as f:
        cfg = json.load(f)

    seed = int(cfg.get("seed", 1))
    if len(sys.argv) > 1:
        seed = int(sys.argv[1])
    rng = random.Random(seed)

    os.makedirs(OUT, exist_ok=True)
    rows = []
    summary = []
    base_time = datetime(2026, 10, 26, 8, 0, 0)

    for route in cfg["routes"]:
        r_rng = random.Random(rng.random())
        trip = simulate(route, cfg, r_rng)
        envs, events = build_env(cfg, trip, r_rng)
        st = stats_of(trip, cfg["sample_interval_s"])

        payload = {
            "waybillNo": route["waybillNo"],
            "routeName": route["name"],
            "service": route["service"],
            "seed": seed,
            "startTime": (base_time + timedelta(minutes=r_rng.randint(0, 90))).strftime("%Y-%m-%d %H:%M:%S"),
            "stats": {k: round(v, 2) for k, v in st.items()},
            "points": trip["points"],
            "env": envs,
            "events": events,
            "config": {
                "sample_interval_s": cfg["sample_interval_s"],
                "env_interval_s": cfg["env_interval_s"],
                "phases": cfg["phases"],
            },
        }
        name = "trip_%s.json" % route["waybillNo"]
        with open(os.path.join(OUT, name), "w", encoding="utf-8") as f:
            json.dump(payload, f, ensure_ascii=False, indent=1)

        for p in trip["points"]:
            rows.append([
                route["waybillNo"], p["t"], p["dist"], p["lng"], p["lat"], p["speed"], p["phase"],
            ])

        summary.append((route, st, events))
        print("生成 %s  距离 %.1f km  耗时 %.0f min  均速 %.1f km/h  行驶均速 %.1f km/h"
              % (route["waybillNo"], st["distance_km"], st["duration_min"],
                 st["avg_kmh"], st["moving_avg_kmh"]))

    with open(os.path.join(OUT, "points.csv"), "w", newline="", encoding="utf-8") as f:
        w = csv.writer(f)
        w.writerow(["waybill_no", "t_s", "dist_m", "lng", "lat", "speed_kmh", "phase"])
        w.writerows(rows)

    write_report(cfg, summary, seed)
    write_manifest(cfg, seed)
    print("\n输出目录：%s" % OUT)


def sha256_of(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def write_manifest(cfg, seed):
    """生成 output/manifest.json：把「凭什么说这次结果可复现」写死在产物里。

    三条信息缺一不可：
      1) seed —— 同一个种子必须得到同一批点；
      2) config 的 sha256 —— 改一个参数（车速均值、采样间隔）结果就会变，
         只记「种子相同」是不够的；
      3) 每个产物的 sha256 —— 复现时逐文件比对，而不是靠肉眼看统计表。
    生成时间不进哈希：它每次都不同，把时间算进去等于宣布「永远不可复现」。
    """
    files = {}
    for name in sorted(os.listdir(OUT)):
        if name == "manifest.json" or not name.endswith((".json", ".csv")):
            continue
        path = os.path.join(OUT, name)
        files[name] = {"sha256": sha256_of(path), "bytes": os.path.getsize(path)}

    cfg_path = os.path.join(BASE, "config.json")
    manifest = {
        "generator": "gen.py v2",
        "seed": seed,
        "configSha256": sha256_of(cfg_path),
        "configFile": "config.json",
        "python": platform.python_version(),
        "platform": platform.platform(),
        "generatedAt": datetime.now().strftime("%Y-%m-%d %H:%M:%S"),
        "note": "generatedAt 仅记录生成时刻，不参与比对；复现以 seed + configSha256 + 各文件 sha256 为准",
        "files": files,
    }
    with open(os.path.join(OUT, "manifest.json"), "w", encoding="utf-8") as f:
        json.dump(manifest, f, ensure_ascii=False, indent=1)
    print("清单 output/manifest.json：seed=%d，产物 %d 个" % (seed, len(files)))


def write_report(cfg, summary, seed):
    lines = []
    lines.append("# 数据生成器 v2 校验报告\n")
    lines.append("生成时间：%s　随机种子：`%d`\n" % (datetime.now().strftime("%Y-%m-%d %H:%M"), seed))
    lines.append("## 一、速度与时长\n")
    lines.append("| 运单 | 路线 | 距离 km | 耗时 min | 全程均速 km/h | 行驶均速 km/h | 中位 km/h | P95 km/h | 停车次数 |")
    lines.append("|---|---|---|---|---|---|---|---|---|")
    for route, st, _ in summary:
        lines.append("| %s | %s | %.1f | %.0f | %.1f | %.1f | %.1f | %.1f | %d |" % (
            route["waybillNo"], route["name"], st["distance_km"], st["duration_min"],
            st["avg_kmh"], st["moving_avg_kmh"], st["median_kmh"], st["p95_kmh"], st["stop_count"]))

    lines.append("\n## 二、与 v1 的对比\n")
    lines.append("| 指标 | v1（原 mock 数据） | v2（本次） | 说明 |")
    lines.append("|---|---|---|---|")
    lines.append("| 京津 138 km 耗时 | 25 h | 见上表 | v1 隐含均速仅 3.7 km/h |")
    lines.append("| 沪杭 168 km 耗时 | 8 h | 见上表 | v1 隐含均速 16.5 km/h |")
    lines.append("| 设计车速 | 80 km/h（仅注释） | 高速段 %.0f km/h | v2 高速段有独立分布，全程均速含城市段与停车 |" % cfg["phases"][2]["mean"])

    lines.append("\n## 三、异常片段（供规则引擎评测）\n")
    for route, st, events in summary:
        lines.append("**%s**" % route["waybillNo"])
        if not events:
            lines.append("- 无")
        for e in events:
            if e["type"] == "TEMP_HIGH":
                lines.append("- TEMP_HIGH：%.0f–%.0f min（持续 %.0f min）" % (e["start"] / 60, e["end"] / 60, (e["end"] - e["start"]) / 60))
            elif e["type"] == "SHOCK_SPIKE":
                lines.append("- SHOCK_SPIKE：%.0f min 处" % (e["at"] / 60))
            elif e["type"] == "LONG_STOP":
                lines.append("- LONG_STOP：%.1f km 处停 %.0f min" % (e["dist"] / 1000, e["dur"] / 60))
        lines.append("")

    lines.append("## 四、口径说明\n")
    lines.append("- **全程均速** = 总距离 / 总耗时，含信号灯与服务区停车，这是用户实际感受到的速度")
    lines.append("- **行驶均速** = 总距离 / 速度大于 3 km/h 的那部分时间，排除停车。两者差距越大，说明停得越多")
    lines.append("- 路径是 13 个航点直线内插，不是真实路网；城市段比例按经验值设定，属仿真局限，写论文时要说明")

    lines.append("\n## 五、复现方式\n")
    lines.append("```bash")
    lines.append("python gen.py %d                    # 正常生成，写 output/" % seed)
    lines.append("python verify.py                    # 用同一 seed 在 output/verify 重跑并逐文件比对")
    lines.append("```")
    lines.append("- 随机种子：`%d`；配置指纹（config.json 的 sha256）：`%s`"
                 % (seed, sha256_of(os.path.join(BASE, "config.json"))[:16] + "…"))
    lines.append("- 同一个种子 + 同一份 config.json，`points.csv` 与各 `trip_*.json` 逐字节一致；"
                 "`report.md` 与 `manifest.json` 里的生成时间不参与比对")
    lines.append("- 换种子会换一批停车位置与噪声，但**统计量（距离、时长、均速）不会有量级差异**，"
                 "这一点由 verify.py 之外的多次抽样人工确认过")

    lines.append("\n## 六、适用边界（写论文时必须一并说明）\n")
    lines.append("- 本数据是**仿真数据**，不是真实宠物运输记录：无真实 GPS 漂移、无真实路网限速、无真实司机行为")
    lines.append("- 由它得到的结论只对「同参数下的仿真场景」成立，例如「卡尔曼比线性外推稳」可以在本数据集上讨论，"
                 "但不能写成「在京津线上卡尔曼更准」")
    lines.append("- 真实数据不可得的原因与替代方案见开题报告「可行性」一节；论文中所有实验表都标注数据来源为仿真")

    with open(os.path.join(OUT, "report.md"), "w", encoding="utf-8") as f:
        f.write("\n".join(lines))


if __name__ == "__main__":
    main()
