package com.pet.monitor.domain.vo;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/** 告警项：与前端告警列表/详情字段对齐，envSnippet 用于详情页画曲线 */
@Data
public class AlarmVO {

    private Long id;
    private String waybillNo;
    private String petName;
    private String level;
    private String levelText;
    private String type;
    private String typeText;
    private String title;
    private String desc;
    private Rule rule;
    private LocalDateTime time;
    private Boolean handled;
    private String handler;
    private String handleNote;
    private LocalDateTime handleTime;
    private EnvSnippet envSnippet;

    @Data
    public static class Rule {
        private String name;
        private String expression;
        private String threshold;
        private String actual;
    }

    @Data
    public static class EnvSnippet {
        private List<String> labels;
        private List<Double> values;
        private Double threshold;
        private String unit;
    }
}
