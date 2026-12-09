package com.pet.monitor.algorithm.geo;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 折线工具的最小验证。
 * 阈值都留了 10% 左右的余量：等距圆柱投影本身有千分之一量级的误差，
 * 测试里卡到米级只会让用例变成「测投影实现」而不是「测业务正确性」。
 */
class PolylineTest {

    /** 北京 → 廊坊 → 天津，模拟一条带拐点的规划路径 */
    private static final double[][] ROUTE = {
            {39.9042, 116.4074},
            {39.5378, 116.6835},
            {39.0842, 117.2009}
    };

    @Test
    @DisplayName("折线长度 = 各段大圆距离之和")
    void lengthEqualsSumOfLegs() {
        double expect = Haversine.distanceMeters(39.9042, 116.4074, 39.5378, 116.6835)
                + Haversine.distanceMeters(39.5378, 116.6835, 39.0842, 117.2009);
        assertEquals(expect, Polyline.lengthMeters(ROUTE), 1.0);
    }

    @Test
    @DisplayName("折线上的点距离为 0，正北偏 0.01 度约 1.1 公里")
    void distanceToPathOnAndOff() {
        double onLine = Polyline.distanceToPathMeters(39.9042, 116.4074, ROUTE);
        assertTrue(onLine < 1.0, "起点应在折线上，实际 " + onLine + " 米");

        // 垂直距离要用东西向的线段来测：ROUTE 第一段是东北—西南走向，
        // 正北偏 0.01 度投到线段法向上只有 1113×sin30° ≈ 557 米，测不出「1 度≈111 公里」
        double[][] eastWest = {{39.9000, 116.4000}, {39.9000, 116.8000}};
        double off = Polyline.distanceToPathMeters(39.9100, 116.6000, eastWest);
        assertTrue(off > 1050 && off < 1180, "正北偏 0.01 度应≈1113 米，实际 " + off);

        // 真实路线只验证「偏离 1 公里能用」这个量级
        double midLat = (39.9042 + 39.5378) / 2 + 0.01;
        double midLng = (116.4074 + 116.6835) / 2;
        double real = Polyline.distanceToPathMeters(midLat, midLng, ROUTE);
        assertTrue(real > 500 && real < 700, "斜向线段上北偏 0.01 度应≈557 米，实际 " + real);
    }

    @Test
    @DisplayName("垂足落在线段外时按端点算，不按无限长直线算")
    void distanceBeyondEndUsesNearestEndpoint() {
        // 从天津继续往东南走 0.2 度，已经越过终点
        double lat = 39.0842 - 0.2;
        double lng = 117.2009 + 0.2;
        double got = Polyline.distanceToPathMeters(lat, lng, ROUTE);
        double toEnd = Haversine.distanceMeters(lat, lng, 39.0842, 117.2009);
        assertTrue(Math.abs(got - toEnd) < 500,
                "越过终点后应等于到终点的距离 " + toEnd + "，实际 " + got);
    }

    @Test
    @DisplayName("按里程取点：0 是起点，总长是终点，中间点在折线上")
    void pointAtMetersEndsAndMiddle() {
        double len = Polyline.lengthMeters(ROUTE);

        double[] start = Polyline.pointAtMeters(ROUTE, 0);
        assertEquals(39.9042, start[0], 1e-6);
        assertEquals(116.4074, start[1], 1e-6);

        double[] end = Polyline.pointAtMeters(ROUTE, len);
        assertEquals(39.0842, end[0], 1e-4);
        assertEquals(117.2009, end[1], 1e-4);

        // 超过总长要夹到终点，不能外推
        double[] over = Polyline.pointAtMeters(ROUTE, len * 3);
        assertEquals(end[0], over[0], 1e-9);

        // 任意取一点，它到折线的距离必须约等于 0
        double[] mid = Polyline.pointAtMeters(ROUTE, len * 0.5);
        double d = Polyline.distanceToPathMeters(mid[0], mid[1], ROUTE);
        assertTrue(d < 200, "插值点应在折线上，实际偏离 " + d + " 米");
    }

    @Test
    @DisplayName("最近节点下标：靠近廊坊时返回 1")
    void nearestVertex() {
        assertEquals(1, Polyline.nearestVertexIndex(39.54, 116.68, ROUTE));
        assertEquals(2, Polyline.nearestVertexIndex(39.09, 117.20, ROUTE));
    }

    @Test
    @DisplayName("空折线不抛异常")
    void emptyPath() {
        assertTrue(Double.isNaN(Polyline.distanceToPathMeters(39.9, 116.4, new double[][]{})));
        assertEquals(null, Polyline.pointAtMeters(new double[][]{}, 100));
        assertEquals(0.0, Polyline.lengthMeters(null), 1e-9);
    }
}
