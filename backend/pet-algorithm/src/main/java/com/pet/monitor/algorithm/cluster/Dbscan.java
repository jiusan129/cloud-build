package com.pet.monitor.algorithm.cluster;

import com.pet.monitor.algorithm.geo.GeoPoint;
import com.pet.monitor.algorithm.geo.Haversine;

import java.util.ArrayList;
import java.util.List;

/**
 * 停留点识别 —— 密度聚类 DBSCAN。
 *
 * 为什么不用「连续 N 个点速度 < 5km/h」这种规则：
 * GPS 漂移会让静止的车辆看起来在半径几十米内乱跳，速度也不会稳定归零，
 * 规则法要么漏判（阈值定松）要么误判（阈值定紧），而 DBSCAN 只看空间密度，
 * 对漂移天然不敏感，还能顺带把簇的半径算出来当停留精度指标。
 *
 * 参数含义：
 *   epsilonM 邻域半径（米）——GPS 漂移量级，实测取 200m 合适
 *   minPts   邻域内最少点数——取 3，少于 3 个点不足以判定「停住了」
 *
 * 复杂度 O(n²)：一单跨城运输也就几十到几百个点，没必要上 R-tree。
 */
public final class Dbscan {

    private Dbscan() {
    }

    /** 未归簇、也未判为噪声的标记 */
    private static final int UNVISITED = -1;
    /** 噪声点标记 */
    private static final int NOISE = -2;

    public static List<GeoCluster> cluster(List<GeoPoint> points, double epsilonM, int minPts) {
        List<GeoCluster> clusters = new ArrayList<>();
        if (points == null || points.size() < minPts) {
            return clusters;
        }
        int n = points.size();
        int[] labels = new int[n];
        for (int i = 0; i < n; i++) {
            labels[i] = UNVISITED;
        }
        int clusterId = 0;
        for (int i = 0; i < n; i++) {
            if (labels[i] != UNVISITED) {
                continue;
            }
            List<Integer> neighbors = neighborsOf(points, i, epsilonM);
            if (neighbors.size() < minPts) {
                labels[i] = NOISE;
                continue;
            }
            // 以核心点 i 扩张出一个簇
            labels[i] = clusterId;
            List<Integer> seeds = new ArrayList<>(neighbors);
            for (int k = 0; k < seeds.size(); k++) {
                int idx = seeds.get(k);
                if (labels[idx] == NOISE) {
                    // 边界点：是别的簇的噪声，但落在本簇邻域内 → 收进来
                    labels[idx] = clusterId;
                }
                if (labels[idx] != UNVISITED) {
                    continue;
                }
                labels[idx] = clusterId;
                List<Integer> sub = neighborsOf(points, idx, epsilonM);
                if (sub.size() >= minPts) {
                    for (Integer s : sub) {
                        if (!seeds.contains(s)) {
                            seeds.add(s);
                        }
                    }
                }
            }
            clusters.add(buildCluster(points, labels, clusterId));
            clusterId++;
        }
        return clusters;
    }

    private static List<Integer> neighborsOf(List<GeoPoint> points, int idx, double epsilonM) {
        List<Integer> list = new ArrayList<>();
        GeoPoint p = points.get(idx);
        for (int j = 0; j < points.size(); j++) {
            if (Haversine.distanceMeters(p, points.get(j)) <= epsilonM) {
                list.add(j);
            }
        }
        return list;
    }

    private static GeoCluster buildCluster(List<GeoPoint> points, int[] labels, int clusterId) {
        List<GeoPoint> members = new ArrayList<>();
        for (int i = 0; i < labels.length; i++) {
            if (labels[i] == clusterId) {
                members.add(points.get(i));
            }
        }
        members.sort((a, b) -> Long.compare(a.getEpochMilli(), b.getEpochMilli()));
        double sumLng = 0;
        double sumLat = 0;
        long min = Long.MAX_VALUE;
        long max = Long.MIN_VALUE;
        for (GeoPoint p : members) {
            sumLng += p.getLng();
            sumLat += p.getLat();
            min = Math.min(min, p.getEpochMilli());
            max = Math.max(max, p.getEpochMilli());
        }
        double cLng = sumLng / members.size();
        double cLat = sumLat / members.size();
        double radius = 0;
        for (GeoPoint p : members) {
            radius = Math.max(radius, Haversine.distanceMeters(cLat, cLng, p.getLat(), p.getLng()));
        }
        return new GeoCluster(members, cLng, cLat, radius, min, max);
    }
}
