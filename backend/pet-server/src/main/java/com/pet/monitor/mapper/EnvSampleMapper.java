package com.pet.monitor.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.pet.monitor.domain.entity.EnvSample;
import org.apache.ibatis.annotations.Mapper;

/** 环境采样 */
@Mapper
public interface EnvSampleMapper extends BaseMapper<EnvSample> {
}
