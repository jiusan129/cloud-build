package com.pet.monitor.domain.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 下单请求。
 *
 * 刻意不接收 fee：金额一律由服务端按 sys_config 的基础费 + service_item 单价重算。
 * 客户端传来的钱只用来展示，落到库里必须是服务端算出来的数，
 * 否则抓个包改一下就能 1 分钱把猫从北京运到广州。
 */
@Data
public class WaybillCreateRequest {

    @NotNull(message = "请选择要托运的宠物")
    private Long petId;

    @Valid
    @NotNull(message = "请填写寄件信息")
    private Addr from;

    @Valid
    @NotNull(message = "请填写收件信息")
    private Addr to;

    /** 增值服务，可传中文名（恒温舱）或代码（HENGWEN），两种都认 */
    private List<String> services;

    /** 规划总里程（米），前端下单页按城市距离给出，缺省 0 表示未规划 */
    private Integer distanceTotal;

    /**
     * 客户选择的送达时段，如「今天 14:00-16:00」。
     * 这个值不是时间点，解析不出 datetime 时按里程估算送达时间，原始标签存进 remark。
     */
    private String estimateTime;

    @Size(max = 200, message = "备注不能超过 200 字")
    private String remark;

    @Data
    public static class Addr {

        @NotBlank(message = "请填写城市")
        @Size(max = 50, message = "城市名称过长")
        private String city;

        @NotBlank(message = "请填写详细地址")
        @Size(max = 255, message = "详细地址过长")
        private String detail;

        @NotBlank(message = "请填写联系人")
        @Size(max = 50, message = "联系人姓名过长")
        private String contact;

        /**
         * 不做 1[3-9]\d{9} 的强校验：演示数据里「我的地址」存的是脱敏号 138****6688，
         * 直接回填会被自己的校验挡住。长度约束足够，真实项目再叠实名手机号校验。
         */
        @NotBlank(message = "请填写联系电话")
        @Size(max = 20, message = "联系电话过长")
        private String phone;
    }
}
