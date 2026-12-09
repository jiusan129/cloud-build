#!/usr/bin/env bash
# 从本地库导出 ETA 回测用的轨迹 CSV（截断到首次到达全程里程的那一点）
# 用法：bash export.sh
set -e
cd "$(dirname "$0")"

MYSQL_BIN="${MYSQL_BIN:-/d/dev/mysql-8.4.13-winx64/bin/mysql}"
DB_HOST="${DB_HOST:-127.0.0.1}"
DB_PORT="${DB_PORT:-3308}"
DB_USER="${DB_USER:-root}"
DB_PASS="${DB_PASSWORD:-265511}"
DB_NAME="${DB_NAME:-pet_transport}"

TARGETS="${*:-1 6}"

for wb in $TARGETS; do
  "$MYSQL_BIN" -u"$DB_USER" -p"$DB_PASS" -h"$DB_HOST" -P"$DB_PORT" -B -N -e "
    SELECT t.seq, t.mileage, t.speed
    FROM track_point t
    JOIN (
      SELECT MIN(seq) AS last_seq FROM track_point
      WHERE waybill_id=$wb
        AND mileage >= (SELECT distance_total FROM waybill WHERE id=$wb)
    ) m ON t.seq <= m.last_seq
    WHERE t.waybill_id=$wb
    ORDER BY t.seq;" "$DB_NAME" 2>/dev/null > "waybill_$wb.csv"
  echo "waybill_$wb.csv: $(wc -l < "waybill_$wb.csv") 行"
done
echo "完成。接着按 README 的 javac / java 两步跑回测。"
