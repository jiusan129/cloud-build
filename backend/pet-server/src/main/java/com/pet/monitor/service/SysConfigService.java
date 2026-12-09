package com.pet.monitor.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.pet.monitor.domain.entity.SysConfig;
import com.pet.monitor.mapper.SysConfigMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

/**
 * 系统参数的统一读取入口。
 *
 * 定时任务每轮都要读阈值，如果每次 selectList 再手写 parseInt，
 * 一处写错单位就会让整个扫描任务静默失败 —— 这里把「读不到就用默认值」
 * 和「值不规范不抛异常」两件事收口，任务层只关心业务判断。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SysConfigService {

    private final SysConfigMapper sysConfigMapper;

    public String str(String key, String def) {
        SysConfig c = sysConfigMapper.selectOne(Wrappers.<SysConfig>lambdaQuery()
                .eq(SysConfig::getCfgKey, key).last("LIMIT 1"));
        return c == null || c.getCfgValue() == null || c.getCfgValue().isBlank()
                ? def
                : c.getCfgValue().trim();
    }

    public BigDecimal decimal(String key, double def) {
        try {
            return new BigDecimal(str(key, String.valueOf(def)));
        } catch (NumberFormatException e) {
            // 配了「28℃」这种带单位的脏值，用默认值兜住并留一条日志，别让扫描任务整轮挂掉
            log.warn("配置项 {} 不是合法数字，回退默认值 {}", key, def);
            return BigDecimal.valueOf(def);
        }
    }

    public int intVal(String key, int def) {
        try {
            return Integer.parseInt(str(key, String.valueOf(def)));
        } catch (NumberFormatException e) {
            log.warn("配置项 {} 不是合法整数，回退默认值 {}", key, def);
            return def;
        }
    }

    public double doubleVal(String key, double def) {
        try {
            return Double.parseDouble(str(key, String.valueOf(def)));
        } catch (NumberFormatException e) {
            log.warn("配置项 {} 不是合法数字，回退默认值 {}", key, def);
            return def;
        }
    }
}
