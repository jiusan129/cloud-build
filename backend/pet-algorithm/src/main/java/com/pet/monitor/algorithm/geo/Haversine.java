package com.pet.monitor.algorithm.geo;

/**
 * 球面距离计算（Haversine 公式）。
 * 城市内配送点间距只有几百米，直接按经纬度差算平面距离会有几米的误差，
 * 用 Haversine 更稳妥，也便于论文里写清公式。
 */
public final class Haversine {

    /** 地球平均半径（米） */
    private static final double EARTH_RADIUS_M = 6_371_008.8;

    private Haversine() {
    }

    public static double distanceMeters(double lat1, double lng1, double lat2, double lng2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * EARTH_RADIUS_M * Math.asin(Math.min(1.0, Math.sqrt(a)));
    }

    public static double distanceMeters(GeoPoint a, GeoPoint b) {
        return distanceMeters(a.getLat(), a.getLng(), b.getLat(), b.getLng());
    }

    /** 整条轨迹的累计里程（米），与 waybill.distance_total 对账用 */
    public static double pathLengthMeters(java.util.List<GeoPoint> points) {
        double sum = 0;
        for (int i = 1; i < points.size(); i++) {
            sum += distanceMeters(points.get(i - 1), points.get(i));
        }
        return sum;
    }
}
