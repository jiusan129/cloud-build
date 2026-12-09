package com.pet.monitor.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.pet.monitor.common.WaybillStatus;
import com.pet.monitor.algorithm.geo.Haversine;
import com.pet.monitor.algorithm.geo.Polyline;
import com.pet.monitor.domain.entity.Waybill;
import com.pet.monitor.domain.entity.WaybillRoute;
import com.pet.monitor.job.CityGeo;
import com.pet.monitor.mapper.WaybillMapper;
import com.pet.monitor.mapper.WaybillRouteMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 规划路径：给运单生成「起点 → 途经城市 → 终点」的途经点序列，并落 waybill_route。
 *
 * 为什么不直接用起点到终点的直线：
 * 京沪之间直线会从山东内陆穿过去，实际干线走的是「北京—德州—济南—徐州—南京—上海」，
 * 拿直线当基线会让正常行驶的车被判成偏离几十公里，OFF_ROUTE 全变误报。
 * 所以这里按「干线走廊」补几个途经点；没有预置走廊的线路仍然退化成两点直线，
 * 这也是这套方案目前的局限 —— 真正的做法是接路网图或第三方路径规划 API。
 *
 * 途经点是代码常量而不是表：它属于「规划算法的一部分」，和 CityGeo 一样不该进业务库；
 * 生成结果（waybill_route）才是数据。真实部署应把 plan() 换成调路径规划服务。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RouteService {

    /** 一个途经点：名称 + 坐标 */
    private record Waypoint(String name, double lat, double lng) {
    }

    /**
     * 干线走廊：起终点城市对 → 途经城市。
     * key 用「去掉市字后的起点-终点」，与 CityGeo 的归一化口径保持一致。
     */
    private static final Map<String, List<Waypoint>> CORRIDOR = new LinkedHashMap<>();

    static {
        CORRIDOR.put("北京-天津", List.of(new Waypoint("廊坊", 39.5378, 116.6835)));
        CORRIDOR.put("天津-北京", List.of(new Waypoint("廊坊", 39.5378, 116.6835)));
        CORRIDOR.put("北京-石家庄", List.of(new Waypoint("保定", 38.8739, 115.4646)));
        CORRIDOR.put("石家庄-北京", List.of(new Waypoint("保定", 38.8739, 115.4646)));
        CORRIDOR.put("上海-杭州", List.of(new Waypoint("嘉兴", 30.7522, 120.7500)));
        CORRIDOR.put("杭州-上海", List.of(new Waypoint("嘉兴", 30.7522, 120.7500)));
        CORRIDOR.put("广州-深圳", List.of(new Waypoint("东莞", 23.0207, 113.7518)));
        CORRIDOR.put("深圳-广州", List.of(new Waypoint("东莞", 23.0207, 113.7518)));
        CORRIDOR.put("上海-苏州", List.of(new Waypoint("昆山", 31.3856, 120.9807)));
        CORRIDOR.put("北京-济南", List.of(new Waypoint("廊坊", 39.5378, 116.6835),
                new Waypoint("德州", 37.4355, 116.3574)));
    }

    private final WaybillRouteMapper routeMapper;
    private final WaybillMapper waybillMapper;

    /* ------------------------------ 对外 ------------------------------ */

    /** 取路径点；没有就按走廊现生成（幂等，重复调用不会插重） */
    public List<WaybillRoute> ensure(Waybill w) {
        List<WaybillRoute> exist = list(w.getId());
        if (!exist.isEmpty()) {
            return exist;
        }
        return plan(w);
    }

    public List<WaybillRoute> list(Long waybillId) {
        return routeMapper.selectList(Wrappers.<WaybillRoute>lambdaQuery()
                .eq(WaybillRoute::getWaybillId, waybillId)
                .orderByAsc(WaybillRoute::getSeq));
    }

    /** 折线数组 [[lat, lng], ...]，给 Polyline 用 */
    public double[][] pathOf(Waybill w) {
        List<WaybillRoute> pts = ensure(w);
        double[][] path = new double[pts.size()][2];
        for (int i = 0; i < pts.size(); i++) {
            path[i][0] = pts.get(i).getLat().doubleValue();
            path[i][1] = pts.get(i).getLng().doubleValue();
        }
        return path;
    }

    /**
     * 给前端画线用的结构。
     * 带上 totalKm 是必要的：运单表的 distance_total 是报价里程，
     * 路径实际长度会和它对不上（途经点绕一下就更长），画图应以路径长度为准。
     */
    public Map<String, Object> detail(Waybill w) {
        List<WaybillRoute> pts = ensure(w);
        List<Map<String, Object>> list = new ArrayList<>();
        for (WaybillRoute p : pts) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("seq", p.getSeq());
            m.put("name", p.getName());
            m.put("lng", p.getLng());
            m.put("lat", p.getLat());
            m.put("legKm", p.getLegKm());
            m.put("cumulativeKm", p.getCumulativeKm());
            m.put("plannedAt", p.getPlannedAt());
            list.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("waybillId", w.getId());
        out.put("waybillNo", w.getWaybillNo());
        out.put("totalKm", pts.isEmpty() ? BigDecimal.ZERO
                : pts.get(pts.size() - 1).getCumulativeKm());
        out.put("points", list);
        return out;
    }

    /** 启动时把在途运单的路径补齐，避免第一轮扫描因为「没有基线」而跳过 */
    public int ensureForActive() {
        List<Waybill> active = waybillMapper.selectList(Wrappers.<Waybill>lambdaQuery()
                .in(Waybill::getStatus, List.of(WaybillStatus.IN_TRANSIT, WaybillStatus.PENDING_PICKUP)));
        int n = 0;
        for (Waybill w : active) {
            try {
                if (list(w.getId()).isEmpty() && !plan(w).isEmpty()) {
                    n++;
                }
            } catch (Exception e) {
                log.warn("运单 {} 生成规划路径失败：{}", w.getWaybillNo(), e.getMessage());
            }
        }
        if (n > 0) {
            log.info("规划路径：为 {} 张运单补齐途经点", n);
        }
        return n;
    }

    /* ------------------------------ 生成 ------------------------------ */

    private List<WaybillRoute> plan(Waybill w) {
        double[] from = CityGeo.of(w.getFromCity());
        double[] to = CityGeo.of(w.getToCity());
        if (from == null || to == null) {
            // 自定义地址没有地理基线，宁可不生成也不要造一条假路径
            log.debug("运单 {} 起终点无坐标，跳过路径规划", w.getWaybillNo());
            return List.of();
        }

        List<Waypoint> nodes = new ArrayList<>();
        nodes.add(new Waypoint(normalize(w.getFromCity()), from[0], from[1]));
        nodes.addAll(CORRIDOR.getOrDefault(corridorKey(w.getFromCity(), w.getToCity()), List.of()));
        nodes.add(new Waypoint(normalize(w.getToCity()), to[0], to[1]));

        // 先算逐段与累计里程，再一次性插库
        List<WaybillRoute> rows = new ArrayList<>();
        double cum = 0;
        for (int i = 0; i < nodes.size(); i++) {
            Waypoint p = nodes.get(i);
            double leg = i == 0 ? 0 : Haversine.distanceMeters(
                    nodes.get(i - 1).lat(), nodes.get(i - 1).lng(), p.lat(), p.lng());
            cum += leg;

            WaybillRoute r = new WaybillRoute();
            r.setWaybillId(w.getId());
            r.setSeq(i + 1);
            r.setName(p.name());
            r.setLng(BigDecimal.valueOf(p.lng()).setScale(6, RoundingMode.HALF_UP));
            r.setLat(BigDecimal.valueOf(p.lat()).setScale(6, RoundingMode.HALF_UP));
            r.setLegKm(km(leg));
            r.setCumulativeKm(km(cum));
            rows.add(r);
        }
        fillPlannedAt(rows, w);

        try {
            for (WaybillRoute r : rows) {
                routeMapper.insert(r);
            }
            log.debug("运单 {} 生成规划路径 {} 个节点，全长 {} km",
                    w.getWaybillNo(), rows.size(), rows.get(rows.size() - 1).getCumulativeKm());
            return rows;
        } catch (DuplicateKeyException e) {
            // 定时任务与接口可能同时触发，唯一键冲突说明别人已经写好了，直接读回来
            return list(w.getId());
        }
    }

    /** 按「发车时间 → 承诺送达时间」线性分摊到各途经点，ETA 页面能直接显示计划节点时间 */
    private void fillPlannedAt(List<WaybillRoute> rows, Waybill w) {
        LocalDateTime start = w.getPickupTime() != null ? w.getPickupTime() : w.getCreatedAt();
        LocalDateTime end = w.getEstimateTime();
        if (start == null || end == null || rows.isEmpty()) {
            return;
        }
        long totalMin = Duration.between(start, end).toMinutes();
        if (totalMin <= 0) {
            return;
        }
        double totalKm = rows.get(rows.size() - 1).getCumulativeKm().doubleValue();
        for (WaybillRoute r : rows) {
            double frac = totalKm <= 0 ? 0 : r.getCumulativeKm().doubleValue() / totalKm;
            r.setPlannedAt(start.plusMinutes(Math.round(totalMin * frac)));
        }
    }

    /** 「北京市」→「北京」，去掉常见行政后缀，保证与 CityGeo / 走廊表对得上 */
    private String normalize(String city) {
        if (city == null) {
            return "";
        }
        String key = city.trim();
        for (String suffix : new String[]{"市", "地区", "自治州"}) {
            if (key.endsWith(suffix) && key.length() > suffix.length()) {
                return key.substring(0, key.length() - suffix.length());
            }
        }
        return key;
    }

    private String corridorKey(String from, String to) {
        return normalize(from) + "-" + normalize(to);
    }

    private BigDecimal km(double meters) {
        return BigDecimal.valueOf(meters / 1000.0).setScale(2, RoundingMode.HALF_UP);
    }

    /** 供告警文案说明「离最近途经点还有多远」 */
    public String nearestName(double[][] path, List<WaybillRoute> pts, double lat, double lng) {
        int i = Polyline.nearestVertexIndex(lat, lng, path);
        if (i < 0 || i >= pts.size()) {
            return "";
        }
        WaybillRoute p = pts.get(i);
        double d = Haversine.distanceMeters(lat, lng, p.getLat().doubleValue(), p.getLng().doubleValue());
        return String.format("%s（约 %.0f 公里外）", p.getName(), d / 1000.0);
    }
}
