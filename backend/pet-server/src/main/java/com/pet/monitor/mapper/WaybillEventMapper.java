package com.pet.monitor.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.pet.monitor.domain.entity.WaybillEvent;
import org.apache.ibatis.annotations.Mapper;

/** 运单事件 */
@Mapper
public interface WaybillEventMapper extends BaseMapper<WaybillEvent> {
}
