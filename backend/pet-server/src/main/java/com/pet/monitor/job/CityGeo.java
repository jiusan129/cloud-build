package com.pet.monitor.job;

import java.util.HashMap;
import java.util.Map;

/**
 * 城市坐标字典 —— 仿真遥测用的最小地理底图。
 *
 * 为什么不建表：这张表只在「模拟车载终端」里用来算行进方向，
 * 真实部署时坐标应由运单路由规划（waybill_route）给出，届时本类整体下线。
 * 因此刻意写成代码常量，不污染数据库设计。
 *
 * 取值为主城区中心点，精度到百米级足够画一条看起来合理的跨城轨迹。
 */
public final class CityGeo {

    private static final Map<String, double[]> CITIES = new HashMap<>();

    static {
        put("北京", 39.9042, 116.4074);
        put("上海", 31.2304, 121.4737);
        put("天津", 39.0842, 117.2009);
        put("重庆", 29.5630, 106.5516);
        put("广州", 23.1291, 113.2644);
        put("深圳", 22.5431, 114.0579);
        put("杭州", 30.2741, 120.1551);
        put("南京", 32.0603, 118.7969);
        put("苏州", 31.2989, 120.5853);
        put("无锡", 31.4912, 120.3119);
        put("宁波", 29.8683, 121.5440);
        put("合肥", 31.8206, 117.2272);
        put("济南", 36.6512, 117.1201);
        put("青岛", 36.0671, 120.3826);
        put("郑州", 34.7466, 113.6254);
        put("武汉", 30.5928, 114.3055);
        put("长沙", 28.2282, 112.9388);
        put("南昌", 28.6820, 115.8579);
        put("福州", 26.0745, 119.2965);
        put("厦门", 24.4798, 118.0894);
        put("成都", 30.5728, 104.0668);
        put("西安", 34.3416, 108.9398);
        put("石家庄", 38.0428, 114.5149);
        put("太原", 37.8706, 112.5489);
        put("沈阳", 41.8057, 123.4315);
        put("大连", 38.9140, 121.6147);
        put("长春", 43.8171, 125.3235);
        put("哈尔滨", 45.8038, 126.5349);
        put("昆明", 25.0389, 102.7183);
        put("贵阳", 26.6470, 106.6302);
        put("南宁", 22.8170, 108.3665);
        put("兰州", 36.0611, 103.8343);
        put("乌鲁木齐", 43.8256, 87.6168);
    }

    private CityGeo() {
    }

    private static void put(String city, double lat, double lng) {
        CITIES.put(city, new double[]{lat, lng});
    }

    /**
     * 按城市名查坐标。库里存的是「北京市」「杭州市」这种带行政后缀的写法，
     * 统一去掉末尾的 市/自治州 再匹配；查不到返回 null，由调用方决定降级策略。
     */
    public static double[] of(String city) {
        if (city == null || city.isBlank()) {
            return null;
        }
        String key = city.trim();
        double[] hit = CITIES.get(key);
        if (hit != null) {
            return hit;
        }
        for (String suffix : new String[]{"市", "地区", "自治州"}) {
            if (key.endsWith(suffix) && key.length() > suffix.length()) {
                hit = CITIES.get(key.substring(0, key.length() - suffix.length()));
                if (hit != null) {
                    return hit;
                }
            }
        }
        // 「浙江省杭州市」这种带省份前缀的写法，取最后一段
        int cut = Math.max(key.lastIndexOf('省'), key.lastIndexOf('区'));
        if (cut >= 0 && cut + 1 < key.length()) {
            return of(key.substring(cut + 1));
        }
        return null;
    }

    /** 两点方位角（正北为 0，顺时针 0-360） */
    public static double bearing(double lat1, double lng1, double lat2, double lng2) {
        double p1 = Math.toRadians(lat1);
        double p2 = Math.toRadians(lat2);
        double dl = Math.toRadians(lng2 - lng1);
        double y = Math.sin(dl) * Math.cos(p2);
        double x = Math.cos(p1) * Math.sin(p2) - Math.sin(p1) * Math.cos(p2) * Math.cos(dl);
        double deg = Math.toDegrees(Math.atan2(y, x));
        return (deg + 360) % 360;
    }

    /**
     * 从 (lat,lng) 沿方位角走 distanceMeters 后的坐标（球面大圆）。
     * 用球面公式而不是平面近似：跨城单程上千公里，平面近似会把轨迹画歪。
     */
    public static double[] destination(double lat, double lng, double bearingDeg, double distanceMeters) {
        double r = 6371000.0;
        double d = distanceMeters / r;
        double brng = Math.toRadians(bearingDeg);
        double p1 = Math.toRadians(lat);
        double l1 = Math.toRadians(lng);
        double p2 = Math.asin(Math.sin(p1) * Math.cos(d) + Math.cos(p1) * Math.sin(d) * Math.cos(brng));
        double l2 = l1 + Math.atan2(Math.sin(brng) * Math.sin(d) * Math.cos(p1),
                Math.cos(d) - Math.sin(p1) * Math.sin(p2));
        return new double[]{Math.toDegrees(p2), Math.toDegrees(l2)};
    }
}
