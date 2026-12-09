package com.pet.monitor.algorithm.cluster;

import com.pet.monitor.algorithm.geo.GeoPoint;
import com.pet.monitor.algorithm.geo.Haversine;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** DBSCAN 停留点识别的最小验证：两簇 + 一个离群点，聚类结果应正好是 2 簇、离群点不算簇 */
class DbscanTest {

    /** 以基准点为中心，按「北偏东」的米级偏移造一个点 */
    private static GeoPoint at(int seq, double baseLng, double baseLat, double dNorthM, double dEastM, long minute) {
        double dLat = dNorthM / 111_320.0;
        double dLng = dEastM / (111_320.0 * Math.cos(Math.toRadians(baseLat)));
        return new GeoPoint(seq, baseLng + dLng, baseLat + dLat, minute * 60_000L);
    }

    @Test
    @DisplayName("服务区停留：5 个漂移点在 200m 内聚成一簇，行驶中的点被排除")
    void shouldClusterStopPoints() {
        double lng = 117.1210;
        double lat = 39.5801;
        List<GeoPoint> points = new ArrayList<>();
        // 服务区停留：5 个点都在中心 120m 内漂移
        points.add(at(1, lng, lat, 0, 0, 0));
        points.add(at(2, lng, lat, 60, 40, 6));
        points.add(at(3, lng, lat, -50, 70, 12));
        points.add(at(4, lng, lat, 80, -30, 18));
        points.add(at(5, lng, lat, 20, -80, 24));
        // 行驶中的点：相距 3km，不应被并进簇
        points.add(at(6, lng, lat, 3000, 0, 30));
        points.add(at(7, lng, lat, 6000, 0, 36));

        List<GeoCluster> clusters = Dbscan.cluster(points, 200.0, 3);

        assertEquals(1, clusters.size(), "只应识别出 1 个停留点");
        GeoCluster c = clusters.get(0);
        assertEquals(5, c.size());
        assertTrue(c.getRadiusM() < 200, "簇半径应在 200m 邻域内");
        assertEquals(24 * 60, c.durationSeconds(), "停留时长应为首末点差 24 分钟");
        assertTrue(Math.abs(c.getCenterLat() - lat) < 0.01, "中心纬度应贴合停留位置");
    }

    @Test
    @DisplayName("一路畅通：只有零星漂移点，不足 minPts 不产生停留点")
    void shouldReturnEmptyWhenNoStop() {
        double lng = 116.4074;
        double lat = 39.9042;
        List<GeoPoint> points = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            points.add(at(i + 1, lng, lat, i * 4000, 0, i * 10));
        }
        assertTrue(Dbscan.cluster(points, 200.0, 3).isEmpty());
    }

    @Test
    @DisplayName("Haversine 距离与已知量级对齐（京津 ~110km）")
    void haversineShouldMatchRealDistance() {
        double d = Haversine.distanceMeters(39.9042, 116.4074, 39.0842, 117.2008);
        assertTrue(d > 100_000 && d < 130_000, "北京到天津约 110km，实际=" + d);
    }
}
