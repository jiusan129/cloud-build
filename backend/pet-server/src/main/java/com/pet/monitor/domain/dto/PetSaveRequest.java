package com.pet.monitor.domain.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 宠物档案存盘。
 * 不做「品种必填」这类过度约束：田园猫犬本来就没有品种，
 * 真正影响运输安全的是体重与习性，所以体重给了范围校验、习性放长文本。
 */
@Data
public class PetSaveRequest {

    /** 空 = 新增；有值 = 修改 */
    private Long id;

    @NotBlank(message = "请填写宠物名字")
    @Size(max = 30, message = "名字不能超过 30 字")
    private String name;

    @NotBlank(message = "请选择宠物类型")
    @Size(max = 10, message = "宠物类型过长")
    private String species;

    @Size(max = 30, message = "品种不能超过 30 字")
    private String breed;

    private String gender;

    @Min(value = 0, message = "月龄不能为负")
    @Max(value = 600, message = "月龄请填 600 以内")
    private Integer ageMonth;

    @DecimalMin(value = "0.1", message = "体重至少 0.1kg")
    @DecimalMax(value = "150.0", message = "体重请填 150kg 以内")
    private BigDecimal weight;

    private Boolean vaccinated;

    @Size(max = 16, message = "代表色请填十六进制色值")
    private String color;

    @Size(max = 255, message = "习性备注不能超过 255 字")
    private String habit;

    @Size(max = 255, message = "头像地址过长")
    private String avatar;
}
