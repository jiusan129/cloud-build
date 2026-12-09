package com.pet.monitor.algorithm.geo;

/**
 * 一个带时间戳的经纬度点，DBSCAN 与里程计算的输入单元。
 * 时间戳用毫秒，便于算停留时长；seq 保留原始轨迹序号，方便回溯到 track_point 表。
 */
public class GeoPoint {

    private final int seq;
    private final double lng;
    private final double lat;
    private final long epochMilli;

    public GeoPoint(int seq, double lng, double lat, long epochMilli) {
        this.seq = seq;
        this.lng = lng;
        this.lat = lat;
        this.epochMilli = epochMilli;
    }

    public int getSeq() {
        return seq;
    }

    public double getLng() {
        return lng;
    }

    public double getLat() {
        return lat;
    }

    public long getEpochMilli() {
        return epochMilli;
    }

    @Override
    public String toString() {
        return seq + "@" + lat + "," + lng;
    }
}
