package com.pet.monitor.algorithm.geo;

/**
 * 折线几何工具：判断「车离规划路线有多远」、以及「沿路线走了 X 米后在哪」。
 *
 * 用途只有两个，但都绕不开：
 *   1) OFF_ROUTE 判定 —— 取最新轨迹点到规划折线的最短距离；
 *   2) 遥测仿真 —— 按已行驶里程在规划折线上插值出坐标，车才会沿着路走而不是抄直线。
 *
 * 坐标系约定：数组元素是 {lat, lng}，与 {@link Haversine#distanceMeters} 的参数顺序一致；
 * 而 GeoPoint 用的是 lng/lat，别混用。
 *
 * 距离用「以查询点为原点的等距圆柱投影」算平面点线距离：
 * 跨城折线单段上百公里时，投影带来的相对误差在 0.1% 量级，
 * 相对 1 公里的告警阈值完全够用；换成球面大圆公式反而让代码难以解释，
 * 论文里也不好画图。真要更高精度，应换成「局部 ENU + 逐段大圆」的实现。
 */
public final class Polyline {

    /** 每度纬度对应的米数（WGS84 平均值），经度按 cos(lat) 收缩 */
    private static final double M_PER_DEG_LAT = 111_320.0;

    private Polyline() {
    }

    /** 折线总长（米），逐段 Haversine 累加 */
    public static double lengthMeters(double[][] path) {
        if (path == null || path.length < 2) {
            return 0;
        }
        double sum = 0;
        for (int i = 0; i < path.length - 1; i++) {
            sum += Haversine.distanceMeters(path[i][0], path[i][1], path[i + 1][0], path[i + 1][1]);
        }
        return sum;
    }

    /**
     * 点到折线的最短距离（米）。折线为空返回 NaN，只有一个点时退化为点到点距离。
     */
    public static double distanceToPathMeters(double lat, double lng, double[][] path) {
        if (path == null || path.length == 0) {
            return Double.NaN;
        }
        if (path.length == 1) {
            return Haversine.distanceMeters(lat, lng, path[0][0], path[0][1]);
        }
        double best = Double.MAX_VALUE;
        for (int i = 0; i < path.length - 1; i++) {
            double d = distanceToSegmentMeters(lat, lng,
                    path[i][0], path[i][1], path[i + 1][0], path[i + 1][1]);
            if (d < best) {
                best = d;
            }
        }
        return best;
    }

    /**
     * 点到线段的最短距离（米）。垂足落在线段外时取较近端点，
     * 这一步不能省：跨城路线拐点处如果只算「到无限长直线」的距离，
     * 车已经开过拐点几十公里还会被判成「在线附近」。
     */
    public static double distanceToSegmentMeters(double pLat, double pLng,
                                                 double aLat, double aLng,
                                                 double bLat, double bLng) {
        double cos = Math.cos(Math.toRadians((aLat + bLat) / 2));
        double px = metro(pLng, cos);
        double py = pLat * M_PER_DEG_LAT;
        double ax = metro(aLng, cos);
        double ay = aLat * M_PER_DEG_LAT;
        double bx = metro(bLng, cos);
        double by = bLat * M_PER_DEG_LAT;

        double dx = bx - ax;
        double dy = by - ay;
        double len2 = dx * dx + dy * dy;
        double t = len2 == 0 ? 0 : ((px - ax) * dx + (py - ay) * dy) / len2;
        t = Math.max(0, Math.min(1, t));
        double cx = ax + t * dx;
        double cy = ay + t * dy;
        return Math.hypot(px - cx, py - cy);
    }

    /**
     * 沿折线走 meters 米后的坐标，返回 {lat, lng}。
     * 超出范围自动夹到起点/终点，调用方不用自己判边界。
     */
    public static double[] pointAtMeters(double[][] path, double meters) {
        if (path == null || path.length == 0) {
            return null;
        }
        if (path.length == 1) {
            return new double[]{path[0][0], path[0][1]};
        }
        double left = Math.max(0, meters);
        for (int i = 0; i < path.length - 1; i++) {
            double seg = Haversine.distanceMeters(path[i][0], path[i][1],
                    path[i + 1][0], path[i + 1][1]);
            if (left <= seg || i == path.length - 2) {
                double t = seg <= 0 ? 0 : Math.min(1, left / seg);
                return new double[]{
                        path[i][0] + (path[i + 1][0] - path[i][0]) * t,
                        path[i][1] + (path[i + 1][1] - path[i][1]) * t};
            }
            left -= seg;
        }
        double[] last = path[path.length - 1];
        return new double[]{last[0], last[1]};
    }

    /** 折线上离给定点最近的那个「节点」下标（不是垂足），用于告警文案里说明最近途经点 */
    public static int nearestVertexIndex(double lat, double lng, double[][] path) {
        if (path == null || path.length == 0) {
            return -1;
        }
        int best = 0;
        double bestD = Double.MAX_VALUE;
        for (int i = 0; i < path.length; i++) {
            double d = Haversine.distanceMeters(lat, lng, path[i][0], path[i][1]);
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        return best;
    }

    /** 经度→米，按参考纬度收缩 */
    private static double metro(double lng, double cosLat) {
        return lng * M_PER_DEG_LAT * cosLat;
    }
}
