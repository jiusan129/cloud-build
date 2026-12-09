package com.pet.monitor.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.pet.monitor.common.BizException;
import com.pet.monitor.domain.dto.WaybillFlat;
import com.pet.monitor.domain.entity.EnvSample;
import com.pet.monitor.domain.entity.SysConfig;
import com.pet.monitor.domain.vo.EnvSeriesVO;
import com.pet.monitor.mapper.EnvSampleMapper;
import com.pet.monitor.mapper.SysConfigMapper;
import com.pet.monitor.mapper.WaybillMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 环境曲线。
 * 阈值不是写死在代码里的常量，而是每次从 sys_config 读：
 * 管理员在参数页把温度上限从 28 改成 30，曲线上的红线立刻跟着变，不用发版。
 */
@Service
@RequiredArgsConstructor
public class EnvService {

    private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");

    private final EnvSampleMapper envSampleMapper;
    private final WaybillMapper waybillMapper;
    private final SysConfigMapper sysConfigMapper;

    public EnvSeriesVO series(String key) {
        List<WaybillFlat> flats = waybillMapper.selectFlat(null, null, null, null, key, null);
        if (flats.isEmpty()) {
            throw new BizException(404, "运单不存在");
        }
        WaybillFlat w = flats.get(0);
        List<EnvSample> samples = envSampleMapper.selectList(
                Wrappers.<EnvSample>lambdaQuery()
                        .eq(EnvSample::getWaybillId, w.getId())
                        .orderByAsc(EnvSample::getSampledAt));

        EnvSeriesVO vo = new EnvSeriesVO();
        vo.setWaybillNo(w.getWaybillNo());
        List<String> labels = new ArrayList<>();
        List<BigDecimal> temp = new ArrayList<>();
        List<BigDecimal> humidity = new ArrayList<>();
        List<BigDecimal> shock = new ArrayList<>();
        List<BigDecimal> oxygen = new ArrayList<>();
        for (EnvSample s : samples) {
            labels.add(s.getSampledAt().format(HHMM));
            temp.add(s.getTemperature());
            humidity.add(s.getHumidity());
            shock.add(s.getShock());
            oxygen.add(s.getOxygen());
        }
        vo.setLabels(labels);
        vo.setTemp(temp);
        vo.setHumidity(humidity);
        vo.setShock(shock);
        vo.setOxygen(oxygen);

        if (!samples.isEmpty()) {
            EnvSample last = samples.get(samples.size() - 1);
            EnvSeriesVO.Latest latest = new EnvSeriesVO.Latest();
            latest.setTemp(last.getTemperature());
            latest.setHumidity(last.getHumidity());
            latest.setShock(last.getShock());
            latest.setOxygen(last.getOxygen());
            latest.setTime(last.getSampledAt().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")));
            vo.setLatest(latest);
        }
        vo.setThreshold(threshold());
        return vo;
    }

    /** 读 sys_config 的 threshold.* 组装成前端要的结构 */
    public EnvSeriesVO.Threshold threshold() {
        List<SysConfig> rows = sysConfigMapper.selectList(
                Wrappers.<SysConfig>lambdaQuery().likeRight(SysConfig::getCfgKey, "threshold."));
        Map<String, BigDecimal> m = new HashMap<>();
        for (SysConfig c : rows) {
            try {
                m.put(c.getCfgKey(), new BigDecimal(c.getCfgValue()));
            } catch (NumberFormatException ignored) {
                // 配了非数字（比如单位写错）就跳过，不让一条脏数据把整个接口打挂
            }
        }
        EnvSeriesVO.Threshold t = new EnvSeriesVO.Threshold();
        t.setTempMin(m.getOrDefault("threshold.temp_min", new BigDecimal("10")));
        t.setTempMax(m.getOrDefault("threshold.temp_max", new BigDecimal("28")));
        t.setHumidityMin(m.getOrDefault("threshold.humidity_min", new BigDecimal("30")));
        t.setHumidityMax(m.getOrDefault("threshold.humidity_max", new BigDecimal("75")));
        t.setShockMax(m.getOrDefault("threshold.shock_max", new BigDecimal("3.0")));
        t.setOxygenMin(m.getOrDefault("threshold.oxygen_min", new BigDecimal("19.5")));
        return t;
    }
}
