package com.pet.monitor.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.pet.monitor.domain.entity.PetProfile;
import org.apache.ibatis.annotations.Mapper;

/** 宠物档案 */
@Mapper
public interface PetProfileMapper extends BaseMapper<PetProfile> {
}
