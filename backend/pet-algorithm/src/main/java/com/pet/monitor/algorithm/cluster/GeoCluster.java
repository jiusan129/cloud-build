package com.pet.monitor.algorithm.cluster;

import com.pet.monitor.algorithm.geo.GeoPoint;

import java.util.List;

/**
 * DBSCAN 聚出来的一簇：即一个「停留点」候选。
 * centroid 取簇内均值；radiusM 是簇内点到中心的最大距离，用来判断是不是真的停在一个点上。
 */
public class GeoCluster {

    private final List<GeoPoint> points;
    private final double centerLng;
    private final double centerLat;
    private final double radiusM;
    private final long startMilli;
    private final long endMilli;

    public GeoCluster(List<GeoPoint> points, double centerLng, double centerLat, double radiusM,
                      long startMilli, long endMilli) {
        this.points = points;
        this.centerLng = centerLng;
        this.centerLat = centerLat;
        this.radiusM = radiusM;
        this.startMilli = startMilli;
        this.endMilli = endMilli;
    }

    public List<GeoPoint> getPoints() {
        return points;
    }

    public int size() {
        return points.size();
    }

    public double getCenterLng() {
        return centerLng;
    }

    public double getCenterLat() {
        return centerLat;
    }

    public double getRadiusM() {
        return radiusM;
    }

    public long getStartMilli() {
        return startMilli;
    }

    public long getEndMilli() {
        return endMilli;
    }

    /** 停留时长（秒）= 末点 - 首点 */
    public long durationSeconds() {
        return Math.max(0, (endMilli - startMilli) / 1000);
    }
}
