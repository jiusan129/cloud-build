package com.pet.monitor.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;

@Data
@TableName("pet_profile")
public class PetProfile {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long ownerId;

    private String name;

    private String species;

    private String breed;

    private String gender;

    private Integer ageMonth;

    private BigDecimal weight;

    private Boolean vaccinated;

    private String color;

    private String habit;

    /** 照片 URL：演示版不传图，前端用代表色画头像 */
    private String avatar;

    private Boolean isDeleted;
}
