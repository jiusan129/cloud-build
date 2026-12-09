package com.pet.monitor.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.LinkedHashMap;
import java.util.Map;

@Data
@ConfigurationProperties(prefix = "pet.wechat")
public class WechatProperties {

    /** true = 本地模拟 code2session（没有 AppSecret 时用，产出的是假 openid） */
    private boolean mock = true;

    private String appId;

    private String appSecret;

    /**
     * 正式版填 formal，体验版填 trial，开发版填 developer。
     * 填错时微信返回 errcode=0（调用成功）但手机上收不到 —— 这是联调最费时间的坑。
     */
    private String miniprogramState = "developer";

    /** 订阅消息模板 */
    private Template template = new Template();

    /**
     * 真实推送是否具备条件：AppID + AppSecret + 该业务模板 ID 都齐。
     * 缺任何一项都直接跳过，走站内消息兜底，不向微信发无效请求。
     */
    public boolean ready(String tmplId) {
        return notBlank(appId) && notBlank(appSecret) && notBlank(tmplId);
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }

    @Data
    public static class Template {

        /** 告警通知模板 ID */
        private String alarm;

        /** 预计送达变更模板 ID（暂未接入） */
        private String eta;

        /**
         * 模板字段名映射：业务含义 → 微信模板里的字段名。
         *
         * 微信模板的字段名（thing1 / character_string3 这种）由所选模板决定，
         * 同一类目下不同模板字段名也不一样，而且绝对不能自定义。所以放配置里，
         * 换模板只改 yml，不用改代码；字段名对不上微信会回 47003 argument invalid。
         *
         * 默认值对应模板「温湿度告警待处理通知」：
         *   告警类型 thing1 / 告警温区 thing2 / 告警温湿度 character_string3 /
         *   告警来源 thing5 / 温馨提示 thing4
         */
        private Map<String, String> alarmFields = defaultAlarmFields();

        private static Map<String, String> defaultAlarmFields() {
            Map<String, String> m = new LinkedHashMap<>();
            m.put("type", "thing1");
            m.put("zone", "thing2");
            m.put("value", "character_string3");
            m.put("source", "thing5");
            m.put("hint", "thing4");
            return m;
        }

        /**
         * 订单状态通知（eta 模板）的字段映射。
         * 默认对应模板「订单状态通知」：
         *   订单状态 thing2 / 订单编号 character_string1 / 取件地址 thing10 /
         *   配送人 thing6 / 联系电话 phone_number7
         */
        private Map<String, String> etaFields = defaultEtaFields();

        private static Map<String, String> defaultEtaFields() {
            Map<String, String> m = new LinkedHashMap<>();
            m.put("status", "thing2");
            m.put("orderNo", "character_string1");
            m.put("from", "thing10");
            m.put("driver", "thing6");
            m.put("phone", "phone_number7");
            return m;
        }
    }
}
