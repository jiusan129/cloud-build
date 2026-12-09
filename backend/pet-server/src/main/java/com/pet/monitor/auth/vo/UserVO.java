package com.pet.monitor.auth.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/** 登录后返回的用户视图（不含 password / openid / idCard 等敏感字段） */
@Data
public class UserVO {

    private Long id;
    private String account;
    private String nickname;
    private String realName;
    private String phone;
    private String avatar;
    private String memberLevel;
    private Integer points;
    private String workNo;
    private String dept;
    private String plateNo;
    private String title;
    private BigDecimal rating;
    private String role;
    private String roleName;
    private String status;
    private List<StatLabel> statLabels;
    private java.util.Map<String, Object> stats;

    @Data
    public static class StatLabel {
        private String key;
        private String label;

        public StatLabel(String key, String label) {
            this.key = key;
            this.label = label;
        }
    }
}
