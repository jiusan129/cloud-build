# -*- coding: utf-8 -*-
"""复现校验：用同一 seed 在 output/verify 重跑一次，逐文件比对 sha256。

为什么要有这个脚本：论文里写「生成器可控可复现」，靠嘴说没用。
答辩时被问「你换个时间再跑一遍，结果一样吗」，当场跑一次、当场比哈希，才算证据。

比对口径：
  · points.csv 与 trip_*.json 必须逐字节一致；
  · manifest.json / report.md 含生成时间，不参与比对；
  · config.json 的 sha256 必须与清单里记录的一致 —— 参数改过就不叫「复现」了。

用法：
    python verify.py            # 读 output/manifest.json 里的 seed 重跑
    python verify.py 20261201   # 指定 seed
"""

import json
import os
import subprocess
import sys

BASE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(BASE, "output")
VERIFY = os.path.join(OUT, "verify")


def sha256_of(path):
    import hashlib
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def main():
    manifest_path = os.path.join(OUT, "manifest.json")
    if not os.path.exists(manifest_path):
        print("找不到 output/manifest.json，请先执行：python gen.py")
        return 2
    with open(manifest_path, encoding="utf-8") as f:
        manifest = json.load(f)

    seed = int(sys.argv[1]) if len(sys.argv) > 1 else int(manifest["seed"])
    if seed != int(manifest["seed"]):
        print("⚠ 指定 seed=%d 与清单记录的 %d 不同，下面的差异属预期（说明换种子会换结果）"
              % (seed, manifest["seed"]))

    cfg_now = sha256_of(os.path.join(BASE, "config.json"))
    if cfg_now != manifest["configSha256"]:
        print("✗ config.json 已改动（现在 %s…，清单记录 %s…），这不是复现，是换了实验条件"
              % (cfg_now[:12], manifest["configSha256"][:12]))
        return 2

    os.makedirs(VERIFY, exist_ok=True)
    print("重跑生成器：seed=%d → output/verify" % seed)
    rc = subprocess.call([sys.executable, os.path.join(BASE, "gen.py"), str(seed), VERIFY])
    if rc != 0:
        print("✗ 生成器退出码 %d" % rc)
        return 2

    ok, bad = 0, []
    for name, meta in manifest["files"].items():
        path = os.path.join(VERIFY, name)
        if not os.path.exists(path):
            bad.append((name, "缺失"))
            continue
        h = sha256_of(path)
        if h == meta["sha256"]:
            ok += 1
        else:
            bad.append((name, "哈希不同"))

    print("\n比对结果：一致 %d 个，不一致 %d 个" % (ok, len(bad)))
    for name, why in bad:
        print("  ✗ %s：%s" % (name, why))
    if bad:
        print("结论：本次与 output/ 的产物不一致，请检查 seed 与 config.json 是否被改过")
        return 1
    print("结论：同一 seed + 同一 config.json 下产物逐字节一致，复现成立")
    return 0


if __name__ == "__main__":
    sys.exit(main())
